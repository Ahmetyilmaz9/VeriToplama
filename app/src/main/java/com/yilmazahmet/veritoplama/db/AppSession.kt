package com.yilmazahmet.veritoplama.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_sessions")
data class AppSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val appName: String,
    val startTime: Long,         // epoch millis
    val endTime: Long,           // epoch millis
    val durationSeconds: Long    // (endTime - startTime) / 1000
)