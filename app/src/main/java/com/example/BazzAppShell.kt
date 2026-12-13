package com.example

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.features.activity.ActivityScreen
import com.example.features.devices.DeviceDetailsScreen
import com.example.features.devices.DeviceDiscoveryScreen
import com.example.features.devices.DeviceManagementScreen
import com.example.features.headtracking.HeadTrackingScreen
import com.example.features.home.HomeDashboardScreen
import com.example.features.locator.LocateScreen
import com.example.features.locator.LocationHistoryScreen
import com.example.features.locator.NearbyFinderScreen
import com.example.features.onboarding.OnboardingScreen
import com.example.features.onboarding.SplashScreen
import com.example.features.settings.SettingsScreen
import com.example.features.sound.SoundStudioScreen
import com.example.features.touch.TouchStudioScreen
import com.example.ui.theme.BazzTheme
import com.example.ui.theme.DarkCardSurface
import com.example.ui.theme.DarkElevatedSurface
import com.example.ui.theme.MutedGray
import com.example.ui.theme.PureWhite

object BazzRoutes {
    const val SPLASH = "splash"
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val SOUND = "sound"
    const val LOCATE = "locate"
    const val SETTINGS = "settings"
    const val DISCOVERY = "discovery"
    const val DEVICE_DETAILS = "device_details"
    const val DEVICE_MANAGEMENT = "device_management"
    const val TOUCH = "touch"
    const val HEAD_TRACKING = "head_tracking"
    const val NEARBY_FINDER = "nearby_finder"
    const val LOCATION_HISTORY = "location_history"
    const val ACTIVITY = "activity"
}

private data class TopDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val topDestinations = listOf(
    TopDestination(BazzRoutes.HOME, "Home", Icons.Rounded.Home, Icons.Outlined.Home),
    TopDestination(BazzRoutes.SOUND, "Sound", Icons.Rounded.Equalizer, Icons.Outlined.Equalizer),
    TopDestination(BazzRoutes.LOCATE, "Locate", Icons.Rounded.Radar, Icons.Outlined.Radar),
    TopDestination(BazzRoutes.SETTINGS, "Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
)

@Composable
fun BazzAppShell(
    viewModel: BazzViewModel,
    startRoute: String = BazzRoutes.SPLASH
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val session by viewModel.session.collectAsStateWithLifecycle()
    val discovery by viewModel.discoveryState.collectAsStateWithLifecycle()
    val radar by viewModel.radarState.collectAsStateWithLifecycle()
    val compass by viewModel.compassState.collectAsStateWithLifecycle()
    val multiTarget by viewModel.multiTargetState.collectAsStateWithLifecycle()
    val livePhoneLocation by viewModel.livePhoneLocation.collectAsStateWithLifecycle()
    val locationServiceEnabled by viewModel.locationServiceEnabled.collectAsStateWithLifecycle()
    val headTracking by viewModel.headTrackingState.collectAsStateWithLifecycle()
    val eq by viewModel.eqState.collectAsStateWithLifecycle()
    val locateAudio by viewModel.activeLocateAudio.collectAsStateWithLifecycle()
    val savedDevices by viewModel.savedDevices.collectAsStateWithLifecycle()
    val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle()
    val customPresets by viewModel.customEqPresets.collectAsStateWithLifecycle()
    val touchConfig by viewModel.activeTouchConfig.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val feedback by viewModel.feedbackBanner.collectAsStateWithLifecycle()

    val navController = rememberNavController()
    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route
    val showTopChrome = currentRoute in topDestinations.map { it.route }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(feedback) {
        feedback?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearFeedback()
        }
    }

    fun navigateTopTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BazzTheme(useLightMode = settings.useLightMode) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 600.dp && showTopChrome

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (showTopChrome && !useNavigationRail) {
                        NavigationBar(
                            containerColor = Color(0xFF0C0C0E),
                            windowInsets = WindowInsets.navigationBars,
                            tonalElevation = 0.dp
                        ) {
                            topDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTopTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = PureWhite,
                                        selectedTextColor = PureWhite,
                                        unselectedIconColor = MutedGray,
                                        unselectedTextColor = MutedGray,
                                        indicatorColor = DarkElevatedSurface
                                    ),
                                    modifier = Modifier.testTag("nav_${dest.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useNavigationRail) {
                        NavigationRail(containerColor = DarkCardSurface) {
                            topDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateTopTab(dest.route) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = PureWhite,
                                        selectedTextColor = PureWhite,
                                        unselectedIconColor = MutedGray,
                                        unselectedTextColor = MutedGray,
                                        indicatorColor = DarkElevatedSurface
                                    ),
                                    modifier = Modifier.testTag("rail_${dest.route}")
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = startRoute,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable(BazzRoutes.SPLASH) {
                            SplashScreen(
                                onFinished = {
                                    val target = if (settings.onboardingCompleted) BazzRoutes.HOME else BazzRoutes.ONBOARDING
                                    navController.navigate(target) {
                                        popUpTo(BazzRoutes.SPLASH) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(BazzRoutes.ONBOARDING) {
                            OnboardingScreen(
                                permissions = permissions,
                                onPermissionsChanged = { viewModel.refreshPermissions() },
                                onFinish = {
                                    viewModel.completeOnboarding()
                                    navController.navigate(BazzRoutes.HOME) {
                                        popUpTo(BazzRoutes.ONBOARDING) { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable(BazzRoutes.HOME) {
                            HomeDashboardScreen(
                                session = session,
                                settings = settings,
                                touchConfig = touchConfig,
                                onOpenDiscovery = { navController.navigate(BazzRoutes.DISCOVERY) },
                                onOpenSettings = { navigateTopTab(BazzRoutes.SETTINGS) },
                                onOpenFind = { navigateTopTab(BazzRoutes.LOCATE) },
                                onOpenSound = { navigateTopTab(BazzRoutes.SOUND) },
                                onOpenTouch = { navController.navigate(BazzRoutes.TOUCH) },
                                onOpenHeadTracking = { navController.navigate(BazzRoutes.HEAD_TRACKING) },
                                onOpenDeviceDetails = { navController.navigate(BazzRoutes.DEVICE_DETAILS) },
                                onSelectPreviewModel = { viewModel.selectPreviewModel(it) },
                                onSelectVisualState = { viewModel.setVisualState(it) },
                                onToggleRenderMode = { viewModel.toggleRenderEngineMode() },
                                onSelectAncMode = { mode, intensity -> viewModel.selectAncMode(mode, intensity) },
                                onRenameDevice = { viewModel.setCustomDeviceNickname(it) },
                                onTogglePersonalizedVolume = { viewModel.setPersonalizedVolume(it) },
                                onToggleConversationalAwareness = { viewModel.setConversationalAwareness(it) },
                                onToggleLoudSoundReduction = { viewModel.setLoudSoundReduction(it) },
                                onToggleAutomaticEarDetection = { viewModel.setAutomaticEarDetection(it) },
                                onToggleConnectAutomatically = { viewModel.setConnectAutomatically(it) },
                                onSelectMicMode = { viewModel.setMicrophoneMode(it) },
                                onTogglePauseWhenAsleep = { viewModel.setPauseMediaWhenFallingAsleep(it) },
                                onToggleOffListeningMode = { viewModel.setOffListeningModeEnabled(it) },
                                onSelectAnswerCall = { viewModel.setAnswerCallGesture(it) },
                                onSelectMuteUnmute = { viewModel.setMuteUnmuteGesture(it) },
                                onSelectHangUp = { viewModel.setHangUpGesture(it) }
                            )
                        }

                        composable(BazzRoutes.HEAD_TRACKING) {
                            HeadTrackingScreen(
                                headGesturesEnabled = settings.headGesturesEnabled,
                                trackingState = headTracking,
                                onToggleHeadGestures = { viewModel.setHeadGesturesEnabled(it) },
                                onStartTracking = { viewModel.startHeadTracking() },
                                onStopTracking = { viewModel.stopHeadTracking() },
                                onTestGestures = { viewModel.testHeadGestures() },
                                onManualDragTest = { dx, dy -> viewModel.applyManualHeadDrag(dx, dy) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(BazzRoutes.SOUND) {
                            SoundStudioScreen(
                                session = session,
                                eqState = eq,
                                customPresets = customPresets,
                                onSelectAncMode = { mode, intensity -> viewModel.selectAncMode(mode, intensity) },
                                onToggleEq = { viewModel.setEqEnabled(it) },
                                onBandChange = { idx, db -> viewModel.setEqBand(idx, db) },
                                onApplyPreset = { viewModel.applyEqPreset(it) },
                                onResetEq = { viewModel.resetEq() },
                                onSaveCustomPreset = { viewModel.saveCustomEqPreset(it) },
                                onRenameCustomPreset = { id, name -> viewModel.renameCustomEqPreset(id, name) },
                                onDeleteCustomPreset = { viewModel.deleteCustomEqPreset(it) },
                                onBassBoostChange = { viewModel.setBassBoost(it) },
                                onSpatialChange = { viewModel.setSpatialVirtualizer(it) }
                            )
                        }

                        composable(BazzRoutes.LOCATE) {
                            LocateScreen(
                                session = session,
                                savedDevices = savedDevices,
                                radarState = radar,
                                compassState = compass,
                                multiTargetState = multiTarget,
                                livePhoneLocation = livePhoneLocation,
                                locationServiceEnabled = locationServiceEnabled,
                                activeLocateAudio = locateAudio,
                                permissions = permissions,
                                onRefreshPermissions = { viewModel.refreshPermissions() },
                                onStartRadar = { viewModel.startRadar("locate") },
                                onStopRadar = { viewModel.stopRadar("locate") },
                                onCaptureLocationNow = { viewModel.capturePhoneLocationNow() },
                                onSelectBeacon = { viewModel.trackRadarBeacon(it) },
                                onSelectTargetMode = { viewModel.selectFinderTargetMode(it) },
                                onToggleComponentFound = { viewModel.toggleComponentFound(it) },
                                onOpenNearbyFinder = { navController.navigate(BazzRoutes.NEARBY_FINDER) },
                                onOpenLastKnownLocation = { navController.navigate(BazzRoutes.LOCATION_HISTORY) },
                                onToggleLocateAudio = { viewModel.toggleLocateSound(it) }
                            )
                        }

                        composable(BazzRoutes.SETTINGS) {
                            SettingsScreen(
                                session = session,
                                settings = settings,
                                permissions = permissions,
                                onToggleLightMode = { viewModel.setUseLightMode(it) },
                                onToggleNotifications = { viewModel.setNotificationsEnabled(it) },
                                onToggleHaptics = { viewModel.setHapticsEnabled(it) },
                                onToggleLeftBehind = { viewModel.setLeftBehindAlertsEnabled(it) },
                                onToggleBackgroundMonitor = { viewModel.setBackgroundMonitoringEnabled(it) },
                                onToggleHighQualityAnim = { viewModel.setHighQualityAnimations(it) },
                                onSelectRenderMode = { viewModel.setRenderEngineMode(it) },
                                onOpenDeviceManagement = { navController.navigate(BazzRoutes.DEVICE_MANAGEMENT) },
                                onOpenDeviceDetails = { navController.navigate(BazzRoutes.DEVICE_DETAILS) },
                                onOpenLocationHistory = { navController.navigate(BazzRoutes.LOCATION_HISTORY) },
                                onOpenActivityHistory = { navController.navigate(BazzRoutes.ACTIVITY) },
                                onClearHistory = { viewModel.clearActivityHistory() },
                                onClearAllData = { viewModel.clearAllLocalData() }
                            )
                        }

                        composable(BazzRoutes.DISCOVERY) {
                            DeviceDiscoveryScreen(
                                discoveryState = discovery,
                                savedDevices = savedDevices,
                                permissions = permissions,
                                onRefreshPermissions = { viewModel.refreshPermissions() },
                                onStartScan = { viewModel.startDiscoveryScan() },
                                onStopScan = { viewModel.stopDiscoveryScan() },
                                onPairDevice = { addr, name -> viewModel.pairDevice(addr, name) },
                                onConnectDevice = { addr, name -> viewModel.connectDevice(addr, name) },
                                onSelectSupportedPreview = { viewModel.selectPreviewModel(it) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(BazzRoutes.DEVICE_DETAILS) {
                            DeviceDetailsScreen(
                                session = session,
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(BazzRoutes.DEVICE_MANAGEMENT) {
                            DeviceManagementScreen(
                                session = session,
                                savedDevices = savedDevices,
                                onOpenDiscovery = { navController.navigate(BazzRoutes.DISCOVERY) },
                                onConnectDevice = { addr, name ->
                                    viewModel.connectDevice(addr, name)
                                    navController.popBackStack()
                                },
                                onForgetDevice = { viewModel.forgetSavedDevice(it) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(BazzRoutes.TOUCH) {
                            TouchStudioScreen(
                                session = session,
                                savedConfig = touchConfig,
                                onUpdateGesture = { left, gesture, action ->
                                    viewModel.updateTouchGesture(left, gesture, action)
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(BazzRoutes.NEARBY_FINDER) {
                            NearbyFinderScreen(
                                session = session,
                                savedDevices = savedDevices,
                                radarState = radar,
                                compassState = compass,
                                multiTargetState = multiTarget,
                                livePhoneLocation = livePhoneLocation,
                                locationServiceEnabled = locationServiceEnabled,
                                activeLocateAudio = locateAudio,
                                permissions = permissions,
                                onRefreshPermissions = { viewModel.refreshPermissions() },
                                onStartRadar = { viewModel.startRadar("precision_finder") },
                                onStopRadar = { viewModel.stopRadar("precision_finder") },
                                onResetSweep = { viewModel.resetPrecisionCompass() },
                                onSelectTargetMode = { viewModel.selectFinderTargetMode(it) },
                                onToggleComponentFound = { viewModel.toggleComponentFound(it) },
                                onToggleLocateAudio = { viewModel.toggleLocateSound(it) },
                                onAlignmentHaptic = { strong -> viewModel.triggerAlignmentHaptic(strong) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(BazzRoutes.LOCATION_HISTORY) {
                            LocationHistoryScreen(
                                session = session,
                                savedDevices = savedDevices,
                                livePhoneLocation = livePhoneLocation,
                                locationServiceEnabled = locationServiceEnabled,
                                permissions = permissions,
                                onRefreshPermissions = { viewModel.refreshPermissions() },
                                onStartLiveLocation = { viewModel.startLiveLocationOnly() },
                                onStopLiveLocation = { viewModel.stopLiveLocationOnly() },
                                onCaptureNow = { viewModel.capturePhoneLocationNow() },
                                onOpenPrecisionArrow = { navController.navigate(BazzRoutes.NEARBY_FINDER) },
                                onBack = { navController.popBackStack() }
                            )
                        }

                        composable(BazzRoutes.ACTIVITY) {
                            ActivityScreen(
                                logs = activityLogs,
                                onDeleteLog = { viewModel.deleteActivityLog(it) },
                                onClearAll = { viewModel.clearActivityHistory() },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
