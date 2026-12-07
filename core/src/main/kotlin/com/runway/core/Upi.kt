package com.runway.core

import java.net.URLDecoder
import java.net.URLEncoder

/** A UPI payment QR code. [raw] is kept so the payment app receives exactly what the shop printed. */
data class UpiLink(val raw: String, val payee: String, val name: String, val amount: Long?) {
    val displayName: String get() = name.ifBlank { payee }

    /** The link to hand to a payment app. A code that already names an amount is passed on untouched. */
    fun payUri(chosen: Long): String {
        if (amount != null) return raw
        val rupees = "${chosen / 100}.${(chosen % 100).toString().padStart(2, '0')}"
        val kept = raw.substringAfter('?').split('&').filter { part ->
            part.isNotEmpty() && part.substringBefore('=').lowercase() !in setOf("am", "cu")
        }
        return "upi://pay?" + (kept + "am=${URLEncoder.encode(rupees, "UTF-8")}" + "cu=INR").joinToString("&")
    }

    companion object {
        /** Returns null for anything that is not a UPI payment code. */
        fun parse(text: String): UpiLink? {
            val raw = text.trim()
            // Some printed codes write "upi://pay/?" with an extra slash.
            val start = raw.substringBefore('?').trimEnd('/')
            if (!start.equals("upi://pay", ignoreCase = true) || '?' !in raw) return null
            val values = raw.substringAfter('?').split('&').filter { '=' in it }.associate {
                it.substringBefore('=').lowercase() to decode(it.substringAfter('='))
            }
            val payee = values["pa"]?.trim().orEmpty()
            if ('@' !in payee) return null
            val amount = values["am"]?.let { Money.parse(it) }?.takeIf { it > 0 }
            return UpiLink(raw, payee, values["pn"]?.trim().orEmpty(), amount)
        }

        private fun decode(value: String) = try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: IllegalArgumentException) {
            value
        }
    }
}
