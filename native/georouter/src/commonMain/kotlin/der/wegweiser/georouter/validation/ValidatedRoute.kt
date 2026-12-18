package der.wegweiser.georouter.validation

import der.wegweiser.georouter.contracts.ValidatedRouteV1
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Identitätsbasierte, begrenzte Registrierung frisch validierter Routen.
 * Common Kotlin hat kein WeakSet; deshalb hält die Registry höchstens [MAX_ENTRIES]
 * zuletzt validierte Instanzen (LRU-Reihenfolge) und wächst nie unbegrenzt.
 * Deserialisierte Routen sind hier nicht registriert und können ohne erneute
 * Validierung gegen ihren Request keine Führung starten.
 */
object ValidatedRouteRegistry {
    internal const val MAX_ENTRIES = 128
    private val mutex = Mutex()
    private val instances = LinkedHashSet<ValidatedRouteV1>()

    suspend fun register(route: ValidatedRouteV1) {
        mutex.withLock {
            instances.remove(route)
            instances.add(route)
            while (instances.size > MAX_ENTRIES) {
                val oldest = instances.first()
                instances.remove(oldest)
            }
        }
    }

    suspend fun isRegistered(route: ValidatedRouteV1): Boolean = mutex.withLock { route in instances }

    suspend fun unregister(route: ValidatedRouteV1) {
        mutex.withLock { instances.remove(route) }
    }

    internal suspend fun size(): Int = mutex.withLock { instances.size }

    internal suspend fun clear() {
        mutex.withLock { instances.clear() }
    }
}

suspend fun isValidatedRoute(route: ValidatedRouteV1): Boolean = ValidatedRouteRegistry.isRegistered(route)
