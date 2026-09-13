package su.nepom.budget.event

import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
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
  fun `deserialize when showOnMain is set`() {
    var string = Json.encodeToString(account as StorableContent)
    string = string.replace("\"BUDGET\",", "\"BUDGET\",\"showOnMain\": true,")
    val readAccount = Json.decodeFromString<StorableContent>(string)
    assertThat(readAccount).isEqualTo(account)
  }
}