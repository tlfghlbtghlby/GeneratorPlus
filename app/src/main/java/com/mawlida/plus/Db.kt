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

@Entity(tableName = "subscribers")
data class SubscriberE(
    @PrimaryKey val id: String, val serial: Int, val name: String, val phone: String,
    val amps: Int, val typeId: String, val note: String,
    val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Entity(tableName = "payments")
data class PaymentE(
    @PrimaryKey val id: String, val subscriberId: String, val amount: Long, val month: String,
    val note: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean,
    @ColumnInfo(defaultValue = "0") val pushed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val attempts: Int = 0
)

@Dao
interface AppDao {
    @Query("SELECT * FROM sub_types WHERE deletedAt IS NULL ORDER BY name")
    fun types(): Flow<List<SubTypeE>>
    @Query("SELECT COUNT(*) FROM sub_types")
    suspend fun typeCount(): Int
    @Upsert suspend fun put(t: SubTypeE)
    @Query("UPDATE sub_types SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id")
    suspend fun deleteType(id: String, t: Long)

    @Query("SELECT * FROM subscribers WHERE deletedAt IS NULL ORDER BY serial")
    fun subscribers(): Flow<List<SubscriberE>>
    @Query("SELECT COALESCE(MAX(serial),0)+1 FROM subscribers")
    suspend fun nextSerial(): Int
    @Upsert suspend fun put(s: SubscriberE)
    @Query("UPDATE subscribers SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id")
    suspend fun deleteSubscriber(id: String, t: Long)

    @Query("SELECT * FROM payments WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    fun payments(): Flow<List<PaymentE>>
    @Upsert suspend fun put(p: PaymentE)
    @Query("UPDATE payments SET deletedAt=:t, updatedAt=:t, dirty=1, attempts=0 WHERE id=:id")
    suspend fun deletePayment(id: String, t: Long)

    // ---- sync (outbox) ----
    @Query("SELECT (SELECT COUNT(*) FROM sub_types WHERE dirty=1) + (SELECT COUNT(*) FROM subscribers WHERE dirty=1) + (SELECT COUNT(*) FROM payments WHERE dirty=1)")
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
}


@Database(entities = [SubTypeE::class, SubscriberE::class, PaymentE::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        // One database file per account, so two accounts on one phone never mix data.
        fun open(ctx: Context, userId: String): AppDb =
            Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "gp_$userId.db")
                .addMigrations(M1_2).build()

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
