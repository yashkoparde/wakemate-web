package com.example.vision

import android.graphics.PointF
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.domain.model.FaceTelemetry
import com.example.domain.model.NormalizedPoint
import com.example.domain.model.NormalizedRect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.hypot

/**
 * On-device ML Kit Face Landmarker running on a background camera analysis executor.
 * Extracts eye & mouth contours, geometric EAR & MAR ratios, and 3D head pose Euler angles.
 */
class FaceLandmarkerAnalyzer(
    private val onTelemetry: (FaceTelemetry) -> Unit
) : ImageAnalysis.Analyzer {

    private val detector: FaceDetector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
            .setMinFaceSize(0.18f)
            .build()
    )

    private var frameCountWindow = 0
    private var lastFpsWindowMs = System.currentTimeMillis()
    private var currentFps = 0

    @Volatile
    private var isClosed = false

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        if (isClosed) {
            imageProxy.close()
            return
        }
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val rotation = imageProxy.imageInfo.rotationDegrees
        val uprightWidth = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
        val uprightHeight = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)

        detector.process(inputImage)
            .addOnSuccessListener { faces ->
                val now = System.currentTimeMillis()
                updateFps(now)

                val primaryFace = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                if (primaryFace == null) {
                    onTelemetry(
                        FaceTelemetry(
                            faceDetected = false,
                            eyesOccluded = true,
                            ear = 0f,
                            mar = 0f,
                            yaw = 0f,
                            pitch = 0f,
                            roll = 0f,
                            fps = currentFps,
                            timestampMs = now
                        )
                    )
                } else {
                    onTelemetry(extractTelemetry(primaryFace, uprightWidth, uprightHeight, now))
                }
            }
            .addOnFailureListener {
                // Skip failed frame without crashing analyzer pipeline
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    fun close() {
        isClosed = true
        runCatching { detector.close() }
    }

    private fun updateFps(nowMs: Long) {
        frameCountWindow++
        val elapsed = nowMs - lastFpsWindowMs
        if (elapsed >= 1000L) {
            currentFps = ((frameCountWindow * 1000L) / elapsed).toInt().coerceIn(0, 60)
            frameCountWindow = 0
            lastFpsWindowMs = nowMs
        }
    }

    private fun extractTelemetry(
        face: Face,
        width: Int,
        height: Int,
        nowMs: Long
    ): FaceTelemetry {
        val leftEyePts = face.getContour(FaceContour.LEFT_EYE)?.points.orEmpty()
        val rightEyePts = face.getContour(FaceContour.RIGHT_EYE)?.points.orEmpty()
        val upperLipTop = face.getContour(FaceContour.UPPER_LIP_TOP)?.points.orEmpty()
        val upperLipBottom = face.getContour(FaceContour.UPPER_LIP_BOTTOM)?.points.orEmpty()
        val lowerLipTop = face.getContour(FaceContour.LOWER_LIP_TOP)?.points.orEmpty()
        val lowerLipBottom = face.getContour(FaceContour.LOWER_LIP_BOTTOM)?.points.orEmpty()

        val leftOpenProb = face.leftEyeOpenProbability
        val rightOpenProb = face.rightEyeOpenProbability

        // Eyes are considered occluded if both contour and open-probability data are absent
        val eyesOccluded = (leftEyePts.size < 6 && rightEyePts.size < 6) &&
            (leftOpenProb == null && rightOpenProb == null)

        val earLeftGeo = computeEyeAspectRatio(leftEyePts)
        val earRightGeo = computeEyeAspectRatio(rightEyePts)
        val geoEar = when {
            earLeftGeo != null && earRightGeo != null -> (earLeftGeo + earRightGeo) / 2f
            earLeftGeo != null -> earLeftGeo
            earRightGeo != null -> earRightGeo
            else -> null
        }

        val probEar = when {
            leftOpenProb != null && rightOpenProb != null -> 0.08f + ((leftOpenProb + rightOpenProb) / 2f) * 0.28f
            leftOpenProb != null -> 0.08f + leftOpenProb * 0.28f
            rightOpenProb != null -> 0.08f + rightOpenProb * 0.28f
            else -> null
        }

        // Fuse geometric EAR with ML Kit eye-open probability for smooth, accurate blink & closure sensitivity
        val finalEar = when {
            geoEar != null && probEar != null -> (geoEar * 0.55f + probEar * 0.45f)
            geoEar != null -> geoEar
            probEar != null -> probEar
            else -> 0.28f
        }.coerceIn(0.04f, 0.50f)

        val finalMar = computeMouthAspectRatio(
            upperLipTop = upperLipTop,
            upperLipBottom = upperLipBottom,
            lowerLipTop = lowerLipTop,
            lowerLipBottom = lowerLipBottom
        ).coerceIn(0.0f, 0.90f)

        val w = width.coerceAtLeast(1).toFloat()
        val h = height.coerceAtLeast(1).toFloat()

        // Mirror X coordinate for front-facing camera preview
        fun List<PointF>.toNormalizedMirrored(): List<NormalizedPoint> = map { pt ->
            NormalizedPoint(
                x = (1f - (pt.x / w)).coerceIn(0f, 1f),
                y = (pt.y / h).coerceIn(0f, 1f)
            )
        }

        val mouthOutline = buildList {
            addAll(upperLipTop)
            addAll(lowerLipBottom.reversed())
        }

        val box = face.boundingBox
        val boundsNorm = NormalizedRect(
            left = (1f - (box.right / w)).coerceIn(0f, 1f),
            top = (box.top / h).coerceIn(0f, 1f),
            right = (1f - (box.left / w)).coerceIn(0f, 1f),
            bottom = (box.bottom / h).coerceIn(0f, 1f)
        )

        return FaceTelemetry(
            faceDetected = true,
            eyesOccluded = eyesOccluded,
            ear = finalEar,
            mar = finalMar,
            yaw = face.headEulerAngleY,
            pitch = face.headEulerAngleX,
            roll = face.headEulerAngleZ,
            fps = currentFps,
            leftEyeContour = leftEyePts.toNormalizedMirrored(),
            rightEyeContour = rightEyePts.toNormalizedMirrored(),
            mouthContour = mouthOutline.toNormalizedMirrored(),
            faceBoundsNormalized = boundsNorm,
            timestampMs = nowMs
        )
    }

    /**
     * ML Kit eye contour has 16 ordered points around the eye ring:
     * index 0 = outer/left corner, index 8 = inner/right corner,
     * indices 3,4,5 = upper lid, indices 13,12,11 = lower lid.
     */
    private fun computeEyeAspectRatio(points: List<PointF>): Float? {
        if (points.size < 16) return null
        val horiz = dist(points[0], points[8])
        if (horiz < 1e-3f) return null
        val v1 = dist(points[3], points[13])
        val v2 = dist(points[4], points[12])
        val v3 = dist(points[5], points[11])
        return ((v1 + v2 + v3) / (3f * horiz))
    }

    /**
     * Mouth Aspect Ratio (MAR): inner lip vertical separation divided by outer mouth width.
     */
    private fun computeMouthAspectRatio(
        upperLipTop: List<PointF>,
        upperLipBottom: List<PointF>,
        lowerLipTop: List<PointF>,
        lowerLipBottom: List<PointF>
    ): Float {
        if (upperLipTop.size < 2 || upperLipBottom.isEmpty() || lowerLipTop.isEmpty()) {
            if (upperLipTop.size >= 5 && lowerLipBottom.size >= 5) {
                val width = dist(upperLipTop.first(), upperLipTop.last())
                if (width < 1e-3f) return 0f
                val height = dist(upperLipTop[upperLipTop.size / 2], lowerLipBottom[lowerLipBottom.size / 2])
                return (height / width) * 0.55f
            }
            return 0f
        }
        val mouthWidth = dist(upperLipTop.first(), upperLipTop.last())
        if (mouthWidth < 1e-3f) return 0f

        val uMid = upperLipBottom[upperLipBottom.size / 2]
        val lMid = lowerLipTop[lowerLipTop.size / 2]
        val uLeft = upperLipBottom[upperLipBottom.size / 3]
        val lLeft = lowerLipTop[lowerLipTop.size / 3]
        val uRight = upperLipBottom[(upperLipBottom.size * 2) / 3]
        val lRight = lowerLipTop[(lowerLipTop.size * 2) / 3]

        val avgOpen = (dist(uMid, lMid) + dist(uLeft, lLeft) + dist(uRight, lRight)) / 3f
        return avgOpen / mouthWidth
    }

    private fun dist(a: PointF, b: PointF): Float = hypot(a.x - b.x, a.y - b.y)
}
