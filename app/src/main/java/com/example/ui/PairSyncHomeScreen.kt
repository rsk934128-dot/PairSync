package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.SyncAlt
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.SyncAlt
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.auth.signOut
import com.example.data.local.ConnectionBannerState
import com.example.data.local.observeNetworkConnectivity
import com.example.data.local.resolveConnectionTransition
import com.example.data.model.DeviceIdentity
import com.example.data.model.PairingSession
import com.example.data.model.SyncRequest
import com.example.data.model.SyncRequestType
import com.example.data.model.UiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class PairSyncTab(val tag: String) {
    PAIR("tab_pair"),
    LIVE_SYNC("tab_live_sync"),
    IDENTITY("tab_identity")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PairSyncHomeScreen(
    viewModel: PairSyncViewModel,
    userEmail: String?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    val identity by viewModel.deviceIdentity.collectAsStateWithLifecycle()
    val sessionsState by viewModel.sessionsState.collectAsStateWithLifecycle()
    val activeSession by viewModel.activeSession.collectAsStateWithLifecycle()
    val requestsState by viewModel.syncRequestsState.collectAsStateWithLifecycle()
    val deviceNodesState by viewModel.deviceNodesState.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(PairSyncTab.PAIR) }
    var showQrScanner by remember { mutableStateOf(false) }
    var lastObservedSessionId by remember { mutableStateOf<String?>(null) }
    var lastObservedStatus by remember { mutableStateOf<String?>(null) }
    var celebratedSession by remember { mutableStateOf<Pair<String, String>?>(null) }
    var promptedHardwareIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingHardwarePrompt by remember { mutableStateOf<Pair<SyncRequest, RemoteHardwareAction>?>(null) }
    var activeHardwareSession by remember { mutableStateOf<Pair<SyncRequest, RemoteHardwareAction>?>(null) }

    val connectivityFlow = remember(context) { observeNetworkConnectivity(context) }
    val isOnline by connectivityFlow.collectAsStateWithLifecycle(initialValue = true)
    var previousOnline by remember { mutableStateOf<Boolean?>(null) }
    var bannerState by remember { mutableStateOf(ConnectionBannerState.NONE) }

    LaunchedEffect(isOnline) {
        val nextBanner = resolveConnectionTransition(previousOnline, isOnline)
        previousOnline = isOnline
        bannerState = nextBanner
        if (nextBanner == ConnectionBannerState.RECONNECTED) {
            delay(3200L)
            if (bannerState == ConnectionBannerState.RECONNECTED) {
                bannerState = ConnectionBannerState.NONE
            }
        }
    }

    LaunchedEffect(activeSession?.id, activeSession?.status) {
        val session = activeSession
        if (session != null) {
            if (session.id == lastObservedSessionId &&
                lastObservedStatus == "waiting" &&
                session.status == "paired"
            ) {
                celebratedSession = (session.peerDeviceName ?: "Peer Device") to session.syncCode
            }
            lastObservedSessionId = session.id
            lastObservedStatus = session.status
        }
    }

    BackHandler(enabled = currentTab != PairSyncTab.PAIR) {
        currentTab = PairSyncTab.PAIR
    }

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    PairingSuccessDialog(
        visible = celebratedSession != null,
        peerName = celebratedSession?.first.orEmpty(),
        syncCode = celebratedSession?.second.orEmpty(),
        onContinueToSync = {
            celebratedSession = null
            currentTab = PairSyncTab.LIVE_SYNC
        }
    )

    LaunchedEffect(requestsState, identity.deviceId) {
        val requests = (requestsState as? UiState.Success)?.data ?: return@LaunchedEffect
        val incoming = requests.firstOrNull { req ->
            req.status == "pending" &&
                req.senderDeviceId != identity.deviceId &&
                req.id !in promptedHardwareIds &&
                parseRemoteHardwareAction(req) != null
        }
        if (incoming != null && pendingHardwarePrompt == null && activeHardwareSession == null) {
            val action = parseRemoteHardwareAction(incoming) ?: return@LaunchedEffect
            promptedHardwareIds = promptedHardwareIds + incoming.id
            pendingHardwarePrompt = incoming to action
        }
    }

    pendingHardwarePrompt?.let { (req, action) ->
        IncomingRemoteHardwarePrompt(
            request = req,
            action = action,
            onApproveAndOpen = {
                pendingHardwarePrompt = null
                val note = if (action == RemoteHardwareAction.MICROPHONE) {
                    "Microphone monitor opened on ${identity.deviceName}"
                } else {
                    "${action.label} preview opened on ${identity.deviceName}"
                }
                viewModel.respondToRequest(req, accept = true, note = note)
                activeHardwareSession = req to action
            },
            onDecline = {
                pendingHardwarePrompt = null
                viewModel.respondToRequest(
                    req,
                    accept = false,
                    note = "Declined on ${identity.deviceName}"
                )
            }
        )
    }

    activeHardwareSession?.let { (req, action) ->
        when (action) {
            RemoteHardwareAction.CAMERA_BACK,
            RemoteHardwareAction.CAMERA_FRONT -> {
                RemoteCameraPreviewDialog(
                    initialFrontLens = action == RemoteHardwareAction.CAMERA_FRONT,
                    requesterName = req.senderDeviceName,
                    onDismiss = { activeHardwareSession = null }
                )
            }
            RemoteHardwareAction.MICROPHONE -> {
                RemoteMicrophoneMonitorDialog(
                    requesterName = req.senderDeviceName,
                    onDismiss = { activeHardwareSession = null }
                )
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onCodeScanned = { scanned ->
                showQrScanner = false
                viewModel.joinPairingSession(scanned) {
                    val paired = viewModel.activeSession.value
                    celebratedSession = (paired?.hostDeviceName ?: "Host Device") to
                        (paired?.syncCode ?: scanned)
                    currentTab = PairSyncTab.LIVE_SYNC
                }
            },
            onDismiss = { showQrScanner = false }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = "PairSync",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                    },
                    actions = {
                        val session = activeSession
                        if (session != null && session.status != "closed") {
                            StatusBadge(
                                label = if (session.status == "paired") {
                                    "PAIRED · ${session.syncCode}"
                                } else {
                                    "CODE ${session.syncCode}"
                                },
                                isPositive = session.status == "paired",
                                modifier = Modifier.padding(end = 14.dp)
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        PairSyncTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val label = when (tab) {
                                PairSyncTab.PAIR -> stringResource(R.string.tab_pair)
                                PairSyncTab.LIVE_SYNC -> stringResource(R.string.tab_sync)
                                PairSyncTab.IDENTITY -> stringResource(R.string.tab_identity)
                            }
                            val icon = when (tab) {
                                PairSyncTab.PAIR -> if (selected) Icons.Rounded.QrCode2 else Icons.Outlined.QrCode2
                                PairSyncTab.LIVE_SYNC -> if (selected) Icons.Rounded.SyncAlt else Icons.Outlined.SyncAlt
                                PairSyncTab.IDENTITY -> if (selected) Icons.Rounded.Fingerprint else Icons.Outlined.Fingerprint
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                                modifier = Modifier.testTag(tab.tag)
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
                if (useNavRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        PairSyncTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            val label = when (tab) {
                                PairSyncTab.PAIR -> stringResource(R.string.tab_pair)
                                PairSyncTab.LIVE_SYNC -> stringResource(R.string.tab_sync)
                                PairSyncTab.IDENTITY -> stringResource(R.string.tab_identity)
                            }
                            val icon = when (tab) {
                                PairSyncTab.PAIR -> if (selected) Icons.Rounded.QrCode2 else Icons.Outlined.QrCode2
                                PairSyncTab.LIVE_SYNC -> if (selected) Icons.Rounded.SyncAlt else Icons.Outlined.SyncAlt
                                PairSyncTab.IDENTITY -> if (selected) Icons.Rounded.Fingerprint else Icons.Outlined.Fingerprint
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = { Icon(icon, contentDescription = label) },
                                label = { Text(label) },
                                modifier = Modifier.testTag(tab.tag)
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 640.dp)
                            .fillMaxSize()
                    ) {
                        ConnectivityBanner(bannerState = bannerState)

                        when (currentTab) {
                            PairSyncTab.PAIR -> PairingHubTab(
                                identity = identity,
                                sessionsState = sessionsState,
                                activeSession = activeSession,
                                isBusy = isBusy,
                                onCreateSession = { viewModel.createPairingSession() },
                                onJoinSession = { code ->
                                    viewModel.joinPairingSession(code) {
                                        val paired = viewModel.activeSession.value
                                        celebratedSession = (paired?.hostDeviceName ?: "Host Device") to
                                            (paired?.syncCode ?: code)
                                        currentTab = PairSyncTab.LIVE_SYNC
                                    }
                                },
                                onOpenScanner = { showQrScanner = true },
                                onSelectSessionAndOpenSync = { sessionId ->
                                    viewModel.selectSession(sessionId)
                                    currentTab = PairSyncTab.LIVE_SYNC
                                },
                                onCopyText = { msg, _ ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )

                            PairSyncTab.LIVE_SYNC -> LiveSyncTab(
                                identity = identity,
                                activeSession = activeSession,
                                requestsState = requestsState,
                                isBusy = isBusy,
                                onSendRequest = { type: SyncRequestType, title: String, payload: String ->
                                    viewModel.sendSyncRequest(type, title, payload)
                                },
                                onRespondRequest = { req, accept ->
                                    val action = parseRemoteHardwareAction(req)
                                    val note = if (action != null && accept) {
                                        if (action == RemoteHardwareAction.MICROPHONE) {
                                            "Microphone monitor opened on ${identity.deviceName}"
                                        } else {
                                            "${action.label} preview opened on ${identity.deviceName}"
                                        }
                                    } else if (action != null) {
                                        "Declined on ${identity.deviceName}"
                                    } else {
                                        null
                                    }
                                    viewModel.respondToRequest(req, accept, note)
                                    if (accept && action != null) {
                                        activeHardwareSession = req to action
                                    }
                                },
                                onCloseSession = { sid -> viewModel.closeSession(sid) },
                                onNavigateToPair = { currentTab = PairSyncTab.PAIR }
                            )

                            PairSyncTab.IDENTITY -> DeviceIdentityTab(
                                identity = identity,
                                userEmail = userEmail,
                                deviceNodesState = deviceNodesState,
                                isBusy = isBusy,
                                onUpdateDeviceName = { name -> viewModel.updateDeviceName(name) },
                                onRegenerateUuid = { viewModel.regenerateAnonymousUuid() },
                                onSignOut = {
                                    signOut(credentialManager, scope)
                                },
                                onCopyUuid = {
                                    scope.launch { snackbarHostState.showSnackbar("Full Device UUID copied") }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectivityBanner(bannerState: ConnectionBannerState) {
    AnimatedVisibility(
        visible = bannerState != ConnectionBannerState.NONE,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically()
    ) {
        val isOffline = bannerState == ConnectionBannerState.OFFLINE
        val bgColor = if (isOffline) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        }
        val fgColor = if (isOffline) {
            MaterialTheme.colorScheme.onTertiaryContainer
        } else {
            MaterialTheme.colorScheme.onSecondaryContainer
        }
        Surface(
            color = bgColor,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("connectivity_status_banner")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (isOffline) Icons.Rounded.WifiOff else Icons.Rounded.CloudDone,
                    contentDescription = if (isOffline) "Offline" else "Reconnected",
                    tint = fgColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (isOffline) {
                        "Offline — waiting for network to resume live sync"
                    } else {
                        "Back online — real-time sync resumed"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = fgColor
                )
            }
        }
    }
}
