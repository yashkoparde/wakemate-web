package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.EmeraldNormal
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

private data class InitStepRow(
    val title: String,
    val detail: String,
    val icon: ImageVector
)

/**
 * #000000 AMOLED Black Splash Screen.
 * Sequentially initializes:
 * 1. Camera permission
 * 2. ML Face Landmarker model
 * 3. Location permission
 * 4. Auto-connect last Arduino (USB / BLE)
 */
@Composable
fun SplashScreen(
    onAttemptArduinoAutoConnect: suspend () -> Boolean,
    onStartLocationTracking: () -> Unit,
    onFinished: () -> Unit
) {
    val context = LocalContext.current

    var currentStepIndex by remember { mutableIntStateOf(0) }
    var statusCaption by remember { mutableStateOf("Initializing camera screening...") }
    var arduinoNote by remember { mutableStateOf("Checking USB OTG & last paired BLE") }

    // Deferred gates to await Android runtime permission dialogs cleanly in sequence
    val cameraGate = remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val locationGate = remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        cameraGate.value?.complete(granted)
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.any { it }
        locationGate.value?.complete(granted)
    }

    LaunchedEffect(Unit) {
        // Step 1: Camera permission
        currentStepIndex = 0
        statusCaption = "Verifying front-camera access..."
        val hasCamera = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            val gate = CompletableDeferred<Boolean>()
            cameraGate.value = gate
            cameraLauncher.launch(Manifest.permission.CAMERA)
            gate.await()
        } else {
            delay(280L)
        }

        // Step 2: ML Kit Face Landmarker warm-up
        currentStepIndex = 1
        statusCaption = "Loading on-device ML Face Landmarker..."
        runCatching {
            val warmup = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .build()
            )
            warmup.close()
        }
        delay(350L)

        // Step 3: Location permission
        currentStepIndex = 2
        statusCaption = "Activating live GPS & pull-over radar..."
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            val gate = CompletableDeferred<Boolean>()
            locationGate.value = gate
            locationLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            val granted = gate.await()
            if (granted) onStartLocationTracking()
        } else {
            onStartLocationTracking()
            delay(280L)
        }

        // Step 4: Auto-connect last Arduino (USB OTG / BLE)
        currentStepIndex = 3
        statusCaption = "Probing Arduino USB OTG & Bluetooth link..."
        val linked = runCatching { onAttemptArduinoAutoConnect() }.getOrDefault(false)
        arduinoNote = if (linked) "Hardware link initiated" else "Standby — tap pill anytime to link"
        delay(380L)

        currentStepIndex = 4
        statusCaption = "Cockpit ready"
        delay(260L)
        onFinished()
    }

    val targetProgress = (currentStepIndex / 4f).coerceIn(0.08f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "splash_progress"
    )

    val pulseTransition = rememberInfiniteTransition(label = "splash_pulse")
    val dotAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "dot_alpha"
    )

    val steps = remember(arduinoNote) {
        listOf(
            InitStepRow("Camera Screening", "Front camera access", Icons.Rounded.Videocam),
            InitStepRow("ML Face Landmarker", "On-device EAR · MAR · Head Pose", Icons.Rounded.Memory),
            InitStepRow("Live GPS Radar", "1 km Overpass pull-over finder", Icons.Rounded.MyLocation),
            InitStepRow("Arduino Telemetry", arduinoNote, Icons.Rounded.Usb)
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AmoledBlack)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            EmeraldNormal.copy(alpha = 0.14f),
                            CyanTelemetry.copy(alpha = 0.05f),
                            Color.Transparent
                        ),
                        center = center.copy(y = size.height * 0.36f),
                        radius = size.minDimension * 0.65f
                    )
                )
            }
            .statusBarsPadding()
            .padding(horizontal = 28.dp)
            .testTag("splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Minimalist WakeMate wordmark + pulsing status dot
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .alpha(dotAlpha)
                        .clip(CircleShape)
                        .background(EmeraldNormal)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displayLarge,
                    color = InkPrimary,
                    letterSpacing = (-1.2).sp
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(R.string.tagline_cockpit),
                style = MaterialTheme.typography.labelSmall,
                color = CyanTelemetry,
                letterSpacing = 2.0.sp
            )

            Spacer(modifier = Modifier.height(36.dp))

            // Linear progress bar
            LinearProgressIndicator(
                progress = { animatedProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .testTag("splash_progress_bar"),
                color = EmeraldNormal,
                trackColor = HairlineBorder,
                strokeCap = StrokeCap.Round
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = statusCaption,
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
                Text(
                    text = "${(animatedProgress * 100).toInt()}%",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldNormal
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Sequential boot checklist card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(CockpitObsidian)
                    .border(1.dp, HairlineBorder, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                steps.forEachIndexed { idx, step ->
                    val isDone = currentStepIndex > idx
                    val isActive = currentStepIndex == idx
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = step.icon,
                            contentDescription = null,
                            tint = when {
                                isDone -> EmeraldNormal
                                isActive -> CyanTelemetry
                                else -> InkMuted
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isDone || isActive) InkPrimary else InkMuted
                            )
                            Text(
                                text = step.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isActive) InkSecondary else InkMuted
                            )
                        }
                        Icon(
                            imageVector = if (isDone) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = if (isDone) "Ready" else "Pending",
                            tint = when {
                                isDone -> EmeraldNormal
                                isActive -> CyanTelemetry
                                else -> HairlineBorder
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
