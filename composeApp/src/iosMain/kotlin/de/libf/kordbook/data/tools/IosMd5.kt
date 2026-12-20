package de.libf.kordbook.data.tools

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_MD5
import platform.CoreCrypto.CC_MD5_DIGEST_LENGTH

@OptIn(ExperimentalForeignApi::class)
class IosMd5 : Md5 {
    override fun fromString(string: String): String {
        val bytes = string.encodeToByteArray()
        return memScoped {
            val digest = allocArray<UByteVar>(CC_MD5_DIGEST_LENGTH)
            bytes.usePinned { pinned ->
                CC_MD5(if (bytes.isEmpty()) null else pinned.addressOf(0), bytes.size.toUInt(), digest)
            }
            (0 until CC_MD5_DIGEST_LENGTH).joinToString("") { digest[it].toString(16).padStart(2, '0') }
        }
    }
}
