package de.wegweiser.server.routes

import de.wegweiser.core.validation.RouteValidation
import de.wegweiser.server.db.DatabaseHealth
import io.ktor.http.HttpStatusCode
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val status: String,
    val service: String = "wegweiser-server",
    val wave: String = "W1",
    val routeValidationVersion: String = RouteValidation.VERSION,
    val database: DatabaseHealthDto,
)

@Serializable
data class DatabaseHealthDto(
    val status: String,
    val detail: String? = null,
    val postgis: String? = null,
)

fun Route.healthRoutes(dbHealth: DatabaseHealth) {
    get("/health") {
        val db = dbHealth.check()
        val overall = when (db.status) {
            "up", "not_configured" -> "ok"
            else -> "degraded"
        }
        val code = if (overall == "ok") HttpStatusCode.OK else HttpStatusCode.ServiceUnavailable
        call.respond(
            code,
            HealthResponse(
                status = overall,
                database = DatabaseHealthDto(
                    status = db.status,
                    detail = db.detail,
                    postgis = db.postgis,
                ),
            ),
        )
    }

    get("/ready") {
        // Ready = process up. DB optional in W1 shell.
        call.respond(HttpStatusCode.OK, ReadyResponse(ready = true))
    }
}

@Serializable
data class ReadyResponse(val ready: Boolean)
