package su.nepom.budget.db.sqlite.impl

import io.github.oshai.kotlinlogging.KotlinLogging
import su.nepom.budget.db.Db
import su.nepom.budget.event.Event
import su.nepom.budget.model.Uuid

private val logger = KotlinLogging.logger { }

class EventsNotifier(
    private val listenersStorage: ListenersStorage
) {
    private val eventsInTransaction = mutableMapOf<Db.SubscribeKind, MutableMap<Uuid, Event<*>>>()
    
    fun addEvent(kind: Db.SubscribeKind, event: Event<*>) {
        eventsInTransaction.computeIfAbsent(kind) { mutableMapOf() }[event.content.uuid] = event
    }
    
    fun onTransactionStart() {
        eventsInTransaction.clear()
    }

    fun onTransactionCommit() {
        val eventsByKind = mutableMapOf<Db.SubscribeKind, Collection<Event<*>>>()
        val eventsByKinds = mutableMapOf<Set<Db.SubscribeKind>, Collection<Event<*>>>()
        listenersStorage.listeners.forEach { (kinds, listener) -> 
            val events = eventsByKinds.computeIfAbsent(kinds) {
                kinds.map { kind ->
                    eventsByKind.computeIfAbsent(kind) { eventsInTransaction[kind]?.values ?: emptyList() }
                }.smartFlatten()
            }
            // Data is already committed here, so a listener error must not look like a commit error
            try {
                listener(events)
            } catch (e: Exception) {
                logger.error(e) { "Error in db listener" }
            }
        }
    }
    
    private fun <T> List<Collection<T>>.smartFlatten(): Collection<T> = 
        when(size) {
            0 -> emptyList()
            1 -> first()
            else -> flatten()
        }

    fun onTransactionRollback() {
        eventsInTransaction.clear()
    }
}