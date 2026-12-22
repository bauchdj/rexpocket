package me.leaver.rexpocket.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import me.leaver.rexpocket.alerts.Alerts
import me.leaver.rexpocket.diagnostics.Diagnostics
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.HostLink
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.HostAddressParser
import me.leaver.rexpocket.core.LoginLinkGate
import me.leaver.rexpocket.core.TailscaleMode
import me.leaver.rexpocket.core.Trouble
import me.leaver.rexpocket.data.ClipboardReadPolicy
import me.leaver.rexpocket.data.HomeMarks
import me.leaver.rexpocket.data.SavedHost
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import me.leaver.rexpocket.update.InstallResult
import me.leaver.rexpocket.update.UpdateState
import me.leaver.rexpocket.ui.guide.ALL_GUIDE_PLACES
import me.leaver.rexpocket.ui.guide.Guide
import me.leaver.rexpocket.ui.guide.GuideHost
import me.leaver.rexpocket.ui.guide.GuideLayer
import me.leaver.rexpocket.ui.guide.GuideOpens
import me.leaver.rexpocket.ui.guide.LocalGuide
import me.leaver.rexpocket.ui.guide.settingsPage

// The app root: lays the list and the pane out for the window in hand, and hosts the dialogs that
// float over both.

/** How long the shown pane's place in its tab stays up after a switch: long enough to read at a glance. */
private const val PANE_HINT_MS = 1600L

/** The app, with Help's state of its own. */
@Composable
fun RexPocketApp(model: RexViewModel) = RexPocketApp(model, remember { Guide() })

/** [guide] is Help's state; a test hands its own in, to drive Show me and see what the spotlight found. */
@Composable
internal fun RexPocketApp(model: RexViewModel, guide: Guide) {
    CompositionLocalProvider(LocalGuide provides guide) { RexPocketScreens(model, guide) }
}

@Composable
private fun RexPocketScreens(model: RexViewModel, guide: Guide) {
    val terminal by model.terminalUi.collectAsState()
    val route = terminal.route
    val pocket = terminal.pocket
    val selectedHostId = terminal.hostId
    val terminalEpoch = terminal.epoch
    val windowView = LocalView.current
    // Capture before the retired screen clears focus; a tab open briefly visits Home.
    var restoreKeyboard by remember(terminalEpoch) {
        mutableStateOf(
            windowView.findFocus() is TerminalImeView &&
                ViewCompat.getRootWindowInsets(windowView)?.isVisible(WindowInsetsCompat.Type.ime()) == true,
        )
    }
    val hosts by model.hosts.collectAsState()
    val hostStates by model.hostStates.collectAsState()
    val font by model.fontScale.collectAsState()
    val pinchHint by model.pinchHint.collectAsState()
    val terminalTypeface by model.terminalTypeface.collectAsState()
    val terminalFont by model.terminalFont.collectAsState()
    var fontSettingsOpen by rememberSaveable { mutableStateOf(false) }
    var arrangeKeysOpen by rememberSaveable { mutableStateOf(false) }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.importTerminalFont(uri)
    }
    val tailscale by model.tailscale.collectAsState()
    val tailscaleStatus by model.tailscaleStatus.collectAsState()
    val tailnetError by model.tailnetError.collectAsState()
    val tailnetStage by model.tailnetStage.collectAsState()
    val tailnetUsage by model.tailnetUsage.collectAsState()
    val connectProgress by model.connectProgress.collectAsState()
    val opening by model.opening.collectAsState()
    // Leaving the terminal puts the keyboard away, so the session list does not come back with one
    // over it. A switch to another pane or tab hands it on instead ([restoreKeyboard]). Both replace
    // the terminal screen, and a tab even passes through Home while it opens, so the screen that goes
    // cannot tell them apart: hiding there raced the next screen's show, and on Android 11 the hide,
    // which Compose sends a frame later, landed after it and the keyboard was gone. The route and the
    // open come through two flows that can be a frame apart, so the model is asked when it is time.
    val ime = LocalSoftwareKeyboardController.current
    val leftTerminal = route != Route.Term && opening == null
    var inTerminal by remember { mutableStateOf(!leftTerminal) }
    LaunchedEffect(leftTerminal) {
        if (!leftTerminal) {
            inTerminal = true
        } else if (inTerminal && model.terminalUi.value.route != Route.Term && model.opening.value == null) {
            inTerminal = false
            ime?.hide()
        }
    }
    val tailnetPaths by model.tailnetPaths.collectAsState()
    val homeFilter by model.homeFilter.collectAsState()
    val launchTemplates by model.launchTemplates.collectAsState()
    val activityPrefs by model.activityPrefs.collectAsState()
    val seenMarks by model.seenMarks.collectAsState()
    val alerts by model.alerts.collectAsState()
    val alertOnFinished by model.alertOnFinished.collectAsState()
    val alertPrefs by model.alertPrefs.collectAsState()
    val background by model.background.collectAsState()
    val designMode by model.designMode.collectAsState()
    val textSize by model.textSize.collectAsState()
    val terminalThemePreset by model.terminalThemePreset.collectAsState()
    val terminalColors by model.terminalColors.collectAsState()
    val clipboardReadPolicy by model.clipboardReadPolicy.collectAsState()
    val clipboardReadPrompt by model.clipboardReadPrompt.collectAsState()
    val voiceTyping by model.voiceTyping.collectAsState()
    val autocorrect by model.autocorrect.collectAsState()
    val screenPrefs by model.screenPrefs.collectAsState()
    AppRotation(screenPrefs.rotation)
    val reopenLastTab by model.reopenLastTab.collectAsState()
    val keyArrangement by model.keyArrangement.collectAsState()
    val keyBarCtrlC by model.keyBarCtrlC.collectAsState()
    val gestures by model.gestures.collectAsState()
    val keyBarMode by model.keyBarMode.collectAsState()
    val keyBarDeskHides by model.keyBarDeskHides.collectAsState()
    val quickReplies by model.quickReplies.collectAsState()
    val upload by model.upload.collectAsState()
    val update by model.update.collectAsState()
    val updateChannel by model.updateChannel.collectAsState()
    val security by model.security.collectAsState()
    val authenticate = rememberDeviceAuthenticator()
    val share by model.share.collectAsState()
    val notificationsRequest by model.notificationsRequest.collectAsState()
    val context = LocalContext.current
    // Where the person is among Settings and the screens it opens is kept as the activity is: across
    // a recreation (a theme or font change, Android restarting the app) Settings comes back on its
    // page, a screen it opened comes back with its way back to that page, and none outlives the
    // other. Import and backup are the model's; once they are gone, Settings is back on its page.
    var tailscaleOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(notificationsRequest) { if (notificationsRequest) settingsOpen = true }
    // Settings opens on Terminal › Quick replies from the composer and the command palette.
    var settingsOnQuickReplies by rememberSaveable { mutableStateOf(false) }
    // The page Settings opens on: the first, unless Help is taking the person to a control on another.
    var settingsStart by rememberSaveable { mutableStateOf(SettingsPage.Root) }
    val openSettings = {
        settingsStart = SettingsPage.Root
        settingsOnQuickReplies = false
        settingsOpen = true
    }
    // The page Settings is on, and the one to come back to: a row that opens a screen of its own
    // (Add host, Diagnostics, the tailnet's pages, import, backup) puts Settings away for it, and
    // once that screen is gone, by Back or by its own close, Settings is back on the page it left.
    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.Root) }
    var backToSettings by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    val leaveSettingsFor = { open: () -> Unit ->
        backToSettings = settingsPage
        settingsOpen = false
        open()
    }
    var creatingHost by rememberSaveable { mutableStateOf(false) }
    var tailnetDetails by rememberSaveable { mutableStateOf(false) }
    var confirmTailnetOff by remember { mutableStateOf(false) }
    var leavingTailnet by remember { mutableStateOf(false) }
    // A tailnet left from its dialog: the home's snackbar offers to join it again.
    val tailnetLefts = remember { MutableSharedFlow<TailnetLeft>(extraBufferCapacity = 1) }
    // The hosts a Disconnect of the tailnet took with it: the home's snackbar offers to bring them back.
    val tailnetDisconnects = remember { MutableSharedFlow<List<SavedHost>>(extraBufferCapacity = 1) }
    val disconnectTailnet: () -> Unit = {
        confirmTailnetOff = false
        tailnetDisconnects.tryEmit(model.disconnectTailnet())
    }
    // At once with no host on it; with a confirm naming the hosts that go with it otherwise.
    val askDisconnectTailnet: () -> Unit = {
        if (tailnetUsage.hosts.isEmpty()) disconnectTailnet() else confirmTailnetOff = true
    }
    // What a Quick Settings tile asked for: the tailnet's sheet, or the confirm of taking its hosts off with it.
    val homeRequest by model.homeRequest.collectAsState()
    LaunchedEffect(homeRequest) {
        when (homeRequest) {
            HomeRequest.TailnetPage -> tailnetDetails = true
            HomeRequest.ConfirmTailnetOff -> if (tailnetUsage.hosts.isNotEmpty()) confirmTailnetOff = true
            null -> return@LaunchedEffect
        }
        model.homeRequest.value = null
    }
    // A device picked in the tailnet sheet: a new host starts from its name and Rex's port.
    var prefilledHost by rememberSaveable { mutableStateOf<Pair<String, String>?>(null) }
    // The host being edited is kept by its id and read again from the store: its secrets are never
    // written into the saved state.
    val hostSaver = remember(model) {
        Saver<SavedHost?, String>(save = { it?.id }, restore = { id -> model.hosts.value.firstOrNull { it.id == id } })
    }
    var editingHost by rememberSaveable(stateSaver = hostSaver) { mutableStateOf<SavedHost?>(null) }
    // The Add host dialog filled in from a rexpocket://add link; null for one typed in.
    var linkedHost by rememberSaveable(stateSaver = LinkedHostSaver) { mutableStateOf<HostLink.Read.Ok?>(null) }
    val hostLink by model.hostLink.collectAsState()
    LaunchedEffect(hostLink) {
        val link = hostLink ?: return@LaunchedEffect
        settingsOpen = false
        backToSettings = null
        model.hostImport.close()
        model.settingsBackup.close()
        editingHost = null
        linkedHost = link
        creatingHost = true
        model.hostLinkShown()
    }
    val hostImportStep by model.hostImport.step.collectAsState()
    val backupStep by model.settingsBackup.step.collectAsState()
    var diagnosticsOpen by rememberSaveable { mutableStateOf(false) }
    var recording by remember { mutableStateOf(Diagnostics.capture(context) != null) }
    val awayFromSettings = creatingHost || editingHost != null || tailscaleOpen || tailnetDetails || diagnosticsOpen ||
        hostImportStep != null || backupStep != null
    LaunchedEffect(awayFromSettings, settingsOpen) {
        val page = backToSettings ?: return@LaunchedEffect
        // Import and backup are read where they are now: the collected steps above come a frame late.
        val flowOpen = model.hostImport.step.value != null || model.settingsBackup.step.value != null
        if (settingsOpen) {
            backToSettings = null
        } else if (!awayFromSettings && !flowOpen) {
            backToSettings = null
            settingsStart = page
            settingsOnQuickReplies = false
            settingsOpen = true
        }
    }
    var reportPreview by remember { mutableStateOf<String?>(null) }
    var batteryUnrestricted by remember { mutableStateOf(Alerts.batteryUnrestricted(context)) }
    var androidStop by remember { mutableStateOf(Alerts.androidStop(context)) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.setAlerts(true) else toast(context, context.getString(R.string.alerts_blocked))
    }
    val toggleAlerts = {
        when {
            alerts -> model.setAlerts(false)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ->
                askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            !Alerts.allowed(context) -> toast(context, context.getString(R.string.alerts_blocked))
            else -> model.setAlerts(true)
        }
    }
    // Each offer is shown once per app run; the settings row still has it afterwards.
    var offeredOnce by remember { mutableStateOf(emptySet<String>()) }
    // Once a day: look for a newer build and say so. Nothing is downloaded until it is asked for.
    LaunchedEffect(Unit) { model.checkForUpdates() }

    // The settings row and the offer do the same next thing: download what was found, install what
    // was downloaded, or ask again. Nothing here runs on its own.
    val install = {
        if (model.installUpdate() == InstallResult.NeedsPermission) {
            toast(context, context.getString(R.string.update_allow_install))
        }
    }
    val updateTapped: (UpdateState) -> Unit = { state ->
        when (state) {
            is UpdateState.Available -> model.downloadUpdate()
            is UpdateState.Ready -> install()
            is UpdateState.Downloading -> Unit
            else -> model.checkForUpdates(force = true)
        }
    }
    LifecycleResumeEffect(context) {
        batteryUnrestricted = Alerts.batteryUnrestricted(context)
        androidStop = Alerts.androidStop(context)
        onPauseOrDispose { }
    }
    // The node's login link opens by itself only right after the person asked for a sign-in (Join,
    // or Sign in before the node had its link): any other time it shows on the home screen's card.
    val loginGate = remember { LoginLinkGate() }
    LaunchedEffect(tailnetStage) {
        loginGate.linkToOpen(tailnetStage)?.let { openLink(context, it) }
    }
    val signIn: (String) -> Unit = { url ->
        if (url.isNotBlank()) {
            loginGate.cancel()
            openLink(context, url)
        } else {
            loginGate.asked(tailnetStage)
        }
    }
    // Help asked for a place: Settings' page it is on, or no sheet of this screen's over the place.
    GuideOpens(ALL_GUIDE_PLACES) { asked ->
        fontSettingsOpen = false
        arrangeKeysOpen = false
        diagnosticsOpen = false
        tailscaleOpen = false
        val page = asked.place.settingsPage()
        if (page != null) {
            settingsStart = page
            settingsOnQuickReplies = false
        }
        settingsOpen = page != null
        backToSettings = null
    }
    val accountOps = TailnetAccountOps(
        switch = model::switchTailnetAccount,
        // The new account's node asks for a sign-in, and the link opens by itself, as after Join.
        add = { name ->
            loginGate.asked(tailnetStage)
            model.addTailnetAccount(name)
        },
        rename = model::renameTailnetAccount,
        remove = model::removeTailnetAccount,
        hostsNaming = model::hostsNamingAccount,
    )
    RexTheme(designMode, terminalThemePreset, textSize, terminalColors) {
        GuideLayer(Modifier.fillMaxSize().background(Colors.bg)) {
            val window = windowSize()
            // A tablet or a desk window keeps the list beside the pane: a session or a tab is
            // switched without leaving the terminal it was showing. With nothing open, the pane
            // side says so and waits for a pick.
            // Keep the list's saveable state while a compact window shows only the terminal.
            val homeState = rememberSaveableStateHolder()
            val home: @Composable (Boolean) -> Unit = { detail ->
                homeState.SaveableStateProvider("home") {
                    HomeScreen(
                        detail = detail,
                        hosts = hosts,
                        selectedHostId = selectedHostId,
                        hostStates = hostStates,
                        tailnetPaths = tailnetPaths,
                        tailnetBackend = tailscale.backend,
                        tailnetExternal = tailscale.mode == TailscaleMode.External,
                        tailnetStage = tailnetStage,
                        tailnetStatus = tailscaleStatus,
                        connectProgress = connectProgress,
                        opening = opening,
                        cachedHome = model::cachedHome,
                        filter = homeFilter,
                        onHomeFilter = model::setHomeFilter,
                        activityPrefs = activityPrefs,
                        onActivityPrefs = model::setActivityPrefs,
                        seenMarks = seenMarks,
                        onMarkSeen = { hostId, blockIds -> model.markSeen(hostId, blockIds) },
                        onRestoreSeen = model::restoreSeen,
                        onBrowse = model::browseHome,
                        onConnect = { model.connect(it) },
                        onOpenSession = model::openSessionOn,
                        onOpenTab = model::openTabOn,
                        onOpenPane = model::openPaneOn,
                        onNewSession = model::createSessionOn,
                        onNewTab = model::newTabOn,
                        launchTemplates = launchTemplates,
                        onLaunchTemplates = model::setLaunchTemplates,
                        onRunTemplate = model::runTemplate,
                        onManage = model::manage,
                        onDisconnect = model::disconnect,
                        onRetry = model::retryNow,
                        onProbePath = model::probeTailnetPath,
                        onSignIn = signIn,
                        onTailnetRetry = model::restartTailnet,
                        onTailnetDetails = { tailnetDetails = true },
                        onTailnetSettings = { tailscaleOpen = true },
                        onTailnetConnect = { model.connectTailnet() },
                        tailnetOff = tailscale.mode == TailscaleMode.BuiltIn && tailnetUsage.off,
                        tailnetDisconnects = tailnetDisconnects,
                        onTailnetReconnect = { model.connectTailnet(it) },
                        accountSwitches = model.accountSwitches,
                        onAccountUndo = model::undoAccountSwitch,
                        tailnetLefts = tailnetLefts,
                        onRejoin = model::rejoinTailnet,
                        otherAccountOf = { host ->
                            if (tailscale.mode == TailscaleMode.BuiltIn) tailnetUsage.otherAccountOf(host)?.name else null
                        },
                        onDismissHostNotice = model::dismissHostNotice,
                        onAddHost = { creatingHost = true },
                        // The first run's SSH route: the dialog starts from `ssh://`, so it asks for an account.
                        onAddSshHost = {
                            prefilledHost = "" to "ssh://"
                            creatingHost = true
                        },
                        onImportHosts = model.hostImport::open,
                        onEditHost = { editingHost = it },
                        onOpenSettings = openSettings,
                        quickReplies = quickReplies.items,
                        drafts = model.drafts,
                        onReply = model::reply,
                        onInterrupt = model::interrupt,
                        onAnswer = model::answerPrompt,
                        onEditQuickReplies = { settingsOnQuickReplies = true; settingsOpen = true },
                        notices = model.homeNotices,
                    )
                }
            }
            // Held here, not by the terminal, so a tab opened again from the home is drawn at once too.
            val panePictures = rememberPanePictures(selectedHostId)
            val term: @Composable (Boolean) -> Unit = { embedded ->
                // Bind callbacks and Compose state to this terminal, not a mutable selected host.
                val epoch = terminalEpoch
                val terminalHostId = selectedHostId
                val livePane = pocket.view?.let { view ->
                    view.focusedBlock()?.let { view.sessionId to it.id }
                }
                val target = terminalHostId?.let { id ->
                    (livePane ?: terminal.pane)?.let { (sid, bid) -> TerminalTarget(id, sid, bid) }
                }
                var resizeTerminalOnKeyboard by remember(target) {
                    mutableStateOf(
                        target != null &&
                            model.resizeTerminalOnKeyboard(target.hostId, target.sessionId, target.blockId),
                    )
                }
                val hostLabel = hosts.firstOrNull { it.id == terminalHostId }?.label
                // A pane switch inside a split shows where the pane sits for a moment. The terminal
                // below is recreated for every pane, so the switch has to be noticed above that key.
                var paneHint by remember { mutableStateOf(false) }
                var lastTarget by remember { mutableStateOf<TerminalTarget?>(null) }
                LaunchedEffect(target) {
                    val previous = lastTarget
                    lastTarget = target
                    val switched = previous?.hostId == target?.hostId &&
                        previous?.sessionId == target?.sessionId &&
                        previous?.blockId != target?.blockId
                    if (!switched) return@LaunchedEffect
                    paneHint = true
                    delay(PANE_HINT_MS)
                    paneHint = false
                }
                // Epoch owns navigation identity; transient missing pane metadata must not retire the screen.
                key(epoch) { TermScreen(
                    embedded = embedded,
                    restoreKeyboard = restoreKeyboard && route == Route.Term,
                    onKeyboardRestored = { restoreKeyboard = false },
                    panePictures = panePictures,
                    hostLabel = hostLabel,
                    hostId = target?.hostId,
                    seenMark = { block -> target?.hostId?.let { seenMarks[HomeMarks.key(it, block)] } },
                    targetSessionId = target?.sessionId,
                    targetBlockId = target?.blockId,
                    paneHint = paneHint,
                    voiceTyping = voiceTyping,
                    autocorrect = autocorrect,
                    screenPrefs = screenPrefs,
                    keyBarMode = keyBarMode,
                    keyBarDeskHides = keyBarDeskHides,
                    resizeTerminalOnKeyboard = resizeTerminalOnKeyboard,
                    onResizeTerminalOnKeyboard = { enabled ->
                        target?.let { active ->
                            resizeTerminalOnKeyboard = enabled
                            model.setResizeTerminalOnKeyboard(active.hostId, active.sessionId, active.blockId, enabled)
                        }
                    },
                    gestures = gestures,
                    keyArrangement = keyArrangement,
                    keyBarCtrlC = keyBarCtrlC,
                    state = pocket,
                    fontScale = font,
                    textSizes = model.textSizes,
                    pinchHint = pinchHint,
                    onPinchHintSeen = model::pinchHintSeen,
                    terminalTypeface = terminalTypeface,
                    onBack = { model.showHome(epoch) },
                    onOpenSession = { model.openSession(epoch, it) },
                    onOpenTab = { sessionId, windowId -> model.openTab(epoch, sessionId, windowId) },
                    onNewTab = { sessionId -> model.newTab(epoch, sessionId) },
                    templates = terminalHostId?.let { launchTemplates[it] }.orEmpty(),
                    onTemplates = { next -> terminalHostId?.let { model.setLaunchTemplates(it, next) } },
                    watchPane = { model.watchPane(epoch, target, it) },
                    onRetry = { terminalHostId?.let(model::retryNow) },
                    onDismissNotice = { model.dismissNotice(epoch, it) },
                    onAct = { model.act(epoch, target, it) },
                    upload = upload,
                    onAttach = { model.attachUpload(epoch, target, it) },
                    onCancelUpload = { model.cancelUpload(epoch, target) },
                    onDismissUpload = { model.dismissUpload(epoch, target) },
                    onRetryUpload = { model.retryUpload(epoch, target) },
                    onOpenSettings = openSettings,
                    quickReplies = quickReplies.items,
                    onEditQuickReplies = { settingsOnQuickReplies = true; settingsOpen = true },
                    tabMuted = { window -> terminalHostId?.let { background.of(it).mutes(window) } == true },
                    onMuteTab = { window, muted -> terminalHostId?.let { model.muteTab(it, window, muted) } },
                    canReadClipboard = {
                        if (target == null) {
                            false
                        } else {
                            val promptLabel = listOfNotNull(
                                hostLabel?.takeIf { it.isNotBlank() },
                                pocket.view?.label?.takeIf { it.isNotBlank() },
                            ).joinToString(" · ").ifBlank { target.sessionId }
                            model.requestClipboardRead(target.hostId, target.sessionId, promptLabel)
                        }
                    },
                ) }
            }
            when (layoutFor(window, hasHosts = hosts.isNotEmpty(), terminalOpen = route == Route.Term)) {
                WindowLayout.ListDetail -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    val list = listPaneWidth(maxWidth)
                    val open = route == Route.Term
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.width(list).fillMaxHeight()) { home(open) }
                        Box(Modifier.width(1.dp).fillMaxHeight().background(Colors.line))
                        Box(Modifier.weight(1f).fillMaxHeight()) { if (open) term(true) else NoPaneOpen() }
                    }
                }
                WindowLayout.CappedColumn -> BoxWithConstraints(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(Modifier.width(minOf(maxWidth, COLUMN_MAX)).fillMaxHeight()) { home(false) }
                }
                WindowLayout.OneColumn -> if (route == Route.Term) term(false) else home(false)
            }
        }
        // Help's sheet, Show me and the tour, over both screens.
        GuideHost(guide, model, homeShown = layoutFor(windowSize(), hasHosts = hosts.isNotEmpty(), terminalOpen = route == Route.Term) != WindowLayout.OneColumn || route != Route.Term)
        val offered = update
        val offeredTag = when (offered) {
            is UpdateState.Available -> offered.tag
            is UpdateState.Ready -> offered.tag
            else -> null
        }
        val offerKey = offeredTag?.let { if (offered is UpdateState.Ready) "$it-ready" else "$it-available" }
        if (offeredTag != null && offerKey != null && offerKey !in offeredOnce) {
            UpdateOfferDialog(
                tag = offeredTag,
                downloaded = offered is UpdateState.Ready,
                onConfirm = {
                    offeredOnce = offeredOnce + offerKey
                    updateTapped(offered)
                },
                onLater = { offeredOnce = offeredOnce + offerKey },
            )
        }
        share?.let { offer ->
            ShareSheet(
                offer = offer,
                hosts = hosts,
                states = hostStates,
                onSend = model::sendShare,
                onChoose = model::chooseShareTarget,
                onPick = model::shareTo,
                onConnect = model::shareConnect,
                onCancel = model::cancelShare,
            )
        }
        if (fontSettingsOpen) {
            FontSettingsDialog(
                terminalFont, terminalTypeface, model::selectTerminalFont,
                fontScale = font,
                onFontScale = model::setFont,
                onImport = { fontPicker.launch(arrayOf("*/*")) },
                onRemove = model::removeTerminalFont,
            ) {
                fontSettingsOpen = false
                model.clearTerminalFontError()
            }
        }
        if (arrangeKeysOpen) {
            ArrangeKeysSheet(
                arrangement = keyArrangement,
                onChange = model::setKeyArrangement,
                onDismiss = { arrangeKeysOpen = false },
            )
        }
        if (creatingHost || editingHost != null) {
            // The list's hosts keep their secrets sealed; the dialog opens the one it edits.
            val editing = remember(editingHost) { editingHost?.let(model::hostWithSecrets) }
            val done = {
                creatingHost = false
                editingHost = null
                linkedHost = null
                prefilledHost = null
            }
            // A link that comes while the dialog is open starts it again with what the link says.
            key(linkedHost) {
                HostDialog(
                    initial = editing,
                    tailscale = tailscale,
                    accounts = tailnetUsage.accounts,
                    existingHosts = hosts,
                    tester = model.hostTester,
                    fromLink = linkedHost,
                    prefillLabel = prefilledHost?.first,
                    prefillAddress = prefilledHost?.second,
                    onDismiss = done,
                    onDelete = editingHost?.let { host -> { model.deleteHost(host.id); done() } },
                    onSave = {
                        model.saveHost(it)
                        done()
                    },
                    onJoinTailnet = {
                        done()
                        tailscaleOpen = true
                    },
                )
            }
        }
        hostImportStep?.let { step ->
            // Only a host whose Rex is up can be asked for its host list.
            val connected = hosts.filter { hostStates[it.id]?.phase == Phase.Live }
            HostImportSheet(step, connected, model.hostImport)
        }
        if (tailnetDetails) {
            // The route to the open host is only there to measure while that host is connected.
            val openHost = hosts.firstOrNull { it.id == selectedHostId && it.id in hostStates }
            TailnetSheet(
                backend = tailscale.backend,
                stage = tailnetStage,
                status = tailscaleStatus,
                hosts = hosts,
                openHost = openHost,
                path = openHost?.let { tailnetPaths[it.id] },
                onDismiss = { tailnetDetails = false },
                onSignIn = signIn,
                onSettings = { tailscaleOpen = true },
                onRetry = model::restartTailnet,
                usage = tailnetUsage,
                onConnect = { model.connectTailnet() },
                onDisconnect = askDisconnectTailnet,
                onRestart = model::restartTailnetNode,
                accountOps = accountOps,
                onProbe = { openHost?.let { model.probeTailnetPath(it.id) } },
                onPeer = { peer, saved ->
                    if (saved != null) {
                        model.connect(saved)
                    } else {
                        // Rex's own plaintext port: what `rex server start --extra-listen :7297` opens.
                        val name = peer.dnsName.trimEnd('.').ifBlank { peer.ips.firstOrNull().orEmpty() }
                        prefilledHost = peer.name to "$name:${HostAddressParser.PLAIN_PORT}"
                        creatingHost = true
                    }
                },
            )
        }
        if (confirmTailnetOff) {
            TailnetDisconnectDialog(
                network = tailscale.backend.displayName,
                hosts = tailnetUsage.hosts,
                onDismiss = { confirmTailnetOff = false },
                onDisconnect = disconnectTailnet,
            )
        }
        backupStep?.let { step -> SettingsBackupSheet(step, model.settingsBackup) }
        if (settingsOpen) {
            SettingsSheet(
                initialPage = settingsStart,
                hosts = hosts,
                hostStates = hostStates,
                onAddHost = { leaveSettingsFor { creatingHost = true } },
                onImportHosts = { leaveSettingsFor { model.hostImport.open() } },
                onBackup = { leaveSettingsFor { model.settingsBackup.open() } },
                onEditHost = { host -> leaveSettingsFor { editingHost = host } },
                tailscale = tailscale,
                tailnetStage = tailnetStage,
                onDismiss = { settingsOpen = false },
                onPage = { settingsPage = it },
                onTailscale = { leaveSettingsFor { tailscaleOpen = true } },
                onTailnetDetails = { leaveSettingsFor { tailnetDetails = true } },
                alerts = alerts,
                onAlerts = toggleAlerts,
                alertOnFinished = alertOnFinished,
                onAlertOnFinished = model::setAlertOnFinished,
                alertPrefs = alertPrefs,
                onAlertPrefs = model::setAlertPrefs,
                batteryUnrestricted = batteryUnrestricted,
                onBatteryOptimization = {
                    Alerts.requestBatteryUnrestricted(context)
                    batteryUnrestricted = Alerts.batteryUnrestricted(context)
                },
                androidStop = androidStop,
                background = background,
                onBackground = model::setBackground,
                tailnetUsage = tailnetUsage,
                onTailnetPolicy = model::setTailnetPolicy,
                designMode = designMode,
                onDesignMode = model::setDesignMode,
                terminalThemePreset = terminalThemePreset,
                onTerminalThemePreset = model::setTerminalThemePreset,
                terminalColors = terminalColors,
                onTerminalColors = model::setTerminalColors,
                textSize = textSize,
                onTextSize = model::setTextSize,
                fontScale = font,
                onFontScale = model::setFont,
                keyBarCtrlC = keyBarCtrlC,
                voiceTyping = voiceTyping,
                gestures = gestures,
                onGestures = model::setGestures,
                onVoiceTyping = model::setVoiceTyping,
                autocorrect = autocorrect,
                onAutocorrect = model::setAutocorrect,
                screenPrefs = screenPrefs,
                onScreenPrefs = model::setScreenPrefs,
                reopenLastTab = reopenLastTab,
                onReopenLastTab = model::setReopenLastTab,
                onKeyBarCtrlC = model::setKeyBarCtrlC,
                keyBarMode = keyBarMode,
                onKeyBarMode = model::setKeyBarMode,
                keyBarDeskHides = keyBarDeskHides,
                onKeyBarDeskHides = model::setKeyBarDeskHides,
                onFontSettings = { fontSettingsOpen = true },
                onArrangeKeys = { arrangeKeysOpen = true },
                clipboardReadPolicy = clipboardReadPolicy,
                onClipboardReadPolicy = model::setClipboardReadPolicy,
                recording = recording,
                onDiagnostics = { leaveSettingsFor { diagnosticsOpen = true } },
                update = update,
                onUpdate = { updateTapped(update) },
                channel = updateChannel,
                onChannel = model::setUpdateChannel,
                security = security,
                onSecurity = model::setSecurity,
                authenticate = authenticate,
                lockProblem = { AppLockGate.problem(context) },
                quickReplies = quickReplies,
                onQuickReplies = model::setQuickReplies,
                startOnQuickReplies = settingsOnQuickReplies,
                showNotifications = notificationsRequest,
                onNotificationsShown = model::notificationsShown,
            )
        }
        if (diagnosticsOpen) {
            DiagnosticsSheet(
                onDismiss = { diagnosticsOpen = false },
                buildReport = model::buildDiagnosticReport,
                onReview = { reportPreview = it },
                onRecordingChanged = { recording = it },
            )
        }
        reportPreview?.let { text ->
            ReportPreviewSheet(text = text, onDismiss = { reportPreview = null }, buildReport = model::buildDiagnosticReport)
        }
        if (tailscaleOpen) {
            TailscaleDialog(
                initial = tailscale,
                status = tailscaleStatus,
                error = tailnetError,
                backends = model.tailnetBackends,
                onDismiss = { tailscaleOpen = false },
                onJoin = { backend, name, controlUrl, managementUrl, setupKey ->
                    loginGate.asked(tailnetStage)
                    model.joinTailnet(backend, name, controlUrl, managementUrl, setupKey)
                    tailscaleOpen = false
                },
                onUseExternal = {
                    model.useExternalTailscale()
                    tailscaleOpen = false
                },
                onLeave = { leavingTailnet = true },
            )
        }
        if (leavingTailnet) {
            LeaveTailnetDialog(
                network = tailscale.backend.displayName,
                hosts = tailnetUsage.hosts,
                onDismiss = { leavingTailnet = false },
                onLeave = { forgetSignIn ->
                    loginGate.cancel()
                    tailnetLefts.tryEmit(model.leaveTailnet(forgetSignIn))
                    leavingTailnet = false
                    tailscaleOpen = false
                },
            )
        }
        val sshHost = hosts.firstOrNull { h ->
            val trouble = hostStates[h.id]?.problem?.trouble
            h.viaSsh && (trouble == Trouble.SshHostKeyUnknown || trouble == Trouble.SshHostKeyChanged)
        }
        val sshProblem = sshHost?.let { hostStates[it.id]?.problem }
        if (sshHost != null && sshProblem != null) {
            SshHostKeyDialog(
                host = sshHost,
                changed = sshProblem.trouble == Trouble.SshHostKeyChanged,
                fingerprint = sshProblem.detail.orEmpty(),
                onTrust = { fingerprint -> model.trustSshHostKey(sshHost.id, fingerprint) },
                onCancel = { model.disconnect(sshHost.id) },
            )
        }
        val promptEntry = selectedHostId?.let { id ->
            pocket.pendingPrompt?.let { prompt -> Triple(id, pocket, prompt) }
        } ?: hosts.firstNotNullOfOrNull { h ->
            val st = hostStates[h.id] ?: return@firstNotNullOfOrNull null
            st.pendingPrompt?.let { prompt -> Triple(h.id, st, prompt) }
        }
        if (promptEntry != null) {
            val (promptHostId, promptState, prompt) = promptEntry
            val actionTitle = prompt.action?.let { name ->
                promptState.serverActions.firstOrNull { it.name == name }?.title ?: name
            }
            val promptHostLabel = hosts.takeIf { it.size > 1 }
                ?.firstOrNull { it.id == promptHostId }?.label
            key(promptHostId, prompt.callId) {
                ServerPromptSheet(
                    prompt = prompt,
                    actionTitle = actionTitle,
                    hostLabel = promptHostLabel,
                    onReply = { reply -> model.replyPrompt(promptHostId, prompt.callId, reply) },
                )
            }
        }
        clipboardReadPrompt?.let { prompt ->
            key(prompt.scope) {
                ClipboardReadPromptSheet(
                    label = prompt.label,
                    onAllowSession = { model.allowClipboardReadForSession(prompt.scope) },
                    onAllowAlways = { model.setClipboardReadPolicy(ClipboardReadPolicy.Always) },
                    onDeny = { model.denyClipboardReadForSession(prompt.scope) },
                )
            }
        }
    }
}

/** A rexpocket://add link's address and name, kept across a recreation while Add host shows them. */
private val LinkedHostSaver = Saver<HostLink.Read.Ok?, Pair<String, String?>>(
    save = { link -> link?.let { it.address to it.name } },
    restore = { (address, name) -> HostLink.Read.Ok(address, name) },
)

/**
 * The pane side of a window that has room for two, with nothing open in it yet: the list on the
 * left is where a pane is picked, and it stays there.
 */
@Composable
private fun NoPaneOpen() {
    Column(
        Modifier.fillMaxSize().background(Colors.terminal).statusBarsPadding().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(R.drawable.ic_sessions, Colors.muted, size = 44.dp)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.pane_none_title),
            color = Colors.ink,
            fontSize = TextStyles.title,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.pane_none_body),
            color = Colors.muted,
            fontSize = TextStyles.label,
            lineHeight = labelLeading,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
    }
}

/**
 * The SSH key of the machine, before anything about the account is sent. First use and a changed
 * key take the same dialog; only the wording, and how loudly it warns, differ.
 */
@Composable
private fun SshHostKeyDialog(
    host: SavedHost,
    changed: Boolean,
    fingerprint: String,
    onTrust: (String) -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = Colors.surface,
        title = { Text(stringResource(R.string.ssh_host_key_title, host.label), color = Colors.ink) },
        text = {
            Text(
                stringResource(
                    if (changed) R.string.ssh_host_key_changed_body else R.string.ssh_host_key_unknown_body,
                    fingerprint,
                ),
                color = Colors.muted,
            )
        },
        confirmButton = {
            TextButton(onClick = { onTrust(fingerprint) }) {
                Text(stringResource(R.string.action_trust), color = if (changed) Colors.danger else Colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
        },
    )
}

@Composable
private fun ClipboardReadPromptSheet(
    label: String,
    onAllowSession: () -> Unit,
    onAllowAlways: () -> Unit,
    onDeny: () -> Unit,
) {
    var decided by remember { mutableStateOf(false) }
    ActionSheet(
        onDismiss = { if (!decided) onDeny() },
        title = stringResource(R.string.clipboard_read_prompt_title),
    ) {
        Text(
            stringResource(R.string.clipboard_read_prompt_body, label),
            color = Colors.muted,
            fontSize = TextStyles.label,
            lineHeight = labelLeading,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Group(icons = false) {
            SheetItem(
                stringResource(R.string.clipboard_read_allow_session),
                color = Colors.accent,
                keepOpen = true,
                onClick = {
                    if (decided) return@SheetItem
                    decided = true
                    close(onAllowSession)
                },
            )
            SheetItem(
                stringResource(R.string.clipboard_read_allow_always),
                keepOpen = true,
                onClick = {
                    if (decided) return@SheetItem
                    decided = true
                    close(onAllowAlways)
                },
            )
            SheetItem(
                stringResource(R.string.clipboard_read_deny),
                color = Colors.danger,
                keepOpen = true,
                onClick = {
                    if (decided) return@SheetItem
                    decided = true
                    close(onDeny)
                },
            )
        }
    }
}
