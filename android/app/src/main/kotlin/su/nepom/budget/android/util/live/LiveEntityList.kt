package su.nepom.budget.android.util.live

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.event.Event
import su.nepom.budget.model.ObjectWithId
import su.nepom.budget.model.Uuid
import java.util.concurrent.ConcurrentHashMap

// Read-only view: changing an entity is only possible through the DB, not through this list.
interface LiveEntityList<C : ObjectWithId> {
  val items: StateFlow<List<LiveEntity<C>>>
  operator fun get(uuid: Uuid): LiveEntity<C>?
}

// Loads the initial entities, then keeps them live via Db.subscribe. New/updated content is
// routed by processEvents: it should call target.add(...) for a new entity or entity.update(...)
// (via a cast to the concrete LiveEntity type) for an existing one, found with target[uuid].
class MutableLiveEntityList<C : ObjectWithId>(
  val name: String,
  session: Session,
  scope: CoroutineScope,
  subscribeKinds: Set<Db.SubscribeKind>,
  initialLoader: suspend Session.() -> List<MutableLiveEntity<C>>,
  private val processEvents: suspend (Collection<Event<*>>, MutableLiveEntityList<C>) -> Unit,
) : LiveEntityList<C> {

  private companion object {
    val logger = KotlinLogging.logger {  }
  }

  private val mutableItems = MutableStateFlow<List<MutableLiveEntity<C>>>(emptyList())
  override val items: StateFlow<List<MutableLiveEntity<C>>> = mutableItems.asStateFlow()

  private val byUuid = ConcurrentHashMap<Uuid, MutableLiveEntity<C>>()

  init {
    scope.launch {
      val initial = session.coroDbOp(initialLoader)
      byUuid.putAll(initial.associateBy { it.uuid })
      mutableItems.value = initial
      // Subscribed only after the initial load completes, so events racing with the load can't
      // be wiped out by the initial mutableItems.value assignment above.
      session.db.subscribe(subscribeKinds) { events ->
        scope.launch { processEvents(events, this@MutableLiveEntityList) }
      }
      logger.info { "$name: Load complete: ${initial.size}" }
    }
  }

  override operator fun get(uuid: Uuid): MutableLiveEntity<C>? = byUuid[uuid]

  // Uses update {} (a CAS loop), not value +=, because add() can be called concurrently from
  // different threads - e.g. from the Db.subscribe callback thread and from another coroutine
  // that recomputes entries derived from a different live source (see AccountRepository).
  fun add(entity: MutableLiveEntity<C>) {
    byUuid[entity.uuid] = entity
    mutableItems.update { it + entity }
  }
}
