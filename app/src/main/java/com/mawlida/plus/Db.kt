package com.mawlida.plus

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// Every row has a client-made id, timestamps, a soft-delete mark and a "dirty" flag.
// "dirty" rows are the outbox: they wait to be sent to the cloud (sync layer comes next).

@Entity(tableName = "sub_types")
data class SubTypeE(
    @PrimaryKey val id: String, val name: String, val ampPrice: Long,
    val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

/** A subscriber the owner stopped: kept in the list (grey, marked) but not billed or counted. Stored as the first character of the note, so every device and the server carry it without a new column. */
const val OFF_MARK = "⛔"
fun isOff(note: String) = note.startsWith(OFF_MARK)
/** Subscribers brought in from a backup carry their dues as saved records; automatic monthly charges start from the month written here ("⏩2027-01⏩"). */
private val AUTO_RE = Regex("^(?:⛔\\s*)?⏩(\\d{4}-\\d{2})⏩\\s*")
fun autoFrom(note: String): String? = AUTO_RE.find(note)?.groupValues?.get(1)
fun plainNote(note: String): String {
    val t = if (note.startsWith(OFF_MARK)) note.removePrefix(OFF_MARK).trim() else note
    return t.replace(Regex("^⏩\\d{4}-\\d{2}⏩\\s*"), "")
}
/** keepFrom is the subscriber's previous note, so editing him does not lose the billing start. */
fun withOff(note: String, off: Boolean, keepFrom: String = ""): String {
    val a = autoFrom(if (keepFrom.isNotEmpty()) keepFrom else note)
    return ((if (off) "$OFF_MARK " else "") + (if (a != null) "⏩$a⏩ " else "") + plainNote(note).trim()).trim()
}
/** A saved monthly due of a subscriber ("اشتراك 8 أمبير"); payments of older debts are tagged so they do not count in a month's cards. */
val SUB_DUE_RE = Regex("^اشتراك (\\d+) أمبير")
const val DEBT_PAY_TAG = " (دين)"
fun isDebtPay(note: String) = note.endsWith(DEBT_PAY_TAG)

@Entity(tableName = "subscribers")
data class SubscriberE(
    @PrimaryKey val id: String, val serial: Int, val name: String, val phone: String,
    val amps: Int, val typeId: String, val note: String,
    val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0,
    @ColumnInfo(defaultValue = "''") val token: String = "",
    @ColumnInfo(defaultValue = "''") val boardId: String = "",
    @ColumnInfo(defaultValue = "''") val fuseId: String = "",
    @ColumnInfo(defaultValue = "0") val fixedAmount: Long = 0,
    @ColumnInfo(defaultValue = "0") val giftAmps: Int = 0,
    @ColumnInfo(defaultValue = "0") val isFree: Boolean = false,
    @ColumnInfo(defaultValue = "''") val houseNumber: String = ""
)

@Entity(tableName = "payments")
data class PaymentE(
    @PrimaryKey val id: String, val subscriberId: String, val amount: Long, val month: String,
    val note: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0,
    @ColumnInfo(defaultValue = "") val createdBy: String = ""
)

@Entity(tableName = "resources")
data class ResourceE(
    @PrimaryKey val id: String, val kind: String, val amount: Long, val month: String, val note: String,
    val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Entity(tableName = "ops_entries")
data class OpsE(
    @PrimaryKey val id: String, val kind: String, val value: Double, val note: String,
    val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Entity(tableName = "wallet_entries")
data class WalletE(
    @PrimaryKey val id: String, val kind: String, val amount: Long, val note: String,
    val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0,
    /** "" manual deposit/withdraw; "start" marks when the wallet began following payments and expenses; "settle_full"/"settle_part" settlement with an accountant. */
    @ColumnInfo(defaultValue = "") val type: String = "",
    @ColumnInfo(defaultValue = "") val withAcc: String = ""
)

@Entity(tableName = "amp_prices")
data class AmpPriceE(
    @PrimaryKey val id: String, val typeId: String, val month: String, val price: Long,
    val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Entity(tableName = "manual_debts")
data class DebtE(
    @PrimaryKey val id: String, val subscriberId: String, val amount: Long, val date: String, val note: String,
    val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Entity(tableName = "boards")
data class BoardE(
    @PrimaryKey val id: String, val name: String, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false, @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Entity(tableName = "fuses")
data class FuseE(
    @PrimaryKey val id: String, val boardId: String, val name: String, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false, @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Dao
interface AppDao {
    // ---- boards & fuses ----
    @Query("SELECT * FROM boards WHERE deletedAt IS NULL ORDER BY name") fun boards(): Flow<List<BoardE>>
    @Query("SELECT * FROM fuses WHERE deletedAt IS NULL ORDER BY name") fun fuses(): Flow<List<FuseE>>
    @Upsert suspend fun put(b: BoardE)
    @Upsert suspend fun putBoards(l: List<BoardE>)
    @Upsert suspend fun put(f: FuseE)
    @Upsert suspend fun putFuses(l: List<FuseE>)
    @Query("UPDATE boards SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun deleteBoard(id: String, t: Long)
    @Query("UPDATE fuses SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun deleteFuse(id: String, t: Long)
    @Query("UPDATE fuses SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE boardId=:b AND deletedAt IS NULL") suspend fun deleteFusesOf(b: String, t: Long)
    // ---- recycle bin: boards, fuses, debts, subscription types, pricings ----
    @Query("DELETE FROM boards WHERE id=:id AND dirty=0") suspend fun dropBoard(id: String)
    @Query("DELETE FROM fuses WHERE id=:id AND dirty=0") suspend fun dropFuse(id: String)
    @Query("DELETE FROM manual_debts WHERE id=:id AND dirty=0") suspend fun dropDebt(id: String)
    @Query("DELETE FROM sub_types WHERE id=:id AND dirty=0") suspend fun dropType(id: String)
    @Query("DELETE FROM amp_prices WHERE id=:id AND dirty=0") suspend fun dropAmp(id: String)
    /** Erases bin items that were deleted more than 15 days ago and already reached the server. */
    @Query("DELETE FROM boards WHERE deletedAt IS NOT NULL AND deletedAt < :t AND dirty = 0") suspend fun purgeBoards(t: Long)
    @Query("DELETE FROM fuses WHERE deletedAt IS NOT NULL AND deletedAt < :t AND dirty = 0") suspend fun purgeFuses(t: Long)
    @Query("DELETE FROM manual_debts WHERE deletedAt IS NOT NULL AND deletedAt < :t AND dirty = 0") suspend fun purgeDebts(t: Long)
    @Query("DELETE FROM sub_types WHERE deletedAt IS NOT NULL AND deletedAt < :t AND dirty = 0") suspend fun purgeTypes(t: Long)
    @Query("DELETE FROM amp_prices WHERE deletedAt IS NOT NULL AND deletedAt < :t AND dirty = 0") suspend fun purgeAmps(t: Long)
    @Query("SELECT * FROM boards WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedBoards(): Flow<List<BoardE>>
    @Query("SELECT * FROM fuses WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedFuses(): Flow<List<FuseE>>
    @Query("SELECT * FROM manual_debts WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedDebts(): Flow<List<DebtE>>
    @Query("SELECT * FROM sub_types WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedTypes(): Flow<List<SubTypeE>>
    @Query("SELECT * FROM amp_prices WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedAmps(): Flow<List<AmpPriceE>>
    @Query("UPDATE boards SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreBoard(id: String, t: Long)
    @Query("UPDATE fuses SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE boardId=:b AND deletedAt=:da") suspend fun restoreFusesOf(b: String, da: Long, t: Long)
    @Query("UPDATE fuses SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreFuse(id: String, t: Long)
    @Query("UPDATE manual_debts SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreDebt(id: String, t: Long)
    @Query("UPDATE sub_types SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreType(id: String, t: Long)
    @Query("UPDATE amp_prices SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreAmp(id: String, t: Long)
    @Query("UPDATE subscribers SET boardId='', fuseId='', updatedAt=:t, dirty=1, attempts=0 WHERE boardId=:b") suspend fun clearBoard(b: String, t: Long)
    @Query("UPDATE subscribers SET fuseId='', updatedAt=:t, dirty=1, attempts=0 WHERE fuseId=:f") suspend fun clearFuse(f: String, t: Long)
    @Query("UPDATE subscribers SET boardId=:b, fuseId='', updatedAt=:t, dirty=1, attempts=0 WHERE id IN (:ids)") suspend fun assignBoard(b: String, ids: List<String>, t: Long)
    @Query("UPDATE boards SET attempts=0 WHERE dirty=1") suspend fun resetBoardAttempts()
    @Query("UPDATE fuses SET attempts=0 WHERE dirty=1") suspend fun resetFuseAttempts()
    @Query("SELECT * FROM boards WHERE dirty=1 AND attempts<:max") suspend fun dirtyBoards(max: Int): List<BoardE>
    @Query("SELECT * FROM fuses WHERE dirty=1 AND attempts<:max") suspend fun dirtyFuses(max: Int): List<FuseE>
    @Query("UPDATE boards SET pushed=1, attempts=0 WHERE id=:id") suspend fun boardPushed(id: String)
    @Query("UPDATE fuses SET pushed=1, attempts=0 WHERE id=:id") suspend fun fusePushed(id: String)
    @Query("UPDATE boards SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun boardClean(id: String, v: Long)
    @Query("UPDATE fuses SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun fuseClean(id: String, v: Long)
    @Query("UPDATE boards SET attempts=attempts+1 WHERE id=:id") suspend fun boardFail(id: String)
    @Query("UPDATE fuses SET attempts=attempts+1 WHERE id=:id") suspend fun fuseFail(id: String)
    @Query("SELECT * FROM boards WHERE id=:id") suspend fun getBoard(id: String): BoardE?
    @Query("SELECT * FROM fuses WHERE id=:id") suspend fun getFuse(id: String): FuseE?

    // ---- manual debts ----
    @Query("SELECT * FROM manual_debts WHERE deletedAt IS NULL") fun manualDebts(): Flow<List<DebtE>>
    @Upsert suspend fun put(a: DebtE)
    @Upsert suspend fun putDebts(l: List<DebtE>)
    @Query("UPDATE manual_debts SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun deleteDebt(id: String, t: Long)
    @Query("UPDATE manual_debts SET attempts=0 WHERE dirty=1") suspend fun resetDebtAttempts()
    @Query("SELECT * FROM manual_debts WHERE dirty=1 AND attempts<:max") suspend fun dirtyDebts(max: Int): List<DebtE>
    @Query("UPDATE manual_debts SET pushed=1, attempts=0 WHERE id=:id") suspend fun debtPushed(id: String)
    @Query("UPDATE manual_debts SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun debtClean(id: String, v: Long)
    @Query("UPDATE manual_debts SET attempts=attempts+1 WHERE id=:id") suspend fun debtFail(id: String)
    @Query("SELECT * FROM manual_debts WHERE id=:id") suspend fun getDebt(id: String): DebtE?

    // ---- amp prices per month ----
    @Query("SELECT * FROM amp_prices WHERE deletedAt IS NULL ORDER BY month DESC") fun ampPrices(): Flow<List<AmpPriceE>>
    @Upsert suspend fun put(a: AmpPriceE)
    @Upsert suspend fun putAmps(l: List<AmpPriceE>)
    @Query("UPDATE amp_prices SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun deleteAmp(id: String, t: Long)
    @Query("UPDATE amp_prices SET attempts=0 WHERE dirty=1") suspend fun resetAmpAttempts()
    @Query("SELECT * FROM amp_prices WHERE dirty=1 AND attempts<:max") suspend fun dirtyAmp(max: Int): List<AmpPriceE>
    @Query("UPDATE amp_prices SET pushed=1, attempts=0 WHERE id=:id") suspend fun ampPushed(id: String)
    @Query("UPDATE amp_prices SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun ampClean(id: String, v: Long)
    @Query("UPDATE amp_prices SET attempts=attempts+1 WHERE id=:id") suspend fun ampFail(id: String)
    @Query("SELECT * FROM amp_prices WHERE id=:id") suspend fun getAmp(id: String): AmpPriceE?

    @Query("SELECT * FROM sub_types WHERE deletedAt IS NULL ORDER BY name")
    fun types(): Flow<List<SubTypeE>>
    @Query("SELECT COUNT(*) FROM sub_types")
    suspend fun typeCount(): Int
    @Upsert suspend fun put(t: SubTypeE)
    @Upsert suspend fun putTypes(l: List<SubTypeE>)
    @Query("UPDATE sub_types SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id")
    suspend fun deleteType(id: String, t: Long)

    @Query("SELECT * FROM subscribers WHERE deletedAt IS NULL ORDER BY serial")
    fun subscribers(): Flow<List<SubscriberE>>
    @Query("SELECT COALESCE(MAX(serial),0)+1 FROM subscribers")
    suspend fun nextSerial(): Int
    @Upsert suspend fun put(s: SubscriberE)
    @Upsert suspend fun putSubs(l: List<SubscriberE>)
    @Query("UPDATE subscribers SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id")
    suspend fun deleteSubscriber(id: String, t: Long)

    @Query("SELECT * FROM payments WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    fun payments(): Flow<List<PaymentE>>
    @Upsert suspend fun put(p: PaymentE)
    @Upsert suspend fun putPays(l: List<PaymentE>)
    @Query("UPDATE payments SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id")
    suspend fun deletePayment(id: String, t: Long)

    // ---- sync (outbox) ----
    @Query("SELECT (SELECT COUNT(*) FROM sub_types WHERE dirty=1) + (SELECT COUNT(*) FROM subscribers WHERE dirty=1) + (SELECT COUNT(*) FROM payments WHERE dirty=1) + (SELECT COUNT(*) FROM resources WHERE dirty=1) + (SELECT COUNT(*) FROM wallet_entries WHERE dirty=1) + (SELECT COUNT(*) FROM ops_entries WHERE dirty=1) + (SELECT COUNT(*) FROM amp_prices WHERE dirty=1) + (SELECT COUNT(*) FROM manual_debts WHERE dirty=1) + (SELECT COUNT(*) FROM boards WHERE dirty=1) + (SELECT COUNT(*) FROM fuses WHERE dirty=1)")
    fun dirtyCount(): Flow<Int>
    @Query("UPDATE sub_types SET attempts=0 WHERE dirty=1") suspend fun resetTypeAttempts()
    @Query("UPDATE subscribers SET attempts=0 WHERE dirty=1") suspend fun resetSubAttempts()
    @Query("UPDATE payments SET attempts=0 WHERE dirty=1") suspend fun resetPayAttempts()

    @Query("SELECT * FROM sub_types WHERE dirty=1 AND attempts<:max") suspend fun dirtyTypes(max: Int): List<SubTypeE>
    @Query("SELECT * FROM subscribers WHERE dirty=1 AND attempts<:max") suspend fun dirtySubs(max: Int): List<SubscriberE>
    @Query("SELECT * FROM payments WHERE dirty=1 AND attempts<:max") suspend fun dirtyPays(max: Int): List<PaymentE>

    @Query("UPDATE sub_types SET pushed=1, attempts=0 WHERE id=:id") suspend fun typePushed(id: String)
    @Query("UPDATE sub_types SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun typeClean(id: String, v: Long)
    @Query("UPDATE sub_types SET attempts=attempts+1 WHERE id=:id") suspend fun typeFail(id: String)
    @Query("UPDATE subscribers SET pushed=1, attempts=0 WHERE id=:id") suspend fun subPushed(id: String)
    @Query("UPDATE subscribers SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun subClean(id: String, v: Long)
    @Query("UPDATE subscribers SET attempts=attempts+1 WHERE id=:id") suspend fun subFail(id: String)
    @Query("UPDATE payments SET pushed=1, attempts=0 WHERE id=:id") suspend fun payPushed(id: String)
    @Query("UPDATE payments SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun payClean(id: String, v: Long)
    @Query("UPDATE payments SET attempts=attempts+1 WHERE id=:id") suspend fun payFail(id: String)

    @Query("SELECT * FROM sub_types WHERE id=:id") suspend fun getType(id: String): SubTypeE?
    @Query("SELECT * FROM subscribers WHERE id=:id") suspend fun getSub(id: String): SubscriberE?
    @Query("SELECT * FROM payments WHERE id=:id") suspend fun getPay(id: String): PaymentE?
    // ---- resources (expenses) ----
    @Query("SELECT * FROM resources WHERE deletedAt IS NULL ORDER BY createdAt DESC") fun resources(): Flow<List<ResourceE>>
    @Query("SELECT * FROM resources WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedResources(): Flow<List<ResourceE>>
    @Upsert suspend fun put(r: ResourceE)
    @Upsert suspend fun putRes(l: List<ResourceE>)
    @Query("UPDATE resources SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun deleteResource(id: String, t: Long)
    @Query("UPDATE resources SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreResource(id: String, t: Long)
    @Query("UPDATE resources SET attempts=0 WHERE dirty=1") suspend fun resetResAttempts()
    @Query("SELECT * FROM resources WHERE dirty=1 AND attempts<:max") suspend fun dirtyRes(max: Int): List<ResourceE>
    @Query("UPDATE resources SET pushed=1, attempts=0 WHERE id=:id") suspend fun resPushed(id: String)
    @Query("UPDATE resources SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun resClean(id: String, v: Long)
    @Query("UPDATE resources SET attempts=attempts+1 WHERE id=:id") suspend fun resFail(id: String)
    @Query("SELECT * FROM resources WHERE id=:id") suspend fun getRes(id: String): ResourceE?

    // ---- wallet ----
    @Query("SELECT * FROM wallet_entries WHERE deletedAt IS NULL ORDER BY createdAt DESC") fun wallet(): Flow<List<WalletE>>
    @Query("SELECT * FROM wallet_entries WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedWallet(): Flow<List<WalletE>>
    @Upsert suspend fun put(w: WalletE)
    @Upsert suspend fun putWallet(l: List<WalletE>)
    @Query("UPDATE wallet_entries SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun deleteWallet(id: String, t: Long)
    @Query("UPDATE wallet_entries SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreWallet(id: String, t: Long)
    @Query("UPDATE wallet_entries SET attempts=0 WHERE dirty=1") suspend fun resetWalAttempts()
    @Query("SELECT * FROM wallet_entries WHERE dirty=1 AND attempts<:max") suspend fun dirtyWal(max: Int): List<WalletE>
    @Query("UPDATE wallet_entries SET pushed=1, attempts=0 WHERE id=:id") suspend fun walPushed(id: String)
    @Query("UPDATE wallet_entries SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun walClean(id: String, v: Long)
    @Query("UPDATE wallet_entries SET attempts=attempts+1 WHERE id=:id") suspend fun walFail(id: String)
    @Query("SELECT * FROM wallet_entries WHERE id=:id") suspend fun getWal(id: String): WalletE?

    @Query("SELECT id FROM sub_types UNION SELECT id FROM subscribers UNION SELECT id FROM payments UNION SELECT id FROM resources UNION SELECT id FROM wallet_entries")
    suspend fun existingIdsList(): List<String>

    // ---- operations (fuel / run hours / service) ----
    @Query("SELECT * FROM ops_entries WHERE deletedAt IS NULL ORDER BY createdAt DESC") fun ops(): Flow<List<OpsE>>
    @Upsert suspend fun put(o: OpsE)
    @Query("UPDATE ops_entries SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun deleteOps(id: String, t: Long)
    @Query("UPDATE ops_entries SET attempts=0 WHERE dirty=1") suspend fun resetOpsAttempts()
    @Query("SELECT * FROM ops_entries WHERE dirty=1 AND attempts<:max") suspend fun dirtyOps(max: Int): List<OpsE>
    @Query("UPDATE ops_entries SET pushed=1, attempts=0 WHERE id=:id") suspend fun opsPushed(id: String)
    @Query("UPDATE ops_entries SET dirty=0 WHERE id=:id AND updatedAt=:v") suspend fun opsClean(id: String, v: Long)
    @Query("UPDATE ops_entries SET attempts=attempts+1 WHERE id=:id") suspend fun opsFail(id: String)
    @Query("SELECT * FROM ops_entries WHERE id=:id") suspend fun getOps(id: String): OpsE?

    // ---- recycle bin ----
    @Query("SELECT * FROM subscribers WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedSubscribers(): Flow<List<SubscriberE>>
    @Query("SELECT * FROM payments WHERE deletedAt IS NOT NULL ORDER BY deletedAt DESC") fun deletedPayments(): Flow<List<PaymentE>>
    // ---- reset everything (soft delete: rows go to the recycle bin and the deletion syncs) ----
    /** Rows that never reached the server are erased outright: nothing to upload and nothing to delete there. */
    @Query("DELETE FROM subscribers WHERE pushed=0") suspend fun dropUnpushedSubs()
    @Query("DELETE FROM payments WHERE pushed=0") suspend fun dropUnpushedPays()
    @Query("DELETE FROM resources WHERE pushed=0") suspend fun dropUnpushedRes()
    @Query("DELETE FROM ops_entries WHERE pushed=0") suspend fun dropUnpushedOps()
    @Query("DELETE FROM wallet_entries WHERE pushed=0") suspend fun dropUnpushedWallet()
    @Query("DELETE FROM amp_prices WHERE pushed=0") suspend fun dropUnpushedAmps()
    @Query("DELETE FROM manual_debts WHERE pushed=0") suspend fun dropUnpushedDebts()
    @Query("DELETE FROM boards WHERE pushed=0") suspend fun dropUnpushedBoards()
    @Query("DELETE FROM fuses WHERE pushed=0") suspend fun dropUnpushedFuses()
    @Query("DELETE FROM sub_types WHERE pushed=0") suspend fun dropUnpushedTypes()
    @Query("UPDATE subscribers SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeSubs(t: Long)
    @Query("UPDATE payments SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipePays(t: Long)
    @Query("UPDATE resources SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeRes(t: Long)
    @Query("UPDATE ops_entries SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeOps(t: Long)
    @Query("UPDATE wallet_entries SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeWallet(t: Long)
    @Query("UPDATE amp_prices SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeAmps(t: Long)
    @Query("UPDATE manual_debts SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeDebts(t: Long)
    @Query("UPDATE boards SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeBoards(t: Long)
    @Query("UPDATE fuses SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeFuses(t: Long)
    @Query("UPDATE sub_types SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE deletedAt IS NULL") suspend fun wipeTypes(t: Long)
    @Query("UPDATE subscribers SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restoreSubscriber(id: String, t: Long)
    @Query("UPDATE payments SET deletedAt=NULL, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id") suspend fun restorePayment(id: String, t: Long)
}


@Database(entities = [SubTypeE::class, SubscriberE::class, PaymentE::class, ResourceE::class, WalletE::class, OpsE::class, AmpPriceE::class, DebtE::class, BoardE::class, FuseE::class], version = 11, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        // One database file per account, so two accounts on one phone never mix data.
        fun open(ctx: Context, userId: String): AppDb =
            Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "gp_$userId.db")
                .addMigrations(M1_2, M2_3, M3_4, M4_5, M5_6, M6_7, M7_8, M8_9, M9_10, M10_11).build()

        private val M10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subscribers` ADD COLUMN `houseNumber` TEXT NOT NULL DEFAULT ''")
            }
        }
        private val M9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `payments` ADD COLUMN `createdBy` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `wallet_entries` ADD COLUMN `type` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `wallet_entries` ADD COLUMN `withAcc` TEXT NOT NULL DEFAULT ''")
            }
        }
        private val M8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subscribers` ADD COLUMN `isFree` INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val M7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subscribers` ADD COLUMN `fixedAmount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `subscribers` ADD COLUMN `giftAmps` INTEGER NOT NULL DEFAULT 0")
            }
        }
        private val M6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subscribers` ADD COLUMN `boardId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `subscribers` ADD COLUMN `fuseId` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS `boards` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, `pushed` INTEGER NOT NULL DEFAULT 0, `attempts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `fuses` (`id` TEXT NOT NULL, `boardId` TEXT NOT NULL, `name` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, `pushed` INTEGER NOT NULL DEFAULT 0, `attempts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
            }
        }

        private val M5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `manual_debts` (`id` TEXT NOT NULL, `subscriberId` TEXT NOT NULL, `amount` INTEGER NOT NULL, `date` TEXT NOT NULL, `note` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, `pushed` INTEGER NOT NULL DEFAULT 0, `attempts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
            }
        }

        private val M4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `amp_prices` (`id` TEXT NOT NULL, `typeId` TEXT NOT NULL, `month` TEXT NOT NULL, `price` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, `pushed` INTEGER NOT NULL DEFAULT 0, `attempts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
            }
        }

        private val M3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subscribers` ADD COLUMN `token` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ops_entries` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `value` REAL NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, `pushed` INTEGER NOT NULL DEFAULT 0, `attempts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
            }
        }

        private val M2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `resources` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `amount` INTEGER NOT NULL, `month` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, `pushed` INTEGER NOT NULL DEFAULT 0, `attempts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `wallet_entries` (`id` TEXT NOT NULL, `kind` TEXT NOT NULL, `amount` INTEGER NOT NULL, `note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deletedAt` INTEGER, `dirty` INTEGER NOT NULL, `pushed` INTEGER NOT NULL DEFAULT 0, `attempts` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))")
            }
        }

        private val M1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("sub_types", "subscribers", "payments").forEach { t ->
                    db.execSQL("ALTER TABLE $t ADD COLUMN pushed INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE $t ADD COLUMN attempts INTEGER NOT NULL DEFAULT 0")
                }
            }
        }
    }
}

/** A write-off (مقطوع / مجاني) is stored as a payment whose note starts with this mark; it settles a debt but is never cash. */
/** A credit balance carried over from a backup: kept as a payment row that is not cash and settles no debt. */
const val CREDIT_MARK = "◈"
val PaymentE.isCredit get() = note.startsWith(CREDIT_MARK)
/** Money taken out of the credit ledger (paid back in cash, or used to pay a debt): the amount stays positive, the mark says which way it goes. */
const val CREDIT_OUT = CREDIT_MARK + "−"
val PaymentE.creditSigned get() = if (note.startsWith(CREDIT_OUT)) -amount else amount
const val WAIVE_MARK = "⊘"
/** A typed note must never start with one of the internal marks (write-off, credit, carried-forward): it would change what the row means. */
fun cleanNote(n: String): String = n.trim().trimStart('⊘', '◈', '⊕', '−', ' ')
val PaymentE.isWaive get() = note.startsWith(WAIVE_MARK)
