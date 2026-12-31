package com.lastwave.app.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val REST_MS = 180_000L

/** Counts how often the viewer was found resting, so the player can clear away what stands still. */
internal val LocalTvRests = compositionLocalOf { 0 }

/** While [playing] the TV neither sleeps nor shows its screen saver. A page that stands still for hours could burn into
 *  the screen, so [onRest] is called when no key was pressed for [restMs]. An open dialog has the keys to itself and waits. */
@Composable
internal fun TvStayOn(playing: Boolean, onRest: () -> Unit, restMs: Long = REST_MS, content: @Composable () -> Unit) {
    val presses = remember { mutableIntStateOf(0) }
    val inFront = LocalWindowInfo.current.isWindowFocused
    val rest by rememberUpdatedState(onRest)
    LaunchedEffect(playing, inFront, restMs) {
        if (playing && inFront) snapshotFlow { presses.intValue }.collectLatest { delay(restMs); rest() }
    }
    Box(
        Modifier.fillMaxSize().then(if (playing) Modifier.keepScreenOn() else Modifier)
            .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) presses.intValue++; false }
            .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); presses.intValue++ } } },
    ) { content() }
}
