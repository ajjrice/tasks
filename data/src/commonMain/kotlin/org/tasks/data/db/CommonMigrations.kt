package org.tasks.data.db

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import org.tasks.data.UUIDHelper
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_LOCAL
import org.tasks.data.entity.TagData
import org.tasks.data.getTextOrNull
import org.tasks.time.DateTimeUtils2

object CommonMigrations {
    val MIGRATION_92_93 = object : Migration(92, 93) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("CREATE TABLE IF NOT EXISTS `task_dirty` (`caldav_task_id` INTEGER NOT NULL PRIMARY KEY, `dirty_version` INTEGER NOT NULL DEFAULT 0, `synced_version` INTEGER NOT NULL DEFAULT 0, FOREIGN KEY(`caldav_task_id`) REFERENCES `caldav_tasks`(`cd_id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_task_dirty_dirty_version_synced_version` ON `task_dirty` (`dirty_version`, `synced_version`)")
            // The CASE below is the SQL mirror of
            // TasksJsonImporter.reconstructDirtyVersion(lastSync, modified) — keep the two in sync.
            connection.execSQL("""
                INSERT INTO `task_dirty` (`caldav_task_id`, `dirty_version`, `synced_version`)
                SELECT ct.`cd_id`,
                  CASE WHEN ct.`cd_last_sync` > 0 AND t.`modified` <= ct.`cd_last_sync` THEN 1
                       WHEN ct.`cd_last_sync` > 0 THEN 2
                       ELSE 1 END,
                  CASE WHEN ct.`cd_last_sync` > 0 THEN 1 ELSE 0 END
                FROM `caldav_tasks` ct
                INNER JOIN `tasks` t ON t.`_id` = ct.`cd_task`
                WHERE ct.`cd_deleted` = 0
                  AND (
                    SELECT `cda_account_type` FROM `caldav_lists`
                    INNER JOIN `caldav_accounts` ON `cda_uuid` = `cdl_account`
                    WHERE `cdl_uuid` = ct.`cd_calendar`
                    LIMIT 1
                  ) IS NOT $TYPE_LOCAL
            """.trimIndent())
        }
    }

    val MIGRATION_94_95 = object : Migration(94, 95) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `tagdata` ADD COLUMN `normalized_name` TEXT NOT NULL DEFAULT ''")

            data class Row(
                val id: Long,
                val remoteId: String?,
                val name: String?,
                val color: Int?,
                val icon: String?,
            )

            val rows = mutableListOf<Row>()
            connection
                .prepare("SELECT `_id`, `remoteId`, `name`, `color`, `td_icon` FROM `tagdata`")
                .use { cursor ->
                    while (cursor.step()) {
                        rows.add(
                            Row(
                                id = cursor.getLong(0),
                                remoteId = cursor.getTextOrNull(1),
                                name = cursor.getTextOrNull(2),
                                color = if (cursor.isNull(3)) null else cursor.getLong(3).toInt(),
                                icon = cursor.getTextOrNull(4),
                            )
                        )
                    }
                }

            connection
                .prepare("UPDATE `tagdata` SET `normalized_name` = ? WHERE `_id` = ?")
                .use { statement ->
                    for (row in rows) {
                        statement.bindText(1, TagData.normalize(row.name))
                        statement.bindLong(2, row.id)
                        statement.step()
                        statement.reset()
                    }
                }

            // Merge case-collisions before the unique index can be created.
            val decorated: (Row) -> Boolean = { (it.color ?: 0) != 0 || !it.icon.isNullOrBlank() }
            rows
                .groupBy { TagData.normalize(it.name) }
                .filter { it.value.size > 1 }
                .forEach { (_, group) ->
                    val survivor = group
                        .sortedWith(compareByDescending(decorated).thenBy { it.id })
                        .first()
                    for (loser in group) {
                        if (loser.id == survivor.id) continue
                        if (loser.remoteId != null && survivor.remoteId != null) {
                            connection
                                .prepare("UPDATE `tags` SET `tag_uid` = ?, `name` = ? WHERE `tag_uid` = ?")
                                .use { statement ->
                                    statement.bindText(1, survivor.remoteId)
                                    if (survivor.name == null) {
                                        statement.bindNull(2)
                                    } else {
                                        statement.bindText(2, survivor.name)
                                    }
                                    statement.bindText(3, loser.remoteId)
                                    statement.step()
                                }
                        }
                        connection.execSQL("DELETE FROM `tagdata` WHERE `_id` = ${loser.id}")
                    }
                }

            // Repointing can leave a task tagged with both variants -> duplicate join rows.
            connection.execSQL(
                "DELETE FROM `tags` WHERE `_id` NOT IN (SELECT MIN(`_id`) FROM `tags` GROUP BY `task`, `tag_uid`)"
            )

            connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_tagdata_normalized_name` ON `tagdata` (`normalized_name`)")
        }
    }

    val MIGRATION_95_96 = object : Migration(95, 96) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("DELETE FROM `tags` WHERE `task` NOT IN (SELECT `_id` FROM `tasks`)")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `metadata_sync_state` (`category` TEXT NOT NULL, `local_id` INTEGER NOT NULL, `dirty_version` INTEGER NOT NULL DEFAULT 0, `synced_version` INTEGER NOT NULL DEFAULT 0, `reaped` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`category`, `local_id`))")
            connection.execSQL("CREATE TABLE IF NOT EXISTS `metadata_tombstone` (`category` TEXT NOT NULL, `entity_key` TEXT NOT NULL, `ts` INTEGER NOT NULL, PRIMARY KEY(`category`, `entity_key`))")
            connection.execSQL("CREATE INDEX IF NOT EXISTS `index_tags_tag_uid` ON `tags` (`tag_uid`)")
        }
    }

    val MIGRATION_96_97 = object : Migration(96, 97) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `notification` ADD COLUMN `platform_id` INTEGER")
        }
    }

    val MIGRATION_97_98 = object : Migration(97, 98) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `tasks` ADD COLUMN `reminderDismissed` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val MIGRATION_98_99 = object : Migration(98, 99) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `tasks` ADD COLUMN `status` INTEGER NOT NULL DEFAULT 0")
        }
    }

    val MIGRATION_99_100 = object : Migration(99, 100) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `tasks` ADD COLUMN `projectRules` TEXT NOT NULL DEFAULT ''")
        }
    }

    /** Settings-sync DD3: stable filter identity. Column stays nullable (pure ALTER, no recreate —
     *  R3 §6); every pre-existing row gets a fresh immutable uuid here, insert sites generate via
     *  the entity default from here on. Never regenerate an existing row's uuid. */
    val MIGRATION_100_101 = object : Migration(100, 101) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL("ALTER TABLE `filters` ADD COLUMN `uuid` TEXT")
            val ids = mutableListOf<Long>()
            connection
                .prepare("SELECT `_id` FROM `filters` WHERE `uuid` IS NULL")
                .use { cursor ->
                    while (cursor.step()) {
                        ids.add(cursor.getLong(0))
                    }
                }
            connection
                .prepare("UPDATE `filters` SET `uuid` = ? WHERE `_id` = ?")
                .use { statement ->
                    for (id in ids) {
                        statement.bindText(1, UUIDHelper.newUUID())
                        statement.bindLong(2, id)
                        statement.step()
                        statement.reset()
                    }
                }
        }
    }

    /**
     * settings-sync M1d.1 (DD6): per-entry LWW stamp on filter rows.
     * Plain ALTER (additive, no indices/FK on `filters` — R3); backfill stamps every existing
     * row with migration time (a single shared stamp is honest: nothing modified them since).
     * Stamping of subsequent writes happens in Kotlin at the write sites, not via trigger —
     * the lane applier must write rows with the SERVER's ts without bumping it (DD5 echo
     * suppression), which a trigger cannot distinguish from a user edit.
     */
    val MIGRATION_101_102 = object : Migration(101, 102) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "ALTER TABLE `filters` ADD COLUMN `ts` INTEGER NOT NULL DEFAULT 0"
            )
            connection.prepare("UPDATE `filters` SET `ts` = ?").use { statement ->
                statement.bindLong(1, DateTimeUtils2.currentTimeMillis())
                statement.step()
            }
        }
    }

    // D9 list identity: cross-device sync uuid + handshake flag + order stamp on calendars.
    // No backfill: sync_uuid is seeded by the sync handshake (server adopt or local seed),
    // and cdl_ts starts at 0 = "never ordered" — the ordering lane treats 0 as oldest ts.
    val MIGRATION_102_103 = object : Migration(102, 103) {
        override suspend fun migrate(connection: SQLiteConnection) {
            connection.execSQL(
                "ALTER TABLE `caldav_lists` ADD COLUMN `cdl_sync_uuid` TEXT NOT NULL DEFAULT ''"
            )
            connection.execSQL(
                "ALTER TABLE `caldav_lists` ADD COLUMN `cdl_synced` INTEGER NOT NULL DEFAULT 0"
            )
            connection.execSQL(
                "ALTER TABLE `caldav_lists` ADD COLUMN `cdl_ts` INTEGER NOT NULL DEFAULT 0"
            )
        }
    }

    val all: Array<Migration> = arrayOf(
        MIGRATION_92_93,
        MIGRATION_94_95,
        MIGRATION_95_96,
        MIGRATION_96_97,
        MIGRATION_97_98,
        MIGRATION_98_99,
        MIGRATION_99_100,
        MIGRATION_100_101,
        MIGRATION_101_102,
        MIGRATION_102_103,
    )
}
