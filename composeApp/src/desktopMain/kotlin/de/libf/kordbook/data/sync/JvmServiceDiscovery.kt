package de.libf.kordbook.data.sync

import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import javax.jmdns.JmDNS
import javax.jmdns.ServiceEvent
import javax.jmdns.ServiceInfo
import javax.jmdns.ServiceListener

class JvmServiceDiscovery : ServiceDiscovery {
    private val type = "$SYNC_SERVICE_TYPE.local."
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var advertiser: JmDNS? = null

    private fun bindAddress(): InetAddress =
        try {
            val addrs = localInet4()
            addrs.firstOrNull { it.isSiteLocalAddress } ?: addrs.firstOrNull() ?: InetAddress.getLocalHost()
        } catch (e: Exception) {
            InetAddress.getLocalHost()
        }

    private fun localInet4(): List<Inet4Address> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { !it.isLoopbackAddress }
    } catch (e: Exception) {
        Napier.e("Listing network interfaces failed", e)
        emptyList()
    }

    override fun advertise(name: String, port: Int) {
        scope.launch {
            try {
                synchronized(lock) {
                    closeAdvertiser()
                    val jmdns = JmDNS.create(bindAddress(), name)
                    jmdns.registerService(ServiceInfo.create(type, name, port, "kordbook"))
                    advertiser = jmdns
                }
            } catch (e: Exception) {
                Napier.e("Advertising failed", e)
            }
        }
    }

    private fun closeAdvertiser() {
        try {
            advertiser?.let {
                it.unregisterAllServices()
                it.close()
            }
        } catch (e: Exception) {
            Napier.e("Stopping advertising failed", e)
        }
        advertiser = null
    }

    override fun stopAdvertising() {
        scope.launch { synchronized(lock) { closeAdvertiser() } }
    }

    override fun browse(): Flow<List<DiscoveredHost>> = callbackFlow {
        var jmdns: JmDNS? = null
        var listener: ServiceListener? = null
        try {
            val hosts = LinkedHashMap<String, DiscoveredHost>()
            val d = JmDNS.create(bindAddress())
            jmdns = d
            val l = object : ServiceListener {
                override fun serviceAdded(event: ServiceEvent) {
                    d.requestServiceInfo(event.type, event.name, true)
                }

                override fun serviceRemoved(event: ServiceEvent) {
                    synchronized(hosts) {
                        hosts.remove(event.name)
                        trySend(hosts.values.toList())
                    }
                }

                override fun serviceResolved(event: ServiceEvent) {
                    val info = event.info
                    val addr = info.inet4Addresses.firstOrNull()?.hostAddress ?: return
                    synchronized(hosts) {
                        hosts[event.name] = DiscoveredHost(event.name, addr, info.port)
                        trySend(hosts.values.toList())
                    }
                }
            }
            listener = l
            trySend(emptyList())
            d.addServiceListener(type, l)
        } catch (e: Exception) {
            Napier.e("Browsing failed", e)
        }
        awaitClose {
            try {
                listener?.let { jmdns?.removeServiceListener(type, it) }
                jmdns?.close()
            } catch (e: Exception) {
                Napier.e("Closing browser failed", e)
            }
        }
    }.flowOn(Dispatchers.IO)

    override fun localAddresses(): List<String> = localInet4().mapNotNull { it.hostAddress }

    override fun deviceName(): String = try {
        InetAddress.getLocalHost().hostName.ifBlank { "Desktop" }
    } catch (e: Exception) {
        "Desktop"
    }
}
