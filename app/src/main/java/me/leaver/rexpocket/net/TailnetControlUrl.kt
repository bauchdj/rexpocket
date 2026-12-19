package me.leaver.rexpocket.net

import me.leaver.rexpocket.core.TailnetBackend
import java.io.File
import java.net.URI
import java.security.MessageDigest

/** Empty selects Tailscale's default. Custom servers are HTTPS origins. */
internal fun normalizeControlUrl(input: String): String? {
    val text = input.trim()
    if (text.isEmpty()) return ""
    val uri = runCatching { URI(text) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    if (!uri.scheme.equals("https", ignoreCase = true) || uri.rawUserInfo != null ||
        uri.rawQuery != null || uri.rawFragment != null || uri.rawPath !in setOf("", "/") ||
        uri.rawAuthority.endsWith(':') || (uri.port != -1 && uri.port !in 1..65535)
    ) return null

    val port = if (uri.port == 443) -1 else uri.port
    return URI("https", null, host.lowercase(), port, null, null, null).toASCIIString()
}

/**
 * Where account [profile] keeps its login: the first account (blank, or the backend's key) in
 * `tailscale`, as before accounts; another one beside it, under `tailscale-profiles/`.
 */
internal fun tailnetProfileDirectory(filesDir: File, profile: String): File =
    if (profile.isBlank() || profile == TailnetBackend.Tailscale.storageKey) {
        File(filesDir, "tailscale")
    } else {
        File(filesDir, "tailscale-profiles/" + sanitizeHostname(profile).ifBlank { "account" })
    }

/** Keep the old login path and put each custom server's keys under the same backup exclusion. */
internal fun tailnetStateDirectory(filesDir: File, controlUrl: String, profile: String = ""): File {
    val root = tailnetProfileDirectory(filesDir, profile)
    if (controlUrl.isEmpty()) return root
    val hash = MessageDigest.getInstance("SHA-256").digest(controlUrl.toByteArray(Charsets.UTF_8))
    val directory = hash.joinToString("") { "%02x".format(it) }
    return File(root, "control/$directory")
}

/** Only an HTTPS link may be opened as a login page. */
internal fun isHttpsLink(link: String): Boolean {
    val uri = runCatching { URI(link) }.getOrNull() ?: return false
    return uri.scheme.equals("https", ignoreCase = true) && uri.host != null
}

/**
 * The app keeps the login of the control server each account uses. Deletes the state of every
 * other one of account [profile] and returns the directories it could not delete.
 */
internal fun pruneTailnetStates(filesDir: File, keep: File, profile: String = ""): List<File> =
    File(tailnetProfileDirectory(filesDir, profile), "control").listFiles().orEmpty()
        .filter { it != keep && !it.deleteRecursively() }
