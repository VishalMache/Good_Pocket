package com.runway.core

import kotlin.math.abs

enum class Direction { DEBIT, CREDIT, WITHDRAWAL }

data class ParsedPayment(
    val amount: Long,
    val direction: Direction,
    val counterparty: String?,
    val upiId: String?,
) {
    /** Stable key used to remember how the user categorised this payee. */
    val merchantKey: String? get() = upiId?.lowercase()
        ?: counterparty?.lowercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.isNotEmpty() }
}

/** MESSAGING sources also carry personal chats, so they need a bank marker before being trusted. */
enum class SourceKind { PAYMENT_APP, MESSAGING }

/**
 * Turns a payment app or bank SMS notification into a payment. Deliberately conservative:
 * a missed payment is fixed by the weekly check-in, a made-up one destroys trust.
 */
object PaymentParser {
    private val upiApps = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
    )
    private val messagingApps = setOf(
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.mms",
    )

    /** The kind of a source known out of the box, or null. */
    fun kindOf(packageName: String): SourceKind? = when (packageName) {
        in upiApps -> SourceKind.PAYMENT_APP
        in messagingApps -> SourceKind.MESSAGING
        else -> null
    }

    private val ignore = Regex(
        """\botp\b|one.?time password|will be (debited|credited|deducted)|has requested|requested (money|a payment|rs|₹)|""" +
            """collect request|payment request|\bfail(ed|ure)?\b|declined|unsuccessful|\bpending\b|\boffer\b|cashback|""" +
            """\breward|voucher|\bloan\b|apply now|\bis due\b|due (on|date)|reminder|credit card|\bwin\b|\bwon\b""",
        RegexOption.IGNORE_CASE,
    )
    private val bankMarker = Regex("""a/c|\bacct?\b|account|\bupi\b|ref ?no|avl\.? ?bal""", RegexOption.IGNORE_CASE)
    private val currencyAmount = Regex("""(?:₹|\brs\.?|\binr)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val bareAmount = Regex("""(?:debited|credited) (?:by|for|with) ([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
    private val paysYou = Regex("""(?:paid|sent) you\b""", RegexOption.IGNORE_CASE)
    private val debitWord = Regex("""\b(debited|paid|sent|spent|payment of|withdrawn)\b""", RegexOption.IGNORE_CASE)
    private val creditWord = Regex("""\b(credited|received|deposited)\b""", RegexOption.IGNORE_CASE)
    private val withdrawal = Regex("""\bwithdrawn\b|\batm (cash|wdl)""", RegexOption.IGNORE_CASE)
    private val upi = Regex("""\b[a-z0-9._-]{2,}@[a-z]{2,}\b(?!\.[a-z])""", RegexOption.IGNORE_CASE)

    private const val END = """(?=\s+(?:on|via|ref|refno|upi|using|from|to|is|was|has)\b|\s*[.;,(\n]|\s*-|$)"""
    private const val NAME = """([A-Za-z0-9][A-Za-z0-9 &'_@.-]{1,40}?)"""
    private val toName = Regex("""\b(?:trf to|paid to|sent to|to)\s+$NAME$END""", RegexOption.IGNORE_CASE)
    private val fromName = Regex("""\bfrom\s+$NAME$END""", RegexOption.IGNORE_CASE)
    private val semicolonCredited = Regex(""";\s*$NAME\s+credited""", RegexOption.IGNORE_CASE)
    private val nameBeforePaysYou = Regex("""([A-Za-z][A-Za-z .']{1,40}?)\s+(?:has )?(?:paid|sent) you\b""", RegexOption.IGNORE_CASE)
    private val notAName = Regex("""^(your|you|a/c|ac|acct|account|bank|the|rs|inr|block|\d)\b.*""", RegexOption.IGNORE_CASE)

    fun parse(kind: SourceKind, title: String, text: String): ParsedPayment? {
        val full = "$title\n$text"
        if (ignore.containsMatchIn(full)) return null
        if (kind == SourceKind.MESSAGING && !bankMarker.containsMatchIn(text)) return null

        val amountText = currencyAmount.findAll(full)
            .firstOrNull { !full.substring(0, it.range.first).takeLast(16).contains("bal", ignoreCase = true) }
            ?.groupValues?.get(1)
            ?: bareAmount.find(full)?.groupValues?.get(1)
            ?: return null
        val amount = Money.parse(amountText)?.takeIf { it > 0 } ?: return null

        // "X paid you" is money in even though it contains "paid". Otherwise the first verb wins.
        val direction = when {
            paysYou.containsMatchIn(full) -> Direction.CREDIT
            else -> {
                val debit = debitWord.find(full)?.range?.first
                val credit = creditWord.find(full)?.range?.first
                when {
                    debit == null && credit == null -> return null
                    credit == null || (debit != null && debit < credit) ->
                        if (withdrawal.containsMatchIn(full)) Direction.WITHDRAWAL else Direction.DEBIT
                    else -> Direction.CREDIT
                }
            }
        }

        val upiId = upi.find(full)?.value
        val name = if (direction == Direction.WITHDRAWAL) null else {
            val candidates = if (direction == Direction.CREDIT) {
                listOf(nameBeforePaysYou, fromName)
            } else {
                listOf(semicolonCredited, toName)
            }
            candidates.asSequence()
                .flatMap { it.findAll(full) }
                .map { it.groupValues[1].trim() }
                .firstOrNull { !notAName.matches(it) }
        }
        return ParsedPayment(amount, direction, name ?: upiId, upiId)
    }
}

/** A payment already recorded, with every app that has reported it. */
data class Seen(
    val id: Long,
    val amount: Long,
    val direction: Direction,
    val at: Long,
    val sources: Set<String>,
    val fingerprint: Int,
)

object Dedupe {
    private const val SAME_PAYMENT_MILLIS = 3 * 60_000L
    private const val REPOST_MILLIS = 60_000L
    private const val STALE_MILLIS = 24 * 60 * 60_000L
    private val reference = Regex(
        """\b(?:ref(?:\s?no)?|upi ref(?:\s?no)?|utr|rrn|txn(?:\s?id)?|upi)\s*[:.#-]?\s*\d{6,}""",
        RegexOption.IGNORE_CASE,
    )

    /** A message quoting a transaction number can only ever mean one payment. */
    fun hasReference(text: String) = reference.containsMatchIn(text)

    /**
     * When the payment happened: the notification's own time if it is believable, else when it was
     * posted. Apps keep the original time when they post an old notification again.
     */
    fun paymentTime(notificationWhen: Long, postedAt: Long): Long =
        if (notificationWhen > 0 && notificationWhen <= postedAt + REPOST_MILLIS) notificationWhen else postedAt

    /** Too old to be news. Such a notification is being shown again, for example after a restart. */
    fun isStale(paymentAt: Long, postedAt: Long) = postedAt - paymentAt > STALE_MILLIS

    /**
     * The record this notification repeats, or null if it is a new payment. A repeat is the same
     * message with the same time or the same reference number, however much later it appears.
     * A payment app and the bank's SMS report the same payment once each, so a source can only
     * match a record once.
     */
    fun match(
        source: String,
        fingerprint: Int,
        payment: ParsedPayment,
        at: Long,
        recent: List<Seen>,
        unique: Boolean = false,
    ): Seen? {
        recent.firstOrNull {
            it.fingerprint == fingerprint && (unique || abs(at - it.at) <= REPOST_MILLIS)
        }?.let { return it }
        return recent.firstOrNull {
            it.amount == payment.amount && it.direction == payment.direction &&
                abs(at - it.at) <= SAME_PAYMENT_MILLIS && source !in it.sources
        }
    }
}

object NameMatch {
    private fun words(name: String) = name.lowercase().split(Regex("[^a-z]+")).filter { it.length >= 3 }.toSet()

    /** Ids of people whose name shares a word with the payer's, best match first. */
    fun candidates(payer: String?, people: Map<Long, String>): List<Long> {
        val payerWords = words(payer.orEmpty())
        return people.mapValues { (_, name) -> words(name).count { it in payerWords } }
            .filterValues { it > 0 }
            .entries.sortedByDescending { it.value }
            .map { it.key }
    }
}
