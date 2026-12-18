package com.myspace.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "stories")
data class StoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val story: String,
    val scenesJson: String,
    val videoPath: String?,
    val createdAt: Long
)
