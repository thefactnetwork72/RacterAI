package com.racterai.app

import android.app.Activity
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebSettings
import android.view.ViewGroup
import android.graphics.Color
import androidx.webkit.WebViewAssetLoader

class MainActivity : Activity() {
    private lateinit var webView: WebView

    inner class RacterNativeBridge {
        @JavascriptInterface
        fun exitApp() {
            runOnUiThread { finish() }
        }
    }

    @Suppress("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(23, 23, 25)
        window.navigationBarColor = Color.rgb(23, 23, 25)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(Color.rgb(23, 23, 25))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.allowFileAccess = false
            settings.allowContentAccess = true
            addJavascriptInterface(RacterNativeBridge(), "RacterNative")
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: android.webkit.WebResourceRequest
                ): android.webkit.WebResourceResponse? {
                    // Serve the generated GLB explicitly. This avoids WebViewAssetLoader
                    // path/MIME edge cases for binary model assets on Android WebView.
                    if (request.url.path == "/assets/models/character.glb") {
                        return try {
                            android.webkit.WebResourceResponse(
                                "model/gltf-binary",
                                "binary",
                                200,
                                "OK",
                                mapOf("Access-Control-Allow-Origin" to "*"),
                                assets.open("models/character.glb")
                            )
                        } catch (error: Exception) {
                            android.util.Log.e("RacterAI", "character.glb missing from APK assets", error)
                            android.webkit.WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                404,
                                "Model asset missing in APK",
                                emptyMap(),
                                error.message.orEmpty().byteInputStream()
                            )
                        }
                    }
                    return assetLoader.shouldInterceptRequest(request.url)
                        ?: super.shouldInterceptRequest(view, request)
                }
            }
            webChromeClient = WebChromeClient()
            loadUrl("https://appassets.androidplatform.net/assets/index.html")
        }
        setContentView(webView)
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }
}
