package com.swiftprint.pro.engine.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.swiftprint.pro.domain.DiscoveredPrinter
import com.swiftprint.pro.domain.PrintProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class NsdPrinterDiscovery(private val context: Context) {

    private val serviceTypes = listOf(
        "_ipp._tcp.",
        "_ipps._tcp.",
        "_pdl-datastream._tcp."
    )

    fun discoverPrinters(): Flow<List<DiscoveredPrinter>> = callbackFlow {
        val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsdManager == null) {
            trySend(emptyList())
            close()
            return@callbackFlow
        }

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val multicastLock = try {
            wifiManager?.createMulticastLock("swiftprint_nsd_lock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
            null
        }

        val discoveredMap = ConcurrentHashMap<String, DiscoveredPrinter>()
        val resolveBusy = AtomicBoolean(false)
        val pendingQueue = java.util.concurrent.ConcurrentLinkedQueue<NsdServiceInfo>()

        fun processNextResolve() {
            val next = pendingQueue.poll() ?: return
            if (!resolveBusy.compareAndSet(false, true)) {
                pendingQueue.offer(next)
                return
            }
            @Suppress("DEPRECATION")
            try {
                nsdManager.resolveService(
                    next,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            resolveBusy.set(false)
                            processNextResolve()
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            resolveBusy.set(false)
                            @Suppress("DEPRECATION")
                            val host = serviceInfo.host
                            val ip = host?.hostAddress
                            if (!ip.isNullOrBlank() && (host is Inet4Address || !ip.contains(":"))) {
                                val rpBytes = serviceInfo.attributes["rp"]
                                val rawRp = rpBytes?.let { String(it, Charsets.UTF_8) } ?: "ipp/print"
                                val cleanPath = if (rawRp.startsWith("/")) rawRp else "/$rawRp"
                                val svcType = serviceInfo.serviceType ?: "_ipp._tcp."
                                val protocol = if (svcType.contains("pdl-datastream")) {
                                    PrintProtocol.RAW_9100
                                } else {
                                    PrintProtocol.AUTO_NEGOTIATE
                                }
                                val port = if (serviceInfo.port > 0) serviceInfo.port else {
                                    if (protocol == PrintProtocol.RAW_9100) 9100 else 631
                                }
                                val key = "$ip:$port"
                                discoveredMap[key] = DiscoveredPrinter(
                                    name = serviceInfo.serviceName.ifBlank { "Network Printer ($ip)" },
                                    hostAddress = ip,
                                    port = port,
                                    serviceType = svcType,
                                    ippPath = cleanPath,
                                    protocol = protocol
                                )
                                trySend(discoveredMap.values.sortedBy { it.name })
                            }
                            processNextResolve()
                        }
                    }
                )
            } catch (_: Exception) {
                resolveBusy.set(false)
                processNextResolve()
            }
        }

        val listeners = mutableListOf<NsdManager.DiscoveryListener>()
        serviceTypes.forEach { svcType ->
            val listener = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}

                override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                    pendingQueue.offer(serviceInfo)
                    processNextResolve()
                }

                override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                    val toRemove = discoveredMap.entries
                        .filter { it.value.name == serviceInfo.serviceName }
                        .map { it.key }
                    toRemove.forEach { discoveredMap.remove(it) }
                    trySend(discoveredMap.values.sortedBy { it.name })
                }
            }
            try {
                nsdManager.discoverServices(svcType, NsdManager.PROTOCOL_DNS_SD, listener)
                listeners.add(listener)
            } catch (_: Exception) {
            }
        }

        awaitClose {
            listeners.forEach { listener ->
                try {
                    nsdManager.stopServiceDiscovery(listener)
                } catch (_: Exception) {
                }
            }
            try {
                if (multicastLock?.isHeld == true) {
                    multicastLock.release()
                }
            } catch (_: Exception) {
            }
        }
    }
}

data class TcpProbeResult(
    val reachable: Boolean,
    val pingMs: Long,
    val openPort: Int
)

object StaticIpValidator {
    private val IPV4_REGEX = Regex(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$"
    )
    private val HOSTNAME_REGEX = Regex("^[a-zA-Z0-9]([a-zA-Z0-9\\-.]{0,251}[a-zA-Z0-9])?$")

    fun isValidHostOrIp(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return false
        return IPV4_REGEX.matches(trimmed) || HOSTNAME_REGEX.matches(trimmed)
    }

    suspend fun probeTcp(host: String, port: Int, timeoutMs: Int = 2500): TcpProbeResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host.trim(), port), timeoutMs)
                }
                TcpProbeResult(
                    reachable = true,
                    pingMs = (System.currentTimeMillis() - start).coerceAtLeast(1L),
                    openPort = port
                )
            } catch (_: Exception) {
                TcpProbeResult(reachable = false, pingMs = -1L, openPort = port)
            }
        }

    suspend fun probeBestPrinterPort(host: String, preferredPort: Int = 631): TcpProbeResult {
        val primary = probeTcp(host, preferredPort)
        if (primary.reachable) return primary
        val fallbackPort = if (preferredPort == 631) 9100 else 631
        val secondary = probeTcp(host, fallbackPort)
        return if (secondary.reachable) secondary else primary
    }
}
