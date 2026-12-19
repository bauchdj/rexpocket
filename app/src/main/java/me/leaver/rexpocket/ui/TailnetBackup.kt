package me.leaver.rexpocket.ui

import android.app.Application
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.IdentityFacts
import me.leaver.rexpocket.core.IdentityGap
import me.leaver.rexpocket.core.IdentityStatus
import me.leaver.rexpocket.core.IdentitySupport
import me.leaver.rexpocket.core.PlannedIdentity
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.core.TailnetIdentity
import me.leaver.rexpocket.core.TailnetIdentityRules
import me.leaver.rexpocket.core.planIdentities
import me.leaver.rexpocket.diagnostics.Diagnostics
import me.leaver.rexpocket.net.TailnetException

// The settings backup's tailnet identity on the phone: each account's node identity, read for an
// export and put back by an import. Opt-in and sealed with the file's passphrase; nothing else of a
// tailnet (its choices, its sign-in) is in a backup.

/** A backend this build runs and whether its node can hand its identity over here: the Include tailnet identity lines. */
class BackendIdentity(val backend: TailnetBackend, val support: IdentitySupport)

/** The backends this build runs, each with what it supports of identity. */
internal suspend fun identitySupports(connections: Connections): List<BackendIdentity> =
    connections.tailnetBackends.map { b ->
        BackendIdentity(b, connections.control.identityState(b.storageKey, "")?.first ?: IdentitySupport.No(IdentityGap.NotInBuild))
    }

/**
 * The node identity of every account of every backend that can hand it over: each is read from
 * its node, checked to be one, and left out when it is not. Secrets: sealed at once, zeroed after.
 */
internal suspend fun gatherIdentities(connections: Connections): List<TailnetIdentity> {
    val out = ArrayList<TailnetIdentity>()
    for (backend in connections.tailnetBackends) {
        for (p in connections.profiles.value.of(backend)) {
            val state = connections.control.identityState(backend.storageKey, p.id) ?: break
            if (state.first !is IdentitySupport.Yes) break
            val bytes = connections.control.readIdentity(backend.storageKey, p.id) ?: continue
            if (!TailnetIdentityRules.valid(backend.storageKey, bytes)) {
                bytes.fill(0)
                continue
            }
            out += TailnetIdentity(backend.storageKey, p.name, p.isFirst, bytes)
        }
    }
    return out.take(TailnetIdentityRules.MAX_ACCOUNTS)
}

/** What this phone says about restoring [identity]: whether its node can, whether its account is in use, whether it holds a login already. */
internal suspend fun identityFacts(connections: Connections, identity: TailnetIdentity): IdentityFacts {
    val unavailable = IdentityFacts(IdentitySupport.No(IdentityGap.NotInBuild), active = false, present = null)
    val backend = TailnetBackend.entries.firstOrNull { it.storageKey == identity.backend } ?: return unavailable
    if (backend !in connections.tailnetBackends) return unavailable
    val account = connections.findAccount(backend, identity.account, identity.first)
    val tid = backend.storageKey
    val (support, held) = connections.control.identityState(tid, account ?: "") ?: return unavailable
    val settings = connections.tailscale.value
    // In use: its tailnet is joined here, or its node runs now. A second node of one identity fights the first.
    val active = account != null && connections.accountOf(backend) == account &&
        ((settings.enabled && settings.backend == backend) || connections.control.run(tid).running)
    return IdentityFacts(support, active, if (account == null) false else held)
}

/** Each of [identities] with whether it can be put back now; see [planIdentities]. */
internal suspend fun planIdentityRestore(connections: Connections, identities: List<TailnetIdentity>): List<PlannedIdentity> {
    val facts = identities.map { identityFacts(connections, it) }
    return planIdentities(identities) { facts[identities.indexOf(it)] }
}

/** What putting identities back did: those restored, those refused (in use, already held, not supported) and those that failed to write. */
internal class IdentityRestore(
    val restored: List<TailnetIdentity>,
    val refused: List<PlannedIdentity>,
    val failed: List<TailnetIdentity>,
)

/**
 * Puts [identities] back, each checked again now (the preview's look may be stale): one whose
 * account is in use, that already holds a login, or whose backend cannot restore is refused and
 * nothing of it is written. Each restored account is added by name when the phone has none.
 */
internal suspend fun restoreIdentities(connections: Connections, identities: List<TailnetIdentity>): IdentityRestore {
    val restored = ArrayList<TailnetIdentity>()
    val failed = ArrayList<TailnetIdentity>()
    val plan = planIdentityRestore(connections, identities)
    for (p in plan) {
        if (p.status != IdentityStatus.Ready) continue
        val backend = TailnetBackend.entries.first { it.storageKey == p.identity.backend }
        val account = connections.accountFor(backend, p.identity.account, p.identity.first)
        try {
            connections.control.restoreIdentity(backend.storageKey, account, p.identity.data)
            restored += p.identity
        } catch (e: TailnetException) {
            Diagnostics.event(SettingsBackupper.TAG, "identity not restored: ${e.javaClass.simpleName}")
            failed += p.identity
        }
    }
    return IdentityRestore(restored, plan.filter { it.status != IdentityStatus.Ready }, failed)
}

/** What a restore did, in the person's words: each identity restored, refused (and why) or failed. */
internal fun identityMessage(app: Application, r: IdentityRestore): String {
    val lines = ArrayList<String>()
    if (r.restored.isNotEmpty()) lines += app.getString(R.string.backup_identity_restored, r.restored.joinToString(", ") { it.label() })
    r.refused.forEach { p ->
        lines += app.getString(
            when (p.status) {
                IdentityStatus.Active -> R.string.backup_identity_refused_active
                IdentityStatus.Present -> R.string.backup_identity_refused_present
                else -> R.string.backup_identity_refused_unsupported
            },
            p.identity.label(),
        )
    }
    if (r.failed.isNotEmpty()) lines += app.getString(R.string.backup_identity_failed, r.failed.joinToString(", ") { it.label() })
    return lines.joinToString("\n")
}
