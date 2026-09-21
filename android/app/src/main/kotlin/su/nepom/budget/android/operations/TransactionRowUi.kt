package su.nepom.budget.android.operations

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.TransactionContentV1
import su.nepom.budget.event.TransactionRecord
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.format
import kotlin.math.abs

enum class AmountColor { POSITIVE, NEGATIVE, NEUTRAL }

data class TransactionRowUi(
  val key: String,
  val time: String,
  val description: String,
  val type: OperationType,
  val items: List<Item>,
) {
  data class Item(
    val fromAccountName: String,
    val toAccountName: String?,
    val amountText: String,
    val amountColor: AmountColor,
    val currencyCode: String,
  )
}

private typealias TransItemAndAccount = Pair<TransactionContentItem, AccountExtendedContent>

private class ItemBuilder {
  var from: TransItemAndAccount? = null
  var to: TransItemAndAccount? = null
  var amount: TransItemAndAccount? = null
  var isTransfer = false

  var fromTo: Pair<TransItemAndAccount, TransItemAndAccount?>
    get() = requireNotNull(from) to to
    set(value) {
      from = value.first
      to = value.second
    }


  fun build(): TransactionRowUi.Item {
    val amount = requireNotNull(amount)
    val (text, color) = formatAmountTextAndColor(amount, isTransfer)
    return TransactionRowUi.Item(
      fromAccountName = requireNotNull(from).second.account.name,
      toAccountName = to?.second?.account?.name,
      amountText = text,
      amountColor = color,
      currencyCode = amount.second.currency.let { it.symbol.ifBlank { it.name } }
    )
  }
}

fun buildTransactionRow(
  row: TransactionRecord,
  accountsByUuid: Map<Uuid, AccountExtendedContent>,
  filterByAccount: Uuid?,
): TransactionRowUi = Builder(row, accountsByUuid, filterByAccount).build()

private class Builder(
  row: TransactionRecord,
  private val accountsByUuid: Map<Uuid, AccountExtendedContent>,
  private val filterByAccount: Uuid?,
) {
  private val content = row.transaction
  private val items = content.items

  private val itemsWithAccounts = items
    .mapNotNull { accountsByUuid[it.account.uuid]?.let { a -> it to a } }

  private val key = content.id.id
  private val time = formatTime(content.date)
  private val type = OperationType.calculate(content.items, accountsByUuid)

  fun build() = TransactionRowUi(
    key = key,
    time = time,
    description = content.description,
    type = type,
    items = if (itemsWithAccounts.size == items.size) {
      when (type) {
        OperationType.INCOME, OperationType.EXPENSE -> itemsForIncomeExpense()
        OperationType.TRANSFER -> itemsForTransfer()
        OperationType.CURRENCY_TRANSFER, OperationType.CURRENCY_EXCHANGE ->
          itemsForCurrencyTransferOrExchange()

        OperationType.MIXED -> itemsForCurrencyTransferOrExchange()
      } ?: itemsForCurrencyTransferOrExchange()
    } else {
      itemsForCurrencyTransferOrExchange()
    }
  )

  private fun itemsForIncomeExpense(): List<TransactionRowUi.Item>? {
    val itemWithMoneyAccount = itemsWithAccounts
      .firstOrNull { it.second.account.kind == AccountKind.MONEY } ?: return null
    val itemWithBudgetAccount = itemsWithAccounts
      .firstOrNull { it.second.account.kind == AccountKind.BUDGET } ?: return null
    val b = ItemBuilder()
    b.fromTo = when {
      filterByAccount == itemWithMoneyAccount.second.uuid ->
        itemWithBudgetAccount to null

      filterByAccount == itemWithBudgetAccount.second.uuid ->
        itemWithMoneyAccount to null

      else -> itemWithMoneyAccount to itemWithBudgetAccount
    }
    b.amount = itemWithMoneyAccount
    return listOf(b.build())
  }

  private fun itemsForTransfer(): List<TransactionRowUi.Item>? {
    val item0 = itemsWithAccounts.getOrNull(0) ?: return null
    val item1 = itemsWithAccounts.getOrNull(1) ?: return null
    val b = ItemBuilder()
    val (fromTo, amount) = when {
      filterByAccount == item0.second.uuid ->
        item1 to null to item1

      filterByAccount == item1.second.uuid ->
        item0 to null to item0

      else -> item0 to item1 to item0
    }
    b.fromTo = fromTo
    b.amount = amount
    b.isTransfer = true
    return listOf(b.build())
  }

  private fun itemsForCurrencyTransferOrExchange(): List<TransactionRowUi.Item> =
    itemsWithAccounts.mapNotNull {
      if (it.second.account.pairCurrency != null) return@mapNotNull null
      val b = ItemBuilder()
      b.from = it
      b.amount = it
      b.build()
    }
}

private fun formatAmountText(money: RawMoney, digitsAfterPoint: Int, isTransfer: Boolean): String {
  val amount = if (isTransfer) RawMoney(abs(money.value)) else money
  val formatted = amount.format(digitsAfterPoint)
  return if (!isTransfer && money.value > 0) "+$formatted" else formatted
}

private fun formatAmountTextAndColor(
  transWithAccount: Pair<TransactionContentV1.Item, AccountExtendedContent>,
  isTransfer: Boolean
): Pair<String, AmountColor> {
  val text = formatAmountText(
    transWithAccount.first.money,
    transWithAccount.second.currency.digitsAfterPoint,
    isTransfer
  )
  val color = when {
    isTransfer -> AmountColor.NEUTRAL
    transWithAccount.first.money.value > 0 -> AmountColor.POSITIVE
    else -> AmountColor.NEGATIVE
  }
  return text to color
}

private fun formatTime(date: Instant): String {
  val local = date.toLocalDateTime(TimeZone.currentSystemDefault())
  return "%02d:%02d".format(local.hour, local.minute)
}

private val shortDayNames = mapOf(
  DayOfWeek.MONDAY to "Пн",
  DayOfWeek.TUESDAY to "Вт",
  DayOfWeek.WEDNESDAY to "Ср",
  DayOfWeek.THURSDAY to "Чт",
  DayOfWeek.FRIDAY to "Пт",
  DayOfWeek.SATURDAY to "Сб",
  DayOfWeek.SUNDAY to "Вс",
)

private val genitiveMonthNames = mapOf(
  Month.JANUARY to "января",
  Month.FEBRUARY to "февраля",
  Month.MARCH to "марта",
  Month.APRIL to "апреля",
  Month.MAY to "мая",
  Month.JUNE to "июня",
  Month.JULY to "июля",
  Month.AUGUST to "августа",
  Month.SEPTEMBER to "сентября",
  Month.OCTOBER to "октября",
  Month.NOVEMBER to "ноября",
  Month.DECEMBER to "декабря",
)

fun formatDayHeader(date: LocalDate, currentYear: Int,): String =
  "${shortDayNames.getValue(date.dayOfWeek)}, " +
      "${date.dayOfMonth} ${genitiveMonthNames.getValue(date.month)}" +
      if (date.year == currentYear) "" else " ${date.year} г."

fun operationsCountLabel(count: Int): String {
  val lastTwo = count % 100
  val last = count % 10
  val word = when {
    lastTwo in 11..14 -> "операций"
    last == 1 -> "операция"
    last in 2..4 -> "операции"
    else -> "операций"
  }
  return "$count $word"
}
