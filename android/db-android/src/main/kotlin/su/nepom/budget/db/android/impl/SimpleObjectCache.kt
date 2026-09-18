package su.nepom.budget.db.android.impl

import su.nepom.budget.db.android.mapping.toContent
import su.nepom.budget.db.android.room.BudgetRoomDb
import su.nepom.budget.event.ActualVersionContent
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid
import java.util.concurrent.ConcurrentHashMap

/**
 * Caches only visible (!isHidden) simple objects, one map per kind, loaded lazily on first access.
 * Uncommitted changes of the current write transaction live in a separate overlay.
 */
internal class SimpleObjectCache(private val room: BudgetRoomDb) {
    private val visibleByKind = ConcurrentHashMap<ObjectKind, ConcurrentHashMap<Uuid, ActualVersionContent>>()
    private val overlay = ConcurrentHashMap<ObjectKind, MutableMap<Uuid, ActualVersionContent>>()

    private fun visible(kind: ObjectKind) = visibleByKind.computeIfAbsent(kind) { loadVisible(it) }

    private fun loadVisible(kind: ObjectKind): ConcurrentHashMap<Uuid, ActualVersionContent> {
        val loaded = ConcurrentHashMap<Uuid, ActualVersionContent>()
        room.simpleObjects().getVisibleOfKind(kind.name).forEach { loaded[Uuid(it.uuid)] = it.toContent() }
        return loaded
    }

    fun getVisible(kind: ObjectKind): List<ActualVersionContent> {
        val changes = overlay[kind] ?: return visible(kind).values.toList()
        val merged = HashMap(visible(kind))
        changes.forEach { (id, content) -> if (content.isHidden) merged.remove(id) else merged[id] = content }
        return merged.values.toList()
    }

    fun get(kind: ObjectKind, id: Uuid): ActualVersionContent? = overlay[kind]?.get(id) ?: visible(kind)[id]

    fun setInTransaction(kind: ObjectKind, content: ActualVersionContent) {
        overlay.computeIfAbsent(kind) { ConcurrentHashMap() }[content.uuid] = content
    }

    fun onTransactionStart() = overlay.clear()

    fun onTransactionRollback() = overlay.clear()

    fun onTransactionCommit() {
        overlay.forEach { (kind, changes) ->
            val base = visibleByKind[kind] ?: return@forEach
            changes.forEach { (id, content) -> if (content.isHidden) base.remove(id) else base[id] = content }
        }
        overlay.clear()
    }
}
