package su.nepom.budget.android.main

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import su.nepom.budget.android.eventstore.EventStoreInteractor
import su.nepom.budget.android.eventstore.formatNotification

data class NotificationEntry(val id: Long, val text: String)

class MainViewModel(eventStoreInteractor: EventStoreInteractor) : ViewModel() {
  val entries = mutableStateListOf<NotificationEntry>()
  val nextId = mutableLongStateOf(0L)

  init {
    eventStoreInteractor.notifications
      .onEach { notification ->
        entries.add(NotificationEntry(nextId.longValue++, formatNotification(notification)))
      }.launchIn(viewModelScope)
  }
}