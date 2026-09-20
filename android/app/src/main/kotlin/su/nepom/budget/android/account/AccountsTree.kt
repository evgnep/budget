package su.nepom.budget.android.account

// Porting of the group tree logic from the desktop
// su.nepom.budget.desktop.ui.balance.BalanceController (GroupNode / buildGroupTree): accounts are
// grouped by their AccountContent.groupPath, a manually maintained "chain from root" list of
// group names, not by owner or by a real parent-account hierarchy.
private const val OTHER_GROUP = "Прочие"

internal data class GroupNode(
  val path: List<String>,
  val name: String,
  val children: List<GroupNode>,
  val accounts: List<AccountExtendedContent>,
  val accountCount: Int,
)

internal fun buildTree(accounts: List<AccountExtendedContent>): List<GroupNode> {
  val root = MutableGroupNode(emptyList(), "")
  for (account in accounts) {
    val path = account.account.groupPath.ifEmpty { listOf(OTHER_GROUP) }
    var node = root
    var currentPath = emptyList<String>()
    for (name in path) {
      currentPath = currentPath + name
      node = node.children.getOrPut(name) { MutableGroupNode(currentPath, name) }
    }
    node.accounts += account
  }
  return root.sortedChildren().map { it.toGroupNode() }
}

private class MutableGroupNode(val path: List<String>, val name: String) {
  val children = linkedMapOf<String, MutableGroupNode>()
  val accounts = mutableListOf<AccountExtendedContent>()

  // "Прочие" always last; then by the lowest account orderNo in the subtree, then by name.
  fun sortedChildren(): List<MutableGroupNode> = children.values.sortedWith(
    compareBy({ it.name == OTHER_GROUP }, { it.minOrderNo() }, { it.name.lowercase() })
  )

  private fun minOrderNo(): Int =
    (accounts.map { it.account.orderNo } + children.values.map { it.minOrderNo() }).minOrNull()
      ?: Int.MAX_VALUE

  fun toGroupNode(): GroupNode {
    val sortedAccounts = accounts.sortedWith(
      compareBy({ it.account.name.lowercase() }, { it.currency.name })
    )
    val childNodes = sortedChildren().map { it.toGroupNode() }
    val count = sortedAccounts.size + childNodes.sumOf { it.accountCount }
    return GroupNode(path, name, childNodes, sortedAccounts, count)
  }
}

// A group matches by its own name pulls in every account under it, regardless of whether their
// names match; an unmatched group is only kept if some descendant (group or account) matches.
internal fun GroupNode.filtered(query: String): GroupNode? {
  if (query.isBlank()) return this
  if (name.contains(query, ignoreCase = true)) return this
  val childNodes = children.mapNotNull { it.filtered(query) }
  val ownAccounts = accounts.filter { it.account.name.contains(query, ignoreCase = true) }
  if (childNodes.isEmpty() && ownAccounts.isEmpty()) return null
  return copy(
    children = childNodes,
    accounts = ownAccounts,
    accountCount = childNodes.sumOf { it.accountCount } + ownAccounts.size,
  )
}

internal sealed interface AccountTreeRow {
  val depth: Int

  data class Group(override val depth: Int, val node: GroupNode, val expanded: Boolean) :
    AccountTreeRow

  data class Account(override val depth: Int, val account: AccountExtendedContent) : AccountTreeRow
}

internal fun flattenVisible(
  roots: List<GroupNode>,
  collapsed: Set<List<String>>
): List<AccountTreeRow> {
  val rows = mutableListOf<AccountTreeRow>()
  fun visit(node: GroupNode, depth: Int) {
    val expanded = node.path !in collapsed
    rows += AccountTreeRow.Group(depth, node, expanded)
    if (expanded) {
      node.children.forEach { visit(it, depth + 1) }
      node.accounts.forEach { rows += AccountTreeRow.Account(depth + 1, it) }
    }
  }
  roots.forEach { visit(it, 0) }
  return rows
}

internal fun allGroupPaths(roots: List<GroupNode>): Set<List<String>> {
  val paths = mutableSetOf<List<String>>()
  fun visit(node: GroupNode) {
    paths += node.path
    node.children.forEach { visit(it) }
  }
  roots.forEach { visit(it) }
  return paths
}

internal fun accountsCountLabel(count: Int): String {
  val mod100 = count % 100
  val mod10 = count % 10
  val word = when {
    mod100 in 11..14 -> "счетов"
    mod10 == 1 -> "счёт"
    mod10 in 2..4 -> "счёта"
    else -> "счетов"
  }
  return "$count $word"
}
