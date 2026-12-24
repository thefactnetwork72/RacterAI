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
import android.util.Log
import androidx.webkit.WebViewAssetLoader
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private val modelExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var modelDownloadInProgress = false

    companion object {
        private const val TAG = "RacterAI"
        private const val MODEL_URL = "https://raw.githubusercontent.com/thefactnetwork72/RacterAI/main/models/character.glb"
        private const val CHECKSUM_URL = "https://raw.githubusercontent.com/thefactnetwork72/RacterAI/main/models/character.sha256"
    }

    inner class RacterNativeBridge {
        @JavascriptInterface
        fun exitApp() {
            runOnUiThread { finish() }
        }

        @JavascriptInterface
        fun ensureAvatarModel() {
            if (modelDownloadInProgress) return
            modelDownloadInProgress = true
            modelExecutor.execute {
                var success = false
                var message = "Character model download failed."
                try {
                    val modelFile = File(filesDir, "models/character.glb")
                    val checksumFile = File(filesDir, "models/character.sha256")
                    modelFile.parentFile?.mkdirs()

                    // If GitHub is temporarily unavailable, keep using a previously cached model.
                    val expectedHash = try {
                        readText(CHECKSUM_URL).trim().substringBefore(" ").lowercase()
                    } catch (error: Exception) {
                        if (modelFile.isFile && modelFile.length() > 0L) {
                            success = true
                            message = "Using saved character model offline."
                            ""
                        } else {
                            throw error
                        }
                    }

                    if (!success && modelFile.isFile && modelFile.length() > 0L &&
                        checksumFile.isFile && checksumFile.readText().trim() == expectedHash
                    ) {
                        success = true
                        message = "Character model ready (cached)."
                    } else if (!success) {
                        message = "Downloading character model (first run)…"
                        val temporary = File(modelFile.parentFile, "character.glb.download")
                        val digest = MessageDigest.getInstance("SHA-256")
                        val connection = URL(MODEL_URL).openConnection() as HttpURLConnection
                        try {
                            connection.connectTimeout = 30000
                            connection.readTimeout = 90000
                            connection.instanceFollowRedirects = true
                            connection.connect()
                            if (connection.responseCode !in 200..299) {
                                throw IllegalStateException("Model download HTTP ${connection.responseCode}")
                            }
                            connection.inputStream.use { input ->
                                temporary.outputStream().buffered().use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        digest.update(buffer, 0, count)
                                        output.write(buffer, 0, count)
                                    }
                                }
                            }
                        } finally {
                            connection.disconnect()
                        }
                        val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                        if (actualHash != expectedHash) {
                            temporary.delete()
                            throw IllegalStateException("Character model checksum mismatch.")
                        }
                        if (modelFile.exists()) modelFile.delete()
                        if (!temporary.renameTo(modelFile)) {
                            temporary.copyTo(modelFile, overwrite = true)
                            temporary.delete()
                        }
                        checksumFile.writeText(expectedHash)
                        success = true
                        message = "Character model downloaded and cached."
                    }
                } catch (error: Exception) {
                    Log.e(TAG, "Unable to prepare remote avatar model", error)
                    message = error.message ?: "Character model unavailable. Check internet access."
                } finally {
                    modelDownloadInProgress = false
                    val result = if (success) "true" else "false"
                    val safeMessage = org.json.JSONObject.quote(message)
                    runOnUiThread {
                        if (::webView.isInitialized) {
                            webView.evaluateJavascript(
                                "window.onRacterAvatarModelReady && window.onRacterAvatarModelReady($result, $safeMessage);",
                                null
                            )
                        }
                    }
                }
            }
        }
    }

    private fun readText(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 20000
            connection.readTimeout = 20000
            connection.instanceFollowRedirects = true
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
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
                    if (request.url.path == "/assets/models/character.glb") {
                        val cachedModel = File(filesDir, "models/character.glb")
                        return if (cachedModel.isFile && cachedModel.length() > 0L) {
                            android.webkit.WebResourceResponse(
                                "model/gltf-binary", "binary", 200, "OK",
                                mapOf("Access-Control-Allow-Origin" to "*"),
                                cachedModel.inputStream()
                            )
                        } else {
                            android.webkit.WebResourceResponse(
                                "text/plain", "utf-8", 503, "Model not cached yet",
                                emptyMap(), "Character model is not downloaded.".byteInputStream()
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

    override fun onDestroy() {
        modelExecutor.shutdown()
        if (::webView.isInitialized) webView.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Android API")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }
}
