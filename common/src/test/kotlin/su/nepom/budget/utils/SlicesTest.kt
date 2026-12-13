package su.nepom.budget.utils

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class SlicesTest {
  private val usd = CurrencyContent(CurrencyId(Uuid.generate()), "Валюта 1", 2, "USD")
  private val eur = CurrencyContent(CurrencyId(Uuid.generate()), "Валюта 2", 2, "EUR")
  private val xxx = CurrencyContent(CurrencyId(Uuid.generate()), "Валюта 3", 0, "XXX")
  private val names = listOf(usd, eur, xxx).associate { it.id to it.name }

  private val bank = TagGroupContent(id = Uuid.generate(), name = "Банк", tags = listOf("Банк А", "Банк Б"))

  private fun account(name: String, currency: CurrencyContent, owner: String? = null, vararg tags: String) = AccountContent(
    id = AccountId(Uuid.generate()),
    name = name,
    description = "",
    currency = currency.id,
    kind = AccountKind.MONEY,
    tags = tags.toSet(),
    orderNo = 0,
    owner = owner,
  )

  private fun slice(account: AccountContent, value: Double?) = SliceAccount(account, RawMoney.ZERO, value)

  private fun SliceNode.shape(): Map<String, Any> =
    children.associate { child -> child.key to if (child.children.isEmpty()) child.value else child.shape() }

  @Test
  fun `convert goes through the base currency`() {
    val rates = CurrenciesExchangeRatesContent(id = Uuid("2026-01-01"), rates = mapOf("usd" to 1.0, "eur" to 0.5))

    assertThat(convert(RawMoney(1000), eur, usd, rates)).isCloseTo(20.0, within(1e-9))
    assertThat(convert(RawMoney(1000), usd, eur, rates)).isCloseTo(5.0, within(1e-9))
    assertThat(convert(RawMoney(1000), eur, eur, null)).isEqualTo(10.0)
    assertThat(convert(RawMoney(1000), xxx, usd, rates)).isNull()
    assertThat(convert(RawMoney(1000), eur, usd, null)).isNull()
  }

  @Test
  fun `one dimension sorted by value, not specified last`() {
    val accounts = listOf(
      slice(account("Счёт 1", usd, "Владелец 1"), 10.0),
      slice(account("Счёт 2", usd, " "), 100.0),
      slice(account("Счёт 3", eur, "Владелец 2"), 30.0),
      slice(account("Счёт 4", eur, "Владелец 1"), 5.0),
    )

    val root = buildSlices(accounts, listOf(SliceDimension.Owner)) { names.getValue(it) }

    assertThat(root.value).isEqualTo(145.0)
    assertThat(root.children.map { it.key }).containsExactly("Владелец 2", "Владелец 1", SLICE_NOT_SPECIFIED)
    assertThat(root.children.map { it.value }).containsExactly(30.0, 15.0, 100.0)
    assertThat(root.children[1].accounts.map { it.account.name }).containsExactly("Счёт 1", "Счёт 4")
  }

  @Test
  fun `sums keep the sign and skip accounts without a rate`() {
    val accounts = listOf(
      slice(account("Счёт 1", usd, null, "Банк А"), 50.0),
      slice(account("Счёт 2", usd, null, "Банк А"), -80.0),
      slice(account("Счёт 3", xxx, null, "Банк Б"), null),
      slice(account("Счёт 4", eur, null, "Банк Б"), 20.0),
    )

    val root = buildSlices(accounts, listOf(SliceDimension.Group(bank))) { names.getValue(it) }

    assertThat(root.value).isEqualTo(-10.0)
    assertThat(root.shape()).containsExactly(entry("Банк Б", 20.0), entry("Банк А", -30.0))
    assertThat(root.children[0].accounts).hasSize(2)
  }

  @Test
  fun `several dimensions make a tree`() {
    val accounts = listOf(
      slice(account("Счёт 1", usd, null, "Банк А"), 10.0),
      slice(account("Счёт 2", eur, null, "Банк А"), 20.0),
      slice(account("Счёт 3", usd, null, "Банк Б", "Банк А"), 5.0),
      slice(account("Счёт 4", usd), 1.0),
    )

    val root = buildSlices(accounts, listOf(SliceDimension.Group(bank), SliceDimension.Currency)) { names.getValue(it) }

    assertThat(root.shape()).isEqualTo(
      mapOf(
        "Банк А" to mapOf("Валюта 2" to 20.0, "Валюта 1" to 15.0),
        SLICE_NOT_SPECIFIED to mapOf("Валюта 1" to 1.0),
      )
    )
    assertThat(root.shape().keys).containsExactly("Банк А", SLICE_NOT_SPECIFIED)
  }

  @Test
  fun `group which does not apply gives not specified`() {
    val budgetOnly = bank.copy(accountKinds = setOf(AccountKind.BUDGET))
    val accounts = listOf(slice(account("Счёт 1", usd, null, "Банк А"), 10.0))

    val root = buildSlices(accounts, listOf(SliceDimension.Group(budgetOnly))) { names.getValue(it) }

    assertThat(root.children.map { it.key }).containsExactly(SLICE_NOT_SPECIFIED)
  }

  private fun entry(key: String, value: Any) = org.assertj.core.api.Assertions.entry(key, value)
}
