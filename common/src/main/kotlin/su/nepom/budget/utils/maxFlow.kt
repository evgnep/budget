package su.nepom.budget.utils

/** Capacity of an edge without a limit. Large enough for any sum of money, small enough not to overflow. */
const val UNLIMITED_CAPACITY: Long = Long.MAX_VALUE / 4

/**
 * Maximum flow in a directed graph with integer capacities (Dinic's algorithm).
 * Nodes are numbers `0 until nodeCount`. Used by the coverage calculation, see docs/coverage.md.
 */
class MaxFlow(private val nodeCount: Int) {
  private val to = ArrayList<Int>()
  private val capacity = ArrayList<Long>()
  private val initial = ArrayList<Long>()
  private val edgesOf = Array(nodeCount) { ArrayList<Int>() }

  /** Adds an edge and returns its index for [flowOf]. */
  fun addEdge(from: Int, to: Int, capacity: Long): Int {
    require(capacity >= 0) { "Capacity must not be negative: $capacity" }
    val index = this.to.size
    addHalf(from, to, capacity)
    addHalf(to, from, 0)
    return index
  }

  private fun addHalf(from: Int, to: Int, capacity: Long) {
    edgesOf[from].add(this.to.size)
    this.to.add(to)
    this.capacity.add(capacity)
    initial.add(capacity)
  }

  fun flowOf(edge: Int): Long = initial[edge] - capacity[edge]

  /**
   * Makes the flow from [source] to [sink] maximum and returns how much was added. Can be called again after
   * new edges are added: the flow that is already there is kept and only made larger.
   */
  fun run(source: Int, sink: Int): Long {
    var total = 0L
    while (true) {
      val level = levels(source)
      if (level[sink] < 0) return total
      val next = IntArray(nodeCount)
      while (true) {
        val pushed = push(source, sink, UNLIMITED_CAPACITY, level, next)
        if (pushed == 0L) break
        total += pushed
      }
    }
  }

  /** Nodes that can be reached from [source] by edges with capacity left (after [run]). */
  fun reachable(source: Int): BooleanArray {
    val seen = BooleanArray(nodeCount)
    val queue = ArrayDeque<Int>()
    seen[source] = true
    queue.add(source)
    while (queue.isNotEmpty()) {
      val node = queue.removeFirst()
      for (e in edgesOf[node]) {
        val target = to[e]
        if (capacity[e] > 0 && !seen[target]) {
          seen[target] = true
          queue.add(target)
        }
      }
    }
    return seen
  }

  private fun levels(source: Int): IntArray {
    val level = IntArray(nodeCount) { -1 }
    val queue = ArrayDeque<Int>()
    level[source] = 0
    queue.add(source)
    while (queue.isNotEmpty()) {
      val node = queue.removeFirst()
      for (e in edgesOf[node]) {
        val target = to[e]
        if (capacity[e] > 0 && level[target] < 0) {
          level[target] = level[node] + 1
          queue.add(target)
        }
      }
    }
    return level
  }

  private fun push(node: Int, sink: Int, limit: Long, level: IntArray, next: IntArray): Long {
    if (node == sink) return limit
    val edges = edgesOf[node]
    while (next[node] < edges.size) {
      val e = edges[next[node]]
      val target = to[e]
      if (capacity[e] > 0 && level[target] == level[node] + 1) {
        val pushed = push(target, sink, minOf(limit, capacity[e]), level, next)
        if (pushed > 0) {
          capacity[e] -= pushed
          capacity[e xor 1] += pushed
          return pushed
        }
      }
      next[node]++
    }
    return 0
  }
}
