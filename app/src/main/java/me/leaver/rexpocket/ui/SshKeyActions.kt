package me.leaver.rexpocket.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import me.leaver.rexpocket.R
import me.leaver.rexpocket.core.SshKeys

/**
 * Generate key and Show public key, for an SSH host signing in with a key: a fresh Ed25519 key
 * (replacing one asks first), and the public half of the key the host has, with Copy and Share, as
 * a `# name` line over the key line, which authorized_keys reads as a comment. The private key
 * never leaves the dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SshKeyActions(
    hostName: String,
    privateKey: String,
    passphrase: String,
    onGenerated: (String) -> Unit,
) {
    val context = LocalContext.current
    var confirmReplace by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<String?>(null) }
    var unreadable by remember { mutableStateOf(false) }
    val name = hostName.ifBlank { "host" }

    fun generate() {
        val key = SshKeys.generate("rexpocket:$name")
        onGenerated(key.privateKey)
        unreadable = false
        shown = key.publicKey
    }

    FlowRow(verticalArrangement = Arrangement.Center) {
        TextButton(
            onClick = { if (privateKey.isNotBlank()) confirmReplace = true else generate() },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.ssh_key_generate), color = Colors.accent) }
        if (privateKey.isNotBlank()) {
            TextButton(
                onClick = {
                    val line = SshKeys.publicKeyOf(privateKey, passphrase, "rexpocket:$name")
                    unreadable = line == null
                    shown = line
                },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.ssh_key_show_public), color = Colors.accent) }
        }
    }
    if (unreadable) Text(stringResource(R.string.ssh_key_public_unreadable), color = Colors.amber, fontSize = TextStyles.label)
    if (confirmReplace) {
        AlertDialog(
            onDismissRequest = { confirmReplace = false },
            containerColor = Colors.surface,
            title = { Text(stringResource(R.string.ssh_key_replace_title), color = Colors.ink) },
            text = { Text(stringResource(R.string.ssh_key_replace_body), color = Colors.muted) },
            confirmButton = {
                TextButton(onClick = { confirmReplace = false; generate() }) { Text(stringResource(R.string.ssh_key_replace), color = Colors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmReplace = false }) { Text(stringResource(R.string.action_cancel), color = Colors.muted) } },
        )
    }
    shown?.let { line ->
        val text = "# ${name.filterNot { it.isISOControl() }}\n$line"
        AlertDialog(
            onDismissRequest = { shown = null },
            containerColor = Colors.surface,
            title = { Text(stringResource(R.string.ssh_key_public_title, name), color = Colors.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.ssh_key_public_hint), color = Colors.muted, fontSize = TextStyles.label)
                    SelectionContainer {
                        Text(text, color = Colors.ink, fontSize = TextStyles.label, fontFamily = FontFamily.Monospace)
                    }
                    FlowRow {
                        TextButton(onClick = { clipboardSet(context, text); toast(context, context.getString(R.string.toast_copied)) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.action_copy), color = Colors.accent)
                        }
                        TextButton(onClick = { shareText(context, text) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.action_share), color = Colors.accent)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { shown = null }) { Text(stringResource(R.string.action_done), color = Colors.accent) } },
        )
    }
}
