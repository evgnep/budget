package su.nepom.budget.db.android.dao

import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.mapping.toEvent
import su.nepom.budget.db.android.mapping.toRow
import su.nepom.budget.db.dao.EventDao
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place
import su.nepom.budget.model.Uuid

internal class AndroidEventDao(private val session: AndroidSession) : EventDao {
    private val dao get() = session.room.events()

    override fun save(event: ActualEvent) = session.doWriteOp(dontCommit = true) {
        if (event.coords.source == Global.currentPlace) {
            require(event.coords.no == 0) { "Coords.no must be zero for local event" }
        }
        dao.insert(event.toRow())
        session.db.eventsNotifier.addEvent(Db.SubscribeKind.from(event.content.objectKind), event)
    }

    override fun getLastEventCoords(): Map<Place, Int> = session.db.eventProcessor.lastEventCoords

    override fun getLastEventForObject(uuid: Uuid, kind: ObjectKind): ActualEvent? = session.doReadOp {
        dao.lastForObject(uuid.id, kind.name)?.toEvent()
    }

    override fun getEventsForObject(uuid: Uuid, kind: ObjectKind): List<ActualEvent> = session.doReadOp {
        dao.forObject(uuid.id, kind.name).map { it.toEvent() }
    }

    override fun getEventsForSourceFrom(source: Place, from: Int): List<ActualEvent> = session.doReadOp {
        val lastNo = getLastEventCoords()[source] ?: 0
        if (from > lastNo) emptyList()
        else dao.forSourceRange(source.code, from, lastNo).map { it.toEvent() }
    }
}
