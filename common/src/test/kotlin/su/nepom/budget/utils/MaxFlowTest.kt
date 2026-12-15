package su.nepom.budget.utils

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MaxFlowTest {
  @Test
  fun `flow is limited by the narrowest edges`() {
    // 0 -> 1 -> 3, 0 -> 2 -> 3, 1 -> 2
    val flow = MaxFlow(4)
    val e01 = flow.addEdge(0, 1, 10)
    val e02 = flow.addEdge(0, 2, 5)
    flow.addEdge(1, 2, 15)
    val e13 = flow.addEdge(1, 3, 4)
    val e23 = flow.addEdge(2, 3, 10)
    // when
    val total = flow.run(0, 3)
    // then
    assertThat(total).isEqualTo(14)
    assertThat(flow.flowOf(e13)).isEqualTo(4)
    assertThat(flow.flowOf(e23)).isEqualTo(10)
    assertThat(flow.flowOf(e01) + flow.flowOf(e02)).isEqualTo(14)
  }

  @Test
  fun `bipartite matching needs rerouting`() {
    // needs 1, 2 -> money 3, 4; need 1 can use both, need 2 only money 3
    val flow = MaxFlow(6)
    flow.addEdge(0, 1, 5)
    flow.addEdge(0, 2, 5)
    flow.addEdge(1, 3, UNLIMITED_CAPACITY)
    flow.addEdge(1, 4, UNLIMITED_CAPACITY)
    flow.addEdge(2, 3, UNLIMITED_CAPACITY)
    flow.addEdge(3, 5, 5)
    flow.addEdge(4, 5, 5)
    // then
    assertThat(flow.run(0, 5)).isEqualTo(10)
  }

  @Test
  fun `reachable nodes show the cut`() {
    // need 1 (8) can use only money 3 (5); need 2 (2) uses money 4 (10)
    val flow = MaxFlow(6)
    flow.addEdge(0, 1, 8)
    flow.addEdge(0, 2, 2)
    flow.addEdge(1, 3, UNLIMITED_CAPACITY)
    flow.addEdge(2, 4, UNLIMITED_CAPACITY)
    flow.addEdge(3, 5, 5)
    flow.addEdge(4, 5, 10)
    // when
    assertThat(flow.run(0, 5)).isEqualTo(7)
    // then
    assertThat(flow.reachable(0).toList()).containsExactly(true, true, false, true, false, false)
  }

  @Test
  fun `run after new edges keeps the flow and adds to it`() {
    // need 1 (8) is added first and takes money 3 (10); need 2 (5) can use money 3 and money 4 (2)
    val flow = MaxFlow(6)
    flow.addEdge(1, 3, UNLIMITED_CAPACITY)
    flow.addEdge(2, 3, UNLIMITED_CAPACITY)
    flow.addEdge(2, 4, UNLIMITED_CAPACITY)
    flow.addEdge(3, 5, 10)
    flow.addEdge(4, 5, 2)
    val e01 = flow.addEdge(0, 1, 8)
    assertThat(flow.run(0, 5)).isEqualTo(8)
    // when
    val e02 = flow.addEdge(0, 2, 5)
    val added = flow.run(0, 5)
    // then
    assertThat(added).isEqualTo(4)
    assertThat(flow.flowOf(e01)).isEqualTo(8)
    assertThat(flow.flowOf(e02)).isEqualTo(4)
  }

  @Test
  fun `graph without edges has no flow`() {
    val flow = MaxFlow(2)
    assertThat(flow.run(0, 1)).isZero()
  }
}
