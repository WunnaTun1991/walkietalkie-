package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.SettingsInputAntenna
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.Radio
import androidx.compose.material.icons.outlined.SettingsInputAntenna
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.PresenceStatus
import com.example.data.model.UiState
import com.example.data.repository.SettingsPreferences
import com.example.data.repository.WalkieRepository
import com.example.service.WalkieTalkieService
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.signOutUser
import com.example.ui.components.Base64Avatar
import com.example.ui.screens.ChannelsScreen
import com.example.ui.screens.FriendsScreen
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.screens.RadioHomeScreen
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ShweDagonGold
import com.example.ui.theme.ShweDagonPttTheme
import com.example.ui.theme.TacticalSurface
import com.example.ui.theme.TacticalSurfaceElevated
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.WalkieViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

private enum class NavRoute(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    RADIO("radio", "Radio", Icons.Filled.Radio, Icons.Outlined.Radio),
    CHANNELS("channels", "Channels", Icons.Filled.SettingsInputAntenna, Icons.Outlined.SettingsInputAntenna),
    FRIENDS("friends", "Friends", Icons.Filled.Group, Icons.Outlined.Group),
    PROFILE("profile", "Settings", Icons.Filled.ManageAccounts, Icons.Outlined.ManageAccounts)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShweDagonPttTheme {
                AppContent()
            }
        }
    }
}

@Composable
private fun AppContent() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }
    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            MainWalkieApp(currentUserId = user.uid)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainWalkieApp(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: WalkieViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                WalkieViewModel(
                    repository = WalkieRepository(db),
                    prefs = SettingsPreferences(app),
                    currentUserId = currentUserId
                )
            }
        }
    )

    val accountState by viewModel.userAccountState.collectAsStateWithLifecycle()
    val userAccount = (accountState as? UiState.Success)?.data
    val channelsState by viewModel.channelsState.collectAsStateWithLifecycle()
    val activeChannel by viewModel.activeChannel.collectAsStateWithLifecycle()
    val messagesState by viewModel.messagesState.collectAsStateWithLifecycle()
    val joinRequests by viewModel.joinRequests.collectAsStateWithLifecycle()
    val allFriends by viewModel.allFriendEntries.collectAsStateWithLifecycle()
    val lookedUpProfile by viewModel.lookedUpProfile.collectAsStateWithLifecycle()
    val isTransmitting by viewModel.isTransmitting.collectAsStateWithLifecycle()
    val serviceTransmitting by viewModel.serviceTransmitting.collectAsStateWithLifecycle()
    val speakingElapsedMs by viewModel.speakingElapsedMs.collectAsStateWithLifecycle()
    val micLevel by viewModel.micLevel.collectAsStateWithLifecycle()
    val speakerLevel by viewModel.speakerLevel.collectAsStateWithLifecycle()
    val incomingSpeakerLabel by viewModel.incomingSpeakerLabel.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusBanner()
        }
    }

    // Request runtime permissions (RECORD_AUDIO & POST_NOTIFICATIONS on Android 13+)
    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
        onResult = { /* Service refreshes on next interaction */ }
    )

    LaunchedEffect(Unit) {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed.toTypedArray())
        }
    }

    // Keep Foreground Service alive for instant auto-playback & Notification PTT
    val presence = PresenceStatus.fromRaw(userAccount?.presenceStatus)
    LaunchedEffect(currentUserId, presence) {
        if (presence == PresenceStatus.OFFLINE) {
            WalkieTalkieService.stop(context)
        } else {
            WalkieTalkieService.startOrRefresh(context)
        }
    }

    val pendingFriendCount = allFriends.count {
        it.friendship.status == "pending" && it.friendship.recipientId == currentUserId
    }
    val pendingJoinCount = joinRequests.size

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: NavRoute.RADIO.route

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier
                .fillMaxSize()
                .background(ObsidianBg),
            containerColor = ObsidianBg,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = "ShweDagon Walkie Talkie",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = ShweDagonGold
                        )
                    },
                    actions = {
                        Box(modifier = Modifier.padding(end = 12.dp)) {
                            Base64Avatar(
                                photoBase64 = userAccount?.photoBase64 ?: "",
                                displayName = userAccount?.displayName ?: "R",
                                size = 34.dp,
                                presence = presence
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = TacticalSurface
                    )
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = TacticalSurface) {
                        NavRoute.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val badgeCount = when (dest) {
                                NavRoute.FRIENDS -> pendingFriendCount
                                NavRoute.CHANNELS -> pendingJoinCount
                                else -> 0
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (badgeCount > 0) {
                                                Badge { Text("$badgeCount") }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    }
                                },
                                label = { Text(dest.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ShweDagonGold,
                                    selectedTextColor = ShweDagonGold,
                                    indicatorColor = TacticalSurfaceElevated,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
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
                if (useRail) {
                    NavigationRail(containerColor = TacticalSurface) {
                        NavRoute.entries.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = { Text(dest.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = ShweDagonGold,
                                    selectedTextColor = ShweDagonGold,
                                    indicatorColor = TacticalSurfaceElevated,
                                    unselectedIconColor = TextSecondary,
                                    unselectedTextColor = TextSecondary
                                )
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = NavRoute.RADIO.route,
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .fillMaxSize()
                    ) {
                        composable(NavRoute.RADIO.route) {
                            RadioHomeScreen(
                                currentUserId = currentUserId,
                                userAccount = userAccount,
                                channelsState = channelsState,
                                activeChannel = activeChannel,
                                messagesState = messagesState,
                                isTransmitting = isTransmitting,
                                serviceTransmitting = serviceTransmitting,
                                speakingElapsedMs = speakingElapsedMs,
                                micLevel = micLevel,
                                speakerLevel = speakerLevel,
                                incomingSpeakerLabel = incomingSpeakerLabel,
                                onSelectPresence = { viewModel.setPresenceStatus(it) },
                                onSelectChannel = { viewModel.selectChannel(it) },
                                onStartPtt = { viewModel.startPttTransmission() },
                                onStopPtt = { viewModel.stopPttTransmission() },
                                onTogglePtt = { viewModel.togglePttTransmission() },
                                onSendText = { viewModel.sendTextMessage(it) },
                                onSendPhoto = { cap, b64 -> viewModel.sendPhotoMessage(cap, b64) },
                                onReplayVoice = { viewModel.replayVoiceMessage(it) }
                            )
                        }

                        composable(NavRoute.CHANNELS.route) {
                            ChannelsScreen(
                                currentUserId = currentUserId,
                                channelsState = channelsState,
                                activeChannel = activeChannel,
                                joinRequests = joinRequests,
                                onSelectChannel = { viewModel.selectChannel(it) },
                                onOpenRadio = { navigateTo(NavRoute.RADIO.route) },
                                onCreateChannel = { name, desc, req -> viewModel.createChannel(name, desc, req) },
                                onJoinByCode = { code -> viewModel.joinChannelByCode(code) },
                                onRespondJoinRequest = { ch, req, approve ->
                                    viewModel.respondToChannelJoinRequest(ch, req, approve)
                                },
                                onToggleApprovalSetting = { chId, req ->
                                    viewModel.setChannelRequireApproval(chId, req)
                                },
                                onToggleMemberMute = { ch, uid ->
                                    viewModel.toggleChannelMemberMute(ch, uid)
                                }
                            )
                        }

                        composable(NavRoute.FRIENDS.route) {
                            FriendsScreen(
                                currentUserId = currentUserId,
                                userAccount = userAccount,
                                allFriends = allFriends,
                                lookedUpProfile = lookedUpProfile,
                                onSearchPhone = { viewModel.searchFriendByPhone(it) },
                                onLookupQrUid = { viewModel.lookupFriendByUid(it) },
                                onClearLookup = { viewModel.clearLookedUpProfile() },
                                onSendFriendRequest = { viewModel.sendFriendRequest(it) },
                                onRespondFriendRequest = { fid, accept ->
                                    viewModel.respondToFriendRequest(fid, accept)
                                },
                                onToggleFriendMute = { f, uid -> viewModel.toggleFriendVoiceMute(f, uid) },
                                onOpenDirectPtt = { fUid, fName ->
                                    viewModel.openDirectChannelWithFriend(fUid, fName) {
                                        navigateTo(NavRoute.RADIO.route)
                                    }
                                }
                            )
                        }

                        composable(NavRoute.PROFILE.route) {
                            ProfileSettingsScreen(
                                userAccount = userAccount,
                                onSaveProfile = { name, phone, bio, photo, oldPhone ->
                                    viewModel.saveUserProfile(name, phone, bio, photo, oldPhone)
                                },
                                onSaveAudioAndPtt = { mode, pAuto, pGain, rAuto, rGain, nr ->
                                    viewModel.saveAudioAndPttSettings(mode, pAuto, pGain, rAuto, rGain, nr)
                                },
                                onSignOut = {
                                    WalkieTalkieService.stop(context)
                                    signOutUser(credentialManager, scope)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
