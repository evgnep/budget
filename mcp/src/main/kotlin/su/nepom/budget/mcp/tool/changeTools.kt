package su.nepom.budget.mcp.tool

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.mcp.proposal.ChangeType
import su.nepom.budget.mcp.proposal.ProposalStore
import su.nepom.budget.mcp.proposal.ProposedChange
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.mcp.util.formatAmount
import su.nepom.budget.mcp.proposal.staleReasons
import su.nepom.budget.model.OperationType
import su.nepom.budget.utils.toLocalDate

private const val ACCEPT_HINT =
    "Изменения не сохранены. Попроси пользователя проверить и принять их в приложении (кнопка AI)."

internal fun changeTools(store: ProposalStore): List<BudgetTool> = listOf(
    proposeChangesTool(store),
    updateChangeTool(store),
    withdrawChangesTool(store),
    listChangesTool(store),
)

private fun proposeChangesTool(store: ProposalStore) = BudgetTool(
    name = "propose_changes",
    description = "Предложить изменения операций: новые приходы, расходы, переводы и изменения существующих. " +
            "Они не сохраняются, пока пользователь не примет их в приложении. Если хотя бы в одной операции " +
            "есть ошибка, не добавляется ничего. У каждой операции обязательны action и comment, а ещё: " +
            "для create_income и create_expense - date, amount, moneyAccountId, budgetAccountId; " +
            "для create_transfer - date, amount, fromAccountId, toAccountId; " +
            "для update - transactionId и хотя бы одно изменяемое поле. Прежде прочитай get_guide.",
    params = listOf(objectsParam("operations", "Операции, у каждой свой comment", operationSchema)),
    readOnly = false,
) { args ->
    store.checkNotLocked()
    val requested = args.objects("operations")
    if (requested.isEmpty()) throw ToolError("Нужен непустой список operations")
    val catalog = Catalog(this)
    val pending = store.state.value.changes
    val errors = mutableListOf<String>()
    val drafts = requested.mapIndexedNotNull { index, operation ->
        try {
            buildDraft(ToolArgs(operation), catalog)
        } catch (e: ToolError) {
            errors += "operations[$index]: ${e.message}"
            null
        }
    }
    drafts.groupBy { it.after.id }.values.firstOrNull { it.size > 1 }?.let {
        errors += "Для операции ${it.first().after.id.id} в запросе несколько изменений, объедини их в одно"
    }
    if (errors.isNotEmpty()) throw ToolError("Ничего не добавлено.\n" + errors.joinToString("\n"))

    // before adding: the numbers of the changes of this request are not known yet
    val warnings = drafts.map { similarWarnings(it, pending, catalog) }
    val added = store.add(drafts.map { it.copy(client = args.client) })
    buildJsonObject {
        putJsonArray("changes") {
            added.forEachIndexed { index, change ->
                addJsonObject {
                    put("index", index)
                    val others = added.filter { it.no < change.no }
                    putAdded(change, warnings[index] + similarInRequest(change, others), catalog)
                }
            }
        }
        put("pending", store.state.value.changes.size)
        put("note", ACCEPT_HINT)
    }.toString()
}

private fun similarInRequest(change: ProposedChange, earlier: List<ProposedChange>): List<String> =
    earlier.filter { other ->
        !change.after.deleted && !other.after.deleted &&
                other.after.date.toLocalDate() == change.after.date.toLocalDate() &&
                other.after.items.toSet() == change.after.items.toSet()
    }.map { "Такое же изменение есть в этом запросе: №${it.no}" }

private fun updateChangeTool(store: ProposalStore) = BudgetTool(
    name = "update_change",
    description = "Заменить предложенное изменение другим, номер сохраняется. Операция задаётся целиком, " +
            "как в propose_changes. Прежде прочитай get_guide.",
    params = listOf(
        intParam("no", "Номер изменения", required = true),
        objectParam("operation", "Новая операция", operationSchema),
    ),
    readOnly = false,
) { args ->
    store.checkNotLocked()
    val no = args.int("no") ?: throw ToolError("Нужен параметр no")
    val catalog = Catalog(this)
    val draft = buildDraft(ToolArgs(args.requiredObject("operation")), catalog)
    val warnings = similarWarnings(draft, store.state.value.changes.filter { it.no != no }, catalog)
    val change = store.replace(no, draft.copy(client = args.client))
    buildJsonObject {
        putAdded(change, warnings, catalog)
        put("pending", store.state.value.changes.size)
        put("note", ACCEPT_HINT)
    }.toString()
}

private fun withdrawChangesTool(store: ProposalStore) = BudgetTool(
    name = "withdraw_changes",
    description = "Убрать предложенные изменения по номерам. Прежде прочитай get_guide.",
    params = listOf(intsParam("nos", "Номера изменений", required = true)),
    readOnly = false,
) { args ->
    store.checkNotLocked()
    val nos = args.ints("nos").toSet()
    if (nos.isEmpty()) throw ToolError("Нужен непустой список nos")
    store.withdraw(nos)
    buildJsonObject {
        putJsonArray("withdrawn") { nos.forEach { add(it) } }
        put("pending", store.state.value.changes.size)
    }.toString()
}

private fun listChangesTool(store: ProposalStore) = BudgetTool(
    name = "list_changes",
    description = "Предложенные изменения, которые пользователь ещё не принял, блокировка списка и то, чем " +
            "закончился прошлый список. Прежде прочитай get_guide.",
    params = emptyList(),
) { _ ->
    val state = store.state.value
    val catalog = Catalog(this)
    val stale = staleReasons(state.changes)
    buildJsonObject {
        put("locked", state.locked)
        val previous = state.previousList
        if (previous == null) put("previousList", JsonNull)
        else putJsonObject("previousList") {
            put("result", if (previous.accepted) "accepted" else "rejected")
            put("date", previous.at.toLocalDate().toString())
            put("at", previous.at.toString())
            put("count", previous.count)
        }
        putJsonArray("changes") {
            state.changes.forEach { change ->
                addJsonObject {
                    put("no", change.no)
                    put("type", change.type.name)
                    put("comment", change.comment)
                    put("stale", change.no in stale)
                    stale[change.no]?.let { put("staleReason", it) }
                    val before = change.before
                    if (before == null) put("before", JsonNull)
                    else putJsonObject("before") { putTransaction(before, catalog) }
                    putJsonObject("after") { putTransaction(change.after, catalog) }
                }
            }
        }
    }.toString()
}

private fun JsonObjectBuilder.putAdded(change: ProposedChange, warnings: List<String>, catalog: Catalog) {
    put("no", change.no)
    put("summary", summary(change, catalog))
    putJsonArray("warnings") { warnings.forEach { add(it) } }
}

private fun summary(change: ProposedChange, catalog: Catalog): String {
    val type = when (change.type) {
        ChangeType.ADDED -> "Новая операция"
        ChangeType.CHANGED -> "Изменение операции"
        ChangeType.DELETED -> "Удаление операции"
    }
    return "$type: ${describe(change.after, catalog)}"
}

private fun describe(transaction: TransactionContent, catalog: Catalog): String {
    val operation = OperationType.calculate(transaction.items, catalog.accountHolders)
    val items = transaction.items.joinToString { item ->
        val account = catalog.account(item.account.uuid)
        "${account.name} ${formatAmount(item.money, catalog.digitsOf(account))} " +
                catalog.currencyOf(account).officialCode
    }
    val description = if (transaction.description.isEmpty()) "" else " \"${transaction.description}\""
    val flag = if (transaction.flag) " (с пометкой)" else ""
    return "${transaction.date.toLocalDate()} $operation$description$flag: $items"
}
