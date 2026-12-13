package su.nepom.budget.event

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid

/**
 * Group of account tags: an account has at most one tag of the group. Values are ordinary tags in
 * [AccountContent.tags]. See docs/tag-groups.md.
 */
@Serializable
@SerialName("TagGroupContentV1")
data class TagGroupContentV1(
  override val id: Uuid,
  val name: String,
  val tags: List<String>,
  val accountKinds: Set<AccountKind> = setOf(AccountKind.MONEY),
  val orderNo: Int = 0,
  override val isHidden: Boolean = false,
) : StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.TAG_GROUP

  fun appliesTo(account: AccountContent) = account.kind in accountKinds

  /** Values of the group which the account has, in the order of the group. More than one is an error of data. */
  fun valuesOf(account: AccountContent): List<String> = tags.filter { it in account.tags }

  /** The value of the account in the group: the first one if there are several. */
  fun valueOf(account: AccountContent): String? = tags.firstOrNull { it in account.tags }
}

/**
 * Actual version of TagGroupContent
 */
typealias TagGroupContent = TagGroupContentV1

val Session.tagGroupDao: SimpleObjectDao<TagGroupContent>
  get() = simpleObjectDao(ObjectKind.TAG_GROUP)

/** Filter of accounts by the value of one tag group. */
sealed interface TagGroupValueFilter {
  data object All : TagGroupValueFilter

  /** the account has no value of the group */
  data object NotSpecified : TagGroupValueFilter

  /** the account has more than one value of the group - an error of data */
  data object Several : TagGroupValueFilter

  data class Value(val name: String) : TagGroupValueFilter

  /**
   * [applies] - the group is for the kind of the account, [values] - values of the group the account has.
   * An account of another kind passes only [All].
   */
  fun matches(applies: Boolean, values: List<String>): Boolean = when (this) {
    All -> true
    NotSpecified -> applies && values.isEmpty()
    Several -> applies && values.size > 1
    is Value -> applies && name in values
  }

  fun matches(group: TagGroupContent, account: AccountContent): Boolean =
    matches(group.appliesTo(account), group.valuesOf(account))
}

/**
 * Checks only the group itself. Checks against other groups (a tag in two groups, the same name) are
 * done by the UI: two places can make such groups at the same time, and sync must not fail on it.
 */
fun TagGroupContent.validate() {
  require(name.isNotBlank()) { "Tag group name is empty" }
  require(tags.none { it.isBlank() }) { "Tag group '$name' has an empty value" }
  require(tags.size == tags.toSet().size) { "Tag group '$name' has the same value twice" }
}
