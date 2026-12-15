package com.runway.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.runway.core.Commitment
import com.runway.core.Entry
import com.runway.core.Frequency
import com.runway.core.Plan
import com.runway.core.Rollover
import com.runway.core.TxnType
import com.runway.core.Wallet
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Entity(tableName = "txn")
data class Txn(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxnType,
    val amount: Long,
    val wallet: Wallet = Wallet.BANK,
    val at: Long = System.currentTimeMillis(),
    val personId: Long? = null,
    val commitmentId: Long? = null,
    val category: String? = null,
    val note: String = "",
    val merchantKey: String? = null,
    val merchantName: String? = null,
    /** Captured automatically and not yet confirmed. It already counts in the balances. */
    val needsReview: Boolean = false,
    val auto: Boolean = false,
    /** For money lent: the day it is expected back. For money borrowed: the day it must be paid back. */
    val dueDay: Long? = null,
    /** Already matched to a payment the user made through Scan & pay, so no other payment claims it. */
    @ColumnInfo(defaultValue = "0") val scanPaid: Boolean = false,
    /** Paid out of the saved jar: today's limit is left alone and the jar goes down. */
    @ColumnInfo(defaultValue = "0") val fromSaved: Boolean = false,
    /** Paid out of the emergency reserve: today's limit is left alone and the reserve goes down. */
    @ColumnInfo(defaultValue = "0") val fromReserve: Boolean = false,
) {
    val date: LocalDate get() = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    fun toEntry() = Entry(id, type, amount, wallet, date, at, personId, commitmentId, dueDay, fromSaved, fromReserve)
}

@Entity(tableName = "person")
data class Person(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(tableName = "essential")
data class Essential(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val amount: Long,
    val frequency: Frequency,
    /**
     * Sinking funds: the day (as an epoch day) the money is needed. Bills that repeat: the day of the month
     * they fall due, 1 to 31. Zero means none.
     */
    @ColumnInfo(defaultValue = "0") val dueDay: Long = 0,
    @ColumnInfo(defaultValue = "0") val startDay: Long = 0,
) {
    val isFund get() = frequency == Frequency.GOAL

    /** The day of the month a repeating bill is due, if the user said. */
    val dueDayOfMonth: Int? get() = if (isFund || frequency != Frequency.MONTHLY) null else dueDay.takeIf { it in 1..31 }?.toInt()

    fun toCommitment() = Commitment(
        id, name, amount, frequency,
        dueOn = dueDay.takeIf { isFund && it > 0 }?.let(LocalDate::ofEpochDay),
        since = startDay.takeIf { it > 0 }?.let(LocalDate::ofEpochDay),
    )
}

/** Something the user wants but has agreed to wait for. */
@Entity(tableName = "wish")
data class Wish(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val price: Long,
    val addedAt: Long = System.currentTimeMillis(),
    /** Set once the "still want it?" reminder has gone out. */
    val reminded: Boolean = false,
)

/** A single row: the current money cycle and the user's preferences. */
@Entity(tableName = "config")
data class Config(
    @PrimaryKey val id: Int = 1,
    val startDay: Long,
    val paydayDay: Long,
    val emergency: Long = 0,
    val rollover: Rollover = Rollover.SPREAD,
    val savedCarried: Long = 0,
    val lastCheckInDay: Long,
    val myName: String = "",
    val myUpiId: String = "",
    val pinnedNotification: Boolean = true,
    @ColumnInfo(defaultValue = "") val goalName: String = "",
    @ColumnInfo(defaultValue = "0") val goalTarget: Long = 0,
    /** When this cycle began, so money recorded before it is not offered as a new payday. */
    @ColumnInfo(defaultValue = "0") val cycleStartedAt: Long = 0,
    /** Money the user said is not their monthly money. */
    @ColumnInfo(defaultValue = "0") val dismissedIncomeId: Long = 0,
    /** Zero means saving has applied since the cycle began. */
    @ColumnInfo(defaultValue = "0") val saveFromDay: Long = 0,
    /** Keeps the first days after payday lower. */
    @ColumnInfo(defaultValue = "0") val firstDaysGuard: Boolean = false,
    /** The last day the weekly review was opened. */
    @ColumnInfo(defaultValue = "0") val lastReviewDay: Long = 0,
    /** No fixed payday: show how long the money lasts instead of a daily number. */
    @ColumnInfo(defaultValue = "0") val runwayMode: Boolean = false,
    /** Reserve payments recorded before this moment are already out of [emergency]. */
    @ColumnInfo(defaultValue = "0") val reserveFromAt: Long = 0,
) {
    val start: LocalDate get() = LocalDate.ofEpochDay(startDay)
    val payday: LocalDate get() = LocalDate.ofEpochDay(paydayDay)
    fun toPlan(today: LocalDate = LocalDate.now()): Plan {
        // Without a payday, essentials renew each calendar month and nothing is saved or held back.
        if (runwayMode) {
            val month = today.withDayOfMonth(1)
            return Plan(month, month.plusMonths(1), emergency, Rollover.SPREAD, savedCarried, reserveFromAt = reserveFromAt)
        }
        return Plan(
            start, payday, emergency, rollover, savedCarried,
            if (saveFromDay > 0) LocalDate.ofEpochDay(saveFromDay) else start,
            firstDaysGuard,
            reserveFromAt,
        )
    }
}

@Entity(tableName = "merchant_rule")
data class MerchantRule(
    @PrimaryKey val key: String,
    val category: String,
    val commitmentId: Long? = null,
)

/** One captured notification, used to drop repeats and to collect messages the parser missed. */
@Entity(tableName = "capture")
data class CaptureRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val amount: Long = 0,
    val direction: String = "",
    val sources: String,
    val fingerprint: Int,
    val txnId: Long? = null,
    /** Kept only for messages that were not understood. */
    val unreadText: String? = null,
)

@Dao
interface LedgerDao {
    @Query("SELECT * FROM txn ORDER BY at DESC, id DESC") fun txns(): Flow<List<Txn>>
    @Query("SELECT * FROM person ORDER BY name") fun people(): Flow<List<Person>>
    @Query("SELECT * FROM essential ORDER BY id") fun essentials(): Flow<List<Essential>>
    @Query("SELECT * FROM config WHERE id = 1") fun config(): Flow<Config?>
    @Query("SELECT * FROM capture WHERE unreadText IS NOT NULL ORDER BY at DESC") fun unread(): Flow<List<CaptureRecord>>

    @Query("SELECT * FROM txn WHERE id = :id") suspend fun txn(id: Long): Txn?
    @Query("SELECT * FROM txn WHERE at >= :since") suspend fun txnsSince(since: Long): List<Txn>
    @Insert suspend fun insert(txn: Txn): Long
    @Update suspend fun update(txn: Txn)
    @Delete suspend fun delete(txn: Txn)

    @Insert suspend fun insert(person: Person): Long
    @Update suspend fun update(person: Person)

    @Upsert suspend fun upsert(essential: Essential)
    @Insert suspend fun insertEssential(essential: Essential): Long
    @Delete suspend fun delete(essential: Essential)
    @Query("UPDATE txn SET commitmentId = NULL WHERE commitmentId = :id") suspend fun untag(id: Long)

    @Query("SELECT * FROM wish ORDER BY addedAt") fun wishes(): Flow<List<Wish>>
    @Query("SELECT * FROM wish WHERE reminded = 0 AND addedAt <= :before") suspend fun wishesReadyBefore(before: Long): List<Wish>
    @Upsert suspend fun upsert(wish: Wish)
    @Delete suspend fun delete(wish: Wish)

    @Upsert suspend fun upsert(config: Config)

    @Query("SELECT * FROM merchant_rule WHERE `key` = :key") suspend fun rule(key: String): MerchantRule?
    @Upsert suspend fun upsert(rule: MerchantRule)
    @Query("SELECT * FROM merchant_rule ORDER BY `key`") fun rules(): Flow<List<MerchantRule>>
    @Query("DELETE FROM merchant_rule WHERE `key` = :key") suspend fun deleteRule(key: String)
    @Query("SELECT * FROM txn WHERE merchantKey = :key AND needsReview = 1") suspend fun pendingFor(key: String): List<Txn>

    @Query("SELECT * FROM capture WHERE at >= :since AND unreadText IS NULL") suspend fun capturesSince(since: Long): List<CaptureRecord>
    @Upsert suspend fun upsert(record: CaptureRecord)
    @Query("SELECT COUNT(*) FROM capture WHERE unreadText IS NOT NULL AND fingerprint = :fingerprint")
    suspend fun unreadCount(fingerprint: Int): Int
    @Query("DELETE FROM capture WHERE unreadText IS NULL AND at < :before") suspend fun pruneCaptures(before: Long)
    @Query("DELETE FROM capture WHERE unreadText IS NOT NULL AND id NOT IN (SELECT id FROM capture WHERE unreadText IS NOT NULL ORDER BY at DESC LIMIT 30)")
    suspend fun pruneUnread()
    @Query("DELETE FROM capture WHERE unreadText IS NOT NULL") suspend fun clearUnread()
}

@Database(
    entities = [
        Txn::class, Person::class, Essential::class, Config::class, MerchantRule::class, CaptureRecord::class, Wish::class,
    ],
    version = 9,
    exportSchema = false,
)
abstract class RunwayDatabase : RoomDatabase() {
    abstract fun dao(): LedgerDao
}

/** 0.1.0 to 0.2.0. Adds columns only, so recorded money is untouched. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE config ADD COLUMN goalName TEXT NOT NULL DEFAULT ''")
        listOf("goalTarget", "cycleStartedAt", "dismissedIncomeId", "saveFromDay").forEach {
            db.execSQL("ALTER TABLE config ADD COLUMN $it INTEGER NOT NULL DEFAULT 0")
        }
    }
}

/** 0.2.0 to 0.3.0. Adds columns and one table, so recorded money is untouched. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        listOf("dueDay", "startDay").forEach {
            db.execSQL("ALTER TABLE essential ADD COLUMN $it INTEGER NOT NULL DEFAULT 0")
        }
        listOf("firstDaysGuard", "lastReviewDay").forEach {
            db.execSQL("ALTER TABLE config ADD COLUMN $it INTEGER NOT NULL DEFAULT 0")
        }
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `wish` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `price` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, `reminded` INTEGER NOT NULL)",
        )
    }
}

/** 0.12 straight to 0.14: the phone never had split tables, so nothing changes. */
val MIGRATION_4_6 = object : Migration(4, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {}
}

/** 0.13 to 0.14: split moved to shared online groups, so its tables on the phone go. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        listOf("split_share", "split_expense", "split_settlement", "split_member", "split_group").forEach {
            db.execSQL("DROP TABLE IF EXISTS `$it`")
        }
    }
}

/** 0.18 to 0.19. Adds one flag to payments, so recorded money is untouched. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE txn ADD COLUMN scanPaid INTEGER NOT NULL DEFAULT 0")
    }
}

/** 0.28 to 0.29. Adds one flag to payments, so recorded money is untouched. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE txn ADD COLUMN fromSaved INTEGER NOT NULL DEFAULT 0")
    }
}

/** 0.29.0 to 0.29.1. Adds one flag to payments and one setting, so recorded money is untouched. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE txn ADD COLUMN fromReserve INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE config ADD COLUMN reserveFromAt INTEGER NOT NULL DEFAULT 0")
    }
}

/** 0.4 to 0.5. Adds one setting. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE config ADD COLUMN runwayMode INTEGER NOT NULL DEFAULT 0")
    }
}
