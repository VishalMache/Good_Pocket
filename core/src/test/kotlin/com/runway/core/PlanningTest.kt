package com.runway.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun rs(rupees: Long) = rupees * 100

class PlanningTest {
    private val day1 = LocalDate.of(2026, 12, 1)
    private val plan = Plan(start = day1, nextPayday = day1.plusDays(30), emergency = rs(600))
    private var nextId = 0L

    private fun entry(
        type: TxnType,
        rupees: Long,
        date: LocalDate = day1,
        person: Long? = null,
        commitment: Long? = null,
        due: LocalDate? = null,
    ) = Entry(++nextId, type, rs(rupees), Wallet.BANK, date, nextId, person, commitment, due?.toEpochDay())

    private fun snap(
        vararg entries: Entry,
        commitments: List<Commitment> = emptyList(),
        today: LocalDate = day1,
        with: Plan = plan,
    ) = Ledger.snapshot(entries.toList(), commitments, with, today)

    private val opening get() = entry(TxnType.OPENING, 6000)

    // ---- borrowed money ----

    @Test fun `borrowed money is kept aside so it does not inflate the daily number`() {
        val base = snap(opening)
        val s = snap(opening, entry(TxnType.BORROW, 1000, person = 1, due = day1.plusDays(10)))
        assertEquals(rs(7000), s.bank)
        assertEquals(rs(1000), s.owing)
        assertEquals(rs(1000), s.debtReserved)
        assertEquals(base.todayAllowance, s.todayAllowance)
    }

    @Test fun `borrowed money with no date is kept aside too`() {
        val s = snap(opening, entry(TxnType.BORROW, 1000, person = 1))
        assertEquals(rs(1000), s.debtReserved)
    }

    @Test fun `a debt due after payday is not kept aside yet`() {
        val s = snap(opening, entry(TxnType.BORROW, 1000, person = 1, due = day1.plusDays(60)))
        assertEquals(rs(1000), s.owing)
        assertEquals(0, s.debtReserved)
        assertTrue(s.todayAllowance > snap(opening).todayAllowance)
    }

    @Test fun `paying back a debt leaves the daily number alone`() {
        val base = snap(opening)
        val s = snap(
            opening,
            entry(TxnType.BORROW, 1000, person = 1, due = day1.plusDays(10)),
            entry(TxnType.PAYBACK, 400, person = 1),
        )
        assertEquals(rs(600), s.owing)
        assertEquals(rs(600), s.debtReserved)
        assertEquals(base.todayAllowance, s.todayAllowance)
        val cleared = snap(opening, entry(TxnType.BORROW, 1000, person = 1), entry(TxnType.PAYBACK, 1000, person = 1))
        assertEquals(0, cleared.owing)
        assertEquals(rs(6000), cleared.bank)
    }

    @Test fun `debts are tracked per person and do not mix with money lent`() {
        val entries = listOf(
            entry(TxnType.BORROW, 500, person = 1),
            entry(TxnType.LEND, 300, person = 1),
            entry(TxnType.BORROW, 200, person = 2),
            entry(TxnType.PAYBACK, 200, person = 2),
        )
        assertEquals(mapOf(1L to rs(500)), Ledger.debts(entries))
        assertEquals(mapOf(1L to rs(300)), Ledger.receivables(entries))
    }

    // ---- sinking funds ----

    private val trip = Commitment(7, "Trip home", rs(1200), Frequency.GOAL, dueOn = day1.plusDays(40), since = day1)

    @Test fun `a fund sets money aside a little each day`() {
        val first = snap(opening, commitments = listOf(trip))
        assertEquals(rs(30), first.fundsReserved)
        assertEquals(rs(30), first.funds.single().perDay)
        val later = snap(opening, commitments = listOf(trip), today = day1.plusDays(9))
        assertEquals(rs(300), later.fundsReserved)
        val due = snap(opening, commitments = listOf(trip), today = day1.plusDays(40))
        assertEquals(rs(1200), due.fundsReserved)
    }

    @Test fun `a fund lowers the daily number`() {
        val without = snap(opening)
        val with = snap(opening, commitments = listOf(trip))
        assertEquals(without.safeToSpend - rs(30), with.safeToSpend)
        assertTrue(with.todayAllowance < without.todayAllowance)
    }

    @Test fun `paying for the fund uses it up and leaves the daily spend untouched`() {
        val day = day1.plusDays(20)
        val s = snap(
            opening,
            entry(TxnType.EXPENSE, 1200, date = day, commitment = 7),
            commitments = listOf(trip),
            today = day,
        )
        assertEquals(0, s.spentToday)
        assertEquals(0, s.fundsReserved)
        assertEquals(rs(1200), s.funds.single().spent)
    }

    @Test fun `funds and recurring essentials do not interfere`() {
        val essentials = Commitment(1, "Food", rs(3000), Frequency.MONTHLY)
        val s = snap(opening, commitments = listOf(essentials, trip))
        assertEquals(rs(3000), s.reserved)
        assertEquals(1, s.essentials.size)
        assertEquals(1, s.funds.size)
    }

    // ---- first-days guard ----

    @Test fun `the guard lowers the first five days and then lets go`() {
        val guarded = plan.copy(firstDaysGuard = true)
        val normal = snap(opening).todayAllowance
        val first = snap(opening, with = guarded)
        assertEquals(normal * 4 / 5, first.todayAllowance)
        assertTrue(first.guardActive)
        val sixth = snap(opening, today = day1.plusDays(5), with = guarded)
        assertEquals(snap(opening, today = day1.plusDays(5)).todayAllowance, sixth.todayAllowance)
        assertEquals(false, sixth.guardActive)
    }

    @Test fun `the guard does nothing when unspent money is being saved`() {
        val saving = plan.copy(firstDaysGuard = true, rollover = Rollover.SAVE)
        assertEquals(false, snap(opening, with = saving).guardActive)
    }

    @Test fun `money held back by the guard is spread over later days`() {
        val guarded = plan.copy(firstDaysGuard = true)
        val early = snap(opening, with = guarded).todayAllowance
        val later = snap(opening, today = day1.plusDays(5), with = guarded).todayAllowance
        assertTrue(later > early)
        assertEquals(snap(opening, today = day1.plusDays(5)).todayAllowance, later)
    }

    // ---- lend check ----

    @Test fun `repayment history averages the last loans`() {
        val entries = listOf(
            entry(TxnType.LEND, 500, date = day1, person = 1),
            entry(TxnType.REPAYMENT, 500, date = day1.plusDays(10), person = 1),
            entry(TxnType.LEND, 300, date = day1.plusDays(20), person = 1),
            entry(TxnType.REPAYMENT, 300, date = day1.plusDays(26), person = 1),
        )
        val history = assertNotNull(Lending.history(entries, 1))
        assertEquals(2, history.loans)
        assertEquals(8, history.averageDays)
    }

    @Test fun `partial repayments only count once the loan is closed`() {
        val entries = listOf(
            entry(TxnType.LEND, 500, date = day1, person = 1),
            entry(TxnType.REPAYMENT, 200, date = day1.plusDays(2), person = 1),
            entry(TxnType.REPAYMENT, 300, date = day1.plusDays(12), person = 1),
        )
        assertEquals(12, Lending.history(entries, 1)?.averageDays)
        val open = listOf(
            entry(TxnType.LEND, 500, date = day1, person = 1),
            entry(TxnType.REPAYMENT, 200, date = day1.plusDays(2), person = 1),
        )
        assertNull(Lending.history(open, 1))
        assertNull(Lending.history(emptyList(), 1))
    }

    // ---- weekly review ----

    private val today = LocalDate.of(2026, 12, 20)

    private fun spend(daysAgo: Long, rupees: Long, category: String) = Spend(today.minusDays(daysAgo), rs(rupees), category)

    @Test fun `weekly review compares this week with the last`() {
        val review = Weekly.review(
            listOf(spend(0, 400, "Food"), spend(3, 200, "Travel"), spend(8, 300, "Food"), spend(30, 999, "Fun")),
            today,
        )
        assertEquals(rs(600), review.spent)
        assertEquals(rs(300), review.previousSpent)
        assertEquals("Food", review.categories.first().name)
        assertEquals(rs(300), review.categories.first().previous)
    }

    @Test fun `many small spends become the tip`() {
        val spends = (0L..5L).map { spend(it, 40, "Food") } + spend(2, 400, "Bills")
        val review = Weekly.review(spends, today)
        assertEquals(6, review.smallCount)
        assertTrue(review.tip.contains("small spends"), review.tip)
    }

    @Test fun `a category that jumped becomes the tip`() {
        val review = Weekly.review(listOf(spend(1, 900, "Fun"), spend(2, 500, "Food"), spend(3, 150, "Travel"), spend(9, 300, "Fun"), spend(10, 500, "Food")), today)
        assertTrue(review.tip.startsWith("Fun went up"), review.tip)
    }

    @Test fun `a thin week asks for more data instead of guessing`() {
        val review = Weekly.review(listOf(spend(1, 300, "Food")), today)
        assertTrue(review.tip.startsWith("Only 1 spend was recorded"), review.tip)
    }

    @Test fun `an empty week and a cheaper week have their own tips`() {
        assertTrue(Weekly.review(emptyList(), today).tip.startsWith("Nothing was recorded"))
        val cheaper = Weekly.review(listOf(spend(1, 150, "Food"), spend(2, 150, "Food"), spend(3, 150, "Food"), spend(9, 900, "Food")), today)
        assertTrue(cheaper.tip.contains("less than last week"), cheaper.tip)
    }

    // ---- recurring payments ----

    private fun charge(key: String, rupees: Long, date: LocalDate, name: String = key) = Charge(key, name, rs(rupees), date)

    @Test fun `a monthly payment is found`() {
        val found = Subscriptions.detect(
            listOf(charge("netflix", 199, today.minusDays(62), "Netflix"), charge("netflix", 199, today.minusDays(31), "Netflix"), charge("netflix", 199, today.minusDays(1), "Netflix")),
            today,
        )
        val sub = found.single()
        assertEquals(Frequency.MONTHLY, sub.every)
        assertEquals(rs(199), sub.amount)
        assertEquals(today.minusDays(1).plusMonths(1), sub.next)
    }

    @Test fun `uneven or changing payments are not mistaken for subscriptions`() {
        assertTrue(Subscriptions.detect(listOf(charge("a", 200, today.minusDays(40)), charge("a", 200, today.minusDays(15))), today).isEmpty())
        assertTrue(Subscriptions.detect(listOf(charge("a", 200, today.minusDays(60)), charge("a", 500, today.minusDays(30))), today).isEmpty())
        assertTrue(Subscriptions.detect(listOf(charge("tea", 20, today.minusDays(60)), charge("tea", 20, today.minusDays(30))), today).isEmpty())
        assertTrue(Subscriptions.detect(listOf(charge("a", 200, today.minusDays(30))), today).isEmpty())
    }

    @Test fun `a weekly payment needs three payments and handled ones are skipped`() {
        val weekly = listOf(charge("gym", 300, today.minusDays(14)), charge("gym", 300, today.minusDays(7)), charge("gym", 300, today))
        assertEquals(Frequency.WEEKLY, Subscriptions.detect(weekly, today).single().every)
        assertTrue(Subscriptions.detect(weekly.take(2), today).isEmpty())
        assertTrue(Subscriptions.detect(weekly, today, ignore = setOf("gym")).isEmpty())
    }

    // ---- wishlist ----

    @Test fun `the skip plan asks for a small part of the day`() {
        // Skipping 40% of a ₹300 day is ₹120, so ₹1,400 over 14 days (₹100 a day) fits.
        val quick = Wishlist.skipPlan(rs(1400), rs(300))
        assertEquals(14, quick.days)
        assertEquals(rs(100), quick.perDay)
        // On a ₹100 day the same price needs a longer plan.
        val slow = Wishlist.skipPlan(rs(1400), rs(100))
        assertEquals(45, slow.days)
        assertTrue(slow.perDay * 100 <= rs(100) * 40)
        assertEquals(30, Wishlist.skipPlan(rs(1200), rs(100)).days)
        assertEquals(90, Wishlist.skipPlan(rs(50000), rs(100)).days)
    }

    @Test fun `days of spending is shown only when there is an allowance`() {
        assertEquals(1.4, Wishlist.daysOfSpending(rs(140), rs(100)))
        assertNull(Wishlist.daysOfSpending(rs(140), 0))
        assertEquals(Wishlist.readyAt(1_000), 1_000 + 48 * 3_600_000L)
    }
}
