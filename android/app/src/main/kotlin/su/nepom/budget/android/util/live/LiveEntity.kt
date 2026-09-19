package su.nepom.budget.android.util.live

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import su.nepom.budget.event.ActualVersionContent
import su.nepom.budget.model.ObjectWithId
import su.nepom.budget.model.Uuid

interface LiveEntity<C : ObjectWithId> {
  val uuid: Uuid
  val content: StateFlow<C>
}

class MutableLiveEntity<C : ObjectWithId>(initial: C) : LiveEntity<C> {
  override val uuid: Uuid = initial.uuid

  private val mutableContent = MutableStateFlow(initial)
  override val content: StateFlow<C> = mutableContent.asStateFlow()

  internal fun update(newContent: C) {
    require(newContent.uuid == uuid) { "Cannot change uuid" }
    mutableContent.value = newContent
  }
}
