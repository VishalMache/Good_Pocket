package com.runway.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun rs(rupees: Long) = rupees * 100

class ForesightTest {
    private val today = LocalDate.of(2026, 12, 10)

    @Test fun `money left at payday when the pace holds`() {
        val p = Forecast.project(rs(3000), rs(200), 0, 10, today)
        assertEquals(rs(1000), p.endBalance)
        assertNull(p.runsOutOn)
    }

    @Test fun `runs out before payday when the pace is too high`() {
        val p = Forecast.project(rs(1000), rs(200), 0, 10, today)
        assertEquals(rs(-1000), p.endBalance)
        assertEquals(today.plusDays(5), p.runsOutOn)
    }

    @Test fun `already empty runs out today`() {
        assertEquals(today, Forecast.project(0, rs(100), 0, 5, today).runsOutOn)
    }

    @Test fun `what is already spent today is not counted twice`() {
        val p = Forecast.project(rs(1000), rs(200), rs(150), 5, today)
        assertEquals(rs(150), p.endBalance)
    }

    @Test fun `no spending means no running out`() {
        assertNull(Forecast.project(rs(500), 0, 0, 10, today).runsOutOn)
    }

    @Test fun `a bill on the 31st lands on the last day of a short month`() {
        assertEquals(LocalDate.of(2027, 2, 28), Bills.nextDue(31, LocalDate.of(2027, 2, 10)))
        assertEquals(LocalDate.of(2026, 12, 31), Bills.nextDue(31, today))
    }

    @Test fun `a bill that has passed this month is due next month`() {
        assertEquals(LocalDate.of(2027, 1, 5), Bills.nextDue(5, today))
        assertEquals(today, Bills.nextDue(10, today))
    }

    @Test fun `bills due soon and the shortfall`() {
        val bills = listOf(
            BillDue("Rent", rs(8000), today.plusDays(2)),
            BillDue("Wifi", rs(700), today.plusDays(20)),
            BillDue("Phone", rs(300), today.plusDays(5)),
        )
        val soon = Bills.within(bills, today, 7)
        assertEquals(listOf("Rent", "Phone"), soon.map { it.name })
        assertEquals(rs(1300), Bills.shortfall(soon, rs(7000)))
        assertEquals(0, Bills.shortfall(soon, rs(9000)))
    }

    @Test fun `the same UPI id is the best match and a shared word is a weak one`() {
        assertEquals(2, PayeeMatch.score("raju@okaxis", "Raju", "Raju Tea Stall", "raju@okaxis"))
        assertEquals(1, PayeeMatch.score("swiggy", "Swiggy Food", "Swiggy", "swiggy@icici"))
        assertEquals(0, PayeeMatch.score("ola", "Ola Cabs", "Raju Tea Stall", "raju@okaxis"))
    }

    @Test fun `spending more than the limit is flagged before it happens`() {
        val plan = Plan(start = today, nextPayday = today.plusDays(10), emergency = 0)
        val entries = listOf(Entry(1, TxnType.OPENING, rs(1000), Wallet.BANK, today, 1))
        val small = Afford.check(entries, emptyList(), plan, today, rs(50))
        val big = Afford.check(entries, emptyList(), plan, today, rs(500))
        assertTrue(small.fitsToday)
        assertFalse(big.fitsToday)
        assertTrue(big.tomorrowDrop > 0)
    }
}
