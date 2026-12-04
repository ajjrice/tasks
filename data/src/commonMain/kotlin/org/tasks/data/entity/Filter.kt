package org.tasks.data.entity

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.PrimaryKey
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import org.tasks.CommonParcelable
import org.tasks.CommonParcelize
import org.tasks.data.NO_ORDER
import org.tasks.data.Redacted
import org.tasks.data.UUIDHelper
import org.tasks.time.DateTimeUtils2

@Serializable
@CommonParcelize
@Entity(tableName = "filters")
data class Filter(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = "_id")
    @Transient
    val id: Long = 0,
    @Redacted
    @ColumnInfo(name = "title")
    val title: String? = null,
    @Redacted
    @ColumnInfo(name = "sql")
    val sql: String? = null,
    @Redacted
    @ColumnInfo(name = "values")
    val values: String? = null,
    @Redacted
    @ColumnInfo(name = "criterion")
    val criterion: String? = null,
    @ColumnInfo(name = "f_color")
    val color: Int? = 0,
    @ColumnInfo(name = "f_icon")
    val icon: String? = null,
    @ColumnInfo(name = "f_order")
    val order: Int = NO_ORDER,
    /** Stable identity for settings-sync (DD3): assigned at construction, immutable — never
     *  regenerated, never rewritten by update/copy of an existing row. DB column is nullable only
     *  so the 100→101 ALTER is additive; the migration backfills every pre-existing row. */
    @ColumnInfo(name = "uuid")
    val uuid: String? = UUIDHelper.newUUID(),
    /** Per-entry last-write-wins stamp for settings-sync (SPEC DD6: "row modified time").
     *  New rows carry construction time; user edits re-stamp explicitly at the write sites
     *  (deliberately NOT a DB trigger: order-apply by the lane applier must be able to write
     *  rows without bumping ts, or echo suppression corrupts LWW — see SPEC DD5). */
    @ColumnInfo(name = "ts", defaultValue = "0")
    val ts: Long = DateTimeUtils2.currentTimeMillis(),
) : CommonParcelable
