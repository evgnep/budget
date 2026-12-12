package su.nepom.budget.db.sqlite

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import org.ktorm.database.Database
import org.ktorm.dsl.Query
import org.ktorm.dsl.QueryRowSet
import org.ktorm.dsl.asc
import org.ktorm.dsl.associate
import org.ktorm.dsl.count
import org.ktorm.dsl.countDistinct
import org.ktorm.dsl.desc
import org.ktorm.dsl.eq
import org.ktorm.dsl.groupBy
import org.ktorm.dsl.gt
import org.ktorm.dsl.gte
import org.ktorm.dsl.inList
import org.ktorm.dsl.innerJoin
import org.ktorm.dsl.like
import org.ktorm.dsl.limit
import org.ktorm.dsl.lt
import org.ktorm.dsl.lte
import org.ktorm.dsl.map
import org.ktorm.dsl.orderBy
import org.ktorm.dsl.select
import org.ktorm.dsl.selectDistinct
import org.ktorm.dsl.sum
import org.ktorm.dsl.where
import org.ktorm.dsl.whereWithConditions
import org.ktorm.entity.add
import org.ktorm.entity.associateTo
import org.ktorm.entity.filter
import org.ktorm.schema.ColumnDeclaring
import org.ktorm.support.sqlite.iif
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.db.model.AccountRest
import su.nepom.budget.db.sqlite.mapping.AccountRestEntity
import su.nepom.budget.db.sqlite.mapping.Accounts
import su.nepom.budget.db.sqlite.mapping.TransactionItems
import su.nepom.budget.db.sqlite.mapping.Transactions
import su.nepom.budget.db.sqlite.mapping.accountRests
import su.nepom.budget.db.sqlite.mapping.fromTransactions
import su.nepom.budget.db.sqlite.mapping.fromTransactionsSelect
import su.nepom.budget.db.sqlite.mapping.setFromTransaction
import su.nepom.budget.db.sqlite.mapping.setFromTransactionItems
import su.nepom.budget.db.sqlite.mapping.toItemAndNo
import su.nepom.budget.db.sqlite.mapping.toTransaction
import su.nepom.budget.db.sqlite.mapping.toTransactions
import su.nepom.budget.db.sqlite.mapping.toTransactionsMap
import su.nepom.budget.db.sqlite.utils.DatabaseHolder
import su.nepom.budget.db.sqlite.utils.delete
import su.nepom.budget.db.sqlite.utils.from
import su.nepom.budget.db.sqlite.utils.insert
import su.nepom.budget.db.sqlite.utils.insertBatch
import su.nepom.budget.db.sqlite.utils.toTimestamp
import su.nepom.budget.db.sqlite.utils.uuidCode
import su.nepom.budget.event.AiOrigin
import su.nepom.budget.event.Event
import su.nepom.budget.event.EventType
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.TransactionRecord
import su.nepom.budget.event.TransactionContentItemAndTransaction
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.EventCoords
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RawTurnover
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.plus
import su.nepom.budget.model.rawMoney
import su.nepom.budget.model.uuidCode
import su.nepom.budget.utils.SecondsClock

internal class SqliteTransactionDao(override val session: SqliteSession) : TransactionDao, DatabaseHolder {
  override fun getDb(): Database = session.db.database

  override fun getRecordById(id: Uuid): TransactionRecord? = session.doReadOp {
    fromTransactionsSelect().where { Transactions.uuid eq id.id }.toTransactions().firstOrNull()
  }

  override fun count(): Int = session.doReadOp {
    from(Transactions).select(org.ktorm.dsl.count()).map { it.getInt(1) }.single()
  }

  override fun save(entity: TransactionContent, ai: AiOrigin?): TransactionContent = session.doWriteOp {
    validate(entity)
    val oldEntity = getById(entity.id)
    val event = session.saveEvent(entity, if (oldEntity == null) EventType.NEW else EventType.UPDATE, ai)
      ?: session.eventDao.getLastEventForObject(entity.id, entity.objectKind)
    if (oldEntity != null) {
      delete(Transactions) { Transactions.uuid eq oldEntity.uuidCode() }
    }
    val (created, creator) = event?.let { it.created to it.creator } ?: (SecondsClock.now() to Global.currentUser)
    insert(Transactions) { setFromTransaction(entity, created, creator) }
    insertBatch(TransactionItems) { setFromTransactionItems(entity) }
    updateAccountRests(oldEntity, entity)
    entity
  }

  override fun getByQuery(query: TransactionDao.Query): List<TransactionRecord> = session.doReadOp {
    val transactionUuids = fromTransactions()
      .selectDistinct(Transactions.uuid)
      .where(query.filter)
      // uuid keeps pages stable when dates are equal
      .orderBy(query.orderByExpr(), if (query.sortBy.asc) Transactions.uuid.asc() else Transactions.uuid.desc())
      .limit(query)
      .map { it.getString(1)!! }
    if (transactionUuids.isEmpty()) emptyList()
    else fromTransactionsSelect()
      .where { Transactions.uuid inList transactionUuids }
      .orderBy(query)
      .toTransactions()
  }

  override fun countByFilter(filter: TransactionDao.Filter): Int = session.doReadOp {
    fromTransactions()
      .select(countDistinct(Transactions.uuid))
      .where(filter)
      .map { it.getInt(1) }.single()
  }

  override fun getItemsByQuery(query: TransactionDao.Query): List<TransactionContentItemAndTransaction> =
    session.doReadOp {
      data class ItemInfo(val item: TransactionContentItem, val no: Int, val transactionUuid: String)

      val itemsWithInfo: List<ItemInfo> = fromTransactions()
        .select(
          TransactionItems.transactionUuid,
          TransactionItems.accountUuid,
          TransactionItems.money,
          TransactionItems.description,
          TransactionItems.flag,
          TransactionItems.reservedUntil,
          TransactionItems.no)
        .where(query.filter)
        .orderBy(query.orderByExpr(), Transactions.uuid.asc(), TransactionItems.no.asc())
        .limit(query)
        .map { rs ->
          val (item, no) = rs.toItemAndNo()
          ItemInfo(item, no, rs.getString(1)!!)
        }
      if (itemsWithInfo.isEmpty()) return@doReadOp emptyList()
      val transactionUuids = itemsWithInfo.map { it.transactionUuid }
      val map: Map<String, Pair<TransactionRecord, MutableList<Pair<TransactionContentItem, Int>>>> =
        fromTransactionsSelect()
        .where { Transactions.uuid inList transactionUuids }
        .orderBy(query)
        .toTransactionsMap()
      itemsWithInfo.mapIndexed { index, it ->
        val transactionInfo = requireNotNull(map[it.transactionUuid]) { "Transaction ${it.transactionUuid} not found" }
        val isFirstInGroup = index == 0 || itemsWithInfo[index - 1].transactionUuid != it.transactionUuid
        TransactionContentItemAndTransaction(it.item, it.no, isFirstInGroup, transactionInfo.toTransaction())
      }
    }

  override fun countItemsByFilter(filter: TransactionDao.Filter): Int = session.doReadOp {
    fromTransactions()
      .select(count(TransactionItems.id))
      .where(filter)
      .map { it.getInt(1) }.single()
  }

  override fun accountRest(accounts: Set<AccountId>, forDate: Instant?): Map<AccountId, RawMoney> = session.doReadOp {
    if (forDate == null) session.db.accountRestCache.getAll().let {
      if (accounts.isEmpty()) it
      else it.filterKeys { k -> k in accounts }
    } else from(TransactionItems)
      .select(TransactionItems.accountUuid, sum(TransactionItems.money))
      .whereWithConditions {
        it.add(TransactionItems.transactionDeleted eq false)
        it.add(TransactionItems.transactionDate lte forDate.toTimestamp())
        if (accounts.isNotEmpty()) {
          it.add(TransactionItems.accountUuid inList accounts.map { c -> c.uuidCode() })
        }
      }
      .groupBy(TransactionItems.accountUuid)
      .associate { AccountId(Uuid(it[TransactionItems.accountUuid]!!)) to RawMoney(it.getLong(2)) }
  }

  override fun sumReservedByAccount(accounts: Set<AccountId>, today: LocalDate): Map<AccountId, RawMoney> =
    session.doReadOp {
      from(TransactionItems)
        .select(TransactionItems.accountUuid, sum(TransactionItems.money))
        .whereWithConditions {
          it.add(TransactionItems.transactionDeleted eq false)
          it.add(TransactionItems.reservedUntil gt today.toString())
          if (accounts.isNotEmpty()) {
            it.add(TransactionItems.accountUuid inList accounts.map { a -> a.uuidCode() })
          }
        }
        .groupBy(TransactionItems.accountUuid)
        .associate { AccountId(Uuid(it[TransactionItems.accountUuid]!!)) to RawMoney(it.getLong(2)) }
    }

  override fun accountTurnover(
    accounts: Set<AccountId>,
    dateRange: ClosedRange<Instant>?
  ): Map<AccountId, RawTurnover> = session.doReadOp {
    from(TransactionItems)
      .select(
        TransactionItems.accountUuid,
        turnoverSumIncome(),
        turnoverSumExpenditure()
      )
      .whereWithConditions {
        if (accounts.isNotEmpty()) it.add(TransactionItems.accountUuid inList accounts.map { a -> a.uuidCode() })
        it.addTurnoverWhere(dateRange)
      }
      .groupBy(TransactionItems.accountUuid)
      .associate { AccountId(Uuid(it[TransactionItems.accountUuid]!!)) to it.toRawTurnover() }
  }

  override fun currencyRest(currencies: Set<CurrencyId>, forDate: Instant?): Map<CurrencyId, RawMoney> =
    session.doReadOp {
      if (forDate == null) {
        val accountRests = session.db.accountRestCache.getAll()
        val allAccountsByCurrency = session.db.accountCache.getAll().values
          .filter { it.kind == AccountKind.MONEY }
          .groupBy { it.currency }
        currencies.ifEmpty { session.db.currencyCache.getAll().keys }.associateWith { currency ->
          allAccountsByCurrency[currency]
            ?.fold(RawMoney.ZERO) { total, it -> total + (accountRests[it.id] ?: RawMoney.ZERO) }
            ?: RawMoney.ZERO
        }
      } else from(TransactionItems)
        .innerJoin(Accounts, on = Accounts.uuid eq TransactionItems.accountUuid)
        .select(Accounts.currencyUuid, sum(TransactionItems.money))
        .whereWithConditions {
          it.add(Accounts.kind eq AccountKind.MONEY.code)
          it.add(TransactionItems.transactionDeleted eq false)
          it.add(TransactionItems.transactionDate lte forDate.toTimestamp())
          if (currencies.isNotEmpty()) {
            it.add(Accounts.currencyUuid inList currencies.map { c -> c.uuidCode() })
          }
        }
        .groupBy(Accounts.currencyUuid)
        .associate { CurrencyId(Uuid(it[Accounts.currencyUuid]!!)) to RawMoney(it.getLong(2)) }
    }

  override fun currencyTurnover(
    currencies: Set<CurrencyId>,
    dateRange: ClosedRange<Instant>?
  ): Map<CurrencyId, RawTurnover> = session.doReadOp {
    from(TransactionItems)
      .innerJoin(Accounts, on = TransactionItems.accountUuid eq Accounts.uuid)
      .select(
        Accounts.currencyUuid,
        turnoverSumIncome(),
        turnoverSumExpenditure()
      )
      .whereWithConditions {
        it.add(Accounts.kind eq AccountKind.MONEY.code)
        if (currencies.isNotEmpty()) it.add(Accounts.currencyUuid inList currencies.map { c -> c.uuidCode() })
        it.addTurnoverWhere(dateRange)
      }
      .groupBy(Accounts.currencyUuid)
      .associate { CurrencyId(Uuid(it[Accounts.currencyUuid]!!)) to it.toRawTurnover() }
  }

  private fun validate(entity: TransactionContent) {
    require(entity.items.size >= 1) { "Transaction must contain at least one item" }
    val totalByCurrencyAndKind: Map<Pair<Uuid, AccountKind>, RawMoney> = entity.items.groupingBy {
      val account = session.db.accountCache.getOrThrow(it.account)
      account.currency.uuid to account.kind
    }.fold(RawMoney.ZERO) { acc, it -> it.money + acc }
    totalByCurrencyAndKind.forEach { (currencyAndKind, total) ->
      val (currency, kind) = currencyAndKind
      if (total.value != 0L) {
        val other = totalByCurrencyAndKind[currency to kind.invert()]
        require(other == total) { "Totals for currency $currency in BUDGET and MONEY must be equal" }
      }
    }
  }

  private fun updateAccountRests(oldEntity: TransactionContent?, newEntity: TransactionContent) {
    if ((oldEntity == null || oldEntity.deleted) && newEntity.deleted) return
    val accountIds = buildSet<String> {
      oldEntity?.items?.forEach { add(it.account.uuidCode()) }
      newEntity.items.forEach { add(it.account.uuidCode()) }
    }
    val rests: MutableMap<String, Pair<AccountRestEntity, Boolean>> =
      accountRests.filter { it.uuid inList accountIds }.associateTo(mutableMapOf()) { it.uuid to (it to false) }
    oldEntity?.items?.forEach { it.updateRests(rests, -1, oldEntity.deleted) }
    newEntity.items.forEach { it.updateRests(rests, 1, newEntity.deleted) }
    rests.values.forEach { (restEntity, isNew) ->
      if (isNew) accountRests.add(restEntity)
      else restEntity.flushChanges()
      val accountId = AccountId(Uuid(restEntity.uuid))
      val rawMoney = restEntity.rest.rawMoney
      session.db.accountRestCache.setInTransaction(accountId, rawMoney)
      restAccountRestEvent(accountId, rawMoney)
    }
  }

  private fun restAccountRestEvent(accountId: AccountId, rest: RawMoney) {
    session.db.eventsNotifier.addEvent(
      Db.SubscribeKind.ACCOUNT_REST,
      Event(
        EventCoords(Global.currentPlace, 0),
        SecondsClock.now(),
        Global.currentUser,
        EventType.UPDATE,
        listOf(),
        AccountRest(accountId, rest)
      )
    )
  }

  private fun TransactionContentItem.updateRests(
    rests: MutableMap<String, Pair<AccountRestEntity, Boolean>>,
    multiplier: Int,
    deleted: Boolean
  ) {
    val moneyToAdd = if (deleted) 0 else multiplier * money.value
    rests.compute(account.uuidCode()) { _, accountRest ->
      if (accountRest == null) AccountRestEntity {
        uuid = account.uuidCode()
        name = session.db.accountCache.getOrThrow(account).name
        rest = moneyToAdd
      } to true
      else {
        accountRest.first.rest += moneyToAdd
        accountRest
      }
    }
  }

  private fun Query.where(filter: TransactionDao.Filter) =
    whereWithConditions { conditions ->
      filter.from?.let { conditions.add(Transactions.date gte it.toTimestamp()) }
      filter.to?.let { conditions.add(Transactions.date lte it.toTimestamp()) }
      filter.accounts.takeIf { it.isNotEmpty() }
        ?.let { conditions.add(TransactionItems.accountUuid inList it.map { a -> a.uuidCode() }) }
      filter.amount?.let { amount ->
        amount.min?.let { conditions.add(TransactionItems.money gte it.value) }
        amount.max?.let { conditions.add(TransactionItems.money lte it.value) }
      }
      filter.deleted?.let { conditions.add(TransactionItems.transactionDeleted eq it) }
      filter.descriptionLike?.let { conditions.add(Transactions.description like it) }
      filter.flag?.let { conditions.add(Transactions.flag eq it) }
      filter.currency?.let { conditions.add(TransactionItems.accountUuid inList accountUuidsByCurrency(it)) }
      filter.uuids.takeIf { it.isNotEmpty() }
        ?.let { conditions.add(Transactions.uuid inList it.map { u -> u.id }) }
    }

  // a plain select on Accounts alone (no join into the transactions query) - keeps the currency
  // filter from forcing every transaction query to carry an extra join
  private fun accountUuidsByCurrency(currency: CurrencyId): List<String> =
    from(Accounts)
      .select(Accounts.uuid)
      .where { Accounts.currencyUuid eq currency.uuidCode() }
      .map { it.getString(1)!! }

  private fun Query.orderBy(query: TransactionDao.Query) =
    orderBy(query.orderByExpr())

  private fun TransactionDao.Query.orderByExpr() =
    when (sortBy.field) {
      TransactionDao.SortField.TRANSACTION_DATE -> Transactions.date
      TransactionDao.SortField.MODIFIED_AT -> Transactions.modifiedAt
    }.run { if (sortBy.asc) asc() else desc() }

  private fun Query.limit(query: TransactionDao.Query) = limit(query.offset, query.limit)
}

private fun turnoverSumExpenditure() = sum(
  iif(
    TransactionItems.money lt 0,
    TransactionItems.money,
    TransactionItems.money.wrapArgument(0)
  )
)

private fun turnoverSumIncome() = sum(
  iif(
    TransactionItems.money gt 0,
    TransactionItems.money,
    TransactionItems.money.wrapArgument(0)
  )
)

private fun MutableList<ColumnDeclaring<Boolean>>.addTurnoverWhere(dateRange: ClosedRange<Instant>?) {
  add(TransactionItems.transactionDeleted eq false)
  if (dateRange != null) {
    add(TransactionItems.transactionDate gte dateRange.start.toTimestamp())
    add(TransactionItems.transactionDate lte dateRange.endInclusive.toTimestamp())
  }
}

private fun QueryRowSet.toRawTurnover() = RawTurnover.fromLong(getLong(2), getLong(3))