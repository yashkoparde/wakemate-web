package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        TripLogEntity::class,
        WarningEventEntity::class,
        EmergencyContactEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class WakeMateDatabase : RoomDatabase() {
    abstract fun tripLogDao(): TripLogDao
    abstract fun emergencyContactDao(): EmergencyContactDao

    companion object {
        const val DEFAULT_SOS_NUMBER = "+91 7418901630"

        @Volatile
        private var INSTANCE: WakeMateDatabase? = null

        fun getInstance(context: Context): WakeMateDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WakeMateDatabase::class.java,
                    "wakemate_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
