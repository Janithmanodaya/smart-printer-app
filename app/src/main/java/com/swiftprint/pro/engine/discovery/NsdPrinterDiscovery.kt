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
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

class NsdPrinterDiscovery(private val context: Context) {

    // Prioritize IPP & IPPS first; _pdl-datastream is only a fallback if IPP is absent.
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

        // Key by IP address so IPP (631) / IPPS (443/631) ALWAYS takes priority over RAW 9100!
        val discoveredByIp = ConcurrentHashMap<String, DiscoveredPrinter>()
        val resolveBusy = AtomicBoolean(false)
        val pendingQueue = ConcurrentLinkedQueue<NsdServiceInfo>()

        fun servicePriority(svcType: String): Int = when {
            svcType.contains("_ipp._tcp") -> 3
            svcType.contains("_ipps._tcp") -> 2
            else -> 1
        }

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
                                val svcType = serviceInfo.serviceType ?: "_ipp._tcp."
                                val isRawDatastream = svcType.contains("pdl-datastream", ignoreCase = true)
                                val rpBytes = serviceInfo.attributes["rp"]
                                val rawRp = rpBytes?.let { String(it, Charsets.UTF_8) }?.trim()
                                    ?.takeIf { it.isNotEmpty() } ?: "ipp/print"
                                val cleanPath = if (rawRp.startsWith("/")) rawRp else "/$rawRp"

                                // Even if only _pdl-datastream resolves first, default to AUTO_NEGOTIATE on port 631
                                // so we NEVER accidentally send IPP HTTP packets to port 9100!
                                val port = when {
                                    isRawDatastream -> 631
                                    serviceInfo.port in 1..65535 && serviceInfo.port !in 9100..9109 -> serviceInfo.port
                                    svcType.contains("_ipps._tcp") -> 443
                                    else -> 631
                                }

                                val candidate = DiscoveredPrinter(
                                    name = serviceInfo.serviceName.ifBlank { "Network Printer ($ip)" },
                                    hostAddress = ip,
                                    port = port,
                                    serviceType = svcType,
                                    ippPath = cleanPath,
                                    protocol = PrintProtocol.AUTO_NEGOTIATE
                                )

                                val existing = discoveredByIp[ip]
                                if (existing == null || servicePriority(svcType) >= servicePriority(existing.serviceType)) {
                                    discoveredByIp[ip] = candidate
                                    trySend(discoveredByIp.values.sortedBy { it.name })
                                }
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
                    // Keep resolved IP entries stable while scanning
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

    /**
     * Probes safe IPP/HTTP ports ONLY (never silently swaps to Port 9100 which prints raw bytes!).
     */
    suspend fun probeSafeIppPort(host: String, preferredPort: Int = 631): TcpProbeResult {
        val safePorts = listOf(preferredPort, 631, 443, 80)
            .filter { it in 1..65535 && it !in 9100..9109 }
            .distinct()
        for (p in safePorts) {
            val res = probeTcp(host, p)
            if (res.reachable) return res
        }
        return TcpProbeResult(reachable = false, pingMs = -1L, openPort = 631)
    }
}
