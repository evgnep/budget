package su.nepom.budget.android.operations

import androidx.compose.foundation.lazy.LazyListState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.TransactionContextItemAndTransaction

// Owns the current filter (UI-selection state) and re-subscribes OperationsRepository.pagingFlow to
// it via flatMapLatest; cachedIn(viewModelScope) keeps loaded pages alive across recompositions but
// still drops them when this screen's ViewModel is cleared.
@OptIn(ExperimentalCoroutinesApi::class)
class OperationsViewModel(operationsRepository: OperationsRepository) : ViewModel() {

  private val filter = MutableStateFlow(TransactionDao.Filter())

  val listState = LazyListState()

  val pagingFlow: Flow<PagingData<TransactionContextItemAndTransaction>> = filter
    .flatMapLatest { operationsRepository.pagingFlow(it) }
    .cachedIn(viewModelScope)

  fun setFilter(newFilter: TransactionDao.Filter) {
    filter.value = newFilter
  }
}
