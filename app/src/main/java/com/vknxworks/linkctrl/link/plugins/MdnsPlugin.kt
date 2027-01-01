package com.vknxworks.linkctrl.link.plugins

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.vknxworks.linkctrl.link.LinkHub
import com.vknxworks.linkctrl.net.Packet

/**
 * mDNS as KDE Connect 24.08+ does it (_kdeconnect._udp), through Android's own service discovery: this phone is
 * published under its device ID with its TCP port while LinkCtrl runs, and devices are looked for while LinkCtrl
 * is open (finding them costs radio time, so not in the background), which helps on networks that drop broadcasts.
 */
class MdnsPlugin(private val hub: LinkHub) {
    // (Without the network permission, which some phones let people take away, Android throws here. The app starts
    // without mDNS then; that nothing can connect is said on the list of devices.)
    private val nsd: NsdManager? = runCatching { hub.context.getSystemService(NsdManager::class.java) }.getOrNull()
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null

    fun publish() {
        unpublish()
        val nsd = nsd ?: return
        val e = hub.engine ?: return
        if (!hub.settings.mdns || e.tcpPort == 0) return
        val info = NsdServiceInfo().apply {
            serviceName = e.deviceId
            serviceType = TYPE
            port = e.tcpPort
            setAttribute("id", e.deviceId)
            setAttribute("name", e.config.name)
            setAttribute("type", e.config.kind)
            setAttribute("protocol", Packet.PROTOCOL_VERSION.toString())
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.onSuccess { registration = l }
    }

    private fun unpublish() {
        registration?.let { runCatching { nsd?.unregisterService(it) } }
        registration = null
    }

    /** Looks for devices while LinkCtrl is on screen. */
    fun browse(on: Boolean) {
        if (!on || !hub.settings.mdns) {
            discovery?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
            discovery = null
            return
        }
        if (discovery != null) return
        val nsd = nsd ?: return
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                hub.main.post { if (discovery === this) discovery = null }
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) = resolve(serviceInfo)
        }
        runCatching { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onSuccess { discovery = l }
    }

    private fun resolve(found: NsdServiceInfo) {
        val nsd = nsd ?: return
        val e = hub.engine ?: return
        val id = found.serviceName
        if (id == e.deviceId || !Packet.validDeviceId(id) || e.connected(id)) return
        val cb = object : NsdManager.ServiceInfoCallback {
            override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
            override fun onServiceUpdated(info: NsdServiceInfo) {
                runCatching { nsd.unregisterServiceInfoCallback(this) }
                val addr = info.hostAddresses.firstOrNull { it is java.net.Inet4Address } ?: return
                val protocol = info.attributes["protocol"]?.toString(Charsets.UTF_8)?.toIntOrNull() ?: -1
                hub.engine?.discovered(addr, info.port, id, protocol)
            }
            override fun onServiceLost() {}
            override fun onServiceInfoCallbackUnregistered() {}
        }
        runCatching { nsd.registerServiceInfoCallback(found, hub.context.mainExecutor, cb) }
    }

    fun stop() {
        unpublish()
        browse(false)
    }

    private companion object {
        const val TYPE = "_kdeconnect._udp"
    }
}
