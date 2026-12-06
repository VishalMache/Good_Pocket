package com.runway.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val GPAY = "com.google.android.apps.nbu.paisa.user"
private const val SMS = "com.google.android.apps.messaging"

/**
 * These samples are modelled on common formats, not copied from real devices.
 * Add real messages here (with account numbers removed) as they are collected.
 */
class CaptureTest {
    private val app = SourceKind.PAYMENT_APP
    private val sms = SourceKind.MESSAGING

    private fun check(kind: SourceKind, text: String, paise: Long, direction: Direction, name: String?) {
        val p = PaymentParser.parse(kind, "", text) ?: error("not parsed: $text")
        assertEquals(paise, p.amount, text)
        assertEquals(direction, p.direction, text)
        assertEquals(name, p.counterparty, text)
    }

    @Test fun `payment app messages`() {
        check(app, "You paid ₹40 to Sharma Tea", 4000, Direction.DEBIT, "Sharma Tea")
        check(app, "Rahul Kumar paid you ₹500.00", 50000, Direction.CREDIT, "Rahul Kumar")
        check(app, "Received ₹250 from Priya", 25000, Direction.CREDIT, "Priya")
    }

    @Test fun `bank sms messages`() {
        check(sms, "Sent Rs.40.00 From HDFC Bank A/C *1234 To SHARMA TEA On 05/12/26 Ref 633912", 4000, Direction.DEBIT, "SHARMA TEA")
        check(sms, "Dear UPI user A/C X1234 debited by 40.0 on date 05Dec26 trf to SHARMA TEA Refno 633912", 4000, Direction.DEBIT, "SHARMA TEA")
        check(sms, "ICICI Bank Acct XX123 debited for Rs 120.00 on 05-Dec-26; CITY MART credited. UPI:633912", 12000, Direction.DEBIT, "CITY MART")
        check(sms, "Rs 500.00 withdrawn from A/c XX1234 at ATM. Avl Bal Rs 2,000.00", 50000, Direction.WITHDRAWAL, null)
    }

    @Test fun `upi id becomes the merchant key`() {
        val p = PaymentParser.parse(sms, "", "A/c XX12 debited Rs.60 to VPA sharmatea@okaxis UPI Ref 1")!!
        assertEquals("sharmatea@okaxis", p.merchantKey)
    }

    @Test fun `non payments are ignored`() {
        listOf(
            "123456 is your OTP for Rs 500 payment from A/c XX12",
            "Rahul has requested Rs 200 from you via UPI",
            "Your payment of ₹40 to Sharma Tea failed",
            "Rs 299 will be debited from your account tomorrow",
            "You won a cashback of ₹50",
        ).forEach { assertNull(PaymentParser.parse(app, "", it), it) }
    }

    @Test fun `chat messages and unknown apps are ignored`() {
        assertNull(PaymentParser.parse(sms, "Mom", "I paid Rs 500 to the electrician"))
        assertNull(PaymentParser.kindOf("com.whatsapp"))
        assertEquals(SourceKind.PAYMENT_APP, PaymentParser.kindOf(GPAY))
    }

    @Test fun `app and bank report one payment once, two payments stay two`() {
        val payment = ParsedPayment(1000, Direction.DEBIT, "Tea", null)
        val first = Seen(1, 1000, Direction.DEBIT, at = 0, sources = setOf(GPAY), fingerprint = 11)
        assertEquals(1, Dedupe.match(SMS, 22, payment, 20_000, listOf(first))?.id)
        val bothSeen = first.copy(sources = setOf(GPAY, SMS))
        assertNull(Dedupe.match(GPAY, 33, payment, 90_000, listOf(bothSeen)))
        assertNull(Dedupe.match(GPAY, 33, payment, 30_000, listOf(first)))
    }

    @Test fun `an old notification posted again is not a new payment`() {
        val payment = ParsedPayment(2500, Direction.DEBIT, "Tea", null)
        val first = Seen(1, 2500, Direction.DEBIT, at = 1_000, sources = setOf(SMS), fingerprint = 11)
        val nextDay = 1_000 + 26 * 60 * 60_000L
        // Same message with a transaction number, shown again a day later.
        assertEquals(1, Dedupe.match(SMS, 11, payment, nextDay, listOf(first), unique = true)?.id)
        // Same message keeping its original time.
        assertEquals(1, Dedupe.match(SMS, 11, payment, 1_000, listOf(first))?.id)
        // Identical wording with no reference at a new time is a second cup of tea.
        assertNull(Dedupe.match(SMS, 11, payment, nextDay, listOf(first)))
    }

    @Test fun `reference numbers and notification times`() {
        assertTrue(Dedupe.hasReference("debited by 40.0 trf to SHARMA TEA Refno 633912001"))
        assertTrue(Dedupe.hasReference("Rs 500 credited. UPI Ref 633912002"))
        assertTrue(!Dedupe.hasReference("You paid ₹40 to Sharma Tea"))
        assertTrue(!Dedupe.hasReference("Rs 40 debited. Not you? Call 18002586161"))
        assertEquals(500, Dedupe.paymentTime(500, 90_000))
        assertEquals(90_000, Dedupe.paymentTime(0, 90_000))
        assertTrue(Dedupe.isStale(0, 25 * 60 * 60_000L))
    }

    @Test fun `repayment suggestions match on name`() {
        val people = mapOf(1L to "Rahul", 2L to "Priya Singh")
        assertEquals(listOf(1L), NameMatch.candidates("RAHUL KUMAR", people))
        assertEquals(emptyList(), NameMatch.candidates("City Mart", people))
    }
}
