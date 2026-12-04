package org.tasks.caldav.settings

import at.bitfire.dav4jvm.Property
import at.bitfire.dav4jvm.PropertyFactory
import at.bitfire.dav4jvm.PropertyRegistry
import at.bitfire.dav4jvm.XmlPullParser
import at.bitfire.dav4jvm.XmlReader
import org.tasks.caldav.property.PropertyUtils

/**
 * Self-describing dead property for settings lanes (R4 §1.3): the parsed instance carries its
 * own [Property.Name], so a batched multi-lane PROPFIND response can be attributed per name.
 * Registered dav4jvm properties otherwise know their name only via the companion NAME, which
 * makes N-lane attribution through the 2xx-only [at.bitfire.dav4jvm.Response.properties] view
 * impossible.
 */
data class LaneText(val name: Property.Name, val text: String) : Property {

    class Factory(private val name: Property.Name) : PropertyFactory {
        override fun getName(): Property.Name = name
        override fun create(parser: XmlPullParser): Property =
            LaneText(name, XmlReader(parser).readText()?.takeIf { it.isNotBlank() } ?: "")
    }
}

/**
 * Wire names for the settings lanes (SPEC D5/D7 table). Payload property `<wire>-version` twin.
 * Tag metadata keeps its dedicated properties and frozen TagMetadataSync — not listed here.
 */
object LaneWire {

    const val FILTER_SETTINGS = "filter-settings"
    const val LIST_ORDERING = "list-ordering"
    const val TASK_DEFAULTS = "task-defaults"
    const val LIST_VIEW_SETTINGS = "list-view-settings"
    const val SNOOZE_PRESETS = "snooze-presets"
    const val TRASH_POLICY = "trash-policy"
    const val TIMER_STATE = "timer-state" // reserved, unwired in v1 (D5)

    /** All lane payload names the engine may register (order = declaration order, D5 table). */
    val PAYLOAD_NAMES: List<String> = listOf(
        FILTER_SETTINGS,
        LIST_ORDERING,
        TASK_DEFAULTS,
        LIST_VIEW_SETTINGS,
        SNOOZE_PRESETS,
        TRASH_POLICY,
        TIMER_STATE,
    )

    fun twinOf(wireName: String): String = "$wireName-version"

    fun payloadProp(wireName: String): Property.Name = Property.Name(PropertyUtils.NS_TASKS, wireName)

    fun twinProp(wireName: String): Property.Name = payloadProp(twinOf(wireName))

    /** Register one LaneText factory per lane payload AND twin name. Unknown property names are
     *  dropped silently at parse time (R4 §1.3), so every name the engine reads MUST be here. */
    fun registerFactories() {
        val factories = PAYLOAD_NAMES.flatMap { wire ->
            listOf(LaneText.Factory(payloadProp(wire)), LaneText.Factory(twinProp(wire)))
        }
        PropertyRegistry.register(factories)
    }
}
