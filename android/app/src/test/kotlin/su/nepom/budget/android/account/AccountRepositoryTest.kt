package su.nepom.budget.android.account

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.Instant
import kotlinx.datetime.plus
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import su.nepom.budget.android.currency.CurrencyRepository
import su.nepom.budget.android.testutils.AbstractRepositoryTest
import su.nepom.budget.android.testutils.Mocks.account
import su.nepom.budget.android.testutils.Mocks.accountRubBudget1
import su.nepom.budget.android.testutils.Mocks.accountRubMoney1
import su.nepom.budget.android.testutils.Mocks.rub
import su.nepom.budget.android.testutils.Mocks.transactionSimple
import su.nepom.budget.android.testutils.Mocks.usd
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.DailyAllowance
import su.nepom.budget.event.Reserve
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.TransactionContentItem
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.toLocalDate
import kotlin.time.Duration.Companion.seconds

class AccountRepositoryTest: AbstractRepositoryTest() {

  private lateinit var currencyRepository: CurrencyRepository

  val op1 = transactionSimple(accountRubMoney1, accountRubBudget1, 100)
  val op2 = transactionSimple(accountRubMoney1, accountRubBudget1, -20)

  @Before
  fun setUp2() = runBlocking {
    session.coroDbOp {
      save(rub, usd)
    }
    currencyRepository = CurrencyRepository(session, scope)
  }

  private fun createRepository() = AccountRepository(session, scope, currencyRepository)

  @Test
  fun `initial load reads existing accounts`() = runBlocking<Unit> {
    session.coroDbOp {
      save(rub, usd, accountRubMoney1, accountRubBudget1, op1, op2)
    }

    val repository = createRepository()

    val items = withTimeout(5.seconds) { repository.accounts.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value.account })
      .containsExactlyInAnyOrder(accountRubMoney1, accountRubBudget1)
    assertThat(items.map { it.content.value.currency })
      .containsExactlyInAnyOrder(rub, rub)
    assertThat(items.map { it.content.value.rest.toString() })
      .containsExactlyInAnyOrder("0.80", "0.80")
  }

  @Test
  fun `db insert appends a new account to the live list`() = runBlocking<Unit> {
    val repository = createRepository()
    session.coroDbOp { save(accountRubMoney1) }

    withTimeout(5.seconds) { repository.accounts.items.first { it.size == 1 } }

    val accountRubMoney2 = account("account rub money 2")
    session.coroDbOp { save(accountRubMoney2) }

    val items = withTimeout(5.seconds) { repository.accounts.items.first { it.size == 2 } }
    assertThat(items.map { it.content.value.account })
      .containsExactlyInAnyOrder(accountRubMoney1, accountRubMoney2)
  }

  @Test
  fun `db update refreshes the account content in place`() = runBlocking<Unit> {
    session.coroDbOp { save(accountRubMoney1) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.accounts.items.first { it.size == 1 } }

    val entityBefore = repository.accounts[accountRubMoney1.id.uuid]
    assertThat(entityBefore).isNotNull

    val renamed = accountRubMoney1.copy(name = "renamed account")
    session.coroDbOp { save(renamed) }
    withTimeout(5.seconds) { entityBefore!!.content.first { it.account == renamed } }

    assertThat(repository.accounts.items.value).hasSize(1)
    assertThat(repository.accounts[accountRubMoney1.id.uuid]).isSameAs(entityBefore)
  }

  @Test
  fun `new transaction updates the rest in place`() = runBlocking<Unit> {
    session.coroDbOp { save(accountRubMoney1, accountRubBudget1, op1) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.accounts.items.first { it.size == 2 } }

    val entityBefore = repository.accounts[accountRubMoney1.id.uuid]
    assertThat(entityBefore).isNotNull
    assertThat(entityBefore!!.content.value.rest.toString()).isEqualTo("1.00")

    session.coroDbOp { save(op2) }
    withTimeout(5.seconds) { entityBefore.content.first { it.rest.toString() == "0.80" } }

    assertThat(repository.accounts.items.value).hasSize(2)
    assertThat(repository.accounts[accountRubMoney1.id.uuid]).isSameAs(entityBefore)
  }

  @Test
  fun `daily balance reflects budget reserves and reserved transaction items`() = runBlocking<Unit> {
    // amount = 0 makes the daily allowance not depend on how many days remain until the reset,
    // so the expected numbers below stay correct regardless of what day the test runs on.
    val budget = AccountBudget(
      replenishDay = 1,
      dailyAllowances = listOf(DailyAllowance(RawMoney(0))),
      reserves = listOf(Reserve(RawMoney(500))),
    )
    val budgeted = account("account rub budget with limit", kind = AccountKind.BUDGET, budget = budget)
    session.coroDbOp { save(budgeted, accountRubMoney1) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.accounts.items.first { it.size == 2 } }
    val entity = repository.accounts[budgeted.id.uuid]!!

    withTimeout(5.seconds) { entity.content.first { it.dailyBalance != null } }
    assertThat(entity.content.value.dailyBalance).isEqualTo(RawMoney(-500))

    val today = Clock.System.now().toLocalDate()
    val tx = TransactionContent(
      Uuid.generate(),
      Instant.fromEpochSeconds(0),
      items = listOf(
        TransactionContentItem(budgeted.id, RawMoney(1000)),
        TransactionContentItem(budgeted.id, RawMoney(300), reservedUntil = today.plus(1, DateTimeUnit.DAY)),
        TransactionContentItem(accountRubMoney1.id, RawMoney(1300)),
      ),
    )
    session.coroDbOp { save(tx) }

    // rest = 1000 + 300 = 1300; blocked = 0 (allowance) + 500 (reserve) + 300 (reserved item) = 800
    withTimeout(5.seconds) { entity.content.first { it.dailyBalance == RawMoney(500) } }
  }

  @Test
  fun `daily balance is null for accounts without an active budget`() = runBlocking<Unit> {
    session.coroDbOp { save(accountRubMoney1) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.accounts.items.first { it.size == 1 } }

    assertThat(repository.accounts[accountRubMoney1.id.uuid]!!.content.value.dailyBalance).isNull()
  }

  @Test
  fun `currency rename updates the embedded currency snapshot in place`() = runBlocking<Unit> {
    session.coroDbOp { save(accountRubMoney1) }

    val repository = createRepository()
    withTimeout(5.seconds) { repository.accounts.items.first { it.size == 1 } }

    val entityBefore = repository.accounts[accountRubMoney1.id.uuid]
    assertThat(entityBefore).isNotNull
    assertThat(entityBefore!!.content.value.currency).isEqualTo(rub)

    val renamedRub = rub.copy(name = "Российский рубль")
    session.coroDbOp { save(renamedRub) }
    withTimeout(5.seconds) { entityBefore.content.first { it.currency == renamedRub } }

    assertThat(repository.accounts.items.value).hasSize(1)
    assertThat(repository.accounts[accountRubMoney1.id.uuid]).isSameAs(entityBefore)
  }
}
