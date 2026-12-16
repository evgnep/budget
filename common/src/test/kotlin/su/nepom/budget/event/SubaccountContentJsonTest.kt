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
  private val deposit = subaccount.copy(
    deposit = DepositInfo(
      endDate = LocalDate(2027, 3, 1),
      openDate = LocalDate(2026, 3, 1),
      rate = 10.5,
      floatingRate = true,
      interestPayment = InterestPayment.DAILY,
      autoRenewal = true,
      freeWithdrawal = true,
      comment = "Комментарий",
    )
  )

  // json of the old format: the deposit fields were fields of the subaccount
  private fun old(fields: String): String =
    Json.encodeToString(subaccount as StorableContent).dropLast(1) + ",$fields}"

  private fun read(string: String) = Json.decodeFromString<StorableContent>(string)

  @Test
  fun `deposit is kept`() {
    val string = Json.encodeToString(deposit as StorableContent)
    assertThat(string).contains("\"type\":\"SubaccountContentV1\"")
    assertThat(read(string)).isEqualTo(deposit)
  }

  @Test
  fun `deposit is kept without the sealed type`() {
    val string = Json.encodeToString(deposit)
    assertThat(Json.decodeFromString<SubaccountContent>(string)).isEqualTo(deposit)
  }

  @Test
  fun `old date and early withdrawal become a deposit`() {
    val expected = subaccount.copy(deposit = DepositInfo(LocalDate(2027, 3, 1), earlyWithdrawal = true))
    assertThat(read(old("\"availableFrom\":\"2027-03-01\",\"earlyWithdrawal\":true"))).isEqualTo(expected)
  }

  @Test
  fun `old subaccount without a date is not a deposit`() {
    assertThat(read(old("\"availableFrom\":null"))).isEqualTo(subaccount)
    assertThat(read(old("\"earlyWithdrawal\":true"))).isEqualTo(subaccount)
  }

  @Test
  fun `subaccount without deposit fields is read`() {
    assertThat(read(Json.encodeToString(subaccount as StorableContent))).isEqualTo(subaccount)
  }
}
