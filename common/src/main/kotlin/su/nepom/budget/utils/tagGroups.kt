package su.nepom.budget.utils

import su.nepom.budget.db.Session
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.event.tagGroupDao
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.Uuid

// Rules of tag groups are in docs/tag-groups.md

/**
 * Not saved changes of one tag group and of the tags of accounts. Accounts are not stored here: every
 * query gets the current account and shows it as it will be after saving.
 *
 * Operations with wrong arguments throw [IllegalArgumentException] with a message for the user.
 */
class TagGroupDraft(val original: TagGroupContent?, private val id: Uuid = original?.id ?: Uuid.generate()) {

  /**
   * A value of the group. [origin] is the tag on accounts which the value stands for: its name in [original],
   * or the name it was added with. Null only for a new value with the name of a value which was renamed.
   */
  class Value internal constructor(val origin: String?, name: String) {
    var name: String = name
      internal set

    val isRenamed get() = origin != null && origin != name

    override fun toString() = name
  }

  var name: String = original?.name ?: ""
  var accountKinds: Set<AccountKind> = original?.accountKinds ?: setOf(AccountKind.MONEY)
  var orderNo: Int = original?.orderNo ?: 0
  var isHidden: Boolean = original?.isHidden ?: false

  private val _values = original?.tags.orEmpty().mapTo(mutableListOf()) { Value(it, it) }
  val values: List<Value> get() = _values

  // origin -> true if the tag is removed from accounts, false if it stays as a tag without group
  private val removed = mutableMapOf<String, Boolean>()

  // value of the group set by hand for an account; null value means "no value"
  private val assignments = mutableMapOf<AccountId, Value?>()

  fun value(name: String): Value? = _values.firstOrNull { it.name == name }

  /**
   * Adds a value at the end. Accounts which already have this tag get the value. If it is a value of
   * [original] removed before, it is restored.
   */
  fun addValue(name: String): Value {
    val clean = checkNewName(name, null)
    removed.remove(clean)
    // the tag on accounts is already taken by a renamed value: they get the new name of that value
    val origin = clean.takeIf { _values.none { value -> value.origin == it } }
    return Value(origin, clean).also { _values += it }
  }

  fun renameValue(value: Value, newName: String) {
    checkOwn(value)
    value.name = checkNewName(newName, value)
  }

  /**
   * Removes the value. For a value of [original], [removeFromAccounts] says what happens with the tag on
   * accounts: it is removed, or it stays as a tag without group. Accounts given this value by hand get
   * back to what they had before.
   */
  fun removeValue(value: Value, removeFromAccounts: Boolean) {
    checkOwn(value)
    _values.remove(value)
    if (value.origin != null) removed[value.origin] = removeFromAccounts
    assignments.entries.removeIf { it.value === value }
  }

  fun moveValue(value: Value, delta: Int) {
    checkOwn(value)
    val from = _values.indexOf(value)
    val to = (from + delta).coerceIn(0, _values.size - 1)
    _values.removeAt(from)
    _values.add(to, value)
  }

  /** Sets the value of the group for the account, null means "no value". Other values of the group are removed. */
  fun assign(account: AccountId, value: Value?) {
    if (value != null) checkOwn(value)
    assignments[account] = value
  }

  /** The group as it will be saved. */
  fun group(): TagGroupContent = TagGroupContent(
    id = id,
    name = name.trim(),
    tags = _values.map { it.name },
    accountKinds = accountKinds,
    orderNo = orderNo,
    isHidden = isHidden,
  )

  /** Tags of the account as they will be after saving. */
  fun tagsOf(account: AccountContent): Set<String> {
    val renames = _values.filter { it.isRenamed }.associate { it.origin!! to it.name }
    var tags = account.tags
      .filter { removed[it] != true }
      .mapTo(linkedSetOf()) { renames[it] ?: it }
    if (account.id in assignments) {
      val names = _values.mapTo(mutableSetOf()) { it.name }
      tags = tags.filterTo(linkedSetOf()) { it !in names }
      assignments[account.id]?.let { tags += it.name }
    }
    return tags.toSortedSet()
  }

  /** Values of the group which the account will have, in the order of the group. */
  fun valuesOf(account: AccountContent): List<Value> {
    val tags = tagsOf(account)
    return _values.filter { it.name in tags }
  }

  fun appliesTo(account: AccountContent) = account.kind in accountKinds

  /**
   * What will be saved. [accounts] are all accounts, also hidden ones: a renamed tag is changed
   * everywhere. [otherGroups] are the other groups, hidden ones are ignored.
   */
  fun plan(accounts: List<AccountContent>, otherGroups: List<TagGroupContent>): TagGroupPlan {
    val group = group()
    val errors = mutableListOf<String>()
    if (group.name.isEmpty()) errors += "Не задано название группы"
    if (group.accountKinds.isEmpty()) errors += "Не выбран ни один вид счетов"
    val visibleOthers = otherGroups.filter { !it.isHidden && it.id != group.id }
    if (!group.isHidden) {
      visibleOthers.firstOrNull { it.name.equals(group.name, ignoreCase = true) }
        ?.let { errors += "Группа \"${it.name}\" уже есть" }
    }

    val renamedTags = _values.filter { it.isRenamed }.mapTo(mutableSetOf()) { it.origin!! }
    val removedTags = removed.filterValues { it }.keys
    // a tag in several groups is one tag on accounts: changing it here would break the other groups
    renamedTags.forEach { tag ->
      otherGroupWith(tag, otherGroups)?.let { errors += sharedTagError(tag, it, "переименовать") }
    }
    removedTags.forEach { tag ->
      otherGroupWith(tag, otherGroups)?.let { errors += sharedTagError(tag, it, "убрать со счетов") }
    }
    val changes = accounts.mapNotNull { account ->
      val after = tagsOf(account)
      if (after == account.tags) return@mapNotNull null
      AccountTagsChange(
        before = account,
        after = account.copy(tags = after),
        renamed = account.tags.any { it in renamedTags },
        removed = account.tags.any { it in removedTags },
        assigned = account.id in assignments,
      )
    }
    return TagGroupPlan(original, group, group != original, changes, errors)
  }

  /** A visible group from [otherGroups], except this one, which also has [tag]. */
  fun otherGroupWith(tag: String, otherGroups: List<TagGroupContent>): TagGroupContent? =
    otherGroups.firstOrNull { !it.isHidden && it.id != id && tag in it.tags }

  private fun checkOwn(value: Value) = require(_values.any { it === value }) { "Значение не из этой группы" }

  private fun checkNewName(name: String, except: Value?): String {
    val clean = name.trim()
    require(clean.isNotEmpty()) { "Значение не может быть пустым" }
    require(_values.none { it !== except && it.name == clean }) { "Значение \"$clean\" уже есть в группе" }
    return clean
  }
}

fun sharedTagError(tag: String, other: TagGroupContent, action: String) =
  "Тег \"$tag\" есть также в группе \"${other.name}\", его нельзя $action"

class AccountTagsChange(
  val before: AccountContent,
  val after: AccountContent,
  /** the account had a renamed value */
  val renamed: Boolean,
  /** the account had a value removed together with its tag */
  val removed: Boolean,
  /** the value of the account was set by hand */
  val assigned: Boolean,
)

class TagGroupPlan(
  /** the version of the group the changes are based on, null for a new group */
  val original: TagGroupContent?,
  val group: TagGroupContent,
  val groupChanged: Boolean,
  val accounts: List<AccountTagsChange>,
  /** messages for the user; nothing can be saved while there are errors */
  val errors: List<String>,
) {
  val isEmpty get() = !groupChanged && accounts.isEmpty()
}

/**
 * Saves the group and the accounts in one transaction. Fails if the group or an account was changed
 * after the plan was made (for example by sync): then nothing is saved.
 */
fun Session.saveTagGroupPlan(plan: TagGroupPlan) {
  require(plan.errors.isEmpty()) { plan.errors.joinToString("\n") }
  inTransaction {
    require(tagGroupDao.getById(plan.group.id) == plan.original) {
      "Группа \"${plan.group.name}\" изменилась, отмените изменения и повторите"
    }
    plan.accounts.forEach { change ->
      val current = accountDao.getById(change.before.id.uuid)
      require(current == change.before) { "Счёт \"${change.before.name}\" изменился, повторите сохранение" }
      accountDao.save(change.after)
    }
    if (plan.groupChanged) tagGroupDao.save(plan.group)
  }
}
