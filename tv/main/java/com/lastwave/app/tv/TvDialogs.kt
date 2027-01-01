package com.lastwave.app.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun TvNoticeDialog(message: String, onDismiss: () -> Unit) {
    val close = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Surface(Modifier.tvMediaKeys(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(32.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                // A long message must never push the button off the screen.
                Text(tvFr(message), Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.titleLarge)
                TvButton("OK", onDismiss, Modifier.focusRequester(close))
            }
        }
        LaunchedEffect(Unit) { close.requestFocus() }
    }
}

/** Asks in the middle of the screen, before something that cannot be undone. The safe answer has the focus, so OK pressed twice does no harm. */
@Composable
internal fun TvConfirmDialog(question: String, detail: String?, action: String, onDismiss: () -> Unit, cancel: String = tr("Annuler"), onConfirm: () -> Unit) {
    val stay = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.widthIn(max = 640.dp).tvMediaKeys(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(horizontal = 48.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(question, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (detail != null) Text(detail, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TvButton(cancel, onDismiss, Modifier.focusRequester(stay))
                    TvButton(action, { onConfirm(); onDismiss() })
                }
            }
        }
        LaunchedEffect(Unit) { stay.requestFocus() }
    }
}

/** What the page is busy with. [progress] runs from 0 to 1, or is null while the end is unknown. */
@Composable
internal fun TvWorkLine(text: String, progress: Float? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text, style = MaterialTheme.typography.bodyLarge)
        if (progress == null) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
    }
}

/** The item that takes the focus when [gone] is deleted: the one after it, or before it at the end of the list. */
internal fun tvNeighbour(keys: List<Any>, gone: Any): Any? {
    val index = keys.indexOf(gone)
    return if (index < 0) null else keys.getOrNull(index + 1) ?: keys.getOrNull(index - 1)
}

/** Keeps the focus at the same place in a list when the item there is deleted. */
internal class TvDeletion {
    var gone by mutableStateOf<Any?>(null)
        private set
    var next by mutableStateOf<Any?>(null)
        private set
    val requester = FocusRequester()

    fun start(keys: List<Any>, key: Any) {
        next = tvNeighbour(keys, key)
        gone = key
    }

    fun finish() {
        gone = null
        next = null
    }

    fun mark(key: Any): Modifier = if (key == next) Modifier.focusRequester(requester) else Modifier
}

@Composable
internal fun rememberTvDeletion(keys: List<Any>): TvDeletion {
    val deletion = remember { TvDeletion() }
    LaunchedEffect(keys, deletion.gone) {
        val gone = deletion.gone
        if (gone == null || gone in keys) return@LaunchedEffect
        withFrameNanos { }
        if (deletion.next != null) deletion.requester.requestFocus()
        deletion.finish()
    }
    return deletion
}
