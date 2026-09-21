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
import su.nepom.budget.event.TransactionContextItemAndTransaction
import su.nepom.budget.event.TransactionRecord
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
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

  private fun rowFor(
    account1: AccountContent,
    account2: AccountContent,
    money1: Int,
    money2: Int,
    isFirstInGroup: Boolean = true,
  ): TransactionContextItemAndTransaction {
    val items = listOf(
      TransactionContentItem(account1.id, money1.rawMoney),
      TransactionContentItem(account2.id, money2.rawMoney),
    )
    val content = TransactionContent(Uuid.generate(), Instant.fromEpochSeconds(0), description = "покупка", items = items)
    return TransactionContextItemAndTransaction(
      item = items[0],
      itemNoInTransaction = 0,
      isFirstInGroup = isFirstInGroup,
      transaction = TransactionRecord(content, Instant.fromEpochSeconds(0), "user"),
    )
  }

  private fun accountsByUuid(vararg accounts: AccountContent): Map<Uuid, AccountExtendedContent> =
    accounts.associate { it.id.uuid to extended(it) }

  @Test
  fun `transfer between two money accounts gets a neutral badge row`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val fridom = account("Фридом", AccountKind.MONEY)
    val row = rowFor(bereke, fridom, -90_00, 90_00)

    val ui = buildOperationRow(row, accountsByUuid(bereke, fridom))

    assertThat(ui).isNotNull
    assertThat(ui!!.badge).isEqualTo("ПЕРЕВОД")
    assertThat(ui.amountColor).isEqualTo(AmountColor.NEUTRAL)
    assertThat(ui.fromAccountName).isEqualTo("Береке")
    assertThat(ui.toAccountName).isEqualTo("Фридом")
    assertThat(ui.amountText).doesNotContain("-")
  }

  @Test
  fun `expense from a money account to a budget category is colored negative`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val category = account("Продукты", AccountKind.BUDGET)
    val row = rowFor(bereke, category, -17_00, -17_00)

    val ui = buildOperationRow(row, accountsByUuid(bereke, category))

    assertThat(ui).isNotNull
    assertThat(ui!!.badge).isNull()
    assertThat(ui.amountColor).isEqualTo(AmountColor.NEGATIVE)
    assertThat(ui.amountText).startsWith("-")
  }

  @Test
  fun `income into a money account is colored positive with a plus sign`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val category = account("Бонусы", AccountKind.BUDGET)
    val row = rowFor(bereke, category, 14_94, 14_94)

    val ui = buildOperationRow(row, accountsByUuid(bereke, category))

    assertThat(ui).isNotNull
    assertThat(ui!!.amountColor).isEqualTo(AmountColor.POSITIVE)
    assertThat(ui.amountText).startsWith("+")
  }

  @Test
  fun `non-first item of a transaction is not rendered`() {
    val bereke = account("Береке", AccountKind.MONEY)
    val fridom = account("Фридом", AccountKind.MONEY)
    val row = rowFor(bereke, fridom, -90_00, 90_00, isFirstInGroup = false)

    assertThat(buildOperationRow(row, accountsByUuid(bereke, fridom))).isNull()
  }

  @Test
  fun `day header is formatted with russian weekday and genitive month`() {
    assertThat(formatDayHeader(LocalDate(2026, 9, 17))).isEqualTo("Чт, 17 сентября")
  }

  @Test
  fun `operations count label uses correct russian plural form`() {
    assertThat(operationsCountLabel(1)).isEqualTo("1 операция")
    assertThat(operationsCountLabel(2)).isEqualTo("2 операции")
    assertThat(operationsCountLabel(5)).isEqualTo("5 операций")
    assertThat(operationsCountLabel(11)).isEqualTo("11 операций")
  }
}
