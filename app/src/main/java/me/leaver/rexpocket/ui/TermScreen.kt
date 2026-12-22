package me.leaver.rexpocket.ui

import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.terminal.TerminalLink
import me.leaver.rexpocket.terminal.TerminalLinks
import me.leaver.rexpocket.terminal.TerminalSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt
import me.leaver.rexpocket.core.AppShortcut
import me.leaver.rexpocket.core.fieldKeeps
import me.leaver.rexpocket.core.repeats
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.BarKey
import me.leaver.rexpocket.core.BlockInfo
import me.leaver.rexpocket.core.DirListing
import me.leaver.rexpocket.core.ClosedPane
import me.leaver.rexpocket.core.KeyArrangement
import me.leaver.rexpocket.core.KeyBarMode
import me.leaver.rexpocket.core.PaneEdge
import me.leaver.rexpocket.core.ScreenPrefs
import me.leaver.rexpocket.core.KeyModifiers
import me.leaver.rexpocket.core.KeyPress
import me.leaver.rexpocket.core.LaunchTemplate
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.GestureSettings
import me.leaver.rexpocket.core.PocketSession
import me.leaver.rexpocket.core.CtrlCKey
import me.leaver.rexpocket.core.PanePlacement
import me.leaver.rexpocket.core.PaneProgress
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.ProgramMark
import me.leaver.rexpocket.core.programMark
import me.leaver.rexpocket.core.tabDetails
import me.leaver.rexpocket.core.QuickReplies
import me.leaver.rexpocket.core.ProgramRecord
import me.leaver.rexpocket.core.ServerAction
import me.leaver.rexpocket.core.ServerActionKind
import me.leaver.rexpocket.core.SessionView
import me.leaver.rexpocket.core.tabProgress
import me.leaver.rexpocket.core.TabTextSizes
import me.leaver.rexpocket.core.TerminalFeed
import me.leaver.rexpocket.core.TextScale
import me.leaver.rexpocket.core.UploadPhase
import me.leaver.rexpocket.core.WindowInfo
import me.leaver.rexpocket.core.toProblem
import me.leaver.rexpocket.ui.guide.ALL_GUIDE_PLACES
import me.leaver.rexpocket.ui.guide.GuideOpens
import me.leaver.rexpocket.ui.guide.GuidePlace
import me.leaver.rexpocket.ui.guide.GuideSpot
import me.leaver.rexpocket.ui.guide.LocalGuide
import me.leaver.rexpocket.ui.guide.guidePaletteCommands
import me.leaver.rexpocket.ui.guide.guideTarget

// The terminal, built like the reference: a floating top bar that says what this is and who holds
// it, the pane edge to edge on its own paper, and a floating dock under the thumb.

/**
 * The line under the header. A connection that is down stays there with a way to retry; an action
 * that failed shows for a few seconds and goes, or goes when tapped, so it never outlives its cause.
 */
@Composable
internal fun TermBanner(
    state: PocketState,
    onRetry: () -> Unit,
    onDismiss: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val problem = rememberSettledProblem(state.phase, state.problem.takeIf { state.phase != Phase.Live })
    val notice = state.notice
    LaunchedEffect(notice?.id) {
        if (notice != null) {
            delay(NOTICE_MS)
            onDismiss(notice.id)
        }
    }
    val (text, action) = when {
        problem != null -> problemText(problem, state.endpointLabel) to onRetry
        notice != null -> problemText(notice.problem, state.endpointLabel) to { onDismiss(notice.id) }
        else -> return
    }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp)
            .floating(RoundedCornerShape(Radius.card))
            .clickable(onClick = action)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Colors.danger, fontSize = TextStyles.label, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(if (problem != null) R.string.action_retry_now else R.string.action_dismiss),
            color = if (problem != null) Colors.accent else Colors.muted,
            fontSize = TextStyles.label,
        )
    }
}

/** Something long-pressed or picked from the menu that needs a rename or a confirmation. */
internal data class Rename(
    val kind: Level,
    val id: String,
    val current: String,
    val sessionId: String? = null,
)

internal data class Confirm(
    val kind: Level,
    val id: String,
    val name: String,
    val sessionId: String? = null,
)

internal enum class Level { Session, Tab, Pane }

private data class TabActionTarget(val sessionId: String, val windowId: String)

/** The bottom sheet open over the terminal. */
internal sealed interface Sheet {
    data object Sessions : Sheet
    data object Actions : Sheet
    data object Navigator : Sheet
    data object CommandPalette : Sheet
    /** New tab: a blank tab, one of the host's launch templates, or Add template…. */
    data object NewTab : Sheet

    /** What a keyboard on the desk can do here: the screen's own keys. */
    data object Shortcuts : Sheet
    data class PaneActions(val blockId: String) : Sheet

    /** Insert path: the host's folders, from where the pane's program is. */
    data object InsertPath : Sheet

    /** A tab's Status details: every record Rex reported for its panes. */
    data class StatusDetails(val windowId: String) : Sheet
}

/** Clear terminal or Reset terminal, asked about before it runs. */
internal enum class Wipe { Clear, Reset }

@Composable
internal fun TermScreen(
    state: PocketState,
    /** The terminal's default text size, which a tab follows until it has a size of its own. */
    fontScale: Float,
    textSizes: TabTextSizeState,
    terminalTypeface: android.graphics.Typeface,
    onBack: () -> Unit,
    onOpenSession: (String) -> Unit,
    onOpenTab: (sessionId: String, windowId: String) -> Unit = { sessionId, _ -> onOpenSession(sessionId) },
    onNewTab: (sessionId: String) -> Unit = { sessionId -> onOpenSession(sessionId) },
    /** The host's launch templates, which New tab offers; and saving them, for Add template… (null leaves it out). */
    templates: List<LaunchTemplate> = emptyList(),
    onTemplates: ((List<LaunchTemplate>) -> Unit)? = null,
    watchPane: (String) -> Flow<TerminalFeed>,
    onRetry: () -> Unit,
    /** The phone's seen mark of a pane, by its id, for Status details. */
    seenMark: (blockId: String) -> String? = { null },
    onDismissNotice: (Long) -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
    upload: UploadStatus?,
    onAttach: (android.net.Uri) -> Unit,
    onCancelUpload: () -> Unit,
    onDismissUpload: () -> Unit,
    onRetryUpload: () -> Unit,
    resizeTerminalOnKeyboard: Boolean,
    onResizeTerminalOnKeyboard: (Boolean) -> Unit,
    /** When the key bar is drawn: always (the default), only with the screen keyboard, or never. */
    keyBarMode: KeyBarMode = KeyBarMode.Always,
    /** True when a keyboard on the desk hides the key bar, as it does unless the person keeps it. */
    keyBarDeskHides: Boolean = true,
    voiceTyping: Boolean = false,
    autocorrect: Boolean = false,
    /** The screen's choices: when the top bar steps aside, full-screen programs' keys and size, the pane's edges. */
    screenPrefs: ScreenPrefs = ScreenPrefs(),
    gestures: GestureSettings = GestureSettings(),
    /** The key bar's keys, in the person's order. */
    keyArrangement: KeyArrangement = KeyArrangement(),
    keyBarCtrlC: CtrlCKey = CtrlCKey.Tap,
    /** True when this pane shares the window with the list, which is then the way back. */
    embedded: Boolean = false,
    /** Display label of the host this terminal belongs to, shown in the session grid switcher. */
    hostLabel: String? = null,
    /** The host this terminal belongs to, which tells its tabs from another host's with the same ids. */
    hostId: String? = null,
    /** Fallback session/pane IDs so a brief reconnect with a null view never disposes TerminalPane. */
    targetSessionId: String? = null,
    targetBlockId: String? = null,
    /** True just after the shown pane changed: draw where the pane sits in its tab for a moment. */
    paneHint: Boolean = false,
    /** True until the one-time pinch hint has been dismissed, or a size changed. */
    pinchHint: Boolean = false,
    onPinchHintSeen: () -> Unit = {},
    /** Opens the app settings sheet directly from the terminal overflow menu or command palette. */
    onOpenSettings: (() -> Unit)? = null,
    /** The person's quick replies: the command palette sends each in one tap. */
    quickReplies: List<String> = emptyList(),
    /** Opens Settings › Terminal › Quick replies, from the command palette; null leaves it out. */
    onEditQuickReplies: (() -> Unit)? = null,
    /** Evaluates whether a program-initiated clipboard read is currently allowed for this pane. */
    canReadClipboard: () -> Boolean = { false },
    /** Whether the notifications of tab [windowId] are muted. */
    tabMuted: (windowId: String) -> Boolean = { false },
    onMuteTab: (windowId: String, muted: Boolean) -> Unit = { _, _ -> },
    /** The host's last pane pictures, held by whoever outlives this screen (the app, across the home); see [PanePictures]. */
    panePictures: PanePictures? = null,
    /** A terminal navigation captured keyboard intent before retiring the preceding screen. */
    restoreKeyboard: Boolean = false,
    onKeyboardRestored: () -> Unit = {},
) {
    val context = LocalContext.current
    // The last pictures of this host's panes, so a tab shown again is drawn at once; see PanePictures.
    val pictures = panePictures ?: rememberPanePictures(null)
    val ime = LocalSoftwareKeyboardController.current
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        // A pane that closed while the picker was up: the view behind its note is not where the file goes.
        if (uri != null && state.closed == null) onAttach(uri)
    }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var gridTabActions by remember { mutableStateOf<TabActionTarget?>(null) }
    var gridSessionActionsId by remember { mutableStateOf<String?>(null) }
    // A Shift or Alt the person can no longer reach is let go, so it never stays held with no key to free it.
    val shiftShown = keyArrangement.isShown(BarKey.Shift)
    val altShown = keyArrangement.isShown(BarKey.Alt)
    var addingTemplate by remember { mutableStateOf(false) }
    var mods by remember(shiftShown, altShown) { mutableStateOf(KeyModifiers()) }
    var link by remember { mutableStateOf<TerminalLink?>(null) }
    var rename by remember { mutableStateOf<Rename?>(null) }
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    var wipe by remember { mutableStateOf<Wipe?>(null) }
    var pendingServerAction by remember { mutableStateOf<ServerAction?>(null) }
    var termSession by remember { mutableStateOf<TerminalSession?>(null) }
    var composeOpen by remember { mutableStateOf(false) }
    var composeDraft by remember { mutableStateOf("") }
    // The pane's editor: what the keyboard key raises, and what Back and the session list drop.
    var keyboard by remember { mutableStateOf<TerminalImeView?>(null) }
    SideEffect { keyboard?.setKeyModifiers(mods.any) }
    val view = state.view
    // The pane on screen was closed elsewhere. The view has moved on to what Rex shows instead, but
    // that is held back behind a note - no pane, no keys, no tab - until the person chooses it.
    val closed = state.closed?.takeIf { view != null && it.sessionId == view.sessionId }
    val tab = if (closed != null) null else view?.activeWindow()
    val focused = if (closed != null) null else view?.focusedBlock()
    val status = focused?.let { state.blockStatus[it.id] }
    val panes = tab?.blocks.orEmpty()

    val paneInput = PaneInput(
        session = { termSession },
        mods = { mods },
        setMods = { mods = it },
        finishIme = { keyboard?.finishInput() },
        onSendKey = { e ->
            onAct { sendKey(e.code, mods = e.mods, text = e.text, codepoint = e.codepoint, consumedMods = e.consumedMods) }
        },
        onPaste = { text -> onAct { paste(text) } },
        onSendComposed = { payload ->
            onAct {
                paste(payload)
                sendKey("enter", mods = "", text = "", codepoint = 0, consumedMods = "")
            }
        },
    )
    // Find in the pane's scrollback: a bar over the pane, its matches drawn on it.
    var findOpen by remember { mutableStateOf(false) }
    var findAgain by remember { mutableIntStateOf(0) }
    val find = remember { FindModel() }
    FindEffects(find, findOpen && focused != null, termSession)

    /** Opens Find, or puts the keys in its field again; a selection of one line is what it looks for. */
    fun openFind() {
        if (focused == null) return
        val picked = termSession?.selectionText().orEmpty()
        if (picked.isNotBlank() && '\n' !in picked) find.query = TextFieldValue(picked.trim())
        findOpen = true
        findAgain++
    }

    fun closeFind() {
        findOpen = false
        // The keys of a desk keyboard go back to the pane.
        keyboard?.pane?.takeIf { it.hardwareKeys }?.requestFocus()
    }
    // The tab's own text size, or the default; see TextSize.kt. A change is made to this tab only.
    val sizeKey = if (view != null && tab != null) TabTextSizes.key(hostId, view.sessionId, tab.id) else null
    val tabScale = sizeKey?.let { textSizes.sizes.of(it, fontScale) } ?: fontScale
    fun setTabScale(next: Float) {
        val key = sizeKey ?: return
        textSizes.sizes = textSizes.sizes.with(key, next, fontScale)
        // Whoever changes the size has found it: the hint has done its job.
        if (pinchHint) onPinchHintSeen()
    }
    fun resetTabScale() {
        val key = sizeKey ?: return
        textSizes.sizes = textSizes.sizes.reset(key)
    }
    // The grid the pane fits at that size, for the Text size row.
    var grid by remember(focused?.id) { mutableStateOf<Pair<Int, Int>?>(null) }

    /** Puts what the clipboard holds into the program, where a key on the bar or the menu asks for it. */
    /**
     * Starts a selection on the pane on screen, its last line selected with handles to drag: the
     * way to select when a long press is set to do something else.
     */
    fun selectText() {
        if (keyboard?.pane?.startSelection() != true) toast(context, context.getString(R.string.select_text_nothing))
    }

    fun pasteClipboard() {
        if (closed != null) return
        if (!paneInput.paste(clipboard(context))) {
            toast(context, context.getString(R.string.toast_clipboard_empty))
        }
    }

    /** Next or previous tab of the session on screen, round the ends. */
    fun stepTab(forward: Boolean) {
        val windows = view?.windows ?: return
        val at = windows.indexOfFirst { it.id == tab?.id }
        if (windows.size < 2 || at < 0) return
        val next = windows[(at + (if (forward) 1 else -1) + windows.size) % windows.size]
        onAct { focusWindow(next.id) }
    }

    val shownTabTitle = if (view != null && tab != null) tabTitle(view, tab, state).text else ""

    /** What the screen does for one of its own keys on a desk keyboard. */
    fun runShortcut(shortcut: AppShortcut) {
        when (shortcut) {
            AppShortcut.Find -> openFind()
            AppShortcut.Copy -> {
                val text = termSession?.selectionText().orEmpty()
                if (text.isEmpty()) {
                    toast(context, context.getString(R.string.toast_nothing_selected))
                } else {
                    clipboardSet(context, text)
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(context, context.getString(R.string.toast_copied))
                }
            }
            AppShortcut.Paste -> if (focused != null) pasteClipboard()
            AppShortcut.NewTab -> if (view != null) onAct { newWindow() }
            AppShortcut.NextTab -> stepTab(forward = true)
            AppShortcut.PreviousTab -> stepTab(forward = false)
            AppShortcut.CloseTab -> if (view != null && tab != null) confirm = Confirm(Level.Tab, tab.id, shownTabTitle)
            AppShortcut.FontBigger -> setTabScale(TextScale.bigger(tabScale))
            AppShortcut.FontSmaller -> setTabScale(TextScale.smaller(tabScale))
            AppShortcut.FontReset -> resetTabScale()
            AppShortcut.Palette -> sheet = Sheet.CommandPalette
            AppShortcut.Home -> onBack()
            AppShortcut.Help -> sheet = Sheet.Shortcuts
        }
    }

    /** A key from a desk keyboard, offered before the program gets it: true when it was the screen's. */
    fun onShortcutKey(event: android.view.KeyEvent, fromFind: Boolean = false): Boolean {
        if (event.action != android.view.KeyEvent.ACTION_DOWN) return false
        val shortcut = shortcutOf(event) ?: return false
        // Copy and paste in Find's field are the field's own.
        if (fromFind && shortcut.fieldKeeps) return false
        // A held key does not open tab after tab; only the text size steps on.
        if (event.repeatCount > 0 && !shortcut.repeats) return true
        runShortcut(shortcut)
        return true
    }
    TerminalShortcutsShown()

    /** The pane's whole output, screen and scrollback, on the clipboard: the menu's, the palette's and the selection's Copy output. */
    fun copyOutput() {
        onAct {
            val out = paneText()
            if (out.text.isBlank()) {
                toast(context, context.getString(R.string.toast_output_empty))
            } else {
                clipboardSet(context, out.text)
                // Android 13 and later say a copy was made themselves.
                if (out.cut) {
                    toast(context, context.getString(R.string.toast_output_copied_cut))
                } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    toast(context, context.getString(R.string.toast_output_copied))
                }
            }
        }
    }

    fun shareOutput() {
        onAct {
            val out = paneText()
            if (out.text.isBlank()) toast(context, context.getString(R.string.toast_output_empty)) else shareText(context, out.text)
        }
    }

    /** A folder for Insert path, read through the session; null when it could not be in time. */
    suspend fun listFolder(path: String): DirListing? {
        val answer = CompletableDeferred<DirListing?>()
        onAct {
            try {
                answer.complete(listDir(path))
            } finally {
                answer.complete(null)
            }
        }
        return withTimeoutOrNull(LIST_DIR_WAIT_MS) { answer.await() }
    }

    /**
     * The path Insert path picked, typed into the pane as a paste: nothing runs until Return. The
     * pane first goes back to its newest output, where the prompt the path lands on is.
     */
    fun insertPath(word: String) {
        paneInput.paste(word)
    }
    fun sendComposed(text: String) {
        if (paneInput.sendComposed(text)) composeDraft = ""
    }

    /** A quick reply from the command palette: pasted into the pane on screen, then Return. */
    fun sendQuickReply(text: String) {
        val v = view ?: return
        val pane = focused ?: return
        onAct { replyTo(v.sessionId, pane.id, text) }
    }

    fun toggleCompose() {
        if (closed != null && !composeOpen) return
        if (composeOpen) {
            composeOpen = false
        } else {
            keyboard?.finishInput()
            keyboard?.clearFocus()
            composeOpen = true
            ime?.show()
        }
    }

    val imeUp = imeShown()

    // Typing goes straight to the terminal, or through the optional Compose Input box when toggled.
    fun toggleKeyboard() {
        if (composeOpen) {
            if (imeUp) {
                ime?.hide()
            } else {
                ime?.show()
            }
            return
        }
        val target = keyboard ?: return
        // Whether the keyboard is up, not whether the pane has focus: the IME can be showing while
        // focus sits in its own window, and then the same key must put it away.
        if (target.imeUp()) target.hideIme() else target.showIme()
    }

    // Full screen is this screen's own: it survives a rotation, and is gone once the terminal is left.
    var fullScreen by rememberSaveable { mutableStateOf(false) }
    val toggleFullScreen = { fullScreen = TermChrome(fullScreen).toggled().fullScreen }
    val chrome = TermChrome(fullScreen)
    SystemBars(shown = chrome.systemBars)

    // Back undoes what is open over the pane first, compose input, then Find; otherwise it leaves
    // the terminal for the home.
    BackHandler(onBack = {
        when {
            composeOpen -> composeOpen = false
            findOpen -> closeFind()
            else -> onBack()
        }
    })
    // In full screen Back first brings the bars back: the later handler is the one asked first.
    BackHandler(enabled = chrome.fullScreen) { chrome.back()?.let { fullScreen = it.fullScreen } }
    // Help asked for a place: its menu or its key bar, over the pane with the bars in place; any
    // other place has nothing of the terminal's over it.
    GuideOpens(ALL_GUIDE_PLACES) { asked ->
        sheet = if (asked.place == GuidePlace.TermMenu) Sheet.Actions else null
        if (asked.place.terminal) fullScreen = false
        // The key bar is there once the compose input is, whether the keyboard is up or not.
        if (asked.place == GuidePlace.KeyBar) composeOpen = true
    }

    // One paper for the whole screen, the terminal's: the top bar and the dock float on it, as they
    // do in the reference, instead of sitting on bands of a second grey.
    //
    // The pane holds its PTY grid while the keyboard is open unless its saved resize mode is enabled.
    // In that mode, the settled keyboard inset gives full-screen programs a smaller grid to reflow.
    // The keyboard is measured from the window's bottom edge, and the pane's bottom edge is the
    // navigation bar above it - the dock lives under the pane but rises with the keyboard, so it
    // covers the pane no matter where the pane sits. Only the part of the keyboard above the
    // navigation bar covers the pane, and moving by more would hide rows off the top for nothing.
    val hardwareKeys = rememberHardwareKeyboard()
    var bottomPx by remember { mutableIntStateOf(0) }
    val activeSessionId = view?.sessionId ?: targetSessionId
    val shown = focused?.id ?: targetBlockId
    // Keep an unconsumed handoff through a temporarily missing pane as well as a direct switch.
    var restoreIme by remember { mutableStateOf(false) }
    var previousSession by remember { mutableStateOf(activeSessionId) }
    var previousPane by remember { mutableStateOf(shown) }
    if (previousSession != activeSessionId || previousPane != shown) {
        previousSession = activeSessionId
        previousPane = shown
        if (imeUp && keyboard?.hasFocus() == true) restoreIme = true
    }
    LaunchedEffect(restoreIme, keyboard, restoreKeyboard) {
        val editor = keyboard
        if (editor != null && (restoreIme || restoreKeyboard)) {
            restoreIme = false
            if (restoreKeyboard) onKeyboardRestored()
            editor.showIme()
        }
    }
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    val imeBottomPx = imeInsets.getBottom(density)
    // A program on the alternate screen (nvim, htop, less) fills every row of its grid and has no
    // history to scroll to, so a grid held at the full height with the keyboard over it hides the
    // program's first rows - the line being typed into among them. It resizes with the keyboard
    // whatever the pane's switch says; the switch is for the programs that can do without the rows.
    var alternateScreen by remember(activeSessionId, shown) { mutableStateOf(false) }
    // The colour around the pane's grid, which the view reports: the program's own background when
    // it paints one (nvim's colour scheme), else the terminal's. The pane's margins take it, so they
    // are not a black frame around an editor with a background of its own.
    var paneEdge by remember(activeSessionId, shown) { mutableStateOf<Int?>(null) }
    // The header and the pane row step aside in full screen, and otherwise as the person chose; by
    // default while the docked software keyboard is up over a full-screen program or a pane set to
    // resize with it. A compact held-grid viewport needs room for its cursor too; hiding chrome
    // changes only its visible area, not the shell's frozen grid. What stays to reach the menu and
    // the keyboard is decided in one place, with the key bar's.
    val controls = termControls(
        fullScreen = chrome.fullScreen,
        keyBarMode = keyBarMode,
        hardwareKeyboard = hardwareKeys,
        keyBarDeskHides = keyBarDeskHides,
        keyBarInFullScreen = screenPrefs.keyBarInFullScreen,
        topBarHide = screenPrefs.topBarHide,
        imeUp = imeUp,
        imeBottomPx = imeBottomPx,
        resizeOnKeyboard = resizeTerminalOnKeyboard,
        alternateScreen = alternateScreen,
        windowHeightDp = LocalConfiguration.current.screenHeightDp,
        composeOpen = composeOpen,
        paneClosed = closed != null,
    )
    val showKeyBar = controls.keyBar
    val keyBarTransition = remember { MutableTransitionState(showKeyBar) }
    keyBarTransition.targetState = showKeyBar
    val resizeForKeyboard = terminalResizesForKeyboard(resizeTerminalOnKeyboard, alternateScreen, screenPrefs.resize)
    val freezeGrid = shouldFreezeTerminalGrid(
        imeVisible = imeUp,
        imeBottomPx = imeBottomPx,
        composeOpen = composeOpen,
        keyBarAnimating = !keyBarTransition.isIdle,
        keyBarTemporary = keyBarMode.temporary(showKeyBar),
        resizeOnKeyboard = resizeForKeyboard,
    )
    // Read again as the pane is measured: the inset that layout uses arrives before this composition.
    val holdGridAtLayout = { layoutHoldsTerminalGrid(resizeForKeyboard, imeInsets.getBottom(density)) }

    // In full screen the phone's bars are hidden, so the pane reaches the edges; a swipe brings them
    // over it for a moment without taking room. A camera cutout keeps the text out from under it at
    // the sides, where it would hide the start of every line; at the top of a phone held upright it
    // would cost a whole band of rows for a punch hole.
    //
    // The room for the bars follows full screen itself, not the bars' insets as last heard: Compose
    // drops the insets sent while a bar animation is being prepared and takes them at its end only
    // when it had a duration, so with animations off, or a bar that goes without one, the old insets
    // stayed - a band at the bottom - until the keyboard sent new ones. The bars' sizes while hidden
    // are known all along, so leaving full screen makes room for them at once too.
    val cutout = if (chrome.fullScreen) WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal) else WindowInsets.displayCutout
    val bars = if (chrome.fullScreen) Modifier else Modifier.windowInsetsPadding(systemBarsRoom())
    Box(Modifier.fillMaxSize().background(if (chrome.fullScreen) Colors.pane else Colors.terminal).then(bars).windowInsetsPadding(cutout)) {
        Column(
            Modifier.fillMaxSize()
                .imePadding()
                .padding(bottom = with(density) { bottomPx.toDp() }),
        ) {
            // In full screen, or with the keyboard resizing the pane, the header steps aside: the
            // terminal keeps the height a phone has none to spare of. It comes back when they go.
            if (controls.topBar) {
                SessionTopBar(
                    state = state,
                    view = view,
                    tab = tab,
                    status = status,
                    onBack = onBack,
                    showBack = !embedded,
                    onNavigate = { if (view != null) sheet = Sheet.Navigator },
                    onMore = { sheet = Sheet.Actions },
                )
            }
            // The pane sits on its own paper: white in the day, the page at night, edge to edge, the
            // way a terminal fills the screen. A terminal on it has the terminal's colours, which
            // Settings › Themes can set apart from the app's; the note in its place is the app's.
            // Banners float over it so they never resize the PTY.
            val paper = if (closed != null && view != null) Colors.terminal else paneEdge?.let { Color(it) } ?: Colors.pane
            Box(Modifier.weight(1f).fillMaxWidth().background(paper).clipToBounds().testTag(PANE_TAG).guideTarget(GuideSpot.Pane.takeIf { focused != null })) {
                if (closed != null && view != null) {
                    ClosedPaneNote(
                        closed = closed,
                        next = view.activeWindow()?.let { tabTitle(view, it, state).text },
                        onShowNext = { onAct { leaveClosedPane() } },
                        onNewTab = { onNewTab(view.sessionId) },
                        onSessions = onBack.takeIf { !embedded },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else key(activeSessionId, shown) {
                    TerminalPane(
                        blockId = shown.orEmpty(),
                        feeds = watchPane,
                        fontScale = tabScale,
                        terminalTypeface = terminalTypeface,
                        onFont = ::setTabScale,
                        onInput = { bytes ->
                            if (activeSessionId != null && shown != null) onAct { writeBytesTo(activeSessionId, shown, bytes) }
                        },
                        onTyped = paneInput::typed,
                        onLink = { link = it },
                        onPaste = { pasteClipboard() },
                        onShare = { shareText(context, it) },
                        onCopyOutput = ::copyOutput,
                        onResize = { cols, rows, cw, ch -> onAct { setSize(cols, rows, cw, ch) } },
                        onGrid = { columns, rows -> grid = columns to rows },
                        onSession = { termSession = it },
                        onKeyboard = { keyboard = it },
                        hardwareKeyboard = hardwareKeys,
                        voiceTyping = voiceTyping,
                        autocorrect = autocorrect,
                        fullScreenKeyByKey = screenPrefs.keyByKey,
                        programEdges = screenPrefs.paneEdge == PaneEdge.Program,
                        gestures = gestures,
                        fullScreen = chrome.fullScreen,
                        onFullScreen = toggleFullScreen,
                        freezeGrid = freezeGrid,
                        holdGrid = holdGridAtLayout,
                        onAlternateScreen = { alternateScreen = it },
                        onEdgeBackground = { paneEdge = it },
                        // A horizontal swipe on the pane moves to the pane beside it, as the dots
                        // under it say there is one.
                        onSwipe = { forward ->
                            if (panes.size > 1) {
                                val index = panes.indexOfFirst { it.id == focused?.id }
                                val next = (index + if (forward) 1 else -1).coerceIn(0, panes.lastIndex)
                                if (next != index) onAct { focusBlock(panes[next].id) }
                            }
                        },
                        onShortcut = { event -> onShortcutKey(event) },
                        canReadClipboard = canReadClipboard,
                        onError = { onAct { note(it.toProblem()) } },
                        pictures = pictures,
                        modifier = Modifier.fillMaxSize()
                            .padding(horizontal = 3.dp, vertical = 2.dp),
                    )
                }
                val tabBar = tab?.let { tabProgress(it, state.progress) }
                if (tabBar != null) ProgressLine(tabBar, Modifier.align(Alignment.TopCenter))
                Column(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    TermBanner(state, onRetry = onRetry, onDismiss = onDismissNotice)
                    OtherHolderNotice(
                        visible = state.phase == Phase.Live && !state.owning && closed == null,
                        onClick = { onAct { takeOver() } },
                    )
                }
                PaneLayoutHint(
                    placements = tab?.placements.orEmpty(),
                    shown = shown,
                    visible = paneHint,
                    onSelect = { blockId -> if (blockId != shown) onAct { focusBlock(blockId) } },
                    modifier = Modifier.align(Alignment.TopEnd),
                )
                // Find, over the pane's top rows rather than taking a row from it: the program keeps
                // its size while the person looks through what it printed.
                if (findOpen && focused != null) {
                    key(findAgain) {
                        FindBar(
                            find,
                            onClose = ::closeFind,
                            modifier = Modifier.align(Alignment.TopCenter),
                            onShortcut = { onShortcutKey(it, fromFind = true) },
                        )
                    }
                }
                // Once, over the foot of the pane: the gesture nothing on screen names.
                if (pinchHint && focused != null && sheet == null) {
                    PinchHint(onDismiss = onPinchHintSeen, modifier = Modifier.align(Alignment.BottomCenter))
                }
                // The way back out of full screen, always on screen while it is on: small, in the
                // corner a video player uses, and over the pane rather than taking a row from it.
                if (controls.exitFullScreen) {
                    RoundButton(
                        R.drawable.ic_fullscreen_exit,
                        stringResource(R.string.action_exit_full_screen),
                        toggleFullScreen,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                        plate = Colors.key.copy(alpha = 0.85f),
                        size = 36.dp,
                        iconSize = 20.dp,
                    )
                }
                // The menu's own button while the header stays away outside full screen with the
                // keyboard down (Top bar hides in full-screen programs, in nvim): in the same corner,
                // over the pane, so the program's grid does not change for it.
                if (controls.menuButton) {
                    RoundButton(
                        R.drawable.ic_more,
                        stringResource(R.string.action_more),
                        { sheet = Sheet.Actions },
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).testTag(MENU_BUTTON_TAG),
                        plate = Colors.key.copy(alpha = 0.85f),
                        size = 36.dp,
                        iconSize = 20.dp,
                    )
                }
            }
        }
        // The bottom of the screen, on its own: the pane's size is measured above without it, so the
        // keyboard can lift this stack without the terminal ever changing shape.
        // The key bar is always there unless Settings › Keyboard › Key bar says otherwise: only
        // while the screen keyboard or Compose Input is up (as Rex iOS), or never; a desk keyboard
        // hides it too unless the person keeps it.
        Box(Modifier.align(Alignment.BottomCenter).imePadding()) {
            Column(Modifier.onSizeChanged { bottomPx = it.height }.testTag(DOCK_TAG)) {
                DockControls(
                    state = state,
                    view = view,
                    tab = tab,
                    focused = focused,
                    composeOpen = composeOpen,
                    composeDraft = composeDraft,
                    onComposeDraft = { composeDraft = it },
                    attachReady = upload?.running != true,
                    onAttach = { filePicker.launch("*/*") },
                    onSendCompose = { sendComposed(composeDraft) },
                    multiPane = panes.size > 1,
                    controls = controls,
                    paneClosed = closed != null,
                    onAct = onAct,
                    onPaneActions = { block -> sheet = Sheet.PaneActions(block.id) },
                    onKeyboard = { toggleKeyboard() },
                )
                upload?.let {
                    ReachableWidth {
                        UploadPill(
                            status = it,
                            onCancel = onCancelUpload,
                            onDismiss = onDismissUpload,
                            onRetry = onRetryUpload,
                        )
                    }
                }
                AnimatedVisibility(
                    visibleState = keyBarTransition,
                    enter = fadeIn(tween(140)) + expandVertically(tween(160)),
                    exit = fadeOut(tween(120)) + shrinkVertically(tween(140)),
                ) {
                    // The dock is one hand's reach wide, whatever the window is: a tablet or a desk
                    // window keeps the keys together in the middle instead of spreading them across
                    // the bottom edge.
                    ReachableWidth {
                        KeyBar(
                            mods = mods,
                            busy = status?.state == "working" || status?.state == "blocked",
                            imeUp = imeUp,
                            composeOpen = composeOpen,
                            resizeOnKeyboard = resizeTerminalOnKeyboard,
                            onResizeOnKeyboardToggle = {
                                onResizeTerminalOnKeyboard(!resizeTerminalOnKeyboard)
                            },
                            onCommandPalette = { sheet = Sheet.CommandPalette },
                            onComposeToggle = { toggleCompose() },
                            onFullScreen = toggleFullScreen,
                            // As the palette's row: a folder browser needs a pane that is open.
                            onInsertPath = { if (focused != null && closed == null) sheet = Sheet.InsertPath },
                            onMod = {
                                keyboard?.finishInput()
                                mods = mods.tap(it, SystemClock.uptimeMillis())
                            },
                            onKey = { key, own -> paneInput.press(key, own) },
                            onDeskKey = { paneInput.pressDesk(it) },
                            arrangement = keyArrangement,
                            ctrlC = keyBarCtrlC,
                            onNewLine = { paneInput.press(KeyPress("enter", 0), "shift") },
                            onPaste = { pasteClipboard() },
                            onAttach = { filePicker.launch("*/*") },
                            attachReady = upload?.running != true,
                            onKeyboard = { toggleKeyboard() },
                        )
                    }
                }
            }
        }
    }

    when (val open = sheet) {
        null -> Unit
        Sheet.Sessions -> SessionSheet(
            state = state,
            onDismiss = { sheet = null },
            onOpen = { id -> if (id != state.activeSessionId) onOpenSession(id) },
            onCreate = { onAct { createShell(null) } },
        )
        Sheet.Actions -> TermActionSheet(
            state = state,
            view = view,
            tab = tab,
            focused = focused,
            panes = panes,
            status = status,
            closed = closed,
            imeUp = imeUp,
            upload = upload,
            tabScale = tabScale,
            fontScale = fontScale,
            grid = grid,
            tabMuted = tabMuted,
            onOpenSettings = onOpenSettings,
            onDismiss = { sheet = null },
            onSheet = { sheet = it },
            onAct = onAct,
            onRename = { rename = it },
            onConfirm = { confirm = it },
            onFind = { openFind() },
            onCopyOutput = { copyOutput() },
            onShareOutput = { shareOutput() },
            onTabScale = ::setTabScale,
            onResetTabScale = ::resetTabScale,
            onMuteTab = onMuteTab,
            onFullScreen = toggleFullScreen,
            onPaste = { pasteClipboard() },
            onAttach = { filePicker.launch("*/*") },
            onKeyboard = { toggleKeyboard() },
            onToggleCompose = { toggleCompose() },
            onSelectText = { selectText() },
            onWipe = { wipe = it },
        )
        Sheet.CommandPalette -> TermCommandPalette(
            state = state,
            view = view,
            tab = tab,
            focused = focused,
            panes = panes,
            status = status,
            closed = closed,
            templates = templates,
            upload = upload,
            canSizeTab = sizeKey != null,
            tabScale = tabScale,
            resizeTerminalOnKeyboard = resizeTerminalOnKeyboard,
            quickReplies = quickReplies,
            onOpenSettings = onOpenSettings,
            onEditQuickReplies = onEditQuickReplies,
            onDismiss = { sheet = null },
            onSheet = { sheet = it },
            onAct = onAct,
            onOpenSession = onOpenSession,
            onRename = { rename = it },
            onConfirm = { confirm = it },
            onServerActionArgs = { pendingServerAction = it },
            onToggleCompose = { toggleCompose() },
            onFullScreen = toggleFullScreen,
            onResizeTerminalOnKeyboard = onResizeTerminalOnKeyboard,
            onPaste = { pasteClipboard() },
            onCopyOutput = { copyOutput() },
            onShareOutput = { shareOutput() },
            onAttach = { filePicker.launch("*/*") },
            onScrollTop = { termSession?.scroll(-100_000) },
            onScrollBottom = { termSession?.scrollToBottom() },
            onFind = { openFind() },
            onTabScale = ::setTabScale,
            onResetTabScale = ::resetTabScale,
            onQuickReply = ::sendQuickReply,
            imeUp = imeUp,
            onKeyboard = { toggleKeyboard() },
            onSelectText = { selectText() },
            onWipe = { wipe = it },
            onOpenTab = onOpenTab,
            onHome = onBack,
        )
        Sheet.Navigator -> if (view != null) {
            TermNavigatorSheet(
                state = state,
                view = view,
                hostLabel = hostLabel ?: state.endpointLabel,
                onClearGrid = {
                    gridTabActions = null
                    gridSessionActionsId = null
                },
                onSheet = { sheet = it },
                onAct = onAct,
                onOpenTab = onOpenTab,
                onNewTab = onNewTab,
                onOpenSession = onOpenSession,
                onTabActions = { gridTabActions = it },
                onSessionActions = { gridSessionActionsId = it },
            )
        }
        Sheet.Shortcuts -> ShortcutsSheet(onDismiss = { sheet = null }, onRun = ::runShortcut)
        Sheet.InsertPath -> if (focused != null) {
            InsertPathSheet(
                list = { path -> listFolder(path) },
                onInsert = ::insertPath,
                onDismiss = { sheet = null },
            )
        }
        Sheet.NewTab -> NewTabSheet(
            templates = templates,
            canAddTemplate = onTemplates != null,
            onDismiss = { sheet = null },
            onAct = onAct,
            onAddTemplate = { addingTemplate = true },
        )
        is Sheet.StatusDetails -> {
            // Gone with its tab, as the tab's sheet is.
            val details = tabDetails(state, open.windowId, seenMark)
            if (view != null && details != null) {
                StatusDetailsSheet(tabTitle(view, details.window, state).text, details) { sheet = null }
            } else {
                LaunchedEffect(open) { sheet = null }
            }
        }
        is Sheet.PaneActions -> PaneActionsSheet(
            blockId = open.blockId,
            state = state,
            tab = tab,
            onDismiss = { sheet = null },
            onRename = { rename = it },
            onConfirm = { confirm = it },
        )
    }

    gridTabActions?.let { target ->
        GridTabActionsSheet(
            target = target,
            state = state,
            view = view,
            onDismiss = { gridTabActions = null },
            onRename = { rename = it },
            onConfirm = { confirm = it },
        )
    }

    gridSessionActionsId?.let { targetSessionId ->
        GridSessionActionsSheet(
            targetSessionId = targetSessionId,
            state = state,
            onDismiss = { gridSessionActionsId = null },
            onSheet = { sheet = it },
            onAct = onAct,
            onNewTab = onNewTab,
            onRename = { rename = it },
            onConfirm = { confirm = it },
            onOpenSettings = onOpenSettings,
        )
    }

    if (addingTemplate && onTemplates != null) {
        TemplateDialog(initial = null, onDismiss = { addingTemplate = false }) { saved ->
            onTemplates((templates + saved).take(LaunchTemplate.MAX_ITEMS))
            addingTemplate = false
            // Back to New tab, where the new template now waits for its tap.
            sheet = Sheet.NewTab
        }
    }

    link?.let { pressed -> TermLinkSheet(pressed, state, onDismiss = { link = null }, onAct = onAct) }
    rename?.let { target -> TermRenameDialog(target, onDismiss = { rename = null }, onAct = onAct) }
    confirm?.let { target -> TermConfirmDialog(target, onDismiss = { confirm = null }, onAct = onAct) }
    wipe?.let { target -> TermWipeDialog(target, onDismiss = { wipe = null }, onAct = onAct) }
    pendingServerAction?.let { action -> ServerActionArgsDialog(action, onDismiss = { pendingServerAction = null }, onAct = onAct) }
}

// The pieces of the terminal screen below are its own, split out of TermScreen so that its body
// stays small enough for a debug (non-optimised) dex to pass the ART verifier: one composable of
// ~1200 lines was rejected with "type Conflict unexpected as arg to if-eqz".

/**
 * The row over the key bar: the compose input while it is open, the pane row when the tab has more
 * than one pane, or else the floating split and keyboard buttons.
 */
@Composable
private fun DockControls(
    state: PocketState,
    view: SessionView?,
    tab: WindowInfo?,
    focused: BlockInfo?,
    composeOpen: Boolean,
    composeDraft: String,
    onComposeDraft: (String) -> Unit,
    attachReady: Boolean,
    onAttach: () -> Unit,
    onSendCompose: () -> Unit,
    multiPane: Boolean,
    controls: TermControls,
    paneClosed: Boolean,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
    onPaneActions: (BlockInfo) -> Unit,
    onKeyboard: () -> Unit,
) {
    val composeTarget = if (view != null && tab != null) tabTitle(view, tab, state).text else stringResource(R.string.app_name)
    if (composeOpen) {
        ReachableWidth {
            ComposeInputBar(
                targetName = composeTarget,
                text = composeDraft,
                onTextChange = onComposeDraft,
                attachReady = attachReady,
                onAttach = onAttach,
                onSend = onSendCompose,
            )
        }
    } else if (multiPane && controls.topBar) {
        // The pane row goes the same way as the header while the keyboard resizes the pane:
        // the keys stay, the row of switches above them does not.
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp, bottom = if (controls.keyBar) 0.dp else 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            PaneBar(
                tab = tab,
                focused = focused,
                status = state.blockStatus,
                programs = state.programs,
                progress = state.progress,
                canSplit = state.phase == Phase.Live,
                showKeyboardButton = controls.keyboardButton,
                onSelect = { block -> onAct { focusBlock(block.id) } },
                onActions = onPaneActions,
                onSplit = { onAct { split(vertical = false) } },
                onKeyboard = onKeyboard,
            )
        }
    } else if (!controls.keyBar && !paneClosed && (controls.topBar || controls.keyboardButton)) {
        // Clean minimal floating controls when the keyboard is down (aligned with Rex iOS). With the
        // header away (and the pane row with it) only the keyboard button stays: the way back to the
        // keyboard, which no setting may take away.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.phase == Phase.Live && controls.topBar) {
                RoundButton(
                    R.drawable.ic_add,
                    stringResource(R.string.menu_split_right),
                    { onAct { split(vertical = false) } },
                    modifier = Modifier.floating(),
                    size = 44.dp,
                    iconSize = 20.dp,
                )
            }
            if (controls.keyboardButton) {
                RoundButton(
                    R.drawable.ic_keyboard,
                    stringResource(R.string.key_keyboard),
                    onKeyboard,
                    modifier = Modifier.floating(),
                    size = 44.dp,
                    iconSize = 20.dp,
                )
            }
        }
    }
}

/** The terminal's menu, from the top bar's More. */
@Composable
private fun TermActionSheet(
    state: PocketState,
    view: SessionView?,
    tab: WindowInfo?,
    focused: BlockInfo?,
    panes: List<BlockInfo>,
    status: ProgramRecord?,
    closed: ClosedPane?,
    imeUp: Boolean,
    upload: UploadStatus?,
    tabScale: Float,
    fontScale: Float,
    grid: Pair<Int, Int>?,
    tabMuted: (windowId: String) -> Boolean,
    onOpenSettings: (() -> Unit)?,
    onDismiss: () -> Unit,
    onSheet: (Sheet?) -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
    onRename: (Rename) -> Unit,
    onConfirm: (Confirm) -> Unit,
    onFind: () -> Unit,
    onCopyOutput: () -> Unit,
    onShareOutput: () -> Unit,
    onTabScale: (Float) -> Unit,
    onResetTabScale: () -> Unit,
    onMuteTab: (windowId: String, muted: Boolean) -> Unit,
    onFullScreen: () -> Unit,
    onPaste: () -> Unit,
    onAttach: () -> Unit,
    onKeyboard: () -> Unit,
    onToggleCompose: () -> Unit,
    onSelectText: () -> Unit,
    onWipe: (Wipe) -> Unit,
) {
    ActionSheet(onDismiss = onDismiss) {
        // First the palette, Find and the shortcuts, then the key bar's keys that act on the phone
        // rather than send a key, in the bar's order, whatever the bar shows: Settings can keep the
        // bar away, a keyboard on the desk can hide it, Arrange keys can leave a key off it, and
        // full screen hides it all.
        Group {
            // Everything below, and every tab and session, searchable.
            SheetItem(stringResource(R.string.command_palette), icon = R.drawable.ic_bolt) { onSheet(Sheet.CommandPalette) }
            if (focused != null) {
                SheetItem(stringResource(R.string.find_title), icon = R.drawable.ic_search, modifier = Modifier.guideTarget(GuideSpot.TermFind)) { onFind() }
            }
            SheetItem(stringResource(R.string.shortcuts_title), icon = R.drawable.ic_keyboard) { onSheet(Sheet.Shortcuts) }
            // Paste, Send a file, Insert path, the keyboard and Compose act on the pane on screen; a
            // closed pane takes no input.
            val takesInput = focused != null && closed == null
            if (takesInput) {
                SheetItem(stringResource(R.string.key_paste), icon = R.drawable.ic_paste) { onPaste() }
                // One file at a time, as the bar's key.
                if (upload?.running != true) {
                    SheetItem(stringResource(R.string.upload_attach), icon = R.drawable.ic_attach_file) { onAttach() }
                }
                SheetItem(stringResource(R.string.insert_path), icon = R.drawable.ic_folder, modifier = Modifier.guideTarget(GuideSpot.TermInsertPath)) { onSheet(Sheet.InsertPath) }
                SheetItem(
                    stringResource(if (imeUp) R.string.menu_hide_keyboard else R.string.menu_show_keyboard),
                    icon = if (imeUp) R.drawable.ic_keyboard_hide else R.drawable.ic_keyboard,
                ) { onKeyboard() }
            }
            SheetItem(stringResource(R.string.action_full_screen), icon = R.drawable.ic_fullscreen, modifier = Modifier.guideTarget(GuideSpot.TermFullScreen)) { onFullScreen() }
            if (takesInput) {
                SheetItem(stringResource(R.string.compose_toggle), icon = R.drawable.ic_compose) { onToggleCompose() }
            }
        }
        Group {
            SheetItem(stringResource(R.string.menu_split_right), icon = R.drawable.ic_split_right, modifier = Modifier.guideTarget(GuideSpot.TermSplit)) { onAct { split(vertical = false) } }
            SheetItem(stringResource(R.string.menu_split_below), icon = R.drawable.ic_split_below) { onAct { split(vertical = true) } }
            if (focused != null) {
                SheetItem(stringResource(R.string.menu_rename_pane), icon = R.drawable.ic_edit) {
                    onRename(Rename(Level.Pane, focused.id, focused.label))
                }
            }
            if (focused != null && panes.size > 1) {
                SheetItem(stringResource(R.string.menu_close_pane), Colors.danger, icon = R.drawable.ic_close) {
                    onConfirm(Confirm(Level.Pane, focused.id, paneTitle(focused, status, state.programs[focused.id])))
                }
            }
        }
        // What the pane shows: taken (selected, copied, shared), then erased by Rex's own two pane
        // actions, each asking first.
        if (focused != null) {
            Group(stringResource(R.string.group_terminal)) {
                // Selecting without a long press, which may be set to do something else.
                SheetItem(stringResource(R.string.select_text), icon = R.drawable.ic_text_select) { onSelectText() }
                SheetItem(stringResource(R.string.menu_copy_output), icon = R.drawable.ic_copy, modifier = Modifier.guideTarget(GuideSpot.TermCopyOutput)) { onCopyOutput() }
                SheetItem(stringResource(R.string.menu_share_output), icon = R.drawable.ic_share) { onShareOutput() }
                if (closed == null) {
                    SheetItem(stringResource(R.string.palette_clear_terminal), Colors.danger, icon = R.drawable.ic_clear_all) { onWipe(Wipe.Clear) }
                    SheetItem(stringResource(R.string.palette_reset_terminal), Colors.danger, icon = R.drawable.ic_restart) { onWipe(Wipe.Reset) }
                }
            }
        }
        if (view != null && tab != null) {
            val activeTabTitle = tabTitle(view, tab, state).text
            Group {
                SheetItem(stringResource(R.string.menu_new_tab), icon = R.drawable.ic_add, modifier = Modifier.guideTarget(GuideSpot.TermNewTab)) { onSheet(Sheet.NewTab) }
                SheetItem(stringResource(R.string.menu_rename_tab), icon = R.drawable.ic_edit) {
                    onRename(Rename(Level.Tab, tab.id, tab.label))
                }
                SheetItem(stringResource(R.string.status_details), icon = R.drawable.ic_eye) { onSheet(Sheet.StatusDetails(tab.id)) }
                // The tab's text size, which only a pinch reached before: − / +, Reset, the grid.
                if (focused != null) {
                    TextSizeRow(tabScale, fontScale, grid, onScale = onTabScale, onReset = onResetTabScale, modifier = Modifier.guideTarget(GuideSpot.TermTextSize))
                }
                // Its panes' notifications off, or on again.
                val muted = tabMuted(tab.id)
                SheetItem(
                    stringResource(if (muted) R.string.menu_unmute_tab else R.string.menu_mute_tab),
                    icon = if (muted) R.drawable.ic_notifications else R.drawable.ic_notifications_off,
                    modifier = Modifier.guideTarget(GuideSpot.TermMuteTab),
                ) { onMuteTab(tab.id, !muted) }
                SheetItem(stringResource(R.string.menu_close_tab), Colors.danger, icon = R.drawable.ic_close) {
                    onConfirm(Confirm(Level.Tab, tab.id, activeTabTitle))
                }
            }
        }
        Group(stringResource(R.string.level_session)) {
            SheetItem(stringResource(R.string.header_sessions), icon = R.drawable.ic_sessions) { onSheet(Sheet.Sessions) }
            if (view != null) {
                SheetItem(stringResource(R.string.menu_rename_session), icon = R.drawable.ic_edit) {
                    onRename(Rename(Level.Session, view.sessionId, view.label))
                }
                SheetItem(stringResource(R.string.menu_kill_session), Colors.danger, icon = R.drawable.ic_delete) {
                    onConfirm(Confirm(Level.Session, view.sessionId, view.label))
                }
            }
        }
        if (onOpenSettings != null) {
            Group {
                SheetItem(stringResource(R.string.settings), icon = R.drawable.ic_settings) { onOpenSettings() }
            }
        }
        LocalGuide.current?.let { guide ->
            Group {
                SheetItem(stringResource(R.string.guide_menu), icon = R.drawable.ic_help, modifier = Modifier.guideTarget(GuideSpot.TermHelp)) { guide.openHelp() }
            }
        }
    }
}

/** The command palette over the terminal: everything the screen can do, by name. */
@Composable
private fun TermCommandPalette(
    state: PocketState,
    view: SessionView?,
    tab: WindowInfo?,
    focused: BlockInfo?,
    panes: List<BlockInfo>,
    status: ProgramRecord?,
    closed: ClosedPane?,
    templates: List<LaunchTemplate>,
    upload: UploadStatus?,
    /** True when the tab on screen can have a text size of its own. */
    canSizeTab: Boolean,
    tabScale: Float,
    resizeTerminalOnKeyboard: Boolean,
    quickReplies: List<String>,
    onOpenSettings: (() -> Unit)?,
    onEditQuickReplies: (() -> Unit)?,
    onDismiss: () -> Unit,
    onSheet: (Sheet?) -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
    onOpenSession: (String) -> Unit,
    onRename: (Rename) -> Unit,
    onConfirm: (Confirm) -> Unit,
    /** A server action that needs arguments: asked for in a dialog before it runs. */
    onServerActionArgs: (ServerAction) -> Unit,
    onToggleCompose: () -> Unit,
    onFullScreen: () -> Unit,
    onResizeTerminalOnKeyboard: (Boolean) -> Unit,
    onPaste: () -> Unit,
    onCopyOutput: () -> Unit,
    onShareOutput: () -> Unit,
    onAttach: () -> Unit,
    onScrollTop: () -> Unit,
    onScrollBottom: () -> Unit,
    onFind: () -> Unit,
    onTabScale: (Float) -> Unit,
    onResetTabScale: () -> Unit,
    onQuickReply: (String) -> Unit,
    imeUp: Boolean,
    onKeyboard: () -> Unit,
    onSelectText: () -> Unit,
    onWipe: (Wipe) -> Unit,
    onOpenTab: (sessionId: String, windowId: String) -> Unit,
    /** Back to the hosts: the home. */
    onHome: () -> Unit,
) {
    val context = LocalContext.current
    val copied = stringResource(R.string.toast_copied)
    val navGroup = stringResource(R.string.command_group_navigation)
    val tabsGroup = stringResource(R.string.command_group_tabs)
    val panesGroup = stringResource(R.string.command_group_panes)
    val termGroup = stringResource(R.string.command_group_terminal)
    val sessionGroup = stringResource(R.string.level_session)
    val tabTitles = view?.windows?.associate { it.id to tabTitle(view, it, state).text }.orEmpty()
    val helpCommands = guidePaletteCommands(LocalGuide.current)
    val commands = buildList {
        if (view != null) {
            add(PaletteCommand(navGroup, stringResource(R.string.command_tabs_overview), icon = R.drawable.ic_sessions, keywords = "tabs grid switcher") { onSheet(Sheet.Navigator) })
        }
        add(PaletteCommand(navGroup, stringResource(R.string.command_switch_session), icon = R.drawable.ic_swap, keywords = "sessions go to") { onSheet(Sheet.Sessions) })
        add(PaletteCommand(navGroup, stringResource(R.string.session_new), icon = R.drawable.ic_add, keywords = "new session shell") { onAct { createShell(null) } })
        state.sessions.filter { it.id != state.activeSessionId && state.phase == Phase.Live }.forEach { s ->
            add(PaletteCommand(navGroup, s.label, detail = stringResource(R.string.level_session), icon = R.drawable.ic_sessions, keywords = "session ${s.label}") { onOpenSession(s.id) })
            // The tabs of the other sessions the phone has loaded, each one tap away as before.
            state.views[s.id]?.let { other ->
                other.windows.forEach { w ->
                    val title = tabTitle(other, w, state).text
                    add(PaletteCommand(navGroup, title, detail = s.label, icon = R.drawable.ic_chevron_right, keywords = "go to tab $title ${s.label}") { onOpenTab(s.id, w.id) })
                }
            }
        }
        add(PaletteCommand(navGroup, stringResource(R.string.palette_back_home), icon = R.drawable.ic_arrow_left, keywords = "home hosts back leave") { onHome() })
        if (view != null) {
            add(PaletteCommand(tabsGroup, stringResource(R.string.menu_new_tab), icon = R.drawable.ic_add, keywords = "new tab window") { onAct { newWindow() } })
            // Each launch template of the host, as New tab's sheet offers them.
            templates.forEach { t ->
                add(PaletteCommand(tabsGroup, stringResource(R.string.palette_new_tab_template, t.name), icon = R.drawable.ic_command, keywords = "template launch ${t.directory} ${t.command}") { onAct { newWindow(t) } })
            }
            if (view.windows.size > 1 && tab != null) {
                val idx = view.windows.indexOfFirst { it.id == tab.id }
                if (idx > 0) {
                    add(PaletteCommand(tabsGroup, stringResource(R.string.command_prev_tab), icon = R.drawable.ic_arrow_left, keywords = "previous tab left") { onAct { focusWindow(view.windows[idx - 1].id) } })
                }
                if (idx in 0 until view.windows.lastIndex) {
                    add(PaletteCommand(tabsGroup, stringResource(R.string.command_next_tab), icon = R.drawable.ic_arrow_right, keywords = "next tab right") { onAct { focusWindow(view.windows[idx + 1].id) } })
                }
                view.windows.filter { it.id != tab.id }.forEach { w ->
                    val title = tabTitles[w.id].orEmpty()
                    add(PaletteCommand(tabsGroup, title, detail = stringResource(R.string.level_tab), icon = R.drawable.ic_chevron_right, keywords = "tab $title") { onAct { focusWindow(w.id) } })
                }
            }
            if (tab != null) {
                val activeTabTitle = tabTitles[tab.id].orEmpty()
                add(PaletteCommand(tabsGroup, stringResource(R.string.menu_rename_tab), icon = R.drawable.ic_edit, keywords = "rename tab") { onRename(Rename(Level.Tab, tab.id, tab.label)) })
                add(PaletteCommand(tabsGroup, stringResource(R.string.menu_close_tab), icon = R.drawable.ic_close, danger = true, keywords = "close tab") { onConfirm(Confirm(Level.Tab, tab.id, activeTabTitle)) })
            }
        }
        add(PaletteCommand(panesGroup, stringResource(R.string.menu_split_right), icon = R.drawable.ic_split_right, keywords = "split pane right horizontal") { onAct { split(vertical = false) } })
        add(PaletteCommand(panesGroup, stringResource(R.string.menu_split_below), icon = R.drawable.ic_split_below, keywords = "split pane below vertical") { onAct { split(vertical = true) } })
        if (focused != null) {
            if (panes.size > 1) {
                val index = panes.indexOfFirst { it.id == focused.id }
                val next = panes[(index + 1) % panes.size]
                val previous = panes[(index - 1 + panes.size) % panes.size]
                add(PaletteCommand(panesGroup, stringResource(R.string.palette_next_pane), icon = R.drawable.ic_arrow_right, keywords = "focus next pane pane.focus_next") { onAct { focusBlock(next.id) } })
                add(PaletteCommand(panesGroup, stringResource(R.string.palette_previous_pane), icon = R.drawable.ic_arrow_left, keywords = "focus previous pane pane.focus_previous") { onAct { focusBlock(previous.id) } })
            }
            add(PaletteCommand(panesGroup, stringResource(R.string.menu_rename_pane), icon = R.drawable.ic_edit, keywords = "rename pane") { onRename(Rename(Level.Pane, focused.id, focused.label)) })
            add(PaletteCommand(panesGroup, stringResource(R.string.palette_copy_pane_id), icon = R.drawable.ic_copy, keywords = "copy block id pane.copy_id") {
                clipboardSet(context, focused.id)
                toast(context, copied)
            })
        }
        if (focused != null && panes.size > 1) {
            add(PaletteCommand(panesGroup, stringResource(R.string.menu_close_pane), icon = R.drawable.ic_close, danger = true, keywords = "close pane") {
                onConfirm(Confirm(Level.Pane, focused.id, paneTitle(focused, status, state.programs[focused.id])))
            })
        }
        add(PaletteCommand(termGroup, stringResource(R.string.compose_toggle), icon = R.drawable.ic_compose, keywords = "compose message input") { onToggleCompose() })
        add(PaletteCommand(termGroup, stringResource(R.string.action_full_screen), icon = R.drawable.ic_fullscreen, keywords = "full screen fullscreen immersive") { onFullScreen() })
        add(
            PaletteCommand(
                termGroup,
                stringResource(
                    if (resizeTerminalOnKeyboard) R.string.terminal_resize_keyboard_on
                    else R.string.terminal_resize_keyboard_off,
                ),
                icon = R.drawable.ic_keyboard_resize,
                keywords = "resize keyboard tui vim lazygit viewport",
            ) { onResizeTerminalOnKeyboard(!resizeTerminalOnKeyboard) },
        )
        add(PaletteCommand(termGroup, stringResource(R.string.key_paste), icon = R.drawable.ic_paste, keywords = "paste clipboard") { onPaste() })
        if (focused != null && closed == null) {
            add(
                PaletteCommand(
                    termGroup,
                    stringResource(if (imeUp) R.string.menu_hide_keyboard else R.string.menu_show_keyboard),
                    icon = if (imeUp) R.drawable.ic_keyboard_hide else R.drawable.ic_keyboard,
                    keywords = "show hide keyboard client.keyboard.show client.keyboard.hide",
                ) { onKeyboard() },
            )
            add(PaletteCommand(termGroup, stringResource(R.string.select_text), icon = R.drawable.ic_text_select, keywords = "select text selection copy mark highlight") { onSelectText() })
            // Rex's own two pane actions, each asked about first; Rex's palette entries for them are left out below.
            add(PaletteCommand(termGroup, stringResource(R.string.palette_clear_terminal), icon = R.drawable.ic_clear_all, danger = true, keywords = "clear terminal screen scrollback erase cmd+k ctrl+l $TERMINAL_CLEAR") { onWipe(Wipe.Clear) })
            add(PaletteCommand(termGroup, stringResource(R.string.palette_reset_terminal), icon = R.drawable.ic_restart, danger = true, keywords = "reset terminal clear scrollback emulator ris $TERMINAL_RESET") { onWipe(Wipe.Reset) })
        }
        if (focused != null && closed == null) {
            add(PaletteCommand(termGroup, stringResource(R.string.menu_copy_output), icon = R.drawable.ic_copy, keywords = "copy output terminal text scrollback clipboard") { onCopyOutput() })
            add(PaletteCommand(termGroup, stringResource(R.string.menu_share_output), icon = R.drawable.ic_share, keywords = "share output terminal text scrollback send") { onShareOutput() })
        }
        if (upload?.running != true && closed == null) {
            add(PaletteCommand(termGroup, stringResource(R.string.upload_attach), icon = R.drawable.ic_attach_file, keywords = "attach upload file image") { onAttach() })
        }
        if (focused != null && closed == null) {
            add(PaletteCommand(termGroup, stringResource(R.string.insert_path), icon = R.drawable.ic_folder, keywords = "insert path folder directory browse cd file list_dir") { onSheet(Sheet.InsertPath) })
        }
        add(PaletteCommand(termGroup, stringResource(R.string.command_scroll_top), icon = R.drawable.ic_arrow_up, keywords = "scroll top") { onScrollTop() })
        add(PaletteCommand(termGroup, stringResource(R.string.command_scroll_bottom), icon = R.drawable.ic_arrow_down, keywords = "scroll bottom") { onScrollBottom() })
        if (focused != null) {
            add(PaletteCommand(termGroup, stringResource(R.string.find_title), icon = R.drawable.ic_search, keywords = "find search scrollback") { onFind() })
        }
        add(PaletteCommand(termGroup, stringResource(R.string.shortcuts_title), icon = R.drawable.ic_keyboard, keywords = "keyboard shortcuts keys help hardware desk ctrl+shift+/") { onSheet(Sheet.Shortcuts) })
        if (canSizeTab) {
            add(PaletteCommand(termGroup, stringResource(R.string.palette_font_bigger), icon = R.drawable.ic_add, keywords = "bigger larger increase text font size zoom") { onTabScale(TextScale.bigger(tabScale)) })
            add(PaletteCommand(termGroup, stringResource(R.string.palette_font_smaller), icon = R.drawable.ic_remove, keywords = "smaller decrease text font size zoom") { onTabScale(TextScale.smaller(tabScale)) })
            add(PaletteCommand(termGroup, stringResource(R.string.palette_font_reset), icon = R.drawable.ic_text_fields, keywords = "reset default text font size zoom") { onResetTabScale() })
        }
        if (state.phase == Phase.Live && closed == null) {
            // A hand handing the pane back, or one reaching out for it.
            val holderIcon = if (state.owning) R.drawable.ic_back_hand else R.drawable.ic_front_hand
            add(PaletteCommand(termGroup, stringResource(if (state.owning) R.string.action_release else R.string.action_take_over), icon = holderIcon, keywords = "take over release holder") {
                if (state.owning) onAct { releasePane() } else onAct { takeOver() }
            })
        }
        if (view != null) {
            add(PaletteCommand(sessionGroup, stringResource(R.string.menu_rename_session), icon = R.drawable.ic_edit, keywords = "rename session") { onRename(Rename(Level.Session, view.sessionId, view.label)) })
            add(PaletteCommand(sessionGroup, stringResource(R.string.menu_kill_session), icon = R.drawable.ic_delete, danger = true, keywords = "close end kill session") { onConfirm(Confirm(Level.Session, view.sessionId, view.label)) })
        }
        if (onOpenSettings != null) {
            add(PaletteCommand(termGroup, stringResource(R.string.settings), icon = R.drawable.ic_settings, keywords = "settings preferences theme font keyboard") { onOpenSettings() })
        }
        if (onEditQuickReplies != null) {
            add(PaletteCommand(termGroup, stringResource(R.string.quick_replies_edit_all), icon = R.drawable.ic_return, keywords = "quick replies settings edit") { onEditQuickReplies() })
        }
        val replyGroup = stringResource(R.string.palette_group_quick_reply)
        for (reply in quickReplies) {
            add(PaletteCommand(replyGroup, QuickReplies.short(reply), icon = R.drawable.ic_return, keywords = "send reply snippet $reply") { onQuickReply(reply) })
        }
        state.serverActions.filter { it.name != TERMINAL_CLEAR && it.name != TERMINAL_RESET }.forEach { action ->
            add(
                PaletteCommand(
                    group = action.category,
                    label = action.title,
                    subtitle = action.description,
                    icon = if (action.kind == ServerActionKind.Block) R.drawable.ic_command else R.drawable.ic_bolt,
                    keywords = "${action.name} ${action.keywords}",
                ) {
                    if (action.requiredArgs.isEmpty()) {
                        onAct { runServerAction(action) }
                    } else {
                        onServerActionArgs(action)
                    }
                },
            )
        }
        addAll(helpCommands)
    }
    CommandPaletteSheet(
        commands = commands,
        onDismiss = onDismiss,
    )
}

/** The tabs of the session and its neighbours, from the top bar's title; [onClearGrid] drops its tab and session menus. */
@Composable
private fun TermNavigatorSheet(
    state: PocketState,
    view: SessionView,
    hostLabel: String,
    onClearGrid: () -> Unit,
    onSheet: (Sheet?) -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
    onOpenTab: (sessionId: String, windowId: String) -> Unit,
    onNewTab: (sessionId: String) -> Unit,
    onOpenSession: (String) -> Unit,
    onTabActions: (TabActionTarget) -> Unit,
    onSessionActions: (String) -> Unit,
) {
    SessionGridSheet(
        state = state,
        view = view,
        hostLabel = hostLabel,
        onDismiss = {
            onClearGrid()
            onSheet(null)
        },
        onSelectTab = { sessionId, windowId ->
            onClearGrid()
            onSheet(null)
            if (sessionId == state.activeSessionId) {
                if (windowId != view.activeWindowId) onAct { focusWindow(windowId) }
            } else {
                onOpenTab(sessionId, windowId)
            }
        },
        onTabActions = { sessionId, windowId ->
            onTabActions(TabActionTarget(sessionId, windowId))
        },
        onNewTab = { sessionId ->
            onClearGrid()
            onSheet(null)
            if (sessionId == state.activeSessionId) {
                onAct { newWindow() }
            } else {
                onNewTab(sessionId)
            }
        },
        onNewSession = {
            onClearGrid()
            onSheet(null)
            onAct { createShell(null) }
        },
        onOpenSession = { sessionId ->
            onClearGrid()
            onSheet(null)
            if (sessionId != state.activeSessionId) onOpenSession(sessionId)
        },
        onOpenSessionsList = {
            onClearGrid()
            onSheet(Sheet.Sessions)
        },
        onOpenActions = onSessionActions,
    )
}

/** New tab: a blank tab, one of the host's launch templates, or Add template… when [canAddTemplate]. */
@Composable
private fun NewTabSheet(
    templates: List<LaunchTemplate>,
    canAddTemplate: Boolean,
    onDismiss: () -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
    onAddTemplate: () -> Unit,
) {
    ActionSheet(onDismiss = onDismiss, title = stringResource(R.string.menu_new_tab)) {
        Group {
            SheetItem(stringResource(R.string.new_tab_blank), icon = R.drawable.ic_add, supporting = stringResource(R.string.new_tab_blank_detail)) {
                onAct { newWindow() }
            }
            templates.forEach { t ->
                SheetItem(t.name, icon = R.drawable.ic_command, supporting = templateSummary(t)) { onAct { newWindow(t) } }
            }
        }
        if (canAddTemplate) {
            // With none yet, what a template is, with an example, over the way to make one.
            Group(stringResource(R.string.template_none).takeIf { templates.isEmpty() }) {
                SheetItem(stringResource(R.string.template_add), icon = R.drawable.ic_add) { onAddTemplate() }
            }
        }
    }
}

/** A pane's own menu, from a long press on its dot in the pane row. */
@Composable
private fun PaneActionsSheet(
    blockId: String,
    state: PocketState,
    tab: WindowInfo?,
    onDismiss: () -> Unit,
    onRename: (Rename) -> Unit,
    onConfirm: (Confirm) -> Unit,
) {
    val block = tab?.blocks?.firstOrNull { it.id == blockId }
    if (tab != null && block != null) {
        val number = tab.blocks.indexOf(block) + 1
        ActionSheet(onDismiss = onDismiss, title = "$number  ${paneTitle(block, state.blockStatus[block.id], state.programs[block.id])}") {
            Group {
                SheetItem(stringResource(R.string.menu_rename_pane), icon = R.drawable.ic_edit) { onRename(Rename(Level.Pane, block.id, block.label)) }
                SheetItem(stringResource(R.string.menu_close_pane), Colors.danger, icon = R.drawable.ic_close) { onConfirm(Confirm(Level.Pane, block.id, block.label)) }
            }
        }
    }
}

/** A tab's menu from the session grid. */
@Composable
private fun GridTabActionsSheet(
    target: TabActionTarget,
    state: PocketState,
    view: SessionView?,
    onDismiss: () -> Unit,
    onRename: (Rename) -> Unit,
    onConfirm: (Confirm) -> Unit,
) {
    // The tab may close on the desktop while its sheet is open; then the sheet goes too.
    val targetView = view?.let { sessionGridViewFor(state, it, target.sessionId) }
        ?: state.views[target.sessionId]
    val window = targetView?.windows?.firstOrNull { it.id == target.windowId }
    if (targetView != null && window != null) {
        val title = tabTitle(targetView, window, state).text
        ActionSheet(onDismiss = onDismiss, title = title) {
            Group {
                SheetItem(stringResource(R.string.menu_rename_tab), icon = R.drawable.ic_edit) {
                    onRename(Rename(Level.Tab, window.id, window.label, sessionId = target.sessionId))
                }
                SheetItem(stringResource(R.string.menu_close_tab), Colors.danger, icon = R.drawable.ic_close) {
                    onConfirm(Confirm(Level.Tab, window.id, title, sessionId = target.sessionId))
                }
            }
        }
    } else {
        SideEffect { onDismiss() }
    }
}

/** A session's menu from the session grid. */
@Composable
private fun GridSessionActionsSheet(
    targetSessionId: String,
    state: PocketState,
    onDismiss: () -> Unit,
    onSheet: (Sheet?) -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
    onNewTab: (sessionId: String) -> Unit,
    onRename: (Rename) -> Unit,
    onConfirm: (Confirm) -> Unit,
    onOpenSettings: (() -> Unit)?,
) {
    val targetLabel = state.views[targetSessionId]?.label
        ?: state.sessions.firstOrNull { it.id == targetSessionId }?.label
    if (targetLabel != null) {
        ActionSheet(onDismiss = onDismiss, title = targetLabel) {
            Group {
                SheetItem(stringResource(R.string.menu_new_tab), icon = R.drawable.ic_add) {
                    onSheet(null)
                    if (targetSessionId == state.activeSessionId) {
                        onAct { newWindow() }
                    } else {
                        onNewTab(targetSessionId)
                    }
                }
                SheetItem(stringResource(R.string.menu_rename_session), icon = R.drawable.ic_edit) {
                    onRename(Rename(Level.Session, targetSessionId, targetLabel, sessionId = targetSessionId))
                }
                SheetItem(stringResource(R.string.menu_kill_session), Colors.danger, icon = R.drawable.ic_delete) {
                    onConfirm(Confirm(Level.Session, targetSessionId, targetLabel, sessionId = targetSessionId))
                }
            }
            if (onOpenSettings != null) {
                Group {
                    SheetItem(stringResource(R.string.settings), icon = R.drawable.ic_settings) {
                        onSheet(null)
                        onOpenSettings()
                    }
                }
            }
        }
    } else {
        SideEffect { onDismiss() }
    }
}

/** A link tapped in the pane: open, copy, share, or open in Leaf when the host has it. */
@Composable
private fun TermLinkSheet(
    pressed: TerminalLink,
    state: PocketState,
    onDismiss: () -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val leafOpen = state.serverActions.firstOrNull { it.name == "leaf_open" }
    val leafTarget = when (pressed) {
        is TerminalLink.Web -> pressed.url
        is TerminalLink.File -> TerminalLinks.resolvePath(pressed.path, state.pwd)
    }
    LinkSheet(
        link = pressed,
        onDismiss = onDismiss,
        onOpen = { openLink(context, pressed.text, copied = R.string.toast_link_copied) },
        onCopy = {
            clipboardSet(context, pressed.text)
            toast(context, context.getString(R.string.toast_copied))
        },
        onShare = { shareText(context, pressed.text) },
        onOpenInLeaf = leafOpen?.let { action ->
            { onAct { runServerAction(action, mapOf("target" to leafTarget)) } }
        },
    )
}

/** Rename a session, tab or pane; [onDismiss] closes the dialog. */
@Composable
private fun TermRenameDialog(
    target: Rename,
    onDismiss: () -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
) {
    var text by remember(target) { mutableStateOf(target.current) }
    fun save() {
        onDismiss()
        val label = text.trim()
        if (label == target.current) return
        if (target.kind == Level.Session && label.isEmpty()) return
        onAct {
            when (target.kind) {
                Level.Tab -> renameWindow(label, target.id, sessionId = target.sessionId)
                Level.Pane -> renameBlock(label, target.id)
                Level.Session -> renameSession(label, sessionId = target.sessionId)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = {
            Text(
                when (target.kind) {
                    Level.Tab -> stringResource(R.string.menu_rename_tab)
                    Level.Pane -> stringResource(R.string.menu_rename_pane)
                    Level.Session -> stringResource(R.string.menu_rename_session)
                },
                color = Colors.ink,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Enter on the keyboard saves, as the button does.
                Field(stringResource(R.string.field_name), text, autoFocus = true, imeAction = ImeAction.Done, onDone = { save() }) { text = it }
                if (target.kind != Level.Session) {
                    Text(
                        stringResource(R.string.rename_restore_default_hint),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }) { Text(stringResource(R.string.action_save), color = Colors.accent) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
        },
    )
}

/** Close a tab or pane, or end a session, once confirmed; [onDismiss] closes the dialog. */
/** Rex's names of its Clear Terminal and Reset Terminal pane actions. */
private const val TERMINAL_CLEAR = "com.superlogical.terminal.clear"
private const val TERMINAL_RESET = "com.superlogical.terminal.reset"

/** Clear terminal or Reset terminal: what goes, asked before Rex does it. */
@Composable
private fun TermWipeDialog(
    target: Wipe,
    onDismiss: () -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = {
            Text(stringResource(if (target == Wipe.Clear) R.string.confirm_clear_terminal else R.string.confirm_reset_terminal), color = Colors.ink)
        },
        text = {
            Text(stringResource(if (target == Wipe.Clear) R.string.confirm_clear_terminal_body else R.string.confirm_reset_terminal_body), color = Colors.muted)
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onAct { if (target == Wipe.Clear) clearPane() else resetPane() }
            }) {
                Text(stringResource(if (target == Wipe.Clear) R.string.action_clear else R.string.confirm_reset_action), color = Colors.danger)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
        },
    )
}

@Composable
private fun TermConfirmDialog(
    target: Confirm,
    onDismiss: () -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = {
            Text(
                when (target.kind) {
                    Level.Tab -> stringResource(R.string.confirm_close_tab, target.name)
                    Level.Pane -> stringResource(R.string.confirm_close_pane, target.name)
                    Level.Session -> stringResource(R.string.confirm_kill_session, target.name)
                },
                color = Colors.ink,
            )
        },
        text = {
            Text(
                when (target.kind) {
                    Level.Tab -> stringResource(R.string.confirm_close_tab_body)
                    Level.Pane -> stringResource(R.string.confirm_close_pane_body)
                    Level.Session -> stringResource(R.string.confirm_kill_session_body)
                },
                color = Colors.muted,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onAct {
                    when (target.kind) {
                        Level.Tab -> closeWindow(target.id, sessionId = target.sessionId)
                        Level.Pane -> closeBlock(target.id)
                        Level.Session -> destroySession(sessionId = target.sessionId)
                    }
                }
            }) { Text(stringResource(R.string.action_close), color = Colors.danger) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel), color = Colors.muted) }
        },
    )
}

/** The arguments a server action needs before it runs; [onDismiss] closes the dialog. */
@Composable
private fun ServerActionArgsDialog(
    action: ServerAction,
    onDismiss: () -> Unit,
    onAct: (suspend PocketSession.() -> Unit) -> Unit,
) {
    var values by remember(action.name) {
        mutableStateOf(action.requiredArgs.associate { it.name to "" })
    }
    val ready = action.requiredArgs.all { !values[it.name].isNullOrBlank() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Colors.surface,
        title = { Text(action.title, color = Colors.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                action.requiredArgs.forEachIndexed { index, arg ->
                    Field(
                        hint = arg.name,
                        value = values[arg.name].orEmpty(),
                        autoFocus = index == 0,
                    ) { next ->
                        values = values + (arg.name to next)
                    }
                    if (!arg.description.isNullOrBlank()) {
                        Text(
                            arg.description.orEmpty(),
                            color = Colors.muted,
                            fontSize = TextStyles.label,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = ready,
                onClick = {
                    onDismiss()
                    val trimmed = values.mapValues { (_, v) -> v.trim() }
                    onAct { runServerAction(action, trimmed) }
                },
            ) {
                Text(
                    stringResource(R.string.action_run),
                    color = if (ready) Colors.accent else Colors.muted,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel), color = Colors.muted)
            }
        },
    )
}

/**
 * The floating top bar of the reference: a round back button, the pane's tile, the tab with the
 * directory it is in, the session under it, and the menu. No bar behind it; the paper is the
 * background. The title block opens the tabs and panes of the session.
 */
@Composable
private fun SessionTopBar(
    state: PocketState,
    view: SessionView?,
    tab: WindowInfo?,
    status: ProgramRecord?,
    onBack: () -> Unit,
    /** False while the list stands beside this pane: there the pane has no way back to leave. */
    showBack: Boolean,
    onNavigate: () -> Unit,
    onMore: () -> Unit,
) {
    val program = tab?.let { tabProgram(it, state) }
    val path = state.workingDirectory?.displayPath
    val name = tab?.let { namedTabTitle(it, state) }
    val title = if (view == null) {
        state.endpointLabel.ifBlank { stringResource(R.string.app_name) }
    } else {
        name ?: path ?: program
    }
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            RoundButton(
                R.drawable.ic_back,
                stringResource(R.string.action_back),
                onBack,
                modifier = Modifier.floating(),
                size = 42.dp,
            )
        } else {
            Spacer(Modifier.width(4.dp))
        }
        Row(
            Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(Radius.card)).guideTarget(GuideSpot.TermTitle)
                .clickable(enabled = view != null, role = Role.Button, onClickLabel = stringResource(R.string.menu_navigate), onClick = onNavigate)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabPaneIcons(tab, state, outline = Colors.terminal)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // Keep the session row in place while the pane's title is loading.
                Row(verticalAlignment = Alignment.Bottom) {
                    SingleLineLabel(
                        title.orEmpty(),
                        color = Colors.ink,
                        fontWeight = FontWeight.SemiBold,
                        keepPathEnd = name == null && path != null,
                    )
                    if (path != null && path != title) {
                        Spacer(Modifier.width(6.dp))
                        SingleLineLabel(
                            path,
                            color = Colors.muted,
                            fontSize = TextStyles.subhead,
                            keepPathEnd = true,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val displayPhase = rememberSettledPhase(state.phase)
                    Dot(status?.let { statusTint(it) } ?: phaseTint(displayPhase), 6.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        view?.label ?: phaseText(state.copy(phase = displayPhase)),
                        color = Colors.muted,
                        fontSize = TextStyles.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Glyph(R.drawable.ic_expand, Colors.muted, size = 18.dp)
                }
            }
        }
        RoundButton(
            R.drawable.ic_more,
            stringResource(R.string.action_more),
            onMore,
            modifier = Modifier.floating(),
            size = 42.dp,
        )
    }
}

/**
 * The pane another client holds, said over the terminal the way desktop Rex says it: the grid is
 * that client's, so this phone draws it scaled, and one tap takes it back at this phone's size.
 * There is no chip while this phone holds the pane - owning it is the ordinary case, and the
 * command palette still has Release for handing it back on purpose.
 *
 * A take in flight leaves [visible] false for a moment; the wait keeps a claim from flashing it.
 */
@Composable
private fun OtherHolderNotice(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(visible) {
        if (visible) {
            // Only an ownership that stays elsewhere is worth saying: the first claim is not.
            delay(700)
            shown = true
        } else {
            shown = false
        }
    }
    val action = stringResource(R.string.action_take_over)
    AnimatedVisibility(
        visible = visible && shown,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(180)),
        modifier = modifier.padding(top = 10.dp),
    ) {
        Row(
            Modifier.floating(RoundedCornerShape(Radius.card))
                .clickable(role = Role.Button, onClickLabel = action, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph(R.drawable.ic_host, Colors.accent, size = 18.dp)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    stringResource(R.string.holder_other_title),
                    color = Colors.ink,
                    fontSize = TextStyles.label,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    stringResource(R.string.holder_other_action),
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The panes of the shown tab, in one floating pill under the pane, as the reference draws them: a
 * segment per pane with the tile of what runs in it and its name, the one on screen on a soft plate
 * in the action colour. Tapping a segment goes there; a horizontal swipe on the pane does the same.
 * Each segment is a full 48 dp target.
 */
/**
 * Where the shown pane sits in its tab, for the moment after a switch: the tab's split layout drawn
 * small and to scale in the corner, the pane on screen filled.
 */
@Composable
private fun PaneLayoutHint(
    placements: List<PanePlacement>,
    shown: String?,
    visible: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible && placements.size > 1,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(220)),
        modifier = modifier,
    ) {
        BoxWithConstraints(
            Modifier.padding(12.dp)
                .floating(RoundedCornerShape(Radius.card))
                .padding(8.dp)
                .size(width = 72.dp, height = 48.dp),
        ) {
            val w = maxWidth
            val h = maxHeight
            placements.forEach { pane ->
                val active = pane.blockId == shown
                Box(
                    Modifier
                        .offset(x = w * pane.x + 1.dp, y = h * pane.y + 1.dp)
                        .size(
                            width = (w * pane.width - 2.dp).coerceAtLeast(4.dp),
                            height = (h * pane.height - 2.dp).coerceAtLeast(4.dp),
                        )
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (active) Colors.accent else Colors.line)
                        .clickable(role = Role.Button) { onSelect(pane.blockId) },
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PaneBar(
    tab: WindowInfo?,
    focused: BlockInfo?,
    status: Map<String, ProgramRecord>,
    programs: Map<String, String>,
    progress: Map<String, PaneProgress>,
    canSplit: Boolean,
    showKeyboardButton: Boolean = false,
    onSelect: (BlockInfo) -> Unit,
    /** A long press asks what to do with the pane: rename it, or close it. */
    onActions: (BlockInfo) -> Unit,
    onSplit: () -> Unit,
    onKeyboard: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val blocks = tab?.blocks.orEmpty()
    val scroll = rememberScrollState()
    val selected = stringResource(R.string.state_selected)
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f, fill = false).floating(RoundedCornerShape(50)).horizontalScroll(scroll).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            blocks.forEach { block ->
                val interactions = remember(block.id) { MutableInteractionSource() }
                val on = block.id == focused?.id
                val record = status[block.id]
                val busy = record?.state == "working" || record?.state == "blocked"
                Box(
                    Modifier.height(44.dp)
                        .combinedClickable(
                            interactionSource = interactions,
                            indication = null,
                            role = Role.Tab,
                            onLongClickLabel = stringResource(R.string.action_more),
                            onLongClick = { onActions(block) },
                        ) { if (!on) onSelect(block) }
                        .semantics { if (on) stateDescription = selected }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        Modifier.fillMaxHeight().clip(RoundedCornerShape(50))
                            .then(if (on) Modifier.background(Colors.keyOn) else Modifier)
                            .indication(interactions, LocalIndication.current)
                            .padding(horizontal = if (on) 10.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ProgramTile(programs[block.id], size = 24.dp, reportedApp = record?.app)
                        if (on) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                paneTitle(block, record, programs[block.id]),
                                color = Colors.accent,
                                fontSize = TextStyles.label,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 96.dp),
                            )
                        }
                        if (busy) {
                            Spacer(Modifier.width(4.dp))
                            Dot(statusTint(record), 6.dp)
                        }
                    }
                    val bar = progress[block.id]
                    if (bar != null) {
                        // The scroll row gives this segment no width limit, so the line takes the
                        // segment's measured size rather than filling a width it does not have.
                        ProgressLine(bar, Modifier.matchParentSize().wrapContentHeight(Alignment.Bottom).padding(horizontal = 12.dp), height = 2.dp)
                    }
                }
            }
        }
        if (canSplit) {
            RoundButton(
                R.drawable.ic_add,
                stringResource(R.string.menu_split_right),
                onSplit,
                modifier = Modifier.floating(),
                size = 44.dp,
                iconSize = 20.dp,
            )
        }
        if (showKeyboardButton) {
            RoundButton(
                R.drawable.ic_keyboard,
                stringResource(R.string.key_keyboard),
                onKeyboard,
                modifier = Modifier.floating(),
                size = 44.dp,
                iconSize = 20.dp,
            )
        }
    }
}

/**
 * One file's way to the desktop: what it is doing, how far it has got, and the one control that
 * makes sense there - stop it while it runs, retry a failure that inserted nothing, dismiss the
 * rest. An unconfirmed finish says so and offers no retry, because Rex may already have the file.
 */
@Composable
private fun UploadPill(
    status: UploadStatus,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    val done = status.phase == UploadPhase.Done
    val failed = status.phase == UploadPhase.Failed || status.phase == UploadPhase.Uncertain || status.phase == UploadPhase.Unsupported
    val tint = when {
        done -> Colors.ok
        failed -> Colors.danger
        else -> Colors.ink
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)
            .floating(RoundedCornerShape(Radius.card)).padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                uploadText(status),
                color = tint,
                fontSize = TextStyles.subhead,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (status.phase == UploadPhase.Failed) {
                Text(
                    status.error.orEmpty(),
                    color = Colors.muted,
                    fontSize = TextStyles.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            status.phase == UploadPhase.Failed -> {
                if (status.retryable) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry), color = Colors.accent, fontSize = TextStyles.label) }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_dismiss), color = Colors.muted, fontSize = TextStyles.label) }
            }
            failed -> TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_dismiss), color = Colors.muted, fontSize = TextStyles.label)
            }
            done -> Unit
            else -> TextButton(onClick = onCancel) {
                Text(stringResource(R.string.action_cancel), color = Colors.muted, fontSize = TextStyles.label)
            }
        }
    }
}

@Composable
private fun uploadText(status: UploadStatus): String = when (status.phase) {
    UploadPhase.Preparing -> stringResource(R.string.upload_preparing, status.name)
    UploadPhase.Sending -> stringResource(R.string.upload_sending, status.name, (status.progress * 100).roundToInt())
    UploadPhase.Finishing -> stringResource(R.string.upload_finishing, status.name)
    UploadPhase.Done -> stringResource(R.string.upload_done, status.name)
    UploadPhase.Unsupported -> stringResource(R.string.upload_need_update)
    UploadPhase.Uncertain -> stringResource(R.string.upload_uncertain)
    UploadPhase.Failed -> stringResource(R.string.upload_failed, status.name)
    UploadPhase.Canceled -> stringResource(R.string.upload_canceled)
}

/**
 * In place of a pane that was closed elsewhere: what happened, in calm words, and where to go next -
 * the tab Rex shows now, a new tab when the session has none left, or back to the sessions.
 */
@Composable
private fun ClosedPaneNote(
    closed: ClosedPane,
    /** The title of the tab the session shows now; null when it has no tab left. */
    next: String?,
    onShowNext: () -> Unit,
    onNewTab: () -> Unit,
    /** Null where the list already stands beside the pane. */
    onSessions: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Glyph(R.drawable.ic_close, Colors.muted, size = 36.dp)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(if (closed.tabClosed) R.string.closed_tab_title else R.string.closed_pane_title),
            color = Colors.ink,
            fontSize = TextStyles.title,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        Spacer(Modifier.height(8.dp))
        val exit = closed.exit
        Text(
            when {
                exit == null -> stringResource(R.string.closed_body_elsewhere)
                exit.code >= 0 -> stringResource(R.string.closed_body_exited, exit.code)
                // No code: a signal ended it, and Rex says which.
                else -> stringResource(R.string.closed_body_ended, exit.error ?: "-1")
            },
            color = Colors.muted,
            fontSize = TextStyles.label,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp),
        )
        Spacer(Modifier.height(24.dp))
        Column(Modifier.widthIn(max = 360.dp)) {
            if (next != null) {
                PrimaryButton(stringResource(R.string.closed_show, next), onClick = onShowNext)
            } else {
                PrimaryButton(stringResource(R.string.menu_new_tab), onClick = onNewTab)
            }
            if (onSessions != null) {
                Spacer(Modifier.height(8.dp))
                SecondaryButton(stringResource(R.string.closed_sessions), onClick = onSessions)
            }
        }
    }
}

/**
 * The foot of the terminal, as the reference lays it out: the pane bar when the tab is split, then
 * one floating pill - keyboard, Enter, the special keys, the attach key - and the circle that makes
 * a tab. All of it is 56 dp, the same height as the home's floating controls, on the page margin.
 */
/** Whether the phone keyboard is up, which decides which way the keyboard key points. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun imeShown(): Boolean = WindowInsets.isImeVisible

/**
 * The room the phone's status and navigation bars take while they are shown: their sizes whether
 * or not they are on screen this moment, which Android keeps up to date as they come and go. See
 * the bars in TermScreen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun systemBarsRoom(): WindowInsets =
    WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.navigationBarsIgnoringVisibility)

/**
 * A tab's name, as the desktop's sidebar writes it. A tab someone named keeps its name; one left at
 * Rex's generated "Window" label takes the title its focused pane's program set, such as
 * `π - rexpocket`. Shell titles include the full working directory for display and search.
 */
@Composable
internal fun tabTitle(view: SessionView, window: WindowInfo, state: PocketState): TabTitle {
    namedTabTitle(window, state)?.let { return TabTitle(it) }
    val path = window.focusedBlock()?.id?.let { state.directories[it]?.displayPath }
    if (path != null) {
        val program = tabProgram(window, state)?.let { "$it " }.orEmpty()
        return TabTitle(program + path, fromDirectory = true)
    }
    return TabTitle(stringResource(R.string.tab_number, view.windows.indexOf(window) + 1))
}

internal data class TabTitle(val text: String, val fromDirectory: Boolean = false)

/** A custom title or program name that identifies the tab on its own. */
private fun namedTabTitle(window: WindowInfo, state: PocketState): String? {
    if (!GENERATED_WINDOW_LABEL.matches(window.label)) return window.label
    val pane = window.focusedBlock()?.id ?: return null
    return state.titles[pane] ?: state.programs[pane]?.takeUnless { programMark(it) == ProgramMark.Shell }
}

/** What a tab's tile shows: the program in its focused pane. */
internal fun tabProgram(window: WindowInfo, state: PocketState): String? =
    window.focusedBlock()?.id?.let { state.programs[it] }

/** A pane left at the default "shell" label is named after the program running in it. */
internal fun paneTitle(block: BlockInfo, status: ProgramRecord?, program: String? = null): String {
    val app = status?.app?.takeIf { it.isNotBlank() } ?: program
    return if (block.label == "shell" && app != null) app else block.label
}

/** What the program in the pane is doing, in the app's words; null when Rex has not said. */
@Composable
internal fun statusWord(status: ProgramRecord): String? = statusWordRes(status)?.let { stringResource(it) }

/** [statusWord] as a resource, for the alerts, which are written outside a screen. */
internal fun statusWordRes(status: ProgramRecord): Int? = when (status.state) {
    "working" -> R.string.state_running
    "blocked" -> when (status.kind) {
        "permission" -> R.string.state_waiting_approval
        "question" -> R.string.state_waiting_answer
        "auth" -> R.string.state_waiting_login
        else -> R.string.state_waiting_you
    }
    "done" -> R.string.state_done
    "error" -> R.string.state_failed
    "idle" -> R.string.state_idle
    else -> null
}

/** Running is green, waiting on a person is amber, failure is red, the rest is quiet grey. */
internal fun statusTint(status: ProgramRecord): Color = when {
    status.state == "working" -> Colors.ok
    status.state == "blocked" -> Colors.amber
    status.state == "error" -> Colors.danger
    else -> Colors.muted
}

/** The connection's own state, for when no program has reported one. */
internal fun phaseTint(phase: Phase): Color = when (phase) {
    Phase.Live -> Colors.ok
    Phase.Failed -> Colors.danger
    Phase.Connecting, Phase.Reconnecting -> Colors.amber
    else -> Colors.muted
}

/** Reserves room for the last directory in a path before fitting its prefix to the available width. */
@Composable
internal fun SingleLineLabel(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TextStyles.body,
    fontWeight: FontWeight? = null,
    keepPathEnd: Boolean = false,
) {
    val slash = if (keepPathEnd) label.trimEnd('/').lastIndexOf('/') else -1
    if (slash <= 0) {
        Text(label, modifier, color = color, fontSize = fontSize, fontWeight = fontWeight,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    val endStart = if (label[slash - 1] == ' ') slash - 1 else slash
    Row(modifier.clearAndSetSemantics { text = AnnotatedString(label) }, verticalAlignment = Alignment.CenterVertically) {
        Text(label.take(endStart), Modifier.weight(1f, fill = false), color = color, fontSize = fontSize,
            fontWeight = fontWeight, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(label.substring(endStart), color = color, fontSize = fontSize, fontWeight = fontWeight,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** How long Insert path waits for a folder before it says it could not read it. */
private const val LIST_DIR_WAIT_MS = 15_000L

/** How long a failed action stays on the terminal screen. */
internal const val NOTICE_MS = 4_000L

/** The pane's own box and the dock under it, for the screen tests. */
internal const val PANE_TAG = "terminal-pane"
internal const val DOCK_TAG = "terminal-dock"

/** The menu's corner button, while the header stays away outside full screen ([TermControls.menuButton]). */
internal const val MENU_BUTTON_TAG = "terminal-menu-button"

internal val GENERATED_WINDOW_LABEL = Regex("Window [0-9a-f]{6,}")
