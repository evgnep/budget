package su.nepom.budget.android.currency

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import su.nepom.budget.android.testutils.AbstractRepositoryTest
import su.nepom.budget.android.testutils.Mocks.eur
import su.nepom.budget.android.testutils.Mocks.rub
import su.nepom.budget.android.testutils.Mocks.usd
import kotlin.time.Duration.Companion.seconds

class CurrencyRepositoryTest: AbstractRepositoryTest() {

  private fun createRepository() = CurrencyRepository(session, scope)

  @Test
  fun `initial load reads existing currencies`() = runBlocking<Unit> {
    session.coroDbOp { save(rub, usd) }

    val repository = createRepository()

    val items = withTimeout(5.seconds) { repository.currencies.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value }).containsExactlyInAnyOrder(rub, usd)
  }

  @Test
  fun `db insert appends to the live list`() = runBlocking<Unit> {
    session.coroDbOp { save(rub) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.currencies.items.first { it.size == 1 } }

    session.coroDbOp { save(eur) }

    val items = withTimeout(5.seconds) { repository.currencies.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value }).containsExactlyInAnyOrder(rub, eur)
  }

  @Test
  fun `db update refreshes the live entity in place`() = runBlocking<Unit> {
    session.coroDbOp { save(rub) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.currencies.items.first { it.size == 1 } }

    var lastName: String? = null
    val entityBefore = repository.currencies[rub.id.uuid]
    assertThat(entityBefore).isNotNull
    entityBefore!!.content
      .onEach { lastName = it.name }
      .launchIn(scope)

    val renamed = rub.copy(name = "Российский рубль")
    session.coroDbOp { save(renamed) }
    withTimeout(5.seconds) { entityBefore.content.first { it == renamed } }

    assertThat(repository.currencies.items.value).hasSize(1)
    assertThat(repository.currencies[rub.id.uuid]).isSameAs(entityBefore)
    assertThat(lastName).isEqualTo(renamed.name)
  }
}
