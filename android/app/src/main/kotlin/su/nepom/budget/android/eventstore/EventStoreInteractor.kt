package su.nepom.budget.android.eventstore

import androidx.compose.runtime.mutableStateListOf
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import su.nepom.budget.Global
import su.nepom.budget.android.settings.MainSettingsDto
import su.nepom.budget.android.settings.MainSettingsRepository
import su.nepom.budget.android.util.set
import su.nepom.budget.db.Db
import su.nepom.budget.db.Db.SubscribeKind
import su.nepom.budget.db.model.AccountRest
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.event.Event
import su.nepom.budget.events.EventStoreReader
import su.nepom.budget.events.EventStoreWriter
import su.nepom.budget.events.synchronizer.ConflictResolver
import su.nepom.budget.events.synchronizer.EventSynchronizer
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place
import su.nepom.budget.utils.SecondsClock
import java.util.TreeMap
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class EventStoreInteractor(
  db: Db,
  settingsRepository: MainSettingsRepository,
  coroutineScope: CoroutineScope,
) {
  private companion object {
    val logger = KotlinLogging.logger {}
  }

  private val session =
    db.createSession("eventStore", blockingMode = false, createEvents = false, autoCommit = true)

  private val mutex = Mutex()

  @Volatile
  private var worker: Worker? = null

  val syncState: StateFlow<Boolean> field = MutableStateFlow(false)

  val unsavedEventsCount: StateFlow<Int> field = MutableStateFlow(0)

  val notifications: SharedFlow<EventStoreNotification>
    field = MutableSharedFlow(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

  val placesInfo: StateFlow<List<EventStorePlaceInfo>> field = MutableStateFlow(emptyList())

  init {
    settingsRepository.settings
      .mapNotNull { it?.takeIf { it.isValid } }
      .onEach {
        worker?.stop()
        worker = Worker(it)
      }.flowOn(Dispatchers.IO)
      .launchIn(coroutineScope)
  }

  fun syncNow() {

    mutableStateListOf(1)
    worker?.run {
      syncEvents("manual")
      saveNow()
    }
  }

  private inner class Worker(private val settings: MainSettingsDto) {
    private val writer = EventStoreWriter(rootPath = settings.eventsFolder, source = settings.place)

    private val allEventsReader = EventStoreReader(settings.eventsFolder, Place.NULL)

    private val scope = CoroutineScope(Dispatchers.IO)

    @Volatile
    private var syncJob: Job? = null

    @Volatile
    private var syncIfNoNewEvents: Job? = null

    @Volatile
    private var syncOnTimeout: Job? = null

    private var lastLocalEvent: Int = readLastLocalEventFromDisk()

    private val dbSubscription = session.db.subscribe(SubscribeKind.ALL, ::onNewEvents)

    init {
      syncEvents("startup or settings changed")
      scope.launch { saveEvents("startup or settings changed") }
      scope.launch {
        while (true) {
          recomputeStoreInfo()
          delay(30.seconds)
        }
      }
    }

    private suspend fun recomputeStoreInfo() {
      withContext(Dispatchers.IO) {
        logger.debug { "recomputeStoreInfo start" }
        val onDisk: Map<Place, Int> = allEventsReader.getMaxEventsNo()
        val inDb: Map<Place, Int> = session.coroDbOp { eventDao.getLastEventCoords() }
        val result = TreeMap<Place, EventStorePlaceInfo>(Comparator.comparing { it.code })
        onDisk.forEach { (place, count) ->
          result[place] = EventStorePlaceInfo(place, onDisk = count, inDb = inDb[place] ?: 0)
        }
        inDb.forEach { (place, count) ->
          result.computeIfAbsent(place) { EventStorePlaceInfo(place, onDisk = 0, inDb = count) }
        }
        placesInfo.value = result.values.toList()
        logger.debug { "recomputeStoreInfo complete" }
      }
    }

    fun readLastLocalEventFromDisk(): Int =
      EventStoreReader(settings.eventsFolder, Place.NULL)
        .getMaxEventNoForSource(settings.place) ?: 0

    fun stop() {
      logger.info { "Stop" }
      scope.cancel()
      dbSubscription.unsubscribe()
    }

    fun syncEvents(reason: String) {
      if (syncJob?.isActive == true) {
        logger.info { "Sync in progress, ignore request: $reason" }
        return
      }
      syncJob = scope.launch {
        val db = session.db
        syncState.value = true
        try {
          mutex.withLock {
            logger.info { "Synchronizing events because $reason" }
            val reader = EventStoreReader(settings.eventsFolder, settings.place)
            val resolver = StopOnConflictResolver()
            val result = EventSynchronizer(reader, db, resolver).synchronize()
            val notification = when {
              resolver.wasConflict -> EventStoreNotification.Error("Конфликт, решите его на десктопе")
              result.error != null -> EventStoreNotification.Error(result.error!!)
              else -> EventStoreNotification.SyncOk(SecondsClock.now(), result.imported)
            }
            notification.let { notifications.tryEmit(it) }
            logger.info {
              "Sync done:${if (resolver.wasConflict) " WAS CONFLICT" else ""} " +
                  "imported ${result.imported}, error ${result.error}, " +
                  "reading errors ${result.readingErrors}"
            }
            recomputeStoreInfo()
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          logger.error(e) { "Error synchronizing events" }
          notifications.tryEmit(EventStoreNotification.Error(e.message ?: e.javaClass.simpleName))
        } finally {
          syncState.value = false
        }
      }
    }

    fun saveNow() {
      scope.launch { saveEvents("manual") }
    }

    private suspend fun saveEvents(reason: String) {
      try {
        mutex.withLock {
          logger.info { "Saving events because $reason" }
          syncIfNoNewEvents?.cancel()
          syncIfNoNewEvents = null
          syncOnTimeout?.cancel()
          syncOnTimeout = null
          val events = session.coroDbOp {
            eventDao.getEventsForSourceFrom(settings.place, lastLocalEvent + 1)
          }
          logger.info { "Got ${events.size} new events from $lastLocalEvent" }
          if (events.isEmpty()) {
            unsavedEventsCount.value = 0
            return@withLock
          }
          try {
            writer.writeEvents(events)
          } catch (e: Exception) {
            lastLocalEvent = readLastLocalEventFromDisk()
            unsavedEventsCount.value = events.last().coords.no - lastLocalEvent
            throw e
          }
          unsavedEventsCount.value = 0
          lastLocalEvent = events.last().coords.no
          placesInfo.set {
            map {
              if (it.place == Global.currentPlace) {
                it.copy(onDisk = lastLocalEvent, inDb = lastLocalEvent)
              } else it
            }
          }
          logger.info { "Write ${events.size} events, new lastLocalEvent = $lastLocalEvent" }
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        logger.error(e) { "Error saving events" }
      }
    }

    private fun onNewEvents(events: Collection<Event<*>>) {
      val localEventsToSave = events
        .filter { it.coords.source == settings.place && it.content !is AccountRest }
      if (localEventsToSave.isEmpty()) return
      placesInfo.set {
        map {
          if (it.place == Global.currentPlace) {
            it.copy(inDb = localEventsToSave.last().coords.no)
          } else it
        }
      }
      scope.launch {
        mutex.withLock {
          unsavedEventsCount.set { this + localEventsToSave.size }
          syncIfNoNewEvents?.cancel()
          syncIfNoNewEvents = scope.launch {
            delay(10.minutes)
            scope.launch { saveEvents("ifNoNewEvents") }
          }
          if (syncOnTimeout == null) {
            syncOnTimeout = scope.launch {
              delay(30.minutes)
              scope.launch { saveEvents("onTimeout") }
            }
          }
        }
      }
    }
  }

  private class StopOnConflictResolver : ConflictResolver {
    var wasConflict = false

    override suspend fun resolve(
      kind: ObjectKind,
      events: List<ActualEvent>
    ) = ConflictResolver.Result(ConflictResolver.Action.CANCEL, null)
      .also { wasConflict = true }
  }
}