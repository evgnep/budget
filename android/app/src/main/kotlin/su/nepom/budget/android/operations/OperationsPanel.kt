package su.nepom.budget.android.operations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.JoinInner
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.datetime.LocalDate
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.android.account.AccountRepository
import su.nepom.budget.android.account.AccountSelectorScreen
import su.nepom.budget.android.util.negativeRed
import su.nepom.budget.android.util.positiveGreen
import su.nepom.budget.event.TransactionRecord
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.toLocalDate

@Composable
fun OperationsPanel(
  viewModel: OperationsViewModel = koinViewModel(),
  accountRepository: AccountRepository = koinInject(),
) {
  val items = viewModel.pagingFlow.collectAsLazyPagingItems()
  val filter by viewModel.filter.collectAsStateWithLifecycle()

  val accountsByUuid = accountRepository.accounts.mapContent

  val isEmpty = items.itemCount == 0 && items.loadState.refresh !is LoadState.Loading

  val currentYear = SecondsClock.now().toLocalDate().year

  var showAccountSelector by remember { mutableStateOf(false) }
  val filterByAccount = filter.accounts.singleOrNull()

  Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
      FilterRow(
        accountFilterValue = filterByAccount?.let { accountsByUuid[it.uuid]?.account?.name } ?: "Все счета",
        onAccountFilterClick = { showAccountSelector = true },
      )
      if (isEmpty) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
          Text("Операций нет", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      } else {
        OperationsList(items, accountsByUuid, currentYear, filterByAccount = filterByAccount?.uuid)
      }
    }
    if (showAccountSelector) {
      Surface(modifier = Modifier.fillMaxSize()) {
        AccountSelectorScreen(
          accountPredicate = { true },
          multiselect = false,
          initialSelected = filter.accounts,
          onSelected = { selected ->
            if (selected != null) viewModel.setFilter(filter.copy(accounts = selected))
            showAccountSelector = false
          },
        )
      }
    }
  }
}

@Composable
private fun OperationsList(
  items: LazyPagingItems<TransactionRecord>,
  accountsByUuid: Map<Uuid, AccountExtendedContent>,
  currentYear: Int,
  filterByAccount: Uuid?,
) {
  LazyColumn(modifier = Modifier.fillMaxSize()) {
    var previousDate: LocalDate? = null
    for (index in 0 until items.itemCount) {
      val peeked = items.peek(index) ?: continue
      val date = peeked.transaction.date.toLocalDate()
      if (date != previousDate) {
        previousDate = date
        stickyHeader(key = "header:$date") {
          DayHeader(date, countTransactionsForDay(items, index, date), currentYear)
        }
      }
      item(key = "row:${peeked.transaction.id.id}") {
        val row = items[index]
        if (row != null) OperationRowView(buildTransactionRow(row, accountsByUuid, filterByAccount))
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
private fun countTransactionsForDay(
  items: LazyPagingItems<TransactionRecord>,
  startIndex: Int,
  date: LocalDate,
): Int {
  var count = 0
  var i = startIndex
  while (i < items.itemCount) {
    val peeked = items.peek(i) ?: break
    if (peeked.transaction.date.toLocalDate() != date) break
    count++
    i++
  }
  return count
}

@Composable
private fun FilterRow(accountFilterValue: String, onAccountFilterClick: () -> Unit) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(8.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    FilterChip(title = "Счёт", value = accountFilterValue, modifier = Modifier.weight(1f), onClick = onAccountFilterClick)
    // TODO фильтр по периоду пока заглушка без действия - будет реализован позже
    FilterChip(title = "Период", value = "За всё время", modifier = Modifier.weight(1f), onClick = {})
  }
}

@Composable
private fun FilterChip(title: String, value: String, modifier: Modifier, onClick: () -> Unit) {
  Card(modifier = modifier, onClick = onClick) {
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
private fun DayHeader(date: LocalDate, count: Int, currentYear: Int) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .background(MaterialTheme.colorScheme.surfaceVariant)
      .padding(horizontal = 16.dp, vertical = 8.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(formatDayHeader(date, currentYear), style = MaterialTheme.typography.bodyMedium)
    Text(
      operationsCountLabel(count),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

// Reserved width for the leading operation-type icon/letter, so extra item rows (which have no
// icon of their own) can be indented by the same amount and stay left-aligned with the first row.
private val TypeIndicatorWidth = 24.dp

@Composable
private fun OperationRowView(row: TransactionRowUi) {
  val hasMultipleItems = row.items.size > 1
  // When bordered, the inner 8.dp padding (border-to-content) is offset by shrinking the outer
  // margin from 16.dp to 8.dp, so the border expands outward instead of squeezing the content -
  // text width ends up identical to a single-row (unbordered) item.
  val outerHorizontalPadding = if (hasMultipleItems) 8.dp else 16.dp
  Column(
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = outerHorizontalPadding, vertical = if (hasMultipleItems) 4.dp else 0.dp)
      /*.let {
        if (hasMultipleItems) {
          it
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
            .padding(8.dp)
        } else {
          it
        }
      }*/
      .padding(vertical = 8.dp),
  ) {
    row.items.forEachIndexed { index, item ->
      Row(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.width(TypeIndicatorWidth), contentAlignment = Alignment.CenterStart) {
          if (index == 0) OperationTypeIndicator(row.type)
        }
        TransactionItemRow(item, modifier = Modifier.weight(1f))
      }
      if (index == 0) {
        Row(modifier = Modifier.fillMaxWidth()) {
          Spacer(modifier = Modifier.width(TypeIndicatorWidth))
          Row(modifier = Modifier.weight(1f)) {
            Text(
              row.description,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            )
            Text(
              row.time,
              maxLines = 1,
              softWrap = false,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun OperationTypeIndicator(type: OperationType) {
  if (type == OperationType.MIXED) {
    Text(
      "M",
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  } else {
    Icon(
      imageVector = operationTypeIcon(type),
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(18.dp),
    )
  }
}

private fun operationTypeIcon(type: OperationType): ImageVector = when (type) {
  OperationType.EXPENSE -> Icons.Filled.ArrowDownward
  OperationType.INCOME -> Icons.Filled.ArrowUpward
  OperationType.TRANSFER -> Icons.Filled.SwapHoriz
  OperationType.CURRENCY_EXCHANGE -> Icons.Filled.Autorenew
  OperationType.CURRENCY_TRANSFER -> Icons.Filled.JoinInner
  OperationType.MIXED -> Icons.Filled.SwapHoriz // unreachable, MIXED is rendered as "M" above
}

@Composable
private fun TransactionItemRow(item: TransactionRowUi.Item, modifier: Modifier = Modifier) {
  Row(modifier = modifier) {
    Text(
      if (item.toAccountName != null) "${item.fromAccountName} → ${item.toAccountName}" else item.fromAccountName,
      style = MaterialTheme.typography.bodyMedium,
      modifier = Modifier
        .weight(1f)
        .padding(end = 8.dp),
    )
    Row(verticalAlignment = Alignment.Bottom) {
      Text(
        item.amountText,
        maxLines = 1,
        softWrap = false,
        style = MaterialTheme.typography.bodyMedium,
        color = when (item.amountColor) {
          AmountColor.POSITIVE -> positiveGreen
          AmountColor.NEGATIVE -> negativeRed
          AmountColor.NEUTRAL -> MaterialTheme.colorScheme.onSurface
        },
      )
      if (item.currencyCode.isNotEmpty()) {
        Text(
          " ${item.currencyCode}",
          maxLines = 1,
          softWrap = false,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
