package com.runway.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KittyTest {
    private val members = listOf("a", "b", "c")
    private val costs = listOf(KittyExpense("dinner", 9000, "a", members))

    @Test fun owingBeforePayments() {
        val t = Kitty.settle(members, costs)
        assertEquals(setOf("b" to "a", "c" to "a"), t.map { it.from to it.to }.toSet())
        assertTrue(t.all { it.amount == 3000L })
    }

    @Test fun paymentReducesWhatIsOwed() {
        val t = Kitty.settle(members, costs, listOf(KittyPayment("b", "a", 3000)))
        assertEquals(listOf(KittyTransfer("c", "a", 3000)), t)
    }

    @Test fun everyoneEvenAfterAllPayments() {
        val paid = listOf(KittyPayment("b", "a", 3000), KittyPayment("c", "a", 3000))
        assertTrue(Kitty.settle(members, costs, paid).isEmpty())
    }
}
