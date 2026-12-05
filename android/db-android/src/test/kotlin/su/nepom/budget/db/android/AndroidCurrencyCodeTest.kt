package su.nepom.budget.db.android

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Test
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Uuid

class AndroidCurrencyCodeTest : AndroidDbTestBase() {

  @Test
  fun `second currency with the same code is rejected and the first one stays`() {
    val first = currency("RUB", "rubles")
    session.currencyDao.save(first)
    session.commit()

    assertThatThrownBy { session.currencyDao.save(first.copy(id = CurrencyId(Uuid.generate()))) }
      .hasStackTraceContaining("UNIQUE")
    session.rollback()

    assertThat(session.currencyDao.getAll()).containsExactly(first)
  }

  @Test
  fun `currency can be updated`() {
    val first = currency("RUB", "rubles")
    session.currencyDao.save(first)
    session.currencyDao.save(first.copy(name = "other"))
    session.commit()

    assertThat(session.currencyDao.getAll()).containsExactly(first.copy(name = "other"))
  }
}
