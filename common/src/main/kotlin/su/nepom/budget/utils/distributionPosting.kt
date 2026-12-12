package su.nepom.budget.utils

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.AccountDao
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.DistributionContent
import su.nepom.budget.event.ShortageOfRule
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.distributionDao
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Uuid

// Rules of transactions of the distribution are in docs/distribution.md

class DistributionPostingException(message: String) : RuntimeException(message)

/** Transaction which the document wants to have. [key] says what it is for, it does not change between versions. */
data class PlannedTransaction(val key: String, val items: List<TransactionContentItem>)

fun distributionDescription(document: DistributionContent) = "Распределение ${document.title}"

/** The pair of accounts of exchange for [from] and [to] currencies: first is in [from], second in [to]. */
fun Session.exchangePair(from: Uuid, to: Uuid): Pair<AccountContent, AccountContent>? {
  val result = accountDao.getCurrencyExchangeAccounts(CurrencyId(from), CurrencyId(to))
  return (result as? AccountDao.CurrencyExchangeAccount.Success)?.let { it.one to it.two }
}

/**
 * Transactions of the document: one per currency (source -> articles) and one per currency transfer.
 * The order is stable for the same document.
 */
fun planDistributionTransactions(
  document: DistributionContent,
  data: DistributionData,
  exchangePair: (from: Uuid, to: Uuid) -> Pair<AccountContent, AccountContent>?,
): List<PlannedTransaction> {
  fun account(article: String, currency: Uuid): AccountContent =
    data.article(article)?.accounts?.firstOrNull { it.currency.uuid == currency }
      ?: throw DistributionPostingException(
        "Нет счёта \"$article\" в валюте ${data.currencies[currency]?.name ?: currency.id}"
      )

  val result = mutableListOf<PlannedTransaction>()

  val byCurrency = linkedMapOf<Uuid, MutableMap<AccountContent, Long>>()
  document.sections.forEach { section ->
    section.rows.filter { it.rule !is ShortageOfRule }.forEach { row ->
      row.result.filterValues { it.value != 0L }.forEach { (currency, money) ->
        byCurrency.getOrPut(currency) { linkedMapOf() }.merge(account(row.article, currency), money.value, Long::plus)
      }
    }
  }
  byCurrency.forEach { (currency, targets) ->
    val sum = targets.values.sum()
    val items = buildList {
      if (sum != 0L) add(TransactionContentItem(account(document.sourceArticle, currency).id, RawMoney(-sum)))
      targets.filterValues { it != 0L }.forEach { (account, money) ->
        add(TransactionContentItem(account.id, RawMoney(money), reservedUntil = reservedUntil(document, account)))
      }
    }
    if (items.isNotEmpty()) result += PlannedTransaction("c:${currency.id}", items)
  }

  document.transfers.filter { it.fromAmount.value != 0L || it.toAmount.value != 0L }.forEach { transfer ->
    val pair = exchangePair(transfer.from, transfer.to)
      ?: throw DistributionPostingException(
        "Нет счетов обмена для валют ${data.currencies[transfer.from]?.name} и ${data.currencies[transfer.to]?.name}"
      )
    val from = account(transfer.article, transfer.from)
    val to = account(transfer.article, transfer.to)
    result += PlannedTransaction(
      "t:${transfer.article}:${transfer.from.id}:${transfer.to.id}",
      listOf(
        TransactionContentItem(from.id, RawMoney(-transfer.fromAmount.value)),
        TransactionContentItem(pair.first.id, transfer.fromAmount),
        TransactionContentItem(to.id, transfer.toAmount),
        TransactionContentItem(pair.second.id, RawMoney(-transfer.toAmount.value)),
      )
    )
  }
  return result
}

private fun reservedUntil(document: DistributionContent, account: AccountContent): LocalDate? =
  account.budget.replenishDay?.let { nextResetDate(document.date, it) }

/**
 * What to do with transactions to bring them to the new version of the document.
 * Only the transactions in [save] are written, the document with its new list of transactions is [document].
 */
data class DistributionPostingPlan(
  val document: DistributionContent,
  val save: List<TransactionContent>,
  val created: Int,
  // existing transactions which are changed, restored or deleted
  val changed: Int,
  // changed transactions which were edited by hand, the edits are lost
  val editedByHand: List<TransactionContent>,
) {
  val isEmpty get() = save.isEmpty()
}

/**
 * [old] is the version of the document by which the existing transactions were created, null if there were none.
 * It must be a version with the same list of transactions as [document].
 */
fun Session.planDistributionPosting(
  document: DistributionContent,
  old: DistributionContent?,
  data: DistributionData,
  now: Instant = SecondsClock.now(),
  timeZone: TimeZone = TimeZone.currentSystemDefault(),
): DistributionPostingPlan {
  val planned = planDistributionTransactions(document, data, ::exchangePair)
  val oldPlanned = if (old == null || old.transactions.isEmpty()) emptyList()
  else planDistributionTransactions(old, data, ::exchangePair)
  val oldIds = old?.transactions.orEmpty()
  // without the same order there is no way to know what the transaction is for
  val comparable = oldPlanned.size == oldIds.size
  val oldByKey = oldPlanned.withIndex().associate { (i, p) -> p.key to (oldIds.getOrNull(i) to p) }

  val newDate = if (document.date == now.toLocalDateTime(timeZone).date) now else document.date.toEndOfDayInstant()
  val save = mutableListOf<TransactionContent>()
  val edited = mutableListOf<TransactionContent>()
  val ids = mutableListOf<Uuid>()
  var created = 0
  var changed = 0

  fun same(existing: TransactionContent, expected: PlannedTransaction, forDocument: DistributionContent) =
    existing.description == distributionDescription(forDocument) &&
        existing.date.toLocalDateTime(timeZone).date == forDocument.date &&
        existing.items.normalized() == expected.items.normalized()

  for (plan in planned) {
    val (oldId, oldExpected) = oldByKey[plan.key] ?: (null to null)
    val existing = oldId?.let { transactionDao.getById(it) }
    if (existing == null) {
      val id = Uuid.generate()
      ids += id
      created++
      save += TransactionContent(id, newDate, distributionDescription(document), plan.items)
      continue
    }
    ids += existing.id
    if (!existing.deleted && !same(existing, plan, document)) {
      changed++
      if (!comparable || oldExpected == null || !same(existing, oldExpected, old!!)) edited += existing
      save += existing.copy(date = newDate, description = distributionDescription(document), items = plan.items)
    } else if (existing.deleted) {
      changed++
      save += existing.copy(
        date = newDate, description = distributionDescription(document), items = plan.items, deleted = false,
      )
    }
  }

  val keptKeys = planned.map { it.key }.toSet()
  oldIds.forEachIndexed { i, id ->
    val key = oldPlanned.getOrNull(i)?.key
    if (key != null && key in keptKeys) return@forEachIndexed
    val existing = transactionDao.getById(id) ?: return@forEachIndexed
    if (existing.deleted) return@forEachIndexed
    changed++
    if (!comparable || !same(existing, oldPlanned[i], old!!)) edited += existing
    save += existing.copy(deleted = true)
  }
  return DistributionPostingPlan(document.copy(transactions = ids), save, created, changed, edited)
}

/** Writes transactions and the document in one transaction. */
fun Session.applyDistributionPosting(plan: DistributionPostingPlan) {
  inTransaction {
    plan.save.forEach { transactionDao.save(it) }
    distributionDao.save(plan.document)
  }
}

/** Transactions of the document which are not deleted yet. */
fun Session.distributionTransactions(document: DistributionContent): List<TransactionContent> =
  document.transactions.mapNotNull { transactionDao.getById(it) }.filter { !it.deleted }

/** Deletes the document, and its transactions if [withTransactions]. */
fun Session.deleteDistribution(document: DistributionContent, withTransactions: Boolean) {
  inTransaction {
    if (withTransactions) distributionTransactions(document).forEach { transactionDao.save(it.copy(deleted = true)) }
    distributionDao.save(document.copy(isHidden = true))
  }
}

// the same transaction can have its items in another order or split into several items
private fun List<TransactionContentItem>.normalized() =
  groupBy { it.account to it.reservedUntil }
    .mapValues { (_, items) -> items.sumOf { it.money.value } }
    .filterValues { it != 0L }
