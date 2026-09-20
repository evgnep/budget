package su.nepom.budget.android.dashboard

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import su.nepom.budget.android.testutils.AbstractRepositoryTest
import su.nepom.budget.event.DashboardContent
import su.nepom.budget.model.Uuid
import kotlin.time.Duration.Companion.seconds

class DashboardRepositoryTest : AbstractRepositoryTest() {

  private fun createRepository() = DashboardRepository(session, scope)

  private fun dashboard(name: String, order: Int = 0) = DashboardContent(
    Uuid.generate(),
    owner = "user",
    name = name,
    order = order,
    showAtPlaces = emptyList(),
    hideAtPlaces = emptyList(),
    widgets = emptyList(),
  )

  @Test
  fun `initial load reads existing dashboards`() = runBlocking<Unit> {
    val dashboard1 = dashboard("dashboard 1")
    val dashboard2 = dashboard("dashboard 2")
    session.coroDbOp { save(dashboard1, dashboard2) }

    val repository = createRepository()

    val items = withTimeout(5.seconds) { repository.dashboards.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value }).containsExactlyInAnyOrder(dashboard1, dashboard2)
  }

  @Test
  fun `db insert appends to the live list`() = runBlocking<Unit> {
    val dashboard1 = dashboard("dashboard 1")
    session.coroDbOp { save(dashboard1) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.dashboards.items.first { it.size == 1 } }

    val dashboard2 = dashboard("dashboard 2")
    session.coroDbOp { save(dashboard2) }

    val items = withTimeout(5.seconds) { repository.dashboards.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value }).containsExactlyInAnyOrder(dashboard1, dashboard2)
  }

  @Test
  fun `db update refreshes the live entity in place`() = runBlocking<Unit> {
    val dashboard1 = dashboard("dashboard 1")
    session.coroDbOp { save(dashboard1) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.dashboards.items.first { it.size == 1 } }

    val entityBefore = repository.dashboards[dashboard1.id]
    assertThat(entityBefore).isNotNull

    val renamed = dashboard1.copy(name = "renamed dashboard")
    session.coroDbOp { save(renamed) }
    withTimeout(5.seconds) { entityBefore!!.content.first { it == renamed } }

    assertThat(repository.dashboards.items.value).hasSize(1)
    assertThat(repository.dashboards[dashboard1.id]).isSameAs(entityBefore)
  }
}
