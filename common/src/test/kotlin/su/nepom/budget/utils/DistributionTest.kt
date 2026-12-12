package su.nepom.budget.utils

import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.event.DebtRule
import su.nepom.budget.event.DistributionContent
import su.nepom.budget.event.FixedRule
import su.nepom.budget.event.PercentRule
import su.nepom.budget.event.Pool
import su.nepom.budget.event.Rate
import su.nepom.budget.event.RateSource
import su.nepom.budget.event.Row
import su.nepom.budget.event.Section
import su.nepom.budget.event.SectionKind
import su.nepom.budget.event.ShareRule
import su.nepom.budget.event.ShortageOfRule
import su.nepom.budget.event.TotalRule
import su.nepom.budget.event.Transfer
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class DistributionTest {
  private val rub = Uuid("rub")
  private val kzt = Uuid("kzt")
  private val digits = mapOf(rub to 2, kzt to 0)
  private val rates = listOf(Rate(kzt, 0.1692, RateSource.MANUAL))

  private fun money(vararg amounts: Pair<Uuid, Long>) = amounts.associate { it.first to RawMoney(it.second) }

  private fun calc(
    pools: List<Pool>,
    sections: List<Section>,
    articles: List<ArticleRest> = emptyList(),
  ) = calculateDistribution(
    DistributionInput(
      DistributionContent(
        id = Uuid("doc"),
        date = LocalDate(2026, 12, 6),
        title = "12-26",
        baseCurrency = CurrencyId(rub),
        sourceArticle = "Source",
        rates = rates,
        pools = pools,
        sections = sections,
      ),
      digits,
      articles,
    )
  )

  private fun Section.row(index: Int = 0) = rows[index]

  @Test
  fun `currency is used if it has any amount in the document`() {
    val usd = Uuid("usd")
    val eur = Uuid("eur")
    val gel = Uuid("gel")
    val used = usedCurrencies(
      pools = listOf(Pool("Main", amounts = money(rub to 100, usd to 0))),
      sections = listOf(Section("S", "Main", rows = listOf(Row("a", FixedRule(money(kzt to 5)))))),
      transfers = emptyList(),
      sourceRests = money(eur to -1, gel to 0),
    )
    assertThat(used).containsExactlyInAnyOrder(rub, kzt, eur)
  }

  @Test
  fun `total is split into fixed part and the rest in another currency`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 10_000_00))),
      listOf(
        Section("S", "Main", rows = listOf(Row("Lena", TotalRule(RawMoney(30_000_00), money(rub to 15_000_00), kzt))))
      ),
    )
    // 15 000 rub / 0.1692 = 88 652.48 tenge
    assertThat(result.sections.single().row().result).isEqualTo(money(rub to 15_000_00, kzt to 88_652))
  }

  @Test
  fun `percent of the pool is rounded together to the exact sum`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 100_001))),
      listOf(
        Section(
          "S", "Main", rows = listOf(
            Row("a", ShareRule(10.0, restCurrency = rub)),
            Row("b", ShareRule(80.0, restCurrency = rub)),
            Row("c", ShareRule(2.0, restCurrency = rub)),
            Row("d", ShareRule(8.0, restCurrency = rub)),
          )
        )
      ),
    )
    val amounts = result.sections.single().rows.map { it.result.getValue(rub).value }
    assertThat(amounts).containsExactly(10_000L, 80_001L, 2_000L, 8_000L)
    assertThat(result.unallocatedBase.getValue("Main")).isEqualTo(RawMoney.ZERO)
    assertThat(result.warnings).isEmpty()
  }

  @Test
  fun `shares not summing to 100 give a warning`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 1000))),
      listOf(Section("S", "Main", rows = listOf(Row("a", ShareRule(50.0, restCurrency = rub))))),
    )
    assertThat(result.sections.single().row().result).isEqualTo(money(rub to 500))
    assertThat(result.warnings).hasSize(1)
  }

  @Test
  fun `percent is taken from the whole pool`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 100_000_00))),
      listOf(
        Section(
          "S", "Main", rows = listOf(
            Row("fixed", FixedRule(money(rub to 30_000_00))),
            Row("reserve", PercentRule(10.0, restCurrency = rub)),
          )
        )
      ),
    )
    assertThat(result.sections.single().row(1).result).isEqualTo(money(rub to 10_000_00))
    assertThat(result.unallocated.getValue("Main")).isEqualTo(money(rub to 60_000_00))
  }

  @Test
  fun `shortage of the main pool is covered from the manual pool`() {
    val result = calc(
      listOf(
        Pool("Main", amounts = money(rub to 1000_00)),
        Pool("Over", manual = true, amounts = money(rub to 2000_00)),
      ),
      listOf(
        Section("Main", "Main", rows = listOf(Row("expense", FixedRule(money(rub to 1500_00))))),
        Section(
          "Over", "Over", rows = listOf(
            Row("", ShortageOfRule("Main")),
            Row("rest", ShareRule(100.0, restCurrency = rub)),
          )
        ),
      ),
    )
    assertThat(result.sections[1].row(0).result).isEqualTo(money(rub to 500_00))
    assertThat(result.sections[1].row(1).result).isEqualTo(money(rub to 1500_00))
    assertThat(result.unallocated.getValue("Main")).isEmpty()
    assertThat(result.unallocated.getValue("Over")).isEmpty()
    assertThat(result.transfers).isEmpty()
  }

  @Test
  fun `source money is exchanged to cover a minus in another currency`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 1000_00))),
      listOf(Section("S", "Main", rows = listOf(Row("a", FixedRule(money(kzt to 1000)))))),
    )
    assertThat(result.unallocated.getValue("Main")).isEqualTo(money(rub to 1000_00, kzt to -1000))
    // 1000 tenge = 169.20 rub
    assertThat(result.transfers).containsExactly(Transfer("Source", rub, RawMoney(169_20), kzt, RawMoney(1000)))
    assertThat(result.warnings).isEmpty()
  }

  @Test
  fun `missing money for a minus gives a warning`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(kzt to -1000))),
      emptyList(),
    )
    assertThat(result.transfers).isEmpty()
    assertThat(result.warnings).hasSize(1)
  }

  @Test
  fun `debt is covered in the currency with the minus and then the minus is removed by a transfer`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 1_000_000_00, kzt to 0))),
      listOf(Section("Debts", "Main", SectionKind.DEBTS)),
      listOf(ArticleRest("Lena", true, money(rub to 5000_00, kzt to -100_000))),
    )
    val debt = result.sections.single().row()
    assertThat(debt.rule).isEqualTo(DebtRule)
    assertThat(debt.article).isEqualTo("Lena")
    assertThat(debt.result).isEqualTo(money(kzt to 70_449))
    // 5000 rub is all that is left for the rest minus of 29 551 tenge
    assertThat(result.unallocated.getValue("Main")[kzt]).isEqualTo(RawMoney(-70_449))
    // the second transfer is for the source: the debt is paid in tenge, but the money is in rubles
    assertThat(result.transfers).containsExactly(
      Transfer("Lena", rub, RawMoney(5000_00), kzt, RawMoney(29_551)),
      Transfer("Source", rub, RawMoney(11_919_97), kzt, RawMoney(70_449)),
    )
  }

  @Test
  fun `articles without the flag have no debts`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 1000_00))),
      emptyList(),
      listOf(ArticleRest("Lena", false, money(rub to -100_00))),
    )
    assertThat(result.sections).isEmpty()
    assertThat(result.transfers).isEmpty()
  }

  @Test
  fun `debts section is created if the document has none`() {
    val result = calc(
      listOf(Pool("Main", amounts = money(rub to 1000_00))),
      emptyList(),
      listOf(ArticleRest("Lena", true, money(rub to -100_00))),
    )
    val section = result.sections.single()
    assertThat(section.kind).isEqualTo(SectionKind.DEBTS)
    assertThat(section.pool).isEqualTo("Main")
    assertThat(section.row().result).isEqualTo(money(rub to 100_00))
    assertThat(result.unallocated.getValue("Main")).isEqualTo(money(rub to 900_00))
  }
}
