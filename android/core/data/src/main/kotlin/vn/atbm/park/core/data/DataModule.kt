package vn.atbm.park.core.data

import android.content.Context
import androidx.room.Room
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import vn.atbm.park.core.data.local.ParkDatabase
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
internal abstract class DataModule {
    @Binds abstract fun session(impl: DefaultSessionRepository): SessionRepository
    @Binds abstract fun tickets(impl: DefaultTicketRepository): TicketRepository
    @Binds abstract fun rides(impl: DefaultRideRepository): RideRepository
    @Binds abstract fun wallet(impl: DefaultWalletRepository): WalletRepository
    @Binds abstract fun staff(impl: DefaultStaffRepository): StaffRepository
    @Binds abstract fun admin(impl: DefaultAdminRepository): AdminRepository
    @Binds abstract fun serverConnection(impl: DefaultServerConnectionRepository): ServerConnectionRepository

    companion object {
        @Provides @Singleton
        fun database(@ApplicationContext context: Context): ParkDatabase =
            Room.databaseBuilder(context, ParkDatabase::class.java, "park-cache.db")
                .fallbackToDestructiveMigration()
                .build()

        @Provides fun rideDao(db: ParkDatabase) = db.rideDao()
        @Provides fun ticketDao(db: ParkDatabase) = db.ticketDao()
    }
}
