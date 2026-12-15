package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class SubaccountContentJsonTest {
  private val subaccount = SubaccountContent(Uuid("sub"), AccountId(Uuid("acc")), "Вклад 1", RawMoney(1000))

  @Test
  fun `coverage fields are kept`() {
    val deposit = subaccount.copy(availableFrom = LocalDate(2027, 3, 1), earlyWithdrawal = true)
    val string = Json.encodeToString(deposit as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(deposit)
  }

  @Test
  fun `old events are available at once and without early withdrawal`() {
    val deposit = subaccount.copy(availableFrom = LocalDate(2027, 3, 1), earlyWithdrawal = true)
    val string = Json.encodeToString(deposit as StorableContent)
    val old = string.replace(",\"availableFrom\":\"2027-03-01\"", "").replace(",\"earlyWithdrawal\":true", "")
    assertThat(old).doesNotContain("availableFrom", "earlyWithdrawal")
    assertThat(Json.decodeFromString<StorableContent>(old)).isEqualTo(subaccount)
  }
}
