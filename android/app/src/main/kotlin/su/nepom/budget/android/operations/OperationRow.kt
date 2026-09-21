package su.nepom.budget.android.operations

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TransactionContentItemAndTransaction
import su.nepom.budget.model.ContentHolder
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.format
import kotlin.math.abs

enum class AmountColor { POSITIVE, NEGATIVE, NEUTRAL }

data class OperationRowUi(
  val key: String,
  val time: String,
  val description: String,
  val badge: String?,
  val fromAccountName: String,
  val toAccountName: String?,
  val amountText: String,
  val amountColor: AmountColor,
  val currencyCode: String,
)

private data class AccountContentHolder(override val content: AccountContent) : ContentHolder<AccountContent>

// Only the first item row of a transaction is rendered - the rest are visually merged into that one
// row (see plan: PagingSource stays item-granular like the desktop table, but the UI collapses each
// transaction into a single arrow-style row).
fun buildOperationRow(
  row: TransactionContentItemAndTransaction,
  accountsByUuid: Map<Uuid, AccountExtendedContent>,
): OperationRowUi? {
  if (!row.isFirstInGroup) return null
  val content = row.content
  val items = content.items
  val key = "${content.id.uuid}:${row.itemNoInTransaction}"
  val time = formatTime(content.date)

  if (items.size != 2) {
    val account = accountsByUuid[row.item.account.uuid]
    return OperationRowUi(
      key = key,
      time = time,
      description = content.description,
      badge = "СЛОЖНАЯ",
      fromAccountName = account?.account?.name ?: "?",
      toAccountName = null,
      amountText = formatAmountText(row.item.money, account?.currency?.digitsAfterPoint ?: 2, isTransfer = false),
      amountColor = amountColorOf(row.item.money, isTransfer = false),
      currencyCode = currencyCodeOf(account),
    )
  }

  val one = items[0]
  val two = items[1]
  val accountHolders = accountsByUuid.mapValues { (_, ext) -> AccountContentHolder(ext.account) }
  val operationType = OperationType.calculate(items, accountHolders)
  val isTransfer = operationType == OperationType.TRANSFER
  val fromAccount = accountsByUuid[one.account.uuid]
  val toAccount = accountsByUuid[two.account.uuid]

  return OperationRowUi(
    key = key,
    time = time,
    description = content.description,
    badge = if (isTransfer) "ПЕРЕВОД" else null,
    fromAccountName = fromAccount?.account?.name ?: "?",
    toAccountName = toAccount?.account?.name ?: "?",
    amountText = formatAmountText(one.money, fromAccount?.currency?.digitsAfterPoint ?: 2, isTransfer),
    amountColor = amountColorOf(one.money, isTransfer),
    currencyCode = currencyCodeOf(fromAccount),
  )
}

private fun currencyCodeOf(account: AccountExtendedContent?): String =
  account?.currency?.let { it.symbol.ifEmpty { it.officialCode } } ?: ""

private fun amountColorOf(money: RawMoney, isTransfer: Boolean): AmountColor = when {
  isTransfer -> AmountColor.NEUTRAL
  money.value > 0 -> AmountColor.POSITIVE
  money.value < 0 -> AmountColor.NEGATIVE
  else -> AmountColor.NEUTRAL
}

private fun formatAmountText(money: RawMoney, digitsAfterPoint: Int, isTransfer: Boolean): String {
  val amount = if (isTransfer) RawMoney(abs(money.value)) else money
  val formatted = amount.format(digitsAfterPoint)
  return if (!isTransfer && money.value > 0) "+$formatted" else formatted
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

fun formatDayHeader(date: LocalDate): String =
  "${shortDayNames.getValue(date.dayOfWeek)}, ${date.dayOfMonth} ${genitiveMonthNames.getValue(date.month)}"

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
