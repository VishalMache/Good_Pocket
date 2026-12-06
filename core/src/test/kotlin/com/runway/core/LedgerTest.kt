package com.runway.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun rs(rupees: Long) = rupees * 100

class LedgerTest {
    private val day1 = LocalDate.of(2026, 12, 1)
    private val plan = Plan(start = day1, nextPayday = day1.plusDays(30), emergency = rs(600))
    private val essentials = listOf(Commitment(1, "Essentials", rs(3000), Frequency.MONTHLY))
    private var nextId = 0L

    private fun entry(
        type: TxnType,
        rupees: Long,
        date: LocalDate = day1,
        wallet: Wallet = Wallet.BANK,
        person: Long? = null,
        commitment: Long? = null,
    ) = Entry(++nextId, type, rs(rupees), wallet, date, nextId, person, commitment)

    private fun snap(vararg entries: Entry, today: LocalDate = day1, with: Plan = plan) =
        Ledger.snapshot(entries.toList(), essentials, with, today)

    private val opening get() = entry(TxnType.OPENING, 6000)

    @Test fun `allowance protects essentials and reserve`() {
        val s = snap(opening)
        assertEquals(rs(2400), s.safeToSpend)
        assertEquals(rs(80), s.todayAllowance)
        assertEquals(rs(560), s.weekAllowance)
    }

    @Test fun `spending today reduces what is left today and spreads overspend to later days`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 200))
        assertEquals(rs(80), s.todayAllowance)
        assertEquals(rs(-120), s.leftToday)
        assertEquals(rs(2200) / 29, s.tomorrowAllowance)
    }

    @Test fun `lending lowers the allowance and repayment restores it`() {
        val lent = entry(TxnType.LEND, 500, person = 7)
        val s = snap(opening, lent)
        assertEquals(6333, s.todayAllowance)
        assertEquals(0, s.spentToday)
        assertEquals(rs(500), s.receivable)
        val back = snap(opening, lent, entry(TxnType.REPAYMENT, 500, person = 7))
        assertEquals(rs(80), back.todayAllowance)
        assertEquals(0, back.receivable)
    }

    @Test fun `withdrawing cash is not spending`() {
        val s = snap(opening, entry(TxnType.TRANSFER, 500))
        assertEquals(rs(5500), s.bank)
        assertEquals(rs(500), s.cash)
        assertEquals(rs(80), s.todayAllowance)
        assertEquals(0, s.spentToday)
    }

    @Test fun `paying an essential comes out of its reserve, only the excess is flexible spend`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 3100, commitment = 1))
        assertEquals(0, s.reserved)
        assertEquals(rs(100), s.spentToday)
        assertEquals(rs(2300), s.safeToSpend)
    }

    @Test fun `unspent money raises later days when spreading`() {
        val s = snap(opening, today = day1.plusDays(10))
        assertEquals(rs(120), s.todayAllowance)
    }

    @Test fun `unspent money is set aside when saving`() {
        val saving = plan.copy(rollover = Rollover.SAVE)
        val s = snap(opening, today = day1.plusDays(2), with = saving)
        assertEquals(rs(160), s.saved)
        assertEquals(rs(80), s.todayAllowance)
    }

    @Test fun `untracked spending lowers the pool without counting against today`() {
        val s = snap(opening, entry(TxnType.ADJUSTMENT, -300))
        assertEquals(rs(70), s.todayAllowance)
        assertEquals(0, s.spentToday)
    }

    @Test fun `after payday the balance is not offered for a single day`() {
        val s = snap(opening, today = day1.plusDays(31))
        assertTrue(s.cycleEnded)
        assertEquals(7, s.daysLeft)
    }

    @Test fun `shortfall gives a zero allowance`() {
        val s = snap(entry(TxnType.OPENING, 1000))
        assertEquals(rs(-2600), s.safeToSpend)
        assertEquals(0, s.todayAllowance)
    }

    @Test fun `daily and weekly essentials scale with the cycle`() {
        assertEquals(rs(900), Commitment(1, "Breakfast", rs(30), Frequency.DAILY).totalFor(30))
        assertEquals(rs(500), Commitment(2, "Laundry", rs(100), Frequency.WEEKLY).totalFor(30))
    }

    @Test fun `switching saving on does not set aside earlier days`() {
        val late = plan.copy(rollover = Rollover.SAVE, savingSince = day1.plusDays(10))
        val s = snap(opening, today = day1.plusDays(10), with = late)
        assertEquals(0, s.saved)
        assertEquals(rs(120), s.todayAllowance)
    }

    @Test fun `essentials report how much has been used`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 700, commitment = 1))
        assertEquals(listOf(EssentialStatus(1, rs(3000), rs(700))), s.essentials)
    }

    @Test fun `monthly money is recognised by size or by nearness to payday`() {
        val payday = day1.plusDays(30)
        assertTrue(Payday.looksLikeMonthlyMoney(rs(6000), day1.plusDays(3), payday))
        assertTrue(Payday.looksLikeMonthlyMoney(rs(1500), payday.minusDays(2), payday))
        assertTrue(!Payday.looksLikeMonthlyMoney(rs(1500), day1.plusDays(3), payday))
        assertTrue(!Payday.looksLikeMonthlyMoney(rs(500), payday, payday))
    }

    @Test fun `money parses and formats in paise`() {
        assertEquals(120050, Money.parse("1,200.50"))
        assertNull(Money.parse("-5"))
        assertNull(Money.parse("abc"))
        assertEquals("₹1,23,456.50", Money.format(12345650))
        assertEquals("-₹120", Money.format(-12000))
    }
}
