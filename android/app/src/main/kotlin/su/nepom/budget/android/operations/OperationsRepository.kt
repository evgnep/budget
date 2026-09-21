package su.nepom.budget.android.operations

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItemAndTransaction

private const val PAGE_SIZE = 50

class OperationsPagingSource(
  private val session: Session,
  private val filter: TransactionDao.Filter,
) : PagingSource<Int, TransactionContentItemAndTransaction>() {

  override suspend fun load(params: LoadParams<Int>): LoadResult<Int, TransactionContentItemAndTransaction> {
    val offset = params.key ?: 0
    return try {
      val items = session.coroDbOp {
        transactionDao.getItemsByQuery(TransactionDao.Query(filter, offset, params.loadSize))
      }
      LoadResult.Page(
        data = items,
        prevKey = if (offset == 0) null else (offset - params.loadSize).coerceAtLeast(0),
        nextKey = if (items.size < params.loadSize) null else offset + items.size,
      )
    } catch (e: Exception) {
      LoadResult.Error(e)
    }
  }

  override fun getRefreshKey(state: PagingState<Int, TransactionContentItemAndTransaction>): Int? = null
}

// A plain, stateless data source (like AccountRepository/CurrencyRepository) - the current filter is
// UI-selection state, not data, so it is owned by OperationsViewModel, not here. Each call to
// pagingFlow() builds its own Pager and DB subscription, torn down (unsubscribe) when that
// particular flow's collector stops - e.g. when the ViewModel switches to a new filter.
class OperationsRepository(private val session: Session) {

  fun pagingFlow(filter: TransactionDao.Filter): Flow<PagingData<TransactionContentItemAndTransaction>> {
    val sourceFactory = InvalidatingPagingSourceFactory { OperationsPagingSource(session, filter) }
    var subscription: Db.Subscription? = null
    return Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false), pagingSourceFactory = sourceFactory)
      .flow
      .onStart {
        subscription = session.db.subscribe(setOf(Db.SubscribeKind.TRANSACTION)) {
          sourceFactory.invalidate()
        }
      }
      .onCompletion { subscription?.unsubscribe() }
  }
}
