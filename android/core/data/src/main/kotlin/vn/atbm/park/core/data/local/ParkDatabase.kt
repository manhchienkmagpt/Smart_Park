package vn.atbm.park.core.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** Cache cục bộ để xem nhanh/offline. Không lưu token hay dữ liệu thanh toán ở đây. */
@Entity(tableName = "rides")
internal data class RideEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val description: String,
    val imageUrl: String?,
    val zone: String,
    val minHeightCm: Int?,
    val durationMinutes: Int,
    val capacityPerRun: Int,
    val price: Long,
    val status: String,
    val waitingCount: Int,
    val estimatedWaitMinutes: Int,
    val walkUpAvailable: Boolean = false,
    val requiresBooking: Boolean = false,
    val crowdLevel: String = "LOW",
)

@Entity(tableName = "tickets")
internal data class TicketEntity(
    @PrimaryKey val id: Long,
    val ticketTypeName: String,
    val visitDate: String,
    val status: String,
    val pricePaid: Long,
    val checkedInAt: String?,
    val checkedOutAt: String?,
    val orderId: Long? = null,
    val fastPassRemaining: Int = 0,
)

@Dao
internal abstract class RideDao {
    @Query("SELECT * FROM rides ORDER BY id")
    abstract fun observeAll(): Flow<List<RideEntity>>

    @Query("DELETE FROM rides")
    abstract suspend fun clear()

    @Upsert
    abstract suspend fun upsertAll(items: List<RideEntity>)

    @Transaction
    open suspend fun replaceAll(items: List<RideEntity>) {
        clear()
        upsertAll(items)
    }
}

@Dao
internal abstract class TicketDao {
    @Query("SELECT * FROM tickets ORDER BY visitDate DESC, id DESC")
    abstract fun observeAll(): Flow<List<TicketEntity>>

    @Query("DELETE FROM tickets")
    abstract suspend fun clear()

    @Upsert
    abstract suspend fun upsertAll(items: List<TicketEntity>)

    @Transaction
    open suspend fun replaceAll(items: List<TicketEntity>) {
        clear()
        upsertAll(items)
    }
}

@Database(entities = [RideEntity::class, TicketEntity::class], version = 3, exportSchema = true)
internal abstract class ParkDatabase : RoomDatabase() {
    abstract fun rideDao(): RideDao
    abstract fun ticketDao(): TicketDao
}
