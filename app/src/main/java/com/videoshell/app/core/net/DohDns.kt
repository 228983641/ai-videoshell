package com.videoshell.app.core.net

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 轻量级 DoH（DNS over HTTPS，基于 AliDNS JSON API）防运营商 DNS 劫持/污染，
 * 解析失败或关闭时毫秒级回退系统 DNS。
 */
class DohDns(
    private val isEnabled: () -> Boolean
) : Dns {

    private val bootstrapClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, Pair<Long, List<InetAddress>>>()

    override fun lookup(hostname: String): List<InetAddress> {
        if (hostname.matches(IP_RE) || hostname == "localhost") {
            return Dns.SYSTEM.lookup(hostname)
        }
        val now = System.currentTimeMillis()
        // P1 全局内存级 5 分钟 TTL DNS 缓存（不论 DoH 开闭，均省掉系统 netd/Binder IPC 查询开销）
        cache[hostname]?.takeIf { it.first > now }?.let { return it.second }

        if (!isEnabled() || hostname == "dns.alidns.com") {
            val sys = Dns.SYSTEM.lookup(hostname)
            if (sys.isNotEmpty()) {
                cache[hostname] = (now + 5 * 60_000L) to sys
            }
            return sys
        }

        val resolved = runCatching {
            val enc = URLEncoder.encode(hostname, "UTF-8")
            val req = Request.Builder()
                .url("https://dns.alidns.com/resolve?name=$enc&type=A")
                .header("Accept", "application/dns-json")
                .build()
            bootstrapClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string().orEmpty()
                val arr = JSONObject(body).optJSONArray("Answer") ?: return@use emptyList()
                val list = mutableListOf<InetAddress>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    if (obj.optInt("type") == 1) {
                        val ip = obj.optString("data")
                        if (ip.matches(IP_RE)) {
                            list.add(InetAddress.getByName(ip))
                        }
                    }
                }
                list
            }
        }.getOrDefault(emptyList())

        return if (resolved.isNotEmpty()) {
            cache[hostname] = (now + 5 * 60_000L) to resolved
            resolved
        } else {
            Dns.SYSTEM.lookup(hostname)
        }
    }

    companion object {
        private val IP_RE = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")
    }
}
