package su.nepom.budget.android.operations

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.TransactionRecord
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.rawMoney
import java.math.BigDecimal

class OperationRowTest {

  private val rub = CurrencyContent(CurrencyId(CurrencyCode("rub")), "Рубль", 2, "rub", symbol = "₽")

  private fun account(name: String, kind: AccountKind) = AccountContent(
    id = AccountId(Uuid.generate()),
    name = name,
    description = "",
    currency = rub.id,
    kind = kind,
    tags = setOf(),
    orderNo = 0,
  )

  private fun extended(account: AccountContent) = AccountExtendedContent(account, BigDecimal.ZERO, rub)

  private fun rowFor(account1: AccountContent, account2: AccountContent, money1: Int, money2: Int): TransactionRecord {
    val items = listOf(
      TransactionContentItem(account1.id, money1.rawMoney),
      TransactionContentItem(account2.id, money2.rawMoney),
    )
    val content = TransactionContent(Uuid.generate(), Instant.fromEpochSeconds(0), description = "покупка", items = items)
    return TransactionRecord(content, Instant.fromEpochSeconds(0), "user")
  }

  private fun accountsByUuid(vararg accounts: AccountContent): Map<Uuid, AccountExtendedContent> =
    accounts.associate { it.id.uuid to extended(it) }

  @Test
  fun `transfer between two money accounts gets a single neutral badge row`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val fridom = account("Фридом", AccountKind.MONEY)
    val row = rowFor(bereke, fridom, -90_00, 90_00)

    val ui = buildTransactionRow(row, accountsByUuid(bereke, fridom), filterByAccount = null)

    assertThat(ui.type).isEqualTo(OperationType.TRANSFER)
    assertThat(ui.items).hasSize(1)
    val item = ui.items.single()
    assertThat(item.amountColor).isEqualTo(AmountColor.NEUTRAL)
    assertThat(item.fromAccountName).isEqualTo("Береке")
    assertThat(item.toAccountName).isEqualTo("Фридом")
    assertThat(item.amountText).doesNotContain("-")
  }

  @Test
  fun `expense from a money account to a budget category is colored negative`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val category = account("Продукты", AccountKind.BUDGET)
    val row = rowFor(bereke, category, -17_00, -17_00)

    val ui = buildTransactionRow(row, accountsByUuid(bereke, category), filterByAccount = null)

    assertThat(ui.type).isEqualTo(OperationType.EXPENSE)
    val item = ui.items.single()
    assertThat(item.amountColor).isEqualTo(AmountColor.NEGATIVE)
    assertThat(item.amountText).startsWith("-")
  }

  @Test
  fun `income into a money account is colored positive with a plus sign`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val category = account("Бонусы", AccountKind.BUDGET)
    val row = rowFor(bereke, category, 14_94, 14_94)

    val ui = buildTransactionRow(row, accountsByUuid(bereke, category), filterByAccount = null)

    val item = ui.items.single()
    assertThat(item.amountColor).isEqualTo(AmountColor.POSITIVE)
    assertThat(item.amountText).startsWith("+")
  }

  @Test
  fun `mixed transaction with unresolvable accounts falls back to one row per item`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val fridom = account("Фридом", AccountKind.MONEY)
    val kaspi = account("Каспи", AccountKind.MONEY)
    val items = listOf(
      TransactionContentItem(bereke.id, (-30_00).rawMoney),
      TransactionContentItem(fridom.id, 10_00.rawMoney),
      TransactionContentItem(kaspi.id, 20_00.rawMoney),
    )
    val content = TransactionContent(Uuid.generate(), Instant.fromEpochSeconds(0), description = "сложная", items = items)
    val row = TransactionRecord(content, Instant.fromEpochSeconds(0), "user")

    val ui = buildTransactionRow(row, accountsByUuid(bereke, fridom, kaspi), filterByAccount = null)

    assertThat(ui.items).hasSize(3)
  }

  @Test
  fun `day header is formatted with russian weekday and genitive month`() {
    assertThat(formatDayHeader(LocalDate(2026, 9, 17), 2026)).isEqualTo("Чт, 17 сентября")
    assertThat(formatDayHeader(LocalDate(2026, 9, 17), 2027)).isEqualTo("Чт, 17 сентября 2026 г.")
  }

  @Test
  fun `operations count label uses correct russian plural form`() {
    assertThat(operationsCountLabel(1)).isEqualTo("1 операция")
    assertThat(operationsCountLabel(2)).isEqualTo("2 операции")
    assertThat(operationsCountLabel(5)).isEqualTo("5 операций")
    assertThat(operationsCountLabel(11)).isEqualTo("11 операций")
  }
}
