package me.leaver.rexpocket.net.addon

import androidx.compose.runtime.Composable
import me.leaver.rexpocket.core.TailnetBackend
import me.leaver.rexpocket.ui.SheetScope

/** Nothing to say about a backend: the build with Netbird built in has no add-on. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun TailnetBackendNote(backend: TailnetBackend) = Unit

/** Nothing to say about a backend on the tailnet's page either. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun TailnetBackendRow(scope: SheetScope, backend: TailnetBackend) = Unit
