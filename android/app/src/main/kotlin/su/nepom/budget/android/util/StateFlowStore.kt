package su.nepom.budget.android.util

import android.annotation.SuppressLint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import su.nepom.budget.model.Id
import su.nepom.budget.model.ObjectWithId
import su.nepom.budget.model.Uuid

// Read-only view: changing an entity is only possible through the DB, not through this list.
interface StateFlowStore<C : ObjectWithId> {
  val list: StateFlow<List<StateFlow<C>>>

  val map: StateFlow<Map<Uuid, StateFlow<C>>>

  @NonComposable
  operator fun get(index: Int): C = list.value[index].value

  @NonComposable
  operator fun get(uuid: Uuid): C? = map.value[uuid]?.value

  @NonComposable
  operator fun get(obj: ObjectWithId): C? = get(obj.uuid)

  @NonComposable
  operator fun get(id: Id): C? = get(id.uuid)

  /**
   * Подписка на список целиком и все имеющиеся элементы
   */
  val listContent: List<C> @Composable get() =
    list.collectAsStateWithLifecycle().value.map { it.collectAsStateWithLifecycle().value }

  /**
   * Производное состояние от списка целиком и выбранных элементов (filterList + filterElement),
   * выбранные элементы преобразованы через block
   */
  @SuppressLint("StateFlowValueCalledInComposition")
  @Composable
  fun <R> listDerivedState(
    filterList: List<StateFlow<C>>.() -> List<StateFlow<C>> = { this },
    filterElement: (C.() -> Boolean)? = null,
    block: List<C>.() -> R
  ): State<R> {
    val listFlows = list.collectAsStateWithLifecycle().value.filterList().let {
      if (filterElement == null) it
      else it.filter { e -> e.value.filterElement() }
    }
    val listStates = listFlows.map { it.collectAsStateWithLifecycle() }
    return remember(listStates) {
      derivedStateOf {
        listStates.map { it.value }
          .block()
      }
    }
  }

  @Composable
  fun listDerivedState(): State<List<C>> = listDerivedState { this }

  /**
   * Подписка на список целиком и все имеющиеся элементы, получсем словарик
   */
  val mapContent: Map<Uuid, C> @Composable get() =
    map.collectAsStateWithLifecycle().value
      .mapValues { it.value.collectAsStateWithLifecycle().value }

  /**
   * Производное состояние от списка целиком и выбранных элементов (filterMap + filterElement),
   * выбранные элементы преобразованы через block
   */
  @SuppressLint("StateFlowValueCalledInComposition")
  @Composable
  fun <R> mapDerivedState(
    filterMap: Map<Uuid, StateFlow<C>>.() -> Map<Uuid, StateFlow<C>> = { this },
    filterElement: (C.() -> Boolean)? = null,
    block: Map<Uuid, C>.() -> R
  ): State<R> {
    val mapFlows = map.collectAsStateWithLifecycle().value.filterMap()
    val mapStates = mutableMapOf<Uuid, State<C>>()
    mapFlows.forEach { (uuid, flow) ->
      if (filterElement == null || flow.value.filterElement())
        mapStates[uuid] = flow.collectAsStateWithLifecycle()
    }
    return remember(mapStates) {
      derivedStateOf {
        mapStates.mapValues { (_, v) -> v.value }
          .block()
      }
    }
  }
}

// Loads the initial entities, then keeps them live via Db.subscribe. New/updated content is
// routed by processEvents: it should call target.add(...) for a new entity or target.update(...)
// for an existing one, found with target[uuid].
class MutableStateFlowStore<C : ObjectWithId>(
  val name: String,
  session: Session,
  scope: CoroutineScope,
  subscribeKinds: Set<Db.SubscribeKind>,
  initialLoader: suspend Session.() -> List<C>,
  private val processEvents: suspend (Collection<Event<*>>, MutableStateFlowStore<C>) -> Unit,
) : StateFlowStore<C> {

  private companion object {
    val logger = KotlinLogging.logger {  }
  }

  private val _list = MutableStateFlow<List<MutableStateFlow<C>>>(emptyList())
  override val list: StateFlow<List<StateFlow<C>>> = _list.asStateFlow()

  private val _map = MutableStateFlow<Map<Uuid, MutableStateFlow<C>>>(emptyMap())
  override val map: StateFlow<Map<Uuid, StateFlow<C>>> = _map.asStateFlow()

  init {
    scope.launch {
      val initial = session.coroDbOp(initialLoader).map { MutableStateFlow(it) }
      _map.value = initial.associateBy { it.value.uuid }
      _list.value = initial
      // Subscribed only after the initial load completes, so events racing with the load can't
      // be wiped out by the initial mutableItems.value assignment above.
      session.db.subscribe(subscribeKinds) { events ->
        scope.launch { processEvents(events, this@MutableStateFlowStore) }
      }
      logger.info { "$name: Load complete: ${initial.size}" }
    }
  }

  // Uses update {} (a CAS loop), not value +=, because add() can be called concurrently from
  // different threads - e.g. from the Db.subscribe callback thread and from another coroutine
  // that recomputes entries derived from a different live source (see AccountRepository).
  fun add(content: C) {
    val flow = MutableStateFlow(content)
    _map.update { it + (content.uuid to flow) }
    _list.update { it + flow }
  }

  // uuid is passed explicitly (not taken from newContent) so a caller that mixed up entries can't
  // silently overwrite the wrong one - it must name the entry it means to update.
  fun update(uuid: Uuid, newContent: C) {
    require(newContent.uuid == uuid) { "Cannot change uuid" }
    requireNotNull(_map.value[uuid]) { "Element $newContent is missing" }.value = newContent
  }

  fun addOrUpdate(uuid: Uuid, content: C) {
    if (uuid in _map.value) update(uuid, content) else add(content)
  }
}
