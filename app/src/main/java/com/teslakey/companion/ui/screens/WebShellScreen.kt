package com.teslakey.companion.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import android.view.ViewGroup
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.teslakey.companion.R
import com.teslakey.companion.auth.GoogleAuthSession
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import org.json.JSONObject

/**
 * Fullscreen WebView shell for https://teslamedia.onrender.com with:
 * - JavaScript & DOM storage enabled
 * - Native Google auth localStorage injection ("teslamedia_google_auth_v1") + page reload
 * - Keep screen awake while media shell is visible
 * - Foreground-only geolocation (opt-in toggle + runtime permission prompt)
 * - Camera + Microphone permission pass-through (voice search)
 * - File chooser pass-through & Back history navigation
 * - External URLs opened in Chrome Custom Tabs
 * - Branded splash overlay & offline Retry screen
 */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebShellScreen(
    targetUrl: String,
    googleSession: GoogleAuthSession?,
    shareLocationWithWebShell: Boolean,
    onGoogleSignInClick: () -> Unit,
    onGoogleAuthTokenSynced: (String) -> Unit
) {
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var isRefreshing by remember { mutableStateOf(false) }
    var isInitialLoading by remember { mutableStateOf(true) }
    var hasOfflineError by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var pendingWebPermission by remember { mutableStateOf<PermissionRequest?>(null) }
    var pendingGeoOrigin by remember { mutableStateOf<String?>(null) }
    var pendingGeoCallback by remember { mutableStateOf<GeolocationPermissions.Callback?>(null) }
    var lastInjectedToken by remember { mutableStateOf<String?>(null) }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileCallback = null
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val req = pendingWebPermission
        pendingWebPermission = null
        if (req != null) {
            if (results.values.all { it }) {
                req.grant(req.resources)
            } else {
                req.deny()
            }
        }
    }

    val geoPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val origin = pendingGeoOrigin
        val callback = pendingGeoCallback
        pendingGeoOrigin = null
        pendingGeoCallback = null
        val granted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (origin != null && callback != null) {
            callback.invoke(origin, granted && shareLocationWithWebShell, false)
        }
    }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    // Whenever native Google sign-in produces a fresh token, inject into localStorage and reload
    LaunchedEffect(googleSession?.accessToken) {
        val session = googleSession
        val view = webViewRef
        if (session != null && session.accessToken.isNotBlank() && view != null &&
            lastInjectedToken != session.accessToken
        ) {
            val currentUri = runCatching { Uri.parse(view.url ?: "") }.getOrNull()
            if (currentUri?.scheme == "https" && currentUri.host == TESLAMEDIA_HOST) {
                injectGoogleSessionAndReload(view, session.toTeslaMediaJson())
                lastInjectedToken = session.accessToken
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            hasOfflineError = false
            isRefreshing = true
            webViewRef?.reload()
        },
        modifier = Modifier.fillMaxSize()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (googleSession == null || googleSession.accessToken.isBlank()) {
                Surface(
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.google_session_missing),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        Button(
                            onClick = onGoogleSignInClick,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp).padding(end = 4.dp)
                            )
                            Text(
                                text = stringResource(R.string.google_sign_in_button),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            keepScreenOn = true
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setGeolocationEnabled(true)
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.allowFileAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val reqUri = request?.url ?: return false
                                    if (reqUri.scheme == "https" && reqUri.host == TESLAMEDIA_HOST) {
                                        return false
                                    }
                                    if (reqUri.scheme == "teslamedia") {
                                        val converted = convertCustomSchemeToHttps(reqUri)
                                        view?.loadUrl(converted)
                                        return true
                                    }
                                    // External links open in Chrome Custom Tabs
                                    runCatching {
                                        CustomTabsIntent.Builder().build().launchUrl(ctx, reqUri)
                                    }
                                    return true
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame == true) {
                                        hasOfflineError = true
                                        isInitialLoading = false
                                        isRefreshing = false
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    isRefreshing = false
                                    isInitialLoading = false
                                    canGoBack = view?.canGoBack() == true

                                    val parsed = url?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                    if (parsed?.scheme == "https" && parsed.host == TESLAMEDIA_HOST && view != null) {
                                        val session = googleSession
                                        if (session != null && session.accessToken.isNotBlank() &&
                                            lastInjectedToken != session.accessToken
                                        ) {
                                            injectGoogleSessionAndReload(view, session.toTeslaMediaJson())
                                            lastInjectedToken = session.accessToken
                                        } else {
                                            view.evaluateJavascript(
                                                "(function(){return window.localStorage.getItem('teslamedia_google_auth_v1')||'';})();"
                                            ) { rawValue ->
                                                extractGoogleAccessToken(rawValue)?.let(onGoogleAuthTokenSynced)
                                            }
                                        }
                                    }
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onPermissionRequest(request: PermissionRequest) {
                                    val androidPerms = mutableListOf<String>()
                                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources) {
                                        androidPerms += Manifest.permission.CAMERA
                                    }
                                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE in request.resources) {
                                        androidPerms += Manifest.permission.RECORD_AUDIO
                                    }
                                    if (androidPerms.isEmpty()) {
                                        request.grant(request.resources)
                                    } else {
                                        pendingWebPermission = request
                                        mediaPermissionLauncher.launch(androidPerms.toTypedArray())
                                    }
                                }

                                override fun onGeolocationPermissionsShowPrompt(
                                    origin: String?,
                                    callback: GeolocationPermissions.Callback?
                                ) {
                                    if (origin == null || callback == null) return
                                    val parsedOrigin = runCatching { Uri.parse(origin) }.getOrNull()
                                    if (!shareLocationWithWebShell ||
                                        parsedOrigin?.scheme != "https" ||
                                        parsedOrigin.host != TESLAMEDIA_HOST
                                    ) {
                                        callback.invoke(origin, false, false)
                                        return
                                    }
                                    val hasFine = ContextCompat.checkSelfPermission(
                                        ctx,
                                        Manifest.permission.ACCESS_FINE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                    val hasCoarse = ContextCompat.checkSelfPermission(
                                        ctx,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasFine || hasCoarse) {
                                        callback.invoke(origin, true, false)
                                    } else {
                                        pendingGeoOrigin = origin
                                        pendingGeoCallback = callback
                                        geoPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION
                                            )
                                        )
                                    }
                                }

                                override fun onShowFileChooser(
                                    webView: WebView?,
                                    filePathCallback: ValueCallback<Array<Uri>>?,
                                    fileChooserParams: FileChooserParams?
                                ): Boolean {
                                    pendingFileCallback?.onReceiveValue(null)
                                    pendingFileCallback = filePathCallback
                                    fileChooserLauncher.launch(arrayOf("*/*"))
                                    return true
                                }
                            }

                            loadUrl(targetUrl)
                            webViewRef = this
                        }
                    },
                    update = { view ->
                        val parsed = runCatching { Uri.parse(targetUrl) }.getOrNull()
                        if (view.url != targetUrl &&
                            parsed?.scheme == "https" &&
                            parsed.host == TESLAMEDIA_HOST
                        ) {
                            hasOfflineError = false
                            view.loadUrl(targetUrl)
                        }
                    }
                )

                if (isInitialLoading && !hasOfflineError) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianBackground),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(color = TeslaCrimson)
                            Text(
                                text = stringResource(R.string.webshell_loading),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                    }
                }

                if (hasOfflineError) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ObsidianBackground)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            color = SurfaceCard,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = TeslaCrimson,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = stringResource(R.string.webshell_offline_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = stringResource(R.string.webshell_offline_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                                Button(
                                    onClick = {
                                        hasOfflineError = false
                                        isInitialLoading = true
                                        webViewRef?.loadUrl(targetUrl)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.webshell_retry))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val TESLAMEDIA_HOST = "teslamedia.onrender.com"

private fun injectGoogleSessionAndReload(view: WebView, sessionJson: String) {
    val quotedJson = JSONObject.quote(sessionJson)
    val js = "(function(){try{window.localStorage.setItem('teslamedia_google_auth_v1',$quotedJson);}catch(e){}})();"
    view.evaluateJavascript(js) {
        view.reload()
    }
}

private fun convertCustomSchemeToHttps(uri: Uri): String {
    val hostPart = uri.host.orEmpty()
    val pathPart = uri.encodedPath.orEmpty()
    val queryPart = uri.encodedQuery?.let { "?$it" }.orEmpty()
    val normalizedPath = buildString {
        if (hostPart.isNotEmpty()) append('/').append(hostPart)
        append(pathPart)
    }.ifEmpty { "/" }
    return "https://$TESLAMEDIA_HOST$normalizedPath$queryPart"
}

private fun extractGoogleAccessToken(evaluateResult: String?): String? {
    if (evaluateResult.isNullOrBlank() || evaluateResult == "null" || evaluateResult == "\"\"") {
        return null
    }
    return runCatching {
        val unescaped = JSONObject("{\"v\":$evaluateResult}").optString("v", "")
        if (unescaped.isBlank()) return null
        val authJson = JSONObject(unescaped)
        val token = authJson.optString("access_token")
            .ifBlank { authJson.optString("accessToken") }
            .ifBlank { authJson.optString("token") }
        token.trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
}
