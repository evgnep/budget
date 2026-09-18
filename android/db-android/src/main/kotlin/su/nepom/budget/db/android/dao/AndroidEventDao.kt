package su.nepom.budget.db.android.dao

import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.impl.rows
import su.nepom.budget.db.android.mapping.toEvent
import su.nepom.budget.db.android.mapping.toMillis
import su.nepom.budget.db.android.mapping.toRow
import su.nepom.budget.db.android.room.EventRow
import su.nepom.budget.db.dao.EventDao
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place
import su.nepom.budget.model.Uuid

internal class AndroidEventDao(private val session: AndroidSession) : EventDao {
    private val dao get() = session.room.events()
    private val room get() = session.room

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

    override fun getByQuery(query: EventDao.Query): List<ActualEvent> = session.doReadOp {
        val order = if (query.sortByDateAsc) "ASC" else "DESC"
        val (where, args) = buildWhere(query.filter)
        room.rows(
            "SELECT * FROM event $where ORDER BY created $order, id $order LIMIT ? OFFSET ?",
            (args.toList() + listOf(query.limit, query.offset)).toTypedArray(),
        ) { it.toEventRow() }.map { it.toEvent() }
    }

    override fun countByFilter(filter: EventDao.Filter): Int = session.doReadOp {
        val (where, args) = buildWhere(filter)
        room.rows("SELECT count(*) FROM event $where", args) { it.getInt(0) }.first()
    }

    private fun buildWhere(filter: EventDao.Filter): Pair<String, Array<Any?>> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any?>()
        filter.place?.let { clauses.add("source = ?"); args.add(it.code) }
        filter.no?.let { clauses.add("no >= ? AND no <= ?"); args.add(it.start); args.add(it.endInclusive) }
        filter.created?.let {
            clauses.add("created >= ? AND created <= ?")
            args.add(it.start.toMillis())
            args.add(it.endInclusive.toMillis())
        }
        filter.creator?.let { clauses.add("creator = ?"); args.add(it) }
        filter.objectKind?.let { clauses.add("object_kind = ?"); args.add(it.name) }
        filter.objectUuid?.let { clauses.add("object_uuid = ?"); args.add(it.id) }
        // type isn't a column, so match it inside the serialized json
        filter.type?.let { clauses.add("serialized LIKE ?"); args.add("%\"type\":\"${it.name}\"%") }
        filter.contentPart?.let { clauses.add("serialized LIKE ?"); args.add("%$it%") }
        val where = if (clauses.isEmpty()) "" else "WHERE " + clauses.joinToString(" AND ")
        return where to args.toTypedArray()
    }

    private fun android.database.Cursor.toEventRow() = EventRow(
        id = getLong(getColumnIndexOrThrow("id")),
        source = getString(getColumnIndexOrThrow("source")),
        no = getColumnIndexOrThrow("no").let { if (isNull(it)) null else getInt(it) },
        created = getLong(getColumnIndexOrThrow("created")),
        creator = getString(getColumnIndexOrThrow("creator")),
        objectUuid = getString(getColumnIndexOrThrow("object_uuid")),
        objectKind = getString(getColumnIndexOrThrow("object_kind")),
        serialized = getString(getColumnIndexOrThrow("serialized")),
    )
}
