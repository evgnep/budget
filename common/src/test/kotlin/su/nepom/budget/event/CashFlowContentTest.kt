package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class CashFlowContentTest {
  private val currency = CurrencyId(Uuid("c1"))
  private val account = AccountId(Uuid("a1"))
  private val date = LocalDate(2027, 1, 10)

  private val plan = CashFlowPlanContent(Uuid("plan"), "Ремонт", currency)
  private val row = CashFlowRowContent(
    id = Uuid("row"),
    planId = plan.id,
    description = "Зарплата",
    amount = RawMoney(1000),
    schedule = OnceCashFlowSchedule(date),
  )

  @Test
  fun `plan and rows survive json round trip`() {
    val fullPlan = plan.copy(accounts = listOf(account), threshold = RawMoney(5), horizon = date, orderNo = 2)
    val rule = row.copy(schedule = MonthlyCashFlowSchedule(31, date, LocalDate(2028, 1, 1)), account = account)
    val exception = row.copy(ruleId = rule.id, occurrence = date, done = true, doneBy = Uuid("t1"), currency = currency)
    for (content in listOf<StorableContent>(fullPlan, row, rule, exception)) {
      val string = Json.encodeToString(content)
      assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(content)
    }
  }

  @Test
  fun `row without optional fields is read`() {
    val rowString = """{"type":"CashFlowRowContentV1","id":"row","planId":"plan","description":"Зарплата",""" +
        """"amount":1000,"schedule":{"type":"Once","date":"2027-01-10"}}"""
    assertThat(Json.decodeFromString<StorableContent>(rowString)).isEqualTo(row)
  }

  @Test
  fun `valid plan and rows pass validation`() {
    assertThatCode { plan.validate() }.doesNotThrowAnyException()
    assertThatCode { row.validate() }.doesNotThrowAnyException()
    assertThatCode { row.copy(amount = null, account = account).validate() }.doesNotThrowAnyException()
    assertThatCode { row.copy(schedule = MonthlyCashFlowSchedule(31, date)).validate() }.doesNotThrowAnyException()
    assertThatCode { row.copy(ruleId = Uuid("rule"), occurrence = date).validate() }.doesNotThrowAnyException()
  }

  @Test
  fun `plan with empty name or the same account twice is not valid`() {
    assertThatThrownBy { plan.copy(name = " ").validate() }.hasMessageContaining("name is empty")
    assertThatThrownBy { plan.copy(accounts = listOf(account, account)).validate() }
      .hasMessageContaining("the same account twice")
  }

  @Test
  fun `zero amount is not valid`() {
    assertThatThrownBy { row.copy(amount = RawMoney(0)).validate() }.hasMessageContaining("must not be zero")
  }

  @Test
  fun `card debt needs an account, it can be a rule with an expected spend`() {
    assertThatThrownBy { row.copy(amount = null).validate() }.hasMessageContaining("card debt")
    val rule = row.copy(amount = null, account = account, schedule = MonthlyCashFlowSchedule(1, date))
    assertThatCode { rule.validate() }.doesNotThrowAnyException()
    assertThatCode { rule.copy(expectedSpend = RawMoney(50)).validate() }.doesNotThrowAnyException()
  }

  @Test
  fun `expected spend must be positive and only for a card debt`() {
    val debt = row.copy(amount = null, account = account)
    assertThatThrownBy { debt.copy(expectedSpend = RawMoney(0)).validate() }.hasMessageContaining("expected spend")
    assertThatThrownBy { debt.copy(expectedSpend = RawMoney(-5)).validate() }.hasMessageContaining("expected spend")
    assertThatThrownBy { row.copy(expectedSpend = RawMoney(5)).validate() }.hasMessageContaining("expected spend")
  }

  @Test
  fun `monthly schedule with wrong numbers is not valid`() {
    assertThatThrownBy { row.copy(schedule = MonthlyCashFlowSchedule(0, date)).validate() }.hasMessageContaining("1..31")
    assertThatThrownBy { row.copy(schedule = MonthlyCashFlowSchedule(32, date)).validate() }.hasMessageContaining("1..31")
    assertThatThrownBy { row.copy(schedule = MonthlyCashFlowSchedule(5, date, date.let { LocalDate(2026, 1, 1) })).validate() }
      .hasMessageContaining("end date")
  }

  @Test
  fun `exception needs both the rule and the occurrence and a single row`() {
    assertThatThrownBy { row.copy(ruleId = Uuid("rule")).validate() }.hasMessageContaining("both")
    assertThatThrownBy { row.copy(occurrence = date).validate() }.hasMessageContaining("both")
    assertThatThrownBy {
      row.copy(ruleId = Uuid("rule"), occurrence = date, schedule = MonthlyCashFlowSchedule(5, date)).validate()
    }.hasMessageContaining("single row")
  }
}
