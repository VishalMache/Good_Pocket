package com.runway.core

/** One entry read from a short phrase such as "40 chai" or "lent 500 to Rahul". */
data class QuickItem(
    val type: TxnType,
    val amount: Long,
    val wallet: Wallet,
    /** Set for spends only. */
    val category: String?,
    val note: String,
    /** Set when the phrase is about someone. */
    val person: String?,
)

/** Reads typed or dictated entries on the phone. Anything unclear is a plain spend. */
object QuickEntry {
    // A comma inside "1,500" stays; any other comma starts a new entry.
    private val breaks = Regex("""(?<!\d),|,(?!\d{2,3}(?!\d))|[;\n]|\balso\b|\bthen\b""", RegexOption.IGNORE_CASE)
    private val and = Regex("""\s+and\s+""", RegexOption.IGNORE_CASE)
    private val number = Regex(
        """(?<![A-Za-z0-9.])(₹\s*|rs\.?\s*)?(\d[\d,]*(?:\.\d{1,2})?)\s*(k|rs|rupees?|/-)?(?![A-Za-z0-9])""",
        RegexOption.IGNORE_CASE,
    )

    private val bankWords = setOf("bank", "upi", "gpay", "phonepe", "paytm", "online", "card")
    private val filler = setOf(
        "i", "spent", "spend", "paid", "pay", "bought", "on", "for", "to", "from", "in", "via", "by", "using", "of",
        "rupee", "rupees", "rs", "and",
    )

    private val categories = listOf(
        "Food" to "chai tea coffee food lunch dinner breakfast snack snacks mess canteen samosa maggi pizza biryani juice swiggy zomato milk grocery groceries",
        "Travel" to "auto bus metro train cab uber ola rapido rickshaw petrol diesel fuel ticket travel parking",
        "Shopping" to "shirt shoes clothes shopping amazon flipkart myntra",
        "Bills" to "recharge bill rent electricity wifi internet subscription laundry",
        "Study" to "book books pen notebook print printout xerox photocopy fees course stationery",
        "Health" to "medicine doctor hospital pharmacy medical gym",
        "Fun" to "movie game games party netflix spotify outing",
    ).map { (name, words) -> name to words.split(' ').toSet() }

    fun parse(text: String): List<QuickItem> = text.split(breaks).flatMap(::splitOnAnd).mapNotNull(::read)

    fun categoryFor(words: Set<String>): String =
        categories.firstOrNull { (_, keys) -> words.any { it in keys } }?.first ?: "Other"

    /** "chai 20 and auto 40" is two entries, but "bread and butter 40" is one. */
    private fun splitOnAnd(text: String): List<String> {
        val parts = text.split(and)
        return if (parts.size > 1 && parts.all { number.containsMatchIn(it) }) parts else listOf(text)
    }

    private fun read(phrase: String): QuickItem? {
        val found = number.findAll(phrase).toList()
        // "2 samosa 30": a marked amount wins, otherwise the biggest number.
        val match = found.firstOrNull { it.groupValues[1].isNotEmpty() || it.groupValues[3].isNotEmpty() }
            ?: found.maxByOrNull { it.groupValues[2].replace(",", "").toDoubleOrNull() ?: 0.0 }
            ?: return null
        var amount = Money.parse(match.groupValues[2].replace(",", "")) ?: return null
        if (match.groupValues[3].equals("k", ignoreCase = true)) amount *= 1000
        if (amount <= 0 || amount > 10_000_000_000L) return null

        val rest = phrase.removeRange(match.range).trim()
        val lower = rest.lowercase().replace(Regex("""\s+"""), " ")
        val words = lower.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.toSet()
        val wallet = if ("cash" in words) Wallet.CASH else Wallet.BANK

        fun has(pattern: String) = Regex("""\b(?:$pattern)\b""").containsMatchIn(lower)
        fun cleaned(vararg drop: String): String = rest.split(Regex("""\s+""")).filter { word ->
            val plain = word.lowercase().trim('.', '!', '?')
            plain.isNotEmpty() && plain != "cash" && plain !in bankWords && plain !in filler && plain !in drop
        }.joinToString(" ").trim('.', '!', '?', ' ')

        fun about(type: TxnType, vararg drop: String): QuickItem? {
            val name = cleaned(*drop).split(' ').filter { it.isNotEmpty() }
                .joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
            // Without a name there is nobody to record it against.
            return if (name.isEmpty()) null else QuickItem(type, amount, wallet, null, "", name)
        }

        return when {
            has("withdrew|withdraw|atm") -> QuickItem(TxnType.TRANSFER, amount, Wallet.BANK, null, "", null)
            has("deposited|deposit") -> QuickItem(TxnType.TRANSFER, amount, Wallet.CASH, null, "", null)
            Regex("""^(?:i )?(?:paid back|repaid|returned)\b""").containsMatchIn(lower) ->
                about(TxnType.PAYBACK, "back", "repaid", "returned")
            has("paid back|paid me back|returned|repaid|gave back|got back") ->
                about(TxnType.REPAYMENT, "back", "returned", "repaid", "gave", "got", "me")
            has("lent|lend|loaned") -> about(TxnType.LEND, "lent", "lend", "loaned")
            has("borrowed|borrow") -> about(TxnType.BORROW, "borrowed", "borrow")
            // The caller turns this into plain income when that person owes nothing.
            has("(?:got|received).*from") -> about(TxnType.REPAYMENT, "got", "received")
            has("received|salary|credited|pocket money") || lower == "got" || lower == "i got" ->
                QuickItem(TxnType.INCOME, amount, wallet, null, cleaned("got", "received", "credited"), null)
            else -> {
                val category = categoryFor(words)
                QuickItem(TxnType.EXPENSE, amount, wallet, category, cleaned().replaceFirstChar(Char::uppercase), null)
            }
        }
    }
}
