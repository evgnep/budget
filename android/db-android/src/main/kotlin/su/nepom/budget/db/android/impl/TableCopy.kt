package su.nepom.budget.db.android.impl

import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory copy of a small table. Uncommitted changes of the current write transaction live in a
 * separate overlay, so readers in other sessions do not see them before commit.
 */
internal open class TableCopy<K : Any, V : Any>(
    private val name: String,
    queryAllRecords: () -> Map<K, V>,
) {
    protected val committed: MutableMap<K, V> = ConcurrentHashMap(queryAllRecords())

    private val currentTransaction: MutableMap<K, V> = ConcurrentHashMap()

    fun onTransactionStart() = currentTransaction.clear()

    fun onTransactionCommit() {
        committed += currentTransaction
        currentTransaction.clear()
    }

    fun onTransactionRollback() = currentTransaction.clear()

    fun getAll(): Map<K, V> = if (currentTransaction.isEmpty()) committed
    else HashMap(committed).apply { putAll(currentTransaction) }

    operator fun get(id: K): V? = currentTransaction[id] ?: committed[id]

    fun getOrThrow(id: K): V = get(id) ?: throw NoSuchElementException("No $name with id $id")

    fun setInTransaction(id: K, value: V) {
        currentTransaction[id] = value
    }
}
