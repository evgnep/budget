package su.nepom.budget.event

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import su.nepom.budget.db.Session
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = SubaccountContentSerializer::class)
@SerialName("SubaccountContentV1")
data class SubaccountContentV1(
  override val id: Uuid,
  val accountId: AccountId,
  val name: String,
  val rest: RawMoney,
  override val isHidden: Boolean = false,
  // not null only for deposits, see docs/deposits.md
  val deposit: DepositInfo? = null,
  // rest is not used, it is computed from the rest of the account, see utils/subaccounts.kt
  val autoRest: Boolean = false,
):StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.SUBACCOUNT
}

/**
 * Actual version of Sabaccount content
 */
typealias SubaccountContent = SubaccountContentV1

fun SubaccountContent.validate(session: Session) {
  val account = requireNotNull(session.accountDao.getById(accountId.uuid)) {
    "Account ${accountId.uuid} not found"
  }
  require(account.kind == AccountKind.MONEY) {
    "Subaccounts are only allowed for MONEY accounts, but account ${accountId.uuid} is ${account.kind}"
  }
  deposit?.validate()
  require(!autoRest || deposit == null) { "A deposit can't have an automatic rest" }
}

/**
 * Reads the old format too: `availableFrom` and `earlyWithdrawal` of the subaccount become its deposit.
 */
@OptIn(ExperimentalSerializationApi::class)
object SubaccountContentSerializer : KSerializer<SubaccountContentV1> {
  private val generated = SubaccountContentV1.generatedSerializer()

  override val descriptor = generated.descriptor

  override fun serialize(encoder: Encoder, value: SubaccountContentV1) = generated.serialize(encoder, value)

  override fun deserialize(decoder: Decoder): SubaccountContentV1 {
    val json = decoder as? JsonDecoder ?: return generated.deserialize(decoder)
    val source = json.decodeJsonElement().jsonObject
    return json.json.decodeFromJsonElement(generated, upgrade(source, json.json.configuration.classDiscriminator))
  }

  private fun upgrade(source: JsonObject, classDiscriminator: String): JsonObject {
    val result = source.toMutableMap()
    result.remove(classDiscriminator)
    val endDate = result.remove("availableFrom")
    val early = result.remove("earlyWithdrawal")
    if ("deposit" !in result && endDate != null && endDate != JsonNull) {
      val deposit = buildMap {
        put("endDate", endDate)
        if (early != null) put("earlyWithdrawal", early)
      }
      result["deposit"] = JsonObject(deposit)
    }
    return JsonObject(result)
  }
}
