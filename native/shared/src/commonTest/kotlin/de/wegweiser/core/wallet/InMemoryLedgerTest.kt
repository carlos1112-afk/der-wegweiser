package de.wegweiser.core.wallet

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking

class InMemoryLedgerTest {

    @Test
    fun clientCannotBookAndExternalNeedsEvidence() = runBlocking {
        val writer = ServerLedgerWriter(InMemoryLedgerRepository())
        val client = writer.append(entry(LedgerEntryType.earn, 50, "c1"), actor = "client")
        assertIs<LedgerAppendResult.Rejected>(client)
        assertEquals("client_booking_forbidden", client.code)

        val external = writer.append(
            entry(LedgerEntryType.earn, 50, "x1").copy(source = "ads:network"),
            actor = "server",
        )
        assertIs<LedgerAppendResult.Rejected>(external)
        assertEquals("external_source_unproven", external.code)

        val proven = writer.append(
            entry(LedgerEntryType.earn, 50, "x2").copy(source = "ads:network"),
            actor = "server",
            externalEvidenceId = "contract-2026-12-16",
        )
        assertIs<LedgerAppendResult.Applied>(proven)
        Unit
    }


    private fun entry(
        type: LedgerEntryType,
        amount: Long,
        key: String,
        id: String = key,
    ) = LedgerEntry(
        id = id,
        userId = "u1",
        type = type,
        amount = amount,
        reason = "test",
        source = "unit",
        idempotencyKey = key,
        createdAtEpochMs = 1L,
    )

    @Test
    fun earnThenSpendAndRejectOverdraft() = runBlocking {
        val repo = InMemoryLedgerRepository()
        val earned = repo.append(entry(LedgerEntryType.earn, 100, "e1"))
        assertIs<LedgerAppendResult.Applied>(earned)
        assertEquals(100, earned.balance.available)

        val spent = repo.append(entry(LedgerEntryType.spend, 40, "s1"))
        assertIs<LedgerAppendResult.Applied>(spent)
        assertEquals(60, spent.balance.available)

        val over = repo.append(entry(LedgerEntryType.spend, 100, "s2"))
        assertIs<LedgerAppendResult.Rejected>(over)
        assertEquals("insufficient_funds", over.code)
    }

    @Test
    fun idempotentReplayDoesNotDoubleBook() = runBlocking {
        val repo = InMemoryLedgerRepository()
        val first = repo.append(entry(LedgerEntryType.earn, 50, "same-key"))
        assertIs<LedgerAppendResult.Applied>(first)
        val second = repo.append(entry(LedgerEntryType.earn, 50, "same-key", id = "other-id"))
        assertIs<LedgerAppendResult.Duplicate>(second)
        assertEquals(50, second.balance.available)
        assertEquals(1, repo.allEntries().size)
    }

    @Test
    fun reserveAndRelease() = runBlocking {
        val repo = InMemoryLedgerRepository()
        repo.append(entry(LedgerEntryType.earn, 30, "e1"))
        val reserved = repo.append(entry(LedgerEntryType.reserve, 10, "r1"))
        assertIs<LedgerAppendResult.Applied>(reserved)
        assertEquals(20, reserved.balance.available)
        assertEquals(10, reserved.balance.reserved)

        val released = repo.append(entry(LedgerEntryType.release, 10, "rel1"))
        assertIs<LedgerAppendResult.Applied>(released)
        assertEquals(30, released.balance.available)
        assertEquals(0, released.balance.reserved)
    }
}
