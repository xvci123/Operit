package com.ai.assistance.operit.ui.hermes

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.CircularProgressIndicator

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HermesWebSurface(url: String, modifier: Modifier = Modifier) {
    var loaded by remember(url) { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize().background(HermesTokens.Palette.bg)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setBackgroundColor(0xFF0B0C0E.toInt())
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        mediaPlaybackRequiresUserGesture = false
                        textZoom = 100
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            loaded = false
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            loaded = true
                        }
                    }
                    loadUrl(url)
                }
            },
            update = { view ->
                if (view.url != url && url.isNotEmpty()) view.loadUrl(url)
            }
        )

        if (!loaded) {
            ProgressMark()
        }
    }
}

@Composable
private fun ProgressMark() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = HermesTokens.Palette.primary,
            strokeWidth = 2.dp
        )
    }
}
