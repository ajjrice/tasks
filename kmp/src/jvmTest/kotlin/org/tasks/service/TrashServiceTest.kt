package org.tasks.service

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.After
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import org.tasks.DatabaseTest
import org.tasks.InMemoryDataStore
import org.tasks.caldav.CaldavClient
import org.tasks.caldav.CaldavClientProvider
import org.tasks.caldav.failFastServer
import org.tasks.caldav.multiStatus
import org.tasks.caldav.testClientProvider
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.preferences.TasksPreferences

/**
 * Spec: SPEC-trash-list-identity.md — discover-before-create for the trash
 * list (T1–T6). The client is real (against MockWebServer) so the Depth-1
 * PROPFIND parsing is exercised for real; only the provider is mocked to
 * hand it out. MKCOL assertions read the server's recorded requests.
 */
class TrashServiceTest : DatabaseTest() {

    private val caldavDao = db.caldavDao()
    private val taskDao = db.taskDao()
    private val preferences = TasksPreferences(InMemoryDataStore())
    private val server = failFastServer()
    private val clientProvider: CaldavClientProvider = mock()

    private val trashService by lazy {
        TrashService(
            tasksPreferences = preferences,
            caldavDao = caldavDao,
            caldavClientProvider = clientProvider,
            taskDao = taskDao,
            alarmDao = db.alarmDao(),
            notifier = mock(),
            undoRedoStore = mock(),
            taskMover = { mock() },
            taskDeleter = { mock() },
        )
    }

    @Before
    fun setUp() {
        CaldavClient.registerFactories()
        runBlocking {
            server.start()
            val client = testClientProvider(preferences)
                .forUrl(server.url("/dav/").toString(), "user", "password")
            whenever(clientProvider.forAccount(any(), anyOrNull())).thenReturn(client)
        }
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private suspend fun insertAccount(uuid: String): CaldavAccount {
        val account = CaldavAccount(accountType = CaldavAccount.TYPE_CALDAV, uuid = uuid)
        caldavDao.insert(account)
        return account
    }

    private suspend fun insertCalendar(account: String, uuid: String, name: String, url: String = "") {
        caldavDao.insert(CaldavCalendar(account = account, uuid = uuid, name = name, url = url))
    }

    private suspend fun insertTaskIn(calendarUuid: String) {
        val task = Task(title = "task in $calendarUuid")
        taskDao.createNew(task)
        caldavDao.insert(CaldavTask(task = task.id, calendar = calendarUuid))
    }

    @Test
    fun `T1 adopts server trash list without MKCOL`() = runBlocking {
        val account = insertAccount("acct-1")
        server.enqueue(multiStatus(homeSetWith(calendar(TRASH_HREF, "Archived"), calendar(WORK_HREF, "Work"))))

        val trash = trashService.ensureTrashList(account)

        assertNotNull(trash)
        assertEquals(server.url(TRASH_HREF).toString(), trash!!.url)
        assertEquals("Archived", trash.name)
        assertEquals(trash.uuid, trashService.trashUuid("acct-1"))
        assertEquals(trash.uuid, caldavDao.getCalendarByUrl(account.uuid!!, trash.url!!)?.uuid)
        assertNoMkcol()
    }

    @Test
    fun `T2 adopts local row by name with no server call`() = runBlocking {
        val account = insertAccount("acct-1")
        insertCalendar(account = "acct-1", uuid = "cal-archived", name = "Archived")

        val trash = trashService.ensureTrashList(account)

        assertEquals("cal-archived", trash?.uuid)
        assertEquals("cal-archived", trashService.trashUuid("acct-1"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `T3 MKCOLs exactly once when nothing exists`() = runBlocking {
        val account = insertAccount("acct-1")
        server.enqueue(multiStatus(homeSetWith(calendar(WORK_HREF, "Work"))))
        server.enqueue(MockResponse().setResponseCode(201))

        val trash = trashService.ensureTrashList(account)

        assertNotNull(trash)
        assertEquals(trash?.uuid, trashService.trashUuid("acct-1"))
        assertEquals(1, mkcolCount())
    }

    @Test
    fun `T4 probe failure falls through to MKCOL`() = runBlocking {
        val account = insertAccount("acct-1")
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setResponseCode(201))

        val trash = trashService.ensureTrashList(account)

        assertNotNull(trash)
        assertEquals(1, mkcolCount())
    }

    @Test
    fun `T5 name collision adopts the list with the most tasks`() = runBlocking {
        insertAccount("acct-1")
        insertCalendar(account = "acct-1", uuid = "small", name = "Archived")
        insertCalendar(account = "acct-1", uuid = "big", name = "Archived")
        insertTaskIn("small")
        insertTaskIn("big")
        insertTaskIn("big")

        val trash = trashService.ensureTrashList(insertAccount("acct-1"))

        assertEquals("big", trash?.uuid)
    }

    @Test
    fun `T6 stale cache re-runs discovery and adopts, no MKCOL`() = runBlocking {
        val account = insertAccount("acct-1")
        preferences.set(TrashService.trashListKey("acct-1"), "gone-uuid")
        server.enqueue(multiStatus(homeSetWith(calendar(TRASH_HREF, "Archived"))))

        val trash = trashService.ensureTrashList(account)

        assertNotNull(trash)
        assertEquals(server.url(TRASH_HREF).toString(), trash!!.url)
        assertNoMkcol()
    }

    @Test
    fun `cached list short-circuits without any server call`() = runBlocking {
        insertAccount("acct-1")
        insertCalendar(account = "acct-1", uuid = "cal-archived", name = "Archived")
        preferences.set(TrashService.trashListKey("acct-1"), "cal-archived")

        val trash = trashService.ensureTrashList(insertAccount("acct-1"))

        assertEquals("cal-archived", trash?.uuid)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `account without uuid gets null`() = runBlocking {
        assertNull(trashService.ensureTrashList(CaldavAccount(accountType = CaldavAccount.TYPE_CALDAV, uuid = null)))
    }

    private fun assertNoMkcol() {
        assertTrue("no MKCOL expected, got: ${requestMethods()}", requestMethods().none { it == "MKCOL" })
    }

    private fun mkcolCount(): Int = requestMethods().count { it == "MKCOL" }

    // Drains the recorded queue with a short bound; the blocking takeRequest()
    // would wait forever once the queue is drained.
    private fun requestMethods(): List<String> {
        val methods = mutableListOf<String>()
        repeat(server.requestCount) {
            val req = server.takeRequest(2, TimeUnit.SECONDS) ?: return methods
            methods += req.method ?: ""
        }
        return methods
    }

    private fun homeSetWith(vararg responses: String) = """
        <?xml version="1.0"?>
        <d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:cs="http://calendarserver.org/ns/">
            <d:response>
                <d:href>/dav/</d:href>
                <d:propstat>
                    <d:prop><d:resourcetype><d:collection /></d:resourcetype></d:prop>
                    <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
            </d:response>
            ${responses.joinToString("")}
        </d:multistatus>
    """.trimIndent()

    private fun calendar(href: String, displayName: String) = """
        <d:response>
            <d:href>$href</d:href>
            <d:propstat>
                <d:prop>
                    <d:resourcetype><d:collection /><cal:calendar /></d:resourcetype>
                    <d:displayname>$displayName</d:displayname>
                    <cal:supported-calendar-component-set><cal:comp name="VTODO" /></cal:supported-calendar-component-set>
                </d:prop>
                <d:status>HTTP/1.1 200 OK</d:status>
            </d:propstat>
        </d:response>
    """

    companion object {
        private const val TRASH_HREF = "/dav/calendars/archived/"
        private const val WORK_HREF = "/dav/calendars/work/"
    }
}
