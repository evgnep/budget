package su.nepom.budget.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import su.nepom.budget.android.data.AccountWithRest
import su.nepom.budget.android.data.BudgetRepository
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.plus

@Composable
fun AccountsScreen(repository: BudgetRepository, modifier: Modifier = Modifier) {
    var rows by remember { mutableStateOf<List<AccountWithRest>>(emptyList()) }

    LaunchedEffect(Unit) {
        rows = repository.accountsWithRests()
        repository.changes.collect { rows = repository.accountsWithRests() }
    }

    val totalsByCurrency = rows.groupBy { it.currency }
        .mapValues { (_, list) -> list.fold(RawMoney.ZERO) { acc, r -> acc + r.rest } }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Column(Modifier.padding(vertical = 12.dp)) {
                Text("Итого", style = MaterialTheme.typography.labelLarge)
                totalsByCurrency.forEach { (currency, total) ->
                    Text(formatMoney(total, currency), style = MaterialTheme.typography.titleLarge)
                }
            }
            HorizontalDivider()
        }
        items(rows) { row ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(row.account.name, style = MaterialTheme.typography.bodyLarge)
                    Text(row.account.kind.name, style = MaterialTheme.typography.bodySmall)
                }
                Text(formatMoney(row.rest, row.currency), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
