@file:Suppress("unused")

package su.nepom.budget.mcp.tool

import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.mcp.framework.Description
import su.nepom.budget.mcp.framework.typedTool
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.mcp.util.formatAmount
import su.nepom.budget.mcp.util.parseAmount
import su.nepom.budget.mcp.util.parseDate
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toLocalDate
import su.nepom.budget.utils.toStartOfDayInstant

private const val DEFAULT_LIMIT = 100
private const val MAX_LIMIT = 500

@Serializable
private enum class DeletedMode(val deleted: Boolean?) {
    @SerialName("exclude")
    EXCLUDE(false),

    @SerialName("only")
    ONLY(true),

    @SerialName("include")
    INCLUDE(null),
}

@Serializable
private enum class SortOrder {
    @SerialName("asc")
    ASC,

    @SerialName("desc")
    DESC,
}

@Serializable
private class ListTransactionsArgs(
    @Description("Только операции с этими счетами")
    val accountIds: List<String> = emptyList(),
    @Description("Первый день периода, ГГГГ-ММ-ДД")
    val from: String? = null,
    @Description("Последний день периода, ГГГГ-ММ-ДД")
    val to: String? = null,
    @Description("Часть описания операции; регистр русских букв учитывается")
    val text: String? = null,
    @Description("Минимальная сумма проводки со знаком, например -500.00. Нужен accountIds")
    val amountMin: String? = null,
    @Description("Максимальная сумма проводки со знаком. Нужен accountIds")
    val amountMax: String? = null,
    @Description("Удалённые операции, по умолчанию exclude")
    val deleted: DeletedMode = DeletedMode.EXCLUDE,
    @Description("Порядок по дате, по умолчанию asc")
    val order: SortOrder = SortOrder.ASC,
    @Description("Сколько операций пропустить")
    val offset: Int = 0,
    @Description("Сколько операций вернуть, по умолчанию $DEFAULT_LIMIT, не больше $MAX_LIMIT")
    val limit: Int = DEFAULT_LIMIT,
)

@Serializable
private class ListTransactionsAnswer(
    val total: Int,
    val offset: Int,
    val transactions: List<TransactionDto>,
)

@Serializable
internal class TransactionDto(
    val id: String,
    val date: LocalDate,
    val type: OperationType,
    val description: String,
    val flag: Boolean,
    val deleted: Boolean,
    val items: List<TransactionItemDto>,
)

@Serializable
internal class TransactionItemDto(
    val accountId: String,
    val account: String,
    val kind: AccountKind,
    val currencyCode: String,
    val amount: String,
    val description: String,
    val flag: Boolean,
    val reservedUntil: LocalDate?,
)

internal val listTransactionsTool = typedTool(
    name = "list_transactions",
    description = "Операции бюджета с проводками: дата, описание, тип и суммы со знаком. Операция попадает " +
            "в ответ целиком, если фильтрам подходит хотя бы одна её проводка. Остатки даёт get_balances. " +
            "Прежде прочитай get_guide.",
) { args: ListTransactionsArgs ->
    val catalog = Catalog(this)
    val accounts = args.accountIds.map { catalog.account(Uuid(it)) }
    if (args.offset < 0) throw ToolError("offset не может быть меньше 0")
    if (args.limit !in 1..MAX_LIMIT) throw ToolError("limit должен быть от 1 до $MAX_LIMIT")

    val min = args.amountMin
    val max = args.amountMax
    val amount = if (min == null && max == null) null else {
        val digits = accounts.map { catalog.digitsOf(it) }.distinct().singleOrNull()
            ?: throw ToolError(
                "Для фильтра по сумме укажи accountIds со счетами, " +
                        "у валют которых одинаковое число знаков после точки"
            )
        TransactionDao.AmountFilter(min?.let { parseAmount(it, digits) }, max?.let { parseAmount(it, digits) })
    }

    val filter = TransactionDao.Filter(
        from = args.from?.let { parseDate(it).toStartOfDayInstant() },
        to = args.to?.let { parseDate(it).toEndOfDayInstant() },
        accounts = accounts.mapTo(mutableSetOf()) { it.id },
        amount = amount,
        deleted = args.deleted.deleted,
        descriptionLike = args.text?.takeIf { it.isNotEmpty() }?.let { "%$it%" },
    )
    val asc = args.order == SortOrder.ASC
    val total = transactionDao.countByFilter(filter)
    val records = transactionDao.getByQuery(
        TransactionDao.Query(
            filter, args.offset, args.limit,
            TransactionDao.Sort(TransactionDao.SortField.TRANSACTION_DATE, asc),
        )
    )
    // the dao keeps this order of equal dates only between pages, not inside a page
    val byDate = compareBy<TransactionContent>({ it.date }, { it.id.id })
    val transactions = records.map { it.transaction }.sortedWith(if (asc) byDate else byDate.reversed())

    ListTransactionsAnswer(total, args.offset, transactions.map { it.toDto(catalog) })
}

internal fun TransactionContent.toDto(catalog: Catalog) = TransactionDto(
    id = id.id,
    date = date.toLocalDate(),
    type = OperationType.calculate(items, catalog.accountHolders),
    description = description,
    flag = flag,
    deleted = deleted,
    items = items.map { it.toDto(catalog) },
)

private fun TransactionContentItem.toDto(catalog: Catalog): TransactionItemDto {
    val found = catalog.account(account.uuid)
    return TransactionItemDto(
        accountId = found.id.uuid.id,
        account = found.name,
        kind = found.kind,
        currencyCode = catalog.currencyOf(found).officialCode,
        amount = formatAmount(money, catalog.digitsOf(found)),
        description = description,
        flag = flag,
        reservedUntil = reservedUntil,
    )
}
