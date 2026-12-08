package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TripLogDao {
    @Query("SELECT * FROM trip_logs ORDER BY startTimeMs DESC")
    fun observeAllTrips(): Flow<List<TripLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrip(trip: TripLogEntity): Long

    @Update
    suspend fun updateTrip(trip: TripLogEntity)

    @Query("SELECT * FROM warning_events WHERE tripId = :tripId ORDER BY timestampMs DESC")
    fun observeEventsForTrip(tripId: Long): Flow<List<WarningEventEntity>>

    @Query("SELECT * FROM warning_events ORDER BY timestampMs DESC LIMIT 100")
    fun observeRecentWarningEvents(): Flow<List<WarningEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWarningEvent(event: WarningEventEntity)

    @Query("DELETE FROM trip_logs")
    suspend fun clearAllTrips()
}

@Dao
interface EmergencyContactDao {
    @Query("SELECT * FROM emergency_contacts ORDER BY isPrimary DESC, id ASC")
    fun observeContacts(): Flow<List<EmergencyContactEntity>>

    @Query("SELECT COUNT(*) FROM emergency_contacts")
    suspend fun countContacts(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertContact(contact: EmergencyContactEntity): Long

    @Update
    suspend fun updateContact(contact: EmergencyContactEntity)

    @Delete
    suspend fun deleteContact(contact: EmergencyContactEntity)

    @Query("UPDATE emergency_contacts SET isPrimary = 0")
    suspend fun clearPrimaryFlags()

    @Query("UPDATE emergency_contacts SET isPrimary = 1 WHERE id = :id")
    suspend fun setPrimaryById(id: Long)
}
