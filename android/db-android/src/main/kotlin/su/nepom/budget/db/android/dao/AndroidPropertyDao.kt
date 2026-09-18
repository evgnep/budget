package su.nepom.budget.db.android.dao

import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.room.PropertyRow
import su.nepom.budget.db.dao.PropertyDao

internal class AndroidPropertyDao(private val session: AndroidSession) : PropertyDao {
    private val dao get() = session.room.properties()

    override fun get(key: String): String? = session.doReadOp { dao.get(key) }

    override fun save(key: String, value: String) = session.doWriteOp {
        dao.upsert(PropertyRow(key, value))
    }

    override fun delete(key: String) = session.doWriteOp {
        dao.delete(key)
    }
}
