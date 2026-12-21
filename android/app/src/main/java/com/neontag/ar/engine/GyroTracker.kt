package com.neontag.ar.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

data class Orientation3DoF(
    val yawDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float
)

data class Pose6DoF(
    val yawDeg: Float,
    val pitchDeg: Float,
    val rollDeg: Float,
    val posX: Float = 0f, // meters (world-space horizontal X)
    val posY: Float = 0f, // meters (world-space depth/forward Y)
    val posZ: Float = 0f  // meters (world-space vertical Z)
) {
    fun toOrientation(): Orientation3DoF = Orientation3DoF(yawDeg, pitchDeg, rollDeg)
}

data class ProjectedPoint(
    val x: Float,
    val y: Float,
    val inFront: Boolean,
    val distanceMeters: Float = 5f,
    val angleOffsetDeg: Float = 0f
)

object GyroMath {
    fun normalizeAngle360(deg: Float): Float {
        var r = deg % 360f
        if (r < 0f) r += 360f
        return r
    }

    fun shortestAngleDiffDeg(targetDeg: Float, currentDeg: Float): Float {
        var diff = (targetDeg - currentDeg) % 360f
        if (diff > 180f) diff -= 360f
        if (diff < -180f) diff += 360f
        return diff
    }

    fun smoothAngleDeg(currentDeg: Float, targetDeg: Float, alpha: Float): Float {
        val diff = shortestAngleDiffDeg(targetDeg, currentDeg)
        return normalizeAngle360(currentDeg + diff * alpha)
    }

    fun projectSphericalToScreen(
        targetYawDeg: Float,
        targetPitchDeg: Float,
        playerYawDeg: Float,
        playerPitchDeg: Float,
        fovHorizontalDeg: Float,
        fovVerticalDeg: Float,
        screenWidthPx: Float,
        screenHeightPx: Float
    ): ProjectedPoint {
        val dYaw = shortestAngleDiffDeg(targetYawDeg, playerYawDeg)
        val dPitch = targetPitchDeg - playerPitchDeg
        val inFront = abs(dYaw) <= fovHorizontalDeg * 0.65f && abs(dPitch) <= fovVerticalDeg * 0.65f
        val x = (screenWidthPx * 0.5f) + (dYaw / (fovHorizontalDeg * 0.5f)) * (screenWidthPx * 0.5f)
        val y = (screenHeightPx * 0.5f) - (dPitch / (fovVerticalDeg * 0.5f)) * (screenHeightPx * 0.5f)
        return ProjectedPoint(x = x, y = y, inFront = inFront, angleOffsetDeg = dYaw)
    }

    /**
     * Full 6DoF projection of a target at spherical (targetYawDeg, targetPitchDeg, distanceMeters)
     * relative to the player's 6DoF pose (orientation + translational offset posX/posY/posZ).
     * Stepping sideways or closer produces true perspective parallax and distance scaling!
     */
    fun project6DoFToScreen(
        targetYawDeg: Float,
        targetPitchDeg: Float,
        targetDistanceMeters: Float,
        pose: Pose6DoF,
        fovHorizontalDeg: Float,
        fovVerticalDeg: Float,
        screenWidthPx: Float,
        screenHeightPx: Float
    ): ProjectedPoint {
        // Convert target spherical coordinates into world-space XYZ (Y = forward at yaw=0, X = right, Z = up)
        val yawRad = Math.toRadians(targetYawDeg.toDouble())
        val pitchRad = Math.toRadians(targetPitchDeg.toDouble())
        val cosP = kotlin.math.cos(pitchRad)
        val tx = (targetDistanceMeters * cosP * kotlin.math.sin(yawRad)).toFloat()
        val ty = (targetDistanceMeters * cosP * kotlin.math.cos(yawRad)).toFloat()
        val tz = (targetDistanceMeters * kotlin.math.sin(pitchRad)).toFloat()

        // Delta from player's 6DoF translated position
        val dx = tx - pose.posX
        val dy = ty - pose.posY
        val dz = tz - pose.posZ

        val horizDist = hypot(dx, dy).coerceAtLeast(0.05f)
        val actualDist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1.2f)

        val relYawDeg = normalizeAngle360(Math.toDegrees(atan2(dx.toDouble(), dy.toDouble())).toFloat())
        val relPitchDeg = Math.toDegrees(atan2(dz.toDouble(), horizDist.toDouble())).toFloat()

        val dYaw = shortestAngleDiffDeg(relYawDeg, pose.yawDeg)
        val dPitch = relPitchDeg - pose.pitchDeg
        val inFront = abs(dYaw) <= fovHorizontalDeg * 0.65f && abs(dPitch) <= fovVerticalDeg * 0.65f
        val x = (screenWidthPx * 0.5f) + (dYaw / (fovHorizontalDeg * 0.5f)) * (screenWidthPx * 0.5f)
        val y = (screenHeightPx * 0.5f) - (dPitch / (fovVerticalDeg * 0.5f)) * (screenHeightPx * 0.5f)

        return ProjectedPoint(
            x = x,
            y = y,
            inFront = inFront,
            distanceMeters = actualDist,
            angleOffsetDeg = dYaw
        )
    }

    /**
     * Computes rear-camera look direction directly from rotation matrix R (3x3 row-major).
     * Rear camera points along device -Z = (0, 0, -1), so world forward is:
     *   fx = -R[2], fy = -R[5], fz = -R[8]
     */
    fun computeCameraForwardOrientation(r: FloatArray): Orientation3DoF {
        val fx = -r[2]
        val fy = -r[5]
        val fz = (-r[8]).coerceIn(-1f, 1f)

        val yawRad = atan2(fx.toDouble(), fy.toDouble())
        val yawDeg = normalizeAngle360(Math.toDegrees(yawRad).toFloat())

        val pitchRad = asin(fz.toDouble())
        val pitchDeg = Math.toDegrees(pitchRad).toFloat()

        val rollRad = atan2(r[0].toDouble(), r[3].toDouble())
        val rollDeg = Math.toDegrees(rollRad).toFloat()

        return Orientation3DoF(yawDeg = yawDeg, pitchDeg = pitchDeg, rollDeg = rollDeg)
    }

    fun computeOrientationFromRotationMatrix(r: FloatArray): Orientation3DoF {
        return computeCameraForwardOrientation(r)
    }
}

/**
 * Non-ARCore 6DoF Tracker:
 * - 3DoF Rotation: TYPE_GAME_ROTATION_VECTOR (camera-forward -Z vector, gimbal-lock free, smoothed)
 * - 3DoF Translation: TYPE_LINEAR_ACCELERATION (deadzone + velocity damping + drift recentering)
 */
class GyroTracker(
    context: Context,
    private val smoothingAlpha: Float = 0.28f,
    private val onPoseChanged: ((Pose6DoF) -> Unit)? = null,
    private val onOrientationChanged: (Orientation3DoF) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gameRotationSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val linearAccelSensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)

    private val rotationMatrix = FloatArray(9)
    private var hasInitialSample = false

    // 3DoF translational state (clamped to +/-2.5m play bubble so non-ARCore tracking never drifts away)
    private var velX = 0f
    private var velY = 0f
    private var velZ = 0f
    private var posX = 0f
    private var posY = 0f
    private var posZ = 0f
    private var lastAccelTimestampNs = 0L

    val has6DoF: Boolean get() = gameRotationSensor != null && linearAccelSensor != null

    var latestOrientation: Orientation3DoF = Orientation3DoF(0f, 0f, 0f)
        private set

    var latestPose: Pose6DoF = Pose6DoF(0f, 0f, 0f)
        private set

    fun start() {
        hasInitialSample = false
        velX = 0f; velY = 0f; velZ = 0f
        posX = 0f; posY = 0f; posZ = 0f
        lastAccelTimestampNs = 0L

        gameRotationSensor?.let {
            sensorManager.registerListener(this, it, 16_667)
        }
        linearAccelSensor?.let {
            sensorManager.registerListener(this, it, 16_667)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    fun recenterTranslation() {
        velX = 0f; velY = 0f; velZ = 0f
        posX = 0f; posY = 0f; posZ = 0f
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                val raw = GyroMath.computeCameraForwardOrientation(rotationMatrix)
                val smoothed = if (!hasInitialSample) {
                    hasInitialSample = true
                    raw
                } else {
                    Orientation3DoF(
                        yawDeg = GyroMath.smoothAngleDeg(latestOrientation.yawDeg, raw.yawDeg, smoothingAlpha),
                        pitchDeg = latestOrientation.pitchDeg + (raw.pitchDeg - latestOrientation.pitchDeg) * smoothingAlpha,
                        rollDeg = latestOrientation.rollDeg + (raw.rollDeg - latestOrientation.rollDeg) * smoothingAlpha
                    )
                }
                latestOrientation = smoothed
                val pose = Pose6DoF(
                    yawDeg = smoothed.yawDeg,
                    pitchDeg = smoothed.pitchDeg,
                    rollDeg = smoothed.rollDeg,
                    posX = posX,
                    posY = posY,
                    posZ = posZ
                )
                latestPose = pose
                onOrientationChanged(smoothed)
                onPoseChanged?.invoke(pose)
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (lastAccelTimestampNs == 0L) {
                    lastAccelTimestampNs = event.timestamp
                    return
                }
                val dt = ((event.timestamp - lastAccelTimestampNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastAccelTimestampNs = event.timestamp

                // Transform device-space linear accel into world space via latest rotation matrix
                val axDev = deadzone(event.values[0], 0.18f)
                val ayDev = deadzone(event.values[1], 0.18f)
                val azDev = deadzone(event.values[2], 0.18f)

                val axWorld = rotationMatrix[0] * axDev + rotationMatrix[1] * ayDev + rotationMatrix[2] * azDev
                val ayWorld = rotationMatrix[3] * axDev + rotationMatrix[4] * ayDev + rotationMatrix[5] * azDev
                val azWorld = rotationMatrix[6] * axDev + rotationMatrix[7] * ayDev + rotationMatrix[8] * azDev

                // Integrate with strong velocity damping + gentle spring-back to kill accelerometer drift
                val damp = 0.86f
                velX = (velX + axWorld * dt) * damp
                velY = (velY + ayWorld * dt) * damp
                velZ = (velZ + azWorld * dt) * damp

                posX = (posX + velX * dt * 2.4f).coerceIn(-2.2f, 2.2f) * 0.992f
                posY = (posY + velY * dt * 2.4f).coerceIn(-2.2f, 2.2f) * 0.992f
                posZ = (posZ + velZ * dt * 1.8f).coerceIn(-1.2f, 1.2f) * 0.992f

                val pose = Pose6DoF(
                    yawDeg = latestOrientation.yawDeg,
                    pitchDeg = latestOrientation.pitchDeg,
                    rollDeg = latestOrientation.rollDeg,
                    posX = posX,
                    posY = posY,
                    posZ = posZ
                )
                latestPose = pose
                onPoseChanged?.invoke(pose)
            }
        }
    }

    private fun deadzone(v: Float, threshold: Float): Float = if (abs(v) < threshold) 0f else v

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
