package su.nepom.budget.android.addtransaction

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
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
import kotlinx.datetime.LocalDate
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import su.nepom.budget.android.account.AccountRepository
import su.nepom.budget.android.account.AccountSelectorScreen
import su.nepom.budget.android.operations.genitiveMonthNames
import su.nepom.budget.android.util.NonComposable
import su.nepom.budget.android.util.operationTypeIcon
import su.nepom.budget.android.util.operationTypeLabel
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.OperationType

private val allOperationTypesInOrder = listOf(
  OperationType.INCOME,
  OperationType.EXPENSE,
  OperationType.TRANSFER,
  OperationType.CURRENCY_EXCHANGE,
  OperationType.CURRENCY_TRANSFER,
)

@OptIn(ExperimentalMaterial3Api::class, NonComposable::class)
@Composable
fun AddTransactionSheet(
  onCancel: () -> Unit,
  onSaved: () -> Unit,
  modifier: Modifier = Modifier,
  viewModel: AddTransactionViewModel = koinViewModel(),
  accountRepository: AccountRepository = koinInject(),
) {
  var showDatePicker by remember { mutableStateOf(false) }
  var showMoneySelector by remember { mutableStateOf(false) }
  var showBudgetSelector by remember { mutableStateOf(false) }

  Box(modifier = modifier.fillMaxWidth()) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 20.dp),
    ) {
      Text("Новая операция", style = MaterialTheme.typography.titleLarge)
      Spacer(modifier = Modifier.height(16.dp))
      OperationTypeRow(selected = viewModel.type)
      Spacer(modifier = Modifier.height(16.dp))

      FormField(
        label = "Дата",
        value = formatFullDate(viewModel.date),
        onClick = { showDatePicker = true },
        trailingIcon = Icons.Filled.CalendarToday,
      )
      FormField(
        label = "Деньги",
        value = viewModel.moneyAccount?.let { "${it.account.name}, ${it.currency.name}" } ?: "Выбрать счёт",
        onClick = { showMoneySelector = true },
      )
      FormField(
        label = "Бюджет",
        value = viewModel.budgetAccount?.let { "${it.account.name}, ${it.currency.name}" } ?: "Выбрать счёт",
        onClick = { showBudgetSelector = true },
        enabled = viewModel.moneyAccount != null,
      )

      Spacer(modifier = Modifier.height(8.dp))
      Text("Сумма", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      OutlinedTextField(
        value = viewModel.amountText,
        onValueChange = { viewModel.amountText = it },
        modifier = Modifier.fillMaxWidth(),
        suffix = { Text(viewModel.moneyAccount?.currency?.name.orEmpty()) },
        singleLine = true,
      )

      Spacer(modifier = Modifier.height(8.dp))
      Text("Описание", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      OutlinedTextField(
        value = viewModel.description,
        onValueChange = { viewModel.description = it },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
      )

      Spacer(modifier = Modifier.height(20.dp))
      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
          Text("Отмена")
        }
        Button(
          onClick = { viewModel.save(onSaved) },
          enabled = viewModel.canSave,
          modifier = Modifier.weight(1f),
        ) {
          Text("Сохранить")
        }
      }
    }

    if (showMoneySelector) {
      Surface(modifier = Modifier.fillMaxSize()) {
        AccountSelectorScreen(
          accountPredicate = { account.kind == AccountKind.MONEY },
          multiselect = false,
          onSelected = { selected ->
            selected?.singleOrNull()?.let { id ->
              accountRepository.accounts[id]?.let(viewModel::onMoneyAccountSelected)
            }
            showMoneySelector = false
          },
        )
      }
    }
    if (showBudgetSelector) {
      val currencyId = viewModel.moneyAccount?.currency?.id
      Surface(modifier = Modifier.fillMaxSize()) {
        AccountSelectorScreen(
          accountPredicate = { account.kind == AccountKind.BUDGET && account.currency == currencyId },
          multiselect = false,
          onSelected = { selected ->
            selected?.singleOrNull()?.let { id ->
              accountRepository.accounts[id]?.let(viewModel::onBudgetAccountSelected)
            }
            showBudgetSelector = false
          },
        )
      }
    }
  }

  if (showDatePicker) {
    val state = rememberDatePickerState(initialSelectedDateMillis = viewModel.date.toEpochMillis())
    DatePickerDialog(
      onDismissRequest = { showDatePicker = false },
      confirmButton = {
        Button(onClick = {
          state.selectedDateMillis?.let { viewModel.onDateSelected(LocalDate.fromEpochMillis(it)) }
          showDatePicker = false
        }) { Text("ОК") }
      },
      dismissButton = {
        OutlinedButton(onClick = { showDatePicker = false }) { Text("Отмена") }
      },
    ) {
      DatePicker(state = state)
    }
  }
}

private fun LocalDate.toEpochMillis(): Long = toEpochDays().toLong() * 86_400_000L

private fun LocalDate.Companion.fromEpochMillis(millis: Long): LocalDate =
  LocalDate.fromEpochDays((millis / 86_400_000L).toInt())

@Composable
private fun OperationTypeRow(selected: OperationType) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    allOperationTypesInOrder.forEach { type ->
      OperationTypeButton(type = type, isSelected = type == selected, enabled = type == selected)
    }
  }
}

@Composable
private fun OperationTypeButton(type: OperationType, isSelected: Boolean, enabled: Boolean) {
  val contentColor = when {
    isSelected -> MaterialTheme.colorScheme.onPrimary
    else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
  }
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
      modifier = Modifier
        .size(48.dp)
        .background(
          if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
          CircleShape,
        ),
      contentAlignment = Alignment.Center,
    ) {
      Icon(imageVector = operationTypeIcon(type), contentDescription = operationTypeLabel(type), tint = contentColor)
    }
    Spacer(modifier = Modifier.height(4.dp))
    Text(
      operationTypeLabel(type),
      style = MaterialTheme.typography.labelSmall,
      color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
      fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
    )
  }
}

@Composable
private fun FormField(
  label: String,
  value: String,
  onClick: () -> Unit,
  enabled: Boolean = true,
  trailingIcon: ImageVector = Icons.Filled.ChevronRight,
) {
  Column(modifier = Modifier.padding(bottom = 12.dp)) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .clickable(enabled = enabled, onClick = onClick)
        .padding(vertical = 12.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        value,
        style = MaterialTheme.typography.bodyLarge,
        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
      )
      Icon(
        trailingIcon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

private fun formatFullDate(date: LocalDate): String =
  "${date.dayOfMonth} ${genitiveMonthNames.getValue(date.month)} ${date.year}"
