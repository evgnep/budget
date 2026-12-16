package su.nepom.budget.utils

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class SubaccountsTest {
  private val account = AccountId(Uuid("acc"))

  private fun sub(name: String, rest: Long, auto: Boolean = false, hidden: Boolean = false) =
    SubaccountContent(Uuid(name), account, name, RawMoney(rest), hidden, autoRest = auto)

  private fun rests(accountRest: Long, vararg subaccounts: SubaccountContent) =
    withAutoRest(subaccounts.toList(), RawMoney(accountRest)).map { it.rest.value }

  @Test
  fun `automatic subaccount gets what is left`() {
    val rests = rests(1000, sub("Вклад 1", 600), sub("Карта", 0, auto = true), sub("Вклад 2", 100, hidden = true))
    assertThat(rests).containsExactly(600L, 400L, 100L)
  }

  @Test
  fun `automatic rest can be less than zero`() {
    assertThat(rests(500, sub("Вклад 1", 600), sub("Карта", 0, auto = true))).containsExactly(600L, -100L)
  }

  @Test
  fun `only the first automatic subaccount by name gets the money`() {
    assertThat(rests(500, sub("Карта 2", 0, auto = true), sub("Карта 1", 0, auto = true))).containsExactly(0L, 500L)
  }
}
