package com.mawlida.plus

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

// Every row has a client-made id, timestamps, a soft-delete mark and a "dirty" flag.
// "dirty" rows are the outbox: they wait to be sent to the cloud (sync layer comes next).

@Entity(tableName = "sub_types")
data class SubTypeE(
    @PrimaryKey val id: String, val name: String, val ampPrice: Long,
    val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean
)

@Entity(tableName = "subscribers")
data class SubscriberE(
    @PrimaryKey val id: String, val serial: Int, val name: String, val phone: String,
    val amps: Int, val typeId: String, val note: String,
    val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean
)

@Entity(tableName = "payments")
data class PaymentE(
    @PrimaryKey val id: String, val subscriberId: String, val amount: Long, val month: String,
    val note: String, val createdAt: Long, val updatedAt: Long, val deletedAt: Long?, val dirty: Boolean
)

@Dao
interface AppDao {
    @Query("SELECT * FROM sub_types WHERE deletedAt IS NULL ORDER BY name")
    fun types(): Flow<List<SubTypeE>>
    @Query("SELECT COUNT(*) FROM sub_types")
    suspend fun typeCount(): Int
    @Upsert suspend fun put(t: SubTypeE)
    @Query("UPDATE sub_types SET deletedAt=:t, updatedAt=:t, dirty=1 WHERE id=:id")
    suspend fun deleteType(id: String, t: Long)

    @Query("SELECT * FROM subscribers WHERE deletedAt IS NULL ORDER BY serial")
    fun subscribers(): Flow<List<SubscriberE>>
    @Query("SELECT COALESCE(MAX(serial),0)+1 FROM subscribers")
    suspend fun nextSerial(): Int
    @Upsert suspend fun put(s: SubscriberE)
    @Query("UPDATE subscribers SET deletedAt=:t, updatedAt=:t, dirty=1 WHERE id=:id")
    suspend fun deleteSubscriber(id: String, t: Long)

    @Query("SELECT * FROM payments WHERE deletedAt IS NULL ORDER BY createdAt DESC")
    fun payments(): Flow<List<PaymentE>>
    @Upsert suspend fun put(p: PaymentE)
    @Query("UPDATE payments SET deletedAt=:t, updatedAt=:t, dirty=1 WHERE id=:id")
    suspend fun deletePayment(id: String, t: Long)
}

@Database(entities = [SubTypeE::class, SubscriberE::class, PaymentE::class], version = 1, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        // One database file per account, so two accounts on one phone never mix data.
        fun open(ctx: Context, userId: String): AppDb =
            Room.databaseBuilder(ctx.applicationContext, AppDb::class.java, "gp_$userId.db").build()
    }
}
