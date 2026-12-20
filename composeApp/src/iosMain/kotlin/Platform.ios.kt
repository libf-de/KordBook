import de.libf.kordbook.data.sync.IosServiceDiscovery
import de.libf.kordbook.data.sync.IosKeyValueStore
import de.libf.kordbook.data.sync.ServiceDiscovery
import de.libf.kordbook.data.sync.KeyValueStore
import platform.UIKit.UIDevice
import org.koin.dsl.module
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import de.libf.kordbook.data.ChordsDatabase
import de.libf.kordbook.data.tools.IosMd5
import de.libf.kordbook.data.tools.Md5
class IOSPlatform: Platform {
    override val name: String = UIDevice.currentDevice.systemName() + " " + UIDevice.currentDevice.systemVersion
}

actual fun getPlatform(): Platform = IOSPlatform()

val platformModule = module {
    single<ServiceDiscovery> { IosServiceDiscovery() }
    single<KeyValueStore> { IosKeyValueStore() }
    single<Md5> { IosMd5() }
    single<SqlDriver> { NativeSqliteDriver(ChordsDatabase.Schema, "chords.db") }
}