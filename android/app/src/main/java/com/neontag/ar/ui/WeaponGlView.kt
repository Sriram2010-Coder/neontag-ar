package com.neontag.ar.ui

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.AttributeSet
import com.neontag.ar.model.SkinCatalog
import com.neontag.ar.model.WeaponType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin

/**
 * Transparent OpenGL ES 2.0 3D First-Person Weapon & Articulated Gloved Hands Viewmodel.
 * Renders real lit 3D geometry above the CameraX preview with:
 * - Hip-fire lower-right inward stance keeping >85% of the center camera clear
 * - Smooth ADS transition locking dead-center into iron sights, holographic optic, or sniper scope
 * - Weapon-specific slide/bolt blowback recoil & tilt-and-dip reload animation
 * - Articulated dark tactical gloves with brushed titanium knuckle plates & two-hand grips
 */
class WeaponGlView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    @Volatile var weapon: WeaponType = WeaponType.AK47
    @Volatile var skinId: String = "neon_cyan"
    @Volatile var isAiming: Boolean = false
    @Volatile var isReloading: Boolean = false
    @Volatile var gyroRollDeg: Float = 0f
    @Volatile var hideFlashes: Boolean = false
    @Volatile var isEliminated: Boolean = false

    @Volatile private var fireTimeMs: Long = 0L

    private val renderer = WeaponGlRenderer(this)

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderMediaOverlay(true)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun triggerShot(nowMs: Long = System.currentTimeMillis()) {
        fireTimeMs = nowMs
    }

    internal fun currentShotAgeMs(nowMs: Long): Long = nowMs - fireTimeMs
}

private class WeaponGlRenderer(private val view: WeaponGlView) : GLSurfaceView.Renderer {

    private var program = 0
    private var aPos = 0
    private var aNorm = 0
    private var uMvp = 0
    private var uModel = 0
    private var uColor = 0
    private var uEmissive = 0
    private var uSpec = 0

    private lateinit var boxVbo: FloatBuffer
    private var boxVertexCount = 0

    private val proj = FloatArray(16)
    private val viewMat = FloatArray(16)
    private val vpMat = FloatArray(16)
    private val rootMat = FloatArray(16)
    private val partMat = FloatArray(16)
    private val mvpMat = FloatArray(16)

    private var lastFrameMs = System.currentTimeMillis()
    private val startMs = lastFrameMs
    private var aimProgress = 0f
    private var reloadProgress = 0f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

        val vs = """
            attribute vec3 aPos;
            attribute vec3 aNorm;
            uniform mat4 uMvp;
            uniform mat4 uModel;
            varying vec3 vNormW;
            varying vec3 vPosW;
            void main() {
                vec4 worldPos = uModel * vec4(aPos, 1.0);
                vPosW = worldPos.xyz;
                vNormW = normalize(mat3(uModel) * aNorm);
                gl_Position = uMvp * vec4(aPos, 1.0);
            }
        """.trimIndent()

        val fs = """
            precision mediump float;
            varying vec3 vNormW;
            varying vec3 vPosW;
            uniform vec4 uColor;
            uniform vec3 uEmissive;
            uniform float uSpec;
            void main() {
                vec3 n = normalize(vNormW);
                vec3 lightDir = normalize(vec3(0.35, 0.85, 0.65));
                vec3 rimDir = normalize(vec3(-0.6, 0.3, -0.4));
                vec3 viewDir = normalize(-vPosW);
                float diff = max(dot(n, lightDir), 0.0);
                float rim = max(dot(n, rimDir), 0.0) * 0.32;
                vec3 halfVec = normalize(lightDir + viewDir);
                float spec = pow(max(dot(n, halfVec), 0.0), 28.0) * uSpec;
                vec3 lit = uColor.rgb * (0.34 + diff * 0.72 + rim) + vec3(spec) + uEmissive;
                gl_FragColor = vec4(lit, uColor.a);
            }
        """.trimIndent()

        val vShader = compileShader(GLES20.GL_VERTEX_SHADER, vs)
        val fShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vShader)
            GLES20.glAttachShader(it, fShader)
            GLES20.glLinkProgram(it)
        }
        aPos = GLES20.glGetAttribLocation(program, "aPos")
        aNorm = GLES20.glGetAttribLocation(program, "aNorm")
        uMvp = GLES20.glGetUniformLocation(program, "uMvp")
        uModel = GLES20.glGetUniformLocation(program, "uModel")
        uColor = GLES20.glGetUniformLocation(program, "uColor")
        uEmissive = GLES20.glGetUniformLocation(program, "uEmissive")
        uSpec = GLES20.glGetUniformLocation(program, "uSpec")

        buildUnitCubeBuffer()
        Matrix.setLookAtM(viewMat, 0, 0f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val aspect = width.toFloat() / height.coerceAtLeast(1)
        Matrix.perspectiveM(proj, 0, 48f, aspect, 0.05f, 20f)
        Matrix.multiplyMM(vpMat, 0, proj, 0, viewMat, 0)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (view.isEliminated) return

        val now = System.currentTimeMillis()
        val dt = ((now - lastFrameMs).coerceIn(1L, 50L)) / 1000f
        lastFrameMs = now
        val tSec = (now - startMs) / 1000f

        val aimTarget = if (view.isAiming) 1f else 0f
        aimProgress += (aimTarget - aimProgress) * (dt * 14f).coerceIn(0f, 1f)
        val reloadTarget = if (view.isReloading) 1f else 0f
        reloadProgress += (reloadTarget - reloadProgress) * (dt * 11f).coerceIn(0f, 1f)

        val weapon = view.weapon
        // In AWP 2.5x ADS, hide the 3D rifle mesh at full zoom so the crisp scope crosshair takes over cleanly
        if (weapon == WeaponType.AWP && aimProgress > 0.72f) return

        val shotAge = view.currentShotAgeMs(now)
        val recoilDecayMs = when (weapon) {
            WeaponType.SPAS_12, WeaponType.AWP -> 240f
            WeaponType.DEAGLE_50 -> 175f
            WeaponType.AK47, WeaponType.SCAR_H -> 150f
            else -> 120f
        }
        val recoilNorm = if (shotAge in 0L..recoilDecayMs.toLong()) (1f - shotAge / recoilDecayMs) else 0f
        val recoilMul = when (weapon) {
            WeaponType.AWP -> 1.55f
            WeaponType.SPAS_12 -> 1.45f
            WeaponType.DEAGLE_50 -> 1.25f
            WeaponType.AK47, WeaponType.SCAR_H -> 1.0f
            else -> 0.72f
        }

        val skin = SkinCatalog.byId(view.skinId)
        val skinColor = skin.primaryColorHex.toInt()
        val isPistol = weapon == WeaponType.DEAGLE_50
        val isAk = weapon == WeaponType.AK47
        val isTan = weapon == WeaponType.SCAR_H
        val isShotgun = weapon == WeaponType.SPAS_12
        val isSniper = weapon == WeaponType.AWP
        val isCompact = weapon == WeaponType.MP5 || weapon == WeaponType.P90

        // Hip-fire: lower-right inward angle leaving center camera >85% clear
        // ADS: dead-center X=0 aligned straight through sights/optic at Y=-0.105
        val breathScale = 1f - aimProgress * 0.78f
        val swayX = sin(tSec * 1.4f) * 0.008f * breathScale
        val swayY = cos(tSec * 2.8f) * 0.006f * breathScale
        val rollCounter = (view.gyroRollDeg * 0.18f).coerceIn(-6f, 6f) * (1f - aimProgress * 0.75f)

        val hipX = if (isPistol) 0.23f else 0.26f
        val hipY = if (isPistol) -0.22f else -0.23f
        val hipZ = if (isPistol) -0.62f else -0.68f
        val adsX = 0f
        val adsY = if (isPistol) -0.072f else -0.102f
        val adsZ = if (isPistol) -0.46f else -0.50f

        val posX = lerp(hipX, adsX, aimProgress) + swayX
        val posY = lerp(hipY, adsY, aimProgress) + swayY - reloadProgress * 0.19f
        val posZ = lerp(hipZ, adsZ, aimProgress) + recoilNorm * 0.055f * recoilMul

        val yawDeg = lerp(if (isPistol) 9.5f else 11.5f, 0f, aimProgress) + reloadProgress * -16f
        val pitchDeg = recoilNorm * (if (isPistol) 8.5f else 5.0f) * recoilMul + reloadProgress * -24f
        val rollDeg = rollCounter + reloadProgress * 36f

        Matrix.setIdentityM(rootMat, 0)
        Matrix.translateM(rootMat, 0, posX, posY, posZ)
        Matrix.rotateM(rootMat, 0, yawDeg, 0f, 1f, 0f)
        Matrix.rotateM(rootMat, 0, pitchDeg, 1f, 0f, 0f)
        Matrix.rotateM(rootMat, 0, rollDeg, 0f, 0f, 1f)

        GLES20.glUseProgram(program)
        val stride = 6 * 4
        boxVbo.position(0)
        GLES20.glEnableVertexAttribArray(aPos)
        GLES20.glVertexAttribPointer(aPos, 3, GLES20.GL_FLOAT, false, stride, boxVbo)
        boxVbo.position(3)
        GLES20.glEnableVertexAttribArray(aNorm)
        GLES20.glVertexAttribPointer(aNorm, 3, GLES20.GL_FLOAT, false, stride, boxVbo)

        val flashGlow = if (shotAge in 0L..75L && !view.hideFlashes) 0.16f else 0f

        if (isPistol) {
            draw3DPistol(recoilNorm * recoilMul, skinColor, flashGlow)
            draw3DPistolGloves(reloadProgress, flashGlow)
        } else {
            draw3DRifle(
                recoilNorm = recoilNorm * recoilMul,
                accentColor = skinColor,
                isAk = isAk,
                isTan = isTan,
                isCompact = isCompact,
                isShotgun = isShotgun,
                isSniper = isSniper,
                flashGlow = flashGlow
            )
            draw3DRifleGloves(reloadProgress, isCompact, flashGlow)
        }

        GLES20.glDisableVertexAttribArray(aPos)
        GLES20.glDisableVertexAttribArray(aNorm)
    }

    private fun draw3DPistol(recoil: Float, accentColor: Int, flashGlow: Float) {
        val slideZ = recoil * 0.085f
        val rAcc = ((accentColor shr 16) and 0xFF) / 255f
        val gAcc = ((accentColor shr 8) and 0xFF) / 255f
        val bAcc = (accentColor and 0xFF) / 255f

        // Lower polymer grip & dust cover
        drawBox(0f, -0.085f, -0.02f, 0.048f, 0.14f, 0.085f, -14f, 0f, 0f, 0.11f, 0.13f, 0.16f, 0.18f)
        drawBox(0f, 0.008f, -0.15f, 0.048f, 0.032f, 0.25f, 0f, 0f, 0f, 0.14f, 0.16f, 0.20f, 0.28f)

        // Recoiling beveled top slide
        drawBox(0f, 0.048f, -0.14f + slideZ, 0.056f, 0.054f, 0.30f, 0f, 0f, 0f, 0.23f, 0.26f, 0.32f, 0.65f, flashGlow * 0.6f, flashGlow * 0.4f, 0f)
        // Copper-gold exposed barrel top & hammer (signature Light Wars contrast)
        drawBox(0f, 0.068f, -0.19f + slideZ * 0.4f, 0.030f, 0.020f, 0.12f, 0f, 0f, 0f, 0.85f, 0.60f, 0.32f, 0.85f)
        drawBox(0f, 0.025f, 0.022f, 0.024f, 0.042f, 0.028f, -20f, 0f, 0f, 0.85f, 0.60f, 0.32f, 0.85f)

        // 3-Dot Tritium Iron Sights (Rear U-notch + glowing front dot)
        drawBox(-0.020f, 0.084f, -0.008f + slideZ, 0.015f, 0.022f, 0.024f, 0f, 0f, 0f, 0.10f, 0.12f, 0.15f, 0.3f)
        drawBox(0.020f, 0.084f, -0.008f + slideZ, 0.015f, 0.022f, 0.024f, 0f, 0f, 0f, 0.10f, 0.12f, 0.15f, 0.3f)
        drawBox(-0.019f, 0.085f, 0.006f + slideZ, 0.007f, 0.007f, 0.004f, 0f, 0f, 0f, 0.4f, 0.95f, 0.65f, 0f, 0.3f, 0.85f, 0.5f)
        drawBox(0.019f, 0.085f, 0.006f + slideZ, 0.007f, 0.007f, 0.004f, 0f, 0f, 0f, 0.4f, 0.95f, 0.65f, 0f, 0.3f, 0.85f, 0.5f)
        // Front sight post in skin accent color
        drawBox(0f, 0.084f, -0.275f + slideZ * 0.4f, 0.008f, 0.022f, 0.012f, 0f, 0f, 0f, rAcc, gAcc, bAcc, 0.2f, rAcc * 0.7f, gAcc * 0.7f, bAcc * 0.7f)
    }

    private fun draw3DRifle(
        recoilNorm: Float,
        accentColor: Int,
        isAk: Boolean,
        isTan: Boolean,
        isCompact: Boolean,
        isShotgun: Boolean,
        isSniper: Boolean,
        flashGlow: Float
    ) {
        val boltKick = recoilNorm * 0.06f
        val rAcc = ((accentColor shr 16) and 0xFF) / 255f
        val gAcc = ((accentColor shr 8) and 0xFF) / 255f
        val bAcc = (accentColor and 0xFF) / 255f

        val bodyR = if (isTan) 0.58f else if (isSniper) 0.24f else 0.21f
        val bodyG = if (isTan) 0.50f else if (isSniper) 0.34f else 0.24f
        val bodyB = if (isTan) 0.38f else if (isSniper) 0.29f else 0.30f

        val len = if (isCompact) 0.40f else if (isSniper) 0.64f else 0.52f

        // Upper & lower receiver
        drawBox(0f, 0.032f, -0.14f, 0.068f, 0.072f, 0.30f, 0f, 0f, 0f, bodyR, bodyG, bodyB, 0.52f, flashGlow * 0.4f, flashGlow * 0.3f, 0f)
        // Pistol grip + stock comb
        drawBox(0f, -0.095f, -0.01f, 0.048f, 0.14f, 0.072f, -18f, 0f, 0f, 0.12f, 0.14f, 0.17f, 0.15f)
        if (isAk) {
            drawBox(0f, -0.005f, 0.09f, 0.052f, 0.078f, 0.18f, -6f, 0f, 0f, 0.48f, 0.25f, 0.12f, 0.22f)
            drawBox(0f, 0.025f, -0.36f, 0.064f, 0.062f, 0.20f, 0f, 0f, 0f, 0.50f, 0.26f, 0.12f, 0.22f)
        } else {
            drawBox(0f, 0.028f, -0.34f, 0.062f, 0.064f, len * 0.5f, 0f, 0f, 0f, bodyR * 0.85f, bodyG * 0.85f, bodyB * 0.85f, 0.45f)
        }

        // Long barrel extending toward center target
        drawBox(0f, 0.040f, -0.22f - len * 0.5f, 0.024f, 0.024f, len * 0.58f, 0f, 0f, 0f, 0.16f, 0.18f, 0.22f, 0.72f)
        if (isShotgun) {
            drawBox(0f, 0.008f, -0.44f, 0.032f, 0.030f, 0.34f, 0f, 0f, 0f, 0.13f, 0.15f, 0.19f, 0.5f)
        }

        // Top Picatinny rail + charging handle
        drawBox(0f, 0.074f, -0.22f, 0.034f, 0.014f, 0.38f, 0f, 0f, 0f, 0.11f, 0.13f, 0.17f, 0.45f)
        drawBox(0f, 0.056f, 0.02f + boltKick, 0.054f, 0.016f, 0.028f, 0f, 0f, 0f, 0.38f, 0.42f, 0.50f, 0.7f)

        // Glowing skin accent strips along receiver sides
        drawBox(-0.036f, 0.040f, -0.14f, 0.006f, 0.014f, 0.16f, 0f, 0f, 0f, rAcc, gAcc, bAcc, 0f, rAcc * 0.5f, gAcc * 0.5f, bAcc * 0.5f)
        drawBox(0.036f, 0.040f, -0.14f, 0.006f, 0.014f, 0.16f, 0f, 0f, 0f, rAcc, gAcc, bAcc, 0f, rAcc * 0.5f, gAcc * 0.5f, bAcc * 0.5f)

        // Open Transparent Reflex Red-Dot Housing (matches Light Wars f_102.jpg!)
        val ox = 0f
        val oy = 0.106f
        val oz = -0.10f
        // Base mount + side uprights + top bridge leaving the glass window completely clear!
        drawBox(ox, oy - 0.026f, oz, 0.068f, 0.014f, 0.072f, 0f, 0f, 0f, 0.14f, 0.16f, 0.21f, 0.6f)
        drawBox(ox - 0.032f, oy + 0.006f, oz, 0.009f, 0.056f, 0.055f, 0f, 0f, 0f, 0.20f, 0.23f, 0.29f, 0.6f)
        drawBox(ox + 0.032f, oy + 0.006f, oz, 0.009f, 0.056f, 0.055f, 0f, 0f, 0f, 0.20f, 0.23f, 0.29f, 0.6f)
        drawBox(ox, oy + 0.034f, oz, 0.072f, 0.009f, 0.055f, 0f, 0f, 0f, 0.24f, 0.28f, 0.34f, 0.6f)
        // Subtle blue anti-reflective glass tint + sharp glowing red dot in center of optic
        drawBox(ox, oy + 0.004f, oz, 0.054f, 0.048f, 0.004f, 0f, 0f, 0f, 0.18f, 0.55f, 0.85f, 0.2f, 0f, 0f, 0f, alpha = 0.14f)
        drawBox(ox, oy + 0.004f, oz - 0.003f, 0.006f, 0.006f, 0.002f, 0f, 0f, 0f, 1f, 0.15f, 0.25f, 0f, 1f, 0.1f, 0.25f)
    }

    private fun draw3DPistolGloves(reloadProgress: Float, flashGlow: Float) {
        val dipY = -reloadProgress * 0.16f

        // Right forearm + wrist
        drawBox(0.08f, -0.21f, 0.13f, 0.095f, 0.088f, 0.30f, -26f, -16f, -8f, 0.14f, 0.16f, 0.20f, 0.12f)
        // Right armored tactical palm + curled fingers around grip
        drawBox(0.015f, -0.09f, -0.01f, 0.082f, 0.115f, 0.105f, -14f, 0f, 0f, 0.11f, 0.13f, 0.16f, 0.22f, flashGlow * 0.3f, flashGlow * 0.2f, 0f)
        // Brushed titanium knuckle plate on right glove
        drawBox(0.045f, -0.065f, -0.025f, 0.032f, 0.048f, 0.068f, -12f, 6f, 0f, 0.58f, 0.63f, 0.72f, 0.88f)
        // Right thumb alongside slide
        drawBox(0.038f, -0.010f, -0.035f, 0.024f, 0.028f, 0.082f, 6f, 4f, 0f, 0.17f, 0.19f, 0.23f, 0.2f)

        // Left forearm + Weaver support cup glove wrapping from left
        drawBox(-0.11f, -0.22f + dipY, 0.11f, 0.092f, 0.086f, 0.30f, -24f, 18f, 10f, 0.13f, 0.15f, 0.19f, 0.12f)
        drawBox(-0.025f, -0.095f + dipY, -0.02f, 0.072f, 0.108f, 0.105f, -12f, 0f, 0f, 0.11f, 0.13f, 0.16f, 0.22f)
        // Signature brushed steel left thumb armor plate (`18_solo_hud.png` look!)
        drawBox(-0.046f, -0.040f + dipY, -0.04f, 0.026f, 0.044f, 0.065f, 8f, -10f, 0f, 0.60f, 0.65f, 0.74f, 0.90f)
        // Left thumb along receiver
        drawBox(-0.036f, 0.002f + dipY, -0.085f, 0.024f, 0.028f, 0.090f, 4f, -3f, 0f, 0.18f, 0.20f, 0.25f, 0.2f)
    }

    private fun draw3DRifleGloves(reloadProgress: Float, isCompact: Boolean, flashGlow: Float) {
        val dipY = -reloadProgress * 0.20f
        val gripZ = if (isCompact) -0.27f else -0.34f

        // Right firing arm + glove gripping rear pistol grip
        drawBox(0.085f, -0.21f, 0.14f, 0.098f, 0.090f, 0.32f, -24f, -14f, -6f, 0.14f, 0.16f, 0.20f, 0.12f)
        drawBox(0.015f, -0.095f, -0.005f, 0.082f, 0.112f, 0.098f, -16f, 0f, 0f, 0.11f, 0.13f, 0.16f, 0.22f, flashGlow * 0.25f, flashGlow * 0.2f, 0f)
        drawBox(0.046f, -0.072f, -0.015f, 0.030f, 0.046f, 0.064f, -14f, 5f, 0f, 0.56f, 0.62f, 0.70f, 0.85f)
        drawBox(0.038f, -0.015f, -0.025f, 0.022f, 0.026f, 0.074f, 8f, 0f, 0f, 0.17f, 0.19f, 0.23f, 0.2f)

        // Left forward support arm + C-clamp glove holding the handguard ahead
        drawBox(-0.14f, -0.17f + dipY, -0.06f, 0.092f, 0.086f, 0.36f, -16f, 22f, 8f, 0.13f, 0.15f, 0.19f, 0.12f)
        drawBox(-0.024f, -0.012f + dipY, gripZ, 0.084f, 0.076f, 0.115f, 0f, 0f, 0f, 0.11f, 0.13f, 0.16f, 0.22f, flashGlow * 0.3f, flashGlow * 0.2f, 0f)
        drawBox(-0.056f, -0.008f + dipY, gripZ, 0.026f, 0.042f, 0.070f, 0f, -6f, 0f, 0.58f, 0.64f, 0.72f, 0.86f)
        // Left thumb wrapping high onto handguard side
        drawBox(-0.042f, 0.038f + dipY, gripZ - 0.01f, 0.022f, 0.024f, 0.085f, 0f, 0f, 0f, 0.18f, 0.20f, 0.24f, 0.2f)
    }

    private fun drawBox(
        x: Float, y: Float, z: Float,
        sx: Float, sy: Float, sz: Float,
        rx: Float, ry: Float, rz: Float,
        r: Float, g: Float, b: Float,
        spec: Float,
        er: Float = 0f, eg: Float = 0f, eb: Float = 0f,
        alpha: Float = 1f
    ) {
        Matrix.setIdentityM(partMat, 0)
        Matrix.translateM(partMat, 0, x, y, z)
        if (ry != 0f) Matrix.rotateM(partMat, 0, ry, 0f, 1f, 0f)
        if (rx != 0f) Matrix.rotateM(partMat, 0, rx, 1f, 0f, 0f)
        if (rz != 0f) Matrix.rotateM(partMat, 0, rz, 0f, 0f, 1f)
        Matrix.scaleM(partMat, 0, sx, sy, sz)

        val worldModel = FloatArray(16)
        Matrix.multiplyMM(worldModel, 0, rootMat, 0, partMat, 0)
        Matrix.multiplyMM(mvpMat, 0, vpMat, 0, worldModel, 0)

        GLES20.glUniformMatrix4fv(uModel, 1, false, worldModel, 0)
        GLES20.glUniformMatrix4fv(uMvp, 1, false, mvpMat, 0)
        GLES20.glUniform4f(uColor, r, g, b, alpha)
        GLES20.glUniform3f(uEmissive, er, eg, eb)
        GLES20.glUniform1f(uSpec, spec)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, boxVertexCount)
    }

    private fun compileShader(type: Int, src: String): Int {
        return GLES20.glCreateShader(type).also { s ->
            GLES20.glShaderSource(s, src)
            GLES20.glCompileShader(s)
        }
    }

    private fun buildUnitCubeBuffer() {
        // 36 vertices (6 faces * 2 triangles * 3 verts), each with pos (3) + normal (3)
        val p = 0.5f
        val data = floatArrayOf(
            // Front (+Z)
            -p,-p, p, 0f,0f,1f,   p,-p, p, 0f,0f,1f,   p, p, p, 0f,0f,1f,
            -p,-p, p, 0f,0f,1f,   p, p, p, 0f,0f,1f,  -p, p, p, 0f,0f,1f,
            // Back (-Z)
             p,-p,-p, 0f,0f,-1f, -p,-p,-p, 0f,0f,-1f, -p, p,-p, 0f,0f,-1f,
             p,-p,-p, 0f,0f,-1f, -p, p,-p, 0f,0f,-1f,  p, p,-p, 0f,0f,-1f,
            // Left (-X)
            -p,-p,-p,-1f,0f,0f,  -p,-p, p,-1f,0f,0f,  -p, p, p,-1f,0f,0f,
            -p,-p,-p,-1f,0f,0f,  -p, p, p,-1f,0f,0f,  -p, p,-p,-1f,0f,0f,
            // Right (+X)
             p,-p, p, 1f,0f,0f,   p,-p,-p, 1f,0f,0f,   p, p,-p, 1f,0f,0f,
             p,-p, p, 1f,0f,0f,   p, p,-p, 1f,0f,0f,   p, p, p, 1f,0f,0f,
            // Top (+Y)
            -p, p, p, 0f,1f,0f,   p, p, p, 0f,1f,0f,   p, p,-p, 0f,1f,0f,
            -p, p, p, 0f,1f,0f,   p, p,-p, 0f,1f,0f,  -p, p,-p, 0f,1f,0f,
            // Bottom (-Y)
            -p,-p,-p, 0f,-1f,0f,  p,-p,-p, 0f,-1f,0f,  p,-p, p, 0f,-1f,0f,
            -p,-p,-p, 0f,-1f,0f,  p,-p, p, 0f,-1f,0f, -p,-p, p, 0f,-1f,0f
        )
        boxVertexCount = 36
        boxVbo = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(data)
        boxVbo.position(0)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t.coerceIn(0f, 1f)
}
