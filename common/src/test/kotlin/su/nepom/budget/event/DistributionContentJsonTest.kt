package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class DistributionContentJsonTest {
  private val rub = Uuid("rub")
  private val kzt = Uuid("kzt")

  @Test
  fun `all rules survive json round trip`() {
    val content = DistributionContent(
      id = Uuid("1"),
      date = LocalDate(2026, 12, 6),
      title = "12-26",
      baseCurrency = CurrencyId(rub),
      sourceArticle = "Source",
      rates = listOf(Rate(kzt, 0.1692, RateSource.MANUAL)),
      pools = listOf(Pool("Main", amounts = mapOf(rub to RawMoney(100)))),
      sections = listOf(
        Section(
          "A", "Main", rows = listOf(
            Row("a", FixedRule(mapOf(rub to RawMoney(1)))),
            Row("b", TotalRule(RawMoney(3000), mapOf(rub to RawMoney(1500)), kzt), temporary = true),
            Row("c", PercentRule(10.0, restCurrency = rub)),
            Row("d", ShareRule(80.0, restCurrency = rub)),
            Row("e", ShortageOfRule("Main", RawMoney(5))),
          )
        ),
        Section("Debts", "Main", SectionKind.DEBTS, listOf(Row("f", DebtRule))),
      ),
      transfers = listOf(Transfer("a", rub, RawMoney(1), kzt, RawMoney(6))),
      transactions = listOf(Uuid("t1")),
    )
    val string = Json.encodeToString(content as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(content)
  }
}
