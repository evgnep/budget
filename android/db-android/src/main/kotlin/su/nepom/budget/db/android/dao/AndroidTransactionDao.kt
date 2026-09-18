package su.nepom.budget.db.android.dao

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.impl.inClause
import su.nepom.budget.db.android.impl.rows
import su.nepom.budget.db.android.mapping.toItemRows
import su.nepom.budget.db.android.mapping.toMillis
import su.nepom.budget.db.android.mapping.toRow
import su.nepom.budget.db.android.mapping.uuidCode
import su.nepom.budget.db.android.room.AccountRestRow
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.db.model.AccountRest
import su.nepom.budget.event.Event
import su.nepom.budget.event.EventType
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.event.TransactionContextItemAndTransaction
import su.nepom.budget.event.TransactionRecord
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.EventCoords
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.RawTurnover
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.plus
import su.nepom.budget.model.uuidCode
import su.nepom.budget.utils.SecondsClock

internal class AndroidTransactionDao(override val session: AndroidSession) : TransactionDao {
    private val room get() = session.room

    override fun getRecordById(id: Uuid): TransactionRecord? = session.doReadOp { readRecordById(id) }

    private fun readRecordById(id: Uuid): TransactionRecord? {
        val joined = room.rows(
            "SELECT t.uuid, t.date, t.description, t.flag, t.deleted, t.modified_at, t.modified_by, " +
                "i.account_uuid, i.money, i.description, i.flag, i.reserved_until, i.no " +
                "FROM transaction_item i JOIN `transaction` t ON i.transaction_uuid = t.uuid " +
                "WHERE t.uuid = ?",
            arrayOf(id.id),
        ) { it.toJoinedRow() }
        if (joined.isEmpty()) return null
        return assembleTransactions(joined).first()
    }

    override fun count(): Int = session.doReadOp {
        room.rows("SELECT count(*) FROM `transaction`") { it.getInt(0) }.first()
    }

    override fun save(entity: TransactionContent): TransactionContent = session.doWriteOp {
        validate(entity)
        val old = readRecordById(entity.id.uuid)?.transaction
        val event = session.saveEvent(entity, if (old == null) EventType.NEW else EventType.UPDATE)
        val (created, creator) = event?.let { it.created to it.creator } ?: (SecondsClock.now() to Global.currentUser)
        if (old != null) {
            room.transactions().deleteItemsByTransaction(entity.uuidCode())
            room.transactions().deleteById(entity.uuidCode())
        }
        room.transactions().insert(entity.toRow(created, creator))
        room.transactions().insertItems(entity.toItemRows())
        updateAccountRests(old, entity)
        entity
    }

    override fun getByQuery(query: TransactionDao.Query): List<TransactionRecord> = session.doReadOp {
        val order = orderDirection(query.sortBy)
        val column = sortColumn(query.sortBy)
        val (where, args) = buildWhere(query.filter)
        val uuids = room.rows(
            "SELECT DISTINCT t.uuid FROM transaction_item i JOIN `transaction` t ON i.transaction_uuid = t.uuid " +
                "$where ORDER BY $column $order LIMIT ? OFFSET ?",
            (args.toList() + listOf(query.limit, query.offset)).toTypedArray(),
        ) { it.getString(0) }
        if (uuids.isEmpty()) return@doReadOp emptyList()

        val placeholders = inClause(uuids.size)
        val joined = room.rows(
            "SELECT t.uuid, t.date, t.description, t.flag, t.deleted, t.modified_at, t.modified_by, " +
                "i.account_uuid, i.money, i.description, i.flag, i.reserved_until, i.no " +
                "FROM transaction_item i JOIN `transaction` t ON i.transaction_uuid = t.uuid " +
                "WHERE t.uuid IN ($placeholders) ORDER BY $column $order",
            uuids.toTypedArray<Any?>(),
        ) { it.toJoinedRow() }
        assembleTransactions(joined)
    }

    override fun countByFilter(filter: TransactionDao.Filter): Int = session.doReadOp {
        val (where, args) = buildWhere(filter)
        room.rows(
            "SELECT count(DISTINCT t.uuid) FROM transaction_item i " +
                "JOIN `transaction` t ON i.transaction_uuid = t.uuid $where",
            args,
        ) { it.getInt(0) }.first()
    }

    override fun getItemsByQuery(query: TransactionDao.Query): List<TransactionContextItemAndTransaction> =
        session.doReadOp {
            val order = orderDirection(query.sortBy)
            val column = sortColumn(query.sortBy)
            val (where, args) = buildWhere(query.filter)
            data class ItemInfo(val item: TransactionContentItem, val no: Int, val transactionUuid: String)

            val itemsWithInfo = room.rows(
                "SELECT i.transaction_uuid, i.account_uuid, i.money, i.description, i.flag, i.reserved_until, i.no " +
                    "FROM transaction_item i JOIN `transaction` t ON i.transaction_uuid = t.uuid " +
                    "$where ORDER BY $column $order, t.uuid ASC, i.no ASC LIMIT ? OFFSET ?",
                (args.toList() + listOf(query.limit, query.offset)).toTypedArray(),
            ) { c ->
                ItemInfo(
                    TransactionContentItem(
                        AccountId(Uuid(c.getString(1))),
                        RawMoney(c.getLong(2)),
                        c.getString(3),
                        c.getInt(4) != 0,
                        if (c.isNull(5)) null else LocalDate.parse(c.getString(5)),
                    ),
                    c.getInt(6),
                    c.getString(0),
                )
            }
            if (itemsWithInfo.isEmpty()) return@doReadOp emptyList()

            val transactionUuids = itemsWithInfo.map { it.transactionUuid }.distinct()
            val placeholders = inClause(transactionUuids.size)
            val joined = room.rows(
                "SELECT t.uuid, t.date, t.description, t.flag, t.deleted, t.modified_at, t.modified_by, " +
                    "i.account_uuid, i.money, i.description, i.flag, i.reserved_until, i.no " +
                    "FROM transaction_item i JOIN `transaction` t ON i.transaction_uuid = t.uuid " +
                    "WHERE t.uuid IN ($placeholders)",
                transactionUuids.toTypedArray<Any?>(),
            ) { it.toJoinedRow() }
            val recordsByUuid = assembleTransactions(joined).associateBy { it.transaction.id.id }

            itemsWithInfo.mapIndexed { index, info ->
                val record = requireNotNull(recordsByUuid[info.transactionUuid]) {
                    "Transaction ${info.transactionUuid} not found"
                }
                val isFirstInGroup = index == 0 || itemsWithInfo[index - 1].transactionUuid != info.transactionUuid
                TransactionContextItemAndTransaction(info.item, info.no, isFirstInGroup, record)
            }
        }

    override fun countItemsByFilter(filter: TransactionDao.Filter): Int = session.doReadOp {
        val (where, args) = buildWhere(filter)
        room.rows(
            "SELECT count(*) FROM transaction_item i JOIN `transaction` t ON i.transaction_uuid = t.uuid $where",
            args,
        ) { it.getInt(0) }.first()
    }

    override fun accountRest(accounts: Set<AccountId>, forDate: Instant?): Map<AccountId, RawMoney> =
        session.doReadOp {
            if (forDate == null) {
                session.db.accountRestCache.getAll().let { all ->
                    if (accounts.isEmpty()) all else all.filterKeys { it in accounts }
                }
            } else {
                val filterAccounts = accounts.isNotEmpty()
                val sql = buildString {
                    append("SELECT account_uuid, sum(money) FROM transaction_item ")
                    append("WHERE transaction_deleted = 0 AND transaction_date <= ? ")
                    if (filterAccounts) append("AND account_uuid IN (${inClause(accounts.size)}) ")
                    append("GROUP BY account_uuid")
                }
                val args = buildList<Any?> {
                    add(forDate.toMillis())
                    if (filterAccounts) addAll(accounts.map { it.uuidCode() })
                }.toTypedArray()
                room.rows(sql, args) { AccountId(Uuid(it.getString(0))) to RawMoney(it.getLong(1)) }.toMap()
            }
        }

    override fun sumReservedByAccount(accounts: Set<AccountId>, today: LocalDate): Map<AccountId, RawMoney> =
        session.doReadOp {
            val filterAccounts = accounts.isNotEmpty()
            val sql = buildString {
                append("SELECT account_uuid, sum(money) FROM transaction_item ")
                append("WHERE transaction_deleted = 0 AND reserved_until > ? ")
                if (filterAccounts) append("AND account_uuid IN (${inClause(accounts.size)}) ")
                append("GROUP BY account_uuid")
            }
            val args = buildList<Any?> {
                add(today.toString())
                if (filterAccounts) addAll(accounts.map { it.uuidCode() })
            }.toTypedArray()
            room.rows(sql, args) { AccountId(Uuid(it.getString(0))) to RawMoney(it.getLong(1)) }.toMap()
        }

    override fun accountTurnover(
        accounts: Set<AccountId>,
        dateRange: ClosedRange<Instant>?,
    ): Map<AccountId, RawTurnover> = session.doReadOp {
        val filterAccounts = accounts.isNotEmpty()
        val sql = buildString {
            append("SELECT account_uuid, ")
            append("sum(CASE WHEN money > 0 THEN money ELSE 0 END), ")
            append("sum(CASE WHEN money < 0 THEN money ELSE 0 END) ")
            append("FROM transaction_item WHERE transaction_deleted = 0 ")
            if (dateRange != null) append("AND transaction_date >= ? AND transaction_date <= ? ")
            if (filterAccounts) append("AND account_uuid IN (${inClause(accounts.size)}) ")
            append("GROUP BY account_uuid")
        }
        val args = buildList<Any?> {
            if (dateRange != null) {
                add(dateRange.start.toMillis())
                add(dateRange.endInclusive.toMillis())
            }
            if (filterAccounts) addAll(accounts.map { it.uuidCode() })
        }.toTypedArray()
        room.rows(sql, args) {
            AccountId(Uuid(it.getString(0))) to RawTurnover.fromLong(it.getLong(1), it.getLong(2))
        }.toMap()
    }

    override fun currencyRest(currencies: Set<CurrencyId>, forDate: Instant?): Map<CurrencyId, RawMoney> =
        session.doReadOp {
            if (forDate == null) {
                val accountRests = session.db.accountRestCache.getAll()
                val moneyAccountsByCurrency = session.db.accountCache.getAll().values
                    .filter { it.kind == AccountKind.MONEY }
                    .groupBy { it.currency }
                val target = currencies.ifEmpty { session.db.currencyCache.getAll().keys }
                target.associateWith { currency ->
                    moneyAccountsByCurrency[currency]
                        ?.fold(RawMoney.ZERO) { total, acc -> total + (accountRests[acc.id] ?: RawMoney.ZERO) }
                        ?: RawMoney.ZERO
                }
            } else {
                val filterCurrencies = currencies.isNotEmpty()
                val sql = buildString {
                    append("SELECT a.currency_uuid, sum(i.money) FROM transaction_item i ")
                    append("JOIN account a ON a.uuid = i.account_uuid ")
                    append("WHERE a.kind = ? AND i.transaction_deleted = 0 AND i.transaction_date <= ? ")
                    if (filterCurrencies) append("AND a.currency_uuid IN (${inClause(currencies.size)}) ")
                    append("GROUP BY a.currency_uuid")
                }
                val args = buildList<Any?> {
                    add(AccountKind.MONEY.code)
                    add(forDate.toMillis())
                    if (filterCurrencies) addAll(currencies.map { it.uuidCode() })
                }.toTypedArray()
                room.rows(sql, args) { CurrencyId(Uuid(it.getString(0))) to RawMoney(it.getLong(1)) }.toMap()
            }
        }

    override fun currencyTurnover(
        currencies: Set<CurrencyId>,
        dateRange: ClosedRange<Instant>?,
    ): Map<CurrencyId, RawTurnover> = session.doReadOp {
        val filterCurrencies = currencies.isNotEmpty()
        val sql = buildString {
            append("SELECT a.currency_uuid, ")
            append("sum(CASE WHEN i.money > 0 THEN i.money ELSE 0 END), ")
            append("sum(CASE WHEN i.money < 0 THEN i.money ELSE 0 END) ")
            append("FROM transaction_item i JOIN account a ON a.uuid = i.account_uuid ")
            append("WHERE a.kind = ? AND i.transaction_deleted = 0 ")
            if (dateRange != null) append("AND i.transaction_date >= ? AND i.transaction_date <= ? ")
            if (filterCurrencies) append("AND a.currency_uuid IN (${inClause(currencies.size)}) ")
            append("GROUP BY a.currency_uuid")
        }
        val args = buildList<Any?> {
            add(AccountKind.MONEY.code)
            if (dateRange != null) {
                add(dateRange.start.toMillis())
                add(dateRange.endInclusive.toMillis())
            }
            if (filterCurrencies) addAll(currencies.map { it.uuidCode() })
        }.toTypedArray()
        room.rows(sql, args) {
            CurrencyId(Uuid(it.getString(0))) to RawTurnover.fromLong(it.getLong(1), it.getLong(2))
        }.toMap()
    }

    // --- helpers ---

    private fun sortColumn(sortBy: TransactionDao.Sort) = when (sortBy.field) {
        TransactionDao.SortField.TRANSACTION_DATE -> "t.date"
        TransactionDao.SortField.MODIFIED_AT -> "t.modified_at"
    }

    private fun orderDirection(sortBy: TransactionDao.Sort) = if (sortBy.asc) "ASC" else "DESC"

    private fun buildWhere(filter: TransactionDao.Filter): Pair<String, Array<Any?>> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any?>()
        filter.from?.let { clauses.add("t.date >= ?"); args.add(it.toMillis()) }
        filter.to?.let { clauses.add("t.date <= ?"); args.add(it.toMillis()) }
        if (filter.accounts.isNotEmpty()) {
            clauses.add("i.account_uuid IN (${inClause(filter.accounts.size)})")
            args.addAll(filter.accounts.map { it.uuidCode() })
        }
        filter.amount?.let { amount ->
            amount.min?.let { clauses.add("i.money >= ?"); args.add(it.value) }
            amount.max?.let { clauses.add("i.money <= ?"); args.add(it.value) }
        }
        filter.deleted?.let { clauses.add("t.deleted = ?"); args.add(if (it) 1 else 0) }
        filter.descriptionLike?.let { clauses.add("t.description LIKE ?"); args.add(it) }
        filter.flag?.let { clauses.add("t.flag = ?"); args.add(if (it) 1 else 0) }
        filter.currency?.let {
            clauses.add("i.account_uuid IN (SELECT uuid FROM account WHERE currency_uuid = ?)")
            args.add(it.uuidCode())
        }
        val where = if (clauses.isEmpty()) "" else "WHERE " + clauses.joinToString(" AND ")
        return where to args.toTypedArray()
    }

    private fun assembleTransactions(joined: List<JoinedRow>): List<TransactionRecord> {
        val byUuid = LinkedHashMap<String, MutableList<JoinedRow>>()
        joined.forEach { byUuid.getOrPut(it.txUuid) { mutableListOf() }.add(it) }
        return byUuid.values.map { rowsForTx ->
            val head = rowsForTx.first()
            TransactionRecord(
                TransactionContent(
                    Uuid(head.txUuid),
                    Instant.fromEpochMilliseconds(head.date),
                    head.txDescription,
                    rowsForTx.sortedBy { it.no }.map { r ->
                        TransactionContentItem(
                            AccountId(Uuid(r.accountUuid)),
                            RawMoney(r.money),
                            r.itemDescription,
                            r.itemFlag,
                            r.reservedUntil?.let { LocalDate.parse(it) },
                        )
                    },
                    head.txFlag,
                    head.txDeleted,
                ),
                Instant.fromEpochMilliseconds(head.modifiedAt),
                head.modifiedBy,
            )
        }
    }

    private fun validate(entity: TransactionContent) {
        require(entity.items.isNotEmpty()) { "Transaction must contain at least one item" }
        val totals: Map<Pair<Uuid, AccountKind>, RawMoney> = entity.items.groupingBy {
            val account = session.db.accountCache.getOrThrow(it.account)
            account.currency.uuid to account.kind
        }.fold(RawMoney.ZERO) { acc, it -> it.money + acc }
        totals.forEach { (currencyAndKind, total) ->
            val (currency, kind) = currencyAndKind
            if (total.value != 0L) {
                val other = totals[currency to kind.invert()]
                require(other == total) { "Totals for currency $currency in BUDGET and MONEY must be equal" }
            }
        }
    }

    private fun updateAccountRests(old: TransactionContent?, new: TransactionContent) {
        if ((old == null || old.deleted) && new.deleted) return
        val touched = buildSet {
            old?.items?.forEach { add(it.account.uuidCode()) }
            new.items.forEach { add(it.account.uuidCode()) }
        }
        val accum = HashMap<String, RestAccum>()
        room.accountRests().getByIds(touched).forEach {
            accum[it.uuid] = RestAccum(it.rest, it.name, isNew = false)
        }
        old?.items?.forEach { applyDelta(accum, it.account, it.money.value * -1) }
        new.items.forEach { applyDelta(accum, it.account, it.money.value) }
        accum.forEach { (uuid, rest) ->
            room.accountRests().upsert(AccountRestRow(uuid, rest.name, rest.value))
            val accountId = AccountId(Uuid(uuid))
            val money = RawMoney(rest.value)
            session.db.accountRestCache.setInTransaction(accountId, money)
            session.db.eventsNotifier.addEvent(
                Db.SubscribeKind.ACCOUNT_REST,
                Event(
                    EventCoords(Global.currentPlace, 0),
                    SecondsClock.now(),
                    Global.currentUser,
                    EventType.UPDATE,
                    emptyList(),
                    AccountRest(accountId, money),
                ),
            )
        }
    }

    private fun applyDelta(accum: HashMap<String, RestAccum>, account: AccountId, delta: Long) {
        val existing = accum[account.uuidCode()]
        if (existing == null) {
            accum[account.uuidCode()] =
                RestAccum(delta, session.db.accountCache.getOrThrow(account).name, isNew = true)
        } else {
            existing.value += delta
        }
    }

    private class RestAccum(var value: Long, val name: String, val isNew: Boolean)

    private fun android.database.Cursor.toJoinedRow() = JoinedRow(
        txUuid = getString(0),
        date = getLong(1),
        txDescription = getString(2),
        txFlag = getInt(3) != 0,
        txDeleted = getInt(4) != 0,
        modifiedAt = getLong(5),
        modifiedBy = getString(6),
        accountUuid = getString(7),
        money = getLong(8),
        itemDescription = getString(9),
        itemFlag = getInt(10) != 0,
        reservedUntil = if (isNull(11)) null else getString(11),
        no = getInt(12),
    )

    private class JoinedRow(
        val txUuid: String,
        val date: Long,
        val txDescription: String,
        val txFlag: Boolean,
        val txDeleted: Boolean,
        val modifiedAt: Long,
        val modifiedBy: String,
        val accountUuid: String,
        val money: Long,
        val itemDescription: String,
        val itemFlag: Boolean,
        val reservedUntil: String?,
        val no: Int,
    )
}
