package me.leaver.rexpocket.ui

import me.leaver.rexpocket.core.ConnectProgress
import me.leaver.rexpocket.core.HostAddressParser
import me.leaver.rexpocket.core.Phase
import me.leaver.rexpocket.core.PocketState
import me.leaver.rexpocket.core.ReportedFact
import me.leaver.rexpocket.core.TailnetPath
import me.leaver.rexpocket.core.TailnetStage
import me.leaver.rexpocket.core.TailscaleMode
import me.leaver.rexpocket.core.activityDigest
import me.leaver.rexpocket.data.HomeMarks
import me.leaver.rexpocket.data.SavedHost
import me.leaver.rexpocket.data.TailscaleSettings
import me.leaver.rexpocket.net.TailscaleStatus

internal class DiagnosticInputs(val facts: List<ReportedFact>, val secrets: List<String>)

/**
 * What goes into a report besides the log: the phone, the hosts it knows, what the connection
 * was doing. The addresses and the names the person gave their hosts are replaced on the way
 * out, and tab titles and terminal contents never enter it at all.
 */
internal fun buildDiagnosticInputs(
    state: PocketState,
    open: SavedHost?,
    route: Route,
    hosts: List<SavedHost>,
    hostStates: Map<String, PocketState>,
    seenMarks: Map<String, String>,
    now: Long,
    tailscale: TailscaleSettings,
    tailnetError: String?,
    tailscaleStatus: TailscaleStatus,
    tailnetStage: TailnetStage,
    connectProgress: Map<String, ConnectProgress>,
    tailnetPaths: Map<String, TailnetPath>,
    alerts: Boolean,
    foreground: Boolean,
    lastReturn: String,
    fontScale: Float,
    upload: UploadStatus?,
): DiagnosticInputs {
    val facts = buildList {
        add(
            ReportedFact(
                "connection",
                buildString {
                    append(
                        when {
                            open == null -> "idle"
                            open.viaSsh -> "ssh"
                            !open.viaTailscale -> "local"
                            tailscale.mode == TailscaleMode.External -> "tailnet (external)"
                            else -> "tailnet"
                        },
                    )
                    append(" · ").append(state.phase)
                    if (state.resumed) append(" · resumed")
                    if (state.owning) append(" · owns the pane")
                },
            ),
        )
        add(ReportedFact("route", route.toString().lowercase()))
        state.problem?.let { add(ReportedFact("problem", it.describe())) }
        state.notice?.let { add(ReportedFact("notice", it.problem.describe())) }
        add(ReportedFact("sessions", "${state.sessions.size} listed · ${state.views.size} open"))
        state.view?.let { session ->
            val tab = session.activeWindow()
            add(ReportedFact("tabs", "${session.windows.size} in the session · ${tab?.blocks?.size ?: 0} panes in the shown one"))
        }
        state.programs.values.toSortedSet().takeIf { it.isNotEmpty() }?.let {
            add(ReportedFact("programs", it.joinToString(", ")))
        }
        // What each connected host's programs reported, by place and without their words: states,
        // kinds, apps, owner names, ages and seen marks (activityDigest).
        hosts.forEachIndexed { i, known ->
            val st = hostStates[known.id]?.takeIf { it.phase == Phase.Live } ?: return@forEachIndexed
            for (line in activityDigest(st, { block -> seenMarks[HomeMarks.key(known.id, block)] }, now)) {
                add(ReportedFact("activity host ${i + 1}", line))
            }
        }
        for (known in hosts) {
            add(
                ReportedFact(
                    "host",
                    buildString {
                        append(known.label).append(" · ")
                        if (known.viaSsh) append("ssh ").append(known.sshUser).append('@')
                        append(known.host).append(':').append(known.port)
                        if (!known.viaSsh) append(if (known.plaintext) " · plaintext" else " · tls")
                        append(if (known.viaTailscale) " · tailnet" else " · local")
                        append(" · ").append(hostStates[known.id]?.phase ?: Phase.Idle)
                        if (known.fallbacks.isNotEmpty()) {
                            append(" · ").append(known.fallbacks.size).append(" other addresses")
                            if (!known.tryOthers) append(" (not tried)")
                            // Which of them, by its place in the list: the address itself stays out of the report.
                            hostStates[known.id]?.takeIf { it.phase == Phase.Live || it.phase == Phase.Reconnecting }?.let { st ->
                                val n = known.copy(tryOthers = true).routes().indexOfFirst { it.endpoint.label() == st.endpointLabel }
                                append(if (n == 0) " · on its own address" else " · on other address ${if (n > 0) n else "?"}")
                            }
                        }
                    },
                ),
            )
        }
        add(
            ReportedFact(
                "tailnet",
                when {
                    tailscale.mode == TailscaleMode.External -> "external"
                    !tailscale.enabled -> "off"
                    tailnetError != null -> "failed · $tailnetError"
                    else -> "${tailscaleStatus.backendState.ifBlank { "starting" }} · node ${tailscale.hostname.ifBlank { "default" }}"
                },
            ),
        )
        // What the node says, by count: device names and addresses stay out of the report.
        if (tailscale.mode == TailscaleMode.BuiltIn && tailscale.enabled) {
            add(ReportedFact("tailnet stage", tailnetStage.javaClass.simpleName))
            val online = tailscaleStatus.peers.count { it.online == true }
            add(
                ReportedFact(
                    "tailnet devices",
                    "${tailscaleStatus.peers.size}" + if (tailscaleStatus.peers.any { it.online != null }) " · $online online" else "",
                ),
            )
            if (tailscaleStatus.health.isNotEmpty()) add(ReportedFact("tailnet health", tailscaleStatus.health.joinToString(" | ")))
        }
        connectProgress.forEach { (id, p) ->
            add(ReportedFact("connect step", "$id · ${p.step} · ${p.took.joinToString { "${it.first} ${it.second}ms" }}"))
        }
        tailnetPaths.forEach { (id, path) ->
            add(ReportedFact("tailnet path", "$id · $path"))
        }
        add(ReportedFact("alerts", if (alerts) "on" else "off"))
        add(ReportedFact("foreground", if (foreground) "yes" else "no"))
        if (lastReturn.isNotEmpty()) add(ReportedFact("last return", lastReturn))
        add(ReportedFact("font", "${(fontScale * 100).toInt()}%"))
        upload?.let { file ->
            add(ReportedFact("upload", "${file.phase} ${file.sent}/${file.total}${file.error?.let { " · $it" }.orEmpty()}"))
        }
    }
    // What identifies the phone's networks, and nothing about the bug.
    val secrets = buildList {
        for (known in hosts) {
            add(known.label)
            add(known.host)
            if (known.sshUser.isNotBlank()) add(known.sshUser)
            for (other in known.fallbacks) {
                add(other)
                HostAddressParser.parse(other)?.let { add(it.host); it.sshUser?.let(::add) }
            }
        }
        open?.let {
            add(it.label)
            add(it.host)
            if (it.sshUser.isNotBlank()) add(it.sshUser)
        }
        add(tailscale.hostname)
    }
    return DiagnosticInputs(facts, secrets)
}
