package su.nepom.budget.android.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UnfoldLess
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.compose.koinInject
import su.nepom.budget.android.util.negativeRed
import su.nepom.budget.model.RestMark
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoney

@Composable
fun AccountsPanel(accountRepository: AccountRepository = koinInject()) {
  val accountFlows by accountRepository.accounts.list.collectAsStateWithLifecycle()
  val accountStates = accountFlows.map { it.collectAsStateWithLifecycle() }
  val accounts by remember(accountStates) {
    derivedStateOf { accountStates.map { it.value } }
  }

  var query by remember { mutableStateOf("") }
  var collapsed by remember { mutableStateOf(setOf<List<String>>()) }

  val roots = remember(accounts) { buildTree(accounts.filterNot { it.account.hidden }) }
  val filteredRoots = remember(roots, query) { roots.mapNotNull { it.filtered(query) } }
  val rows = remember(filteredRoots, collapsed) { flattenVisible(filteredRoots, collapsed) }

  Column(modifier = Modifier.fillMaxSize()) {
    SearchRow(
      query = query,
      onQueryChange = { query = it },
      onCollapseAll = { collapsed = allGroupPaths(filteredRoots) },
      onExpandAll = { collapsed = emptySet() },
    )
    LazyColumn(modifier = Modifier.fillMaxSize()) {
      items(rows, key = { row -> rowKey(row) }) { row ->
        when (row) {
          is AccountTreeRow.Group -> GroupRow(row) { collapsed = collapsed.toggled(row.node.path) }
          is AccountTreeRow.Account -> AccountRow(row)
        }
      }
    }
  }
}

// Explicit filter/plus (not `this - path` / `this + path`) because List<String> is itself
// Iterable<String>, so the operator overloads would resolve to the wrong (element-collection) one.
private fun Set<List<String>>.toggled(path: List<String>): Set<List<String>> =
  if (path in this) filterNot { it == path }.toSet() else this + setOf(path)

private fun rowKey(row: AccountTreeRow): String = when (row) {
  is AccountTreeRow.Group -> "g:" + row.node.path.joinToString("/")
  is AccountTreeRow.Account -> "a:" + row.account.account.id.uuid
}

@Composable
private fun SearchRow(
  query: String,
  onQueryChange: (String) -> Unit,
  onCollapseAll: () -> Unit,
  onExpandAll: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .padding(8.dp),
    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
  ) {
    OutlinedTextField(
      value = query,
      onValueChange = onQueryChange,
      modifier = Modifier.weight(1f),
      placeholder = {
        Text(
          "Название счёта или категории",
          maxLines = 1,
          overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
      },
      leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
      singleLine = true,
    )
    IconButton(onClick = onCollapseAll) {
      Icon(Icons.Filled.UnfoldLess, contentDescription = "Свернуть все")
    }
    IconButton(onClick = onExpandAll) {
      Icon(Icons.Filled.UnfoldMore, contentDescription = "Развернуть все")
    }
  }
}

@Composable
private fun GroupRow(row: AccountTreeRow.Group, onToggle: () -> Unit) {
  val isTopLevel = row.depth == 0
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .let { if (isTopLevel) it.background(MaterialTheme.colorScheme.surfaceVariant) else it }
      .clickable(onClick = onToggle)
      .padding(start = (row.depth * 16).dp, top = 10.dp, bottom = 10.dp, end = 12.dp),
    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
      Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        modifier = Modifier.rotate(if (row.expanded) 90f else 0f),
      )
      Text(
        row.node.name,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (isTopLevel) FontWeight.Bold else FontWeight.Normal,
      )
    }
    if (!row.expanded) {
      Text(
        accountsCountLabel(row.node.accountCount),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun AccountRow(row: AccountTreeRow.Account) {
  val account = row.account
  val currency = account.currency
  val digits = currency.digitsAfterPoint
  val rest = account.rest.toRawMoney(digits)
  val negative = when (account.account.restMark) {
    RestMark.OFF -> false
    RestMark.IF_ZERO -> account.rest.signum() == 0
    RestMark.IF_NOT_ZERO -> account.rest.signum() != 0
    RestMark.IF_NEGATIVE -> account.rest.signum() < 0
    RestMark.IF_POSITIVE -> account.rest.signum() > 0
  }
  val currencyText = currency.symbol.ifEmpty { currency.name }

  Row(
    modifier = Modifier
      .fillMaxWidth()
      .let { if (negative) it.background(negativeRed.copy(alpha = 0.08f)) else it }
      .padding(start = ((row.depth + 1) * 16).dp, top = 10.dp, bottom = 10.dp, end = 12.dp),
    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      account.account.name,
      style = MaterialTheme.typography.bodyMedium,
      color = if (negative) negativeRed else Color.Unspecified,
      modifier = Modifier.weight(1f),
    )
    Row {
      Text(
        rest.format(digits),
        style = MaterialTheme.typography.bodyMedium,
        color = if (negative) negativeRed else Color.Unspecified,
      )
      Text(
        " $currencyText",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}
