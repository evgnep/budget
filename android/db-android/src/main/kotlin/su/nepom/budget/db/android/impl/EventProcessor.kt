package su.nepom.budget.db.android.impl

import su.nepom.budget.Global
import su.nepom.budget.db.android.room.BudgetRoomDb
import su.nepom.budget.model.Place

/**
 * Assigns local sequence numbers (event.no) to current-place events after each commit, and keeps a
 * cached map of the last known event number per place.
 */
internal class EventProcessor(private val room: BudgetRoomDb) {
    private var lastEventCoordsHolder: Map<Place, Int> = emptyMap()

    init {
        updateLastEventCoords()
    }

    val lastEventCoords: Map<Place, Int> get() = lastEventCoordsHolder

    fun onTransactionFinished() {
        calculateLocalNos()
        updateLastEventCoords()
    }

    private fun calculateLocalNos() {
        var lastNo = lastEventCoordsHolder[Global.currentPlace] ?: 0
        val toUpdate = room.events().localWithoutNo(Global.currentPlace.code)
        if (toUpdate.isEmpty()) return
        room.runInTransaction {
            for (row in toUpdate) {
                room.events().update(row.copy(no = ++lastNo))
            }
        }
    }

    private fun updateLastEventCoords() {
        val map = mutableMapOf<Place, Int>()
        room.events().lastCoords().forEach { if (it.maxNo != null) map[Place(it.source)] = it.maxNo }
        lastEventCoordsHolder = map
    }
}
