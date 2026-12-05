package com.medinest.professional.core.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.medinest.professional.core.database.MediNestDatabase
import com.medinest.professional.core.database.dao.AuditLogDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CoreModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MediNestDatabase =
        Room.databaseBuilder(context, MediNestDatabase::class.java, MediNestDatabase.NAME)
            // No fallbackToDestructiveMigration: clinical data must never be dropped silently.
            .build()

    @Provides
    fun provideAuditLogDao(db: MediNestDatabase): AuditLogDao = db.auditLogDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("user_prefs") }
}
