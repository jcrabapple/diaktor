package com.hermes.android.database

import android.content.Context
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.hermes.android.database.entity.ServerEntity
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HermesDatabaseMigrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `exported schema 2 json exists and validates cleanly via MigrationTestHelper`() {
        val schemaRoot = File(System.getProperty("hermes.schemaDir") ?: "schemas")
        val schemaFile = File(schemaRoot, "com.hermes.android.database.HermesDatabase/2.json")
        assertTrue(
            "Expected Room exported schema at ${schemaFile.absolutePath}",
            schemaFile.isFile && schemaFile.length() > 0L,
        )
        val schemaText = schemaFile.readText()
        for (table in listOf(
            "servers",
            "server_endpoints",
            "profiles",
            "sessions",
            "timeline_items",
            "pending_server_requests",
            "pending_outbound_actions",
        )) {
            assertTrue("Schema 2.json missing table $table", schemaText.contains("\"tableName\": \"$table\""))
        }

        val dbFile = File(tempFolder.newFolder("migration_helper"), "helper_v2.db")
        val helper = MigrationTestHelper(
            instrumentation = InstrumentationRegistry.getInstrumentation(),
            file = dbFile,
            driver = BundledSQLiteDriver(),
            databaseClass = HermesDatabase::class,
        )
        val createdConn = helper.createDatabase(HermesDatabase.SCHEMA_VERSION)
        createdConn.close()

        val validatedConn = helper.runMigrationsAndValidate(
            version = HermesDatabase.SCHEMA_VERSION,
            migrations = emptyList(),
        )
        validatedConn.close()
    }

    @Test
    fun `v1 prototype database upgrades destructively to v2 while unmigrated v3 fails closed`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val driver = BundledSQLiteDriver()

        // 1. Seed a legacy v0 prototype SQLite database at user_version = 1
        val v1File = File(tempFolder.newFolder("v1_upgrade"), HermesDatabase.DATABASE_NAME)
        driver.open(v1File.absolutePath).use { conn ->
            conn.execSQL(
                "CREATE TABLE IF NOT EXISTS conversations (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "title TEXT NOT NULL, " +
                    "createdAt INTEGER NOT NULL, " +
                    "updatedAt INTEGER NOT NULL)"
            )
            conn.execSQL(
                "CREATE TABLE IF NOT EXISTS messages (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "conversationId INTEGER NOT NULL, " +
                    "role TEXT NOT NULL, " +
                    "content TEXT NOT NULL, " +
                    "timestamp INTEGER NOT NULL)"
            )
            conn.execSQL("INSERT INTO conversations (id, title, createdAt, updatedAt) VALUES (1, 'Legacy Chat', 10, 20)")
            conn.execSQL("INSERT INTO messages (id, conversationId, role, content, timestamp) VALUES (1, 1, 'user', 'hi', 15)")
            conn.execSQL("PRAGMA user_version = 1")
        }

        // Open via HermesDatabase (fallbackToDestructiveMigrationFrom(dropAllTables = true, 1))
        val upgradedDb = HermesDatabase.buildFileDatabase(context, v1File, driver = driver)
        try {
            upgradedDb.serverDao().upsertServer(
                ServerEntity(
                    serverId = "srv-v2",
                    serverName = "Upgraded V2 Host",
                    deviceId = "dev-v2",
                    isActive = true,
                )
            )
            assertNotNull(upgradedDb.serverDao().getServer("srv-v2"))
        } finally {
            upgradedDb.close()
        }

        // Inspect upgraded SQLite catalog directly: legacy v1 tables dropped, all 7 v2 tables present, user_version == 2
        driver.open(v1File.absolutePath).use { conn ->
            val tables = mutableSetOf<String>()
            conn.prepare("SELECT name FROM sqlite_master WHERE type = 'table'").use { stmt ->
                while (stmt.step()) {
                    tables.add(stmt.getText(0))
                }
            }
            assertFalse("Legacy v1 conversations table must be dropped", "conversations" in tables)
            assertFalse("Legacy v1 messages table must be dropped", "messages" in tables)
            assertTrue(
                tables.containsAll(
                    listOf(
                        "servers",
                        "server_endpoints",
                        "profiles",
                        "sessions",
                        "timeline_items",
                        "pending_server_requests",
                        "pending_outbound_actions",
                    )
                )
            )

            conn.prepare("PRAGMA user_version").use { stmt ->
                assertTrue(stmt.step())
                assertEquals(2L, stmt.getLong(0))
            }
        }

        // 2. Prove destructive fallback is strictly scoped to v1 (not global): unmigrated v3 must fail closed
        val v3File = File(tempFolder.newFolder("v3_unmigrated"), HermesDatabase.DATABASE_NAME)
        driver.open(v3File.absolutePath).use { conn ->
            conn.execSQL("CREATE TABLE sentinel (id INTEGER PRIMARY KEY NOT NULL)")
            conn.execSQL("PRAGMA user_version = 3")
        }
        val badDb = HermesDatabase.buildFileDatabase(context, v3File, driver = driver)
        try {
            badDb.serverDao().listServers()
            fail("Expected IllegalStateException when opening unmigrated schema version 3")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("migration", ignoreCase = true))
        } finally {
            badDb.close()
        }
    }
}
