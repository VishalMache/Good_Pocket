package com.runway.core

/** A shared bill: who paid, and what each member's part of it is. Parts add up to the bill. */
data class Bill(val paidBy: String, val amount: Long, val shares: Map<String, Long>)

/** Money one member has handed another to settle up. */
data class Settlement(val from: String, val to: String, val amount: Long)

/** A payment that would help settle the group. */
data class Transfer(val from: String, val to: String, val amount: Long)

object Split {
    /** Splits [amount] equally. Paise that don't divide evenly go one each to the first members. */
    fun equal(amount: Long, members: List<String>): Map<String, Long> {
        if (members.isEmpty()) return emptyMap()
        val each = amount / members.size
        val spare = amount % members.size
        return members.withIndex().associate { (i, id) -> id to each + if (i < spare) 1 else 0 }
    }

    /** What each member gets back (positive) or still owes (negative). Always sums to zero. */
    fun balances(members: List<String>, bills: List<Bill>, settlements: List<Settlement>): Map<String, Long> {
        val net = members.associateWith { 0L }.toMutableMap()
        for (bill in bills) {
            net.merge(bill.paidBy, bill.amount, Long::plus)
            bill.shares.forEach { (id, part) -> net.merge(id, -part, Long::plus) }
        }
        for (s in settlements) {
            net.merge(s.from, s.amount, Long::plus)
            net.merge(s.to, -s.amount, Long::plus)
        }
        return net
    }

    /**
     * Who owes whom, person by person: what [a] owes [b] for bills [b] paid, less what [b] owes [a] for bills [a] paid,
     * less payments already made between them. Nobody is asked to pay someone who didn't pay for them.
     */
    fun pairwise(bills: List<Bill>, settlements: List<Settlement>): List<Transfer> {
        val owed = mutableMapOf<Pair<String, String>, Long>()
        for (bill in bills) bill.shares.forEach { (id, part) ->
            if (id != bill.paidBy) owed.merge(id to bill.paidBy, part, Long::plus)
        }
        for (s in settlements) owed.merge(s.from to s.to, -s.amount, Long::plus)
        return owed.keys.filter { (a, b) -> a < b || (b to a) !in owed }.mapNotNull { (a, b) ->
            val net = (owed[a to b] ?: 0L) - (owed[b to a] ?: 0L)
            when {
                net > 0 -> Transfer(a, b, net)
                net < 0 -> Transfer(b, a, -net)
                else -> null
            }
        }.sortedWith(compareBy({ it.from }, { it.to }))
    }

    /** The fewest simple payments that settle everyone: the biggest debtor pays the biggest creditor. */
    fun simplify(balances: Map<String, Long>): List<Transfer> {
        val net = balances.toMutableMap()
        val transfers = mutableListOf<Transfer>()
        while (true) {
            val to = net.entries.filter { it.value > 0 }.maxByOrNull { it.value }?.key ?: break
            val from = net.entries.filter { it.value < 0 }.minByOrNull { it.value }?.key ?: break
            val amount = minOf(net.getValue(to), -net.getValue(from))
            transfers.add(Transfer(from, to, amount))
            net[to] = net.getValue(to) - amount
            net[from] = net.getValue(from) + amount
        }
        return transfers
    }
}
