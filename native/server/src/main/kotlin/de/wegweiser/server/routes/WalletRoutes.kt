package de.wegweiser.server.routes

import de.wegweiser.core.data.WalletPort
import de.wegweiser.server.adapters.DevAuthPort
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import kotlinx.serialization.Serializable

@Serializable
data class WalletBalanceResponse(
    val ok: Boolean,
    val userId: String? = null,
    val available: Long? = null,
    val reserved: Long? = null,
    val total: Long? = null,
    val errorCode: String? = null,
)

/**
 * A6: Read-only Kontostand. Identitaet aus dem Request (A12-Seam), nicht aus Query-Param.
 * wallet == null (keine DB) -> 503. Keine Client-Buchung hier.
 */
fun Route.walletRoutes(
    wallet: WalletPort?,
    identity: suspend (ApplicationCall) -> String? = { DevAuthPort().currentUserId() },
) {
    get("/v1/wallet/balance") {
        if (wallet == null) {
            call.respond(HttpStatusCode.ServiceUnavailable, WalletBalanceResponse(ok = false, errorCode = "wallet_not_configured"))
            return@get
        }
        val userId = identity(call)
        if (userId.isNullOrBlank()) {
            call.respond(HttpStatusCode.Forbidden, WalletBalanceResponse(ok = false, errorCode = "identity_required"))
            return@get
        }
        val bal = wallet.balance(userId)
        call.respond(
            HttpStatusCode.OK,
            WalletBalanceResponse(ok = true, userId = userId, available = bal.available, reserved = bal.reserved, total = bal.total),
        )
    }
}
