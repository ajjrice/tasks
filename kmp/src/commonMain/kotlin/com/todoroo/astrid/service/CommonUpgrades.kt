package com.todoroo.astrid.service

import org.tasks.caldav.VtodoCache
import org.tasks.data.db.Database
import org.tasks.preferences.TasksPreferences
import org.tasks.security.Encryption
import org.tasks.service.Upgrade
import org.tasks.service.UpgradeStep

object CommonUpgrades {
    fun all(
        database: Database,
        encryption: Encryption,
        vtodoCache: VtodoCache,
        openTasksStatuses: suspend () -> Unit = {},
        msalSubjects: suspend () -> Map<String, String> = { emptyMap() },
        tasksPreferences: TasksPreferences? = null,
    ): List<UpgradeStep> = listOf(
        UpgradeStep(Upgrade_15_11.VERSION) {
            Upgrade_15_11(database.upgraderDao(), database.dirtyDao())
        },
    ) + platformUpgrades(database) + listOfNotNull(
        UpgradeStep(Upgrade_15_14_1.VERSION) {
            Upgrade_15_14_1(database.caldavDao())
        },
        UpgradeStep(Upgrade_15_14_2.VERSION) {
            Upgrade_15_14_2(database.caldavDao())
        },
        UpgradeStep(Upgrade_15_15.VERSION) {
            Upgrade {
                Upgrade_15_15(database.caldavDao(), encryption, msalSubjects).run()
                Upgrade_15_15_Status(
                    database.upgraderDao(),
                    database.caldavDao(),
                    vtodoCache,
                    openTasksStatuses,
                ).run()
            }
        },
        // Settings-sync DD3 rekey; only runs where TasksPreferences is wired (composeApp builds)
        tasksPreferences?.let {
            UpgradeStep(Upgrade_15_15_1.VERSION) {
                Upgrade_15_15_1(database.filterDao(), it)
            }
        },
        // Settings-sync M2 rekey: list view keys drop the device-local account component
        tasksPreferences?.let {
            UpgradeStep(Upgrade_15_15_2.VERSION) {
                Upgrade_15_15_2(database.caldavDao(), it)
            }
        },
        // Settings-sync M2c GC: orphaned view keys whose owner is verifiably gone
        tasksPreferences?.let {
            UpgradeStep(Upgrade_15_15_3.VERSION) {
                Upgrade_15_15_3(database.caldavDao(), database.filterDao(), it)
            }
        },
    )
}

internal expect fun platformUpgrades(database: Database): List<UpgradeStep>
