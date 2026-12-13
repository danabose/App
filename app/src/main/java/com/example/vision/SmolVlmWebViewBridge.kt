package com.example.vision

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.example.localization.AppLanguage
import com.example.model.DiagnosticFocus
import com.example.model.SmolVlmState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class VlmParsedResponse(
    val subject: String,
    val observations: List<String>,
    val confidence: String,
    val nextAction: String
)

sealed class VlmInferenceOutcome {
    data class Success(val response: VlmParsedResponse) : VlmInferenceOutcome()
    data class Failure(val reason: String) : VlmInferenceOutcome()
}

class SmolVlmWebViewBridge(
    context: Context,
    private val onCacheStateChanged: (Boolean) -> Unit
) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    val diskCache = SmolVlmDiskCache(appContext)

    private var webView: WebView? = null
    private var isHostLoaded = false
    private var pendingDownloadAfterLoad = false
    private var hostLoadedDeferred = CompletableDeferred<Boolean>()
    private val pendingInferences = ConcurrentHashMap<String, CompletableDeferred<Result<String>>>()

    private val _modelState = MutableStateFlow<SmolVlmState>(initialModelState())
    val modelState: StateFlow<SmolVlmState> = _modelState.asStateFlow()

    private val _inferenceStage = MutableStateFlow<String>("")
    val inferenceStage: StateFlow<String> = _inferenceStage.asStateFlow()

    private fun initialModelState(): SmolVlmState {
        val stats = diskCache.getStats()
        return if (stats.hasCompleteModel) {
            SmolVlmState.Ready("Cached q4", stats.totalMegabytes)
        } else {
            SmolVlmState.NotDownloaded
        }
    }

    fun warmupIfCached(wasCached: Boolean) {
        val stats = diskCache.getStats()
        if (wasCached || stats.hasCompleteModel) {
            if (stats.hasCompleteModel && _modelState.value !is SmolVlmState.Ready) {
                _modelState.value = SmolVlmState.Ready("Cached q4", stats.totalMegabytes)
            }
            mainHandler.post { initWebView() }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebView() {
        if (webView != null) return
        isHostLoaded = false
        hostLoadedDeferred = CompletableDeferred()
        try {
            val assetLoader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(appContext))
                .build()

            val wv = WebView(appContext).apply {
                setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

                addJavascriptInterface(BridgeCallbacks(), "AndroidBridge")

                webChromeClient = object : WebChromeClient() {
                    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                        if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                            Log.w("SmolVlmWebView", "Worker console error: ${consoleMessage.message()}")
                        }
                        return true
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val url = request?.url ?: return null
                        if (url.host == "appassets.androidplatform.net") {
                            return assetLoader.shouldInterceptRequest(url)
                        }
                        // Transparently serve/cache Hugging Face + jsDelivr assets in permanent app storage
                        diskCache.interceptRequest(request)?.let { cachedOrStreamed ->
                            return cachedOrStreamed
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        isHostLoaded = true
                        hostLoadedDeferred.complete(true)
                        if (pendingDownloadAfterLoad) {
                            pendingDownloadAfterLoad = false
                            view?.evaluateJavascript(
                                "window.eytatyeWorker && window.eytatyeWorker.downloadModel();",
                                null
                            )
                        }
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            isHostLoaded = false
                            hostLoadedDeferred.complete(false)
                            pendingDownloadAfterLoad = false
                            _modelState.value = SmolVlmState.Error(
                                error?.description?.toString() ?: "Could not start offline vision"
                            )
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        Log.w("SmolVlmWebView", "WebView renderer exited (didCrash=${detail?.didCrash()})")
                        isHostLoaded = false
                        pendingDownloadAfterLoad = false
                        hostLoadedDeferred.complete(false)
                        pendingInferences.values.forEach {
                            it.complete(Result.failure(IllegalStateException("Phone ran low on memory")))
                        }
                        pendingInferences.clear()
                        try {
                            webView?.destroy()
                        } catch (_: Exception) {
                        }
                        webView = null
                        _modelState.value = SmolVlmState.Error(
                            "Phone ran low on memory. Instant Scan still works normally."
                        )
                        return true
                    }
                }
            }
            wv.onResume()
            wv.resumeTimers()
            wv.loadUrl("https://appassets.androidplatform.net/assets/smolvlm_host.html")
            webView = wv
        } catch (e: Exception) {
            hostLoadedDeferred.complete(false)
            _modelState.value = SmolVlmState.Error(e.message ?: "Offline vision unavailable")
        }
    }

    fun startManualDownload() {
        _modelState.value = SmolVlmState.Downloading(0, "HuggingFaceTB/SmolVLM-256M-Instruct")
        mainHandler.post {
            initWebView()
            if (isHostLoaded) {
                webView?.evaluateJavascript("window.eytatyeWorker && window.eytatyeWorker.downloadModel();", null)
            } else {
                pendingDownloadAfterLoad = true
            }
        }
    }

    fun clearModelCache() {
        pendingDownloadAfterLoad = false
        diskCache.clearAll()
        mainHandler.post {
            webView?.evaluateJavascript("window.eytatyeWorker && window.eytatyeWorker.clearCache();", null)
        }
        _modelState.value = SmolVlmState.NotDownloaded
        onCacheStateChanged(false)
    }

    suspend fun analyzeSpecimenWithReason(
        roi512: Bitmap,
        focus: DiagnosticFocus,
        language: AppLanguage,
        effectiveMagnification: Int,
        customPromptOverride: String? = null
    ): VlmInferenceOutcome {
        val currentState = _modelState.value
        val diskReady = diskCache.getStats().hasCompleteModel
        if (currentState !is SmolVlmState.Ready && !diskReady) {
            return VlmInferenceOutcome.Failure("Offline Smart Pack is not downloaded yet")
        }

        mainHandler.post { initWebView() }
        val loaded = withTimeoutOrNull(8_000L) { hostLoadedDeferred.await() } ?: false
        if (!loaded) {
            return VlmInferenceOutcome.Failure("Offline vision failed to start")
        }

        val requestId = UUID.randomUUID().toString()
        val deferred = CompletableDeferred<Result<String>>()
        pendingInferences[requestId] = deferred
        _inferenceStage.value = "encoding_image"

        val rgbSize = 384
        val rgbBase64 = encodeBitmapToRgbBase64(roi512, rgbSize)
        val prompt = customPromptOverride?.trim()?.takeIf { it.isNotBlank() }
            ?: SmartPromptGenerator.generatePrompt(focus, language, effectiveMagnification)
        val escapedPrompt = JSONObject.quote(prompt)
        val escapedRgb = JSONObject.quote(rgbBase64)
        val escapedId = JSONObject.quote(requestId)

        mainHandler.post {
            val wv = webView
            if (wv == null || !isHostLoaded) {
                pendingInferences.remove(requestId)
                    ?.complete(Result.failure(IllegalStateException("Offline vision unavailable")))
            } else {
                wv.evaluateJavascript(
                    "window.eytatyeWorker && window.eytatyeWorker.analyzeRgb($escapedId, $escapedRgb, $rgbSize, $rgbSize, $escapedPrompt);",
                    null
                )
            }
        }

        val rawOutcome = withTimeoutOrNull(120_000L) {
            deferred.await()
        }
        pendingInferences.remove(requestId)
        _inferenceStage.value = ""

        if (rawOutcome == null) {
            return VlmInferenceOutcome.Failure("Smart scan took too long on this phone")
        }
        return rawOutcome.fold(
            onSuccess = { text ->
                if (text.isBlank()) {
                    VlmInferenceOutcome.Failure("Smart scan returned no details")
                } else {
                    VlmInferenceOutcome.Success(parseStructuredVlmText(text))
                }
            },
            onFailure = { err ->
                VlmInferenceOutcome.Failure(err.message ?: "Smart scan could not finish")
            }
        )
    }

    fun destroy() {
        mainHandler.post {
            webView?.destroy()
            webView = null
        }
    }

    private fun encodeBitmapToRgbBase64(bitmap: Bitmap, targetSize: Int): String {
        val scaled = if (bitmap.width == targetSize && bitmap.height == targetSize) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, targetSize, targetSize, true)
        }
        val pixels = IntArray(targetSize * targetSize)
        scaled.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
        if (scaled != bitmap) {
            scaled.recycle()
        }
        val rgb = ByteArray(pixels.size * 3)
        var outIdx = 0
        for (p in pixels) {
            rgb[outIdx++] = ((p shr 16) and 0xFF).toByte()
            rgb[outIdx++] = ((p shr 8) and 0xFF).toByte()
            rgb[outIdx++] = (p and 0xFF).toByte()
        }
        return Base64.encodeToString(rgb, Base64.NO_WRAP)
    }

    internal fun parseStructuredVlmText(raw: String): VlmParsedResponse {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val json = JSONObject(trimmed.substring(start, end + 1))
                val rawSubject = json.optString("subject").trim()
                val subject = if (rawSubject.isBlank() || rawSubject == "...") {
                    "Specimen Observation"
                } else {
                    rawSubject
                }
                val obsList = mutableListOf<String>()
                val arr = json.optJSONArray("observations")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optString(i).trim()
                        if (item.isNotBlank() && item != "...") obsList.add(item)
                    }
                }
                if (obsList.isEmpty()) obsList.add(trimmed.take(180))
                val confidence = json.optString("confidence", "moderate").trim()
                    .takeIf { it == "high" || it == "moderate" || it == "low" } ?: "moderate"
                val rawNext = json.optString("nextAction").trim()
                val nextAction = if (rawNext.isBlank() || rawNext == "...") {
                    "Save this scan or retake if anything looks unclear."
                } else {
                    rawNext
                }
                return VlmParsedResponse(subject, obsList.take(3), confidence, nextAction)
            } catch (_: Exception) {
                // Fall through to plain-text formatting
            }
        }

        val lines = trimmed.lines().map { it.trim() }.filter { it.isNotBlank() }
        return VlmParsedResponse(
            subject = lines.firstOrNull()?.take(80) ?: "Specimen Observation",
            observations = lines.drop(1).take(3).ifEmpty { listOf(trimmed.take(200)) },
            confidence = "moderate",
            nextAction = "Review the scan image and save or retake if needed."
        )
    }

    private inner class BridgeCallbacks {
        @JavascriptInterface
        fun onProgress(percent: Int, file: String) {
            _modelState.value = SmolVlmState.Downloading(percent.coerceIn(0, 100), file)
        }

        @JavascriptInterface
        fun onReady(backend: String) {
            val stats = diskCache.getStats()
            _modelState.value = SmolVlmState.Ready(backend, stats.totalMegabytes)
            onCacheStateChanged(true)
        }

        @JavascriptInterface
        fun onCacheStatus(cached: Boolean, backend: String) {
            val stats = diskCache.getStats()
            val effectiveCached = cached || stats.hasCompleteModel
            if (effectiveCached) {
                _modelState.value = SmolVlmState.Ready(backend.ifBlank { "Cached q4" }, stats.totalMegabytes)
                onCacheStateChanged(true)
            } else {
                if (_modelState.value !is SmolVlmState.Downloading) {
                    _modelState.value = SmolVlmState.NotDownloaded
                }
                onCacheStateChanged(false)
            }
        }

        @JavascriptInterface
        fun onInferenceStage(requestId: String, stage: String) {
            _inferenceStage.value = stage
        }

        @JavascriptInterface
        fun onInferenceResult(requestId: String, text: String) {
            pendingInferences.remove(requestId)?.complete(Result.success(text))
        }

        @JavascriptInterface
        fun onWorkerError(requestId: String, message: String) {
            if (requestId.isNotBlank()) {
                pendingInferences.remove(requestId)
                    ?.complete(Result.failure(IllegalStateException(message)))
            } else {
                _modelState.value = SmolVlmState.Error(message)
            }
        }
    }
}
