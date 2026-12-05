package su.nepom.budget.mcp.tool

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.mcp.proposal.ChangeDraft
import su.nepom.budget.mcp.proposal.ProposedChange
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.mcp.util.formatAmount
import su.nepom.budget.mcp.util.parseAmount
import su.nepom.budget.mcp.util.parseDate
import su.nepom.budget.mcp.proposal.simpleTypes
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toLocalDate
import su.nepom.budget.utils.toStartOfDayInstant
import kotlin.math.abs

private const val CREATE_INCOME = "create_income"
private const val CREATE_EXPENSE = "create_expense"
private const val CREATE_TRANSFER = "create_transfer"
private const val UPDATE = "update"

private const val SIMILAR_DAYS = 3

private val commonFields = setOf("action", "comment", "date", "amount", "description", "flag")
private val moneyBudgetFields = setOf("moneyAccountId", "budgetAccountId")
private val transferFields = setOf("fromAccountId", "toAccountId")
private val structureFields = moneyBudgetFields + transferFields + setOf("type", "amount")

private val fieldsOfAction = mapOf(
    CREATE_INCOME to commonFields + moneyBudgetFields,
    CREATE_EXPENSE to commonFields + moneyBudgetFields,
    CREATE_TRANSFER to commonFields + transferFields,
    UPDATE to commonFields + structureFields + setOf("transactionId", "deleted"),
)

/**
 * JSON schema of one operation in a request of an agent
 */
internal val operationSchema: JsonObjectBuilder.() -> Unit = {
    fun JsonObjectBuilder.field(name: String, type: String, description: String, values: Collection<String> = emptyList()) {
        putJsonObject(name) {
            put("type", type)
            put("description", description)
            if (values.isNotEmpty()) putJsonArray("enum") { values.forEach { add(it) } }
        }
    }
    put("type", "object")
    putJsonObject("properties") {
        field("action", "string", "Что сделать", fieldsOfAction.keys)
        field("comment", "string", "Почему нужно это изменение, пользователь увидит этот текст")
        field("date", "string", "Дата операции ГГГГ-ММ-ДД. Обязательна для create_*")
        field("amount", "string", "Сумма больше нуля без знака, например \"1234.56\". Обязательна для create_*")
        field("description", "string", "Описание операции")
        field("flag", "boolean", "Пометка операции")
        field("moneyAccountId", "string", "Приход и расход: id счёта MONEY. Обязателен для create_income и create_expense")
        field("budgetAccountId", "string", "Приход и расход: id статьи BUDGET. Обязателен для create_income и create_expense")
        field("fromAccountId", "string", "Перевод: с какого счёта. Обязателен для create_transfer")
        field("toAccountId", "string", "Перевод: на какой счёт. Обязателен для create_transfer")
        field("transactionId", "string", "update: id изменяемой операции. Обязателен для update")
        field("type", "string", "update: новый тип, если он меняется", simpleTypes.map { it.name })
        field("deleted", "boolean", "update: true - удалить операцию, false - восстановить")
    }
    putJsonArray("required") { add("action"); add("comment") }
}

/**
 * Checks a requested operation and makes a change of the budget from it.
 */
internal fun Session.buildDraft(args: ToolArgs, catalog: Catalog): ChangeDraft {
    val action = args.required("action")
    val allowed = fieldsOfAction[action]
        ?: throw ToolError("action: нужно одно из ${fieldsOfAction.keys.joinToString()}")
    args.checkNames(allowed)
    val comment = args.required("comment").ifBlank { throw ToolError("comment не может быть пустым") }
    return if (action == UPDATE) buildUpdate(args, catalog, comment) else buildNew(action, args, catalog, comment)
}

private fun buildNew(action: String, args: ToolArgs, catalog: Catalog, comment: String): ChangeDraft {
    val date = parseDate(args.required("date"))
    val items = if (action == CREATE_TRANSFER) {
        val from = catalog.usableAccount(args.required("fromAccountId"))
        val to = catalog.usableAccount(args.required("toAccountId"))
        transferItems(from, to, catalog.amount(args.required("amount"), from))
    } else {
        val money = catalog.usableAccount(args.required("moneyAccountId"))
        val budget = catalog.usableAccount(args.required("budgetAccountId"))
        moneyBudgetItems(money, budget, catalog.amount(args.required("amount"), money), action == CREATE_INCOME)
    }
    val content = TransactionContent(
        id = Uuid.generate(),
        date = instantOf(date, null),
        description = args.string("description").orEmpty(),
        items = items,
        flag = args.boolean("flag") ?: false,
    )
    return ChangeDraft(null, content, comment)
}

private fun Session.buildUpdate(args: ToolArgs, catalog: Catalog, comment: String): ChangeDraft {
    val id = args.required("transactionId")
    val before = transactionDao.getById(Uuid(id))
        ?: throw ToolError("Нет операции с id '$id', id операций даёт list_transactions")
    val items = if (structureFields.any { args.has(it) }) updatedItems(before, args, catalog) else before.items
    val after = before.copy(
        date = args.string("date")?.let { instantOf(parseDate(it), before.date) } ?: before.date,
        description = args.string("description") ?: before.description,
        items = items,
        flag = args.boolean("flag") ?: before.flag,
        deleted = args.boolean("deleted") ?: before.deleted,
    )
    if (after == before) throw ToolError("Изменение ничего не меняет в операции")
    return ChangeDraft(before, after, comment)
}

private fun updatedItems(
    before: TransactionContent,
    args: ToolArgs,
    catalog: Catalog,
): List<TransactionContentItem> {
    val oldType = OperationType.calculate(before.items, catalog.accountHolders)
    if (oldType !in simpleTypes) throw ToolError(
        "У операции тип $oldType: можно менять только дату, описание, пометку и удаление. " +
                "Не заменяй её удалением и новой операцией, а сообщи пользователю, что нужно исправить"
    )
    val type = args.string("type")?.let { name ->
        simpleTypes.firstOrNull { it.name == name }
            ?: throw ToolError("type: нужно одно из ${simpleTypes.joinToString()}")
    } ?: oldType
    val extra = (if (type == OperationType.TRANSFER) moneyBudgetFields else transferFields).filter { args.has(it) }
    if (extra.isNotEmpty()) throw ToolError("Для типа $type не нужны: ${extra.joinToString()}")

    val old = before.items.associateBy { catalog.account(it.account.uuid) }

    // the account from the request, or the account which had the same role in the old operation
    fun account(param: String, oldAccount: AccountContent?): AccountContent {
        val requested = args.string(param)
            ?: return oldAccount ?: throw ToolError("Тип операции меняется, укажи $param")
        return if (oldAccount?.id?.uuid?.id == requested) oldAccount else catalog.usableAccount(requested)
    }

    fun amount(mainAccount: AccountContent): RawMoney {
        args.string("amount")?.let { return catalog.amount(it, mainAccount) }
        val (oldAccount, oldItem) = old.entries.first()
        if (oldAccount.currency != mainAccount.currency) throw ToolError("Валюта меняется, укажи amount")
        return RawMoney(abs(oldItem.money.value))
    }

    val items = if (type == OperationType.TRANSFER) {
        val wasTransfer = oldType == OperationType.TRANSFER
        val from = account("fromAccountId", old.entries.firstOrNull { wasTransfer && it.value.money.value < 0 }?.key)
        val to = account("toAccountId", old.entries.firstOrNull { wasTransfer && it.value.money.value > 0 }?.key)
        transferItems(from, to, amount(from))
    } else {
        val wasTransfer = oldType == OperationType.TRANSFER
        fun ofKind(kind: AccountKind) = if (wasTransfer) null else old.keys.firstOrNull { it.kind == kind }
        val money = account("moneyAccountId", ofKind(AccountKind.MONEY))
        val budget = account("budgetAccountId", ofKind(AccountKind.BUDGET))
        moneyBudgetItems(money, budget, amount(money), type == OperationType.INCOME)
    }
    return keepItemDetails(before.items, items, catalog)
}

/**
 * Moves description, flag and reserve of old items to new ones and keeps the old order of items.
 * Items are matched by account, then by kind of account.
 */
private fun keepItemDetails(
    old: List<TransactionContentItem>,
    new: List<TransactionContentItem>,
    catalog: Catalog,
): List<TransactionContentItem> {
    val free = old.indices.toMutableList()
    val matches = arrayOfNulls<Int>(new.size)
    fun match(fits: (TransactionContentItem, TransactionContentItem) -> Boolean) {
        new.forEachIndexed { i, item ->
            if (matches[i] != null) return@forEachIndexed
            val found = free.firstOrNull { fits(old[it], item) } ?: return@forEachIndexed
            matches[i] = found
            free.remove(found)
        }
    }
    match { a, b -> a.account == b.account }
    match { a, b -> catalog.account(a.account.uuid).kind == catalog.account(b.account.uuid).kind }
    match { _, _ -> true }
    return new.indices.sortedBy { matches[it] }.map { i ->
        val source = old[matches[i]!!]
        new[i].copy(description = source.description, flag = source.flag, reservedUntil = source.reservedUntil)
    }
}

private fun Catalog.usableAccount(id: String): AccountContent =
    account(Uuid(id)).also {
        if (it.hidden) throw ToolError("Счёт \"${it.name}\" скрыт, его нельзя использовать")
    }

private fun Catalog.amount(text: String, account: AccountContent): RawMoney =
    parseAmount(text, digitsOf(account)).also {
        if (it.value <= 0) throw ToolError("Сумма должна быть больше нуля, а получено '$text'")
    }

private fun moneyBudgetItems(
    money: AccountContent,
    budget: AccountContent,
    amount: RawMoney,
    income: Boolean,
): List<TransactionContentItem> {
    if (money.kind != AccountKind.MONEY) throw ToolError("Счёт \"${money.name}\" не вида MONEY")
    if (budget.kind != AccountKind.BUDGET) throw ToolError("Счёт \"${budget.name}\" не вида BUDGET")
    checkSameCurrency(money, budget)
    val signed = if (income) amount else RawMoney(-amount.value)
    return listOf(TransactionContentItem(money.id, signed), TransactionContentItem(budget.id, signed))
}

private fun transferItems(from: AccountContent, to: AccountContent, amount: RawMoney): List<TransactionContentItem> {
    if (from.id == to.id) throw ToolError("Для перевода нужны два разных счёта")
    if (from.kind != to.kind) throw ToolError("Перевод возможен только между счетами одного вида")
    checkSameCurrency(from, to)
    return listOf(TransactionContentItem(from.id, RawMoney(-amount.value)), TransactionContentItem(to.id, amount))
}

private fun checkSameCurrency(one: AccountContent, two: AccountContent) {
    if (one.currency != two.currency) throw ToolError("У счетов \"${one.name}\" и \"${two.name}\" разные валюты")
}

// the same rules as in the desktop form, but "today" means "now"
private fun instantOf(date: LocalDate, original: Instant?): Instant {
    val now = SecondsClock.now()
    return when {
        original != null && original.toLocalDate() == date -> original
        date == now.toLocalDate() -> now
        else -> date.toEndOfDayInstant()
    }
}

/**
 * Warnings about operations which look the same as the new state of [draft]: in the database or among
 * [others] proposed changes.
 */
internal fun Session.similarWarnings(draft: ChangeDraft, others: List<ProposedChange>, catalog: Catalog): List<String> {
    val after = draft.after
    val before = draft.before
    val date = after.date.toLocalDate()
    if (after.deleted || before != null && before.items == after.items && before.date.toLocalDate() == date) {
        return emptyList()
    }
    // money of income and expense, or the source of transfer
    val item = after.items.firstOrNull { catalog.account(it.account.uuid).kind == AccountKind.MONEY && it.money.value < 0 }
        ?: after.items.firstOrNull { catalog.account(it.account.uuid).kind == AccountKind.MONEY }
        ?: after.items.minByOrNull { it.money.value }
        ?: return emptyList()
    val from = date.minus(SIMILAR_DAYS, DateTimeUnit.DAY)
    val to = date.plus(SIMILAR_DAYS, DateTimeUnit.DAY)

    fun isSimilar(other: TransactionContent) = other.id != after.id && !other.deleted &&
            other.date.toLocalDate() in from..to &&
            other.items.any { it.account == item.account && it.money == item.money }

    val account = catalog.account(item.account.uuid)
    val what = "${formatAmount(item.money, catalog.digitsOf(account))} по счёту \"${account.name}\""
    val saved = transactionDao.getByQuery(
        TransactionDao.Query(
            TransactionDao.Filter(
                from = from.toStartOfDayInstant(),
                to = to.toEndOfDayInstant(),
                accounts = setOf(item.account),
            ),
            limit = Int.MAX_VALUE,
        )
    ).map { it.transaction }.filter { isSimilar(it) }
    return saved.map { "Похожая операция уже есть: ${it.date.toLocalDate()}, $what, id ${it.id.id}" } +
            others.filter { isSimilar(it.after) }
                .map { "Похожее изменение уже предложено: №${it.no}, ${it.after.date.toLocalDate()}, $what" }
}
