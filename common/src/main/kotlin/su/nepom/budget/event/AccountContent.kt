package su.nepom.budget.event

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KeepGeneratedSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.jsonObject
import su.nepom.budget.model.AccountCode
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RestMark

@OptIn(ExperimentalSerializationApi::class)
@KeepGeneratedSerializer
@Serializable(with = AccountContentV1Serializer::class)
@SerialName("AccountContentV1")
data class AccountContentV1(
  override val id: AccountId,
  val name: String,
  val description: String,
  val currency: CurrencyId,
  val kind: AccountKind,
  val tags: Set<String>,
  val orderNo: Int,
  val hidden: Boolean = false,
  val budget: AccountBudget = AccountBudget.EMPTY,
  // group chain from root, e.g. ["A", "B", "C"]; empty means "no group"
  val groupPath: List<String> = emptyList(),
  val restMark: RestMark = RestMark.IF_NEGATIVE,
  // credit limit in minor units; 0 means "no credit limit"
  val creditLimit: RawMoney = RawMoney.ZERO,
  /**
   * If set, then this account and another account with b.currency = this.pairCurrency
   * and b.pairCurrency = this.currency are considered as a pair of currency exchange accounts.
   * this.kind and b.kind must be BUDGET. Exactly one b should exist
   */
  val pairCurrency: CurrencyId? = null,
  val revisionSchedule: RevisionSchedule = RevisionSchedule.EMPTY,
  // who this account belongs to, e.g. in a multi-user household; null = no particular owner
  val owner: String? = null,
  // free text that helps AI agents, e.g. which bank accounts are merged into this one
  val aiDescription: String = "",
  // only for BUDGET accounts, see docs/interest.md
  val interestRole: InterestRole = InterestRole.NONE,
  // only for BUDGET accounts, see docs/distribution.md
  val coverOverspend: Boolean = false,
  val excludeFromCoverage: Boolean = false,
  // only for BUDGET accounts, >= 0, a smaller value is covered first, see docs/coverage.md
  val coveragePriority: Int = 0,
) : StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.ACCOUNT

  val isBudgeted get() = kind == AccountKind.BUDGET && budget.isActive

  override val isHidden get() = hidden
}

/**
 * Actual version of Account content
 */
typealias AccountContent = AccountContentV1

fun makeAccountCode(name: String, kind: AccountKind) = AccountCode("$name ${kind.name}")

// ignores old "showOnMain" field from json of previously saved events, field itself is removed
object AccountContentV1Serializer :
  JsonTransformingSerializer<AccountContentV1>(AccountContentV1.generatedSerializer()) {
  override fun transformDeserialize(element: JsonElement): JsonElement =
    JsonObject(element.jsonObject.filterKeys { it != "showOnMain" && it != "type" })
}