package su.nepom.budget.android.addtransaction

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.model.OperationType
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.toLocalDate
import su.nepom.budget.utils.toRawMoneyOrNull

class AddTransactionViewModel(private val repository: AddTransactionRepository) : ViewModel() {
  // Only EXPENSE is implemented for now; other types are shown in the form for parity with the
  // design but are not selectable.
  val type: OperationType = OperationType.EXPENSE

  var date by mutableStateOf(SecondsClock.now().toLocalDate())
    private set

  var moneyAccount by mutableStateOf<AccountExtendedContent?>(null)
    private set

  var budgetAccount by mutableStateOf<AccountExtendedContent?>(null)
    private set

  var amountText by mutableStateOf("")
  var description by mutableStateOf("")

  private val amount get() = amountText.toRawMoneyOrNull(moneyAccount?.currency?.digitsAfterPoint ?: 0)

  val canSave: Boolean
    get() = moneyAccount != null && budgetAccount != null && (amount?.value ?: 0) > 0

  fun onDateSelected(newDate: LocalDate) {
    date = newDate
  }

  fun onMoneyAccountSelected(account: AccountExtendedContent) {
    moneyAccount = account
    if (budgetAccount?.currency?.id != account.currency.id) budgetAccount = null
  }

  fun onBudgetAccountSelected(account: AccountExtendedContent) {
    budgetAccount = account
  }

  fun save(onSaved: () -> Unit) {
    val money = moneyAccount ?: return
    val budget = budgetAccount ?: return
    val rawAmount = amount ?: return
    val instant = LocalDateTime(date, SecondsClock.now().toLocalDateTime(TimeZone.currentSystemDefault()).time)
      .toInstant(TimeZone.currentSystemDefault())
    viewModelScope.launch {
      repository.saveExpense(
        date = instant,
        description = description,
        moneyAccount = money.account.id,
        budgetAccount = budget.account.id,
        amount = rawAmount,
      )
      onSaved()
    }
  }
}
