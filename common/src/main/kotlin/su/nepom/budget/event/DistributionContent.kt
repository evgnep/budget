package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

/**
 * Budget distribution document, see docs/distribution.md.
 * Currencies in maps are keyed by currency uuid, amounts are in minor units of that currency.
 * Base currency amounts (`total`) are in minor units of [baseCurrency].
 */
@Serializable
@SerialName("DistributionContentV1")
data class DistributionContentV1(
  override val id: Uuid,
  val date: LocalDate,
  val title: String,
  val baseCurrency: CurrencyId,
  val sourceArticle: String,
  val rates: List<Rate> = emptyList(),
  val pools: List<Pool> = emptyList(),
  val sections: List<Section> = emptyList(),
  // result of the calculation
  val transfers: List<Transfer> = emptyList(),
  // uuids of created transactions
  val transactions: List<Uuid> = emptyList(),
  override val isHidden: Boolean = false,
) : StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.DISTRIBUTION
}

/**
 * Actual version of Distribution content
 */
typealias DistributionContent = DistributionContentV1

/** 1 unit of [currency] = [value] units of the base currency */
@Serializable
data class Rate(
  val currency: Uuid,
  val value: Double,
  val source: RateSource,
)

@Serializable
enum class RateSource { INTERNAL, EXTERNAL, MANUAL }

@Serializable
data class Pool(
  val name: String,
  val manual: Boolean = false,
  val amounts: Map<Uuid, RawMoney> = emptyMap(),
)

@Serializable
enum class SectionKind { NORMAL, DEBTS }

@Serializable
data class Section(
  val title: String,
  val pool: String,
  val kind: SectionKind = SectionKind.NORMAL,
  val rows: List<Row> = emptyList(),
)

@Serializable
data class Row(
  val article: String,
  val rule: Rule,
  val temporary: Boolean = false,
  val toReview: Boolean = false,
  val result: Map<Uuid, RawMoney> = emptyMap(),
  val comment: String = "",
)

@Serializable
data class Transfer(
  val article: String,
  val from: Uuid,
  val fromAmount: RawMoney,
  val to: Uuid,
  val toAmount: RawMoney,
)

@Serializable
sealed interface Rule

/** Amounts per currency as they are */
@Serializable
@SerialName("Fixed")
data class FixedRule(val amounts: Map<Uuid, RawMoney> = emptyMap()) : Rule

/**
 * [total] in the base currency. Parts from [fixed] are in their own currencies,
 * the rest of the total is converted to [restCurrency].
 */
@Serializable
@SerialName("Total")
data class TotalRule(
  val total: RawMoney,
  val fixed: Map<Uuid, RawMoney> = emptyMap(),
  val restCurrency: Uuid,
) : Rule

/** [percent] of the whole pool, then split like [TotalRule] */
@Serializable
@SerialName("Percent")
data class PercentRule(
  val percent: Double,
  val fixed: Map<Uuid, RawMoney> = emptyMap(),
  val restCurrency: Uuid,
) : Rule

/** [percent] of what is left in the pool after all other rows, then split like [TotalRule] */
@Serializable
@SerialName("Share")
data class ShareRule(
  val percent: Double,
  val fixed: Map<Uuid, RawMoney> = emptyMap(),
  val restCurrency: Uuid,
) : Rule

/**
 * Only in a manual pool: covers the shortage of pool [pool]. [manualTotal] (base currency)
 * replaces the calculated amount if set.
 */
@Serializable
@SerialName("ShortageOf")
data class ShortageOfRule(
  val pool: String,
  val manualTotal: RawMoney? = null,
) : Rule

/** Row of a DEBTS section, made automatically */
@Serializable
@SerialName("Debt")
data object DebtRule : Rule

val Session.distributionDao: SimpleObjectDao<DistributionContent>
  get() = simpleObjectDao(ObjectKind.DISTRIBUTION)
