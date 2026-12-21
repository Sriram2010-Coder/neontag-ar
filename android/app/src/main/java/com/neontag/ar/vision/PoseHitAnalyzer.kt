package com.neontag.ar.vision

import android.graphics.Bitmap
import android.graphics.Color
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import java.util.concurrent.atomic.AtomicBoolean

class PoseHitAnalyzer(
    private val getOverlaySize: () -> Pair<Float, Float>,
    private val onHumansDetected: (List<DetectedHuman>) -> Unit
) : ImageAnalysis.Analyzer {

    private val options = PoseDetectorOptions.Builder()
        .setDetectorMode(PoseDetectorOptions.STREAM_MODE)
        .build()

    private val detector = PoseDetection.getClient(options)
    private val isBusy = AtomicBoolean(false)

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null || !isBusy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        val rotationDeg = imageProxy.imageInfo.rotationDegrees
        val inputImage = InputImage.fromMediaImage(mediaImage, rotationDeg)
        val (overlayW, overlayH) = getOverlaySize()
        val imgW = if (rotationDeg == 90 || rotationDeg == 270) imageProxy.height else imageProxy.width
        val imgH = if (rotationDeg == 90 || rotationDeg == 270) imageProxy.width else imageProxy.height

        // Sample bitmap if available for torso shirt color
        val bitmap = runCatching { imageProxy.toBitmap() }.getOrNull()

        detector.process(inputImage)
            .addOnSuccessListener { pose ->
                val detected = poseToDetectedHuman(pose, imgW.toFloat(), imgH.toFloat(), overlayW, overlayH, bitmap)
                onHumansDetected(if (detected != null) listOf(detected) else emptyList())
            }
            .addOnFailureListener {
                onHumansDetected(emptyList())
            }
            .addOnCompleteListener {
                bitmap?.recycle()
                isBusy.set(false)
                imageProxy.close()
            }
    }

    private fun poseToDetectedHuman(
        pose: Pose,
        imgW: Float,
        imgH: Float,
        overlayW: Float,
        overlayH: Float,
        bitmap: Bitmap?
    ): DetectedHuman? {
        val landmarks = pose.allPoseLandmarks
        // Anti-false-hit guard (fixes review complaints about hands/clothing/objects triggering kills)
        if (landmarks.size < 6 || imgW <= 0f || imgH <= 0f || overlayW <= 0f || overlayH <= 0f) {
            return null
        }

        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var maxY = Float.MIN_VALUE
        var confSum = 0f

        for (lm in landmarks) {
            minX = minOf(minX, lm.position.x)
            minY = minOf(minY, lm.position.y)
            maxX = maxOf(maxX, lm.position.x)
            maxY = maxOf(maxY, lm.position.y)
            confSum += lm.inFrameLikelihood
        }

        val avgConfidence = confSum / landmarks.size
        if (avgConfidence < 0.50f) return null

        val scaleX = overlayW / imgW
        val scaleY = overlayH / imgH
        val box = BoundingBox(
            left = (minX * scaleX).coerceIn(0f, overlayW),
            top = (minY * scaleY).coerceIn(0f, overlayH),
            right = (maxX * scaleX).coerceIn(0f, overlayW),
            bottom = (maxY * scaleY).coerceIn(0f, overlayH)
        )
        // Reject tiny noise boxes and full-screen close-up hand blocking the lens
        if (box.width < 48f || box.height < 110f) return null
        if (box.width > overlayW * 0.92f && box.height > overlayH * 0.92f) return null

        val headBox = computeHeadBox(pose, scaleX, scaleY, overlayW, overlayH)
        val torsoBox = computeTorsoBox(pose, scaleX, scaleY, overlayW, overlayH)
        val torsoRgb = sampleTorsoColor(pose, bitmap, imgW, imgH)
        return DetectedHuman(
            id = "pose_target",
            box = box,
            torsoColorRgb = torsoRgb,
            confidence = avgConfidence,
            headBox = headBox,
            torsoBox = torsoBox
        )
    }

    private fun computeHeadBox(
        pose: Pose,
        scaleX: Float,
        scaleY: Float,
        overlayW: Float,
        overlayH: Float
    ): BoundingBox? {
        val headLandmarks = listOfNotNull(
            pose.getPoseLandmark(PoseLandmark.NOSE),
            pose.getPoseLandmark(PoseLandmark.LEFT_EYE),
            pose.getPoseLandmark(PoseLandmark.RIGHT_EYE),
            pose.getPoseLandmark(PoseLandmark.LEFT_EAR),
            pose.getPoseLandmark(PoseLandmark.RIGHT_EAR)
        )
        if (headLandmarks.isEmpty()) return null
        val minX = headLandmarks.minOf { it.position.x } * scaleX
        val maxX = headLandmarks.maxOf { it.position.x } * scaleX
        val minY = headLandmarks.minOf { it.position.y } * scaleY
        val maxY = headLandmarks.maxOf { it.position.y } * scaleY
        val pad = ((maxX - minX).coerceAtLeast(24f)) * 0.45f
        return BoundingBox(
            left = (minX - pad).coerceIn(0f, overlayW),
            top = (minY - pad * 1.15f).coerceIn(0f, overlayH),
            right = (maxX + pad).coerceIn(0f, overlayW),
            bottom = (maxY + pad * 0.85f).coerceIn(0f, overlayH)
        )
    }

    private fun computeTorsoBox(
        pose: Pose,
        scaleX: Float,
        scaleY: Float,
        overlayW: Float,
        overlayH: Float
    ): BoundingBox? {
        val torsoLandmarks = listOfNotNull(
            pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER),
            pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER),
            pose.getPoseLandmark(PoseLandmark.LEFT_HIP),
            pose.getPoseLandmark(PoseLandmark.RIGHT_HIP)
        )
        if (torsoLandmarks.size < 2) return null
        val minX = torsoLandmarks.minOf { it.position.x } * scaleX
        val maxX = torsoLandmarks.maxOf { it.position.x } * scaleX
        val minY = torsoLandmarks.minOf { it.position.y } * scaleY
        val maxY = torsoLandmarks.maxOf { it.position.y } * scaleY
        val padX = ((maxX - minX).coerceAtLeast(28f)) * 0.14f
        return BoundingBox(
            left = (minX - padX).coerceIn(0f, overlayW),
            top = minY.coerceIn(0f, overlayH),
            right = (maxX + padX).coerceIn(0f, overlayW),
            bottom = maxY.coerceIn(0f, overlayH)
        )
    }

    private fun sampleTorsoColor(pose: Pose, bitmap: Bitmap?, imgW: Float, imgH: Float): Int {
        if (bitmap == null) return 0xFF00E5FF.toInt()
        val lShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)
        val rShoulder = pose.getPoseLandmark(PoseLandmark.RIGHT_SHOULDER)
        val lHip = pose.getPoseLandmark(PoseLandmark.LEFT_HIP)
        val rHip = pose.getPoseLandmark(PoseLandmark.RIGHT_HIP)

        val cx: Float
        val cy: Float
        if (lShoulder != null && rShoulder != null && lHip != null && rHip != null) {
            cx = (lShoulder.position.x + rShoulder.position.x + lHip.position.x + rHip.position.x) / 4f
            cy = (lShoulder.position.y + rShoulder.position.y + lHip.position.y + rHip.position.y) / 4f
        } else {
            cx = imgW * 0.5f
            cy = imgH * 0.5f
        }

        val px = cx.toInt().coerceIn(0, bitmap.width - 1)
        val py = cy.toInt().coerceIn(0, bitmap.height - 1)
        return runCatching { bitmap.getPixel(px, py) }.getOrDefault(Color.CYAN)
    }

    fun close() {
        detector.close()
    }
}
