package der.wegweiser.georouter.planning

import der.wegweiser.georouter.contracts.PremiumJobState
import der.wegweiser.georouter.contracts.RouteRequestV1
import der.wegweiser.georouter.contracts.RoutingCapabilitiesV1
import der.wegweiser.georouter.contracts.RoutingError
import der.wegweiser.georouter.contracts.RoutingErrorCode
import der.wegweiser.georouter.contracts.RoutingJson
import der.wegweiser.georouter.contracts.RoutingLimits
import der.wegweiser.georouter.contracts.ValidatedRouteV1
import der.wegweiser.georouter.validation.RouteValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Premium-Pipeline: quote → create → poll → download → lokal validieren.
 * Backend-Besitz: Preis, Berechtigung und finaler Prüfstatus liegen serverseitig.
 * Ergebnisse werden lokal gegen den Request revalidiert, nicht blind übernommen.
 */
class PremiumRoutePlanner(
    private val backend: PremiumBackend,
    override val capabilities: RoutingCapabilitiesV1
) : RoutePlanner {

    /** Transport-Abstraktion, damit die Pipeline ohne Firebase getestet werden kann. */
    interface PremiumBackend {
        suspend fun quote(request: RouteRequestV1): Quote
        suspend fun create(quote: Quote, idempotencyKey: String): JobHandle
        suspend fun jobState(handle: JobHandle): JobStatus
        suspend fun result(handle: JobHandle): SerializedResult
        suspend fun cancel(handle: JobHandle): Boolean
    }

    data class Quote(val quoteId: String, val priceTokens: Int, val expiresAtMs: Long)
    data class JobHandle(val jobId: String)
    data class JobStatus(val state: PremiumJobState, val resultCode: RoutingErrorCode? = null)
    data class SerializedResult(val json: String)

    private val mutex = Mutex()
    private var generation = 0L
    private var activeHandle: JobHandle? = null

    override suspend fun isAvailable(): Boolean = capabilities.premiumEnabled

    override suspend fun plan(request: RouteRequestV1): Result<ValidatedRouteV1> {
        if (!capabilities.premiumEnabled) {
            return Result.failure(RoutingError(RoutingErrorCode.PREMIUM_UNAVAILABLE, "premium routing disabled"))
        }
        val myGeneration = mutex.withLock {
            generation += 1
            activeHandle = null
            generation
        }
        val quote = try {
            backend.quote(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: RoutingError) {
            return Result.failure(e)
        } catch (e: Exception) {
            return Result.failure(RoutingError(RoutingErrorCode.UNAVAILABLE, e.message ?: "quote failed"))
        }
        val handle = try {
            backend.create(quote, idempotencyKeyFor(request, quote))
        } catch (e: CancellationException) {
            throw e
        } catch (e: RoutingError) {
            return Result.failure(e)
        } catch (e: Exception) {
            return Result.failure(RoutingError(RoutingErrorCode.UNAVAILABLE, e.message ?: "create failed"))
        }
        val superseded = mutex.withLock {
            if (generation != myGeneration) true else {
                activeHandle = handle
                false
            }
        }
        if (superseded) {
            try { backend.cancel(handle) } catch (_: Exception) { /* serverseitig bereits entwertet */ }
            return Result.failure(RoutingError(RoutingErrorCode.CANCELLED, "premium planning superseded"))
        }

        try {
            val deadline = SystemTime.nowMs() + RoutingLimits.JOB_DEADLINE_MS
            var backoffMs = 500L
            while (true) {
                if (mutex.withLock { generation != myGeneration }) {
                    return Result.failure(RoutingError(RoutingErrorCode.CANCELLED))
                }
                if (SystemTime.nowMs() > deadline) {
                    try { backend.cancel(handle) } catch (_: Exception) { /* Deadline bleibt Deadline */ }
                    return Result.failure(RoutingError(RoutingErrorCode.EXPIRED))
                }
                val status = try {
                    backend.jobState(handle)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RoutingError) {
                    return Result.failure(e)
                } catch (e: Exception) {
                    return Result.failure(RoutingError(RoutingErrorCode.UNAVAILABLE, e.message ?: "job state failed"))
                }
                when (status.state) {
                    PremiumJobState.READY -> {
                        val serialized = try {
                            backend.result(handle)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: RoutingError) {
                            return Result.failure(e)
                        } catch (e: Exception) {
                            return Result.failure(RoutingError(RoutingErrorCode.UNAVAILABLE, e.message ?: "result download failed"))
                        }
                        return try {
                            val decoded = RoutingJson.decodeFromString(
                                ValidatedRouteV1.serializer(), serialized.json
                            )
                            val validated = RouteValidator.validate(request, decoded.candidate)
                            if (decoded.contentHash != validated.contentHash || decoded.requestHash != validated.requestHash) {
                                Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, "artifact hash mismatch after local validation"))
                            } else {
                                Result.success(validated)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: RoutingError) {
                            Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, e.message ?: "artifact invalid"))
                        } catch (e: Exception) {
                            Result.failure(RoutingError(RoutingErrorCode.ROUTE_INVALID, e.message ?: "undecodable result"))
                        }
                    }
                    PremiumJobState.CANCELLED -> return Result.failure(RoutingError(RoutingErrorCode.CANCELLED))
                    PremiumJobState.FAILED -> return Result.failure(RoutingError(status.resultCode ?: RoutingErrorCode.UNAVAILABLE))
                    PremiumJobState.EXPIRED -> return Result.failure(RoutingError(RoutingErrorCode.RESULT_EXPIRED))
                    PremiumJobState.QUEUED, PremiumJobState.RUNNING -> Unit
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(5_000L)
            }
        } finally {
            mutex.withLock { if (activeHandle == handle) activeHandle = null }
        }
    }

    override suspend fun cancel() {
        val handle = mutex.withLock {
            generation += 1
            activeHandle.also { activeHandle = null }
        }
        if (handle != null) {
            try { backend.cancel(handle) } catch (_: Exception) { /* Serverstand beim nächsten Abruf klären */ }
        }
    }

    private fun idempotencyKeyFor(request: RouteRequestV1, quote: Quote): String =
        "${request.requestId}:${quote.quoteId}"
}
