package com.runway.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitTest {
    @Test
    fun equalSharesAddUpToTheBill() {
        val parts = Split.equal(10_000, listOf("a", "b", "c"))
        assertEquals(10_000, parts.values.sum())
        assertEquals(listOf(3334L, 3333L, 3333L), listOf("a", "b", "c").map { parts.getValue(it) })
    }

    @Test
    fun oneBillOnePayer() {
        val bill = Bill("a", 9000, Split.equal(9000, listOf("a", "b", "c")))
        val net = Split.balances(listOf("a", "b", "c"), listOf(bill), emptyList())
        assertEquals(mapOf("a" to 6000L, "b" to -3000L, "c" to -3000L), net)
        assertEquals(setOf(Transfer("b", "a", 3000), Transfer("c", "a", 3000)), Split.simplify(net).toSet())
    }

    @Test
    fun settlingClearsTheDebt() {
        val bill = Bill("a", 9000, Split.equal(9000, listOf("a", "b", "c")))
        val paid = listOf(Settlement("b", "a", 3000), Settlement("c", "a", 3000))
        assertTrue(Split.simplify(Split.balances(listOf("a", "b", "c"), listOf(bill), paid)).isEmpty())
    }

    @Test
    fun payEachPersonWhoPaidForYou() {
        // Punya paid 167.00 for all three; Vedant paid 90.00 for Vedant and Vishal only.
        val ids = listOf("punya", "vedant", "vishal")
        val bills = listOf(
            Bill("punya", 16700, mapOf("punya" to 5566L, "vedant" to 5567L, "vishal" to 5567L)),
            Bill("vedant", 9000, mapOf("vedant" to 4500L, "vishal" to 4500L)),
        )
        assertEquals(
            setOf(Transfer("vedant", "punya", 5567), Transfer("vishal", "punya", 5567), Transfer("vishal", "vedant", 4500)),
            Split.pairwise(bills, emptyList()).toSet(),
        )
        val paid = listOf(Settlement("vishal", "vedant", 4500))
        assertEquals(2, Split.pairwise(bills, paid).size)
        assertEquals(0L, Split.balances(ids, bills, emptyList()).values.sum())
    }

    @Test
    fun owingEachOtherNetsOut() {
        val bills = listOf(Bill("a", 1000, mapOf("b" to 1000L)), Bill("b", 400, mapOf("a" to 400L)))
        assertEquals(listOf(Transfer("b", "a", 600)), Split.pairwise(bills, emptyList()))
    }

    @Test
    fun chainsAreSimplified() {
        // b owes a, c owes b: c can pay a directly.
        val bills = listOf(Bill("a", 1000, mapOf("b" to 1000L)), Bill("b", 1000, mapOf("c" to 1000L)))
        assertEquals(listOf(Transfer("c", "a", 1000)), Split.simplify(Split.balances(listOf("a", "b", "c"), bills, emptyList())))
    }

    @Test
    fun weightsAlwaysAddUpToTheBill() {
        val parts = Split.byWeights(10000, mapOf("a" to 2L, "b" to 1L, "c" to 0L))
        assertEquals(mapOf("a" to 6667L, "b" to 3333L), parts)
        assertEquals(100L, Split.byWeights(100, mapOf("a" to 1L, "b" to 1L, "c" to 1L)).values.sum())
        assertEquals(emptyMap<String, Long>(), Split.byWeights(100, mapOf("a" to 0L)))
    }
}
