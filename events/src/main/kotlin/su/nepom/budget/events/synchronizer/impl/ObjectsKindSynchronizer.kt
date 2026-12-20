package su.nepom.budget.events.synchronizer.impl

import su.nepom.budget.Global
import su.nepom.budget.db.Session
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.event.ActualVersionContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.Event
import su.nepom.budget.event.EventType
import su.nepom.budget.events.synchronizer.ConflictResolver
import su.nepom.budget.events.synchronizer.EventSynchronizeResult
import su.nepom.budget.events.synchronizer.storage.EventStorage
import su.nepom.budget.model.EventCoords
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.isAncestorOf
import su.nepom.budget.utils.SecondsClock

internal class ObjectsKindSynchronizer(
    private val objectKind: ObjectKind,
    private val storage: EventStorage,
    private val session: Session,
    private val conflictResolver: ConflictResolver,
    private val result: EventSynchronizeResult,
    private val onObjectDone: () -> Unit = {},
) {
    suspend fun synchronize() {
        storage.eventsForObjectByKind(objectKind).collect { (uuid, events) ->
            ObjectProcessor(uuid, events).synchronize()
        }
    }

    private inner class ObjectProcessor(private val uuid: Uuid, private val events: List<ActualEvent>) {
        suspend fun synchronize() {
            require(events.isNotEmpty()) { "Events must not be empty" }
            val ourDbLastEvent = session.coroDbOp { eventDao.getLastEventForObject(uuid, objectKind) }
            val heads = findHeads(if (ourDbLastEvent == null) events else (events + ourDbLastEvent))
            val mergedHead = heads.singleOrNull() ?: resolveConflict(heads)
            session.coroDbOp {
                checkCurrencyCodeIsFree(mergedHead.content)
                events.forEach { eventDao.save(it) }
                if (heads.size > 1) eventDao.save(mergedHead)
                save(mergedHead.content)
            }
            result.imported += events.size
            onObjectDone()
        }

        // the database checks it too, but its error says nothing to the user
        private fun Session.checkCurrencyCodeIsFree(content: ActualVersionContent) {
            if (content !is CurrencyContent) return
            val other = currencyDao.getAll()
                .firstOrNull { it.officialCode == content.officialCode && it.id.uuid != content.id.uuid }
                ?: return
            error(
                "Валюта с кодом ${content.officialCode} уже есть (\"${other.name}\"). Измените код у одной " +
                        "из этих валют и повторите синхронизацию. Если код уже изменён на другом компьютере, " +
                        "сначала сохраните там события."
            )
        }

        private suspend fun resolveConflict(heads: List<ActualEvent>): ActualEvent {
            if (objectKind.autoResolve) {
                // any variant is fine here, so just keep the freshest one - no need to ask the user
                return createResolveConflictEvent(heads, heads.maxBy { it.created }.content)
            }
            // nothing to choose from, the user would see the same version several times
            if (heads.map { it.content }.distinct().size == 1) {
                return createResolveConflictEvent(heads, heads.first().content)
            }
            val result = conflictResolver.resolve(objectKind, heads)
            return when (result.action) {
                ConflictResolver.Action.RESOLVE -> {
                    requireNotNull(result.content) { "Content must not be null" }
                    createResolveConflictEvent(heads, result.content)
                }
                ConflictResolver.Action.CANCEL -> throw AbortException()
            }
        }

        private fun createResolveConflictEvent(
            heads: List<ActualEvent>,
            newContent: ActualVersionContent
        ): ActualEvent {
            val basedOn = heads.mapNotNull { if (it.coords.source == Global.currentPlace) null else it.coords }
            val conflictResolve = heads.map { it.coords }
            return Event(
                EventCoords(Global.currentPlace, 0),
                SecondsClock.now(),
                Global.currentUser,
                EventType.UPDATE,
                basedOn,
                newContent,
                conflictResolve = conflictResolve
            )
        }

        private fun findHeads(events: List<ActualEvent>): List<ActualEvent> {
            if (events.size == 1) return events
            val potentialHeads = events.groupingBy { it.coords.source }.reduce { _, acc, event ->
                if (acc.coords.no < event.coords.no) event else acc
            }.values
            if (potentialHeads.size == 1) return listOf(potentialHeads.single())
            val heads = mutableListOf<ActualEvent>()
            potentialHeads.forEach { candidate ->
                val isAncestor = potentialHeads.any { event ->
                    event != candidate && event.basedOn.any { candidate.coords isAncestorOf it }
                }
                if (!isAncestor) heads.add(candidate)
            }
            require(heads.isNotEmpty()) { "No heads found" }
            return heads
        }
    }
}