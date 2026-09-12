package su.nepom.budget.db.android.dao

import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.dao.CrudDao
import su.nepom.budget.event.ActualVersionContent
import su.nepom.budget.event.EventType
import su.nepom.budget.model.Uuid

internal abstract class AbstractAndroidCrudDao<C : ActualVersionContent>(
    protected val session: AndroidSession,
) : CrudDao<C> {

    protected abstract fun readAll(): List<C>
    protected abstract fun readById(id: Uuid): C?
    protected abstract fun readCount(): Int
    protected abstract fun write(entity: C)

    protected open fun validateNew(new: C) {}
    protected open fun validateUpdate(old: C, new: C) {}

    override fun getAll(): List<C> = session.doReadOp { readAll() }

    override fun getById(id: Uuid): C? = session.doReadOp { readById(id) }

    override fun count(): Int = session.doReadOp { readCount() }

    override fun save(entity: C): C = session.doWriteOp {
        val current = readById(entity.id.uuid)
        if (current == null) {
            validateNew(entity)
            session.saveEvent(entity, EventType.NEW)
            write(entity)
        } else {
            validateUpdate(current, entity)
            session.saveEvent(entity, EventType.UPDATE)
            write(entity)
        }
        entity
    }
}
