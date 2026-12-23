package com.videoshell.app.core.tv

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 极简局域网手机传源 HTTP 服务（Android TV / 手机同 WiFi 传网址，免遥控器打字）
 */
class LanPushServer(
    val port: Int = 9899,
    private val onUrlReceived: (String) -> Unit
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun isRunning(): Boolean = running.get()

    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        return runCatching {
            val ss = ServerSocket(port)
            serverSocket = ss
            pool.execute {
                while (running.get() && !ss.isClosed) {
                    runCatching {
                        val client = ss.accept()
                        pool.execute { handleClient(client) }
                    }
                }
            }
            true
        }.getOrElse {
            running.set(false)
            false
        }
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            s.soTimeout = 5000
            val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            val method = parts.getOrNull(0).orEmpty()
            val path = parts.getOrNull(1).orEmpty()

            var contentLength = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isBlank()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                }
            }

            if (method.equals("POST", true) && path.startsWith("/push")) {
                val len = contentLength.coerceIn(0, 4096)
                val buf = CharArray(len)
                var totalRead = 0
                while (totalRead < len) {
                    val n = reader.read(buf, totalRead, len - totalRead)
                    if (n <= 0) break
                    totalRead += n
                }
                val body = String(buf, 0, totalRead)
                val rawUrl = body.split("&")
                    .firstOrNull { it.startsWith("url=") }
                    ?.substringAfter("url=")
                    ?.let { URLDecoder.decode(it, "UTF-8") }
                    ?.trim()
                    .orEmpty()

                if (rawUrl.isNotBlank()) {
                    onUrlReceived(rawUrl)
                    sendHtml(s, buildPage("已推送至 AI 影壳：${htmlEscape(rawUrl)}（正在自动解析接入）"))
                } else {
                    sendHtml(s, buildPage("请输入有效的视频网站网址"))
                }
            } else {
                sendHtml(s, buildPage(null))
            }
        }
    }

    private fun sendHtml(socket: Socket, html: String) {
        val bytes = html.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(header.toByteArray(Charsets.UTF_8))
            write(bytes)
            flush()
        }
    }

    private fun htmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun buildPage(tip: String?): String {
        val tipHtml = if (!tip.isNullOrBlank()) "<div class='tip'>$tip</div>" else ""
        return """
            <!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>AI 影壳 · 局域网传网址</title>
            <style>
            body{background:#090D16;color:#F3F6FC;font-family:sans-serif;padding:24px;max-width:520px;margin:0 auto;}
            .card{background:#141B29;border-radius:16px;padding:20px;border:1px solid #26324B;}
            input{width:100%;box-sizing:border-box;padding:14px;border-radius:10px;border:1px solid #334155;background:#090D16;color:#fff;font-size:16px;margin:12px 0;}
            button{width:100%;padding:14px;border-radius:10px;border:none;background:#5B8CFF;color:#fff;font-size:16px;font-weight:bold;}
            .tip{background:#134E4A;color:#5EEAD4;padding:12px;border-radius:10px;margin-bottom:14px;font-size:14px;}
            </style></head><body>
            <div class="card">
              <h2>AI 影壳 · 手机传源助手</h2>
              <p style="color:#94A3B8;font-size:14px;">粘贴任意视频网站网址，推送后电视/本机将自动调用 AI 分析并生成海报墙。</p>
              $tipHtml
              <form method="POST" action="/push">
                <input name="url" placeholder="例如 https://247kan.com/" required />
                <button type="submit">推送网址并 AI 接入</button>
              </form>
            </div></body></html>
        """.trimIndent()
    }

    companion object {
        fun getLocalIpAddress(): String {
            return runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .asSequence()
                    .filter { it.isUp && !it.isLoopback }
                    .flatMap { it.inetAddresses.toList().asSequence() }
                    .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress
                    ?: "127.0.0.1"
            }.getOrDefault("127.0.0.1")
        }
    }
}
