package su.nepom.budget.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import su.nepom.budget.android.data.BudgetRepository
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney

private enum class OpMode(val title: String) { INCOME("Приход"), EXPENSE("Расход"), TRANSFER("Перевод") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewOperationScreen(repository: BudgetRepository, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf<List<AccountContent>>(emptyList()) }
    var currencies by remember { mutableStateOf<Map<String, CurrencyContent>>(emptyMap()) }
    LaunchedEffect(Unit) {
        accounts = repository.moneyAccounts()
        currencies = repository.currencies().associateBy { it.id.uuid.id }
    }
    val moneyAccounts = accounts.filter { it.kind == AccountKind.MONEY }
    val budgetAccounts = accounts.filter { it.kind == AccountKind.BUDGET }

    var mode by remember { mutableStateOf(OpMode.EXPENSE) }
    var account by remember { mutableStateOf<AccountContent?>(null) }
    var counterAccount by remember { mutableStateOf<AccountContent?>(null) }
    var amountText by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    val currency = account?.let { currencies[it.currency.uuid.id] }
    val secondLabel = if (mode == OpMode.TRANSFER) "На счёт" else "Категория"
    val secondOptions = if (mode == OpMode.TRANSFER) moneyAccounts else budgetAccounts

    Column(
        Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            OpMode.entries.forEachIndexed { index, m ->
                SegmentedButton(
                    selected = mode == m,
                    onClick = { mode = m; counterAccount = null },
                    shape = SegmentedButtonDefaults.itemShape(index, OpMode.entries.size),
                ) { Text(m.title) }
            }
        }

        AccountDropdown(
            label = if (mode == OpMode.TRANSFER) "Со счёта" else "Счёт",
            options = moneyAccounts,
            selected = account,
            onSelected = { account = it },
        )
        AccountDropdown(
            label = secondLabel,
            options = secondOptions,
            selected = counterAccount,
            onSelected = { counterAccount = it },
        )

        OutlinedTextField(
            value = amountText,
            onValueChange = { amountText = it; error = null },
            label = { Text("Сумма" + (currency?.let { ", ${it.officialCode}" } ?: "")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = description,
            onValueChange = { description = it },
            label = { Text("Описание") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Button(
            onClick = {
                val acc = account
                val counter = counterAccount
                val amount = parseMoneyOrNull(amountText, currency)
                when {
                    acc == null -> error = "Выберите счёт"
                    counter == null -> error = "Выберите ${secondLabel.lowercase()}"
                    amount == null || amount.value <= 0 -> error = "Неверная сумма"
                    else -> {
                        saving = true
                        val items = buildItems(mode, acc, counter, amount)
                        scope.launch {
                            try {
                                repository.saveTransaction(description.trim(), items)
                                onClose()
                            } catch (e: Exception) {
                                error = e.message ?: "Ошибка сохранения"
                                saving = false
                            }
                        }
                    }
                }
            },
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Сохранить") }

        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Отмена") }
    }
}

private fun buildItems(
    mode: OpMode,
    account: AccountContent,
    counter: AccountContent,
    amount: RawMoney,
): List<Pair<AccountId, RawMoney>> {
    val a = AccountId(account.id.uuid)
    val b = AccountId(counter.id.uuid)
    val plus = amount
    val minus = RawMoney(-amount.value)
    return when (mode) {
        OpMode.INCOME -> listOf(a to plus, b to plus)
        OpMode.EXPENSE -> listOf(a to minus, b to minus)
        OpMode.TRANSFER -> listOf(a to minus, b to plus)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountDropdown(
    label: String,
    options: List<AccountContent>,
    selected: AccountContent?,
    onSelected: (AccountContent) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.name ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.name) },
                    onClick = { onSelected(option); expanded = false },
                )
            }
        }
    }
}
