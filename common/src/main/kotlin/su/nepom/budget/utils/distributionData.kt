package su.nepom.budget.utils

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.AccountDao
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.DistributionContent
import su.nepom.budget.event.Pool
import su.nepom.budget.event.Rate
import su.nepom.budget.event.RateSource
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.minus
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.time.Duration.Companion.milliseconds

// Rules of the distribution of the budget are in docs/distribution.md

private const val MAX_DOCUMENT_TRANSACTIONS = 10_000

/** Budget accounts with the same name in different currencies. */
data class DistributionArticle(val name: String, val accounts: List<AccountContent>) {
  val coverOverspend get() = accounts.any { it.coverOverspend }
}

class DistributionDataException(message: String) : RuntimeException(message)

data class DistributionData(
  val currencies: Map<Uuid, CurrencyContent>,
  val articles: List<DistributionArticle>,
  // rests at the end of the document date, without transactions of the document
  val rests: Map<AccountId, RawMoney>,
) {
  fun article(name: String): DistributionArticle? = articles.firstOrNull { it.name == name }

  fun articleRest(article: DistributionArticle) =
    ArticleRest(article.name, article.coverOverspend, article.accounts.associate {
      it.currency.uuid to (rests[it.id] ?: RawMoney.ZERO)
    })

  fun articleRests() = articles.map(::articleRest)

  fun input(document: DistributionContent) =
    DistributionInput(document, currencies.mapValues { it.value.digitsAfterPoint }, articleRests())

  /**
   * Default amounts of pools: the manual ones are kept, the normal one is the rest of the source
   * without the manual ones.
   */
  fun defaultPools(document: DistributionContent): List<Pool> {
    val source = article(document.sourceArticle)
      ?: throw DistributionDataException("Нет статьи \"${document.sourceArticle}\"")
    val sourceRest = articleRest(source).rests
    val manual = document.pools.filter { it.manual }
    val normal = document.pools.firstOrNull { !it.manual }
    return document.pools.map { pool ->
      if (pool.manual || pool != normal) pool
      else pool.copy(amounts = sourceRest.mapValues { (currency, rest) ->
        RawMoney(rest.value - manual.sumOf { it.amounts[currency]?.value ?: 0L })
      }.filterValues { it.value != 0L })
    }
  }
}

/**
 * Loads currencies, articles and rests. Transactions with uuids [documentTransactions] are not counted,
 * otherwise the calculation would change after they are created.
 */
fun Session.loadDistributionData(
  date: LocalDate,
  documentTransactions: Set<Uuid> = emptySet(),
  timeZone: TimeZone = TimeZone.currentSystemDefault(),
): DistributionData {
  val currencies = currencyDao.getAll().associateBy { it.id.uuid }
  val articles = accountDao.getAll()
    .filter { it.kind == AccountKind.BUDGET && !it.hidden }
    .groupBy { it.name }
    .map { (name, accounts) ->
      val duplicated = accounts.groupBy { it.currency.uuid }.filterValues { it.size > 1 }.keys
      if (duplicated.isNotEmpty()) {
        val currency = currencies[duplicated.first()]?.name ?: duplicated.first().id
        throw DistributionDataException("Статья \"$name\": несколько счетов в валюте $currency")
      }
      DistributionArticle(name, accounts.sortedBy { it.orderNo })
    }
  val accountIds = articles.flatMap { a -> a.accounts.map { it.id } }.toSet()
  if (accountIds.isEmpty()) return DistributionData(currencies, articles, emptyMap())

  val end = date.endOfDay(timeZone)
  val rests = transactionDao.accountRest(accountIds, end).toMutableMap()
  if (documentTransactions.isNotEmpty()) {
    val filter = TransactionDao.Filter(accounts = accountIds, uuids = documentTransactions)
    transactionDao.getItemsByQuery(TransactionDao.Query(filter, limit = MAX_DOCUMENT_TRANSACTIONS))
      .filter { it.content.date <= end }
      .forEach { rests.merge(it.item.account, it.item.money, RawMoney::minus) }
  }
  return DistributionData(currencies, articles, rests)
}

/**
 * Internal rate: the rest of the pair of exchange accounts (see `AccountContent.pairCurrency`).
 * 1 unit of [currency] = result units of [base]. Null if there is no pair or one of the rests is zero.
 */
fun Session.internalRate(currency: CurrencyContent, base: CurrencyContent): Double? {
  val pair = accountDao.getCurrencyExchangeAccounts(currency.id, base.id) as? AccountDao.CurrencyExchangeAccount.Success
    ?: return null
  val rests = transactionDao.accountRest(setOf(pair.one.id, pair.two.id))
  val restOne = (rests[pair.one.id] ?: RawMoney.ZERO).toBigDecimal(currency.digitsAfterPoint)
  val restTwo = (rests[pair.two.id] ?: RawMoney.ZERO).toBigDecimal(base.digitsAfterPoint)
  if (restOne.signum() == 0 || restTwo.signum() == 0) return null
  // one account of the pair always has a negative rest, the other one positive
  return restTwo.divide(restOne, 10, RoundingMode.HALF_UP).negate().toDouble().takeIf { it > 0 }
}

/** 1 unit of [currency] = result units of [base] by the rates of one day, null if there are no such rates. */
fun externalRate(rates: CurrenciesExchangeRatesContent?, currency: CurrencyContent, base: CurrencyContent): Double? {
  if (rates == null) return null
  val rateFrom = rates.rates[currency.officialCode.lowercase()]?.takeIf { it > 0 } ?: return null
  val rateTo = rates.rates[base.officialCode.lowercase()] ?: return null
  return BigDecimal.valueOf(rateTo).divide(BigDecimal.valueOf(rateFrom), 10, RoundingMode.HALF_UP).toDouble()
}

data class RateInfo(val rate: Rate, val internal: Double?, val external: Double?)

/**
 * Rates of all currencies except the base one. Manual rates of [previous] are kept
 * if [keepManual], otherwise the internal rate is used, or the external one if there is no internal.
 * Currencies without any rate are skipped.
 */
fun Session.distributionRates(
  data: DistributionData,
  base: CurrencyId,
  externalRates: CurrenciesExchangeRatesContent?,
  previous: List<Rate> = emptyList(),
  keepManual: Boolean = true,
): List<RateInfo> {
  val baseCurrency = data.currencies[base.uuid] ?: throw DistributionDataException("Нет базовой валюты")
  return data.currencies.values.filter { it.id.uuid != base.uuid && !it.hidden }.mapNotNull { currency ->
    val internal = internalRate(currency, baseCurrency)
    val external = externalRate(externalRates, currency, baseCurrency)
    val manual = previous.firstOrNull { it.currency == currency.id.uuid && it.source == RateSource.MANUAL }
    val rate = when {
      keepManual && manual != null -> manual
      internal != null -> Rate(currency.id.uuid, internal, RateSource.INTERNAL)
      external != null -> Rate(currency.id.uuid, external, RateSource.EXTERNAL)
      else -> return@mapNotNull null
    }
    RateInfo(rate, internal, external)
  }
}

private fun LocalDate.endOfDay(timeZone: TimeZone): Instant =
  plus(1, DateTimeUnit.DAY).atStartOfDayIn(timeZone) - 1.milliseconds
