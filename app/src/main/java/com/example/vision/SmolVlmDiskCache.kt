package com.example.vision

import android.content.Context
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class DiskCacheStats(
    val fileCount: Int,
    val totalBytes: Long,
    val hasCompleteModel: Boolean
) {
    val totalMegabytes: Int
        get() = ((totalBytes + (512 * 1024)) / (1024 * 1024)).toInt()
}

/**
 * Permanent app-private cache (context.filesDir/smolvlm_cache) that transparently
 * intercepts Hugging Face model weights and Transformers.js / ONNX WASM CDN files
 * inside WebViewClient.shouldInterceptRequest, serving offline copies permanently
 * while returning immutable cache headers so Chrome/WebView CacheStorage also keeps them.
 */
class SmolVlmDiskCache(context: Context) {

    private val cacheDir: File = File(context.applicationContext.filesDir, "smolvlm_cache").apply {
        mkdirs()
    }
    private val streamExecutor: ExecutorService = Executors.newCachedThreadPool()

    fun shouldCacheUrl(url: String): Boolean {
        val host = try {
            URL(url).host.lowercase(Locale.US)
        } catch (_: Exception) {
            return false
        }
        return host == "huggingface.co" ||
            host.endsWith(".huggingface.co") ||
            host.endsWith(".hf.co") ||
            host == "cdn.jsdelivr.net"
    }

    fun getStats(): DiskCacheStats {
        val files = cacheDir.listFiles() ?: return DiskCacheStats(0, 0L, false)
        var binCount = 0
        var totalBytes = 0L
        var hasOnnx = false
        var hasTokenizerOrConfig = false

        for (f in files) {
            if (f.name.endsWith(".bin") && f.length() > 0L) {
                binCount++
                totalBytes += f.length()
                val metaFile = File(cacheDir, f.name.removeSuffix(".bin") + ".meta")
                if (metaFile.exists()) {
                    val metaText = try {
                        metaFile.readText()
                    } catch (_: Exception) {
                        ""
                    }
                    if (metaText.contains(".onnx", ignoreCase = true) && f.length() > 1_000_000L) {
                        hasOnnx = true
                    }
                    if (metaText.contains("tokenizer", ignoreCase = true) ||
                        metaText.contains("config.json", ignoreCase = true)
                    ) {
                        hasTokenizerOrConfig = true
                    }
                }
            }
        }
        val complete = hasOnnx && hasTokenizerOrConfig && totalBytes >= 40_000_000L
        return DiskCacheStats(binCount, totalBytes, complete)
    }

    fun clearAll() {
        cacheDir.listFiles()?.forEach { file ->
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
    }

    fun interceptRequest(request: WebResourceRequest?): WebResourceResponse? {
        val req = request ?: return null
        if (!req.method.equals("GET", ignoreCase = true)) return null
        val url = req.url?.toString() ?: return null
        if (!shouldCacheUrl(url)) return null

        val key = sha256(url)
        val binFile = File(cacheDir, "$key.bin")
        val metaFile = File(cacheDir, "$key.meta")

        if (binFile.exists() && binFile.length() > 0L) {
            return serveFromDisk(binFile, metaFile, url, req.requestHeaders)
        }

        return fetchAndCacheStreaming(url, binFile, metaFile, req.requestHeaders)
    }

    private fun serveFromDisk(
        binFile: File,
        metaFile: File,
        url: String,
        requestHeaders: Map<String, String>?
    ): WebResourceResponse? {
        return try {
            val savedMime = if (metaFile.exists()) {
                metaFile.readLines().firstOrNull()?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val mimeType = savedMime ?: guessMimeType(url)
            val totalLen = binFile.length()
            val rangeHeader = requestHeaders?.entries
                ?.firstOrNull { it.key.equals("Range", ignoreCase = true) }
                ?.value

            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                val rangeSpec = rangeHeader.removePrefix("bytes=").split("-")
                val start = rangeSpec.getOrNull(0)?.toLongOrNull() ?: 0L
                val end = rangeSpec.getOrNull(1)?.toLongOrNull()?.coerceAtMost(totalLen - 1)
                    ?: (totalLen - 1)
                if (start in 0..end && end < totalLen) {
                    val sliceLen = (end - start + 1)
                    val fis = FileInputStream(binFile)
                    fis.skip(start)
                    val bounded = BoundedInputStream(fis, sliceLen)
                    val headers = buildCorsHeaders(mimeType, sliceLen).apply {
                        put("Content-Range", "bytes $start-$end/$totalLen")
                        put("Accept-Ranges", "bytes")
                    }
                    return WebResourceResponse(
                        mimeType,
                        null,
                        206,
                        "Partial Content",
                        headers,
                        bounded
                    )
                }
            }

            val headers = buildCorsHeaders(mimeType, totalLen).apply {
                put("Accept-Ranges", "bytes")
            }
            WebResourceResponse(
                mimeType,
                null,
                200,
                "OK",
                headers,
                FileInputStream(binFile)
            )
        } catch (e: Exception) {
            Log.w("SmolVlmDiskCache", "Disk cache read failed for $url", e)
            null
        }
    }

    private fun fetchAndCacheStreaming(
        originalUrl: String,
        binFile: File,
        metaFile: File,
        requestHeaders: Map<String, String>?
    ): WebResourceResponse? {
        var conn: HttpURLConnection? = null
        try {
            conn = openFollowingRedirects(originalUrl, requestHeaders)
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    code,
                    conn.responseMessage ?: "HTTP $code",
                    buildCorsHeaders("text/plain", null),
                    ByteArrayInputStream(ByteArray(0))
                )
            }

            val contentTypeRaw = conn.contentType ?: guessMimeType(originalUrl)
            val mimeType = contentTypeRaw.substringBefore(";").trim().ifBlank { guessMimeType(originalUrl) }
            val contentLength = conn.contentLengthLong.takeIf { it > 0L }
            val upstream = conn.inputStream

            val pipedIn = PipedInputStream(65536)
            val pipedOut = PipedOutputStream(pipedIn)
            val tmpFile = File(cacheDir, "${binFile.nameWithoutExtension}.${UUID.randomUUID()}.tmp")

            val activeConn = conn
            streamExecutor.execute {
                var success = false
                try {
                    FileOutputStream(tmpFile).use { diskOut ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val read = upstream.read(buffer)
                            if (read <= 0) break
                            diskOut.write(buffer, 0, read)
                            pipedOut.write(buffer, 0, read)
                        }
                        diskOut.flush()
                    }
                    pipedOut.flush()
                    success = tmpFile.length() > 0L
                } catch (e: IOException) {
                    Log.w("SmolVlmDiskCache", "Stream interrupted for $originalUrl: ${e.message}")
                } finally {
                    try {
                        upstream.close()
                    } catch (_: Exception) {
                    }
                    try {
                        pipedOut.close()
                    } catch (_: Exception) {
                    }
                    try {
                        activeConn.disconnect()
                    } catch (_: Exception) {
                    }
                    if (success) {
                        if (!binFile.exists()) {
                            tmpFile.renameTo(binFile)
                            try {
                                metaFile.writeText("$mimeType\n$originalUrl\n")
                            } catch (_: Exception) {
                            }
                        } else {
                            tmpFile.delete()
                        }
                    } else {
                        tmpFile.delete()
                    }
                }
            }

            val headers = buildCorsHeaders(mimeType, contentLength)
            return WebResourceResponse(
                mimeType,
                null,
                200,
                "OK",
                headers,
                pipedIn
            )
        } catch (e: Exception) {
            Log.w("SmolVlmDiskCache", "Network fetch failed for $originalUrl: ${e.message}")
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
            return null
        }
    }

    private fun openFollowingRedirects(
        startUrl: String,
        requestHeaders: Map<String, String>?
    ): HttpURLConnection {
        var currentUrl = startUrl
        var redirects = 0
        while (redirects < 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 45_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Eytatye-Android-Microscope/1.0")
                requestHeaders?.forEach { (k, v) ->
                    if (!k.equals("Accept-Encoding", ignoreCase = true) &&
                        !k.equals("Host", ignoreCase = true)
                    ) {
                        setRequestProperty(k, v)
                    }
                }
            }
            val status = conn.responseCode
            if (status in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return conn
                currentUrl = URL(URL(currentUrl), loc).toString()
                redirects++
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects for $startUrl")
    }

    private fun buildCorsHeaders(mimeType: String, contentLength: Long?): MutableMap<String, String> {
        return mutableMapOf(
            "Access-Control-Allow-Origin" to "*",
            "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS",
            "Access-Control-Allow-Headers" to "*",
            "Access-Control-Expose-Headers" to "Content-Length, Content-Range, ETag",
            "Cache-Control" to "public, max-age=31536000, immutable",
            "Content-Type" to mimeType
        ).apply {
            if (contentLength != null && contentLength > 0L) {
                put("Content-Length", contentLength.toString())
            }
        }
    }

    internal fun guessMimeType(url: String): String {
        val clean = url.substringBefore("?").lowercase(Locale.US)
        return when {
            clean.endsWith(".mjs") || clean.endsWith(".js") || clean.endsWith("/+esm") -> "application/javascript"
            clean.endsWith(".wasm") -> "application/wasm"
            clean.endsWith(".json") -> "application/json"
            clean.endsWith(".onnx") || clean.endsWith(".onnx_data") -> "application/octet-stream"
            else -> "application/octet-stream"
        }
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private var remaining: Long
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0) return -1
            val b = delegate.read()
            if (b >= 0) remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val count = delegate.read(b, off, toRead)
            if (count > 0) remaining -= count
            return count
        }

        override fun close() {
            delegate.close()
        }
    }
}
