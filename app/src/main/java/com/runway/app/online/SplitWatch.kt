package com.runway.app.online

import android.content.Context
import com.runway.app.RunwayApp
import com.runway.core.Money
import org.json.JSONObject
import kotlin.math.abs

/**
 * Tells you when someone else changes a group you are in: a bill that involves you is added, changed or removed,
 * a payment to or from you is recorded or undone, someone joins, or the group is renamed.
 *
 * It works by comparing each fresh copy of your groups with the last one it saw. What you do yourself is never
 * announced to you, and opening the app brings the last-seen copy up to date without any notices, since you can
 * see the changes on screen.
 */
object SplitWatch {
    private lateinit var app: RunwayApp

    fun attach(app: RunwayApp) {
        this.app = app
    }

    private val prefs get() = app.getSharedPreferences("splitwatch", Context.MODE_PRIVATE)

    fun enabled(context: Context) = context.getSharedPreferences("splitwatch", Context.MODE_PRIVATE).getBoolean("on", true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences("splitwatch", Context.MODE_PRIVATE).edit().putBoolean("on", on).apply()
    }

    /** One thing worth telling someone about. [key] keeps the same event from being announced twice. */
    class Alert(val groupId: String, val group: String, val text: String, val key: String)

    private class ExpenseSnap(val fingerprint: Int, val what: String, val amount: Long, val paidByMe: Boolean, val myShare: Long, val by: String?) {
        val involved get() = paidByMe || myShare >= 0
        val effect get() = (if (paidByMe) amount else 0L) - myShare.coerceAtLeast(0)
    }

    private class PaymentSnap(val from: String, val to: String, val amount: Long, val by: String?)

    private class GroupSnap(
        val name: String,
        val meId: String,
        val members: Map<String, Pair<Boolean, String>>,
        val expenses: Map<String, ExpenseSnap>,
        val payments: Map<String, PaymentSnap>,
    )

    // ---- reading the groups into a snapshot, and back from storage ----

    private fun snapOf(view: GroupView): GroupSnap? {
        val me = view.me ?: return null
        return GroupSnap(
            view.group.name,
            me.id,
            view.members.associate { it.id to (it.joined to it.name) },
            view.expenses.associate { e ->
                val shares = view.shares[e.id].orEmpty()
                val mine = shares.firstOrNull { it.memberId == me.id }?.amount ?: -1L
                e.id to ExpenseSnap(
                    (e.what + "|" + e.amount + "|" + e.paidBy + "|" + shares.sortedBy { it.memberId }.joinToString { it.memberId + ":" + it.amount }).hashCode(),
                    e.what, e.amount, e.paidBy == me.id, mine, e.createdBy,
                )
            },
            view.payments.associate { it.id to PaymentSnap(it.from, it.to, it.amount, it.createdBy) },
        )
    }

    private fun write(snaps: Map<String, GroupSnap>): String {
        val root = JSONObject()
        snaps.forEach { (id, g) ->
            root.put(
                id,
                JSONObject()
                    .put("n", g.name).put("me", g.meId)
                    .put("m", JSONObject().also { o -> g.members.forEach { (k, v) -> o.put(k, (if (v.first) "1" else "0") + v.second) } })
                    .put(
                        "e",
                        JSONObject().also { o ->
                            g.expenses.forEach { (k, e) ->
                                o.put(k, JSONObject().put("f", e.fingerprint).put("w", e.what).put("a", e.amount).put("p", e.paidByMe).put("s", e.myShare).put("c", e.by ?: ""))
                            }
                        },
                    )
                    .put(
                        "p",
                        JSONObject().also { o ->
                            g.payments.forEach { (k, p) ->
                                o.put(k, JSONObject().put("f", p.from).put("t", p.to).put("a", p.amount).put("c", p.by ?: ""))
                            }
                        },
                    ),
            )
        }
        return root.toString()
    }

    private fun read(text: String): Map<String, GroupSnap> {
        val root = JSONObject(text)
        return root.keys().asSequence().associateWith { id ->
            val g = root.getJSONObject(id)
            val m = g.getJSONObject("m")
            val e = g.getJSONObject("e")
            val p = g.getJSONObject("p")
            GroupSnap(
                g.getString("n"), g.getString("me"),
                m.keys().asSequence().associateWith { k -> m.getString(k).let { (it[0] == '1') to it.substring(1) } },
                e.keys().asSequence().associateWith { k ->
                    val o = e.getJSONObject(k)
                    ExpenseSnap(o.getInt("f"), o.getString("w"), o.getLong("a"), o.getBoolean("p"), o.getLong("s"), o.getString("c").ifEmpty { null })
                },
                p.keys().asSequence().associateWith { k ->
                    val o = p.getJSONObject(k)
                    PaymentSnap(o.getString("f"), o.getString("t"), o.getLong("a"), o.getString("c").ifEmpty { null })
                },
            )
        }
    }

    // ---- comparing ----

    private fun name(snap: GroupSnap, memberId: String) = if (memberId == snap.meId) "You" else snap.members[memberId]?.second ?: "Someone"

    /** The member behind a signed-in user id, as the group knows them. */
    private fun byUser(view: GroupView, userId: String?) = view.members.firstOrNull { it.userId == userId && userId != null }?.name

    private fun owe(effect: Long) = when {
        effect > 0 -> "You're owed ${Money.format(effect)}."
        effect < 0 -> "You owe ${Money.format(-effect)}."
        else -> "Nothing for you to pay."
    }

    /** What changed since [old], from the point of view of [me]. Pure, so it can be checked on its own. */
    private fun compare(old: GroupSnap, view: GroupView, me: String): List<Alert> {
        val now = snapOf(view) ?: return emptyList()
        val g = view.group
        val out = ArrayList<Alert>()
        fun add(key: String, text: String) = out.add(Alert(g.id, now.name, text, g.id + ":" + key))

        if (old.name != now.name) add("rename:${now.name}", "Renamed from ${old.name} to ${now.name}.")

        // Someone joined by themselves.
        now.members.forEach { (id, member) ->
            val before = old.members[id]
            if (member.first && id != now.meId && (before == null || !before.first)) add("join:$id", "${member.second} joined the group.")
        }

        for (e in view.expenses) {
            val after = now.expenses.getValue(e.id)
            val before = old.expenses[e.id]
            if (e.createdBy == me) continue
            val actor = byUser(view, e.createdBy) ?: name(now, e.paidBy)
            if (before == null) {
                if (after.involved) add("add:${e.id}", "$actor added ${e.what}, ${Money.format(e.amount)}. ${owe(after.effect)}")
            } else if (before.fingerprint != after.fingerprint && (before.involved || after.involved)) {
                val change = if (before.amount != after.amount) ": ${Money.format(before.amount)} to ${Money.format(after.amount)}" else ""
                val tail = if (after.involved) " " + owe(after.effect) else " You're no longer part of it."
                add("edit:${e.id}:${after.fingerprint}", "$actor changed ${e.what}$change.$tail")
            }
        }
        // Gone: only a bill you were part of is worth a notice.
        old.expenses.forEach { (id, before) ->
            if (now.expenses.containsKey(id) || !before.involved || before.by == me) return@forEach
            val tail = when {
                before.effect > 0 -> " You're no longer owed ${Money.format(before.effect)} for it."
                before.effect < 0 -> " You no longer owe ${Money.format(-before.effect)} for it."
                else -> ""
            }
            add("gone:$id", "${before.what}, ${Money.format(before.amount)}, was removed.$tail")
        }

        for (p in view.payments) {
            if (old.payments.containsKey(p.id) || p.createdBy == me) continue
            val who = byUser(view, p.createdBy)
            val from = name(now, p.from)
            val to = name(now, p.to)
            when {
                p.to == now.meId -> add("pay:${p.id}", "$from paid you ${Money.format(p.amount)}.")
                p.from == now.meId -> add("pay:${p.id}", "${who ?: "Someone"} recorded ${Money.format(p.amount)} as paid by you to $to.")
            }
        }
        old.payments.forEach { (id, p) ->
            if (now.payments.containsKey(id) || p.by == me) return@forEach
            if (p.from == now.meId || p.to == now.meId) {
                val other = name(now, if (p.from == now.meId) p.to else p.from)
                add("unpay:$id", "A ${Money.format(p.amount)} payment between you and $other was undone, so it's owed again.")
            }
        }
        return out
    }

    // ---- entry point ----

    /**
     * Takes a fresh copy of your groups. With [announce] set it tells you what others changed since the last copy;
     * without it the last copy is only brought up to date. The first copy ever seen is never announced.
     */
    @Synchronized
    fun update(data: SplitData, me: String, announce: Boolean) {
        if (!::app.isInitialized || me.isEmpty()) return
        val keyName = "base_$me"
        val old = prefs.getString(keyName, null)?.let { runCatching { read(it) }.getOrNull() }
        val fresh = data.groups.mapNotNull { v -> snapOf(v)?.let { v.group.id to it } }.toMap()
        if (announce && old != null && enabled(app)) {
            val alerts = data.groups.flatMap { v -> old[v.group.id]?.let { compare(it, v, me) }.orEmpty() }
            alerts.groupBy { it.groupId }.forEach { (groupId, list) -> deliver(groupId, list) }
        }
        prefs.edit().putString(keyName, write(fresh)).apply()
    }

    /** A few separate notices, or one summary when there are many. */
    private fun deliver(groupId: String, list: List<Alert>) {
        val notifier = app.notifier
        val route = "split/$groupId"
        if (list.size <= 3) {
            list.forEach { notifier.splitAlert(abs(it.key.hashCode()) % 90_000 + 5_000, it.group, it.text, route, groupId) }
        } else {
            notifier.splitAlert(
                abs(("sum:$groupId").hashCode()) % 90_000 + 5_000,
                list.first().group,
                "${list.size} updates",
                route,
                groupId,
                lines = list.map { it.text },
            )
        }
    }
}
