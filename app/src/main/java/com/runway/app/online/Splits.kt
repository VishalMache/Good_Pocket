package com.runway.app.online

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.runway.core.Bill
import com.runway.core.Settlement
import com.runway.core.Split
import com.runway.core.Transfer
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

data class SGroup(val id: String, val name: String, val code: String, val joiningOpen: Boolean)

/** Someone in a group. [userId] is null until they join with the code. */
data class SMember(
    val id: String,
    val groupId: String,
    val userId: String?,
    val name: String,
    val upi: String,
    val phone: String,
    val isAdmin: Boolean,
) {
    val joined get() = userId != null
}

data class SExpense(
    val id: String,
    val groupId: String,
    val what: String,
    val amount: Long,
    val paidBy: String,
    val category: String,
    val mode: String,
    val at: Long,
    val createdBy: String? = null,
)

data class SShare(val expenseId: String, val memberId: String, val amount: Long)

data class SPayment(
    val id: String,
    val groupId: String,
    val from: String,
    val to: String,
    val amount: Long,
    val viaUpi: Boolean,
    val createdBy: String?,
    val at: Long,
)

/** One group with its balances worked out. */
class GroupView(
    val group: SGroup,
    val members: List<SMember>,
    val expenses: List<SExpense>,
    val shares: Map<String, List<SShare>>,
    val payments: List<SPayment>,
    myUserId: String,
) {
    val me: SMember? = members.firstOrNull { it.userId == myUserId }
    val isAdmin get() = me?.isAdmin == true
    val balances: Map<String, Long> by lazy {
        Split.balances(
            members.map { it.id },
            expenses.map { e -> Bill(e.paidBy, e.amount, shares[e.id].orEmpty().associate { it.memberId to it.amount }) },
            payments.map { Settlement(it.from, it.to, it.amount) },
        )
    }
    /** Person-to-person, so each payment goes to someone who actually paid for you. */
    val transfers: List<Transfer> by lazy {
        Split.pairwise(
            expenses.map { e -> Bill(e.paidBy, e.amount, shares[e.id].orEmpty().associate { it.memberId to it.amount }) },
            payments.map { Settlement(it.from, it.to, it.amount) },
        )
    }

    /** Positive: you get money back. Negative: you owe. */
    val mine: Long get() = me?.let { balances[it.id] } ?: 0
    val total: Long get() = expenses.sumOf { it.amount }
    fun member(id: String) = members.firstOrNull { it.id == id }
    fun name(id: String) = member(id)?.let { if (it.id == me?.id) "You" else it.name } ?: "Someone"

    /** What a bill did to your balance: plus if you lent, minus if you borrowed. */
    fun myEffect(expense: SExpense): Long {
        val me = me ?: return 0
        val part = shares[expense.id].orEmpty().firstOrNull { it.memberId == me.id }?.amount ?: 0
        return (if (expense.paidBy == me.id) expense.amount else 0) - part
    }

    fun involved(memberId: String) = expenses.any { e -> e.paidBy == memberId || shares[e.id].orEmpty().any { it.memberId == memberId } } ||
        payments.any { it.from == memberId || it.to == memberId }
}

data class SplitData(val groups: List<GroupView>) {
    fun group(id: String) = groups.firstOrNull { it.group.id == id }
    val owedToMe get() = groups.sumOf { it.mine.coerceAtLeast(0) }
    val iOwe get() = groups.sumOf { (-it.mine).coerceAtLeast(0) }
}

/** What the join screen shows before joining. */
data class GroupPreview(val id: String, val name: String, val alreadyIn: Boolean, val people: Int, val waiting: List<Pair<String, String>>)

/** Shared split groups. Everything is read and written on the server; this keeps the latest copy. */
object Splits {
    var data by mutableStateOf<SplitData?>(null)
        private set
    var loading by mutableStateOf(false)
        private set

    fun clear() {
        data = null
    }

    private fun time(text: String) = OffsetDateTime.parse(text).toInstant().toEpochMilli()
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else getString(key)

    /** Reloads every group you are in. Throws [Failure] with a message to show. */
    suspend fun refresh(announce: Boolean = false) {
        if (!Online.signedIn) {
            data = null
            return
        }
        loading = true
        try {
            // The five tables are asked for together, so the wait is the slowest one, not all of them added up.
            // Signing in again is settled by the first read, before the rest go out.
            val groupRows = Online.rows("split_groups?select=id,name,invite_code,joining_open&order=created_at.desc")
            val (memberRows, expenseRows, shareRows, paymentRows) = coroutineScope {
                listOf(
                    "split_members?select=*&order=created_at.asc",
                    "split_expenses?select=*&order=spent_at.desc",
                    "split_shares?select=*",
                    "split_payments?select=*&order=created_at.desc",
                ).map { async { Online.rows(it) } }.awaitAll()
            }
            val groups = groupRows.objects()
                .map { SGroup(it.getString("id"), it.getString("name"), it.getString("invite_code"), it.getBoolean("joining_open")) }
            val members = memberRows.objects().map {
                SMember(
                    it.getString("id"), it.getString("group_id"), it.text("user_id"), it.getString("name"),
                    it.getString("upi"), it.getString("phone"), it.getBoolean("is_admin"),
                )
            }
            val expenses = expenseRows.objects().map {
                SExpense(
                    it.getString("id"), it.getString("group_id"), it.getString("what"), it.getLong("amount"),
                    it.getString("paid_by"), it.getString("category"), it.getString("mode"), time(it.getString("spent_at")),
                    it.text("created_by"),
                )
            }
            val shares = shareRows.objects()
                .map { SShare(it.getString("expense_id"), it.getString("member_id"), it.getLong("amount")) }
                .groupBy { it.expenseId }
            val payments = paymentRows.objects().map {
                SPayment(
                    it.getString("id"), it.getString("group_id"), it.getString("from_member"), it.getString("to_member"),
                    it.getLong("amount"), it.getBoolean("via_upi"), it.text("created_by"), time(it.getString("created_at")),
                )
            }
            data = SplitData(
                groups.map { g ->
                    GroupView(
                        g, members.filter { it.groupId == g.id }, expenses.filter { it.groupId == g.id },
                        shares, payments.filter { it.groupId == g.id }, Online.userId,
                    )
                },
            )
            // Changes made while you were away are announced only when this is a background check.
            SplitWatch.update(data!!, Online.userId, announce)
        } finally {
            loading = false
        }
    }

    private suspend fun call(name: String, args: JSONObject): String = Online.rpc(name, args)

    /** Creates a group with you as its admin. [others] are names and phone numbers. Returns the group id. */
    suspend fun create(name: String, myName: String, myUpi: String, myPhone: String, others: List<Pair<String, String>>): String {
        val list = JSONArray().apply { others.forEach { (n, p) -> put(JSONObject().put("name", n).put("phone", p)) } }
        val id = call(
            "create_split_group",
            JSONObject().put("group_name", name).put("my_name", myName).put("my_upi", myUpi).put("my_phone", myPhone).put("others", list),
        ).trim('"')
        refresh()
        return id
    }

    suspend fun preview(code: String): GroupPreview {
        val o = JSONObject(call("preview_split_group", JSONObject().put("code", code)))
        if (o.has("error")) throw Failure(o.getString("error"))
        val waiting = o.getJSONArray("waiting").objects().map { it.getString("id") to it.getString("name") }
        return GroupPreview(o.getString("id"), o.getString("name"), o.getBoolean("member"), o.getInt("people"), waiting)
    }

    suspend fun join(code: String, myName: String, myUpi: String, myPhone: String, claim: String?): String {
        val args = JSONObject().put("code", code).put("my_name", myName).put("my_upi", myUpi).put("my_phone", myPhone)
            .put("claim", claim ?: JSONObject.NULL)
        val id = call("join_split_group", args).trim('"')
        if (id.isEmpty() || id == "null") throw Failure("No open group with that code.")
        refresh()
        return id
    }

    suspend fun editMember(memberId: String, name: String, upi: String, phone: String) {
        call("edit_split_member", JSONObject().put("member", memberId).put("new_name", name).put("new_upi", upi).put("new_phone", phone))
        refresh()
    }

    suspend fun addMember(groupId: String, name: String, phone: String) {
        call("add_split_member", JSONObject().put("g", groupId).put("member_name", name).put("member_phone", phone))
        refresh()
    }

    suspend fun removeMember(memberId: String) {
        call("remove_split_member", JSONObject().put("member", memberId))
        refresh()
    }

    suspend fun saveExpense(groupId: String, expenseId: String?, what: String, amount: Long, paidBy: String, category: String, mode: String, parts: Map<String, Long>) {
        val list = JSONArray().apply { parts.forEach { (m, a) -> put(JSONObject().put("member", m).put("amount", a)) } }
        call(
            "save_split_expense",
            JSONObject().put("g", groupId).put("expense", expenseId ?: JSONObject.NULL).put("what_for", what).put("amt", amount)
                .put("payer", paidBy).put("cat", category).put("split_mode", mode).put("parts", list),
        )
        refresh()
    }

    suspend fun deleteExpense(expenseId: String) {
        call("delete_split_expense", JSONObject().put("expense", expenseId))
        refresh()
    }

    suspend fun recordPayment(groupId: String, from: String, to: String, amount: Long, viaUpi: Boolean) {
        call("record_split_payment", JSONObject().put("g", groupId).put("from_m", from).put("to_m", to).put("amt", amount).put("upi", viaUpi))
        refresh()
    }

    suspend fun deletePayment(paymentId: String) {
        call("delete_split_payment", JSONObject().put("payment", paymentId))
        refresh()
    }

    suspend fun rename(groupId: String, name: String) {
        call("rename_split_group", JSONObject().put("g", groupId).put("new_name", name))
        refresh()
    }

    suspend fun resetCode(groupId: String) {
        call("reset_split_code", JSONObject().put("g", groupId))
        refresh()
    }

    suspend fun setJoining(groupId: String, open: Boolean) {
        call("set_split_joining", JSONObject().put("g", groupId).put("open", open))
        refresh()
    }

    suspend fun leave(groupId: String) {
        call("leave_split_group", JSONObject().put("g", groupId))
        refresh()
    }

    suspend fun delete(groupId: String) {
        call("delete_split_group", JSONObject().put("g", groupId))
        refresh()
    }
}
