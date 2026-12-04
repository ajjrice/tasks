package org.tasks.data.dao

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import org.tasks.data.entity.Filter
import org.tasks.data.NO_ORDER

@Dao
interface FilterDao {
    @Update
    suspend fun update(filter: Filter)

    @Query("DELETE FROM filters WHERE _id = :id")
    suspend fun delete(id: Long)

    @Delete
    suspend fun delete(filter: Filter)

    @Query("SELECT * FROM filters WHERE title = :title COLLATE NOCASE LIMIT 1")
    suspend fun getByName(title: String): Filter?

    @Insert
    suspend fun insert(filter: Filter): Long

    @Query("SELECT * FROM filters")
    suspend fun getFilters(): List<Filter>

    @Query("SELECT * FROM filters WHERE _id = :id LIMIT 1")
    suspend fun getById(id: Long): Filter?

    @Query("SELECT * FROM filters WHERE uuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): Filter?

    // settings-sync DD6: reorder is a modification — writers pass the stamp explicitly.
    // The lane applier re-applies server order with the row's existing ts, which keeps a pure
    // adoption content-identical to the server blob (DD5 echo suppression). A DB trigger cannot
    // distinguish those two intents, hence explicit stamping.
    @Query("UPDATE filters SET f_order = $NO_ORDER, ts = :ts")
    suspend fun resetOrders(ts: Long)

    @Query("UPDATE filters SET f_order = :order, ts = :ts WHERE _id = :id")
    suspend fun setOrder(id: Long, order: Int, ts: Long)
}