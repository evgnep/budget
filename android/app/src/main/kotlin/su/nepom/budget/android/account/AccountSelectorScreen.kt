package su.nepom.budget.android.account

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import org.koin.compose.koinInject
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Uuid
import java.math.BigDecimal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSelectorScreen(
  accountPredicate: AccountExtendedContent.() -> Boolean,
  multiselect: Boolean,
  onSelected: (Set<AccountId>?) -> Unit,
  initialSelected: Set<AccountId> = emptySet(),
  accountRepository: AccountRepository = koinInject(),
) {
  val accounts by accountRepository.accounts
    .listDerivedState(
      filterList = {
        filter { !it.value.account.hidden && it.value.accountPredicate() }
          .sortedBy { it.value.account.name }
      }) { this }
  AccountSelectorScreenContent(accounts, multiselect, initialSelected, onSelected)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSelectorScreenContent(
  accounts: List<AccountExtendedContent>,
  multiselect: Boolean,
  initialSelected: Set<AccountId>,
  onSelected: (Set<AccountId>?) -> Unit,
) {
  var query by remember { mutableStateOf("") }
  val filteredAccounts by remember(query, accounts) {
    derivedStateOf {
      val trimmed = query.trim().lowercase()
      accounts.filter { trimmed.isEmpty() || it.account.name.lowercase().contains(trimmed) }
    }
  }
  var selected by remember { mutableStateOf(initialSelected) }

  Scaffold(
    topBar = {
      TopAppBar(
        title = { Text("Выбор счёта") },
        navigationIcon = {
          IconButton(onClick = { onSelected(null) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад")
          }
        },
      )
    },
    bottomBar = {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        horizontalArrangement = Arrangement.Center,
      ) {
        Button(
          onClick = { onSelected(setOf()) },
        ) {
          Text("Отменить выбор")
        }
        if (multiselect) {
          Spacer(modifier = Modifier.padding(4.dp))
          Button(
            modifier = Modifier.weight(2f),
            onClick = { onSelected(selected) },
            enabled = selected.isNotEmpty(),
            //modifier = Modifier.fillMaxWidth(),
          ) {
            Text("Выбрать")
          }
        }
      }
    },
  ) { padding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(padding)
    ) {
      OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier
          .fillMaxWidth()
          .padding(16.dp),
        placeholder = {
          Text("Название счёта", maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        singleLine = true,
      )
      Text(
        "Все счета",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
      )
      LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(filteredAccounts, key = { it.uuid.id }) { account ->
          val checked = account.account.id in selected
          AccountSelectorRow(
            account = account,
            multiselect = multiselect,
            checked = checked,
            onClick = {
              if (multiselect) {
                selected =
                  if (checked) selected - account.account.id else selected + account.account.id
              } else {
                onSelected(setOf(account.account.id))
              }
            },
          )
        }
      }
    }
  }
}

@Composable
private fun AccountSelectorRow(
  account: AccountExtendedContent,
  multiselect: Boolean,
  checked: Boolean,
  onClick: () -> Unit,
) {
  val highlighted = checked && !multiselect
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .let { if (highlighted) it.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)) else it }
      .clickable(onClick = onClick)
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (multiselect) {
      Checkbox(checked = checked, onCheckedChange = { onClick() })
    }
    Text(
      account.account.name,
      style = MaterialTheme.typography.bodyMedium,
      color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f),
    )
    AccountInfoChip(account.account.kind.label)
    val currencySymbol = account.currency.symbol
    if (currencySymbol.isNotEmpty()) {
      AccountInfoChip(currencySymbol)
    }
    if (highlighted) {
      Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    }
  }
}

@Composable
private fun AccountInfoChip(text: String) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceVariant,
    shape = RoundedCornerShape(50),
  ) {
    Text(
      text,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
    )
  }
}

private fun previewAccounts(): List<AccountExtendedContent> {
  val rub = CurrencyContent(CurrencyId(Uuid.generate()), "Рубли", 2, "RUB", symbol = "₽")
  val kzt = CurrencyContent(CurrencyId(Uuid.generate()), "Тенге", 2, "KZT", symbol = "₸")
  val usd = CurrencyContent(CurrencyId(Uuid.generate()), "Доллары", 2, "USD", symbol = "$")
  fun account(name: String, currency: CurrencyContent, kind: AccountKind = AccountKind.MONEY) =
    AccountExtendedContent(
      account = AccountContent(
        id = AccountId(Uuid.generate()),
        name = name,
        description = "",
        currency = currency.id,
        kind = kind,
        tags = emptySet(),
        orderNo = 0,
      ),
      rest = BigDecimal.ZERO,
      currency = currency,
    )
  return listOf(
    account("Счет 1", rub),
    account("Очень очень просто супер длинный счет", rub),
    account("Счет 2", kzt),
    account("Счет 22", usd, AccountKind.BUDGET),
  )
}

@Preview(showBackground = true)
@Composable
private fun AccountSelectorScreenPreview() {
  val accounts = previewAccounts()
  MaterialTheme {
    AccountSelectorScreenContent(
      accounts = accounts,
      multiselect = false,
      initialSelected = setOf(),
      onSelected = {},
    )
  }
}

@Preview(showBackground = true)
@Composable
private fun AccountSelectorScreenMultiselectPreview() {
  val accounts = previewAccounts()
  val selected = setOf(
    accounts.first { it.account.name == "Счет 1" }.account.id,
    accounts.first { it.account.name == "Счет 22" }.account.id,
  )
  MaterialTheme {
    AccountSelectorScreenContent(
      accounts = accounts,
      multiselect = true,
      initialSelected = selected,
      onSelected = {},
    )
  }
}
