package su.nepom.budget.mcp.proposal

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.Instant
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.utils.SecondsClock

private val logger = KotlinLogging.logger {}

enum class ChangeType { ADDED, CHANGED, DELETED }

/**
 * A change of one operation which an agent proposes and the user has not accepted yet.
 */
data class ProposedChange(
    val no: Int,
    // null for a new operation
    val before: TransactionContent?,
    val after: TransactionContent,
    val comment: String,
    // grows with every added or replaced change, so the app can mark what is new
    val revision: Long,
    // name and version of the client which proposed the change
    val client: String = "",
) {
    val type: ChangeType
        get() = when {
            before == null -> ChangeType.ADDED
            after.deleted && !before.deleted -> ChangeType.DELETED
            else -> ChangeType.CHANGED
        }
}

internal data class ChangeDraft(
    val before: TransactionContent?,
    val after: TransactionContent,
    val comment: String,
    val client: String = "",
)

/**
 * How and when the previous list of changes ended.
 */
data class ListEnd(val accepted: Boolean, val at: Instant, val count: Int)

data class ProposalState(
    val changes: List<ProposedChange> = emptyList(),
    // the user checks the list, agents can't change it
    val locked: Boolean = false,
    val previousList: ListEnd? = null,
)

private const val LOCKED_MESSAGE =
    "Сейчас пользователь проверяет список изменений в приложении, менять его нельзя. " +
            "Дождись ответа пользователя, не повторяй вызов в цикле."

/**
 * Proposed changes, kept in memory only. Numbers of changes are never repeated while the app works.
 */
class ProposalStore {
    private var lastNo = 0
    private var lastRevision = 0L

    private val stateBacked = MutableStateFlow(ProposalState())

    val state: StateFlow<ProposalState> = stateBacked.asStateFlow()

    private val current get() = stateBacked.value

    internal fun checkNotLocked() {
        if (current.locked) throw ToolError(LOCKED_MESSAGE)
    }

    @Synchronized
    internal fun add(drafts: List<ChangeDraft>): List<ProposedChange> {
        checkNotLocked()
        val changes = current.changes.toMutableList()
        val added = drafts.map { draft ->
            checkNoOtherChange(changes, draft, null)
            ProposedChange(++lastNo, draft.before, draft.after, draft.comment, ++lastRevision, draft.client)
                .also { changes += it }
        }
        val previous = if (current.changes.isEmpty()) null else current.previousList
        stateBacked.value = current.copy(changes = changes, previousList = previous)
        return added
    }

    @Synchronized
    internal fun replace(no: Int, draft: ChangeDraft): ProposedChange {
        checkNotLocked()
        checkExists(listOf(no))
        checkNoOtherChange(current.changes, draft, no)
        val change = ProposedChange(no, draft.before, draft.after, draft.comment, ++lastRevision, draft.client)
        stateBacked.value = current.copy(changes = current.changes.map { if (it.no == no) change else it })
        return change
    }

    @Synchronized
    internal fun withdraw(nos: Set<Int>) {
        checkNotLocked()
        checkExists(nos)
        stateBacked.value = current.copy(changes = current.changes.filterNot { it.no in nos })
    }

    /**
     * The user removes one change. It works also when the list is locked.
     */
    @Synchronized
    fun remove(no: Int) {
        logger.info { "User removed change $no" }
        val changes = current.changes.filterNot { it.no == no }
        stateBacked.value = current.copy(changes = changes, locked = current.locked && changes.isNotEmpty())
    }

    @Synchronized
    fun lock() {
        if (current.changes.isEmpty() || current.locked) return
        logger.info { "User locked the list of ${current.changes.size} changes" }
        stateBacked.value = current.copy(locked = true)
    }

    @Synchronized
    fun unlock() {
        if (!current.locked) return
        logger.info { "The list of changes is unlocked" }
        stateBacked.value = current.copy(locked = false)
    }

    /**
     * All changes are saved to the database.
     */
    @Synchronized
    fun accepted() = finish(accepted = true)

    @Synchronized
    fun reject() = finish(accepted = false)

    private fun finish(accepted: Boolean) {
        val changes = current.changes
        if (changes.isEmpty()) return
        logger.info { "User ${if (accepted) "accepted" else "rejected"} changes ${changes.map { it.no }}" }
        stateBacked.value = ProposalState(previousList = ListEnd(accepted, SecondsClock.now(), changes.size))
    }

    /**
     * Forgets everything about the current database. Numbers continue to grow.
     */
    @Synchronized
    fun clear() {
        if (current.changes.isNotEmpty()) logger.info { "Changes ${current.changes.map { it.no }} are dropped" }
        stateBacked.value = ProposalState()
    }

    private fun checkExists(nos: Collection<Int>) {
        val missing = nos - current.changes.mapTo(mutableSetOf()) { it.no }
        if (missing.isNotEmpty()) throw ToolError(
            "Нет изменений с номерами ${missing.joinToString()}, текущий список даёт list_changes"
        )
    }

    private fun checkNoOtherChange(changes: List<ProposedChange>, draft: ChangeDraft, replacedNo: Int?) {
        val other = changes.firstOrNull { it.no != replacedNo && it.after.id == draft.after.id } ?: return
        throw ToolError("Для операции ${draft.after.id.id} уже есть изменение №${other.no}, замени его через update_change")
    }
}
