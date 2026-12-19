package de.libf.kordbook.data.sync

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import io.github.aakira.napier.Napier
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.net.Inet4Address
import java.net.NetworkInterface

class AndroidServiceDiscovery(private val context: Context) : ServiceDiscovery {
    private val nsd: NsdManager? = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var registration: NsdManager.RegistrationListener? = null

    override fun advertise(name: String, port: Int) {
        try {
            stopAdvertising()
            val manager = nsd ?: return
            val info = NsdServiceInfo().apply {
                serviceName = name
                serviceType = SYNC_SERVICE_TYPE
                setPort(port)
            }
            val listener = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                    Napier.d("NSD registered ${serviceInfo.serviceName}")
                }
                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Napier.e("NSD registration failed: $errorCode")
                }
                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    Napier.e("NSD unregistration failed: $errorCode")
                }
            }
            registration = listener
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Napier.e("Advertising failed", e)
        }
    }

    override fun stopAdvertising() {
        try {
            registration?.let { nsd?.unregisterService(it) }
        } catch (e: Exception) {
            Napier.e("Stopping advertising failed", e)
        }
        registration = null
    }

    override fun browse(): Flow<List<DiscoveredHost>> = callbackFlow {
        val manager = nsd
        if (manager == null) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val hosts = LinkedHashMap<String, DiscoveredHost>()
        val queue = ArrayDeque<NsdServiceInfo>()
        var resolving = false

        fun publish() = trySend(synchronized(hosts) { hosts.values.toList() })

        // resolveService can only handle one request at a time before API 34
        fun resolveNext() {
            val next: NsdServiceInfo = synchronized(queue) {
                if (resolving || queue.isEmpty()) return
                resolving = true
                queue.removeFirst()
            }
            fun done() {
                synchronized(queue) { resolving = false }
                resolveNext()
            }
            try {
                @Suppress("DEPRECATION")
                manager.resolveService(next, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        Napier.e("NSD resolve failed: $errorCode")
                        done()
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        @Suppress("DEPRECATION")
                        val addr = serviceInfo.host as? Inet4Address
                        if (addr?.hostAddress != null) {
                            synchronized(hosts) {
                                hosts[serviceInfo.serviceName] =
                                    DiscoveredHost(serviceInfo.serviceName, addr.hostAddress!!, serviceInfo.port)
                            }
                            publish()
                        }
                        done()
                    }
                })
            } catch (e: Exception) {
                Napier.e("NSD resolve failed", e)
                done()
            }
        }

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Napier.e("NSD discovery start failed: $errorCode")
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                Napier.e("NSD discovery stop failed: $errorCode")
            }
            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                synchronized(queue) { queue.addLast(serviceInfo) }
                resolveNext()
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                synchronized(hosts) { hosts.remove(serviceInfo.serviceName) }
                publish()
            }
        }

        trySend(emptyList())
        try {
            manager.discoverServices(SYNC_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Napier.e("Browsing failed", e)
        }
        awaitClose {
            try {
                manager.stopServiceDiscovery(listener)
            } catch (e: Exception) {
                Napier.e("Stopping browsing failed", e)
            }
        }
    }

    override fun localAddresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { !it.isLoopbackAddress }
            .mapNotNull { it.hostAddress }
    } catch (e: Exception) {
        Napier.e("Listing network interfaces failed", e)
        emptyList()
    }

    override fun deviceName(): String = try {
        Settings.Global.getString(context.contentResolver, "device_name")?.takeIf { it.isNotBlank() }
            ?: Build.MODEL
    } catch (e: Exception) {
        Build.MODEL
    }
}
