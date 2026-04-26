package com.yilmazahmet.veritoplama.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.Companion.IGNORE)
    suspend fun insert(session: AppSession)

    @Query("SELECT * FROM app_sessions ORDER BY startTime ASC")
    suspend fun getAllSessions(): List<AppSession>
}