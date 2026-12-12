package su.nepom.budget.db.sqlite

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.DistributionContent
import su.nepom.budget.event.Pool
import su.nepom.budget.event.Rate
import su.nepom.budget.event.RateSource
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.DistributionDataException
import su.nepom.budget.utils.distributionRates
import su.nepom.budget.utils.loadDistributionData
import kotlin.time.Duration.Companion.hours

internal class DistributionDataTest : AbstractDbTest() {
  private val rub = createCurrency("rub", "rubles")
  private val kzt = createCurrency("kzt", "tenge")
  private val zone = TimeZone.UTC
  private val date = LocalDate(2026, 12, 6)

  private val moneyRub = createAccount("money", rub, AccountKind.MONEY)
  private val moneyKzt = createAccount("money kzt", kzt, AccountKind.MONEY)
  private val sourceRub = createAccount("Source", rub, AccountKind.BUDGET)
  private val sourceKzt = createAccount("Source", kzt, AccountKind.BUDGET)
  private val lenaRub = createAccount("Lena", rub, AccountKind.BUDGET).copy(coverOverspend = true)
  private val exchangeRub = createAccount("Exchange rub", rub, AccountKind.BUDGET).copy(pairCurrency = kzt.id)
  private val exchangeKzt = createAccount("Exchange kzt", kzt, AccountKind.BUDGET).copy(pairCurrency = rub.id)

  private fun save(day: LocalDate, vararg items: Pair<AccountContent, Int>) =
    createTransaction(*items).copy(date = day.atStartOfDayIn(zone) + 12.hours)
      .also { session.transactionDao.save(it) }

  private fun document(vararg pools: Pool) = DistributionContent(
    id = Uuid("doc"),
    date = date,
    title = "12-26",
    baseCurrency = rub.id,
    sourceArticle = "Source",
    pools = pools.toList(),
  )

  @BeforeEach
  fun createAccounts() {
    session.save(rub, kzt, moneyRub, moneyKzt,sourceRub, sourceKzt, lenaRub, exchangeRub, exchangeKzt)
    session.commit()
  }

  @Test
  fun `articles are budget accounts grouped by name`() {
    val data = session.loadDistributionData(date, timeZone = zone)

    assertThat(data.article("Source")!!.accounts.map { it.currency.uuid })
      .containsExactlyInAnyOrder(rub.id.uuid, kzt.id.uuid)
    assertThat(data.article("Lena")!!.coverOverspend).isTrue()
    assertThat(data.article("Source")!!.coverOverspend).isFalse()
    assertThat(data.article("money")).isNull()
  }

  @Test
  fun `two accounts of an article in one currency are an error`() {
    session.save(createAccount("Lena", rub, AccountKind.BUDGET).copy(
      id = su.nepom.budget.model.AccountId(su.nepom.budget.model.AccountCode("Lena other")),
    ))
    session.commit()

    assertThatThrownBy { session.loadDistributionData(date, timeZone = zone) }
      .isInstanceOf(DistributionDataException::class.java)
      .hasMessageContaining("Lena")
  }

  @Test
  fun `rests are taken at the end of the date and without transactions of the document`() {
    save(date.minus(1, DateTimeUnit.DAY), moneyRub to 1000, sourceRub to 1000)
    val own = save(date, moneyRub to -300, sourceRub to -300)
    save(date.plus(1, DateTimeUnit.DAY), moneyRub to 5000, sourceRub to 5000)
    session.commit()

    val all = session.loadDistributionData(date, timeZone = zone)
    val withoutOwn = session.loadDistributionData(date, setOf(own.id.uuid), zone)

    assertThat(all.rests[sourceRub.id]).isEqualTo(RawMoney(700))
    assertThat(withoutOwn.rests[sourceRub.id]).isEqualTo(RawMoney(1000))
  }

  @Test
  fun `default pools subtract manual pools from the source rest`() {
    save(date, moneyRub to 10_000, sourceRub to 10_000)
    save(date, moneyKzt to 700, sourceKzt to 700)
    session.commit()
    val data = session.loadDistributionData(date, timeZone = zone)
    val manual = Pool("Over", manual = true, amounts = mapOf(rub.id.uuid to RawMoney(2_500)))

    val pools = data.defaultPools(document(Pool("Main"), manual))

    assertThat(pools[0].amounts).isEqualTo(mapOf(rub.id.uuid to RawMoney(7_500), kzt.id.uuid to RawMoney(700)))
    assertThat(pools[1]).isEqualTo(manual)
  }

  @Test
  fun `internal rate is taken from exchange accounts, external one if there is none`() {
    save(date, moneyKzt to 59_100, exchangeKzt to 59_100)
    save(date, moneyRub to -10_000, exchangeRub to -10_000)
    session.commit()
    val data = session.loadDistributionData(date, timeZone = zone)
    val external = CurrenciesExchangeRatesContent(Uuid("2026-12-06"), mapOf("rub" to 90.0, "kzt" to 500.0))

    val rates = session.distributionRates(data, rub.id, external)
    assertThat(rates).hasSize(1)
    assertThat(rates.single().rate.source).isEqualTo(RateSource.INTERNAL)
    assertThat(rates.single().rate.value).isEqualTo(0.1692, org.assertj.core.data.Offset.offset(0.00001))
    // 1 kzt = 90 / 500 rub
    assertThat(rates.single().external).isEqualTo(0.18, org.assertj.core.data.Offset.offset(0.00001))
  }

  @Test
  fun `external rate is used if exchange accounts are empty, manual rate is kept`() {
    val data = session.loadDistributionData(date, timeZone = zone)
    val external = CurrenciesExchangeRatesContent(Uuid("2026-12-06"), mapOf("rub" to 90.0, "kzt" to 500.0))

    val rate = session.distributionRates(data, rub.id, external).single().rate
    assertThat(rate.source).isEqualTo(RateSource.EXTERNAL)
    assertThat(rate.value).isEqualTo(0.18, org.assertj.core.data.Offset.offset(0.00001))

    val manual = Rate(kzt.id.uuid, 0.2, RateSource.MANUAL)
    assertThat(session.distributionRates(data, rub.id, external, listOf(manual)).single().rate).isEqualTo(manual)
    assertThat(session.distributionRates(data, rub.id, external, listOf(manual), keepManual = false).single().rate.source)
      .isEqualTo(RateSource.EXTERNAL)
    assertThat(session.distributionRates(data, rub.id, null)).isEmpty()
  }
}
