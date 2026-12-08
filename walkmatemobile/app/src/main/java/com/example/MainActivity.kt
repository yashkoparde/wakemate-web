package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.alerts.SosDispatcher
import com.example.ui.WakeMateUiEvent
import com.example.ui.WakeMateViewModel
import com.example.ui.screens.HistoryAndSettingsScreen
import com.example.ui.screens.LiveDashboardScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.WakeMateTheme

object WakeMateRoutes {
    const val SPLASH = "splash"
    const val DASHBOARD = "dashboard"
    const val HISTORY_SETTINGS = "history_settings"
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK)
        )
        setContent {
            WakeMateTheme {
                WakeMateApp()
            }
        }
    }
}

@Composable
fun WakeMateApp(
    viewModel: WakeMateViewModel = viewModel()
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val trips by viewModel.trips.collectAsStateWithLifecycle()
    val recentEvents by viewModel.recentWarningEvents.collectAsStateWithLifecycle()
    val arduinoStatus by viewModel.arduinoStatus.collectAsStateWithLifecycle()
    val discoveredHardware by viewModel.discoveredHardware.collectAsStateWithLifecycle()
    val serialLogs by viewModel.serialLogs.collectAsStateWithLifecycle()
    val isScanningBle by viewModel.isScanningBle.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is WakeMateUiEvent.LaunchAutoSos -> {
                    val openedWa = SosDispatcher.launchWhatsApp(context, event.phoneNumber, event.message)
                    if (!openedWa) {
                        SosDispatcher.launchSmsFallback(context, event.phoneNumber, event.message)
                    }
                }
                is WakeMateUiEvent.ShowBannerToast -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    NavHost(
        navController = navController,
        startDestination = WakeMateRoutes.SPLASH,
        enterTransition = { fadeIn(animationSpec = tween(280)) },
        exitTransition = { fadeOut(animationSpec = tween(240)) }
    ) {
        composable(WakeMateRoutes.SPLASH) {
            SplashScreen(
                onAttemptArduinoAutoConnect = { viewModel.attemptArduinoAutoConnect() },
                onStartLocationTracking = { viewModel.startLocationTracking() },
                onFinished = {
                    navController.navigate(WakeMateRoutes.DASHBOARD) {
                        popUpTo(WakeMateRoutes.SPLASH) { inclusive = true }
                    }
                }
            )
        }

        composable(WakeMateRoutes.DASHBOARD) {
            LiveDashboardScreen(
                uiState = uiState,
                preset = settings.sensitivityPreset,
                primarySosNumber = viewModel.primarySosNumber(),
                contacts = contacts,
                arduinoStatus = arduinoStatus,
                discoveredHardware = discoveredHardware,
                serialLogs = serialLogs,
                isScanningBle = isScanningBle,
                hasBluetoothPermissions = viewModel.hasBluetoothPermissions(),
                sosMessage = viewModel.buildCurrentSosMessage(),
                snackbarHostState = snackbarHostState,
                onTelemetry = viewModel::onFaceTelemetry,
                onAcknowledgeReset = { viewModel.acknowledgeAndReset(fromPhysicalArduino = false) },
                onOpenSosSheet = { viewModel.setSosSheetVisible(true) },
                onDismissSosSheet = { viewModel.setSosSheetVisible(false) },
                onOpenArduinoSheet = { viewModel.setArduinoSheetVisible(true) },
                onDismissArduinoSheet = { viewModel.setArduinoSheetVisible(false) },
                onRefreshHardware = viewModel::refreshHardwareDevices,
                onStartBleScan = viewModel::startBleScan,
                onConnectHardware = viewModel::connectHardware,
                onDisconnectHardware = viewModel::disconnectHardware,
                onSendTestArduinoCommand = viewModel::sendTestArduinoCommand,
                onToggleMapExpanded = viewModel::toggleMapExpanded,
                onSelectPullOverSpot = viewModel::selectPullOverSpot,
                onRefreshPullOverSpots = { lat, lng -> viewModel.refreshPullOverSpots(lat, lng) },
                onPermissionGrantedStartGps = viewModel::startLocationTracking,
                onOpenHistoryAndSettings = {
                    navController.navigate(WakeMateRoutes.HISTORY_SETTINGS)
                }
            )
        }

        composable(WakeMateRoutes.HISTORY_SETTINGS) {
            HistoryAndSettingsScreen(
                settings = settings,
                contacts = contacts,
                trips = trips,
                recentEvents = recentEvents,
                onBack = { navController.popBackStack() },
                onSetAutoSosEnabled = viewModel::setAutoSosEnabled,
                onSetAutoSosDelaySec = viewModel::setAutoSosDelaySec,
                onSetSensitivityPreset = viewModel::setSensitivityPreset,
                onAddContact = viewModel::addEmergencyContact,
                onSetPrimaryContact = viewModel::setPrimaryContact,
                onDeleteContact = viewModel::deleteEmergencyContact,
                onStartFreshTrip = viewModel::startNewTripSession,
                onClearTripHistory = viewModel::clearTripHistory
            )
        }
    }
}
