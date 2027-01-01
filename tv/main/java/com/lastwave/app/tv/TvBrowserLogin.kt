package com.lastwave.app.tv

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

internal enum class TvLoginProvider(val title: String, val loginUrl: String) {
    YOUTUBE("YouTube Music", "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Ddesktop%26hl%3Den%26next%3Dhttps%253A%252F%252Fmusic.youtube.com%252F&hl=en"),
}

private const val NO_WEBVIEW = "Cette télé n'a pas de lecteur de pages web (Android System WebView). Installe-le ou mets-le à jour depuis la boutique d'applis, ou ferme cette fenêtre et colle des cookies à la place."

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TvBrowserLoginDialog(
    provider: TvLoginProvider,
    busy: Boolean,
    status: String?,
    onCookie: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var browser by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var attemptedCookie by remember { mutableStateOf<String?>(null) }
    val busyNow by rememberUpdatedState(busy)
    val connect by rememberUpdatedState(onCookie)
    val controls = remember { FocusRequester() }

    fun capture(explicit: Boolean = false) {
        if (busyNow) return
        val cookie = runCatching { provider.readSession(browser?.url) }.getOrNull()
        if (cookie == null) {
            if (explicit) error = tr("Pas encore connecté. Termine d'abord les étapes sur la page.")
        } else if (explicit || cookie != attemptedCookie) {
            attemptedCookie = cookie
            error = null
            connect(cookie)
        }
    }

    LaunchedEffect(browser, busy) {
        while (browser != null && !busyNow) { capture(); delay(1_200L) }
    }
    DisposableEffect(Unit) {
        onDispose {
            val view = browser
            browser = null
            view?.releaseLoginBrowser()
        }
    }
    Dialog(
        onDismissRequest = {
            if (browser?.hasFocus() == true) controls.requestFocus() else onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        val colors = MaterialTheme.colorScheme
        val ready = browser != null
        Surface(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 27.dp), shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Se connecter à {0}", provider.title), Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                // Not a lazy row: Back must always find its first button, also when that is scrolled away.
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (ready) {
                        TvButton(tr("Utiliser la page"), { browser?.requestFocus() }, Modifier.focusRequester(controls))
                        TvButton(tr("Champ suivant"), { browser?.traverseLoginField(false) })
                        TvButton(tr("Champ précédent"), { browser?.traverseLoginField(true) })
                        TvButton(tr("Page précédente"), { browser?.let { if (it.canGoBack()) it.goBack() } })
                        TvButton(tr("Recharger"), { if (!busy) { error = null; browser?.reload() } })
                        TvButton(tr("Je suis connecté"), { capture(true) })
                    }
                    TvButton(tr("Fermer"), onDismiss, if (ready) Modifier else Modifier.focusRequester(controls))
                }
                Text(
                    when {
                        busy -> tr("Connexion de ton compte…")
                        else -> error ?: status ?: if (loading) tr("Chargement de la page de connexion…") else tr("Appuie sur Retour pour quitter la page et revenir à ces boutons.")
                    },
                    Modifier.padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyLarge,
                    color = if (!busy && error != null) colors.error else colors.onSurfaceVariant,
                )
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { context ->
                            val holder = FrameLayout(context)
                            var created: WebView? = null
                            try {
                                val view = WebView(context).also { created = it; browser = it }
                                view.settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    allowFileAccess = false
                                    allowContentAccess = false
                                    setSupportMultipleWindows(false)
                                    if (provider == TvLoginProvider.YOUTUBE) {
                                        userAgentString = userAgentString.orEmpty().replace("; wv", "")
                                            .replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
                                    }
                                }
                                view.webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, progress: Int) { loading = progress < 100 }
                                }
                                view.webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) { loading = true; error = null }
                                    override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) { capture() }
                                    override fun onPageFinished(view: WebView?, url: String?) { loading = false; capture() }
                                    override fun onReceivedError(view: WebView?, request: WebResourceRequest?, failure: WebResourceError?) {
                                        if (request?.isForMainFrame == true) {
                                            loading = false
                                            error = tr("La page ne s'est pas chargée. Vérifie la connexion internet, puis choisis Recharger.")
                                        }
                                    }
                                    override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, failure: SslError?) {
                                        handler?.cancel()
                                        loading = false
                                        error = tr("Pas de connexion sécurisée. Vérifie la date et l'heure de la télé, puis choisis Recharger.")
                                    }
                                    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                        val active = view != null && browser === view
                                        if (active) browser = null
                                        view?.releaseLoginBrowser(rendererGone = true)
                                        if (active) {
                                            loading = false
                                            error = tr("La page de connexion s'est arrêtée. Ferme cette fenêtre et réessaie.")
                                        }
                                        return true
                                    }
                                }
                                holder.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                                val cookies = CookieManager.getInstance()
                                cookies.setAcceptCookie(true)
                                cookies.setAcceptThirdPartyCookies(view, true)
                                // Every cookie read back must come from this sign-in.
                                cookies.removeAllCookies {
                                    if (browser === view) {
                                        runCatching {
                                            cookies.flush()
                                            WebStorage.getInstance().deleteAllData()
                                            view.loadUrl(provider.loginUrl)
                                        }.onFailure {
                                            browser = null
                                            view.releaseLoginBrowser()
                                            loading = false
                                            error = tr("Impossible d'ouvrir la page de connexion. Ferme cette fenêtre et réessaie.")
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                                browser = null
                                created?.releaseLoginBrowser()
                                loading = false
                                error = tr(NO_WEBVIEW)
                            } catch (_: LinkageError) {
                                browser = null
                                created?.releaseLoginBrowser()
                                loading = false
                                error = tr(NO_WEBVIEW)
                            }
                            holder
                        },
                    )
                    if (loading || busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
        // The buttons change when the browser starts or stops, so the focus has to be placed again.
        LaunchedEffect(ready) {
            repeat(2) { withFrameNanos { } }
            controls.requestFocus()
        }
    }
}

private fun WebView.traverseLoginField(previous: Boolean) {
    requestFocus()
    val meta = if (previous) KeyEvent.META_SHIFT_ON else 0
    dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB, 0, meta))
    dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB, 0, meta))
}

private fun WebView.releaseLoginBrowser(rendererGone: Boolean = false) {
    runCatching { (parent as? ViewGroup)?.removeView(this) }
    if (!rendererGone) runCatching { stopLoading() }
    runCatching { destroy() }
}

private fun TvLoginProvider.readSession(url: String?): String? {
    if (url == null) return null
    val cookies = CookieManager.getInstance()
    val uri = Uri.parse(url)
    if (uri.scheme != "https" || uri.host !in setOf("music.youtube.com", "www.youtube.com", "youtube.com")) return null
    val merged = linkedMapOf<String, String>()
    for (domain in listOf("https://music.youtube.com", "https://www.youtube.com", "https://accounts.google.com", "https://youtube.com")) {
        for (part in cookies.getCookie(domain).orEmpty().split(';')) {
            val pair = part.trim().split('=', limit = 2)
            if (pair.size == 2 && pair[0].isNotBlank() && pair[1].isNotBlank()) merged[pair[0]] = pair[1]
        }
    }
    if (merged.keys.none { it in setOf("SAPISID", "__Secure-3PAPISID") } ||
        merged.keys.none { it in setOf("SID", "__Secure-3PSID") }) return null
    // Writes to disk, so not on every look.
    cookies.flush()
    return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
}
