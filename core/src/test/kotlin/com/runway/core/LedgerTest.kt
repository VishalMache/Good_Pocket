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
        fromSaved: Boolean = false,
        fromReserve: Boolean = false,
        at: Long? = null,
    ) = Entry(++nextId, type, rs(rupees), wallet, date, at ?: nextId, person, commitment, null, fromSaved, fromReserve)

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

    // ---- paid from the saved jar ----

    private fun jarPlan(carried: Long, rollover: Rollover = Rollover.SPREAD) = plan.copy(savedCarried = rs(carried), rollover = rollover)

    @Test fun `paying from the jar leaves today's number alone and empties the jar`() {
        val p = jarPlan(500)
        val before = snap(opening, with = p)
        val s = snap(opening, entry(TxnType.EXPENSE, 200, fromSaved = true), with = p)
        assertEquals(before.safeToSpend, s.safeToSpend)
        assertEquals(before.todayAllowance, s.todayAllowance)
        assertEquals(0L, s.spentToday)
        assertEquals(before.leftToday, s.leftToday)
        assertEquals(rs(300), s.saved)
        assertEquals(rs(200), s.savedUsed)
    }

    @Test fun `the same payment from normal money does lower the number`() {
        val p = jarPlan(500)
        val before = snap(opening, with = p)
        val s = snap(opening, entry(TxnType.EXPENSE, 200), with = p)
        assertEquals(before.safeToSpend - rs(200), s.safeToSpend)
        assertEquals(rs(200), s.spentToday)
        assertEquals(rs(500), s.saved)
    }

    @Test fun `the jar never goes below zero`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 700, fromSaved = true), with = jarPlan(500))
        assertEquals(0L, s.saved)
    }

    @Test fun `a payment from an earlier cycle is already out of the carried jar`() {
        val p = jarPlan(500)
        val old = entry(TxnType.EXPENSE, 200, date = day1.minusDays(3), fromSaved = true)
        assertEquals(rs(500), snap(opening, old, with = p).saved)
    }

    @Test fun `a payment set against an essential is not also taken from the jar`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 200, commitment = 1, fromSaved = true), with = jarPlan(500))
        assertEquals(rs(500), s.saved)
        assertEquals(0L, s.savedUsed)
    }

    @Test fun `when the jar fills from unspent days, an earlier jar payment does not lower the later days`() {
        val p = jarPlan(500, Rollover.SAVE)
        val day3 = day1.plusDays(2)
        val day5 = day1.plusDays(4)
        val without = snap(opening, today = day5, with = p)
        val with = snap(opening, entry(TxnType.EXPENSE, 300, date = day3, fromSaved = true), today = day5, with = p)
        assertEquals(without.safeToSpend, with.safeToSpend)
        assertEquals(without.todayAllowance, with.todayAllowance)
        assertEquals(without.saved - rs(300), with.saved)
    }

    @Test fun `carrying the jar into a new setup keeps it whole`() {
        // What the app stores when saving is switched off part way through a cycle.
        val p = jarPlan(500)
        val s = snap(opening, entry(TxnType.EXPENSE, 200, fromSaved = true), with = p)
        val stored = s.saved + s.savedUsed
        val again = snap(opening, entry(TxnType.EXPENSE, 200, fromSaved = true), with = jarPlan(stored / 100))
        assertEquals(s.saved, again.saved)
    }

    // ---- paid from the emergency reserve ----

    @Test fun `paying from the reserve leaves today's number alone and lowers the reserve`() {
        val before = snap(opening)
        val s = snap(opening, entry(TxnType.EXPENSE, 200, fromReserve = true))
        assertEquals(before.safeToSpend, s.safeToSpend)
        assertEquals(before.todayAllowance, s.todayAllowance)
        assertEquals(0L, s.spentToday)
        assertEquals(rs(400), s.emergency)
        assertEquals(rs(200), s.reserveUsed)
    }

    @Test fun `the same payment from normal money lowers the number and leaves the reserve whole`() {
        val before = snap(opening)
        val s = snap(opening, entry(TxnType.EXPENSE, 200))
        assertEquals(before.safeToSpend - rs(200), s.safeToSpend)
        assertEquals(rs(600), s.emergency)
        assertEquals(0L, s.reserveUsed)
    }

    @Test fun `a payment bigger than the reserve takes what is left and the rest counts as spending`() {
        val before = snap(opening)
        val s = snap(opening, entry(TxnType.EXPENSE, 800, fromReserve = true))
        assertEquals(0L, s.emergency)
        assertEquals(rs(600), s.reserveUsed)
        assertEquals(rs(200), s.spentToday)
        assertEquals(before.safeToSpend - rs(200), s.safeToSpend)
    }

    @Test fun `two reserve payments share the reserve in the order they happened`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 400, fromReserve = true), entry(TxnType.EXPENSE, 400, fromReserve = true))
        assertEquals(rs(600), s.reserveUsed)
        assertEquals(rs(200), s.spentToday)
        assertEquals(0L, s.emergency)
    }

    @Test fun `with no reserve set the payment is ordinary spending`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 200, fromReserve = true), with = plan.copy(emergency = 0))
        assertEquals(rs(200), s.spentToday)
        assertEquals(0L, s.reserveUsed)
    }

    @Test fun `a reserve payment from an earlier cycle changes nothing now`() {
        val old = entry(TxnType.EXPENSE, 200, date = day1.minusDays(3), fromReserve = true)
        val s = snap(opening, old)
        assertEquals(rs(600), s.emergency)
        assertEquals(0L, s.spentToday)
    }

    @Test fun `a reserve payment already counted when the reserve was set afresh is not taken off again`() {
        val p = plan.copy(reserveFromAt = 1_000)
        val settled = entry(TxnType.EXPENSE, 200, fromReserve = true, at = 10)
        val s = snap(opening, settled, with = p)
        assertEquals(rs(600), s.emergency)
        assertEquals(0L, s.reserveUsed)
        // It is not counted as today's spending either.
        assertEquals(0L, s.spentToday)
        val fresh = entry(TxnType.EXPENSE, 200, fromReserve = true, at = 2_000)
        assertEquals(rs(400), snap(opening, settled, fresh, with = p).emergency)
    }

    @Test fun `a payment set against an essential is not also taken from the reserve`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 200, commitment = 1, fromReserve = true))
        assertEquals(rs(600), s.emergency)
        assertEquals(0L, s.reserveUsed)
    }

    @Test fun `if both are set the reserve pays and the jar is untouched`() {
        val s = snap(opening, entry(TxnType.EXPENSE, 200, fromSaved = true, fromReserve = true), with = jarPlan(500))
        assertEquals(rs(500), s.saved)
        assertEquals(rs(200), s.reserveUsed)
    }

    @Test fun `a reserve payment on an earlier day does not lower the later days`() {
        val p = plan.copy(rollover = Rollover.SAVE)
        val day3 = day1.plusDays(2)
        val day5 = day1.plusDays(4)
        val without = snap(opening, today = day5, with = p)
        val with = snap(opening, entry(TxnType.EXPENSE, 300, date = day3, fromReserve = true), today = day5, with = p)
        assertEquals(without.safeToSpend, with.safeToSpend)
        assertEquals(without.todayAllowance, with.todayAllowance)
        assertEquals(without.saved, with.saved)
        assertEquals(rs(300), with.emergency)
    }

    @Test fun `jar and reserve payments together leave the number alone`() {
        val p = jarPlan(500)
        val before = snap(opening, with = p)
        val s = snap(
            opening,
            entry(TxnType.EXPENSE, 100, fromSaved = true),
            entry(TxnType.EXPENSE, 150, fromReserve = true),
            with = p,
        )
        assertEquals(before.safeToSpend, s.safeToSpend)
        assertEquals(before.todayAllowance, s.todayAllowance)
        assertEquals(rs(400), s.saved)
        assertEquals(rs(450), s.emergency)
    }
}
