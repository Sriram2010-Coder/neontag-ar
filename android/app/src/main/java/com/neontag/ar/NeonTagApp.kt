package com.neontag.ar

import android.app.Application
import com.neontag.ar.data.CloudProfileSync
import com.neontag.ar.data.ProfileRepository
import com.neontag.ar.data.SharedPreferencesProfileStorage

class NeonTagApp : Application() {
    lateinit var profileRepository: ProfileRepository
        private set
    lateinit var cloudProfileSync: CloudProfileSync
        private set

    override fun onCreate() {
        super.onCreate()
        profileRepository = ProfileRepository(SharedPreferencesProfileStorage(this))
        cloudProfileSync = CloudProfileSync.createDefault(this)
    }
}
