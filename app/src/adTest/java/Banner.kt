package com.dayflow.app

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.*

// Only Google's dedicated sample identifiers. No application data enters the request.
@Composable
internal fun BottomBanner() {
    val context = LocalContext.current
    var loaded by remember { mutableStateOf(false) }
    val banner = remember(context) {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = "ca-app-pub-3940256099942544/6300978111"
            adListener = object : AdListener() {
                override fun onAdLoaded() { loaded = true }
                override fun onAdFailedToLoad(error: LoadAdError) { loaded = false }
            }
        }
    }
    DisposableEffect(banner) {
        banner.loadAd(AdRequest.Builder().build())
        onDispose { banner.destroy() }
    }
    if (loaded) AndroidView(factory = { banner })
}
