package su.nepom.budget.events.synchronizer

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.events.EventStoreReader
import su.nepom.budget.events.EventsSequence
import su.nepom.budget.events.synchronizer.impl.AbortException
import su.nepom.budget.events.synchronizer.impl.ObjectsKindSynchronizer
import su.nepom.budget.events.synchronizer.storage.EventStorage
import su.nepom.budget.events.synchronizer.storage.InMemoryEventStorage
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place

private val logger = KotlinLogging.logger { }

// Simple objects go last, after the "real" kinds they may reference (e.g. subaccount -> account)
private val OBJECT_KINDS_IN_PROCESSED_ORDER =
  listOf(ObjectKind.CURRENCY, ObjectKind.ACCOUNT, ObjectKind.TRANSACTION) +
      ObjectKind.entries.filter { it.simpleObject }

class EventSynchronizer(
  private val reader: EventStoreReader,
  private val db: Db,
  private val conflictResolver: ConflictResolver,
  // called from the thread of the sync, not too often
  private val onProgress: (SyncProgress) -> Unit = {},
) {

  fun synchronize(): EventSynchronizeResult = runBlocking {
    synchronizeCoro()
  }

  suspend fun synchronizeCoro(): EventSynchronizeResult {
    val result = EventSynchronizeResult()
    // a new database gets the events of the current place too, see Db.localEventsLocked
    val firstImport = db.localEventsLocked
    val reader = if (firstImport) reader.withOurPlace() else reader

    db.createSession("EventSynchronizer", createEvents = false, blockingMode = true).coroUse {
      try {
        doIt(reader, result)
        coroDbOp { commit() }
        logger.info { "Synchronized ${result.imported} events" }
      } catch (_: AbortException) {
        coroDbOp { rollback() }
        logger.info { "Cancelled by user" }
        result.imported = 0
      } catch (e: Exception) {
        if (e is CancellationException) {
          currentCoroutineContext().ensureActive()
        }
        coroDbOp { rollback() }
        logger.error(e) { "Error while synchronizing events" }
        if (result.error == null) result.error = e.message
      }
      if (firstImport) {
        val inStore = coroDbOp { reader.getMaxEventNoForSource(Global.currentPlace) } ?: 0
        val inDb = coroDbOp { eventDao.getLastEventCoords()[Global.currentPlace] } ?: 0
        if (inDb >= inStore) {
          this@EventSynchronizer.db.localEventsLocked = false
          logger.info { "First import is done, local events are allowed" }
        } else {
          logger.warn { "First import is not done: $inDb of $inStore events of ${Global.currentPlace}" }
        }
      }
    }
    return result
  }

  private suspend fun Session.doIt(reader: EventStoreReader, result: EventSynchronizeResult) {
    val from = coroDbOp { eventDao.getLastEventCoords() }.mapValues { (_, v) -> v + 1 }
    val storage = createEventStorage(reader, from) ?: return
    onProgress(SyncProgress(0, null))
    result.readingErrors.addAll(storage.loadEvents(reader, from))
    val total = storage.eventsCount
    onProgress(SyncProgress(0, total))
    var reported = 0
    val step = (total / 200).coerceAtLeast(1)
    OBJECT_KINDS_IN_PROCESSED_ORDER.forEach { kind ->
      ObjectsKindSynchronizer(kind, storage, this, conflictResolver, result) {
        if (result.imported - reported >= step) {
          reported = result.imported
          onProgress(SyncProgress(reported, total))
        }
      }.synchronize()
    }
    onProgress(SyncProgress(result.imported, total))
  }

  private suspend fun Session.createEventStorage(reader: EventStoreReader, from: Map<Place, Int>): EventStorage? {
    val newEvents = coroDbOp { reader.getMaxEventsNo() }.filterKeys { it != reader.ourPlace }
    if (newEvents == from.filterKeys { it != reader.ourPlace }) return null
    // now only InMemory. In future may be Database, if too many events
    return InMemoryEventStorage()
  }

}

/** [total] is null while the files are read */
data class SyncProgress(val imported: Int, val total: Int?)

data class EventSynchronizeResult(
  var imported: Int = 0,
  val readingErrors: MutableList<EventsSequence.ReadingError> = mutableListOf(),
  var error: String? = null
)