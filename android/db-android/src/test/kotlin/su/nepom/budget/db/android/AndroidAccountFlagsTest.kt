package su.nepom.budget.db.android

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Test
import su.nepom.budget.model.AccountKind

class AndroidAccountFlagsTest : AndroidDbTestBase() {
  private val currency = currency("C1", "Валюта 1")

  @Test
  fun `exclude from coverage is saved`() {
    val account = account("Счёт 1", currency).copy(excludeFromCoverage = true)
    session.currencyDao.save(currency)
    session.accountDao.save(account)
    session.commit()

    assertThat(session.accountDao.getById(account.uuid)?.excludeFromCoverage).isTrue()
  }

  @Test
  fun `budget account can be excluded from coverage and has a priority`() {
    val account = account("Счёт 1", currency, AccountKind.BUDGET).copy(excludeFromCoverage = true, coveragePriority = 2)
    session.currencyDao.save(currency)
    session.accountDao.save(account)
    session.commit()

    val saved = session.accountDao.getById(account.uuid)
    assertThat(saved?.excludeFromCoverage).isTrue()
    assertThat(saved?.coveragePriority).isEqualTo(2)
  }

  @Test
  fun `coverage priority is not allowed for money accounts`() {
    val account = account("Счёт 1", currency).copy(coveragePriority = 1)
    session.currencyDao.save(currency)

    assertThatThrownBy { session.accountDao.save(account) }
      .hasMessageContaining("coveragePriority is only allowed for BUDGET accounts")
  }

  @Test
  fun `cover overspend is saved`() {
    val account = account("Счёт 1", currency, AccountKind.BUDGET).copy(coverOverspend = true)
    session.currencyDao.save(currency)
    session.accountDao.save(account)
    session.commit()

    assertThat(session.accountDao.getById(account.uuid)?.coverOverspend).isTrue()
  }
}
