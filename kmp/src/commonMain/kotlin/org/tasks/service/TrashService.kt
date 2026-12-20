package org.tasks.service

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bitfire.dav4jvm.ktor.Response
import at.bitfire.dav4jvm.property.caldav.CalendarColor
import at.bitfire.dav4jvm.property.webdav.DisplayName
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.tasks.caldav.CaldavClient
import org.tasks.caldav.CaldavClientProvider
import org.tasks.caldav.canonical
import org.tasks.data.TaskMover
import org.tasks.data.UUIDHelper
import org.tasks.data.dao.AlarmDao
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.db.DbUtils.dbchunk
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.Task
import org.tasks.notifications.CancelReason
import org.tasks.notifications.Notifier
import org.tasks.preferences.TasksPreferences
import org.tasks.time.DateTimeUtils2.currentTimeMillis

/**
 * Trash semantics for deletes (spec D5–D7): instead of staging a hard delete,
 * the subtree moves into a per-account CalDAV list ("Archived" by default)
 * whose remote survives sync. Restoring is a plain move back — [TaskMover]
 * already recreates a task's remote when the old one is gone.
 *
 * The trash list is discovered before it is created (spec trash-list-identity):
 * the uuid is cached per account in preferences, but a cache miss first adopts
 * an existing list — locally by name, then on the server via a Depth-1 PROPFIND
 * keyed on D:displayname (zero server config) — and only MKCOLs when nothing
 * matches. Without this, a wiped device MKCOLs a duplicate "Archived"
 * collection per device. The hiding predicate and the Backups pane both key
 * off that cache.
 *
 * Alarms: trashed tasks must stay silent. Alarm rows are parked by shifting
 * their times a century forward ([ALARM_SHIFT]) and shifted back on restore —
 * reversible, idempotent under the "already trashed ⇒ hard delete" rule, and
 * no reminder recompute is needed.
 */
class TrashService(
    private val tasksPreferences: TasksPreferences,
    private val caldavDao: CaldavDao,
    private val caldavClientProvider: CaldavClientProvider,
    private val taskDao: TaskDao,
    private val alarmDao: AlarmDao,
    private val notifier: Notifier,
    private val undoRedoStore: UndoRedoStore,
    // Cycle breaker: TaskMover depends on TaskDeleter, which routes deletes
    // through this service. The provider is only invoked at move time.
    private val taskMover: () -> TaskMover,
    private val taskDeleter: () -> TaskDeleter,
) {

    /** What a delete attempt did: [trashed] rows + roots ([remainingRootIds]) left for the hard path. */
    data class Outcome(val trashed: List<Task>, val remainingRootIds: List<Long>)

    suspend fun isEnabled(): Boolean =
        tasksPreferences.get(TRASH_ENABLED, true)

    suspend fun setEnabled(enabled: Boolean) =
        tasksPreferences.set(TRASH_ENABLED, enabled)

    suspend fun listName(): String =
        tasksPreferences.get(TRASH_LIST_NAME, DEFAULT_LIST_NAME).ifBlank { DEFAULT_LIST_NAME }

    suspend fun setListName(name: String) =
        tasksPreferences.set(TRASH_LIST_NAME, name.ifBlank { DEFAULT_LIST_NAME })

    /** Cached trash uuid for an account, valid only while the list still exists. */
    suspend fun trashUuid(accountUuid: String): String? =
        tasksPreferences.get(trashListKey(accountUuid), "")
            .takeIf { it.isNotEmpty() }
            ?.takeIf { caldavDao.getCalendar(it) != null }

    /**
     * The account's trash list: cached, adopted (locally by name, then server
     * by displayname), or MKCOL'd on first use. Returns null when the server
     * refuses or the account is unreachable — deletes then fall back to the
     * classic hard path, so a broken trash setup can never block a delete.
     */
    suspend fun ensureTrashList(account: CaldavAccount): CaldavCalendar? {
        val accountUuid = account.uuid ?: return null
        trashUuid(accountUuid)?.let { return caldavDao.getCalendar(it) }
        val name = listName()
        discoverLocal(accountUuid, name)?.let { return adopt(accountUuid, it) }
        return try {
            caldavClientProvider.forAccount(account).use { client ->
                val remote = try {
                    discoverRemote(account, name, client)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    Logger.e(e, TAG) { "trash discovery failed; falling back to create" }
                    null
                }
                remote?.let { return adopt(accountUuid, it) }
                createTrashList(account, name, client)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Logger.e(e, TAG) { "could not create trash list for account" }
            null
        }
    }

    /**
     * A synced local row already named [name] (T2/T5): adopt it, no network.
     * On a name collision (proliferation already synced) take the list with
     * the most tasks — deterministic and matches the consolidation target.
     */
    private suspend fun discoverLocal(accountUuid: String, name: String): CaldavCalendar? {
        val rows = caldavDao.getCalendarsByAccount(accountUuid)
            .filter { it.name == name && it.uuid != null }
        if (rows.isEmpty()) {
            return null
        }
        if (rows.size == 1) {
            return rows.first()
        }
        return rows.maxByOrNull { caldavDao.taskIdsByCalendar(it.uuid!!).size }
    }

    /**
     * Server discovery (T1): Depth-1 PROPFIND on the calendar home (same call
     * calendar sync uses), keyed on D:displayname. Candidates with an existing
     * local row are adopted by URL (max tasks wins); otherwise the first
     * candidate gets a fresh row. v1 trade-off: a renamed trash list is
     * invisible to this probe — see SPEC-trash-list-identity.md.
     */
    private suspend fun discoverRemote(
        account: CaldavAccount,
        name: String,
        client: CaldavClient,
    ): CaldavCalendar? {
        val candidates = client.calendars().filter { it[DisplayName::class]?.displayName == name }
        if (candidates.isEmpty()) {
            return null
        }
        val withRows = candidates.mapNotNull {
            caldavDao.getCalendarByUrl(account.uuid!!, it.href.canonical().toString())
        }
        if (withRows.isNotEmpty()) {
            return withRows.maxByOrNull { caldavDao.taskIdsByCalendar(it.uuid!!).size }
        }
        val first = candidates.first()
        val url = first.href.canonical().toString()
        val calendar = CaldavCalendar(
            uuid = UUIDHelper.newUUID(),
            account = account.uuid,
            url = url,
            name = name,
            color = first[CalendarColor::class]?.color ?: TRASH_COLOR,
        )
        caldavDao.insert(calendar)
        return caldavDao.getCalendarByUrl(account.uuid!!, url)
    }

    /** Classic lazy creation (T3): MKCOL + local row, unchanged behaviour. */
    private suspend fun createTrashList(account: CaldavAccount, name: String, client: CaldavClient): CaldavCalendar? {
        val url = withContext(Dispatchers.IO) {
            client.makeCollection(name, TRASH_COLOR, null)
        }
        val calendar = CaldavCalendar(
            uuid = UUIDHelper.newUUID(),
            account = account.uuid,
            url = url,
            name = name,
            color = TRASH_COLOR,
        )
        caldavDao.insert(calendar)
        return adopt(account.uuid.orEmpty(), calendar)
    }

    /** Seed the per-account cache and return the row (freshly read). */
    private suspend fun adopt(accountUuid: String, calendar: CaldavCalendar): CaldavCalendar? {
        if (accountUuid.isNotEmpty() && calendar.uuid != null) {
            tasksPreferences.set(trashListKey(accountUuid), calendar.uuid!!)
        }
        return calendar.uuid?.let { caldavDao.getCalendar(it) }
    }

    /**
     * Gate for [TaskDeleter.markDeleted]. Roots on remote lists move to the
     * account's trash; roots on local lists, roots already inside the trash
     * (delete-from-trash = real delete), and roots whose server is
     * unreachable are left in [Outcome.remainingRootIds] for the classic
     * staged delete. Returns null when trash is off or nothing could be
     * trashed, meaning "run the classic delete exactly as before".
     */
    suspend fun interceptDelete(taskIds: List<Long>): Outcome? {
        if (!isEnabled()) {
            return null
        }
        val rootIds = taskIds.toSet()
        val roots = taskDao.fetch(taskIds).filter { it.id in rootIds && !it.readOnly }
        if (roots.isEmpty()) {
            return null
        }
        val trashedRoots = ArrayList<Task>()
        val remaining = ArrayList<Long>()
        for (root in roots) {
            val account = caldavDao.getAccountForTask(root.id)
            val originList = caldavDao.getCalendarUuidForTask(root.id)
            val trash = account
                ?.takeIf { originList != null && originList != trashUuid(account.uuid.orEmpty()) }
                ?.let { ensureTrashList(it) }
            if (account == null || originList == null || trash?.uuid == null) {
                remaining.add(root.id)
                continue
            }
            taskMover().move(root.id, trash.uuid!!, 0L)
            undoRedoStore.push(
                title = root.title.orEmpty(),
                verb = UndoVerb.DELETED,
                action = UndoAction.Restore(
                    taskIds = listOf(root.id),
                    originListUuid = originList,
                    originParent = root.parent,
                    trashListUuid = trash.uuid!!,
                ),
            )
            trashedRoots.add(root)
        }
        if (trashedRoots.isEmpty()) {
            return null
        }
        val subtree = trashedRoots
            .flatMap { listOf(it.id) + taskDao.getChildren(it.id) }
            .distinct()
        silenceAlarms(subtree, forward = true)
        notifier.cancel(subtree, CancelReason.TRASH)
        val trashed = taskDao.fetch(subtree)
        return if (remaining.isEmpty()) Outcome(trashed, emptyList()) else Outcome(trashed, remaining)
    }

    /** Park (forward) or restore (backward) alarm rows for [taskIds]. */
    suspend fun silenceAlarms(taskIds: List<Long>, forward: Boolean) {
        val delta = if (forward) ALARM_SHIFT else -ALARM_SHIFT
        taskIds.dbchunk().forEach { alarmDao.shiftTimes(it, delta) }
    }

    /** One account's trash contents, for the Backups pane. */
    data class Entry(val account: CaldavAccount, val calendar: CaldavCalendar, val tasks: List<Task>)

    suspend fun entries(): List<Entry> =
        caldavDao.getAccounts()
            .mapNotNull { account ->
                val uuid = account.uuid?.let { trashUuid(it) } ?: return@mapNotNull null
                val calendar = caldavDao.getCalendar(uuid) ?: return@mapNotNull null
                val tasks = taskDao.fetch(caldavDao.taskIdsByCalendar(uuid)).filterNot { it.readOnly }
                Entry(account, calendar, tasks)
            }

    suspend fun purgeDays(): Int = tasksPreferences.get(TRASH_PURGE_DAYS, DEFAULT_PURGE_DAYS)

    suspend fun setPurgeDays(days: Int) = tasksPreferences.set(TRASH_PURGE_DAYS, days)

    /**
     * Manual purge (spec D6): hard-delete trash subtrees older than [days].
     * Expired rows take the classic staged-delete path — the interceptor
     * recognises them as already-trashed and never re-moves them.
     */
    suspend fun eligibleIds(days: Int): List<Long> {
        val cutoff = currentTimeMillis() - days * 24L * 60L * 60L * 1000L
        return entries()
            .flatMap { entry ->
                entry.tasks
                    .filter { it.parent == 0L && it.modificationDate in 1 until cutoff }
                    .map { it.id }
            }
            .let { roots -> roots + roots.flatMap { taskDao.getChildren(it) } }
            .distinct()
    }

    suspend fun purgeCount(days: Int): Int = eligibleIds(days).size

    suspend fun purge(days: Int): Int {
        val ids = eligibleIds(days)
        if (ids.isEmpty()) {
            return 0
        }
        setPurgeDays(days)
        taskDeleter().markDeleted(ids)
        return ids.size
    }

    /**
     * Rename the existing trash lists (spec: rename = rename the calendar).
     * Server PROPPATCH first, local row second — a refused rename leaves the
     * pref untouched so the pane and the server never drift silently.
     */
    suspend fun rename(name: String): Boolean {
        val trimmed = name.trim().ifBlank { DEFAULT_LIST_NAME }
        val entries = entries()
        if (entries.isEmpty()) {
            setListName(trimmed)
            return true
        }
        return try {
            for (entry in entries) {
                withContext(Dispatchers.IO) {
                    caldavClientProvider.forAccount(entry.account, entry.calendar.url!!)
                        .use { it.updateCollection(trimmed, entry.calendar.color, null) }
                }
                caldavDao.update(entry.calendar.copy(name = trimmed))
            }
            setListName(trimmed)
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Logger.e(e, TAG) { "could not rename trash list" }
            false
        }
    }

    companion object {
        private const val TAG = "TrashService"
        const val DEFAULT_LIST_NAME = "Archived"
        val TRASH_COLOR = 0xFF757575.toInt()

        /** A century — park alarms far enough out that they never fire. */
        const val ALARM_SHIFT = 100L * 365 * 24 * 60 * 60 * 1000

        val TRASH_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("trash_enabled")
        val TRASH_LIST_NAME: Preferences.Key<String> = stringPreferencesKey("trash_list_name")
        val TRASH_PURGE_DAYS: Preferences.Key<Int> = intPreferencesKey("trash_purge_days")
        const val DEFAULT_PURGE_DAYS = 30

        fun trashListKey(accountUuid: String): Preferences.Key<String> =
            stringPreferencesKey("trash_list_$accountUuid")
    }
}

/** True when [listUuid] is this account's registered trash list. */
suspend fun TasksPreferences.isTrashList(accountUuid: String?, listUuid: String?): Boolean {
    if (accountUuid.isNullOrEmpty() || listUuid.isNullOrEmpty()) {
        return false
    }
    return get(TrashService.trashListKey(accountUuid), "").let { it.isNotEmpty() && it == listUuid }
}
