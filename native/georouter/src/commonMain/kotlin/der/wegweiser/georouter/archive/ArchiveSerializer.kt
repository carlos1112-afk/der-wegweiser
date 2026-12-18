package der.wegweiser.georouter.archive

import der.wegweiser.georouter.contracts.NavigationSessionV1
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.validation.RouteValidator
import kotlinx.serialization.encodeToString

/** Serialisiert Archivobjekte; beim Laden werden Struktur, Hashes und Bindung geprüft. */
object ArchiveSerializer {

    fun serializeRoute(route: ValidatedRouteV1): String =
        RoutingJson.encodeToString(ValidatedRouteV1.serializer(), route)

    /**
     * Lädt eine Route nur mit Inhaltshash-Prüfung. Die Instanz bleibt unregistriert und
     * kann daher ohne [deserializeRoute] mit Request keine Führung starten.
     */
    suspend fun deserializeRoute(json: String): Result<ValidatedRouteV1> {
        val route = try {
            RoutingJson.decodeFromString(ValidatedRouteV1.serializer(), json)
        } catch (e: Exception) {
            return Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, e.message ?: "undecodable route"))
        }
        return if (RouteValidator.verifyIntegrity(route)) {
            Result.success(route)
        } else {
            Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, "content hash mismatch"))
        }
    }

    /**
     * Lädt eine Route und validiert sie vollständig gegen ihren Originalauftrag neu
     * (Geometrie, Stopps, Metriken, Kriterien, Request- und Content-Hash). Nur dieser
     * Pfad liefert eine registrierte, führungsfähige Route.
     */
    suspend fun deserializeRoute(json: String, request: RouteRequestV1): Result<ValidatedRouteV1> {
        val loaded = deserializeRoute(json).getOrElse { return Result.failure(it) }
        val revalidated = revalidateAgainstRequest(loaded, request).getOrElse { return Result.failure(it) }
        if (revalidated.contentHash != loaded.contentHash || revalidated.requestHash != loaded.requestHash) {
            return Result.failure(
                RoutingError(RoutingErrorCode.ROUTE_INVALID, "stored route hashes do not match revalidation")
            )
        }
        return Result.success(revalidated)
    }

    fun serializeSession(session: NavigationSessionV1): String =
        RoutingJson.encodeToString(NavigationSessionV1.serializer(), session)

    /**
     * Lädt eine Session und validiert die Originalroute vollständig gegen den gespeicherten
     * Originalauftrag neu. Ein Connector wird nur mit gültigem Inhaltshash akzeptiert.
     */
    suspend fun deserializeSession(json: String): Result<NavigationSessionV1> {
        val session = try {
            RoutingJson.decodeFromString(NavigationSessionV1.serializer(), json)
        } catch (e: Exception) {
            return Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, e.message ?: "undecodable session"))
        }
        val revalidated = revalidateAgainstRequest(session.originalRoute, session.originalRequest)
            .getOrElse { return Result.failure(it) }
        if (revalidated.contentHash != session.originalRoute.contentHash ||
            revalidated.requestHash != session.originalRoute.requestHash
        ) {
            return Result.failure(
                RoutingError(RoutingErrorCode.ROUTE_INVALID, "session route hashes do not match revalidation")
            )
        }
        val connector = session.connector
        if (connector != null && !RouteValidator.verifyIntegrity(connector)) {
            return Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, "connector content hash mismatch"))
        }
        return Result.success(session.copy(originalRoute = revalidated, connector = connector))
    }

    private suspend fun revalidateAgainstRequest(
        route: ValidatedRouteV1,
        request: RouteRequestV1
    ): Result<ValidatedRouteV1> = try {
        Result.success(RouteValidator.validate(request, route.candidate))
    } catch (e: RoutingError) {
        Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, e.message ?: e.code.name))
    } catch (e: Exception) {
        Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, e.message ?: "route revalidation failed"))
    }
}
