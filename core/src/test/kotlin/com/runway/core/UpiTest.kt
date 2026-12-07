package com.runway.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class UpiTest {
    @Test fun `reads the payee, name and amount`() {
        val link = assertNotNull(UpiLink.parse("upi://pay?pa=sharma@okaxis&pn=Sharma%20Tea&am=25.50&cu=INR"))
        assertEquals("sharma@okaxis", link.payee)
        assertEquals("Sharma Tea", link.displayName)
        assertEquals(2550, link.amount)
        assertEquals(link.raw, link.payUri(9999))
    }

    @Test fun `adds the chosen amount to an open code and keeps the other fields`() {
        val link = assertNotNull(UpiLink.parse("upi://pay?pa=shop@ybl&mc=5411"))
        assertNull(link.amount)
        assertEquals("shop@ybl", link.displayName)
        assertEquals("upi://pay?pa=shop@ybl&mc=5411&am=40.05&cu=INR", link.payUri(4005))
    }

    @Test fun `other codes are rejected`() {
        assertNull(UpiLink.parse("https://example.com/?pa=a@b"))
        assertNull(UpiLink.parse("upi://pay?pn=NoPayee"))
        assertNull(UpiLink.parse("hello"))
    }
}
