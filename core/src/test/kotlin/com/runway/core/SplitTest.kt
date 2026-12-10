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
    fun chainsAreSimplified() {
        // b owes a, c owes b: c can pay a directly.
        val bills = listOf(Bill("a", 1000, mapOf("b" to 1000L)), Bill("b", 1000, mapOf("c" to 1000L)))
        assertEquals(listOf(Transfer("c", "a", 1000)), Split.simplify(Split.balances(listOf("a", "b", "c"), bills, emptyList())))
    }
}
