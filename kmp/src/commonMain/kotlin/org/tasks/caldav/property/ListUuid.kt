package org.tasks.caldav.property

import at.bitfire.dav4jvm.Property

/**
 * Cross-device list identity (D9): dead property on each calendar collection holding the
 * collection's sync uuid. Read for free on the home-set PROPFIND ride (registered in
 * CaldavClient.calendarProperties); written by the identity handshake via
 * CaldavClient.setListUuid. Invisible to legacy clients (named-property PROPFINDs only).
 */
data class ListUuid(
    val uuid: String,
) : Property {
    companion object Companion {
        val NAME = Property.Name(PropertyUtils.NS_TASKS, "list-uuid")
        val Factory = textDeadPropertyFactory(NAME) { ListUuid(it) }
    }
}
