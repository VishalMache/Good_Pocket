package com.runway.app.capture

import androidx.room.withTransaction
import com.runway.app.data.CaptureRecord
import com.runway.app.data.Repository
import com.runway.app.data.RunwayDatabase
import com.runway.app.data.Txn
import com.runway.core.Dedupe
import com.runway.core.Direction
import com.runway.core.ParsedPayment
import com.runway.core.PaymentParser
import com.runway.core.Seen
import com.runway.core.SourceKind
import com.runway.core.TxnType
import com.runway.core.Wallet
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

class CaptureProcessor(
    private val db: RunwayDatabase,
    private val repository: Repository,
    private val onRecorded: suspend (Txn) -> Unit,
) {
    private val dao = db.dao()
    private val lock = Mutex()
    private val looksLikeMoney = Regex("""(₹|\brs\.?|\binr)\s*\d|debited|credited""", RegexOption.IGNORE_CASE)
    private val sensitive = Regex("""\botp\b|one.?time password|password|\bpin\b""", RegexOption.IGNORE_CASE)

    suspend fun handle(source: String, kind: SourceKind, title: String, text: String, at: Long) = lock.withLock {
        val state = repository.current()
        val config = state.config ?: return@withLock
        // The balances typed in at setup already include anything paid before it.
        val setUpAt = state.txns.filter { it.type == TxnType.OPENING }.minOfOrNull { it.at } ?: config.cycleStartedAt
        if (at < setUpAt) return@withLock
        val fingerprint = "$source|$title|$text".hashCode()
        // Shown again after a restart, or from before the user set the app up: already accounted for.
        if (Dedupe.isStale(at, System.currentTimeMillis())) return@withLock
        val parsed = PaymentParser.parse(kind, title, text)
        if (parsed == null) {
            keepUnread(source, "$title: $text", fingerprint, at)
            return@withLock
        }
        val unique = Dedupe.hasReference(text)
        val txn = db.withTransaction { record(source, fingerprint, parsed, at, unique) } ?: return@withLock
        repository.onChanged()
        onRecorded(txn)
    }

    private suspend fun record(source: String, fingerprint: Int, payment: ParsedPayment, at: Long, unique: Boolean): Txn? {
        // Kept long enough to recognise a message that turns up again weeks later.
        dao.pruneCaptures(at - 60 * 24 * 60 * 60_000L)
        val records = dao.capturesSince(at - 60 * 24 * 60 * 60_000L)
        val seen = records.map {
            Seen(it.id, it.amount, Direction.valueOf(it.direction), it.at, it.sources.split(',').toSet(), it.fingerprint)
        }
        val match = Dedupe.match(source, fingerprint, payment, at, seen, unique)
        if (match != null) {
            dao.upsert(records.first { it.id == match.id }.copy(sources = (match.sources + source).joinToString(",")))
            return null
        }
        val record = CaptureRecord(
            at = at,
            amount = payment.amount,
            direction = payment.direction.name,
            sources = source,
            fingerprint = fingerprint,
        )

        // The user may have already typed this payment in by hand.
        val type = when (payment.direction) {
            Direction.DEBIT -> TxnType.EXPENSE
            Direction.CREDIT -> TxnType.INCOME
            Direction.WITHDRAWAL -> TxnType.TRANSFER
        }
        val claimed = records.mapNotNull { it.txnId }.toSet()
        val typed = dao.txnsSince(at - 5 * 60_000L).firstOrNull {
            !it.auto && it.id !in claimed && it.type == type && it.wallet == Wallet.BANK &&
                it.amount == payment.amount && abs(it.at - at) <= 5 * 60_000L
        }
        if (typed != null) {
            dao.upsert(record.copy(txnId = typed.id))
            return null
        }

        val key = payment.merchantKey
        val rule = if (type == TxnType.EXPENSE && key != null) dao.rule(key) else null
        val txn = Txn(
            type = type,
            amount = payment.amount,
            wallet = Wallet.BANK,
            at = at,
            commitmentId = rule?.commitmentId,
            category = rule?.category,
            merchantKey = key,
            merchantName = payment.counterparty,
            needsReview = when (type) {
                TxnType.TRANSFER -> false
                TxnType.EXPENSE -> rule == null
                else -> true
            },
            auto = true,
        )
        val saved = txn.copy(id = dao.insert(txn))
        dao.upsert(record.copy(txnId = saved.id))
        return saved
    }

    /** Messages that look like money but were not understood, so the parser can be improved. */
    private suspend fun keepUnread(source: String, message: String, fingerprint: Int, at: Long) {
        if (!looksLikeMoney.containsMatchIn(message) || sensitive.containsMatchIn(message)) return
        if (dao.unreadCount(fingerprint) > 0) return
        // Long digit runs are account or card numbers.
        val masked = message.replace(Regex("""\d{6,}"""), "••••")
        dao.upsert(CaptureRecord(at = at, sources = source, fingerprint = fingerprint, unreadText = masked))
        dao.pruneUnread()
    }
}
