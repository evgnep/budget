package su.nepom.budget.event

import kotlinx.datetime.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.ObjectKind

/**
 * The current revision (balance check) status of an account. See docs/account-check.md.
 *
 * There is exactly one record per account ([id] == `accountId.uuid`), overwritten in place on
 * every state change (checked / cancelled / auto-invalidated). Nothing is hidden - the full
 * history of past states is already kept for free in the event log (every save produces an
 * `Event`, like for any other object), so undo restores the previous state by reading that log
 * instead of maintaining a manual history (see `undoRevisionState`).
 */
@Serializable
@SerialName("AccountRevisionStateContentV1")
data class AccountRevisionStateContentV1(
    val accountId: AccountId,
    // non-null = balance confirmed at this moment; null = not checked / invalidated
    val checkedAt: Instant?,
) : StorableContent, ActualVersionContent {
    override val id get() = accountId.uuid
    override val objectKind: ObjectKind get() = ObjectKind.ACCOUNT_REVISION_STATE
    override val isHidden: Boolean get() = false
}

/**
 * Actual version of AccountRevisionState content
 */
typealias AccountRevisionStateContent = AccountRevisionStateContentV1
