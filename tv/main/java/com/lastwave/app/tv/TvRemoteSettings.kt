package com.lastwave.app.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class TvRemoteViewModel @Inject constructor(private val remote: TvRemote) : ViewModel() {
    internal suspend fun link(renew: Boolean): String? = withContext(Dispatchers.IO) {
        if (renew) remote.renew()
        remote.start()
        remote.link()
    }
}

/** The QR code that turns a phone on the same Wi-Fi into a remote for this TV. */
@Composable
internal fun TvRemoteDialog(onDismiss: () -> Unit, viewModel: TvRemoteViewModel = hiltViewModel()) {
    var round by remember { mutableIntStateOf(0) }
    var link by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(round) {
        link = viewModel.link(renew = round > 0)
        ready = true
    }
    TvPlayerDialog(tr("Télécommande sur l'iPhone"), onDismiss) {
        val address = link
        if (address == null) {
            if (ready) item { Text(tr("Relie d'abord cette télé à ton Wi-Fi."), style = MaterialTheme.typography.bodyLarge) }
            return@TvPlayerDialog
        }
        item { Text(tr("Avec l'iPhone sur le même Wi-Fi que la télé, scanne ce code avec l'appareil photo."), style = MaterialTheme.typography.bodyLarge) }
        item {
            val code = remember(address) { BarcodeEncoder().encodeBitmap(address, BarcodeFormat.QR_CODE, 720, 720).asImageBitmap() }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Image(code, "QR code", Modifier.size(260.dp).clip(RoundedCornerShape(20.dp)), filterQuality = FilterQuality.None)
            }
        }
        item { TvButton(tr("Changer le code"), { round++ }, Modifier.fillMaxWidth()) }
        item {
            Text(
                tr("Changer le code déconnecte les téléphones déjà reliés."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
