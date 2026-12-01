package app.borucast.sender

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.net.Inet4Address

data class DiscoveredReceiver(val name: String, val host: String, val port: Int) {
    val url: String get() = "http://$host:$port"
}

class ReceiverDiscovery(context: Context, private val onUpdate: (List<DiscoveredReceiver>) -> Unit) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private val found = linkedMapOf<String, DiscoveredReceiver>()
    private var listener: NsdManager.DiscoveryListener? = null

    fun start() {
        stop()
        acquireLock()
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("_borucast._tcp")) resolve(service)
            }
            override fun onServiceLost(service: NsdServiceInfo) {
                found.remove(service.serviceName)
                onUpdate(found.values.toList())
            }
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { stop(); startDelayed() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { stop() }
        }
        listener = l
        runCatching { nsdManager.discoverServices("_borucast._tcp.", NsdManager.PROTOCOL_DNS_SD, l) }
    }

    private fun startDelayed() {
        // best-effort retry; caller can also restart via UI
    }

    private fun resolve(service: NsdServiceInfo) {
        val rl = object : NsdManager.ResolveListener {
            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceResolved(info: NsdServiceInfo) {
                val host = info.host?.hostAddress ?: return
                if (info.host !is Inet4Address && !host.contains('.')) return
                found[info.serviceName] = DiscoveredReceiver(info.serviceName, host, info.port)
                onUpdate(found.values.toList())
            }
        }
        runCatching { nsdManager.resolveService(service, rl) }
    }

    private fun acquireLock() {
        if (multicastLock?.isHeld == true) return
        multicastLock = wifiManager?.createMulticastLock("borucast-discovery")?.apply {
            setReferenceCounted(true)
            runCatching { acquire() }
        }
    }

    fun stop() {
        listener?.let { runCatching { nsdManager.stopServiceDiscovery(it) } }
        listener = null
        multicastLock?.let { if (it.isHeld) runCatching { it.release() } }
        multicastLock = null
    }
}
