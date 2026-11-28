package com.deliverex.live.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

object GoogleMapsHelper {

    fun buildBackendMapUrl(
        baseUrl: String,
        shopName: String,
        location: String,
        latitude: Double? = null,
        longitude: Double? = null
    ): String {
        val root = baseUrl.trimEnd('/').ifBlank { "https://deliverex-live-353183969363.asia-south1.run.app" }
        val qName = Uri.encode(shopName.ifBlank { "Delivery Shop" })
        val qLoc = Uri.encode(location.trim())
        val coords = if (latitude != null && longitude != null) "&lat=$latitude&lng=$longitude" else ""
        return "$root/api/map-embed?name=$qName&location=$qLoc$coords"
    }

    fun openShopOnGoogleMaps(
        context: Context,
        shopName: String,
        location: String,
        latitude: Double? = null,
        longitude: Double? = null,
        mapsUrl: String = ""
    ) {
        val cleanUrl = mapsUrl.trim()
        val intent = when {
            latitude != null && longitude != null -> {
                val label = Uri.encode(shopName.ifBlank { "Delivery Shop" })
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude($label)"))
                    .setPackage("com.google.android.apps.maps")
            }
            cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://") -> {
                Intent(Intent.ACTION_VIEW, Uri.parse(cleanUrl))
            }
            else -> {
                val query = Uri.encode(listOf(shopName, location).filter { it.isNotBlank() }.joinToString(", "))
                Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$query"))
                    .setPackage("com.google.android.apps.maps")
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        runCatching { context.startActivity(intent) }.onFailure {
            val fallbackUrl = when {
                cleanUrl.startsWith("http://") || cleanUrl.startsWith("https://") -> cleanUrl
                latitude != null && longitude != null -> "https://www.google.com/maps/search/?api=1&query=$latitude,$longitude"
                else -> {
                    val q = Uri.encode(listOf(shopName, location).filter { it.isNotBlank() }.joinToString(", "))
                    "https://www.google.com/maps/search/?api=1&query=$q"
                }
            }
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun navigateToShopOnGoogleMaps(
        context: Context,
        shopName: String,
        location: String,
        latitude: Double? = null,
        longitude: Double? = null,
        mapsUrl: String = ""
    ) {
        val destParam = when {
            latitude != null && longitude != null -> "$latitude,$longitude"
            else -> Uri.encode(listOf(shopName, location).filter { it.isNotBlank() }.joinToString(", "))
        }
        val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$destParam"))
            .setPackage("com.google.android.apps.maps")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        runCatching { context.startActivity(navIntent) }.onFailure {
            val webDirUrl = if (mapsUrl.startsWith("http://") || mapsUrl.startsWith("https://")) {
                mapsUrl
            } else {
                "https://www.google.com/maps/dir/?api=1&destination=$destParam"
            }
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(webDirUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): Pair<Double, Double>? {
        if (!hasLocationPermission(context)) return null
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.accuracy < best.accuracy || loc.time > best.time) {
                best = loc
            }
        }
        return best?.let { it.latitude to it.longitude }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ShopGoogleMapEmbed(
    shopName: String,
    location: String,
    latitude: Double? = null,
    longitude: Double? = null,
    baseUrl: String = "https://deliverex-live-353183969363.asia-south1.run.app",
    height: Dp = 195.dp,
    borderColor: Color = Color(0x336366F1)
) {
    val mapPageUrl = remember(baseUrl, shopName, location, latitude, longitude) {
        GoogleMapsHelper.buildBackendMapUrl(baseUrl, shopName, location, latitude, longitude)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(14.dp))
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        webViewClient = WebViewClient()
                        webChromeClient = WebChromeClient()
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        runCatching {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        }
                        tag = mapPageUrl
                        loadUrl(mapPageUrl)
                    }
                },
                update = { webView ->
                    if (webView.tag != mapPageUrl) {
                        webView.tag = mapPageUrl
                        webView.loadUrl(mapPageUrl)
                    }
                }
            )
        }
    }
}
