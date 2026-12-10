package com.runway.core

/** Something one member paid for, split equally between [between]. */
data class KittyExpense(val what: String, val amount: Long, val paidBy: String, val between: List<String>)

data class KittyTransfer(val from: String, val to: String, val amount: Long)

/** Money [from] has already handed to [to] to settle up. */
data class KittyPayment(val from: String, val to: String, val amount: Long)

object Kitty {
    /** What each member is owed (positive) or owes (negative). */
    fun balances(members: List<String>, expenses: List<KittyExpense>, payments: List<KittyPayment> = emptyList()): Map<String, Long> {
        val net = members.associateWith { 0L }.toMutableMap()
        for (e in expenses) {
            if (e.between.isEmpty()) continue
            net.merge(e.paidBy, e.amount, Long::plus)
            val share = e.amount / e.between.size
            // Paise that do not divide evenly go one each to the first members.
            val spare = (e.amount % e.between.size).toInt()
            e.between.forEachIndexed { i, name -> net.merge(name, -(share + if (i < spare) 1 else 0), Long::plus) }
        }
        for (p in payments) {
            net.merge(p.from, p.amount, Long::plus)
            net.merge(p.to, -p.amount, Long::plus)
        }
        return net
    }

    /** A short list of payments that leaves everyone even: biggest debtor pays biggest creditor. */
    fun settle(members: List<String>, expenses: List<KittyExpense>, payments: List<KittyPayment> = emptyList()): List<KittyTransfer> {
        val net = balances(members, expenses, payments).toMutableMap()
        val transfers = mutableListOf<KittyTransfer>()
        while (true) {
            val to = net.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key ?: break
            val from = net.minByOrNull { it.value }?.takeIf { it.value < 0 }?.key ?: break
            val amount = minOf(net.getValue(to), -net.getValue(from))
            transfers.add(KittyTransfer(from, to, amount))
            net[to] = net.getValue(to) - amount
            net[from] = net.getValue(from) + amount
        }
        return transfers
    }
}
