package com.daex.android.framework.desk

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** One DAEX Desk Portal advertised on the local Wi-Fi network via mDNS (`_daex-portal._tcp.`). */
data class DiscoveredDesk(
    val serviceName: String,
    val displayName: String,
    val address: String
)

/**
 * Discovers DAEX Desk Portals on the local Wi-Fi via Android's [NsdManager]. Each Portal publishes
 * its Tailscale MagicDNS name in the mDNS TXT record (`host`), so tapping a discovered desktop
 * saves its MagicDNS address and keeps working remotely over Tailscale after leaving Wi-Fi.
 */
class DeskDiscovery(context: Context) {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val executor = Executors.newSingleThreadExecutor()
    private val found = ConcurrentHashMap<String, DiscoveredDesk>()
    private val infoCallbacks = ConcurrentHashMap<String, Any>()
    private val _desks = MutableStateFlow<List<DiscoveredDesk>>(emptyList())
    val desks: StateFlow<List<DiscoveredDesk>> = _desks.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    fun start() {
        val manager = nsd ?: return
        if (listener != null) return
        acquireMulticastLock()
        val discoveryListener = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS discovery start failed ($errorCode)")
                stop()
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(TAG, "mDNS discovery stop failed ($errorCode)")
            }

            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType.contains(SERVICE_KEY)) {
                    resolve(manager, serviceInfo)
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                found.remove(serviceInfo.serviceName)
                publish()
            }
        }
        listener = discoveryListener
        runCatching {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
        }.onFailure {
            Log.w(TAG, "Failed to start mDNS discovery", it)
            listener = null
            releaseMulticastLock()
        }
    }

    fun stop() {
        val manager = nsd
        if (manager != null) {
            listener?.let { active ->
                runCatching { manager.stopServiceDiscovery(active) }.getOrElse {}
            }
        }
        listener = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && manager != null) {
            infoCallbacks.values.forEach { cb ->
                runCatching { manager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback) }.getOrElse {}
            }
        }
        infoCallbacks.clear()
        releaseMulticastLock()
    }

    private fun resolve(manager: NsdManager, info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val key = info.serviceName
            if (infoCallbacks.containsKey(key)) return
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    infoCallbacks.remove(key)
                }

                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    record(serviceInfo)
                }

                override fun onServiceLost() {
                    found.remove(key)
                    publish()
                }

                override fun onServiceInfoCallbackUnregistered() {
                    infoCallbacks.remove(key)
                }
            }
            infoCallbacks[key] = callback
            runCatching { manager.registerServiceInfoCallback(info, executor, callback) }
                .onFailure { infoCallbacks.remove(key) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.resolveService(
                    info,
                    object : NsdManager.ResolveListener {
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            record(serviceInfo)
                        }
                    }
                )
            }.getOrElse {}
        }
    }

    private fun record(info: NsdServiceInfo) {
        val attrs = info.attributes
        val host = attrs.txt("host") ?: attrs.txt("magic_dns")
        val parsed = host?.let(DeskAddress::parse)?.takeIf { it.isTailnetName } ?: return
        val port = attrs.txt("port")?.toIntOrNull() ?: info.port.takeIf { it > 0 } ?: DeskProtocol.PORT
        val address = if (port == DeskProtocol.PORT) parsed.host else "${parsed.host}:$port"
        val display = attrs.txt("name")?.ifBlank { null } ?: parsed.host.substringBefore('.')
        found[info.serviceName] = DiscoveredDesk(
            serviceName = info.serviceName,
            displayName = display,
            address = address
        )
        publish()
    }

    private fun publish() {
        _desks.value = found.values.distinctBy { it.address.lowercase() }.sortedBy { it.displayName.lowercase() }
    }

    private fun acquireMulticastLock() {
        runCatching {
            val lock = wifi?.createMulticastLock("daex_portal_mdns")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            multicastLock = lock
        }.getOrElse {}
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) multicastLock?.release()
        }.getOrElse {}
        multicastLock = null
    }

    private fun Map<String, ByteArray?>.txt(key: String): String? =
        this[key]?.toString(StandardCharsets.UTF_8)?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        const val SERVICE_TYPE = "_daex-portal._tcp."
        private const val SERVICE_KEY = "_daex-portal._tcp"
        private const val TAG = "DeskDiscovery"
    }
}
