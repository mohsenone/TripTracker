package com.peaks.tracker.data.lan

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.SecureRandom
import java.util.Locale

/**
 * Minimal HTTP file server for same-Wi‑Fi sharing.
 *
 * Auth: ephemeral 6-digit PIN required on every request via
 * `?pin=XXXXXX` or header `X-Peaks-Pin`. Generated on each [start].
 */
class FileShareServer(
    private val context: Context,
    private val scope: CoroutineScope
) {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _status = MutableStateFlow("Off")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _pin = MutableStateFlow<String?>(null)
    val pin: StateFlow<String?> = _pin.asStateFlow()

    private val _files = MutableStateFlow<List<File>>(emptyList())
    val files: StateFlow<List<File>> = _files.asStateFlow()

    val shareDir: File by lazy {
        File(context.getExternalFilesDir(null), "lan_share").also { it.mkdirs() }
    }

    private var serverJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var activePin: String = ""

    fun refreshFileList() {
        _files.value = shareDir.listFiles()
            ?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun start() {
        if (_running.value) return
        refreshFileList()
        activePin = generatePin()
        _pin.value = activePin
        _running.value = true
        val ip = LanUtils.localIpv4(context) ?: "0.0.0.0"
        _status.value = "PIN $activePin · http://$ip:${LanUtils.FILE_SHARE_PORT}/"
        serverJob = scope.launch(Dispatchers.IO) {
            try {
                val ss = ServerSocket(LanUtils.FILE_SHARE_PORT)
                serverSocket = ss
                while (isActive && _running.value) {
                    try {
                        val client = ss.accept()
                        launch(Dispatchers.IO) { handleClient(client) }
                    } catch (_: Exception) {
                        if (!_running.value) break
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "server failed", e)
                _status.value = "Error: ${e.message}"
                _running.value = false
                _pin.value = null
            } finally {
                try {
                    serverSocket?.close()
                } catch (_: Exception) {
                }
                serverSocket = null
            }
        }
    }

    fun stop() {
        _running.value = false
        activePin = ""
        _pin.value = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        serverJob?.cancel()
        _status.value = "Off"
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 30_000
            val input = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val first = input.readLine() ?: return
            val headers = mutableMapOf<String, String>()
            while (true) {
                val line = input.readLine() ?: break
                if (line.isEmpty()) break
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val k = line.substring(0, idx).trim().lowercase(Locale.US)
                    val v = line.substring(idx + 1).trim()
                    headers[k] = v
                }
            }
            val parts = first.split(" ")
            if (parts.size < 2 || parts[0] != "GET") {
                writeResponse(socket, 405, "text/plain; charset=utf-8", "Method Not Allowed")
                return
            }
            val rawTarget = parts[1]
            val pathOnly = URLDecoder.decode(rawTarget.substringBefore("?"), "UTF-8")
            val query = rawTarget.substringAfter("?", missingDelimiterValue = "")
            val queryPin = parseQueryParam(query, "pin")
            val headerPin = headers["x-peaks-pin"]
            val provided = (queryPin ?: headerPin)?.trim().orEmpty()
            if (provided.isEmpty() || provided != activePin) {
                writeResponse(socket, 401, "text/plain; charset=utf-8", "Unauthorized — PIN required")
                return
            }
            when {
                pathOnly == "/" || pathOnly.isEmpty() -> {
                    refreshFileList()
                    writeResponse(socket, 200, "text/html; charset=utf-8", buildIndexHtml())
                }
                pathOnly.startsWith("/file/") -> {
                    val name = pathOnly.removePrefix("/file/")
                    if (name.contains("..") || name.contains('/') || name.contains('\\')) {
                        writeResponse(socket, 400, "text/plain; charset=utf-8", "Bad path")
                        return
                    }
                    val file = File(shareDir, name)
                    if (!isSafeShareFile(file)) {
                        writeResponse(socket, 404, "text/plain; charset=utf-8", "Not Found")
                    } else {
                        writeFile(socket, file)
                    }
                }
                else -> writeResponse(socket, 404, "text/plain; charset=utf-8", "Not Found")
            }
        } catch (e: Exception) {
            Log.w(TAG, "client error: ${e.message}")
        } finally {
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun isSafeShareFile(file: File): Boolean {
        if (!file.exists() || !file.isFile) return false
        val root = shareDir.canonicalFile
        val target = file.canonicalFile
        val rootPath = root.path
        val targetPath = target.path
        return targetPath == rootPath ||
            targetPath.startsWith(rootPath + File.separator)
    }

    private fun buildIndexHtml(): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html><html dir=rtl lang=fa><head><meta charset=utf-8>")
        sb.append("<meta name=viewport content=\"width=device-width,initial-scale=1\">")
        sb.append("<title>PeaksTracker Share</title>")
        sb.append("<style>body{font-family:sans-serif;padding:16px;background:#111;color:#eee}")
        sb.append("a{color:#80cbc4;display:block;padding:10px;margin:6px 0;background:#222;border-radius:8px;text-decoration:none}")
        sb.append("h1{font-size:1.2rem}</style></head><body>")
        sb.append("<h1>PeaksTracker file share</h1>")
        sb.append("<p>PIN-protected · same Wi‑Fi</p>")
        val list = shareDir.listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()
        if (list.isEmpty()) {
            sb.append("<p>No files — add files from the app.</p>")
        } else {
            for (f in list) {
                val enc = URLEncoder.encode(f.name, "UTF-8")
                val sizeKb = f.length() / 1024
                sb.append(
                    "<a href=\"/file/$enc?pin=${URLEncoder.encode(activePin, "UTF-8")}\">" +
                        "${escape(f.name)} · ${sizeKb} KB</a>"
                )
            }
        }
        sb.append("</body></html>")
        return sb.toString()
    }

    private fun escape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun sanitizeFilenameHeader(name: String): String =
        name.replace(Regex("""[\r\n\"\\]"""), "_").take(120)

    private fun writeResponse(socket: Socket, code: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val out = BufferedOutputStream(socket.getOutputStream())
        val reason = when (code) {
            200 -> "OK"
            401 -> "Unauthorized"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            else -> "Error"
        }
        val header = "HTTP/1.1 $code $reason\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        out.write(bytes)
        out.flush()
    }

    private fun writeFile(socket: Socket, file: File) {
        val out = BufferedOutputStream(socket.getOutputStream())
        val safeName = sanitizeFilenameHeader(file.name)
        val header = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: application/octet-stream\r\n" +
            "Content-Length: ${file.length()}\r\n" +
            "Content-Disposition: attachment; filename=\"$safeName\"\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.US_ASCII))
        FileInputStream(file).use { fis ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
        }
        out.flush()
    }

    companion object {
        private const val TAG = "FileShareServer"
        private val secureRandom = SecureRandom()

        fun generatePin(): String {
            val n = secureRandom.nextInt(1_000_000)
            return String.format(Locale.US, "%06d", n)
        }

        private fun parseQueryParam(query: String, key: String): String? {
            if (query.isBlank()) return null
            return query.split("&").asSequence()
                .map { it.split("=", limit = 2) }
                .firstOrNull { it.size == 2 && it[0] == key }
                ?.get(1)
                ?.let { URLDecoder.decode(it, "UTF-8") }
        }

        /**
         * Raw TCP HTTP GET — bypasses Android cleartext NetworkSecurityConfig
         * (which cannot allowlist private IP ranges). Always sends PIN.
         */
        private fun httpGet(
            host: String,
            port: Int,
            path: String,
            pin: String,
            connectTimeoutMs: Int = 5_000,
            readTimeoutMs: Int = 30_000
        ): Pair<Int, ByteArray> {
            Socket().use { socket ->
                socket.soTimeout = readTimeoutMs
                socket.connect(java.net.InetSocketAddress(host, port), connectTimeoutMs)
                val out = BufferedOutputStream(socket.getOutputStream())
                val sep = if (path.contains("?")) "&" else "?"
                val fullPath = if (path.contains("pin=")) path else "$path${sep}pin=${URLEncoder.encode(pin, "UTF-8")}"
                val req = "GET $fullPath HTTP/1.1\r\n" +
                    "Host: $host:$port\r\n" +
                    "X-Peaks-Pin: $pin\r\n" +
                    "Connection: close\r\n\r\n"
                out.write(req.toByteArray(Charsets.US_ASCII))
                out.flush()
                val input = BufferedInputStream(socket.getInputStream())
                val headerBytes = ByteArrayOutputStream()
                var prev = -1
                while (true) {
                    val b = input.read()
                    if (b < 0) break
                    headerBytes.write(b)
                    if (prev == '\r'.code && b == '\n'.code) {
                        val soFar = headerBytes.toByteArray()
                        if (soFar.size >= 4 &&
                            soFar[soFar.size - 4] == '\r'.code.toByte() &&
                            soFar[soFar.size - 3] == '\n'.code.toByte() &&
                            soFar[soFar.size - 2] == '\r'.code.toByte() &&
                            soFar[soFar.size - 1] == '\n'.code.toByte()
                        ) {
                            break
                        }
                    }
                    prev = b
                }
                val headerText = headerBytes.toString(Charsets.ISO_8859_1)
                val statusLine = headerText.lineSequence().firstOrNull().orEmpty()
                val code = statusLine.split(" ").getOrNull(1)?.toIntOrNull() ?: 0
                val body = input.readBytes()
                return code to body
            }
        }

        private fun parseHttpUrl(url: String): Triple<String, Int, String>? {
            return try {
                val u = URL(url)
                Triple(u.host, if (u.port > 0) u.port else LanUtils.FILE_SHARE_PORT, u.file.ifBlank { "/" })
            } catch (_: Exception) {
                null
            }
        }

        suspend fun listRemote(
            ip: String,
            pin: String,
            port: Int = LanUtils.FILE_SHARE_PORT
        ): List<RemoteFile> =
            withContext(Dispatchers.IO) {
                try {
                    if (pin.isBlank()) return@withContext emptyList()
                    val (code, body) = httpGet(ip, port, "/", pin)
                    if (code !in 200..299) return@withContext emptyList()
                    val html = body.toString(Charset.forName("UTF-8"))
                    val regex = Regex("""href="/file/([^"?]+)""")
                    regex.findAll(html).map { m ->
                        val enc = m.groupValues[1]
                        val name = URLDecoder.decode(enc, "UTF-8")
                        RemoteFile(
                            name = name,
                            url = "http://$ip:$port/file/$enc?pin=${URLEncoder.encode(pin, "UTF-8")}"
                        )
                    }.toList()
                } catch (e: Exception) {
                    Log.w(TAG, "listRemote: ${e.message}")
                    emptyList()
                }
            }

        suspend fun downloadTo(
            url: String,
            destDir: File,
            pin: String = "",
            onProgress: (Long) -> Unit = {}
        ): File? = withContext(Dispatchers.IO) {
            try {
                destDir.mkdirs()
                val parsed = parseHttpUrl(url) ?: return@withContext null
                val (host, port, path) = parsed
                val effectivePin = pin.ifBlank {
                    parseQueryParam(path.substringAfter("?", ""), "pin").orEmpty()
                }
                if (effectivePin.isBlank()) return@withContext null
                val pathOnly = path.substringBefore("?")
                val (code, body) = httpGet(
                    host, port, pathOnly, effectivePin,
                    connectTimeoutMs = 8_000, readTimeoutMs = 120_000
                )
                if (code !in 200..299) return@withContext null
                val name = pathOnly.substringAfterLast('/').let {
                    URLDecoder.decode(it, "UTF-8")
                }.ifBlank { "download.bin" }
                val safe = name.replace(Regex("""[\\/:*?"<>|]"""), "_")
                val dest = File(destDir, safe)
                dest.outputStream().use { output ->
                    output.write(body)
                    onProgress(body.size.toLong())
                }
                dest
            } catch (e: Exception) {
                Log.e(TAG, "download failed", e)
                null
            }
        }
    }
}

data class RemoteFile(val name: String, val url: String)
