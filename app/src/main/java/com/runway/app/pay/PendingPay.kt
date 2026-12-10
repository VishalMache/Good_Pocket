package com.runway.app.pay

import android.content.Context

/** A payment handed to a UPI app, waiting for the user to say whether it went through. */
data class PendingPay(val amount: Long, val name: String, val payee: String, val category: String, val at: Long,
    /** Set when the payment settles a group split: the group, who is being paid, and who pays. */
    val kitty: String = "", val toUser: String = "", val fromUser: String = "",
) {
    companion object {
        private const val KEEP_MILLIS = 60 * 60_000L
        private fun prefs(context: Context) = context.getSharedPreferences("scanpay", Context.MODE_PRIVATE)

        /** Stored on disk because Android may close Tuckday while the payment app is in front. */
        fun save(context: Context, pay: PendingPay) {
            prefs(context).edit()
                .putLong("amount", pay.amount).putString("name", pay.name).putString("payee", pay.payee)
                .putString("category", pay.category).putLong("at", pay.at)
                .putString("kitty", pay.kitty).putString("toUser", pay.toUser).putString("fromUser", pay.fromUser)
                .apply()
        }

        fun load(context: Context): PendingPay? {
            val p = prefs(context)
            val at = p.getLong("at", 0)
            if (System.currentTimeMillis() - at > KEEP_MILLIS) return null
            return PendingPay(
                p.getLong("amount", 0), p.getString("name", "").orEmpty(), p.getString("payee", "").orEmpty(),
                p.getString("category", "Other").orEmpty(), at,
                p.getString("kitty", "").orEmpty(), p.getString("toUser", "").orEmpty(), p.getString("fromUser", "").orEmpty(),
            )
        }

        fun clear(context: Context) = prefs(context).edit().clear().apply()
    }
}
