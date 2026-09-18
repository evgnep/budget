package su.nepom.budget.db.android.dao

import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.mapping.toContent
import su.nepom.budget.db.android.mapping.toSimpleObjectRow
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.event.ActualVersionContent
import su.nepom.budget.event.EventType
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid

internal class AndroidSimpleObjectDao<T : ActualVersionContent>(
    override val session: AndroidSession,
    private val kind: ObjectKind,
) : SimpleObjectDao<T> {
    private val dao get() = session.room.simpleObjects()
    private val cache get() = session.db.simpleObjectCache

    @Suppress("UNCHECKED_CAST")
    override fun getAll(withHidden: Boolean): List<T> = session.doReadOp {
        if (!withHidden) cache.getVisible(kind) as List<T>
        else dao.getAllOfKind(kind.name).map { it.toContent() as T }
    }

    @Suppress("UNCHECKED_CAST")
    override fun getById(id: Uuid): T? = session.doReadOp {
        (cache.get(kind, id) ?: findInDb(id)) as T?
    }

    override fun count(): Int = session.doReadOp { dao.countOfKind(kind.name) }

    override fun save(entity: T): T = session.doWriteOp {
        require(entity.objectKind == kind) { "Expected kind $kind, but got ${entity.objectKind}" }
        kind.validator(entity, session)
        if (findInDb(entity.uuid) == null) {
            session.saveEvent(entity, EventType.NEW)
        } else {
            session.saveEvent(entity, EventType.UPDATE)
        }
        dao.upsert(entity.toSimpleObjectRow())
        cache.setInTransaction(kind, entity)
        entity
    }

    private fun findInDb(id: Uuid): ActualVersionContent? =
        dao.getById(kind.name, id.id)?.toContent()
}
