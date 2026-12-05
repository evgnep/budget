package su.nepom.budget.mcp.tool

import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.mcp.util.formatAmount
import su.nepom.budget.mcp.util.parseAmount
import su.nepom.budget.mcp.util.parseDate
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.toEndOfDayInstant
import su.nepom.budget.utils.toLocalDate
import su.nepom.budget.utils.toStartOfDayInstant

private const val DEFAULT_LIMIT = 100
private const val MAX_LIMIT = 500

private val deletedValues = mapOf("exclude" to false, "only" to true, "include" to null)

internal val listTransactionsTool = BudgetTool(
    name = "list_transactions",
    description = "Операции бюджета с проводками: дата, описание, тип и суммы со знаком. Операция попадает " +
            "в ответ целиком, если фильтрам подходит хотя бы одна её проводка. Остатки даёт get_balances. " +
            "Прежде прочитай get_guide.",
    params = listOf(
        stringsParam("accountIds", "Только операции с этими счетами"),
        stringParam("from", "Первый день периода, ГГГГ-ММ-ДД"),
        stringParam("to", "Последний день периода, ГГГГ-ММ-ДД"),
        stringParam("text", "Часть описания операции; регистр русских букв учитывается"),
        stringParam("amountMin", "Минимальная сумма проводки со знаком, например -500.00. Нужен accountIds"),
        stringParam("amountMax", "Максимальная сумма проводки со знаком. Нужен accountIds"),
        stringParam("deleted", "Удалённые операции, по умолчанию exclude", deletedValues.keys.toList()),
        stringParam("order", "Порядок по дате, по умолчанию asc", listOf("asc", "desc")),
        intParam("offset", "Сколько операций пропустить"),
        intParam("limit", "Сколько операций вернуть, по умолчанию $DEFAULT_LIMIT, не больше $MAX_LIMIT"),
    ),
) { args ->
    val catalog = Catalog(this)
    val accounts = args.strings("accountIds").map { catalog.account(Uuid(it)) }
    val deleted = args.string("deleted") ?: "exclude"
    if (deleted !in deletedValues) throw ToolError("deleted: нужно одно из ${deletedValues.keys.joinToString()}")
    val order = args.string("order") ?: "asc"
    if (order != "asc" && order != "desc") throw ToolError("order: нужно asc или desc")
    val offset = args.int("offset") ?: 0
    if (offset < 0) throw ToolError("offset не может быть меньше 0")
    val limit = args.int("limit") ?: DEFAULT_LIMIT
    if (limit !in 1..MAX_LIMIT) throw ToolError("limit должен быть от 1 до $MAX_LIMIT")

    val min = args.string("amountMin")
    val max = args.string("amountMax")
    val amount = if (min == null && max == null) null else {
        val digits = accounts.map { catalog.digitsOf(it) }.distinct().singleOrNull()
            ?: throw ToolError(
                "Для фильтра по сумме укажи accountIds со счетами, " +
                        "у валют которых одинаковое число знаков после точки"
            )
        TransactionDao.AmountFilter(min?.let { parseAmount(it, digits) }, max?.let { parseAmount(it, digits) })
    }

    val filter = TransactionDao.Filter(
        from = args.string("from")?.let { parseDate(it).toStartOfDayInstant() },
        to = args.string("to")?.let { parseDate(it).toEndOfDayInstant() },
        accounts = accounts.mapTo(mutableSetOf()) { it.id },
        amount = amount,
        deleted = deletedValues[deleted],
        descriptionLike = args.string("text")?.takeIf { it.isNotEmpty() }?.let { "%$it%" },
    )
    val asc = order == "asc"
    val total = transactionDao.countByFilter(filter)
    val records = transactionDao.getByQuery(
        TransactionDao.Query(
            filter, offset, limit,
            TransactionDao.Sort(TransactionDao.SortField.TRANSACTION_DATE, asc),
        )
    )
    // the dao keeps this order of equal dates only between pages, not inside a page
    val byDate = compareBy<TransactionContent>({ it.date }, { it.id.id })
    val transactions = records.map { it.transaction }.sortedWith(if (asc) byDate else byDate.reversed())

    buildJsonObject {
        put("total", total)
        put("offset", offset)
        putJsonArray("transactions") {
            transactions.forEach { transaction ->
                addJsonObject { putTransaction(transaction, catalog) }
            }
        }
    }.toString()
}

internal fun JsonObjectBuilder.putTransaction(transaction: TransactionContent, catalog: Catalog) {
    put("id", transaction.id.id)
    put("date", transaction.date.toLocalDate().toString())
    put("type", OperationType.calculate(transaction.items, catalog.accountHolders).name)
    put("description", transaction.description)
    put("flag", transaction.flag)
    put("deleted", transaction.deleted)
    putJsonArray("items") {
        transaction.items.forEach { item ->
            val account = catalog.account(item.account.uuid)
            val digits = catalog.digitsOf(account)
            addJsonObject {
                put("accountId", account.id.uuid.id)
                put("account", account.name)
                put("kind", account.kind.name)
                put("currencyCode", catalog.currencyOf(account).officialCode)
                put("amount", formatAmount(item.money, digits))
                put("description", item.description)
                put("flag", item.flag)
                put("reservedUntil", item.reservedUntil?.toString())
            }
        }
    }
}
