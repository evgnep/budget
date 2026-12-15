package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.junit.jupiter.api.Test
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class CoveragePoolContentTest {
  private val pool = CoveragePoolContent(
    id = Uuid("pool"),
    name = "Подушка",
    accounts = listOf(AccountId(Uuid("a1")), AccountId(Uuid("a2"))),
    rule = ImmediateCoverageRule,
  )

  @ParameterizedTest
  @MethodSource("rules")
  fun `rule survives json round trip`(rule: CoverageRule) {
    val content = pool.copy(rule = rule, allowedTags = setOf("Страна 1", "Наличные"), orderNo = 3)
    val string = Json.encodeToString(content as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(content)
  }

  @ParameterizedTest
  @MethodSource("rules")
  fun `valid rule passes validation`(rule: CoverageRule) {
    assertThatCode { pool.copy(rule = rule).validate() }.doesNotThrowAnyException()
  }

  @Test
  fun `pool without optional fields is read`() {
    val string = """{"type":"CoveragePoolContentV1","id":"pool","name":"Подушка","accounts":[],""" +
        """"rule":{"type":"ByDate","date":"2027-06-01"}}"""
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(
      pool.copy(accounts = emptyList(), rule = ByDateCoverageRule(LocalDate(2027, 6, 1)))
    )
  }

  @Test
  fun `empty name is not valid`() {
    assertThatThrownBy { pool.copy(name = " ").validate() }.hasMessageContaining("name is empty")
  }

  @Test
  fun `the same account twice is not valid`() {
    assertThatThrownBy { pool.copy(accounts = listOf(pool.accounts[0], pool.accounts[0])).validate() }
      .hasMessageContaining("the same account twice")
  }

  @Test
  fun `empty tag is not valid`() {
    assertThatThrownBy { pool.copy(allowedTags = setOf("")).validate() }.hasMessageContaining("empty tag")
  }

  @Test
  fun `spread with wrong numbers is not valid`() {
    assertThatThrownBy { pool.copy(rule = SpreadCoverageRule(-1, 10, 12)).validate() }
      .hasMessageContaining("must not be negative")
    assertThatThrownBy { pool.copy(rule = SpreadCoverageRule(1, 29, 12)).validate() }
      .hasMessageContaining("1..28")
    assertThatThrownBy { pool.copy(rule = SpreadCoverageRule(1, 0, 12)).validate() }
      .hasMessageContaining("1..28")
    assertThatThrownBy { pool.copy(rule = SpreadCoverageRule(1, 10, 0)).validate() }
      .hasMessageContaining("at least 1")
  }

  @Test
  fun `schedule without rows or with not positive amount is not valid`() {
    assertThatThrownBy { pool.copy(rule = ScheduleCoverageRule(emptyList())).validate() }
      .hasMessageContaining("no rows")
    val row = CoverageScheduleRow(LocalDate(2027, 1, 1), RawMoney(0), CurrencyId(Uuid("c1")))
    assertThatThrownBy { pool.copy(rule = ScheduleCoverageRule(listOf(row))).validate() }
      .hasMessageContaining("must be positive")
  }

  companion object {
    @JvmStatic
    fun rules(): List<CoverageRule> = listOf(
      ImmediateCoverageRule,
      ByDateCoverageRule(LocalDate(2027, 6, 1)),
      SpreadCoverageRule(afterMonths = 1, day = 10, months = 12),
      ScheduleCoverageRule(
        listOf(
          CoverageScheduleRow(LocalDate(2027, 3, 1), RawMoney(30000), CurrencyId(Uuid("c1"))),
          CoverageScheduleRow(LocalDate(2027, 6, 1), RawMoney(50000), CurrencyId(Uuid("c2"))),
        )
      ),
      NotNeededCoverageRule,
    )
  }
}
