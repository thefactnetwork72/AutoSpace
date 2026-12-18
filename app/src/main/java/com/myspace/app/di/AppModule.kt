package com.myspace.app.di

import android.content.Context
import androidx.room.Room
import com.myspace.app.data.local.AppDatabase
import com.myspace.app.data.local.StoryDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "my_space.db").build()

    @Provides
    fun storyDao(database: AppDatabase): StoryDao = database.storyDao()
}
