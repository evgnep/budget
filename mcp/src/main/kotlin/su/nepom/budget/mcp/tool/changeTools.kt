@file:Suppress("UNUSED_PARAMETER")

package su.nepom.budget.mcp.tool

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.mcp.framework.BudgetTool
import su.nepom.budget.mcp.framework.Description
import su.nepom.budget.mcp.framework.Unparsed
import su.nepom.budget.mcp.framework.clientTool
import su.nepom.budget.mcp.framework.typedTool
import su.nepom.budget.mcp.proposal.ChangeType
import su.nepom.budget.mcp.proposal.ListEnd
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

@Serializable
private class ProposeChangesArgs(
    @Description("Операции, у каждой свой comment")
    val operations: List<Unparsed<OperationArgs>>,
)

@Serializable
private class ProposeChangesAnswer(
    val changes: List<AddedChangeDto>,
    val pending: Int,
    val note: String,
)

@Serializable
private class AddedChangeDto(
    // position of the operation in the request
    val index: Int,
    val no: Int,
    val summary: String,
    val warnings: List<String>,
)

private fun proposeChangesTool(store: ProposalStore) = clientTool(
    name = "propose_changes",
    description = "Предложить изменения операций: новые приходы, расходы, переводы и изменения существующих. " +
            "Они не сохраняются, пока пользователь не примет их в приложении. Если хотя бы в одной операции " +
            "есть ошибка, не добавляется ничего. У каждой операции обязательны action и comment, а ещё: " +
            "для create_income и create_expense - date, amount, moneyAccountId, budgetAccountId; " +
            "для create_transfer - date, amount, fromAccountId, toAccountId; " +
            "для update - transactionId и хотя бы одно изменяемое поле. Прежде прочитай get_guide.",
    readOnly = false,
) { args: ProposeChangesArgs, client ->
    store.checkNotLocked()
    if (args.operations.isEmpty()) throw ToolError("Нужен непустой список operations")
    val catalog = Catalog(this)
    val pending = store.state.value.changes
    val errors = mutableListOf<String>()
    val drafts = args.operations.mapIndexedNotNull { index, operation ->
        try {
            buildDraft(operation, catalog)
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
    val added = store.add(drafts.map { it.copy(client = client) })
    ProposeChangesAnswer(
        changes = added.mapIndexed { index, change ->
            val others = added.filter { it.no < change.no }
            AddedChangeDto(
                index = index,
                no = change.no,
                summary = summary(change, catalog),
                warnings = warnings[index] + similarInRequest(change, others),
            )
        },
        pending = store.state.value.changes.size,
        note = ACCEPT_HINT,
    )
}

private fun similarInRequest(change: ProposedChange, earlier: List<ProposedChange>): List<String> =
    earlier.filter { other ->
        !change.after.deleted && !other.after.deleted &&
                other.after.date.toLocalDate() == change.after.date.toLocalDate() &&
                other.after.items.toSet() == change.after.items.toSet()
    }.map { "Такое же изменение есть в этом запросе: №${it.no}" }

@Serializable
private class UpdateChangeArgs(
    @Description("Номер изменения")
    val no: Int,
    @Description("Новая операция")
    val operation: Unparsed<OperationArgs>,
)

@Serializable
private class UpdateChangeAnswer(
    val no: Int,
    val summary: String,
    val warnings: List<String>,
    val pending: Int,
    val note: String,
)

private fun updateChangeTool(store: ProposalStore) = clientTool(
    name = "update_change",
    description = "Заменить предложенное изменение другим, номер сохраняется. Операция задаётся целиком, " +
            "как в propose_changes. Прежде прочитай get_guide.",
    readOnly = false,
) { args: UpdateChangeArgs, client ->
    store.checkNotLocked()
    val catalog = Catalog(this)
    val draft = buildDraft(args.operation, catalog)
    val warnings = similarWarnings(draft, store.state.value.changes.filter { it.no != args.no }, catalog)
    val change = store.replace(args.no, draft.copy(client = client))
    UpdateChangeAnswer(change.no, summary(change, catalog), warnings, store.state.value.changes.size, ACCEPT_HINT)
}

@Serializable
private class WithdrawChangesArgs(
    @Description("Номера изменений")
    val nos: List<Int>,
)

@Serializable
private class WithdrawChangesAnswer(
    val withdrawn: List<Int>,
    val pending: Int,
)

private fun withdrawChangesTool(store: ProposalStore) = typedTool(
    name = "withdraw_changes",
    description = "Убрать предложенные изменения по номерам. Прежде прочитай get_guide.",
    readOnly = false,
) { args: WithdrawChangesArgs ->
    store.checkNotLocked()
    val nos = args.nos.toSet()
    if (nos.isEmpty()) throw ToolError("Нужен непустой список nos")
    store.withdraw(nos)
    WithdrawChangesAnswer(nos.toList(), store.state.value.changes.size)
}

@Serializable
private class ListChangesArgs

@Serializable
private class ListChangesAnswer(
    val locked: Boolean,
    val previousList: PreviousListDto?,
    val changes: List<ChangeDto>,
)

@Serializable
private class PreviousListDto(
    val result: ListResult,
    val date: LocalDate,
    val at: Instant,
    val count: Int,
)

@Serializable
private enum class ListResult {
    @SerialName("accepted")
    ACCEPTED,

    @SerialName("rejected")
    REJECTED,
}

@Serializable
private class ChangeDto(
    val no: Int,
    val type: ChangeType,
    val comment: String,
    val stale: Boolean,
    // not written for changes which are not stale
    val staleReason: String? = null,
    val before: TransactionDto?,
    val after: TransactionDto,
)

private fun listChangesTool(store: ProposalStore) = typedTool(
    name = "list_changes",
    description = "Предложенные изменения, которые пользователь ещё не принял, блокировка списка и то, чем " +
            "закончился прошлый список. Прежде прочитай get_guide.",
) { _: ListChangesArgs ->
    val state = store.state.value
    val catalog = Catalog(this)
    val stale = staleReasons(state.changes)
    ListChangesAnswer(
        locked = state.locked,
        previousList = state.previousList?.toDto(),
        changes = state.changes.map { it.toDto(stale[it.no], catalog) },
    )
}

private fun ListEnd.toDto() = PreviousListDto(
    result = if (accepted) ListResult.ACCEPTED else ListResult.REJECTED,
    date = at.toLocalDate(),
    at = at,
    count = count,
)

private fun ProposedChange.toDto(staleReason: String?, catalog: Catalog) = ChangeDto(
    no = no,
    type = type,
    comment = comment,
    stale = staleReason != null,
    staleReason = staleReason,
    before = before?.toDto(catalog),
    after = after.toDto(catalog),
)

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
