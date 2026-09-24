package su.nepom.budget.android.addtransaction

import kotlinx.datetime.Instant
import su.nepom.budget.db.Session
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class AddTransactionRepository(private val session: Session) {
  // Expense convention (same as desktop SimpleAmountFormController): money account and budget
  // account get the same negative amount.
  suspend fun saveExpense(
    date: Instant,
    description: String,
    moneyAccount: AccountId,
    budgetAccount: AccountId,
    amount: RawMoney,
  ) {
    val signed = RawMoney(-amount.value)
    session.coroDbOp {
      transactionDao.save(
        TransactionContent(
          id = Uuid.generate(),
          date = date,
          description = description,
          items = listOf(
            TransactionContentItem(account = moneyAccount, money = signed),
            TransactionContentItem(account = budgetAccount, money = signed),
          ),
        )
      )
    }
  }
}
