package de.wegweiser.server.adapters

import de.wegweiser.core.data.WalletPort
import de.wegweiser.core.wallet.LedgerRepository
import de.wegweiser.core.wallet.WalletBalance

/** A6: Read-only Wallet-Ansicht auf das Server-Ledger. Buchung bleibt ServerLedgerWriter (fail-closed). */
class LedgerWalletAdapter(private val ledger: LedgerRepository) : WalletPort {
    override suspend fun balance(userId: String): WalletBalance = ledger.getBalance(userId)
}
