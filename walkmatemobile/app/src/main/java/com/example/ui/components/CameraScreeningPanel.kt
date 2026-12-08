package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.domain.model.AlertReason
import com.example.domain.model.DriverState
import com.example.domain.model.FaceTelemetry
import com.example.domain.model.NormalizedPoint
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDim
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.CrimsonAlarm
import com.example.ui.theme.CrimsonAlarmDim
import com.example.ui.theme.EmeraldNormal
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.vision.FaceLandmarkerAnalyzer
import java.util.Locale
import java.util.concurrent.Executors

@Composable
fun CameraScreeningPanel(
    driverState: DriverState,
    activeReason: AlertReason,
    warningCount: Int,
    telemetry: FaceTelemetry,
    tripDurationSec: Long,
    autoSosCountdownSec: Int?,
    onTelemetry: (FaceTelemetry) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var preferFrontCamera by remember { mutableStateOf(true) }
    var retryNonce by remember { mutableIntStateOf(0) }
    var isCameraBound by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            cameraError = null
            retryNonce++
        }
    }

    val stateColor = when (driverState) {
        DriverState.NORMAL -> EmeraldNormal
        DriverState.WARNING -> AmberWarning
        DriverState.ALARM, DriverState.CAMERA_OFF -> CrimsonAlarm
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember { FaceLandmarkerAnalyzer(onTelemetry = onTelemetry) }

    DisposableEffect(Unit) {
        onDispose {
            analyzer.close()
            analysisExecutor.shutdownNow()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CockpitObsidian)
            .border(
                width = if (driverState == DriverState.ALARM) 2.dp else 1.dp,
                color = if (driverState == DriverState.NORMAL) HairlineBorder else stateColor.copy(alpha = 0.85f),
                shape = RoundedCornerShape(18.dp)
            )
            .testTag("camera_screening_panel")
    ) {
        if (hasCameraPermission && cameraError == null) {
            val previewView = remember {
                PreviewView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
            }

            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize()
            )

            // Bind CameraX AFTER PreviewView is attached and cleanly unbind on dispose/switch
            DisposableEffect(lifecycleOwner, hasCameraPermission, preferFrontCamera, retryNonce) {
                var activeProvider: ProcessCameraProvider? = null
                var disposed = false

                previewView.post {
                    if (disposed) return@post
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                    cameraProviderFuture.addListener(
                        {
                            if (disposed) return@addListener
                            runCatching {
                                val cameraProvider = cameraProviderFuture.get()
                                activeProvider = cameraProvider

                                val hasFront = runCatching {
                                    cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                                }.getOrDefault(false)
                                val hasBack = runCatching {
                                    cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                                }.getOrDefault(false)

                                val selector = when {
                                    preferFrontCamera && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                                    !preferFrontCamera && hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                                    hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
                                    hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
                                    else -> CameraSelector.Builder().build()
                                }

                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }

                                val imageAnalysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also { analysis ->
                                        analysis.setAnalyzer(analysisExecutor, analyzer)
                                    }

                                cameraProvider.unbindAll()
                                // Bind Preview + ML Kit ImageAnalysis; fall back to Preview-only on constrained HALs
                                runCatching {
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        preview,
                                        imageAnalysis
                                    )
                                }.onFailure {
                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner,
                                        selector,
                                        preview
                                    )
                                }
                                isCameraBound = true
                                cameraError = null
                            }.onFailure { err ->
                                isCameraBound = false
                                cameraError = err.localizedMessage ?: "Camera could not start"
                            }
                        },
                        ContextCompat.getMainExecutor(context)
                    )
                }

                onDispose {
                    disposed = true
                    isCameraBound = false
                    runCatching { activeProvider?.unbindAll() }
                }
            }
        } else {
            // Permission prompt or camera-error retry panel
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(CockpitObsidian, AmoledBlack)
                        )
                    )
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = if (hasCameraPermission) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam,
                    contentDescription = null,
                    tint = if (hasCameraPermission) AmberWarning else EmeraldNormal,
                    modifier = Modifier.size(36.dp)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = cameraError ?: stringResource(R.string.camera_permission_needed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (!hasCameraPermission) {
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldNormal,
                            contentColor = AmoledBlack
                        ),
                        modifier = Modifier.testTag("grant_camera_button")
                    ) {
                        Text(
                            text = stringResource(R.string.grant_camera_permission),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            cameraError = null
                            preferFrontCamera = !preferFrontCamera
                            retryNonce++
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AmberWarning,
                            contentColor = AmoledBlack
                        ),
                        modifier = Modifier.testTag("retry_camera_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Retry / Switch Lens", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        // Minimal green/amber/red eye & mouth landmark HUD overlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Subtle cockpit corner reticles
            val reticleLen = 18.dp.toPx()
            val inset = 10.dp.toPx()
            val reticleColor = stateColor.copy(alpha = 0.55f)
            val reticleStroke = 2.dp.toPx()

            drawLine(reticleColor, Offset(inset, inset), Offset(inset + reticleLen, inset), reticleStroke)
            drawLine(reticleColor, Offset(inset, inset), Offset(inset, inset + reticleLen), reticleStroke)
            drawLine(reticleColor, Offset(w - inset, inset), Offset(w - inset - reticleLen, inset), reticleStroke)
            drawLine(reticleColor, Offset(w - inset, inset), Offset(w - inset, inset + reticleLen), reticleStroke)
            drawLine(reticleColor, Offset(inset, h - inset), Offset(inset + reticleLen, h - inset), reticleStroke)
            drawLine(reticleColor, Offset(inset, h - inset), Offset(inset, h - inset - reticleLen), reticleStroke)
            drawLine(reticleColor, Offset(w - inset, h - inset), Offset(w - inset - reticleLen, h - inset), reticleStroke)
            drawLine(reticleColor, Offset(w - inset, h - inset), Offset(w - inset, h - inset - reticleLen), reticleStroke)

            if (telemetry.faceDetected) {
                fun drawClosedContour(points: List<NormalizedPoint>, color: Color, strokeWidthPx: Float) {
                    if (points.size < 3) return
                    val path = Path()
                    points.forEachIndexed { idx, pt ->
                        val px = pt.x * w
                        val py = pt.y * h
                        if (idx == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                    drawPath(
                        path = path,
                        color = color,
                        style = Stroke(
                            width = strokeWidthPx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )
                    points.forEachIndexed { idx, pt ->
                        if (idx % 2 == 0) {
                            drawCircle(
                                color = color.copy(alpha = 0.9f),
                                radius = 2.dp.toPx(),
                                center = Offset(pt.x * w, pt.y * h)
                            )
                        }
                    }
                }

                val eyeStroke = 2.2.dp.toPx()
                drawClosedContour(telemetry.leftEyeContour, stateColor, eyeStroke)
                drawClosedContour(telemetry.rightEyeContour, stateColor, eyeStroke)
                drawClosedContour(telemetry.mouthContour, stateColor.copy(alpha = 0.85f), 1.8.dp.toPx())
            }
        }

        // Top-left FPS & ML Kit badge
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .clip(RoundedCornerShape(99.dp))
                .background(AmoledBlack.copy(alpha = 0.72f))
                .border(1.dp, HairlineBorder, RoundedCornerShape(99.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (telemetry.faceDetected) stateColor else if (isCameraBound) AmberWarning else CrimsonAlarm)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = when {
                    telemetry.fps > 0 -> "${telemetry.fps} FPS · ML VISION"
                    isCameraBound -> "ML VISION ACTIVE"
                    else -> "CAMERA INIT..."
                },
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                color = InkPrimary
            )
        }

        // Top-right trip elapsed duration + camera switch button
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(99.dp))
                    .background(AmoledBlack.copy(alpha = 0.72f))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(99.dp))
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Timer,
                    contentDescription = null,
                    tint = InkSecondary,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = formatDurationCompact(tripDurationSec),
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    color = InkPrimary
                )
            }

            if (hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(AmoledBlack.copy(alpha = 0.78f))
                        .border(1.dp, HairlineBorder, CircleShape)
                        .clickable {
                            cameraError = null
                            preferFrontCamera = !preferFrontCamera
                        }
                        .testTag("switch_camera_lens_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = "Switch front or rear camera",
                        tint = InkPrimary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }

        // Floating Alert Banner at bottom when WARNING, ALARM, or CAMERA_OFF is active
        AnimatedVisibility(
            visible = driverState != DriverState.NORMAL,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            val bannerBg = when (driverState) {
                DriverState.WARNING -> AmberWarningDim.copy(alpha = 0.94f)
                DriverState.ALARM, DriverState.CAMERA_OFF -> CrimsonAlarmDim.copy(alpha = 0.96f)
                DriverState.NORMAL -> CockpitObsidian
            }
            val bannerIcon = when (driverState) {
                DriverState.CAMERA_OFF -> Icons.Rounded.VideocamOff
                DriverState.ALARM -> Icons.Rounded.NotificationsActive
                else -> Icons.Rounded.Warning
            }
            val headline = when (driverState) {
                DriverState.CAMERA_OFF -> "CAMERA_OFF · Face or Eyes Not Visible"
                DriverState.WARNING -> "WARNING $warningCount / 3 · ${activeReason.title}"
                DriverState.ALARM -> "ALARM TRIGGERED · PULL OVER NOW"
                DriverState.NORMAL -> ""
            }
            val subline = when {
                driverState == DriverState.ALARM && autoSosCountdownSec != null && autoSosCountdownSec > 0 ->
                    "Auto-SOS dispatching in ${autoSosCountdownSec}s · Tap Acknowledge or Arduino Pin 2"
                driverState == DriverState.ALARM ->
                    "Tap Acknowledge & Reset or press Arduino Pin 2 RESET"
                driverState == DriverState.CAMERA_OFF ->
                    "Arduino RED_LED ON · Auto-resumes when face visible"
                else ->
                    "Voice & haptic alert active · Cooldown 3.5s"
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(bannerBg)
                    .border(1.dp, stateColor, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
                    .testTag("floating_alert_banner"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = bannerIcon,
                    contentDescription = null,
                    tint = stateColor,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = subline,
                        style = MaterialTheme.typography.bodySmall,
                        color = stateColor
                    )
                }
            }
        }
    }
}

private fun formatDurationCompact(totalSec: Long): String {
    val hrs = totalSec / 3600
    val mins = (totalSec % 3600) / 60
    val secs = totalSec % 60
    return if (hrs > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    } else {
        String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
