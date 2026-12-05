package su.nepom.budget.mcp.tool

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.mcp.framework.Description
import su.nepom.budget.mcp.framework.ToolArgs
import su.nepom.budget.mcp.framework.Unparsed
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

private const val SIMILAR_DAYS = 3

private val commonFields = setOf("action", "comment", "date", "amount", "description", "flag")
private val moneyBudgetFields = setOf("moneyAccountId", "budgetAccountId")
private val transferFields = setOf("fromAccountId", "toAccountId")

@Serializable
internal enum class Action(val fields: Set<String>) {
    @SerialName("create_income")
    CREATE_INCOME(commonFields + moneyBudgetFields),

    @SerialName("create_expense")
    CREATE_EXPENSE(commonFields + moneyBudgetFields),

    @SerialName("create_transfer")
    CREATE_TRANSFER(commonFields + transferFields),

    @SerialName("update")
    UPDATE(commonFields + moneyBudgetFields + transferFields + setOf("type", "transactionId", "deleted")),
}

// types which an agent can set
@Serializable
internal enum class NewType(val type: OperationType) {
    INCOME(OperationType.INCOME),
    EXPENSE(OperationType.EXPENSE),
    TRANSFER(OperationType.TRANSFER),
}

/**
 * One operation in a request of an agent
 */
@Serializable
internal class OperationArgs(
    @Description("Что сделать")
    val action: Action,
    @Description("Почему нужно это изменение, пользователь увидит этот текст")
    val comment: String,
    @Description("Дата операции ГГГГ-ММ-ДД. Обязательна для create_*")
    val date: String? = null,
    @Description("Сумма больше нуля без знака, например \"1234.56\". Обязательна для create_*")
    val amount: String? = null,
    @Description("Описание операции")
    val description: String? = null,
    @Description("Пометка операции")
    val flag: Boolean? = null,
    @Description("Приход и расход: id счёта MONEY. Обязателен для create_income и create_expense")
    val moneyAccountId: String? = null,
    @Description("Приход и расход: id статьи BUDGET. Обязателен для create_income и create_expense")
    val budgetAccountId: String? = null,
    @Description("Перевод: с какого счёта. Обязателен для create_transfer")
    val fromAccountId: String? = null,
    @Description("Перевод: на какой счёт. Обязателен для create_transfer")
    val toAccountId: String? = null,
    @Description("update: id изменяемой операции. Обязателен для update")
    val transactionId: String? = null,
    @Description("update: новый тип, если он меняется")
    val type: NewType? = null,
    @Description("update: true - удалить операцию, false - восстановить")
    val deleted: Boolean? = null,
) {
    // true if the request changes accounts, amount or type of the operation
    val changesItems: Boolean
        get() = listOf(moneyAccountId, budgetAccountId, fromAccountId, toAccountId, amount, type).any { it != null }
}

private fun <T : Any> T?.required(name: String): T = this ?: throw ToolError("Нужен параметр $name")

/**
 * Checks a requested operation and makes a change of the budget from it.
 */
internal fun Session.buildDraft(request: Unparsed<OperationArgs>, catalog: Catalog): ChangeDraft {
    val operation = request.decode()
    ToolArgs(request.json).checkNames(operation.action.fields)
    if (operation.comment.isBlank()) throw ToolError("comment не может быть пустым")
    return if (operation.action == Action.UPDATE) buildUpdate(operation, catalog) else buildNew(operation, catalog)
}

private fun buildNew(operation: OperationArgs, catalog: Catalog): ChangeDraft {
    val date = parseDate(operation.date.required("date"))
    val items = if (operation.action == Action.CREATE_TRANSFER) {
        val from = catalog.usableAccount(operation.fromAccountId.required("fromAccountId"))
        val to = catalog.usableAccount(operation.toAccountId.required("toAccountId"))
        transferItems(from, to, catalog.amount(operation.amount.required("amount"), from))
    } else {
        val money = catalog.usableAccount(operation.moneyAccountId.required("moneyAccountId"))
        val budget = catalog.usableAccount(operation.budgetAccountId.required("budgetAccountId"))
        val amount = catalog.amount(operation.amount.required("amount"), money)
        moneyBudgetItems(money, budget, amount, operation.action == Action.CREATE_INCOME)
    }
    val content = TransactionContent(
        id = Uuid.generate(),
        date = instantOf(date, null),
        description = operation.description.orEmpty(),
        items = items,
        flag = operation.flag ?: false,
    )
    return ChangeDraft(null, content, operation.comment)
}

private fun Session.buildUpdate(operation: OperationArgs, catalog: Catalog): ChangeDraft {
    val id = operation.transactionId.required("transactionId")
    val before = transactionDao.getById(Uuid(id))
        ?: throw ToolError("Нет операции с id '$id', id операций даёт list_transactions")
    val items = if (operation.changesItems) updatedItems(before, operation, catalog) else before.items
    val after = before.copy(
        date = operation.date?.let { instantOf(parseDate(it), before.date) } ?: before.date,
        description = operation.description ?: before.description,
        items = items,
        flag = operation.flag ?: before.flag,
        deleted = operation.deleted ?: before.deleted,
    )
    if (after == before) throw ToolError("Изменение ничего не меняет в операции")
    return ChangeDraft(before, after, operation.comment)
}

private fun updatedItems(
    before: TransactionContent,
    operation: OperationArgs,
    catalog: Catalog,
): List<TransactionContentItem> {
    val oldType = OperationType.calculate(before.items, catalog.accountHolders)
    if (oldType !in simpleTypes) throw ToolError(
        "У операции тип $oldType: можно менять только дату, описание, пометку и удаление. " +
                "Не заменяй её удалением и новой операцией, а сообщи пользователю, что нужно исправить"
    )
    val type = operation.type?.type ?: oldType
    val extra = if (type == OperationType.TRANSFER) {
        listOf("moneyAccountId" to operation.moneyAccountId, "budgetAccountId" to operation.budgetAccountId)
    } else {
        listOf("fromAccountId" to operation.fromAccountId, "toAccountId" to operation.toAccountId)
    }.filter { it.second != null }.map { it.first }
    if (extra.isNotEmpty()) throw ToolError("Для типа $type не нужны: ${extra.joinToString()}")

    val old = before.items.associateBy { catalog.account(it.account.uuid) }

    // the account from the request, or the account which had the same role in the old operation
    fun account(param: String, requested: String?, oldAccount: AccountContent?): AccountContent {
        if (requested == null) return oldAccount ?: throw ToolError("Тип операции меняется, укажи $param")
        return if (oldAccount?.id?.uuid?.id == requested) oldAccount else catalog.usableAccount(requested)
    }

    fun amount(mainAccount: AccountContent): RawMoney {
        operation.amount?.let { return catalog.amount(it, mainAccount) }
        val (oldAccount, oldItem) = old.entries.first()
        if (oldAccount.currency != mainAccount.currency) throw ToolError("Валюта меняется, укажи amount")
        return RawMoney(abs(oldItem.money.value))
    }

    val wasTransfer = oldType == OperationType.TRANSFER
    val items = if (type == OperationType.TRANSFER) {
        val oldFrom = old.entries.firstOrNull { wasTransfer && it.value.money.value < 0 }?.key
        val oldTo = old.entries.firstOrNull { wasTransfer && it.value.money.value > 0 }?.key
        val from = account("fromAccountId", operation.fromAccountId, oldFrom)
        val to = account("toAccountId", operation.toAccountId, oldTo)
        transferItems(from, to, amount(from))
    } else {
        fun ofKind(kind: AccountKind) = if (wasTransfer) null else old.keys.firstOrNull { it.kind == kind }
        val money = account("moneyAccountId", operation.moneyAccountId, ofKind(AccountKind.MONEY))
        val budget = account("budgetAccountId", operation.budgetAccountId, ofKind(AccountKind.BUDGET))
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
