package su.nepom.budget.db.android.impl

import android.database.Cursor
import su.nepom.budget.db.android.room.BudgetRoomDb

internal inline fun <T> BudgetRoomDb.rows(sql: String, args: Array<Any?> = emptyArray(), map: (Cursor) -> T): List<T> {
    val out = ArrayList<T>()
    query(sql, args).use { c ->
        while (c.moveToNext()) out.add(map(c))
    }
    return out
}

internal fun inClause(count: Int): String = (0 until count).joinToString(",") { "?" }
