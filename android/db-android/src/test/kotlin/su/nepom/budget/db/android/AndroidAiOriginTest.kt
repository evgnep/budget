package su.nepom.budget.db.android

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import su.nepom.budget.Global
import su.nepom.budget.event.AiOrigin

class AndroidAiOriginTest : AndroidDbTestBase() {

  @Test
  fun `event keeps the origin of a change made by an agent`() {
    val currency = currency("RUB", "rubles")
    val ai = AiOrigin("new currency", "agent 1.0")

    session.currencyDao.save(currency, ai)
    session.currencyDao.save(currency.copy(name = "other"))
    session.commit()

    assertThat(session.eventDao.getEventsForSourceFrom(Global.currentPlace, 1).map { it.ai })
      .containsExactly(ai, null)
  }
}
