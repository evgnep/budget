package su.nepom.budget.event

import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.Uuid
import java.util.UUID

class AccountContentJsonTest {
  private val account = AccountContent(
    id = AccountId(Uuid.generate()),
    name = "name",
    description = "description",
    currency = CurrencyId(Uuid.generate()),
    kind = AccountKind.BUDGET,
    tags = setOf("a", "b"),
    orderNo = 42,
  )

  @Test
  fun serialize() {
    val string = Json.encodeToString(account as StorableContent)
    val readAccount = Json.decodeFromString<StorableContent>(string)
    assertThat(readAccount).isEqualTo(account)
  }

  @Test
  fun `exclude from coverage is kept and old events are not excluded`() {
    val money = account.copy(kind = AccountKind.MONEY)
    val excluded = money.copy(excludeFromCoverage = true)
    val string = Json.encodeToString(excluded as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(excluded)

    val old = string.replace(",\"excludeFromCoverage\":true", "")
    assertThat(old).isNotEqualTo(string)
    assertThat(Json.decodeFromString<StorableContent>(old)).isEqualTo(money)
  }

  @Test
  fun `coverage priority is kept and old events have priority 0`() {
    val budget = account.copy(kind = AccountKind.BUDGET)
    val prioritized = budget.copy(coveragePriority = 3)
    val string = Json.encodeToString(prioritized as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(prioritized)

    val old = string.replace(",\"coveragePriority\":3", "")
    assertThat(old).isNotEqualTo(string)
    assertThat(Json.decodeFromString<StorableContent>(old)).isEqualTo(budget)
  }

  @Test
  fun `cover overspend is kept and old events do not cover`() {
    val covering = account.copy(coverOverspend = true)
    val string = Json.encodeToString(covering as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(covering)

    val old = string.replace(",\"coverOverspend\":true", "")
    assertThat(old).isNotEqualTo(string)
    assertThat(Json.decodeFromString<StorableContent>(old)).isEqualTo(account)
  }

  @Test
  fun `interest role is kept and old events have no role`() {
    val source = account.copy(interestRole = InterestRole.SOURCE)
    val string = Json.encodeToString(source as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(source)

    val old = string.replace(",\"interestRole\":\"SOURCE\"", "")
    assertThat(old).isNotEqualTo(string)
    assertThat(Json.decodeFromString<StorableContent>(old)).isEqualTo(account)
  }

  @Test
  fun `deserialize when showOnMain is set`() {
    var string = Json.encodeToString(account as StorableContent)
    string = string.replace("\"BUDGET\",", "\"BUDGET\",\"showOnMain\": true,")
    val readAccount = Json.decodeFromString<StorableContent>(string)
    assertThat(readAccount).isEqualTo(account)
  }
}