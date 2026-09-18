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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import su.nepom.budget.android.data.BudgetRepository
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.TransactionContent

@Composable
fun TransactionsScreen(repository: BudgetRepository, modifier: Modifier = Modifier) {
    var txs by remember { mutableStateOf<List<TransactionContent>>(emptyList()) }
    var accounts by remember { mutableStateOf<Map<String, AccountContent>>(emptyMap()) }
    var currencies by remember { mutableStateOf<Map<String, CurrencyContent>>(emptyMap()) }

    LaunchedEffect(Unit) {
        suspend fun reload() {
            accounts = repository.moneyAccounts().associateBy { it.id.uuid.id }
            currencies = repository.currencies().associateBy { it.id.uuid.id }
            txs = repository.recentTransactions()
        }
        reload()
        repository.changes.collect { reload() }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(txs) { tx ->
            val date = tx.date.toLocalDateTime(TimeZone.currentSystemDefault()).date
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        tx.description.ifBlank { "(без описания)" },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(date.toString(), style = MaterialTheme.typography.bodySmall)
                }
                tx.items.forEach { item ->
                    val account = accounts[item.account.uuid.id]
                    val currency = account?.let { currencies[it.currency.uuid.id] }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            account?.name ?: item.account.uuid.id,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(formatMoney(item.money, currency), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            HorizontalDivider()
        }
    }
}
