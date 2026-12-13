package su.nepom.budget.desktop.util.db

import javafx.application.Platform
import javafx.beans.InvalidationListener
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.value.ObservableValue
import javafx.collections.ModifiableObservableListBase
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.event.Event
import su.nepom.budget.model.Uuid

// extends the public ModifiableObservableListBase, not com.sun.javafx.collections.ObservableListWrapper -
// that internal class is not exported by javafx.base when javafx runs as a real module (gradle
// :desktop:run, jpackage image), so extending it throws IllegalAccessError there
class ObservableEntitiesList<T : ObservableEntity<*>>(
    private val session: ReadOnlyObjectProperty<Session?>,
    private val initialEntitiesGetter: (Session) -> Collection<T>,
    private val processEvents: (Collection<Event<*>>, ObservableEntitiesList<T>) -> Unit,
    private val subscribeKinds: Set<Db.SubscribeKind>,
) : ModifiableObservableListBase<T>() {

  private val backing = mutableListOf<T>()
  private val elementListeners = mutableMapOf<T, InvalidationListener>()

  val observableEntitiesByKey: Map<Uuid, T>
    field: MutableMap<Uuid, T> = mutableMapOf()

  private var innerOperationCounter = 0
  private val weakListeners = WeakListeners()

  init {
    weakListeners.addListenerAndCallNow(session) { _, _, session ->
      doInnerOperation {
        if (session != null) {
          val initialEntities = initialEntitiesGetter(session)
          setAll(initialEntities)
          weakListeners.subscribe(session.db, subscribeKinds) { events ->
            Platform.runLater { processEvents(events) }
          }
        } else {
          clear()
        }
      }
    }
  }

  private fun doInnerOperation(block: () -> Unit) {
    innerOperationCounter += 1
    try {
      block()
    } finally {
      innerOperationCounter -= 1
    }
  }

  operator fun get(uuid: Uuid): T? = observableEntitiesByKey[uuid]

  override fun get(index: Int): T = backing[index]

  override val size: Int
    get() = backing.size

  override fun doAdd(index: Int, element: T) {
    if (innerOperationCounter == 0) throw UnsupportedOperationException()
    observableEntitiesByKey[element.uuid] = element
    backing.add(index, element)
    attachListener(element)
  }

  override fun doSet(index: Int, element: T): T {
    throw UnsupportedOperationException()
  }

  override fun doRemove(index: Int): T {
    if (innerOperationCounter == 0) throw UnsupportedOperationException()
    val element = backing.removeAt(index)
    observableEntitiesByKey.remove(element.uuid)
    detachListener(element)
    return element
  }

  // re-report a change on the entity's own properties as a list "update", so bound UI
  // (e.g. TableView cells) refreshes without the entity being re-added
  private fun attachListener(element: T) {
    val listener = InvalidationListener { observable ->
      // a binding reports invalidation only when it is valid, so read it to get the next change too
      (observable as? ObservableValue<*>)?.value
      val idx = backing.indexOf(element)
      if (idx >= 0) {
        beginChange()
        nextUpdate(idx)
        endChange()
      }
    }
    elementListeners[element] = listener
    element.properties().forEach {
      it.addListener(listener)
      (it as? ObservableValue<*>)?.value
    }
  }

  private fun detachListener(element: T) {
    val listener = elementListeners.remove(element) ?: return
    element.properties().forEach { it.removeListener(listener) }
  }

  private fun processEvents(events: Collection<Event<*>>) = doInnerOperation {
    try {
      beginChange()
      processEvents(events, this)
    } finally {
      endChange()
    }
  }
}
