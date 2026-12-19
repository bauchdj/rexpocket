package me.leaver.rexpocket.terminal

import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.customview.widget.ExploreByTouchHelper
import me.leaver.rexpocket.core.OutputAnnouncer
import me.leaver.rexpocket.core.ScreenLine
import me.leaver.rexpocket.core.screenLines
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

/**
 * The pane as TalkBack reads it. Each line on screen is a virtual view - rows the terminal wrapped
 * joined into the line the program wrote, blank rows left out - so touching a line reads it and a
 * swipe goes to the next, and a double tap does what the keyboard setting has a tap or a double
 * tap on the pane do (raise the keyboard). While a line of the pane (or the pane) holds TalkBack's focus, what the program prints
 * is read out politely: only new lines, at most every 1.5 s ([OutputAnnouncer]), and not while a
 * full-screen program (the alternate screen) redraws itself or the pane is scrolled back into its
 * history, where touch is the way to read.
 *
 * The keyboard is not this view's: [me.leaver.rexpocket.ui.TerminalImeView] holds it and stays out
 * of TalkBack's way, so typing works as before.
 */
internal class TerminalAccessibility(private val view: TerminalView) : ExploreByTouchHelper(view) {
    private val announcer = OutputAnnouncer()
    private val handler = Handler(Looper.getMainLooper())
    private var lines: List<ScreenLine> = emptyList()
    private var cursorLine = -1
    private var derived: Derived? = null
    private var hostFocused = false
    private val bounds = Rect()
    private val speak = Runnable { speakNow() }
    private var refreshing = false
    private val refresh = Runnable {
        refreshing = false
        invalidateRoot()
    }

    private fun enabled(): Boolean =
        view.context.getSystemService(AccessibilityManager::class.java)?.isEnabled == true

    private fun focused(): Boolean = hostFocused || accessibilityFocusedVirtualViewId != INVALID_ID

    /**
     * The lines of [frame] the pane shows, or of what it shows now. The pane can scroll the empty
     * rows under the output out of sight, so only a line with a row in view is listed. Text the
     * program concealed is left out, as the pane does not draw it. The lines are kept while the
     * frame and the view's geometry are the same, so redraws that change nothing cost nothing.
     */
    fun linesOf(frame: TerminalFrame? = view.screenFrame()): List<ScreenLine> {
        frame ?: return emptyList()
        val hidden = view.hiddenTopPx(frame)
        val cached = derived
        if (cached != null && cached.frame === frame && cached.hidden == hidden &&
            cached.height == view.height && cached.rowHeight == view.rowHeight
        ) {
            return cached.lines
        }
        val rows = List(frame.rows) { frame.rowText(it, hideConcealed = true) }
        val wrapped = List(frame.rows) { frame.wrapped(it) }
        val first = floor(hidden / view.rowHeight).toInt()
        val end = min(frame.rows, ceil((view.height + hidden) / view.rowHeight).toInt())
        val visible = screenLines(rows, wrapped).filter { it.lastRow >= first && it.firstRow < end }
        derived = Derived(frame, hidden, view.height, view.rowHeight, visible)
        return visible
    }

    /** [lines] as derived from [frame] for a view [height] px tall, [rowHeight] px a row, with [hidden] px scrolled off the top. */
    private class Derived(
        val frame: TerminalFrame,
        val hidden: Float,
        val height: Int,
        val rowHeight: Float,
        val lines: List<ScreenLine>,
    )

    override fun getVirtualViewAt(x: Float, y: Float): Int {
        val frame = view.screenFrame() ?: return HOST_ID
        val row = floor((y + view.hiddenTopPx(frame)) / view.rowHeight).toInt()
        return linesOf().firstOrNull { row in it.firstRow..it.lastRow }?.firstRow ?: HOST_ID
    }

    override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
        linesOf().mapTo(virtualViewIds) { it.firstRow }
    }

    override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
        val line = linesOf().firstOrNull { it.firstRow == virtualViewId }
        val first = line?.firstRow ?: virtualViewId.coerceAtLeast(0)
        val last = line?.lastRow ?: first
        node.className = "android.widget.TextView"
        node.text = line?.text.orEmpty()
        val hidden = view.screenFrame()?.let(view::hiddenTopPx) ?: 0f
        val top = (first * view.rowHeight - hidden).toInt().coerceIn(0, (view.height - 1).coerceAtLeast(0))
        val bottom = ((last + 1) * view.rowHeight - hidden).toInt().coerceIn(top + 1, view.height.coerceAtLeast(top + 1))
        bounds.set(0, top, view.width.coerceAtLeast(1), bottom)
        @Suppress("DEPRECATION")
        node.setBoundsInParent(bounds)
        node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
    }

    override fun onPopulateNodeForHost(node: AccessibilityNodeInfoCompat) {
        super.onPopulateNodeForHost(node)
        // The provider builds the host's node itself, without the view's own description.
        node.contentDescription = view.contentDescription
        node.isClickable = true
        node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
    }

    /**
     * TalkBack's double tap on the pane itself. The view is not clickable - its touches are its own,
     * and a clickable view would click on every lift - so the click is taken here.
     */
    override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
        if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return super.performAccessibilityAction(host, action, args)
        view.performClick()
        return true
    }

    override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
        if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
        view.performClick()
        return true
    }

    override fun sendAccessibilityEvent(host: View, eventType: Int) {
        when (eventType) {
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED -> hostFocused = true
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED -> hostFocused = false
        }
        super.sendAccessibilityEvent(host, eventType)
    }

    /** The pane drew [frame]: TalkBack's lines follow it, and new output is read out while it listens. */
    fun screenChanged(frame: TerminalFrame?) {
        if (!enabled()) {
            announcer.stop()
            return
        }
        val now = linesOf(frame)
        val cursor = now.indexOfFirst { frame != null && frame.cursorY in it.firstRow..it.lastRow }
        if (now != lines || cursor != cursorLine) {
            lines = now
            cursorLine = cursor
            if (!refreshing) {
                refreshing = true
                handler.postDelayed(refresh, REFRESH_MS)
            }
        }
        announcer.changed(now.map { it.text }, cursor, listening(frame))
        schedule()
    }

    /** Whether new output is read out for [frame]: not on the alternate screen or scrolled back, and while the pane holds the focus. */
    private fun listening(frame: TerminalFrame?): Boolean =
        focused() && frame != null && !frame.alternateScreen && frame.atBottom

    private fun schedule() {
        handler.removeCallbacks(speak)
        val at = announcer.dueAt() ?: return
        handler.postDelayed(speak, (at - SystemClock.uptimeMillis()).coerceAtLeast(0))
    }

    private fun speakNow() {
        // The pane may have changed since the speech was queued: say it only if it is still welcome.
        if (!listening(view.screenFrame())) {
            announcer.stop()
            return
        }
        val text = announcer.take(SystemClock.uptimeMillis())
        if (text != null) {
            @Suppress("DEPRECATION")
            view.announceForAccessibility(text)
        }
        schedule()
    }

    /** The pane left the window: nothing more is said for it. */
    fun release() {
        handler.removeCallbacks(speak)
        handler.removeCallbacks(refresh)
        refreshing = false
        announcer.stop()
        hostFocused = false
    }

    private companion object {
        /** How often TalkBack is told the lines changed while a program writes. */
        const val REFRESH_MS = 300L
    }
}
