package org.tasks.data.db

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.runBlocking
import org.tasks.data.SCHEMA_DIR
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_CALDAV
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_LOCAL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommonMigrationsTest {
    private val helper = migrationTestHelper(SCHEMA_DIR)

    private fun migrate(
        from: Int,
        to: Int,
        migration: Migration,
        seed: SQLiteConnection.() -> Unit,
    ): SQLiteConnection = runBlocking {
        helper.createDatabase(from).use { db ->
            db.execSQL("PRAGMA foreign_keys = OFF")
            db.seed()
        }
        helper.runMigrationsAndValidate(to, listOf(migration))
    }

    /** G4 chain rehearsal: several hand-written hops in one pass (Room auto-migrations only apply
     *  inside a real builder — all chain sources here are >= 94, above the auto-gap at 93→94). */
    private fun migrateChain(
        from: Int,
        to: Int,
        migrations: List<Migration>,
        seed: SQLiteConnection.() -> Unit,
    ): SQLiteConnection = runBlocking {
        helper.createDatabase(from).use { db ->
            db.execSQL("PRAGMA foreign_keys = OFF")
            db.seed()
        }
        helper.runMigrationsAndValidate(to, migrations)
    }

    @Test
    fun backfillsNormalizedNameLocaleInvariant() {
        migrate(94, 95, CommonMigrations.MIGRATION_94_95) {
            insertTag(1, "uuid-1", "Work")
            insertTag(2, "uuid-2", "Mom's") // apostrophe exercises the bound-parameter backfill
            insertTag(3, "uuid-3", "ÉCOLE")
            insertTag(4, "uuid-4", "  Spaced  ") // leading/trailing whitespace is trimmed
        }.use {
            assertEquals(
                listOf("Work" to "work", "Mom's" to "mom's", "ÉCOLE" to "école", "  Spaced  " to "spaced"),
                it.nameAndNormalized(),
            )
        }
    }

    @Test
    fun mergesCaseCollisionPreferringDecoratedRow() {
        migrate(94, 95, CommonMigrations.MIGRATION_94_95) {
            insertTag(1, "uuid-plain", "work")
            insertTag(2, "uuid-decorated", "Work", color = -12345)
        }.use {
            // Only the decorated row survives, keeping its display casing.
            assertEquals(listOf("uuid-decorated" to "Work"), it.remoteIdAndName())
        }
    }

    @Test
    fun mergeTieBreaksByLowestIdWhenUndecorated() {
        migrate(94, 95, CommonMigrations.MIGRATION_94_95) {
            insertTag(5, "uuid-high", "FOO")
            insertTag(3, "uuid-low", "foo")
        }.use {
            assertEquals(listOf("uuid-low" to "foo"), it.remoteIdAndName())
        }
    }

    @Test
    fun repointsAndDedupesJoinRows() {
        migrate(94, 95, CommonMigrations.MIGRATION_94_95) {
            insertTag(1, "uuid-survivor", "Work", color = -12345)
            insertTag(2, "uuid-loser", "work")
            insertJoin(1, task = 100, tagUid = "uuid-survivor", name = "Work")
            insertJoin(2, task = 100, tagUid = "uuid-loser", name = "work") // same task, both variants
            insertJoin(3, task = 200, tagUid = "uuid-loser", name = "work")
        }.use {
            // Loser folded into survivor (tag_uid + denormalized name); duplicate (100, survivor)
            // join row is de-duped.
            assertEquals(
                listOf(
                    Triple(100L, "uuid-survivor", "Work"),
                    Triple(200L, "uuid-survivor", "Work"),
                ),
                it.joinRows(),
            )
        }
    }

    @Test
    fun uniqueIndexRejectsCaseDuplicatesAtRuntime() {
        migrate(94, 95, CommonMigrations.MIGRATION_94_95) {
            insertTag(1, "uuid-1", "Work")
        }.use { db ->
            var threw = false
            try {
                db.execSQL("INSERT INTO `tagdata` (`remoteId`, `name`, `tagOrdering`, `td_order`, `normalized_name`) VALUES ('uuid-2', 'work', '[]', -1, 'work')")
            } catch (e: Exception) {
                threw = true
            }
            assertTrue(threw, "unique index should reject a second normalized 'work'")
        }
    }

    @Test
    fun deletesOrphanedJoinRowsAndAddsMetadataTables() {
        migrate(95, 96, CommonMigrations.MIGRATION_95_96) {
            insertTask(100)
            insertJoin(1, task = 100, tagUid = "uuid-live", name = "Work")
            insertJoin(2, task = 999, tagUid = "uuid-orphan", name = "Gone")
        }.use { db ->
            assertEquals(listOf(Triple(100L, "uuid-live", "Work")), db.joinRows())
            assertEquals(0, db.rowCount("metadata_sync_state"))
            assertEquals(0, db.rowCount("metadata_tombstone"))
        }
    }

    @Test
    fun seedsOneTaskDirtyRowDespiteDuplicateList() {
        migrate(92, 93, CommonMigrations.MIGRATION_92_93) {
            insertTask(100)
            insertAccount(1, uuid = "acct", type = TYPE_CALDAV)
            insertList(1, uuid = "list", account = "acct")
            insertList(2, uuid = "list", account = "acct")
            insertCaldavTask(10, task = 100, calendar = "list", lastSync = 0)
        }.use {
            assertEquals(listOf(Triple(10L, 1L, 0L)), it.taskDirtyRows())
        }
    }

    @Test
    fun computesVersionsAndExcludesLocalAndDeleted() {
        migrate(92, 93, CommonMigrations.MIGRATION_92_93) {
            insertAccount(1, uuid = "remote", type = TYPE_CALDAV)
            insertAccount(2, uuid = "local", type = TYPE_LOCAL)
            insertList(1, uuid = "rlist", account = "remote")
            insertList(2, uuid = "llist", account = "local")
            insertTask(100, modified = 50)
            insertTask(200, modified = 50)
            insertTask(300, modified = 200)
            insertCaldavTask(10, task = 100, calendar = "rlist", lastSync = 100)
            insertCaldavTask(20, task = 300, calendar = "rlist", lastSync = 100)
            insertCaldavTask(30, task = 200, calendar = "rlist", lastSync = 0)
            insertCaldavTask(40, task = 100, calendar = "llist", lastSync = 100)
            insertCaldavTask(50, task = 100, calendar = "rlist", lastSync = 100, deleted = 1)
            insertTask(400, modified = 100)
            insertCaldavTask(60, task = 400, calendar = "rlist", lastSync = 100)
        }.use {
            assertEquals(
                listOf(
                    Triple(10L, 1L, 1L),
                    Triple(20L, 2L, 1L),
                    Triple(30L, 1L, 0L),
                    Triple(60L, 1L, 1L),
                ),
                it.taskDirtyRows(),
            )
        }
    }

    @Test
    fun seedsOneTaskDirtyRowDespiteDuplicateAccount() {
        migrate(92, 93, CommonMigrations.MIGRATION_92_93) {
            insertTask(100)
            insertAccount(1, uuid = "acct", type = TYPE_CALDAV)
            insertAccount(2, uuid = "acct", type = TYPE_CALDAV)
            insertList(1, uuid = "list", account = "acct")
            insertCaldavTask(10, task = 100, calendar = "list", lastSync = 0)
        }.use {
            assertEquals(listOf(Triple(10L, 1L, 0L)), it.taskDirtyRows())
        }
    }

    @Test
    fun seedsUnresolvedCalendarLikeTheTrigger() {
        migrate(92, 93, CommonMigrations.MIGRATION_92_93) {
            insertTask(100)
            insertCaldavTask(10, task = 100, calendar = "missing", lastSync = 0)
        }.use {
            assertEquals(listOf(Triple(10L, 1L, 0L)), it.taskDirtyRows())
        }
    }

    @Test
    fun addsPlatformIdKeepingExistingNotifications() {
        migrate(96, 97, CommonMigrations.MIGRATION_96_97) {
            insertTask(100)
            execSQL(
                "INSERT INTO `notification` (`uid`, `task`, `timestamp`, `type`, `location`) " +
                        "VALUES (1, 100, 12345, 2, NULL)"
            )
        }.use { db ->
            assertEquals(1, db.rowCount("notification"))
            db.prepare("SELECT `task`, `platform_id` FROM `notification`").use {
                assertTrue(it.step())
                assertEquals(100L, it.getLong(0))
                assertTrue(it.isNull(1), "platform_id should start null")
            }
        }
    }

    @Test
    fun addsProjectRulesColumnDefaultingToEmpty() {
        migrate(99, 100, CommonMigrations.MIGRATION_99_100) {
            insertTask(100)
        }.use { db ->
            db.prepare("SELECT `projectRules` FROM `tasks` WHERE `_id` = 100").use {
                assertTrue(it.step())
                assertEquals("", it.getText(0))
            }
        }
    }

    private fun SQLiteConnection.insertTask(id: Long, modified: Long = 0) {
        execSQL(
            "INSERT INTO `tasks` (`_id`, `importance`, `dueDate`, `hideUntil`, `created`, `modified`, `completed`, `deleted`, `estimatedSeconds`, `elapsedSeconds`, `timerStart`, `notificationFlags`, `lastNotified`, `collapsed`, `parent`) " +
                "VALUES ($id, 0, 0, 0, 0, $modified, 0, 0, 0, 0, 0, 0, 0, 0, 0)"
        )
    }

    private fun SQLiteConnection.insertAccount(id: Long, uuid: String, type: Int) {
        prepare("INSERT INTO `caldav_accounts` (`cda_id`, `cda_uuid`, `cda_account_type`, `cda_collapsed`, `cda_server_type`) VALUES (?, ?, ?, 0, 0)")
            .use {
                it.bindLong(1, id)
                it.bindText(2, uuid)
                it.bindLong(3, type.toLong())
                it.step()
            }
    }

    private fun SQLiteConnection.insertList(id: Long, uuid: String, account: String) {
        prepare("INSERT INTO `caldav_lists` (`cdl_id`, `cdl_account`, `cdl_uuid`, `cdl_color`, `cdl_order`, `cdl_access`, `cdl_last_sync`) VALUES (?, ?, ?, 0, 0, 0, 0)")
            .use {
                it.bindLong(1, id)
                it.bindText(2, account)
                it.bindText(3, uuid)
                it.step()
            }
    }

    private fun SQLiteConnection.insertCaldavTask(
        id: Long,
        task: Long,
        calendar: String,
        lastSync: Long,
        deleted: Int = 0,
    ) {
        prepare("INSERT INTO `caldav_tasks` (`cd_id`, `cd_task`, `cd_calendar`, `cd_last_sync`, `cd_deleted`, `gt_moved`, `gt_remote_order`) VALUES (?, ?, ?, ?, ?, 0, 0)")
            .use {
                it.bindLong(1, id)
                it.bindLong(2, task)
                it.bindText(3, calendar)
                it.bindLong(4, lastSync)
                it.bindLong(5, deleted.toLong())
                it.step()
            }
    }

    private fun SQLiteConnection.taskDirtyRows(): List<Triple<Long, Long, Long>> = buildList {
        prepare("SELECT `caldav_task_id`, `dirty_version`, `synced_version` FROM `task_dirty` ORDER BY `caldav_task_id`").use {
            while (it.step()) {
                add(Triple(it.getLong(0), it.getLong(1), it.getLong(2)))
            }
        }
    }

    private fun SQLiteConnection.rowCount(table: String): Int {
        prepare("SELECT COUNT(*) FROM `$table`").use { return if (it.step()) it.getLong(0).toInt() else 0 }
    }

    private fun SQLiteConnection.insertTag(
        id: Long,
        remoteId: String,
        name: String?,
        color: Int? = null,
        icon: String? = null,
    ) {
        prepare("INSERT INTO `tagdata` (`_id`, `remoteId`, `name`, `color`, `tagOrdering`, `td_icon`, `td_order`) VALUES (?, ?, ?, ?, '[]', ?, -1)")
            .use {
                it.bindLong(1, id)
                it.bindText(2, remoteId)
                if (name == null) it.bindNull(3) else it.bindText(3, name)
                if (color == null) it.bindNull(4) else it.bindLong(4, color.toLong())
                if (icon == null) it.bindNull(5) else it.bindText(5, icon)
                it.step()
            }
    }

    private fun SQLiteConnection.insertJoin(id: Long, task: Long, tagUid: String, name: String? = null) {
        prepare("INSERT INTO `tags` (`_id`, `task`, `tag_uid`, `name`) VALUES (?, ?, ?, ?)")
            .use {
                it.bindLong(1, id)
                it.bindLong(2, task)
                it.bindText(3, tagUid)
                if (name == null) it.bindNull(4) else it.bindText(4, name)
                it.step()
            }
    }

    private fun SQLiteConnection.nameAndNormalized(): List<Pair<String, String>> = buildList {
        prepare("SELECT `name`, `normalized_name` FROM `tagdata` ORDER BY `_id`").use {
            while (it.step()) {
                add((if (it.isNull(0)) "" else it.getText(0)) to it.getText(1))
            }
        }
    }

    private fun SQLiteConnection.remoteIdAndName(): List<Pair<String, String>> = buildList {
        prepare("SELECT `remoteId`, `name` FROM `tagdata` ORDER BY `_id`").use {
            while (it.step()) {
                add(it.getText(0) to it.getText(1))
            }
        }
    }

    private fun SQLiteConnection.joinRows(): List<Triple<Long, String, String?>> = buildList {
        prepare("SELECT `task`, `tag_uid`, `name` FROM `tags` ORDER BY `_id`").use {
            while (it.step()) {
                add(Triple(it.getLong(0), it.getText(1), if (it.isNull(2)) null else it.getText(2)))
            }
        }
    }

    // ---------- filters uuid (settings-sync DD3, 100→101) ----------

    @Test
    fun backfillsFreshUuidForEveryFilter() {
        migrate(100, 101, CommonMigrations.MIGRATION_100_101) {
            insertFilter(1, "Work", " WHERE 1=1", 3)
            insertFilter(2, "Someday", null, -1)
            insertFilter(3, null, null, -1)
        }.use { db ->
            val uuids = db.filterIdAndUuid()
            assertEquals(3, uuids.size)
            assertEquals(listOf(1L, 2L, 3L), uuids.map { it.first }) // rows survive in order
            assertTrue(uuids.all { it.second.isNotBlank() })
            assertEquals(uuids.size, uuids.map { it.second }.distinct().size) // fresh + unique
            db.prepare("SELECT `title`, `sql`, `f_order` FROM `filters` WHERE `_id` = 1").use {
                assertTrue(it.step())
                assertEquals("Work", it.getText(0))
                assertEquals(" WHERE 1=1", it.getText(1))
                assertEquals(3L, it.getLong(2)) // payload columns untouched
            }
        }
    }

    @Test
    fun filterUuidChainFromStable98() {
        // play-stable + desktop-stable write 98: the primary real-world path (G4)
        migrateChain(
            98,
            101,
            listOf(
                CommonMigrations.MIGRATION_98_99,
                CommonMigrations.MIGRATION_99_100,
                CommonMigrations.MIGRATION_100_101,
            ),
        ) {
            insertFilter(7, "Chained", " WHERE 1=1", 1)
        }.use { db ->
            val uuids = db.filterIdAndUuid()
            assertEquals(listOf(7L), uuids.map { it.first })
            assertTrue(uuids.single().second.isNotBlank())
        }
    }

    // ---------- filters ts (settings-sync DD6, 101→102) ----------

    @Test
    fun backfillsTsForEveryFilter() {
        migrate(101, 102, CommonMigrations.MIGRATION_101_102) {
            insertFilter(1, "Work", " WHERE 1=1", 3)
            insertFilter(2, "Someday", null, -1)
        }.use { db ->
            val rows = db.filterIdAndTs()
            assertEquals(listOf(1L, 2L), rows.map { it.first }) // rows survive untouched
            assertTrue(rows.all { it.second > 0L }, "every pre-existing row must carry a non-zero stamp: $rows")
            db.prepare("SELECT `title`, `sql`, `f_order` FROM `filters` WHERE `_id` = 1").use {
                assertTrue(it.step())
                assertEquals("Work", it.getText(0)) // payload columns untouched
                assertEquals(3L, it.getLong(2))
            }
        }
    }

    @Test
    fun filterTsChainFromStable98() {
        // stable installs write 98: the primary real-world path to 102 (G4)
        migrateChain(
            98,
            102,
            listOf(
                CommonMigrations.MIGRATION_98_99,
                CommonMigrations.MIGRATION_99_100,
                CommonMigrations.MIGRATION_100_101,
                CommonMigrations.MIGRATION_101_102,
            ),
        ) {
            insertFilter(7, "Chained", " WHERE 1=1", 1)
        }.use { db ->
            assertTrue(db.filterIdAndTs().single().second > 0L)
            assertTrue(db.filterIdAndUuid().single().second.isNotBlank()) // uuid hop survives
        }
    }

    @Test
    fun filterUuidChainFrom99() {
        migrateChain(
            99,
            101,
            listOf(
                CommonMigrations.MIGRATION_99_100,
                CommonMigrations.MIGRATION_100_101,
            ),
        ) {
            insertFilter(9, "Debug build", null, -1)
        }.use { db ->
            assertTrue(db.filterIdAndUuid().single().second.isNotBlank())
        }
    }

    // ---------- caldav_lists identity (settings-sync D9, 102→103) ----------

    @Test
    fun addsListIdentityColumns() {
        migrate(102, 103, CommonMigrations.MIGRATION_102_103) {
            insertCalendar(1, "Inbox", 0)
            insertCalendar(2, "Garden", -1)
        }.use { db ->
            // fresh identity state: unseeded sync_uuid, unsynced, zero ts — handshake seeds later
            assertEquals(listOf("1::0:0", "2::0:0"), db.calendarIdentity())
            db.prepare("SELECT `cdl_name` FROM `caldav_lists` WHERE `cdl_id` = 2").use {
                assertTrue(it.step())
                assertEquals("Garden", it.getText(0)) // payload columns untouched
            }
        }
    }

    @Test
    fun listIdentityChainFromStable98() {
        // G4 rehearsal: the primary real-world path (stable installs) through every hop
        migrateChain(
            98,
            103,
            listOf(
                CommonMigrations.MIGRATION_98_99,
                CommonMigrations.MIGRATION_99_100,
                CommonMigrations.MIGRATION_100_101,
                CommonMigrations.MIGRATION_101_102,
                CommonMigrations.MIGRATION_102_103,
            ),
        ) {
            insertCalendar(5, "Chained", 2)
        }.use { db ->
            assertEquals(listOf("5::0:0"), db.calendarIdentity())
            assertTrue(db.filterIdAndTs().isEmpty()) // filter hops still healthy in the same pass
        }
    }

    private fun SQLiteConnection.insertCalendar(id: Long, name: String?, order: Int) {
        prepare("INSERT INTO `caldav_lists` (`cdl_id`, `cdl_name`, `cdl_color`, `cdl_order`, `cdl_access`, `cdl_last_sync`) VALUES (?, ?, 0, ?, 0, 0)")
            .use {
                it.bindLong(1, id)
                if (name == null) it.bindNull(2) else it.bindText(2, name)
                it.bindLong(3, order.toLong())
                it.step()
            }
    }

    private fun SQLiteConnection.calendarIdentity(): List<String> = buildList {
        prepare("SELECT `cdl_id` || ':' || `cdl_sync_uuid` || ':' || `cdl_synced` || ':' || `cdl_ts` FROM `caldav_lists` ORDER BY `cdl_id`").use {
            while (it.step()) {
                add(it.getText(0))
            }
        }
    }

    private fun SQLiteConnection.insertFilter(id: Long, title: String?, sql: String?, order: Int) {
        prepare("INSERT INTO `filters` (`_id`, `title`, `sql`, `values`, `criterion`, `f_color`, `f_icon`, `f_order`) VALUES (?, ?, ?, NULL, NULL, 0, NULL, ?)")
            .use {
                it.bindLong(1, id)
                if (title == null) it.bindNull(2) else it.bindText(2, title)
                if (sql == null) it.bindNull(3) else it.bindText(3, sql)
                it.bindLong(4, order.toLong())
                it.step()
            }
    }

    private fun SQLiteConnection.filterIdAndUuid(): List<Pair<Long, String>> = buildList {
        prepare("SELECT `_id`, `uuid` FROM `filters` ORDER BY `_id`").use {
            while (it.step()) {
                add(it.getLong(0) to if (it.isNull(1)) "" else it.getText(1))
            }
        }
    }

    private fun SQLiteConnection.filterIdAndTs(): List<Pair<Long, Long>> = buildList {
        prepare("SELECT `_id`, `ts` FROM `filters` ORDER BY `_id`").use {
            while (it.step()) {
                add(it.getLong(0) to it.getLong(1))
            }
        }
    }
}
