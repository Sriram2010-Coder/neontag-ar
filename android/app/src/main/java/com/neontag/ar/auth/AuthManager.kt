package com.neontag.ar.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.neontag.ar.data.CloudProfileSync
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.model.PlayerProfile
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

sealed class AuthOutcome {
    data class SignedIn(val profile: PlayerProfile) : AuthOutcome()
    data class GuestFallback(val profile: PlayerProfile, val reason: String) : AuthOutcome()
    data class CancelledOrFailed(val message: String) : AuthOutcome()
}

interface AuthGateway {
    fun isFirebaseConfigured(): Boolean
    suspend fun signInWithGoogleIdToken(idToken: String): AuthIdentity?
    suspend fun signInWithEmail(email: String, password: String): AuthIdentity?
    suspend fun createAccountWithEmail(email: String, password: String): AuthIdentity?
    suspend fun sendPasswordResetEmail(email: String): Boolean
    fun currentIdentity(): AuthIdentity?
    fun signOut()
}

data class AuthIdentity(
    val uid: String,
    val displayName: String,
    val photoUrl: String?
)

class FirebaseAuthGateway(private val context: Context) : AuthGateway {
    override fun isFirebaseConfigured(): Boolean {
        if (FirebaseApp.getApps(context).isEmpty()) {
            val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            if (resId == 0) return false
            val initialized = FirebaseApp.initializeApp(context) != null
            return initialized
        }
        val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        return resId != 0
    }

    override suspend fun signInWithGoogleIdToken(idToken: String): AuthIdentity? {
        if (!isFirebaseConfigured()) return null
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        val result = FirebaseAuth.getInstance().signInWithCredential(credential).await()
        val user = result.user ?: return null
        return AuthIdentity(
            uid = user.uid,
            displayName = user.displayName ?: "NeonPlayer",
            photoUrl = user.photoUrl?.toString()
        )
    }

    override suspend fun signInWithEmail(email: String, password: String): AuthIdentity? {
        if (!isFirebaseConfigured()) return null
        val result = FirebaseAuth.getInstance().signInWithEmailAndPassword(email, password).await()
        val user = result.user ?: return null
        return AuthIdentity(
            uid = user.uid,
            displayName = user.displayName ?: email.substringBefore("@"),
            photoUrl = user.photoUrl?.toString()
        )
    }

    override suspend fun createAccountWithEmail(email: String, password: String): AuthIdentity? {
        if (!isFirebaseConfigured()) return null
        val result = FirebaseAuth.getInstance().createUserWithEmailAndPassword(email, password).await()
        val user = result.user ?: return null
        runCatching { user.sendEmailVerification().await() }
        return AuthIdentity(
            uid = user.uid,
            displayName = user.displayName ?: email.substringBefore("@"),
            photoUrl = user.photoUrl?.toString()
        )
    }

    override suspend fun sendPasswordResetEmail(email: String): Boolean {
        if (!isFirebaseConfigured()) return false
        FirebaseAuth.getInstance().sendPasswordResetEmail(email).await()
        return true
    }

    override fun currentIdentity(): AuthIdentity? {
        if (!isFirebaseConfigured()) return null
        val user = FirebaseAuth.getInstance().currentUser ?: return null
        return AuthIdentity(
            uid = user.uid,
            displayName = user.displayName ?: "NeonPlayer",
            photoUrl = user.photoUrl?.toString()
        )
    }

    override fun signOut() {
        if (isFirebaseConfigured()) {
            FirebaseAuth.getInstance().signOut()
        }
    }
}

class AuthManager(
    private val profileRepository: ProfileRepository,
    private val gateway: AuthGateway,
    private val cloudSync: CloudProfileSync? = null
) {
    fun isLiveFirebaseReady(): Boolean = gateway.isFirebaseConfigured()

    fun syncExistingSession(): PlayerProfile {
        val current = gateway.currentIdentity()
        return if (current != null) {
            profileRepository.setAuthIdentity(
                uid = current.uid,
                displayName = current.displayName,
                photoUrl = current.photoUrl,
                isGuest = false
            )
        } else {
            ensureGuestIdentity()
        }
    }

    fun ensureGuestIdentity(): PlayerProfile {
        val existing = profileRepository.getProfile()
        if (existing.uid.isNotBlank() && existing.uid != "guest_local") {
            return existing
        }
        val guestUid = "guest_${UUID.randomUUID().toString().take(8)}"
        return profileRepository.setAuthIdentity(
            uid = guestUid,
            displayName = existing.displayName,
            photoUrl = null,
            isGuest = true
        )
    }

    /**
     * Launches Android Credential Manager bottom-sheet or persistent button sign-in flow.
     * Falls back cleanly to Guest / Offline mode if google-services.json is not present yet.
     */
    suspend fun signInWithCredentialManager(
        activityContext: Context,
        filterByAuthorizedAccounts: Boolean
    ): AuthOutcome {
        if (!gateway.isFirebaseConfigured()) {
            val guest = ensureGuestIdentity()
            return AuthOutcome.GuestFallback(
                profile = guest,
                reason = "google-services.json not configured; continuing in Guest / Offline mode."
            )
        }

        val webClientIdRes = activityContext.resources.getIdentifier(
            "default_web_client_id",
            "string",
            activityContext.packageName
        )
        if (webClientIdRes == 0) {
            val guest = ensureGuestIdentity()
            return AuthOutcome.GuestFallback(
                profile = guest,
                reason = "default_web_client_id missing; continuing in Guest / Offline mode."
            )
        }

        val serverClientId = activityContext.getString(webClientIdRes)
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(filterByAuthorizedAccounts)
            .setServerClientId(serverClientId)
            .setAutoSelectEnabled(filterByAuthorizedAccounts)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val outcome = withTimeoutOrNull(12_000L) {
                val credentialManager = CredentialManager.create(activityContext)
                val result = credentialManager.getCredential(
                    request = request,
                    context = activityContext
                )
                val googleCred = GoogleIdTokenCredential.createFrom(result.credential.data)
                val identity = gateway.signInWithGoogleIdToken(googleCred.idToken)
                    ?: return@withTimeoutOrNull AuthOutcome.CancelledOrFailed("Firebase authentication returned null user.")
                val updated = profileRepository.setAuthIdentity(
                    uid = identity.uid,
                    displayName = identity.displayName,
                    photoUrl = identity.photoUrl,
                    isGuest = false
                )
                val merged = cloudSync?.pullAndMerge(identity.uid, updated) ?: updated
                if (merged != updated) {
                    profileRepository.updateProfile { merged }
                }
                cloudSync?.pushProfile(merged)
                AuthOutcome.SignedIn(merged)
            }
            outcome ?: AuthOutcome.GuestFallback(
                profile = ensureGuestIdentity(),
                reason = "Google Sign-In timed out after 12s — continuing safely in Guest mode."
            )
        } catch (e: GetCredentialException) {
            AuthOutcome.CancelledOrFailed(e.message ?: "Credential Manager sign-in cancelled.")
        } catch (e: Exception) {
            AuthOutcome.CancelledOrFailed(e.message ?: "Google Sign-In failed.")
        }
    }

    suspend fun completeSignInWithTokenForTest(idToken: String): AuthOutcome {
        if (!gateway.isFirebaseConfigured()) {
            val guest = ensureGuestIdentity()
            return AuthOutcome.GuestFallback(guest, "Offline/Guest fallback")
        }
        val identity = gateway.signInWithGoogleIdToken(idToken)
            ?: return AuthOutcome.CancelledOrFailed("Invalid token")
        val updated = profileRepository.setAuthIdentity(
            uid = identity.uid,
            displayName = identity.displayName,
            photoUrl = identity.photoUrl,
            isGuest = false
        )
        val merged = cloudSync?.pullAndMerge(identity.uid, updated) ?: updated
        if (merged != updated) {
            profileRepository.updateProfile { merged }
        }
        cloudSync?.pushProfile(merged)
        return AuthOutcome.SignedIn(merged)
    }

    suspend fun signInWithEmail(email: String, password: String): AuthOutcome {
        if (!gateway.isFirebaseConfigured()) {
            return AuthOutcome.GuestFallback(ensureGuestIdentity(), "Firebase not configured; continuing in Guest mode.")
        }
        return try {
            val identity = gateway.signInWithEmail(email.trim(), password)
                ?: return AuthOutcome.CancelledOrFailed("Email sign-in failed.")
            val updated = profileRepository.setAuthIdentity(identity.uid, identity.displayName, identity.photoUrl, isGuest = false)
            val merged = cloudSync?.pullAndMerge(identity.uid, updated) ?: updated
            if (merged != updated) profileRepository.updateProfile { merged }
            cloudSync?.pushProfile(merged)
            AuthOutcome.SignedIn(merged)
        } catch (e: Exception) {
            AuthOutcome.CancelledOrFailed(e.message ?: "Email sign-in failed.")
        }
    }

    suspend fun registerWithEmail(email: String, password: String): AuthOutcome {
        if (!gateway.isFirebaseConfigured()) {
            return AuthOutcome.GuestFallback(ensureGuestIdentity(), "Firebase not configured; continuing in Guest mode.")
        }
        return try {
            val identity = gateway.createAccountWithEmail(email.trim(), password)
                ?: return AuthOutcome.CancelledOrFailed("Account creation failed.")
            val updated = profileRepository.setAuthIdentity(identity.uid, identity.displayName, identity.photoUrl, isGuest = false)
            cloudSync?.pushProfile(updated)
            AuthOutcome.SignedIn(updated)
        } catch (e: Exception) {
            AuthOutcome.CancelledOrFailed(e.message ?: "Account creation failed.")
        }
    }

    suspend fun sendPasswordReset(email: String): Boolean {
        if (!gateway.isFirebaseConfigured()) return false
        return runCatching { gateway.sendPasswordResetEmail(email.trim()) }.getOrDefault(false)
    }

    fun signOutToGuest(): PlayerProfile {
        gateway.signOut()
        val guestUid = "guest_${UUID.randomUUID().toString().take(8)}"
        return profileRepository.setAuthIdentity(
            uid = guestUid,
            displayName = "NeonRunner",
            photoUrl = null,
            isGuest = true
        )
    }
}
