package su.nepom.budget.utils

import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.ByDateCoverageRule
import su.nepom.budget.event.CoverageRule
import su.nepom.budget.event.DepositInfo
import su.nepom.budget.event.CoveragePoolContent
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.CoverageScheduleRow
import su.nepom.budget.event.ImmediateCoverageRule
import su.nepom.budget.event.NotNeededCoverageRule
import su.nepom.budget.event.ScheduleCoverageRule
import su.nepom.budget.event.SpreadCoverageRule
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import java.math.BigDecimal
import java.math.RoundingMode

class CoverageTest {
  private val today = LocalDate(2026, 12, 13)
  private val c1 = CurrencyId(Uuid("c1"))
  private val c2 = CurrencyId(Uuid("c2"))
  private val c3 = CurrencyId(Uuid("c3"))

  private val c4 = CurrencyId(Uuid("c4"))

  // 1 unit of c2 = 2 units of c1, 1 unit of c4 = 4 units of c1; c3 has no rate
  private val converter = MoneyConverter { amount, from, to ->
    val rates = mapOf(c1 to BigDecimal.ONE, c2 to BigDecimal(2), c4 to BigDecimal(4))
    if (from == to) return@MoneyConverter amount
    val rateFrom = rates[from] ?: return@MoneyConverter null
    val rateTo = rates[to] ?: return@MoneyConverter null
    RawMoney(BigDecimal(amount.value).multiply(rateFrom).divide(rateTo, 0, RoundingMode.HALF_UP).longValueExact())
  }

  private val countryGroup = TagGroupContent(Uuid("g1"), "Страна", listOf("Страна 1", "Страна 2"))
  private val bankGroup = TagGroupContent(Uuid("g2"), "Банк", listOf("Банк А", "Банк Б", "Наличные"))

  private fun account(name: String, kind: AccountKind, currency: CurrencyId = c1, tags: Set<String> = emptySet()) =
    AccountContent(AccountId(Uuid(name)), name, "", currency, kind, tags, 0)

  private fun money(name: String, currency: CurrencyId = c1, tags: Set<String> = emptySet()) =
    account(name, AccountKind.MONEY, currency, tags)

  private fun budget(name: String, currency: CurrencyId = c1, priority: Int = 0) =
    account(name, AccountKind.BUDGET, currency).copy(coveragePriority = priority)

  private fun pool(name: String, rule: CoverageRule, vararg accounts: AccountContent, tags: Set<String> = emptySet()) =
    CoveragePoolContent(Uuid(name), name, accounts.map { it.id }, rule, tags)

  private fun deposit(account: AccountContent, name: String, rest: Long, from: LocalDate?, early: Boolean = false,
    free: Boolean = false) =
    SubaccountContent(Uuid(name), account.id, name, RawMoney(rest),
      deposit = from?.let { DepositInfo(it, earlyWithdrawal = early, freeWithdrawal = free) })

  @Test
  fun `automatic subaccount is the money which is not on deposits`() {
    val card = money("Счёт 1")
    val auto = SubaccountContent(Uuid("auto"), card.id, "Карта", RawMoney(0), autoRest = true)
    val result = calculate(
      mapOf(card to 300L),
      subaccounts = listOf(deposit(card, "Вклад 1", 100, LocalDate(2027, 3, 1)), auto),
    )
    assertThat(result.money.map { Triple(it.subaccount?.name, it.availableFrom, it.amount) }).containsExactlyInAnyOrder(
      Triple("Карта", today, RawMoney(200)),
      Triple("Вклад 1", LocalDate(2027, 3, 1), RawMoney(100)),
    )
    assertThat(result.warnings).isEmpty()
  }

  @Test
  fun `money of a deposit with free withdrawal is available today`() {
    val card = money("Счёт 1")
    val result = calculate(
      mapOf(card to 100L),
      subaccounts = listOf(deposit(card, "Вклад 1", 100, LocalDate(2027, 3, 1), free = true)),
    )
    assertThat(result.money.map { it.availableFrom }).containsExactly(today)
    assertThat(result.warnings).isEmpty()
  }

  @Test
  fun `deposit with a passed end date gives a warning`() {
    val card = money("Счёт 1")
    val deposit = deposit(card, "Вклад 1", 100, LocalDate(2026, 12, 1))
    val result = calculate(mapOf(card to 100L), subaccounts = listOf(deposit))
    assertThat(result.money.map { it.availableFrom }).containsExactly(today)
    assertThat(result.warnings).containsExactly(CoverageWarning.DepositExpired(card, deposit))
  }

  private fun calculate(
    rests: Map<AccountContent, Long>,
    pools: List<CoveragePoolContent> = emptyList(),
    subaccounts: List<SubaccountContent> = emptyList(),
    target: CurrencyId = c1,
  ) = calculateCoverage(
    CoverageInput(
      today = today,
      accounts = rests.map { (account, rest) -> CoverageAccount(account, RawMoney(rest)) },
      subaccounts = subaccounts,
      pools = pools,
      tagGroups = listOf(countryGroup, bankGroup),
      targetCurrency = target,
      converter = converter,
    )
  )

  private fun CoverageResult.gap(variant: CoverageVariant) = variants.getValue(variant)!!.gapInTarget

  @Test
  fun `example 1 - deposit covers the vacation, early withdrawal closes the gap`() {
    val card = money("Карта")
    val current = budget("Текущее")
    val vacation = budget("Отпуск")
    val result = calculate(
      rests = mapOf(card to 300, current to 150, vacation to 150),
      pools = listOf(pool("Отпуск", ByDateCoverageRule(LocalDate(2027, 4, 1)), vacation)),
      subaccounts = listOf(deposit(card, "Вклад 1", 200, LocalDate(2027, 3, 1), early = true)),
    )
    // then
    assertThat(result.gap(CoverageVariant.STRICT)).isEqualTo(RawMoney(50))
    assertThat(result.gap(CoverageVariant.STRICT_EARLY)).isEqualTo(RawMoney(0))
    assertThat(result.gap(CoverageVariant.EXCHANGE)).isEqualTo(RawMoney(50))
    assertThat(result.gap(CoverageVariant.EXCHANGE_EARLY)).isEqualTo(RawMoney(0))
    assertThat(result.gapGroups).hasSize(1)
    val group = result.gapGroups.single()
    assertThat(group.needs.map { it.account }).containsExactly(current)
    assertThat(group.money.map { it.subaccount }).containsExactly(null)
    assertThat(group.needAmount).isEqualTo(RawMoney(150))
    assertThat(group.moneyAmount).isEqualTo(RawMoney(100))
    assertThat(group.shortage).isEqualTo(RawMoney(50))
  }

  @Test
  fun `example 2 - tags limit the money of a pool`() {
    val account1 = money("Счёт 1", tags = setOf("Страна 1"))
    val account2 = money("Счёт 2", tags = setOf("Страна 2"))
    val current = budget("Текущее")
    val cushion = budget("Подушка")
    val result = calculate(
      rests = mapOf(account1 to 100, account2 to 50, current to 70, cushion to 80),
      pools = listOf(pool("Подушка", ImmediateCoverageRule, cushion, tags = setOf("Страна 2"))),
    )
    // then
    val strict = result.variants.getValue(CoverageVariant.STRICT)!!
    assertThat(strict.gap).isEqualTo(mapOf(c1 to RawMoney(30)))
    assertThat(strict.free).isEqualTo(mapOf(c1 to RawMoney(30)))
    val group = result.gapGroups.single()
    assertThat(group.needs.map { it.account }).containsExactly(cushion)
    assertThat(group.money.map { it.account }).containsExactly(account2)
    assertThat(group.shortage).isEqualTo(RawMoney(30))
  }

  @Test
  fun `needs sharing money are one group, separate shortages are separate groups`() {
    val accountX = money("Счёт X", tags = setOf("Банк А"))
    val accountY = money("Счёт Y", tags = setOf("Банк Б"))
    val accountZ = money("Счёт Z", c2)
    val needA = budget("Статья A")
    val needB = budget("Статья B")
    val needC = budget("Статья C", c2)
    val result = calculate(
      rests = mapOf(accountX to 50, accountY to 10, accountZ to 5, needA to 80, needB to 50, needC to 20),
      pools = listOf(
        pool("A", ImmediateCoverageRule, needA, tags = setOf("Банк А")),
        pool("B", ImmediateCoverageRule, needB, tags = setOf("Банк А", "Банк Б")),
      ),
    )
    // then
    assertThat(result.gapGroups).hasSize(2)
    val first = result.gapGroups.single { it.currency == c1 }
    // both have the same level, the shortage can be split between them in any way
    assertThat((first.needs.map { it.account } + first.covered.map { it.account })).containsExactlyInAnyOrder(needA, needB)
    assertThat(first.needs.sumOf { it.shortage.value }).isEqualTo(70)
    assertThat(first.money.map { it.account }).containsExactlyInAnyOrder(accountX, accountY)
    assertThat(first.shortage).isEqualTo(RawMoney(70))
    val second = result.gapGroups.single { it.currency == c2 }
    assertThat(second.needs.map { it.account }).containsExactly(needC)
    assertThat(second.shortage).isEqualTo(RawMoney(15))
  }

  @Test
  fun `overspend goes to the needs of a lower priority, covered ones are shown apart`() {
    val card = money("Карта")
    val current = budget("Текущее")
    val fun1 = budget("Развлечения", priority = 1)
    val other = budget("Другое")
    val result = calculate(mapOf(card to 100, current to 80, fun1 to 70, other to -50))
    // then
    assertThat(result.gap(CoverageVariant.STRICT)).isEqualTo(RawMoney(50))
    val group = result.gapGroups.single()
    assertThat(group.needs).containsExactly(CoverageGapNeed(result.needs.single { it.account == fun1 }, RawMoney(50)))
    assertThat(group.covered.map { it.account }).containsExactly(current)
    assertThat(group.needAmount).isEqualTo(RawMoney(150))
    assertThat(group.moneyAmount).isEqualTo(RawMoney(100))
    assertThat(group.shortage).isEqualTo(RawMoney(50))
  }

  @Test
  fun `with the same priority all needs of the currency are in the gap`() {
    val card = money("Карта")
    val current = budget("Текущее")
    val fun1 = budget("Развлечения")
    val result = calculate(mapOf(card to 100, current to 80, fun1 to 70))
    // then
    val group = result.gapGroups.single()
    // one node of the flow, the shortage is split by the amounts
    assertThat(group.needs.map { it.account to it.shortage }).containsExactlyInAnyOrder(
      current to RawMoney(26),
      fun1 to RawMoney(24),
    )
    assertThat(group.covered).isEmpty()
    assertThat(group.shortage).isEqualTo(RawMoney(50))
  }

  @Test
  fun `money of an important need is moved so that a less important need is covered too`() {
    val accountA = money("Счёт A", tags = setOf("Банк А"))
    val accountB = money("Счёт B", tags = setOf("Банк Б"))
    val current = budget("Текущее")
    val fun1 = budget("Развлечения", priority = 1)
    val result = calculate(
      rests = mapOf(accountA to 50, accountB to 50, current to 50, fun1 to 50),
      pools = listOf(pool("Развлечения", ImmediateCoverageRule, fun1, tags = setOf("Банк А"))),
    )
    // then
    assertThat(result.gap(CoverageVariant.STRICT)).isEqualTo(RawMoney(0))
    assertThat(result.gapGroups).isEmpty()
  }

  @Test
  fun `three levels - the shortage goes to the least important, a need below the level is in needs`() {
    val card = money("Карта")
    val first = budget("Первое")
    val second = budget("Второе", priority = 1)
    val third = budget("Третье", priority = 2)
    val result = calculate(mapOf(card to 100, first to 40, second to 50, third to 30))
    // then
    val group = result.gapGroups.single()
    assertThat(group.needs.map { it.account to it.shortage }).containsExactly(third to RawMoney(20))
    assertThat(group.covered.map { it.account }).containsExactly(first, second)
    assertThat(group.shortage).isEqualTo(RawMoney(20))

    val equal = calculate(mapOf(card to 50, first to 40, second to 50, third to 30)).gapGroups.single()
    assertThat(equal.needs.map { it.account to it.shortage }).containsExactly(
      second to RawMoney(40),
      third to RawMoney(30),
    )
    assertThat(equal.covered.map { it.account }).containsExactly(first)
    assertThat(equal.shortage).isEqualTo(RawMoney(70))
  }

  @Test
  fun `with the same priority earlier needs are covered first`() {
    val card = money("Карта")
    val current = budget("Текущее")
    val cushion = budget("Подушка")
    val result = calculate(
      rests = mapOf(card to 100, current to 80, cushion to 120),
      pools = listOf(pool("Подушка", SpreadCoverageRule(1, 10, 2), cushion)),
    )
    // then: the parts of the cushion are needed on 10-01-2027 and 10-02-2027
    val group = result.gapGroups.single()
    assertThat(group.covered.map { it.account }).containsExactly(current)
    assertThat(group.needs.map { it.account to it.date }).containsExactly(
      cushion to LocalDate(2027, 1, 10),
      cushion to LocalDate(2027, 2, 10),
    )
    assertThat(group.shortage).isEqualTo(RawMoney(100))
  }

  @Test
  fun `later needs covered by money of a later date are not in the shortage`() {
    val card = money("Карта")
    val deposit = deposit(card, "Вклад", 120, LocalDate(2027, 2, 1))
    val cushion = budget("Подушка")
    val result = calculate(
      rests = mapOf(card to 170, cushion to 180),
      pools = listOf(pool("Подушка", SpreadCoverageRule(1, 10, 3), cushion)),
      subaccounts = listOf(deposit),
    )
    // then: 50 of today is for January (60 needed), the deposit from 01-02 covers February and March
    val group = result.gapGroups.single()
    assertThat(group.needs.map { it.date to it.shortage }).containsExactly(LocalDate(2027, 1, 10) to RawMoney(10))
    assertThat(group.covered).isEmpty()
    assertThat(group.shortage).isEqualTo(RawMoney(10))
  }

  @Test
  fun `debt is covered before budget accounts`() {
    val card = money("Карта")
    val credit = money("Кредитка")
    val current = budget("Текущее")
    val result = calculate(mapOf(card to 100, credit to -30, current to 100))
    // then
    assertThat(result.needs.single { it.kind == CoverageNeedKind.DEBT }.priority).isEqualTo(DEBT_COVERAGE_PRIORITY)
    val group = result.gapGroups.single()
    assertThat(group.needs.map { it.account }).containsExactly(current)
    assertThat(group.covered.map { it.account }).containsExactly(credit)
    assertThat(group.shortage).isEqualTo(RawMoney(30))
  }

  @Test
  fun `priority is above the date`() {
    val card = money("Карта")
    val cushion = budget("Подушка")
    val current = budget("Текущее", priority = 1)
    val result = calculate(
      rests = mapOf(card to 100, cushion to 100, current to 100),
      pools = listOf(pool("Подушка", ByDateCoverageRule(LocalDate(2027, 3, 1)), cushion)),
    )
    // then
    val group = result.gapGroups.single()
    assertThat(group.needs.map { it.account }).containsExactly(current)
    assertThat(group.covered.map { it.account }).containsExactly(cushion)
    assertThat(group.shortage).isEqualTo(RawMoney(100))
  }

  @Test
  fun `excluded budget account has no needs and no warnings`() {
    val card = money("Карта")
    val invest = budget("Инвестиции").copy(excludeFromCoverage = true)
    val lost = budget("Потери").copy(excludeFromCoverage = true)
    val current = budget("Текущее")
    val result = calculate(
      rests = mapOf(card to 100, invest to 500, lost to -20, current to 100),
      pools = listOf(pool("1", ImmediateCoverageRule, invest), pool("2", ImmediateCoverageRule, invest)),
    )
    // then
    assertThat(result.needs.map { it.account }).containsExactly(current)
    assertThat(result.warnings).isEmpty()
    assertThat(result.gapGroups).isEmpty()
  }

  @Test
  fun `debt is a need of today in a gap group`() {
    val card = money("Карта")
    val credit = money("Кредитка")
    val result = calculate(mapOf(card to 10, credit to -30))
    // then
    val group = result.gapGroups.single()
    assertThat(group.needs.map { it.kind }).containsExactly(CoverageNeedKind.DEBT)
    assertThat(group.shortage).isEqualTo(RawMoney(20))
  }

  @Test
  fun `rounding in exchange does not make a gap bigger than without exchange`() {
    val card = money("Карта")
    val cushion = budget("Подушка")
    // in c4 every part of 2 is 1 (0.5 rounded up), the money of 6 is 2 (1.5 rounded up)
    val result = calculate(
      rests = mapOf(card to 6, cushion to 6),
      pools = listOf(pool("Подушка", SpreadCoverageRule(1, 10, 3), cushion)),
      target = c4,
    )
    // then
    assertThat(result.gap(CoverageVariant.STRICT)).isEqualTo(RawMoney(0))
    assertThat(result.gap(CoverageVariant.EXCHANGE)).isEqualTo(RawMoney(0))
    assertThat(result.variants.getValue(CoverageVariant.EXCHANGE)!!.gap).isEmpty()
  }

  @Test
  fun `budget is covered when money is enough`() {
    val card = money("Карта")
    val current = budget("Текущее")
    val result = calculate(mapOf(card to 100, current to 100))
    // then
    assertThat(result.gapGroups).isEmpty()
    CoverageVariant.entries.forEach { assertThat(result.gap(it)).isEqualTo(RawMoney(0)) }
  }

  @Test
  fun `spread splits every account of the pool, the remainder goes to the last part`() {
    val cushion1 = budget("Подушка 1", c1)
    val cushion2 = budget("Подушка 2", c2)
    val result = calculate(
      rests = mapOf(cushion1 to 1205, cushion2 to 600),
      pools = listOf(pool("Подушка", SpreadCoverageRule(afterMonths = 1, day = 10, months = 12), cushion1, cushion2)),
    )
    // then
    val needs1 = result.needs.filter { it.account == cushion1 }
    assertThat(needs1).hasSize(12)
    assertThat(needs1.first().date).isEqualTo(LocalDate(2027, 1, 10))
    assertThat(needs1.last().date).isEqualTo(LocalDate(2027, 12, 10))
    assertThat(needs1.dropLast(1).map { it.amount }).allMatch { it == RawMoney(100) }
    assertThat(needs1.last().amount).isEqualTo(RawMoney(105))
    val needs2 = result.needs.filter { it.account == cushion2 }
    assertThat(needs2.map { it.amount }).hasSize(12).allMatch { it == RawMoney(50) }
  }

  @Test
  fun `spread starts the same month before the day`() {
    val cushion = budget("Подушка")
    val input = CoverageInput(
      today = LocalDate(2026, 12, 5),
      accounts = listOf(CoverageAccount(cushion, RawMoney(30))),
      subaccounts = emptyList(),
      pools = listOf(pool("Подушка", SpreadCoverageRule(1, 10, 3), cushion)),
      tagGroups = emptyList(),
      targetCurrency = c1,
      converter = converter,
    )
    // then
    assertThat(calculateCoverage(input).needs.map { it.date })
      .containsExactly(LocalDate(2027, 1, 10), LocalDate(2027, 2, 10), LocalDate(2027, 3, 10))
  }

  @Test
  fun `spread part before today is needed today`() {
    val cushion = budget("Подушка")
    val result = calculate(mapOf(cushion to 20), listOf(pool("Подушка", SpreadCoverageRule(0, 10, 2), cushion)))
    // then
    assertThat(result.needs.map { it.date }).containsExactly(today, LocalDate(2027, 1, 10))
  }

  @Test
  fun `dates in the past are today and not needed pools have no needs`() {
    val vacation = budget("Отпуск")
    val investments = budget("Инвестиции")
    val result = calculate(
      rests = mapOf(vacation to 10, investments to 20),
      pools = listOf(
        pool("Отпуск", ByDateCoverageRule(LocalDate(2026, 1, 1)), vacation),
        pool("Инвестиции", NotNeededCoverageRule, investments),
      ),
    )
    // then
    assertThat(result.needs).singleElement().satisfies({
      assertThat(it.account).isEqualTo(vacation)
      assertThat(it.date).isEqualTo(today)
    })
  }

  @Test
  fun `schedule takes the currency of the row first, the rest of the pool goes to the last date`() {
    val vacation1 = budget("Отпуск 1", c1)
    val vacation2 = budget("Отпуск 2", c2)
    val march = LocalDate(2027, 3, 1)
    val june = LocalDate(2027, 6, 1)
    val rule = ScheduleCoverageRule(
      listOf(
        CoverageScheduleRow(june, RawMoney(30), c2),
        // 100 in c1: 60 from the account in c1, then 40 in c1 = 20 in c2
        CoverageScheduleRow(march, RawMoney(100), c1),
      )
    )
    val result = calculate(
      rests = mapOf(vacation1 to 60, vacation2 to 70),
      pools = listOf(pool("Отпуск", rule, vacation1, vacation2)),
    )
    // then
    assertThat(result.needs.map { Triple(it.account, it.date, it.amount) }).containsExactly(
      Triple(vacation1, march, RawMoney(60)),
      Triple(vacation2, march, RawMoney(20)),
      Triple(vacation2, june, RawMoney(30)),
      Triple(vacation2, june, RawMoney(20)),
    )
    assertThat(result.warnings.filterIsInstance<CoverageWarning.NotAccumulated>()).isEmpty()
  }

  @Test
  fun `schedule shows what is not accumulated`() {
    val vacation = budget("Отпуск")
    val rule = ScheduleCoverageRule(
      listOf(
        CoverageScheduleRow(LocalDate(2027, 3, 1), RawMoney(40), c1),
        CoverageScheduleRow(LocalDate(2027, 6, 1), RawMoney(40), c1),
      )
    )
    val result = calculate(mapOf(vacation to 50), listOf(pool("Отпуск", rule, vacation)))
    // then
    assertThat(result.needs.map { it.amount }).containsExactly(RawMoney(40), RawMoney(10))
    assertThat(result.warnings).containsExactly(
      CoverageWarning.NotAccumulated(pool("Отпуск", rule, vacation), c1, RawMoney(30))
    )
  }

  @Test
  fun `schedule row without a rate is not shown as not accumulated`() {
    val vacation = budget("Отпуск")
    val june = LocalDate(2027, 6, 1)
    val rule = ScheduleCoverageRule(listOf(CoverageScheduleRow(june, RawMoney(40), c3)))
    val result = calculate(mapOf(vacation to 50), listOf(pool("Отпуск", rule, vacation)))
    // then
    assertThat(result.warnings).containsExactly(CoverageWarning.NoRate(c3))
    assertThat(result.needs.map { it.date to it.amount }).containsExactly(june to RawMoney(50))
  }

  @Test
  fun `schedule rest less than a minor unit of another currency is covered`() {
    val vacation1 = budget("Отпуск 1", c1)
    val vacation4 = budget("Отпуск 4", c4)
    val june = LocalDate(2027, 6, 1)
    val rule = ScheduleCoverageRule(listOf(CoverageScheduleRow(june, RawMoney(100), c1)))
    // 1 left in c1 is 0.25 in c4
    val result = calculate(mapOf(vacation1 to 99, vacation4 to 10), listOf(pool("Отпуск", rule, vacation1, vacation4)))
    // then
    assertThat(result.warnings).isEmpty()
    assertThat(result.needs.map { it.account to it.amount })
      .containsExactly(vacation1 to RawMoney(99), vacation4 to RawMoney(10))
  }

  @Test
  fun `rates converter rounds half up in minor units of the target currency`() {
    val a = CurrencyContent(CurrencyId(Uuid("a")), "Валюта 1", 2, "AAA")
    val b = CurrencyContent(CurrencyId(Uuid("b")), "Валюта 2", 0, "BBB")
    val rates = CurrenciesExchangeRatesContent(Uuid("2026-12-13"), mapOf("aaa" to 1.0, "bbb" to 3.0))
    val converter = ratesConverter(listOf(a, b), rates)
    // then 1.50 of a = 4.5 of b
    assertThat(converter.convert(RawMoney(150), a.id, b.id)).isEqualTo(RawMoney(5))
    assertThat(converter.convert(RawMoney(3), b.id, a.id)).isEqualTo(RawMoney(100))
    assertThat(converter.convert(RawMoney(3), b.id, b.id)).isEqualTo(RawMoney(3))
    assertThat(ratesConverter(listOf(a, b), null).convert(RawMoney(3), b.id, a.id)).isNull()
    assertThat(ratesConverter(listOf(a), rates).convert(RawMoney(3), b.id, a.id)).isNull()
  }

  @Test
  fun `tags of one group are joined by or, of different groups by and`() {
    val matcher = TagMatcher(listOf(countryGroup, bankGroup))
    // then
    assertThat(matcher.matches(emptySet(), setOf("Банк А"))).isTrue()
    assertThat(matcher.matches(setOf("Банк А", "Банк Б"), setOf("Банк Б", "Страна 1"))).isTrue()
    assertThat(matcher.matches(setOf("Банк А", "Банк Б"), setOf("Наличные"))).isFalse()
    assertThat(matcher.matches(setOf("Страна 1", "Наличные"), setOf("Страна 1", "Наличные"))).isTrue()
    assertThat(matcher.matches(setOf("Страна 1", "Наличные"), setOf("Страна 1", "Банк А"))).isFalse()
    assertThat(matcher.matches(setOf("вклад", "Страна 1"), setOf("Страна 1"))).isFalse()
    assertThat(matcher.matches(setOf("вклад", "Страна 1"), setOf("Страна 1", "вклад"))).isTrue()
  }

  @Test
  fun `pool with countries and a shared tag uses deposits of the country`() {
    val country = TagGroupContent(Uuid("g3"), "Страна", listOf("Страна 1", "Страна 2", "Наличные"))
    val deposit = money("Вклад", c2, setOf("Страна 1", "Банк А"))
    val cushion = budget("Подушка", c2)
    val result = calculateCoverage(
      CoverageInput(
        today = today,
        accounts = listOf(CoverageAccount(deposit, RawMoney(100)), CoverageAccount(cushion, RawMoney(100))),
        subaccounts = emptyList(),
        pools = listOf(pool("Подушка", ImmediateCoverageRule, cushion, tags = setOf("Страна 1", "Страна 2", "Наличные"))),
        tagGroups = listOf(country, bankGroup),
        targetCurrency = c1,
        converter = converter,
      )
    )
    // then
    assertThat(result.gapGroups).isEmpty()
  }

  @Test
  fun `tag in two groups goes to the groups with other chosen tags, hidden groups are not used`() {
    val country = TagGroupContent(Uuid("g3"), "Страна", listOf("Страна 1", "Страна 2", "Наличные"))
    val matcher = TagMatcher(listOf(country, bankGroup))
    // "Страна 1" or "Страна 2" or "Наличные", the bank group gives no condition
    val countries = setOf("Страна 1", "Страна 2", "Наличные")
    assertThat(matcher.matches(countries, setOf("Страна 1", "Банк А"))).isTrue()
    assertThat(matcher.matches(countries, setOf("Наличные"))).isTrue()
    assertThat(matcher.matches(countries, setOf("Банк А"))).isFalse()
    // alone the tag is needed in all its groups
    assertThat(matcher.matches(setOf("Наличные"), setOf("Наличные"))).isTrue()
    assertThat(matcher.matches(setOf("Наличные"), setOf("Страна 1"))).isFalse()
    // other tags in both groups: ("Страна 1" or "Наличные") and ("Банк А" or "Наличные")
    val both = setOf("Страна 1", "Банк А", "Наличные")
    assertThat(matcher.matches(both, setOf("Страна 1", "Банк А"))).isTrue()
    assertThat(matcher.matches(both, setOf("Наличные"))).isTrue()
    assertThat(matcher.matches(both, setOf("Страна 1", "Банк Б"))).isFalse()

    val hidden = TagMatcher(listOf(bankGroup.copy(isHidden = true)))
    assertThat(hidden.matches(setOf("Банк А", "Банк Б"), setOf("Банк А"))).isFalse()
  }

  @Test
  fun `negative money account is a debt, negative budget account is an overspend, excluded account is not used`() {
    val card = money("Карта")
    val credit = money("Кредитка")
    val broker = money("Брокер").copy(excludeFromCoverage = true)
    val current = budget("Текущее")
    val other = budget("Другое")
    val result = calculate(mapOf(card to 100, credit to -30, broker to 500, current to 120, other to -50))
    // then
    assertThat(result.needs.map { it.kind to it.amount }).containsExactlyInAnyOrder(
      CoverageNeedKind.DEBT to RawMoney(30),
      CoverageNeedKind.BUDGET to RawMoney(120),
    )
    assertThat(result.money.map { it.account }).containsExactly(card)
    assertThat(result.warnings).containsExactly(CoverageWarning.Overspend(other, RawMoney(50)))
    assertThat(result.gap(CoverageVariant.STRICT)).isEqualTo(RawMoney(50))
  }

  @Test
  fun `subaccounts above the rest are cut from the latest`() {
    val bank = money("Вклады")
    val early = deposit(bank, "Вклад 1", 60, LocalDate(2027, 2, 1))
    val late = deposit(bank, "Вклад 2", 60, LocalDate(2027, 5, 1))
    val result = calculate(mapOf(bank to 100), subaccounts = listOf(late, early))
    // then
    assertThat(result.money.map { it.subaccount to it.amount })
      .containsExactly(early to RawMoney(60), late to RawMoney(40))
    assertThat(result.warnings).containsExactly(CoverageWarning.SubaccountsExceedRest(bank, RawMoney(20)))
  }

  @Test
  fun `free part of the account is available today, hidden subaccounts are not used`() {
    val bank = money("Вклады")
    val deposit = deposit(bank, "Вклад 1", 60, LocalDate(2026, 1, 1))
    val hidden = deposit(bank, "Вклад 2", 30, LocalDate(2027, 1, 1)).copy(isHidden = true)
    val result = calculate(mapOf(bank to 100), subaccounts = listOf(deposit, hidden))
    // then
    assertThat(result.money.map { Triple(it.subaccount, it.availableFrom, it.amount) }).containsExactly(
      Triple(deposit, today, RawMoney(60)),
      Triple(null, today, RawMoney(40)),
    )
  }

  @Test
  fun `account in two pools uses the first one, hidden pools are not used`() {
    val vacation = budget("Отпуск")
    val first = pool("Первый", ByDateCoverageRule(LocalDate(2027, 2, 1)), vacation).copy(orderNo = 1)
    val second = pool("Второй", ByDateCoverageRule(LocalDate(2027, 3, 1)), vacation).copy(orderNo = 2)
    val hidden = pool("Скрытый", NotNeededCoverageRule, vacation).copy(orderNo = 0, isHidden = true)
    val result = calculate(mapOf(vacation to 10), listOf(second, hidden, first))
    // then
    assertThat(result.needs.single().pool).isEqualTo(first)
    assertThat(result.warnings).containsExactly(CoverageWarning.AccountInSeveralPools(vacation, listOf(first, second)))
  }

  @Test
  fun `gap in one currency is closed by exchange`() {
    val card1 = money("Карта 1", c1)
    val card2 = money("Карта 2", c2)
    val current1 = budget("Текущее 1", c1)
    val result = calculate(mapOf(card1 to 50, card2 to 50, current1 to 150))
    // then
    val strict = result.variants.getValue(CoverageVariant.STRICT)!!
    assertThat(strict.gap).isEqualTo(mapOf(c1 to RawMoney(100)))
    assertThat(strict.free).isEqualTo(mapOf(c2 to RawMoney(50)))
    assertThat(strict.gapInTarget).isEqualTo(RawMoney(100))
    assertThat(strict.freeInTarget).isEqualTo(RawMoney(100))
    val exchange = result.variants.getValue(CoverageVariant.EXCHANGE)!!
    assertThat(exchange.gap).isEmpty()
    assertThat(exchange.gapInTarget).isEqualTo(RawMoney(0))
  }

  @Test
  fun `without a rate there is no variant with exchange`() {
    val card = money("Карта", c3)
    val current = budget("Текущее", c3)
    val result = calculate(mapOf(card to 50, current to 80))
    // then
    assertThat(result.variants[CoverageVariant.EXCHANGE]).isNull()
    assertThat(result.variants[CoverageVariant.EXCHANGE_EARLY]).isNull()
    val strict = result.variants.getValue(CoverageVariant.STRICT)!!
    assertThat(strict.gap).isEqualTo(mapOf(c3 to RawMoney(30)))
    assertThat(strict.gapInTarget).isNull()
    assertThat(result.warnings).containsExactly(CoverageWarning.NoRate(c3))
  }

  @Test
  fun `overview sums needs and money by dates in the target currency`() {
    val card = money("Карта", c2)
    val bank = money("Вклады", c1)
    val current = budget("Текущее", c1)
    val vacation = budget("Отпуск", c1)
    val march = LocalDate(2027, 3, 1)
    val june = LocalDate(2027, 6, 1)
    val result = calculate(
      rests = mapOf(card to 50, bank to 100, current to 80, vacation to 120),
      pools = listOf(pool("Отпуск", ByDateCoverageRule(june), vacation)),
      subaccounts = listOf(deposit(bank, "Вклад 1", 100, march)),
    )
    // then
    assertThat(result.overview).containsExactly(
      CoverageOverviewRow(today, RawMoney(80), RawMoney(100)),
      CoverageOverviewRow(march, RawMoney(80), RawMoney(200)),
      CoverageOverviewRow(june, RawMoney(200), RawMoney(200)),
    )
  }

  @Test
  fun `timelines by currency are in the currency, early withdrawal moves deposits to today`() {
    val card = money("Карта", c2)
    val bank = money("Вклады", c1)
    val current = budget("Текущее", c1)
    val dollars = budget("Доллары", c2)
    val march = LocalDate(2027, 3, 1)
    val result = calculate(
      rests = mapOf(card to 50, bank to 100, current to 80, dollars to 30),
      subaccounts = listOf(deposit(bank, "Вклад 1", 100, march, early = true)),
    )
    // when
    val strict = coverageTimelinesByCurrency(result, today, early = false)
    val early = coverageTimelinesByCurrency(result, today, early = true)
    // then
    assertThat(strict.getValue(c1)).containsExactly(
      CoverageOverviewRow(today, RawMoney(80), RawMoney(0)),
      CoverageOverviewRow(march, RawMoney(80), RawMoney(100)),
    )
    assertThat(early.getValue(c1)).containsExactly(CoverageOverviewRow(today, RawMoney(80), RawMoney(100)))
    assertThat(strict.getValue(c2)).containsExactly(CoverageOverviewRow(today, RawMoney(30), RawMoney(50)))
  }
}
