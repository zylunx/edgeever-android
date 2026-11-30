package dev.edgeever.mobile.core.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import dev.edgeever.mobile.core.database.EdgeEverDatabase
import dev.edgeever.mobile.core.database.DraftDao
import dev.edgeever.mobile.core.database.EdgeEverMigrations
import dev.edgeever.mobile.core.database.MemoDao
import dev.edgeever.mobile.core.database.NotebookDao
import dev.edgeever.mobile.core.database.PendingOperationDao
import dev.edgeever.mobile.core.database.SyncStateDao
import dev.edgeever.mobile.core.database.SyncTransactionDao
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): EdgeEverDatabase =
        Room.databaseBuilder(context, EdgeEverDatabase::class.java, EdgeEverDatabase.NAME)
            .addMigrations(*EdgeEverMigrations.ALL)
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    @Provides fun provideMemoDao(db: EdgeEverDatabase): MemoDao = db.memoDao()
    @Provides fun provideNotebookDao(db: EdgeEverDatabase): NotebookDao = db.notebookDao()
    @Provides fun provideSyncStateDao(db: EdgeEverDatabase): SyncStateDao = db.syncStateDao()
    @Provides fun providePendingOperationDao(db: EdgeEverDatabase): PendingOperationDao = db.pendingOperationDao()
    @Provides fun provideDraftDao(db: EdgeEverDatabase): DraftDao = db.draftDao()

    @Provides
    @Singleton
    fun provideSyncTransactionDao(db: EdgeEverDatabase): SyncTransactionDao =
        SyncTransactionDao(db, db.memoDao(), db.notebookDao(), db.syncStateDao())
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = false
    }

    @Provides
    @Singleton
    fun provideOkHttp(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor(
            HttpLoggingInterceptor().apply {
                // 只记录基础信息；绝不打印 body 与 Authorization 头（SECURITY.md §2.3）
                level = HttpLoggingInterceptor.Level.BASIC
            }
        )
        .build()

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient, json: Json): Retrofit = Retrofit.Builder()
        // Base URL 在运行时按实例切换，这里只作占位，禁止在此硬编码业务路径
        .baseUrl("https://example.invalid/")
        .client(okHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
}
