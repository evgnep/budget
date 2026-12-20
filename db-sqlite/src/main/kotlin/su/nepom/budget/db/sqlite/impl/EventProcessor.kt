package su.nepom.budget.db.sqlite.impl

import org.ktorm.database.Database
import org.ktorm.dsl.and
import org.ktorm.dsl.asc
import org.ktorm.dsl.eq
import org.ktorm.dsl.isNull
import org.ktorm.dsl.max
import org.ktorm.entity.aggregateColumns
import org.ktorm.entity.eachMaxBy
import org.ktorm.entity.filter
import org.ktorm.entity.groupingBy
import org.ktorm.entity.sortedBy
import org.ktorm.entity.toList
import su.nepom.budget.Global
import su.nepom.budget.db.sqlite.mapping.events
import su.nepom.budget.db.sqlite.utils.DatabaseHolder
import su.nepom.budget.model.Place


internal class EventProcessor(
    private val database: Database
): DatabaseHolder {
    private var lastEventCoordsHolder = mapOf<Place, Int>()

    init {
        updateLastEventCoords()
    }

    val lastEventCoords get() = lastEventCoordsHolder

    fun onTransactionFinished() {
        calculateLocalNos()
        updateLastEventCoords()
    }

    override fun getDb() = database

    private fun calculateLocalNos() {
        database.useTransaction {
            val toUpdate = events
                .filter { (it.source eq Global.currentPlace.code) and it.no.isNull() }
                .sortedBy { it.id.asc() }
                .toList()
            if (toUpdate.isEmpty()) return@useTransaction
            // not from lastEventCoordsHolder: the first import may bring events of the current place in this transaction
            var lastNo = events
                .filter { it.source eq Global.currentPlace.code }
                .aggregateColumns { max(it.no) } ?: 0
            for (event in toUpdate) {
                event.no = ++lastNo
                event.flushChanges()
            }
        }
    }

    private fun updateLastEventCoords() {
        val lastEventCoords = mutableMapOf<Place, Int>()
        events.groupingBy { it.source }.eachMaxBy { it.no }.forEach { (place, eventNo) ->
            if (place != null && eventNo != null) lastEventCoords[Place(place)] = eventNo
        }
        this.lastEventCoordsHolder = lastEventCoords
    }
}