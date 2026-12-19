package de.libf.kordbook.data.sync

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

data class DiscoveredHost(val name: String, val host: String, val port: Int)

/** mDNS/Zeroconf for finding the master. Implemented per platform, registered in the platform Koin module. */
interface ServiceDiscovery {
    /** Announces a master under [SYNC_SERVICE_TYPE] until [stopAdvertising] is called. */
    fun advertise(name: String, port: Int)
    fun stopAdvertising()

    /** Masters currently visible in the network; browsing runs while the flow is collected. */
    fun browse(): Flow<List<DiscoveredHost>>

    /** IPv4 addresses of this device, shown on the master for manual connecting. */
    fun localAddresses(): List<String>

    /** Human readable device name, used as service name and in the peer list. */
    fun deviceName(): String
}

object NoopServiceDiscovery : ServiceDiscovery {
    override fun advertise(name: String, port: Int) {}
    override fun stopAdvertising() {}
    override fun browse(): Flow<List<DiscoveredHost>> = flowOf(emptyList())
    override fun localAddresses(): List<String> = emptyList()
    override fun deviceName(): String = "KordBook"
}
