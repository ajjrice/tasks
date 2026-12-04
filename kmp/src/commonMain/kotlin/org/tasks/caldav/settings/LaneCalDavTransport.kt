package org.tasks.caldav.settings

import at.bitfire.dav4jvm.Property
import io.ktor.http.Url
import org.tasks.caldav.CaldavClient

/** CaldavClient-backed transport for [SettingsLaneEngine] (M1b.1/M1b.2 shapes, R4 seam map). */
class LaneCalDavTransport(private val client: CaldavClient) : SettingsLaneTransport {

    override suspend fun read(url: Url, names: List<Property.Name>): Map<Property.Name, String?> =
        client.laneProperties(url, names)

    override suspend fun push(url: Url, set: List<Pair<Property.Name, String>>): Boolean =
        client.pushLaneSet(url, set)
}
