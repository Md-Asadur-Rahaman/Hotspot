package com.example.hotspot.networking

import android.content.Context
import android.net.wifi.WifiManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException

/**
 * Publishes and discovers Hotspot peers on the current local Wi-Fi network.
 *
 * A short-lived MulticastLock is held only while NSD discovery is active. This is
 * important on Android versions that require apps to explicitly enable multicast
 * reception for mDNS. The lock is always released when discovery stops or fails.
 */
class NsdDiscovery(
    context: Context,
    private val callbackExecutor: Executor
) : AutoCloseable {

    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

    private val serviceType = "_hotspotchat._tcp."
    private val stateLock = Any()

    @Volatile
    private var registration: NsdManager.RegistrationListener? = null

    @Volatile
    private var discovery: NsdManager.DiscoveryListener? = null

    private var multicastLock: WifiManager.MulticastLock? = null
    @Volatile
    private var closed = false

    fun publish(
        username: String,
        port: Int,
        deviceId: String,
        onError: (Int) -> Unit = {}
    ) {
        check(!closed) { "NSD discovery has been closed" }
        require(port in 1..65535) { "Invalid service port" }

        stopPublishing()

        val safeUsername = username
            .trim()
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(24)
            .ifBlank { "Guest" }
        val safeDeviceId = deviceId
            .replace(Regex("[^A-Za-z0-9_-]"), "")
            .take(12)
            .ifBlank { "device" }

        val info = NsdServiceInfo().apply {
            serviceName = "Hotspot-$safeUsername-$safeDeviceId"
            setServiceType(serviceType)
            setPort(port)
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                // Android may rename a conflicting service instance. The resolved
                // service name is used by clients; the TCP endpoint remains this port.
            }

            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                synchronized(stateLock) {
                    if (registration === this) registration = null
                }
                dispatch { onError(errorCode) }
            }

            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit

            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                dispatch { onError(errorCode) }
            }
        }

        synchronized(stateLock) { registration = listener }

        try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            synchronized(stateLock) {
                if (registration === listener) registration = null
            }
            throw IllegalStateException("Could not publish Hotspot service: ${e.message}", e)
        }
    }

    fun discover(
        onPeer: (name: String, host: String, port: Int) -> Unit,
        onError: (Int) -> Unit = {}
    ) {
        check(!closed) { "NSD discovery has been closed" }
        stopDiscovery()
        acquireMulticastLock()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) = Unit

            override fun onServiceFound(service: NsdServiceInfo) {
                val foundType = service.serviceType.orEmpty().trimEnd('.')
                if (!foundType.equals(serviceType.trimEnd('.'), ignoreCase = true)) return

                // Resolve each service instance once. Some hotspot implementations
                // announce the same instance more than once during discovery.
                val serviceKey = "${service.serviceName}|$foundType"
                synchronized(stateLock) {
                    if (discovery !== this) return
                    if (!resolving.add(serviceKey)) return
                }

                try {
                    @Suppress("DEPRECATION")
                    manager.resolveService(service, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                            synchronized(stateLock) { resolving.remove(serviceKey) }
                            dispatch { onError(errorCode) }
                        }

                        override fun onServiceResolved(info: NsdServiceInfo) {
                            synchronized(stateLock) { resolving.remove(serviceKey) }
                            val host = info.host?.hostAddress ?: return
                            val resolvedPort = info.port
                            if (resolvedPort !in 1..65535) return
                            dispatch {
                                onPeer(info.serviceName.orEmpty(), host, resolvedPort)
                            }
                        }
                    })
                } catch (e: Exception) {
                    synchronized(stateLock) { resolving.remove(serviceKey) }
                    // NSD can reject overlapping/late resolutions on some Android
                    // releases. Report the failure instead of crashing the app.
                    dispatch { onError(NsdManager.FAILURE_INTERNAL_ERROR) }
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) = Unit

            override fun onDiscoveryStopped(regType: String) = Unit

            override fun onStartDiscoveryFailed(regType: String, errorCode: Int) {
                synchronized(stateLock) {
                    if (discovery === this) discovery = null
                    resolving.clear()
                }
                releaseMulticastLock()
                dispatch { onError(errorCode) }
            }

            override fun onStopDiscoveryFailed(regType: String, errorCode: Int) {
                dispatch { onError(errorCode) }
                try {
                    manager.stopServiceDiscovery(this)
                } catch (_: Exception) {
                    // The discovery may already have stopped.
                } finally {
                    synchronized(stateLock) {
                        if (discovery === this) discovery = null
                        resolving.clear()
                    }
                    releaseMulticastLock()
                }
            }
        }

        synchronized(stateLock) { discovery = listener }

        try {
            manager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            synchronized(stateLock) {
                if (discovery === listener) discovery = null
                resolving.clear()
            }
            releaseMulticastLock()
            throw IllegalStateException("Could not start peer discovery: ${e.message}", e)
        }
    }

    fun stopPublishing() {
        val old = synchronized(stateLock) {
            val current = registration
            registration = null
            current
        }
        if (old != null) {
            try {
                manager.unregisterService(old)
            } catch (_: Exception) {
                // It may not have registered yet, or may already be unregistered.
            }
        }
    }

    fun stopDiscovery() {
        val old = synchronized(stateLock) {
            val current = discovery
            discovery = null
            resolving.clear()
            current
        }
        if (old != null) {
            try {
                manager.stopServiceDiscovery(old)
            } catch (_: Exception) {
                // It may already have stopped or failed to start.
            }
        }
        releaseMulticastLock()
    }

    private fun acquireMulticastLock() {
        synchronized(stateLock) {
            val lock = multicastLock ?: wifiManager.createMulticastLock(
                "Hotspot:NsdDiscovery"
            ).apply {
                setReferenceCounted(false)
            }.also { multicastLock = it }

            if (!lock.isHeld) lock.acquire()
        }
    }

    private fun releaseMulticastLock() {
        synchronized(stateLock) {
            multicastLock?.let { lock ->
                if (lock.isHeld) {
                    try {
                        lock.release()
                    } catch (_: RuntimeException) {
                        // Defensive: do not let lock cleanup crash the UI.
                    }
                }
            }
        }
    }

    private fun dispatch(block: () -> Unit) {
        try {
            callbackExecutor.execute {
                if (!closed) block()
            }
        } catch (_: RejectedExecutionException) {
            // The activity is already closing; no callback is needed.
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        stopDiscovery()
        stopPublishing()
        (callbackExecutor as? ExecutorService)?.shutdownNow()
    }

    private val resolving = mutableSetOf<String>()
}
