package com.hermes.android.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.hermes.android.database.dao.OutboundActionDao
import com.hermes.android.database.dao.PendingRequestDao
import com.hermes.android.database.dao.ProfileDao
import com.hermes.android.database.dao.ServerDao
import com.hermes.android.database.dao.SessionDao
import com.hermes.android.database.dao.TimelineDao
import com.hermes.android.database.dao.TransactionDao
import com.hermes.android.database.entity.PendingOutboundActionEntity
import com.hermes.android.database.entity.PendingServerRequestEntity
import com.hermes.android.database.entity.ProfileEntity
import com.hermes.android.database.entity.ServerEndpointEntity
import com.hermes.android.database.entity.ServerEntity
import com.hermes.android.database.entity.SessionEntity
import com.hermes.android.database.entity.TimelineItemEntity
import java.io.File
import kotlin.coroutines.CoroutineContext

/**
 * Room `2.7.x` + `BundledSQLiteDriver` database for the Hermes Android client
 * (`WAVE2_ANDROID_SPEC.md` §4.1, §6.1).
 *
 * - `version = 2`, `exportSchema = true` (`core/database/schemas/`).
 * - `fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)` cleanly replaces the un-synced
 *   v0 prototype `conversations`/`messages` tables on v1 -> v2 upgrade while requiring explicit
 *   `Migration` objects for all future v2+ schema changes.
 */
@Database(
    entities = [
        ServerEntity::class,
        ServerEndpointEntity::class,
        ProfileEntity::class,
        SessionEntity::class,
        TimelineItemEntity::class,
        PendingServerRequestEntity::class,
        PendingOutboundActionEntity::class,
    ],
    version = HermesDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
abstract class HermesDatabase : RoomDatabase() {

    abstract fun serverDao(): ServerDao
    abstract fun profileDao(): ProfileDao
    abstract fun sessionDao(): SessionDao
    abstract fun timelineDao(): TimelineDao
    abstract fun pendingRequestDao(): PendingRequestDao
    abstract fun outboundActionDao(): OutboundActionDao
    internal abstract fun transactionDao(): TransactionDao

    companion object {
        const val DATABASE_NAME = "hermes_db"
        const val SCHEMA_VERSION = 2

        @Volatile
        private var INSTANCE: HermesDatabase? = null

        fun getDatabase(
            context: Context,
            driver: SQLiteDriver = BundledSQLiteDriver(),
            queryContext: CoroutineContext? = null,
        ): HermesDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: buildFileDatabase(
                    context = context.applicationContext,
                    dbFile = context.applicationContext.getDatabasePath(DATABASE_NAME),
                    driver = driver,
                    queryContext = queryContext,
                ).also { INSTANCE = it }
            }
        }

        fun buildFileDatabase(
            context: Context,
            dbFile: File,
            driver: SQLiteDriver = BundledSQLiteDriver(),
            queryContext: CoroutineContext? = null,
        ): HermesDatabase {
            dbFile.parentFile?.mkdirs()
            val builder = Room.databaseBuilder(
                context.applicationContext,
                HermesDatabase::class.java,
                dbFile.absolutePath,
            )
                .setDriver(driver)
                .fallbackToDestructiveMigrationFrom(true, 1)
            if (queryContext != null) {
                builder.setQueryCoroutineContext(queryContext)
            }
            return builder.build()
        }

        fun buildInMemory(
            context: Context,
            driver: SQLiteDriver? = BundledSQLiteDriver(),
            queryContext: CoroutineContext? = null,
        ): HermesDatabase {
            val builder = Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                HermesDatabase::class.java,
            )
                .fallbackToDestructiveMigrationFrom(true, 1)
            if (driver != null) {
                builder.setDriver(driver)
            }
            if (queryContext != null) {
                builder.setQueryCoroutineContext(queryContext)
            }
            return builder.build()
        }
    }
}
