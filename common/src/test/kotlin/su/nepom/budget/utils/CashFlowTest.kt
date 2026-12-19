package su.nepom.budget.utils

import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.event.DepositInfo
import su.nepom.budget.event.MonthlyCashFlowSchedule
import su.nepom.budget.event.OnceCashFlowSchedule
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.validate
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import java.math.BigDecimal
import java.math.RoundingMode

class CashFlowTest {
  private val today = LocalDate(2026, 12, 13)
  private val c1 = CurrencyId(Uuid("c1"))
  private val c2 = CurrencyId(Uuid("c2"))
  private val c3 = CurrencyId(Uuid("c3"))

  // 1 unit of c2 = 2 units of c1; c3 has no rate
  private val converter = MoneyConverter { amount, from, to ->
    val rates = mapOf(c1 to BigDecimal.ONE, c2 to BigDecimal(2))
    if (from == to) return@MoneyConverter amount
    val rateFrom = rates[from] ?: return@MoneyConverter null
    val rateTo = rates[to] ?: return@MoneyConverter null
    RawMoney(BigDecimal(amount.value).multiply(rateFrom).divide(rateTo, 0, RoundingMode.HALF_UP).longValueExact())
  }

  private val main = account("Счёт 1")
  private val card = account("Карта 1")
  private val plan = CashFlowPlanContent(Uuid("plan"), "План 1", c1, listOf(main.id))

  private fun account(name: String, currency: CurrencyId = c1, kind: AccountKind = AccountKind.MONEY) =
    AccountContent(AccountId(Uuid(name)), name, "", currency, kind, emptySet(), 0)

  private fun date(month: Int, day: Int, year: Int = 2027) = LocalDate(year, month, day)

  private fun once(
    id: String, day: LocalDate, amount: Long?, description: String = id, account: AccountContent? = null,
    currency: CurrencyId? = null,
  ) = CashFlowRowContent(
    Uuid(id), plan.id, description, account?.id, amount?.let { RawMoney(it) }, currency,
    schedule = OnceCashFlowSchedule(day),
  )

  private fun monthly(id: String, dayOfMonth: Int, from: LocalDate, to: LocalDate? = null, amount: Long = 100) =
    CashFlowRowContent(Uuid(id), plan.id, id, null, RawMoney(amount), schedule = MonthlyCashFlowSchedule(dayOfMonth, from, to))

  private fun exception(id: String, rule: CashFlowRowContent, occurrence: LocalDate, newDate: LocalDate = occurrence,
    amount: Long = 100) =
    rule.copy(
      id = Uuid(id), schedule = OnceCashFlowSchedule(newDate), ruleId = rule.id, occurrence = occurrence,
      amount = RawMoney(amount),
    )

  private fun calculate(
    rows: List<CashFlowRowContent> = emptyList(),
    rests: Map<AccountContent, Long> = mapOf(main to 1000L),
    subaccounts: List<SubaccountContent> = emptyList(),
    plan: CashFlowPlanContent = this.plan,
    horizon: LocalDate? = null,
  ) = calculateCashFlow(
    CashFlowInput(
      today, plan, rests.map { (account, rest) -> CoverageAccount(account, RawMoney(rest)) }, subaccounts, rows,
      converter, horizon,
    )
  )

  private fun CashFlowResult.balances() = lines.map { it.balance.value }

  @Test
  fun `balance is the start rest plus rows one by one, incomes go first in a date`() {
    val result = calculate(
      listOf(
        once("r1", date(1, 5), -300),
        once("r2", date(1, 5), 200),
        once("r3", date(1, 2), -100),
      )
    )
    assertThat(result.initialBalance).isEqualTo(RawMoney(1000))
    assertThat(result.lines.map { it.description }).containsExactly("r3", "r2", "r1")
    assertThat(result.balances()).containsExactly(900L, 1100L, 800L)
    assertThat(result.minimum).isEqualTo(CashFlowPoint(date(1, 5), RawMoney(800)))
    assertThat(result.gap).isNull()
  }

  @Test
  fun `start rest takes several accounts, also with a negative rest, and other currency`() {
    val other = account("Счёт 2", c2)
    val debt = account("Счёт 3")
    val result = calculate(
      rests = mapOf(main to 1000L, other to 50L, debt to -300L),
      plan = plan.copy(accounts = listOf(main.id, other.id, debt.id)),
    )
    assertThat(result.initialBalance).isEqualTo(RawMoney(800))
    assertThat(result.initialParts.map { it.amountInPlan.value }).containsExactly(1000L, 100L, -300L)
  }

  @Test
  fun `done, deleted and rows of other plans are not counted`() {
    val result = calculate(
      listOf(
        once("r1", date(1, 5), -100).copy(done = true),
        once("r2", date(1, 6), -100).copy(isHidden = true),
        once("r3", date(1, 7), -100).copy(planId = Uuid("other")),
        once("r4", date(1, 8), -10),
      )
    )
    assertThat(result.lines.map { it.description }).containsExactly("r4")
  }

  @Test
  fun `overdue row is counted today and marked`() {
    val result = calculate(listOf(once("r1", LocalDate(2026, 12, 1), -100), once("r2", today, -10)))
    assertThat(result.lines.map { it.date }).containsOnly(today)
    assertThat(result.lines.map { it.overdue }).containsExactly(true, false)
    assertThat(result.lines[0].ownDate).isEqualTo(LocalDate(2026, 12, 1))
  }

  @Test
  fun `monthly rule uses the last day of a short month and stops at the end or the horizon`() {
    val rule = monthly("rule", 31, date(1, 1), to = date(4, 30))
    val result = calculate(listOf(rule))
    assertThat(result.lines.map { it.date }).containsExactly(date(1, 31), date(2, 28), date(3, 31), date(4, 30))
    assertThat(result.lines).allMatch { it.kind == CashFlowLineKind.REPEAT }

    val endless = calculate(listOf(monthly("rule", 10, date(1, 1))), horizon = date(3, 10))
    assertThat(endless.lines.map { it.date }).containsExactly(date(1, 10), date(2, 10), date(3, 10))
    // 12 months from today by default
    assertThat(calculate(listOf(monthly("rule", 10, date(1, 1)))).lines).hasSize(12)
    assertThat(calculate(listOf(monthly("rule", 10, date(1, 1))), plan = plan.copy(horizon = date(2, 20))).lines).hasSize(2)
  }

  @Test
  fun `rule starts from its date, the first instance can be before it`() {
    val result = calculate(listOf(monthly("rule", 5, date(1, 10))), horizon = date(3, 31))
    assertThat(result.lines.map { it.date }).containsExactly(date(2, 5), date(3, 5))
  }

  @Test
  fun `exception replaces the instance`() {
    val rule = monthly("rule", 10, date(1, 1), amount = 100)
    val moved = exception("e1", rule, date(2, 10), newDate = date(2, 20), amount = 150)
    val result = calculate(listOf(rule, moved), horizon = date(3, 10))
    assertThat(result.lines.map { it.date to it.amount.value })
      .containsExactly(date(1, 10) to 100L, date(2, 20) to 150L, date(3, 10) to 100L)
    assertThat(result.lines[1].kind).isEqualTo(CashFlowLineKind.EXCEPTION)
  }

  @Test
  fun `done or deleted exception skips the instance, exception stays when the rule is deleted`() {
    val rule = monthly("rule", 10, date(1, 1))
    val done = exception("e1", rule, date(1, 10)).copy(done = true)
    val deleted = exception("e2", rule, date(2, 10)).copy(isHidden = true)
    val result = calculate(listOf(rule, done, deleted), horizon = date(3, 10))
    assertThat(result.lines.map { it.date }).containsExactly(date(3, 10))

    val alone = calculate(listOf(rule.copy(isHidden = true), exception("e3", rule, date(2, 10))), horizon = date(3, 10))
    assertThat(alone.lines.map { it.date }).containsExactly(date(2, 10))
    val afterEnd = calculate(listOf(rule.copy(schedule = MonthlyCashFlowSchedule(10, date(1, 1), date(1, 31))),
      exception("e4", rule, date(2, 10))))
    assertThat(afterEnd.lines.map { it.date }).containsExactly(date(1, 10), date(2, 10))
  }

  @Test
  fun `several exceptions of one instance - the done one, then the smaller id, with a warning`() {
    val rule = monthly("rule", 10, date(1, 1))
    val a = exception("a", rule, date(1, 10), newDate = date(1, 11))
    val b = exception("b", rule, date(1, 10), newDate = date(1, 12))
    val result = calculate(listOf(rule, b, a), horizon = date(1, 31))
    assertThat(result.lines.map { it.date }).containsExactly(date(1, 11))
    assertThat(result.warnings).containsExactly(
      CashFlowWarning.DuplicateException(rule.id, date(1, 10), listOf(a, b))
    )
    // the done one wins and is not counted
    val bDone = b.copy(done = true)
    assertThat(calculate(listOf(rule, bDone, a), horizon = date(1, 31)).lines).isEmpty()
  }

  @Test
  fun `deposit goes out of the start rest and comes back on its end date`() {
    val deposit = SubaccountContent(Uuid("dep"), main.id, "Вклад 1", RawMoney(400), deposit = DepositInfo(date(3, 1)))
    val free = SubaccountContent(Uuid("free"), main.id, "Вклад 2", RawMoney(100),
      deposit = DepositInfo(date(2, 1), freeWithdrawal = true))
    val plain = SubaccountContent(Uuid("plain"), main.id, "Копилка", RawMoney(50))
    val result = calculate(subaccounts = listOf(deposit, free, plain))
    assertThat(result.initialBalance).isEqualTo(RawMoney(600))
    assertThat(result.initialParts.map { it.subaccount?.name to it.amountInPlan.value })
      .containsExactly(null to 1000L, "Вклад 1" to -400L)
    assertThat(result.lines.single().let { Triple(it.date, it.description, it.kind) })
      .isEqualTo(Triple(date(3, 1), "Вклад Вклад 1 (Счёт 1)", CashFlowLineKind.DEPOSIT))
    assertThat(result.balances()).containsExactly(1000L)
  }

  @Test
  fun `deposit with a passed end date is counted today with a warning`() {
    val deposit = SubaccountContent(Uuid("dep"), main.id, "Вклад 1", RawMoney(400),
      deposit = DepositInfo(LocalDate(2026, 12, 1)))
    val result = calculate(subaccounts = listOf(deposit))
    assertThat(result.lines.single().date).isEqualTo(today)
    assertThat(result.warnings).containsExactly(CashFlowWarning.DepositExpired(main, deposit))
  }

  @Test
  fun `deposits bigger than the rest are cut like in the coverage`() {
    val d1 = SubaccountContent(Uuid("d1"), main.id, "Вклад 1", RawMoney(700), deposit = DepositInfo(date(3, 1)))
    val d2 = SubaccountContent(Uuid("d2"), main.id, "Вклад 2", RawMoney(700), deposit = DepositInfo(date(6, 1)))
    val result = calculate(subaccounts = listOf(d1, d2))
    // 1000 on the account: 700 on the first, 300 on the second
    assertThat(result.initialBalance).isEqualTo(RawMoney(0))
    assertThat(result.lines.map { it.amount.value }).containsExactly(700L, 300L)
  }

  @Test
  fun `amounts in other currencies are converted, without a rate they are not counted`() {
    val result = calculate(
      listOf(
        once("r1", date(1, 5), -50, currency = c2),
        once("r2", date(1, 6), -70, currency = c3),
        once("r3", date(1, 7), -10),
      )
    )
    assertThat(result.lines.map { it.amountInPlan?.value }).containsExactly(-100L, null, -10L)
    assertThat(result.balances()).containsExactly(900L, 900L, 890L)
    assertThat(result.warnings).containsExactly(CashFlowWarning.NoRate(c3))
  }

  @Test
  fun `account of the plan in other currency without a rate is skipped with a warning`() {
    val other = account("Счёт 2", c3)
    val result = calculate(rests = mapOf(main to 1000L, other to 500L), plan = plan.copy(accounts = listOf(main.id, other.id)))
    assertThat(result.initialBalance).isEqualTo(RawMoney(1000))
    assertThat(result.warnings).containsExactly(CashFlowWarning.NoRate(c3))
  }

  @Test
  fun `deleted account of the plan gives a warning`() {
    val hidden = account("Счёт 2").copy(hidden = true)
    val missing = AccountId(Uuid("missing"))
    val result = calculate(rests = mapOf(main to 1000L, hidden to 10L),
      plan = plan.copy(accounts = listOf(main.id, hidden.id, missing)))
    assertThat(result.warnings).containsExactly(
      CashFlowWarning.PlanAccountDeleted(hidden.id, hidden),
      CashFlowWarning.PlanAccountDeleted(missing, null),
    )
    assertThat(result.initialBalance).isEqualTo(RawMoney(1010))
  }

  @Test
  fun `minimum and gap with a threshold`() {
    val result = calculate(
      listOf(once("r1", date(1, 5), -700), once("r2", date(2, 5), 500), once("r3", date(3, 5), -450)),
      plan = plan.copy(threshold = RawMoney(400)),
    )
    assertThat(result.balances()).containsExactly(300L, 800L, 350L)
    assertThat(result.minimum).isEqualTo(CashFlowPoint(date(1, 5), RawMoney(300)))
    assertThat(result.gap!!.from).isEqualTo(date(1, 5))
    assertThat(result.gap!!.shortage).isEqualTo(RawMoney(100))
    assertThat(result.lines.map { it.belowThreshold }).containsExactly(true, false, true)
  }

  @Test
  fun `start rest below the threshold is a gap from today`() {
    val result = calculate(plan = plan.copy(threshold = RawMoney(1500)))
    assertThat(result.gap!!.from).isEqualTo(today)
    assertThat(result.gap!!.shortage).isEqualTo(RawMoney(500))
  }

  // --- card debt, the card has a rest of -300 ---

  private fun debtRows(vararg rows: CashFlowRowContent) = calculate(
    rows.toList(), rests = mapOf(main to 1000L, card to -300L),
  )

  private fun debtRow(id: String, day: LocalDate, account: AccountContent = card) = once(id, day, null, account = account)

  @Test
  fun `example 1 - one debt row takes the whole debt`() {
    val result = debtRows(debtRow("debt", date(1, 25)))
    assertThat(result.lines.single().amount).isEqualTo(RawMoney(-300))
    assertThat(result.balances()).containsExactly(700L)
  }

  @Test
  fun `example 2 - manual expenses of the card are not counted twice`() {
    val rows = arrayOf(
      once("m1", date(1, 25), -100, account = card),
      once("m2", date(2, 25), -100, account = card),
      debtRow("debt", date(3, 25)),
    )
    assertThat(debtRows(*rows).lines.single { it.description == "debt" }.amount).isEqualTo(RawMoney(-100))
    // the first one is done: the money is on the card, the debt is 200 now
    val afterDone = calculate(listOf(rows[0].copy(done = true), rows[1], rows[2]), rests = mapOf(main to 1000L, card to -200L))
    assertThat(afterDone.lines.single { it.description == "debt" }.amount).isEqualTo(RawMoney(-100))
  }

  @Test
  fun `example 3 - income of the card does not make the debt smaller`() {
    val result = debtRows(once("back", date(1, 20), 50, account = card), debtRow("debt", date(1, 25)))
    assertThat(result.lines.single { it.description == "debt" }.amount).isEqualTo(RawMoney(-300))
  }

  @Test
  fun `expenses after the debt row and of other cards are not counted`() {
    val other = account("Карта 2")
    val result = calculate(
      listOf(
        once("later", date(2, 25), -100, account = card),
        once("other", date(1, 20), -100, account = other),
        debtRow("debt", date(1, 25)),
      ),
      rests = mapOf(main to 1000L, card to -300L, other to -50L),
    )
    assertThat(result.lines.single { it.description == "debt" }.amount).isEqualTo(RawMoney(-300))
  }

  @Test
  fun `expenses of the card in another currency and instances of rules are counted`() {
    val rule = monthly("rule", 10, date(1, 1), amount = -40).copy(account = card.id)
    val result = debtRows(rule, once("m", date(1, 5), -10, account = card, currency = c2), debtRow("debt", date(2, 25)))
    // 2 instances of 40 and 10 c2 = 20 c1
    assertThat(result.lines.single { it.description == "debt" }.amount).isEqualTo(RawMoney(-300 + 40 + 40 + 20))
  }

  @Test
  fun `debt is never positive and a card without a debt gives zero`() {
    val result = calculate(listOf(debtRow("debt", date(1, 25))), rests = mapOf(main to 1000L, card to 70L))
    assertThat(result.lines.single().amount).isEqualTo(RawMoney.ZERO)
    val covered = debtRows(once("m", date(1, 5), -500, account = card), debtRow("debt", date(2, 25)))
    assertThat(covered.lines.single { it.description == "debt" }.amount).isEqualTo(RawMoney.ZERO)
  }

  @Test
  fun `several debt rows of one card - the earliest gets the debt, the others zero, with a warning`() {
    val late = debtRow("a-late", date(3, 25))
    val early = debtRow("z-early", date(1, 25))
    val result = debtRows(late, early)
    assertThat(result.lines.associate { it.description to it.amount.value }).isEqualTo(mapOf("z-early" to -300L, "a-late" to 0L))
    assertThat(result.warnings).containsExactly(CashFlowWarning.SeveralCardDebtRows(card.id, listOf(early, late)))
    // the same date: the smaller id
    val same = debtRows(debtRow("b", date(1, 25)), debtRow("a", date(1, 25)))
    assertThat(same.lines.associate { it.description to it.amount.value }).isEqualTo(mapOf("a" to -300L, "b" to 0L))
  }

  @Test
  fun `debt row of an account of the plan gives zero with a warning`() {
    val row = debtRow("debt", date(1, 25))
    val result = calculate(listOf(row), rests = mapOf(main to 1000L, card to -300L),
      plan = plan.copy(accounts = listOf(main.id, card.id)))
    assertThat(result.lines.single().amount).isEqualTo(RawMoney.ZERO)
    assertThat(result.initialBalance).isEqualTo(RawMoney(700))
    assertThat(result.warnings).containsExactly(CashFlowWarning.CardDebtOfPlanAccount(card.id, row))
  }

  private fun debtRule(id: String, spend: Long?, account: AccountContent = card) = CashFlowRowContent(
    Uuid(id), plan.id, id, account.id, null, expectedSpend = spend?.let { RawMoney(it) },
    schedule = MonthlyCashFlowSchedule(25, date(1, 1), date(4, 30)),
  )

  @Test
  fun `debt rule - the first instance takes the debt, the next ones the expected spend`() {
    val result = debtRows(debtRule("rule", 120))
    assertThat(result.lines.map { it.amount.value }).containsExactly(-300L, -120L, -120L, -120L)
    assertThat(result.balances()).containsExactly(700L, 580L, 460L, 340L)
    assertThat(result.warnings).isEmpty()
  }

  @Test
  fun `debt rule without an expected spend gives zero after the first instance`() {
    val result = debtRows(debtRule("rule", null))
    assertThat(result.lines.map { it.amount.value }).containsExactly(-300L, 0L, 0L, 0L)
  }

  @Test
  fun `debt rule - the first instance counts manual expenses, an exception replaces one instance`() {
    val rule = debtRule("rule", 120)
    val manual = once("m", date(1, 10), -100, account = card)
    assertThat(debtRows(rule, manual).lines.filter { it.description == "rule" }.map { it.amount.value })
      .containsExactly(-200L, -120L, -120L, -120L)
    val moved = rule.copy(
      id = Uuid("ex"), schedule = OnceCashFlowSchedule(date(2, 28)), ruleId = rule.id, occurrence = date(2, 25),
    )
    val result = debtRows(rule, moved)
    assertThat(result.lines.map { it.date }).containsExactly(date(1, 25), date(2, 28), date(3, 25), date(4, 25))
    assertThat(result.lines.map { it.amount.value }).containsExactly(-300L, -120L, -120L, -120L)
    assertThat(result.warnings).isEmpty()
  }

  @Test
  fun `debt rule and a single debt row of one card give a warning, the earliest row wins`() {
    val single = debtRow("single", date(1, 20))
    val result = debtRows(debtRule("rule", 120), single)
    assertThat(result.warnings).hasSize(1)
    assertThat(result.lines.single { it.description == "single" }.amount).isEqualTo(RawMoney(-300))
    assertThat(result.lines.filter { it.description == "rule" }.map { it.amount.value }).containsOnly(0L)
  }

  // --- reservation ---

  private fun CashFlowResult.reservations() = lines.filter { it.kind == CashFlowLineKind.RESERVE }

  @Test
  fun `reserved single row leaves the rest today, the row itself does not change it`() {
    val row = once("pay", date(1, 13), -300).copy(reserve = true)
    val result = calculate(listOf(once("income", date(1, 5), 500), row))
    assertThat(result.lines.map { Triple(it.date, it.kind, it.balance.value) }).containsExactly(
      Triple(today, CashFlowLineKind.RESERVE, 700L),
      Triple(date(1, 5), CashFlowLineKind.SINGLE, 1200L),
      Triple(date(1, 13), CashFlowLineKind.SINGLE, 1200L),
    )
    assertThat(result.lines[0].description).isEqualTo("Бронь: pay")
    assertThat(result.lines[0].ownDate).isEqualTo(date(1, 13))
    assertThat(result.lines[0].ref).isEqualTo(CashFlowRef(row))
    assertThat(result.lines[2].reservedOn).isEqualTo(today)
    assertThat(result.minimum).isEqualTo(CashFlowPoint(today, RawMoney(700)))
  }

  @Test
  fun `reservation of an instance is on the day after the previous instance`() {
    val rule = monthly("rule", 13, date(12, 1, 2026), date(3, 31), amount = -200).copy(reserve = true)
    val result = calculate(listOf(rule))
    // the instance 13-12 is today and has no previous one
    assertThat(result.reservations().map { it.date to it.ownDate }).containsExactly(
      today to date(12, 13, 2026),
      date(12, 14, 2026) to date(1, 13),
      date(1, 14) to date(2, 13),
      date(2, 14) to date(3, 13),
    )
    assertThat(result.lines.filter { it.kind == CashFlowLineKind.REPEAT }.map { it.reservedOn })
      .containsExactly(today, date(12, 14, 2026), date(1, 14), date(2, 14))
    assertThat(result.lines.last().balance).isEqualTo(RawMoney(1000 - 800))
  }

  @Test
  fun `reservation of the first instance of a rule is today`() {
    val rule = monthly("rule", 13, date(1, 1), date(2, 28), amount = -200).copy(reserve = true)
    assertThat(calculate(listOf(rule)).reservations().map { it.date }).containsExactly(today, date(1, 14))
  }

  @Test
  fun `reservation of an exception uses its occurrence, but is not after the new date`() {
    val rule = monthly("rule", 13, date(1, 1), date(3, 31), amount = -200).copy(reserve = true)
    val later = exception("ex", rule, date(2, 13), newDate = date(2, 20), amount = -200)
    assertThat(calculate(listOf(rule, later)).reservations().map { it.date to it.ownDate })
      .containsExactly(today to date(1, 13), date(1, 14) to date(2, 20), date(2, 14) to date(3, 13))
    val earlier = exception("ex", rule, date(3, 13), newDate = date(2, 10), amount = -200)
    assertThat(calculate(listOf(rule, earlier)).reservations().map { it.date to it.ownDate })
      .containsExactly(today to date(1, 13), date(1, 14) to date(2, 13), date(2, 10) to date(2, 10))
  }

  @Test
  fun `done row has no reservation`() {
    val rule = monthly("rule", 13, date(1, 1), date(2, 28), amount = -200).copy(reserve = true)
    val done = exception("ex", rule, date(1, 13), amount = -200).copy(done = true)
    val result = calculate(listOf(rule, done))
    assertThat(result.reservations().map { it.date to it.ownDate }).containsExactly(date(1, 14) to date(2, 13))
    assertThat(result.lines.last().balance).isEqualTo(RawMoney(800))
  }

  @Test
  fun `instance after the horizon gives only its reservation if it is before the horizon`() {
    val rule = monthly("rule", 13, date(1, 1), amount = -200).copy(reserve = true)
    val result = calculate(listOf(rule), horizon = date(2, 20))
    assertThat(result.lines.map { it.kind to it.ownDate }).containsExactly(
      CashFlowLineKind.RESERVE to date(1, 13),
      CashFlowLineKind.REPEAT to date(1, 13),
      CashFlowLineKind.RESERVE to date(2, 13),
      CashFlowLineKind.REPEAT to date(2, 13),
      CashFlowLineKind.RESERVE to date(3, 13),
    )
    assertThat(result.lines.last().date).isEqualTo(date(2, 14))
    assertThat(result.lines.last().balance).isEqualTo(RawMoney(400))
    // a rule without a reservation is not built after the horizon
    assertThat(calculate(listOf(rule.copy(reserve = false)), horizon = date(2, 20)).lines).hasSize(2)
  }

  @Test
  fun `reserved debt rule takes the debt, then the expected spend, a zero amount is not reserved`() {
    val result = debtRows(debtRule("rule", 120).copy(reserve = true))
    assertThat(result.reservations().map { it.date to it.amount.value }).containsExactly(
      today to -300L, date(1, 26) to -120L, date(2, 26) to -120L, date(3, 26) to -120L,
    )
    val withoutSpend = debtRows(debtRule("rule", null).copy(reserve = true))
    assertThat(withoutSpend.reservations().map { it.amount.value }).containsExactly(-300L)
    assertThat(withoutSpend.lines.filter { it.reservedOn != null }).hasSize(1)
  }

  @Test
  fun `reservation is not a reminder`() {
    val row = once("pay", date(1, 13), -300).copy(reserve = true, remind = true)
    val result = calculate(listOf(row), horizon = date(2, 1))
    assertThat(result.reminders(60).map { it.kind }).containsExactly(CashFlowLineKind.SINGLE)
  }

  @Test
  fun `only an expense or a card debt can be reserved`() {
    once("r", date(1, 13), -300).copy(reserve = true).validate()
    debtRow("d", date(1, 13)).copy(reserve = true).validate()
    assertThat(runCatching { once("r", date(1, 13), 300).copy(reserve = true).validate() }.isFailure).isTrue()
  }

  // --- reconciliation with a transaction ---

  private val matchPlan = plan
  private val transactionDate = date(1, 10)

  private fun item(account: AccountContent, money: Long) = TransactionContentItem(account.id, RawMoney(money))

  private fun candidates(
    rows: List<CashFlowRowContent>,
    items: List<TransactionContentItem> = listOf(item(card, -100)),
    plans: List<CashFlowPlanContent> = listOf(matchPlan),
  ) = findCashFlowCandidates(
    today, transactionDate, items, plans, rows, listOf(main, card, account("Карта 2", c2)), converter,
  )

  @Test
  fun `row is found by the account, the date and the amount`() {
    val row = once("r1", date(1, 12), -105, account = card)
    assertThat(candidates(listOf(row)).map { it.ref.row }).containsExactly(row)
    // 10% of 105 is 10.5
    assertThat(candidates(listOf(row.copy(amount = RawMoney(-110)))).map { it.ref.row.uuid.id }).containsExactly("r1")
    assertThat(candidates(listOf(row.copy(amount = RawMoney(-112))))).isEmpty()
    assertThat(candidates(listOf(row.copy(amount = RawMoney(-88))))).isEmpty()
    assertThat(candidates(listOf(row.copy(amount = RawMoney(-92)))).map { it.ref.row.uuid.id }).containsExactly("r1")
  }

  @Test
  fun `income row is found by the module of the turnover`() {
    val row = once("r1", date(1, 10), 100, account = card)
    assertThat(candidates(listOf(row))).hasSize(1)
  }

  @Test
  fun `row without an account, other account, far or done or deleted rows are not found`() {
    val ok = once("r1", date(1, 10), -100, account = card)
    assertThat(candidates(listOf(ok.copy(account = null)))).isEmpty()
    assertThat(candidates(listOf(ok.copy(account = main.id)))).isEmpty()
    assertThat(candidates(listOf(ok.copy(schedule = OnceCashFlowSchedule(date(1, 18)))))).isEmpty()
    assertThat(candidates(listOf(ok.copy(schedule = OnceCashFlowSchedule(date(1, 17)))))).hasSize(1)
    assertThat(candidates(listOf(ok.copy(schedule = OnceCashFlowSchedule(date(1, 3)))))).hasSize(1)
    assertThat(candidates(listOf(ok.copy(schedule = OnceCashFlowSchedule(date(1, 2)))))).isEmpty()
    assertThat(candidates(listOf(ok.copy(done = true)))).isEmpty()
    assertThat(candidates(listOf(ok.copy(isHidden = true)))).isEmpty()
    assertThat(candidates(listOf(ok), plans = listOf(matchPlan.copy(isHidden = true)))).isEmpty()
  }

  @Test
  fun `overdue row is found by a later transaction`() {
    val old = once("r1", LocalDate(2026, 11, 1), -100, account = card)
    val result = findCashFlowCandidates(today, LocalDate(2026, 12, 20), listOf(item(card, -100)),
      listOf(plan), listOf(old), listOf(card), converter)
    assertThat(result).hasSize(1)
    // the row is not overdue and it is more than 7 days after the transaction
    val future = once("r2", LocalDate(2027, 1, 1), -100, account = card)
    assertThat(findCashFlowCandidates(today, LocalDate(2026, 12, 20), listOf(item(card, -100)),
      listOf(plan), listOf(future), listOf(card), converter)).isEmpty()
  }

  @Test
  fun `overdue row is not found by a transaction long before it`() {
    val old = once("r1", LocalDate(2026, 12, 1), -100, account = card)
    val result = findCashFlowCandidates(today, LocalDate(2026, 11, 1), listOf(item(card, -100)),
      listOf(plan), listOf(old), listOf(card), converter)
    assertThat(result).isEmpty()
  }

  @Test
  fun `amount of the row is converted to the currency of the account`() {
    val other = account("Карта 2", c2)
    // 200 c1 = 100 c2
    val row = once("r1", date(1, 10), -200, account = other)
    val result = candidates(listOf(row), items = listOf(item(other, -100)))
    assertThat(result).hasSize(1)
    assertThat(candidates(listOf(row), items = listOf(item(other, -200)))).isEmpty()
    // no rate - nothing to compare
    val noRate = row.copy(currency = c3)
    assertThat(candidates(listOf(noRate), items = listOf(item(other, -100)))).isEmpty()
  }

  @Test
  fun `card debt is found without checking the amount, an instance of a rule too`() {
    val debt = once("debt", date(1, 10), null, account = card)
    assertThat(candidates(listOf(debt), items = listOf(item(card, -12345)))).hasSize(1)
    val rule = monthly("rule", 10, date(1, 1), amount = -100).copy(account = card.id)
    val found = candidates(listOf(rule)).single()
    assertThat(found.date).isEqualTo(date(1, 10))
    assertThat(found.ref.instance).isEqualTo(date(1, 10))
  }

  @Test
  fun `an instance with an exception is not found twice`() {
    val rule = monthly("rule", 10, date(1, 1), amount = -100).copy(account = card.id)
    val moved = exception("e1", rule, date(1, 10), newDate = date(1, 12), amount = -100)
    val found = candidates(listOf(rule, moved))
    assertThat(found.map { it.ref.row.uuid.id }).containsExactly("e1")
    assertThat(found.single().ref.instance).isNull()
  }

  @Test
  fun `marking an instance done makes an exception, a single row stays the same row`() {
    val rule = monthly("rule", 10, date(1, 1), amount = -100).copy(account = card.id)
    val done = CashFlowRef(rule, date(2, 10)).done(Uuid("t1"))
    assertThat(done.uuid).isNotEqualTo(rule.uuid)
    assertThat(done.ruleId).isEqualTo(rule.uuid)
    assertThat(done.occurrence).isEqualTo(date(2, 10))
    assertThat(done.schedule).isEqualTo(OnceCashFlowSchedule(date(2, 10)))
    assertThat(done.done).isTrue()
    assertThat(done.doneBy).isEqualTo(Uuid("t1"))
    assertThat(done.amount).isEqualTo(rule.amount)

    val single = once("r1", date(1, 5), -10)
    assertThat(CashFlowRef(single).done()).isEqualTo(single.copy(done = true))
    assertThat(CashFlowRef(single).moved(date(1, 6)).schedule).isEqualTo(OnceCashFlowSchedule(date(1, 6)))
    assertThat(CashFlowRef(single).deleted().isHidden).isTrue()

    val moved = CashFlowRef(rule, date(2, 10)).moved(date(2, 15))
    assertThat(moved.occurrence).isEqualTo(date(2, 10))
    assertThat(moved.schedule).isEqualTo(OnceCashFlowSchedule(date(2, 15)))
    // the result is valid
    done.validate()
    moved.validate()
  }

  @Test
  fun `reminders are rows with the flag which are overdue or in the given days`() {
    val result = calculate(
      listOf(
        once("overdue", LocalDate(2026, 12, 1), -10).copy(remind = true),
        once("edge", LocalDate(2026, 12, 20), -20).copy(remind = true),
        once("far", LocalDate(2026, 12, 21), -30).copy(remind = true),
        once("no flag", LocalDate(2026, 12, 15), -40),
        once("done", LocalDate(2026, 12, 15), -50).copy(remind = true, done = true),
      )
    )
    assertThat(result.reminders(7).map { it.description }).containsExactly("overdue", "edge")
    assertThat(result.reminders(0).map { it.description }).containsExactly("overdue")
  }

  @Test
  fun `instances of a rule with the flag are reminders, the exception keeps the flag`() {
    val rule = monthly("rule", 15, LocalDate(2026, 12, 1), amount = -100).copy(remind = true)
    val moved = CashFlowRef(rule, LocalDate(2027, 1, 15)).moved(LocalDate(2027, 1, 18))
    val result = calculate(listOf(rule, moved), horizon = LocalDate(2027, 1, 20))
    assertThat(result.reminders(40).map { it.ownDate })
      .containsExactly(LocalDate(2026, 12, 15), LocalDate(2027, 1, 18))
  }
}
