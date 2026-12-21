package com.myspace.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface StoryDao {
    @Query("SELECT * FROM stories ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<StoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(story: StoryEntity): Long

    @Query("DELETE FROM stories WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("SELECT * FROM stories WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): StoryEntity?
}
