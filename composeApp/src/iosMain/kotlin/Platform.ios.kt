import de.libf.kordbook.data.sync.IosServiceDiscovery
import de.libf.kordbook.data.sync.IosKeyValueStore
import de.libf.kordbook.data.sync.ServiceDiscovery
import de.libf.kordbook.data.sync.KeyValueStore
import platform.UIKit.UIDevice
import org.koin.dsl.module
class IOSPlatform: Platform {
    override val name: String = UIDevice.currentDevice.systemName() + " " + UIDevice.currentDevice.systemVersion
}

actual fun getPlatform(): Platform = IOSPlatform()

val platformModule = module {
    single<ServiceDiscovery> { IosServiceDiscovery() }
    single<KeyValueStore> { IosKeyValueStore() }
}