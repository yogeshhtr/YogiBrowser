package com.yogi.browser

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/**
 * The browser's own network: OkHttp with DNS-over-HTTPS to an open, ad-filtering resolver.
 * Used for filter-list downloads, SponsorBlock, user-script installs and the "DNS shield" check.
 * (Android WebView does its own lookups with the phone's DNS; see README.)
 */
object Net {
    class Resolver(val name: String, val doh: String, val boot: List<String>, val dot: String, val note: String)

    val resolvers = listOf(
        Resolver("AdGuard DNS", "https://dns.adguard-dns.com/dns-query", listOf("94.140.14.14", "94.140.15.15"), "dns.adguard-dns.com", "Blocks ads, trackers and phishing"),
        Resolver("Mullvad (ad block)", "https://adblock.dns.mullvad.net/dns-query", listOf("194.242.2.3"), "adblock.dns.mullvad.net", "Blocks ads and trackers, no logs"),
        Resolver("Quad9", "https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112"), "dns.quad9.net", "Blocks malware and phishing"),
        Resolver("Cloudflare 1.1.1.2", "https://security.cloudflare-dns.com/dns-query", listOf("1.1.1.2", "1.0.0.2"), "security.cloudflare-dns.com", "Blocks malware"),
        Resolver("Cloudflare 1.1.1.3", "https://family.cloudflare-dns.com/dns-query", listOf("1.1.1.3", "1.0.0.3"), "family.cloudflare-dns.com", "Blocks malware and adult sites")
    )

    val resolver: Resolver get() = resolvers[Store.int("dns", 0).coerceIn(0, resolvers.size - 1)]

    private val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor { ch ->
                // a generic client name: nothing personal goes out
                ch.proceed(ch.request().newBuilder().header("User-Agent", "YogiBrowser/1.0 (Android)").build())
            }
            .build()
    }

    @Volatile private var dohFor = ""
    @Volatile private var doh: DnsOverHttps? = null
    @Volatile private var client: OkHttpClient? = null

    private fun dns(): DnsOverHttps {
        val r = resolver
        val d = doh
        if (d != null && dohFor == r.doh) return d
        val boot = r.boot.map { InetAddress.getByName(it) }
        val quick = base.newBuilder().callTimeout(2500, TimeUnit.MILLISECONDS).build()
        val n = DnsOverHttps.Builder().client(quick).url(r.doh.toHttpUrl())
            .bootstrapDnsHosts(boot).includeIPv6(false).resolvePrivateAddresses(true).build()
        doh = n; dohFor = r.doh; client = null
        synchronized(cache) { cache.clear() }
        return n
    }

    /** OkHttp client whose lookups go through the chosen DoH resolver (falls back to system DNS if it fails). */
    fun http(): OkHttpClient {
        val c = client
        if (c != null && dohFor == resolver.doh) return c
        val d = dns()
        val fallback = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                try { d.lookup(hostname) } catch (e: UnknownHostException) {
                    if (e.message?.contains("NXDOMAIN") == true) throw e else Dns.SYSTEM.lookup(hostname)
                }
        }
        val n = base.newBuilder().dns(fallback).build()
        client = n
        return n
    }

    fun get(url: String): String {
        http().newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string() ?: ""
        }
    }

    // ---- DNS shield: ask the private resolver about each new host, block what it blocks ----
    private class Hit(val blocked: Boolean, val until: Long)
    private val cache = object : LinkedHashMap<String, Hit>(512, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Hit>?): Boolean = size > 3000
    }
    private val pending = ConcurrentHashMap<String, FutureTask<Boolean>>()

    private fun lookupBlocked(host: String): Boolean {
        var blocked: Boolean
        var ttl = 30 * 60_000L
        try {
            val ips = dns().lookup(host)
            // ad-filtering resolvers answer blocked names with 0.0.0.0 (or ::)
            blocked = ips.isNotEmpty() && ips.all { it.isAnyLocalAddress }
        } catch (e: UnknownHostException) {
            blocked = e.message?.contains("NXDOMAIN") == true
            if (!blocked) ttl = 60_000L
        } catch (_: Exception) {
            blocked = false; ttl = 60_000L
        }
        synchronized(cache) { cache[host] = Hit(blocked, System.currentTimeMillis() + ttl) }
        return blocked
    }

    /** True when the private DNS resolver refuses this host. Fails open after 1.5 s. */
    fun dnsBlocked(host: String): Boolean {
        if (host.isEmpty() || host == Home.HOST) return false
        synchronized(cache) {
            val h = cache[host]
            if (h != null && h.until > System.currentTimeMillis()) return h.blocked
        }
        var mine = false
        val task = pending.getOrPut(host) { mine = true; FutureTask { lookupBlocked(host) } }
        if (mine) task.run()
        return try { task.get(1500, TimeUnit.MILLISECONDS) } catch (_: Exception) { false } finally { if (task.isDone) pending.remove(host, task) }
    }

    fun clearDnsCache() { synchronized(cache) { cache.clear() } }
}
