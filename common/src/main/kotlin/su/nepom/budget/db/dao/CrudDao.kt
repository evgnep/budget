package su.nepom.budget.db.dao

import su.nepom.budget.db.Session
import su.nepom.budget.event.AiOrigin
import su.nepom.budget.model.Uuid

interface CrudDao<T> {
    fun getAll(): List<T>

    fun getById(id: Uuid): T?

    fun count(): Int

    /**
     * @param ai is stored in the event of the change, if the session creates events
     */
    fun save(entity: T, ai: AiOrigin? = null): T

    val session: Session
}