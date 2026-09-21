package su.nepom.budget.android.operations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.LocalDate
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.android.account.AccountRepository
import su.nepom.budget.android.util.bindAsMutableStateWithLifecycle
import su.nepom.budget.android.util.negativeRed
import su.nepom.budget.android.util.positiveGreen
import su.nepom.budget.event.TransactionContextItemAndTransaction
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.toLocalDate

@Composable
fun OperationsPanel(
  viewModel: OperationsViewModel = koinViewModel(),
  accountRepository: AccountRepository = koinInject(),
) {
  val items = viewModel.pagingFlow.collectAsLazyPagingItems()

  val accountsByUuid = accountRepository.accounts.mapContent

  val isEmpty = items.itemCount == 0 && items.loadState.refresh !is LoadState.Loading

  Column(modifier = Modifier.fillMaxSize()) {
    FilterRow()
    if (isEmpty) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Операций нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    } else {
      OperationsList(items, accountsByUuid, viewModel.listState)
    }
  }
}

@Composable
private fun OperationsList(
  items: LazyPagingItems<TransactionContextItemAndTransaction>,
  accountsByUuid: Map<Uuid, AccountExtendedContent>,
  listState: LazyListState,
) {
  LazyColumn(modifier = Modifier.fillMaxSize(), state = listState) {
    var previousDate: LocalDate? = null
    for (index in 0 until items.itemCount) {
      val peeked = items.peek(index) ?: continue
      if (peeked.isFirstInGroup) {
        val date = peeked.content.date.toLocalDate()
        if (date != previousDate) {
          previousDate = date
          item(key = "header:$date") {
            DayHeader(date, countOperationsForDay(items, index, date))
          }
        }
      }
      item(key = "row:${peeked.content.id.uuid}:${peeked.itemNoInTransaction}") {
        val row = items[index]
        val rowUi = row?.let { buildOperationRow(it, accountsByUuid) }
        if (rowUi != null) OperationRowView(rowUi)
      }
    }
    if (items.loadState.append is LoadState.Loading) {
      item(key = "loading-more") {
        Box(modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp), contentAlignment = Alignment.Center) {
          CircularProgressIndicator(modifier = Modifier.size(24.dp))
        }
      }
    }
  }
}

// Only scans the already-loaded window, so the count on a day that continues into a not-yet-loaded
// page may briefly undercount until that page arrives - acceptable for a running header count.
private fun countOperationsForDay(
  items: LazyPagingItems<TransactionContextItemAndTransaction>,
  startIndex: Int,
  date: LocalDate,
): Int {
  var count = 0
  var i = startIndex
  while (i < items.itemCount) {
    val peeked = items.peek(i) ?: break
    if (peeked.content.date.toLocalDate() != date) break
    if (peeked.isFirstInGroup) count++
    i++
  }
  return count
}

@Composable
private fun FilterRow() {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    // TODO фильтры пока заглушки без действия - счёт/период будут реализованы позже
    FilterChip(title = "Счёт", value = "Все счета", modifier = Modifier.weight(1f))
    FilterChip(title = "Период", value = "За всё время", modifier = Modifier.weight(1f))
  }
}

@Composable
private fun FilterChip(title: String, value: String, modifier: Modifier) {
  Card(modifier = modifier) {
    Row(
      modifier = Modifier
        .padding(horizontal = 12.dp, vertical = 8.dp)
        .fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
      }
      Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
    }
  }
}

@Composable
private fun DayHeader(date: LocalDate, count: Int) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .padding(horizontal = 16.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(formatDayHeader(date), style = MaterialTheme.typography.bodyMedium)
    Text(
      operationsCountLabel(count),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun OperationRowView(row: OperationRowUi) {
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 16.dp, vertical = 8.dp),
  ) {
    Row(modifier = Modifier.fillMaxWidth()) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
          .weight(1f)
          .padding(end = 8.dp),
      ) {
        if (row.badge != null) {
          Card {
            Text(
              row.badge,
              style = MaterialTheme.typography.labelSmall,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
          }
        }
        Text(
          if (row.toAccountName != null) "${row.fromAccountName} → ${row.toAccountName}" else row.fromAccountName,
          style = MaterialTheme.typography.bodyMedium,
        )
      }
      Row(verticalAlignment = Alignment.Bottom) {
        Text(
          row.amountText,
          maxLines = 1,
          softWrap = false,
          style = MaterialTheme.typography.bodyMedium,
          color = when (row.amountColor) {
            AmountColor.POSITIVE -> positiveGreen
            AmountColor.NEGATIVE -> negativeRed
            AmountColor.NEUTRAL -> MaterialTheme.colorScheme.onSurface
          },
        )
        if (row.currencyCode.isNotEmpty()) {
          Text(
            " ${row.currencyCode}",
            maxLines = 1,
            softWrap = false,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
      Text(
        row.description,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Text(
        row.time,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
