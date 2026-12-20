package de.libf.kordbook.data.sync

import io.github.aakira.napier.Napier
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import platform.Foundation.NSNetService
import platform.Foundation.NSNetServiceBrowser
import platform.Foundation.NSNetServiceBrowserDelegateProtocol
import platform.Foundation.NSNetServiceDelegateProtocol
import platform.Foundation.NSNumber
import platform.UIKit.UIDevice
import platform.darwin.NSObject

class IosServiceDiscovery : ServiceDiscovery {
    private var published: NSNetService? = null
    private val publishDelegate = object : NSObject(), NSNetServiceDelegateProtocol {
        override fun netService(sender: NSNetService, didNotPublish: Map<Any?, *>) {
            Napier.e("NSNetService publish failed: $didNotPublish")
        }
    }

    override fun advertise(name: String, port: Int) {
        try {
            stopAdvertising()
            val service = NSNetService(domain = "local.", type = "$SYNC_SERVICE_TYPE.", name = name, port = port)
            service.delegate = publishDelegate
            service.publish()
            published = service
        } catch (e: Throwable) {
            Napier.e("Advertising failed", e)
        }
    }

    override fun stopAdvertising() {
        try {
            published?.stop()
        } catch (e: Throwable) {
            Napier.e("Stopping advertising failed", e)
        }
        published = null
    }

    override fun browse(): Flow<List<DiscoveredHost>> = callbackFlow {
        val hosts = LinkedHashMap<String, DiscoveredHost>()
        // strong references: NSNetService holds its delegate weakly
        val pending = HashMap<String, NSNetService>()

        fun publish() { trySend(hosts.values.toList()) }

        val resolveDelegate = object : NSObject(), NSNetServiceDelegateProtocol {
            override fun netServiceDidResolveAddress(sender: NSNetService) {
                val host = sender.hostName?.trimEnd('.')
                if (host != null) {
                    hosts[sender.name] = DiscoveredHost(sender.name, host, sender.port.toInt())
                    publish()
                }
            }

            override fun netService(sender: NSNetService, didNotResolve: Map<Any?, *>) {
                Napier.e("NSNetService resolve failed: $didNotResolve")
                pending.remove(sender.name)
            }
        }

        val browserDelegate = object : NSObject(), NSNetServiceBrowserDelegateProtocol {
            @ObjCSignatureOverride
            override fun netServiceBrowser(
                browser: NSNetServiceBrowser,
                didFindService: NSNetService,
                moreComing: Boolean
            ) {
                pending[didFindService.name] = didFindService
                didFindService.delegate = resolveDelegate
                didFindService.resolveWithTimeout(5.0)
            }

            @ObjCSignatureOverride
            override fun netServiceBrowser(
                browser: NSNetServiceBrowser,
                didRemoveService: NSNetService,
                moreComing: Boolean
            ) {
                pending.remove(didRemoveService.name)?.stop()
                hosts.remove(didRemoveService.name)
                publish()
            }

            override fun netServiceBrowser(
                browser: NSNetServiceBrowser,
                didNotSearch: Map<Any?, *>
            ) {
                Napier.e("NSNetServiceBrowser search failed: $didNotSearch")
            }
        }

        val browser = NSNetServiceBrowser()
        try {
            browser.delegate = browserDelegate
            trySend(emptyList())
            browser.searchForServicesOfType("$SYNC_SERVICE_TYPE.", inDomain = "local.")
        } catch (e: Throwable) {
            Napier.e("Browsing failed", e)
        }
        awaitClose {
            try {
                browser.stop()
                pending.values.forEach { it.stop() }
                pending.clear()
                browser.delegate = null
            } catch (e: Throwable) {
                Napier.e("Stopping browsing failed", e)
            }
            // keep delegates reachable until here
            check((browserDelegate as Any) !== resolveDelegate)
        }
    }

    // best effort: getifaddrs interop not implemented
    override fun localAddresses(): List<String> = emptyList()

    override fun deviceName(): String = UIDevice.currentDevice.name
}
