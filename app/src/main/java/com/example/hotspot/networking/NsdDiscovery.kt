package com.example.hotspot.networking

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.Executor

/** Publishes and discovers Hotspot peers on the same local Wi-Fi network. */
class NsdDiscovery(context: Context, private val executor: Executor) : AutoCloseable {
    private val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val serviceType = "_hotspotchat._tcp."
    private var registration: NsdManager.RegistrationListener? = null
    private var discovery: NsdManager.DiscoveryListener? = null

    fun publish(username: String, port: Int, deviceId: String) {
        stopPublishing()
        val info = NsdServiceInfo().apply { serviceName = "Hotspot-${username.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24)}-${deviceId.take(12)}"; setServiceType(this@NsdDiscovery.serviceType); setPort(port) }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registration = listener
        manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun discover(onPeer: (name: String, host: String, port: Int) -> Unit, onError: (Int) -> Unit = {}) {
        stopDiscovery()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                if (!service.serviceType.contains("_hotspotchat._tcp")) return
                manager.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = onError(errorCode)
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        executor.execute { onPeer(info.serviceName, host, info.port) }
                    }
                })
            }
            override fun onServiceLost(service: NsdServiceInfo) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { onError(errorCode); stopDiscovery() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) { onError(errorCode); stopDiscovery() }
        }
        discovery = listener
        manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
    }

    fun stopPublishing() { registration?.let { runCatching { manager.unregisterService(it) } }; registration = null }
    fun stopDiscovery() { discovery?.let { runCatching { manager.stopServiceDiscovery(it) } }; discovery = null }
    override fun close() { stopDiscovery(); stopPublishing(); (executor as? java.util.concurrent.ExecutorService)?.shutdownNow() }
}
