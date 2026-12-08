package com.medinest.professional.core.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.medinest.professional.core.data.RoomTransactionRunner
import com.medinest.professional.core.data.TransactionRunner
import com.medinest.professional.core.database.ALL_MIGRATIONS
import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.MedicationDao
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.PediatricDao
import com.medinest.professional.core.database.dao.AppointmentDao
import com.medinest.professional.core.model.WhoGrowth
import com.medinest.professional.core.security.DataKeyProvider
import com.medinest.professional.core.security.KeystoreDataKeyProvider
import com.medinest.professional.core.files.MlKitOcrEngine
import com.medinest.professional.core.files.OcrEngine
import java.time.Clock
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
    fun provideDatabase(@ApplicationContext context: Context, keys: com.medinest.professional.core.database.DatabaseKeyManager): MediNestDatabase {
        // Encrypted at rest with SQLCipher (Phase 12). Older plaintext installs are encrypted once, before Room opens the file.
        com.medinest.professional.core.database.DatabaseEncryption.loadLibrary()
        val keyExisted = keys.hasKey()
        com.medinest.professional.core.database.DatabaseEncryption.quarantineIfKeyLost(context, MediNestDatabase.NAME, keyExisted)
        val key = keys.sqlcipherKey()
        com.medinest.professional.core.database.DatabaseEncryption.encryptIfPlaintext(context, MediNestDatabase.NAME, key)
        return Room.databaseBuilder(context, MediNestDatabase::class.java, MediNestDatabase.NAME)
            .openHelperFactory(net.zetetic.database.sqlcipher.SupportOpenHelperFactory(key.toByteArray(Charsets.US_ASCII)))
            .addMigrations(*ALL_MIGRATIONS)
            // No fallbackToDestructiveMigration: clinical data must never be dropped silently.
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    db.execSQL("PRAGMA foreign_keys = ON")
                }
            })
            .build()
    }

    @Provides
    fun provideAuditLogDao(db: MediNestDatabase): AuditLogDao = db.auditLogDao()

    @Provides
    fun provideActivityDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.ActivityDao = db.activityDao()

    @Provides
    fun provideCareExpansionDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.CareExpansionDao = db.careExpansionDao()

    @Provides
    fun provideClinicalProgramsDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.ClinicalProgramsDao = db.clinicalProgramsDao()

    @Provides
    fun providePatientProfileDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.PatientProfileDao = db.patientProfileDao()

    @Provides
    fun provideBillingDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.BillingDao = db.billingDao()

    @Provides
    fun provideRecordChunkDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.RecordChunkDao = db.recordChunkDao()

    @Provides
    fun provideClinicDao(db: MediNestDatabase): ClinicDao = db.clinicDao()

    @Provides
    fun provideStaffDao(db: MediNestDatabase): StaffDao = db.staffDao()

    @Provides
    fun provideAiDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.AiDao = db.aiDao()

    @Provides
    fun provideAiTransport(impl: com.medinest.professional.core.network.OkHttpAiTransport): com.medinest.professional.core.network.AiTransport = impl

    @Provides
    fun provideAiSettingsSource(impl: com.medinest.professional.core.data.AiSettingsRepository): com.medinest.professional.core.data.AiSettingsSource = impl

    @Provides
    fun provideReferenceCacheDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.ReferenceCacheDao = db.referenceCacheDao()

    @Provides
    fun provideTerminology(impl: com.medinest.professional.core.network.RxNormClient): com.medinest.professional.core.network.DrugTerminologyService = impl

    @Provides
    fun provideLabels(impl: com.medinest.professional.core.network.OpenFdaLabelClient): com.medinest.professional.core.network.DrugLabelService = impl

    @Provides
    fun provideRegionSettings(impl: com.medinest.professional.core.data.DataStoreRegionSettings): com.medinest.professional.core.data.RegionSettingsSource = impl

    @Provides
    fun provideCopilotSettings(impl: com.medinest.professional.core.data.DataStoreCopilotSettings): com.medinest.professional.core.data.CopilotSettingsSource = impl

    @Provides
    fun provideCopilotScheduler(impl: com.medinest.professional.core.data.WorkManagerCopilotScheduler): com.medinest.professional.core.data.CopilotScheduler = impl

    @Provides
    @dagger.multibindings.IntoSet
    fun provideClinicGateway(impl: com.medinest.professional.core.ai.ClinicGatewayProvider): com.medinest.professional.core.ai.AiProvider = impl

    @Provides
    @dagger.multibindings.IntoSet
    fun provideOpenRouter(impl: com.medinest.professional.core.ai.OpenRouterProvider): com.medinest.professional.core.ai.AiProvider = impl

    @Provides
    @dagger.multibindings.IntoSet
    fun provideGemini(impl: com.medinest.professional.core.ai.GeminiProvider): com.medinest.professional.core.ai.AiProvider = impl

    @Provides
    @dagger.multibindings.IntoSet
    fun provideOpenAi(impl: com.medinest.professional.core.ai.OpenAiProvider): com.medinest.professional.core.ai.AiProvider = impl

    @Provides
    @dagger.multibindings.IntoSet
    fun provideAnthropic(impl: com.medinest.professional.core.ai.AnthropicProvider): com.medinest.professional.core.ai.AiProvider = impl

    @Provides
    @dagger.multibindings.IntoSet
    fun provideCustomEndpoint(impl: com.medinest.professional.core.ai.CustomEndpointProvider): com.medinest.professional.core.ai.AiProvider = impl

    @Provides
    @dagger.multibindings.IntoSet
    fun provideOnDevice(impl: com.medinest.professional.core.ai.offline.OnDeviceProvider): com.medinest.professional.core.ai.AiProvider = impl

    @Provides
    fun provideEmbedder(impl: com.medinest.professional.core.ai.offline.LiteRtEmbedder): com.medinest.professional.core.ai.offline.Embedder = impl

    @Provides
    fun provideLlmRuntime(impl: com.medinest.professional.core.ai.offline.LiteRtLmRuntime): com.medinest.professional.core.ai.offline.LlmRuntime = impl

    @Provides
    fun provideOpenRouterSettings(impl: com.medinest.professional.core.ai.DataStoreOpenRouterSettings): com.medinest.professional.core.ai.OpenRouterSettingsSource = impl

    @Provides
    fun provideModelCache(impl: com.medinest.professional.core.ai.FileModelCatalogCache): com.medinest.professional.core.ai.ModelCatalogCache = impl

    @Provides
    fun provideActiveProvider(impl: com.medinest.professional.core.ai.DataStoreActiveProvider): com.medinest.professional.core.ai.ActiveProviderSource = impl

    @Provides
    fun provideCredentialStore(impl: com.medinest.professional.core.security.TinkCredentialVault): com.medinest.professional.core.security.CredentialStore = impl

    @Provides
    fun provideAnalyticsDao(db: MediNestDatabase): com.medinest.professional.core.database.dao.AnalyticsDao = db.analyticsDao()

    @Provides
    fun provideAppointmentDao(db: MediNestDatabase): AppointmentDao = db.appointmentDao()

    @Provides
    fun provideReminderScheduler(impl: com.medinest.professional.core.data.WorkManagerReminderScheduler): com.medinest.professional.core.data.ReminderScheduler = impl

    @Provides
    fun providePediatricDao(db: MediNestDatabase): PediatricDao = db.pediatricDao()

    @Provides
    @Singleton
    fun provideWhoGrowth(@ApplicationContext context: Context): WhoGrowth = WhoGrowth.load { context.assets.open(it) }

    @Provides
    fun provideDocumentDao(db: MediNestDatabase): DocumentDao = db.documentDao()

    @Provides
    @Singleton
    fun provideDataKeyProvider(impl: KeystoreDataKeyProvider): DataKeyProvider = impl

    @Provides
    fun provideScheduler(impl: com.medinest.professional.core.data.WorkManagerScheduler): com.medinest.professional.core.data.DocumentProcessingScheduler = impl

    @Provides
    fun provideOcrEngine(impl: MlKitOcrEngine): OcrEngine = impl

    @Provides
    fun provideMedicationDao(db: MediNestDatabase): MedicationDao = db.medicationDao()

    @Provides
    fun provideClinicalDao(db: MediNestDatabase): ClinicalDao = db.clinicalDao()

    @Provides
    fun providePatientDao(db: MediNestDatabase): PatientDao = db.patientDao()

    @Provides
    @Singleton
    fun provideClock(): Clock = Clock.systemUTC()

    @Provides
    fun provideTransactionRunner(db: MediNestDatabase): TransactionRunner = RoomTransactionRunner(db)

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("user_prefs") }
}
