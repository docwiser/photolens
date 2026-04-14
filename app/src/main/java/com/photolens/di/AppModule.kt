package com.photolens.di

import android.content.Context
import androidx.room.Room
import com.photolens.data.local.PhotoDescriptionDao
import com.photolens.data.local.PhotoLensDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): PhotoLensDatabase =
        Room.databaseBuilder(context, PhotoLensDatabase::class.java, "photolens.db")
            .fallbackToDestructiveMigration()
            .build()

    @Provides
    @Singleton
    fun providePhotoDescriptionDao(db: PhotoLensDatabase): PhotoDescriptionDao =
        db.photoDescriptionDao()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS) // Streaming download - no timeout
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
}
