package com.runway.app.data

import android.content.Context
import com.runway.core.KittyExpense
import org.json.JSONArray
import org.json.JSONObject

data class KittyGroup(val members: List<String> = emptyList(), val expenses: List<KittyExpense> = emptyList())

/** The shared kitty. It is only a tally between people, so it is kept apart from the money records. */
class KittyStore(context: Context) {
    private val prefs = context.getSharedPreferences("kitty", Context.MODE_PRIVATE)

    fun load(): KittyGroup {
        val text = prefs.getString("group", null) ?: return KittyGroup()
        return runCatching {
            val root = JSONObject(text)
            KittyGroup(
                root.getJSONArray("members").strings(),
                root.getJSONArray("expenses").let { list ->
                    (0 until list.length()).map { i ->
                        val e = list.getJSONObject(i)
                        KittyExpense(e.getString("what"), e.getLong("amount"), e.getString("paidBy"), e.getJSONArray("between").strings())
                    }
                },
            )
        }.getOrDefault(KittyGroup())
    }

    fun save(group: KittyGroup) {
        val expenses = JSONArray()
        group.expenses.forEach {
            expenses.put(
                JSONObject().put("what", it.what).put("amount", it.amount).put("paidBy", it.paidBy)
                    .put("between", JSONArray(it.between)),
            )
        }
        val root = JSONObject().put("members", JSONArray(group.members)).put("expenses", expenses)
        prefs.edit().putString("group", root.toString()).apply()
    }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }
}
