package der.wegweiser.georouter.platform

import kotlinx.cinterop.*
import platform.CoreFoundation.*
import platform.Foundation.NSData
import platform.Security.*

/** iOS-Keychain (GenericPassword, Service "der.wegweiser.session") als Schlüsselspeicher. */
actual class KeyStore actual constructor() {
    private val service = "der.wegweiser.session"

    actual fun put(key: String, value: ByteArray): Boolean {
        val attributes = baseQuery(key)
        try {
            // Ersetzen statt Duplikat: vorhandener Eintrag wird zuerst entfernt.
            SecItemDelete(attributes)
            CFDictionaryAddValue(attributes, kSecValueData, nsData(value))
            CFDictionaryAddValue(attributes, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            return SecItemAdd(attributes, null) == errSecSuccess
        } finally {
            CFRelease(attributes)
        }
    }

    actual fun get(key: String): ByteArray? {
        val query = baseQuery(key)
        try {
            CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
            CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)
            memScoped {
                val result = alloc<CFTypeRefVar>()
                if (SecItemCopyMatching(query, result.ptr) != errSecSuccess) return null
                // CFBridgingRelease gibt den Retain von SecItemCopyMatching frei und liefert das NSData.
                val data = CFBridgingRelease(result.value) as? NSData ?: return null
                return data.toByteArray()
            }
        } finally {
            CFRelease(query)
        }
    }

    actual fun remove(key: String): Boolean {
        val query = baseQuery(key)
        try {
            return SecItemDelete(query) == errSecSuccess
        } finally {
            CFRelease(query)
        }
    }

    /** Abfrage auf genau einen GenericPassword-Eintrag (Service + Account). */
    private fun baseQuery(key: String): CFMutableDictionaryRef {
        val dict = checkNotNull(
            CFDictionaryCreateMutable(null, 4, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
        ) { "CFDictionaryCreateMutable failed" }
        CFDictionaryAddValue(dict, kSecClass, kSecClassGenericPassword)
        CFDictionaryAddValue(dict, kSecAttrService, service)
        CFDictionaryAddValue(dict, kSecAttrAccount, key)
        return dict
    }

    private fun nsData(bytes: ByteArray): NSData = bytes.usePinned { pinned ->
        NSData.create(bytes = pinned.addressOfPinned().reinterpret(), length = bytes.size.convert())
    }

    private fun NSData.toByteArray(): ByteArray {
        val size = length.toInt()
        if (size == 0) return ByteArray(0)
        return ByteArray(size).also { out ->
            out.usePinned { pinned -> memcpy(pinned.addressOfPinned(), bytes, length) }
        }
    }
}
