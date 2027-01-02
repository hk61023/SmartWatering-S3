package com.smartwatering.v4.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.smartwatering.v4.model.DiscoveredDevice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 局域网 WaterS3 ESP32 自动发现器：
 * 1. 优先探测常用/历史地址（watering.local、192.168.31.188 等）；
 * 2. 并行监听 Android NSD (_http._tcp.) mDNS 广播；
 * 3. 对本机所在 /24 网段做限流并发探测。
 */
object LanDiscoveryScanner {

    private const val SERVICE_TYPE = "_http._tcp."
    private const val MAX_CONCURRENCY = 28

    suspend fun discoverDevices(
        context: Context,
        client: DeviceClient,
        priorityUrls: List<String>,
        onFound: (DiscoveredDevice) -> Unit,
        onProgress: (done: Int, total: Int) -> Unit
    ) = withContext(Dispatchers.IO) {
        val foundMap = ConcurrentHashMap<String, DiscoveredDevice>()
        val seenHosts = ConcurrentHashMap.newKeySet<String>()

        fun emitUnique(dev: DiscoveredDevice) {
            val prev = foundMap.putIfAbsent(dev.deviceId, dev)
            if (prev == null) {
                onFound(dev)
            }
        }

        val localIpv4 = findLocalLanIpv4()
        val subnetTargets = if (localIpv4 != null) {
            val prefix = localIpv4.substringBeforeLast(".")
            (1..254)
                .map { "$prefix.$it" }
                .filter { it != localIpv4 }
                .map { "http://$it" }
        } else {
            emptyList()
        }

        val normalizedPriority = priorityUrls
            .map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() }
            .distinct()

        val totalSteps = normalizedPriority.size + subnetTargets.size
        val doneCounter = AtomicInteger(0)
        onProgress(0, totalSteps.coerceAtLeast(1))

        val nsdManager = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
        var discoveryListener: NsdManager.DiscoveryListener? = null

        try {
            coroutineScope {
                // 第 1 路：启动 NSD mDNS 监听
                if (nsdManager != null) {
                    val listener = object : NsdManager.DiscoveryListener {
                        override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                        override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) = Unit
                        override fun onDiscoveryStarted(serviceType: String?) = Unit
                        override fun onDiscoveryStopped(serviceType: String?) = Unit
                        override fun onServiceLost(serviceInfo: NsdServiceInfo?) = Unit
                        override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
                            val info = serviceInfo ?: return
                            val name = info.serviceName.orEmpty().lowercase()
                            if (!name.contains("watering") && !name.contains("esp") && !name.contains("ws3")) {
                                return
                            }
                            runCatching {
                                nsdManager.resolveService(
                                    info,
                                    object : NsdManager.ResolveListener {
                                        override fun onResolveFailed(si: NsdServiceInfo?, errCode: Int) = Unit
                                        override fun onServiceResolved(resolved: NsdServiceInfo?) {
                                            val hostAddr = resolved?.host?.hostAddress ?: return
                                            val port = resolved.port
                                            val url = if (port == 80 || port <= 0) "http://$hostAddr" else "http://$hostAddr:$port"
                                            if (seenHosts.add(url)) {
                                                launch {
                                                    val res = client.probeDevice(url, discoveredBy = "mDNS 发现")
                                                    if (res.ok && res.data != null) emitUnique(res.data)
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                    discoveryListener = listener
                    runCatching {
                        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
                    }
                }

                // 第 2 路：优先探测常用地址
                normalizedPriority.forEach { url ->
                    if (seenHosts.add(url)) {
                        val res = client.probeDevice(url, discoveredBy = "常用地址")
                        if (res.ok && res.data != null) emitUnique(res.data)
                    }
                    onProgress(doneCounter.incrementAndGet(), totalSteps.coerceAtLeast(1))
                }

                // 第 3 路：限流并发扫描当前 /24 网段
                val semaphore = Semaphore(MAX_CONCURRENCY)
                val jobs = subnetTargets.map { url ->
                    launch {
                        semaphore.withPermit {
                            if (seenHosts.add(url)) {
                                val res = client.probeDevice(url, discoveredBy = "局域网扫描")
                                if (res.ok && res.data != null) emitUnique(res.data)
                            }
                            onProgress(doneCounter.incrementAndGet(), totalSteps.coerceAtLeast(1))
                        }
                    }
                }
                jobs.forEach { it.join() }
            }
        } finally {
            discoveryListener?.let { listener ->
                runCatching { nsdManager?.stopServiceDiscovery(listener) }
            }
        }
    }

    private fun findLocalLanIpv4(): String? = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
        while (interfaces.hasMoreElements()) {
            val nif = interfaces.nextElement()
            if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
            val addrs = nif.inetAddresses
            while (addrs.hasMoreElements()) {
                val addr = addrs.nextElement()
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    return@runCatching addr.hostAddress
                }
            }
        }
        null
    }.getOrNull()
}
