package su.nepom.budget.db.sqlite

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AccountContent
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.balanceWeights
import su.nepom.budget.utils.lastInterestDistributionDate
import su.nepom.budget.utils.restAtEndOf
import kotlin.time.Duration.Companion.hours

internal class InterestDataTest : AbstractDbTest() {
  private val currency = createCurrency("kzt", "tenge")
  private val money = createAccount("money", currency, AccountKind.MONEY)
  private val source = createAccount("interest", currency, AccountKind.BUDGET)
  private val first = createAccount("first", currency, AccountKind.BUDGET)
  private val second = createAccount("second", currency, AccountKind.BUDGET)
  private val zone = TimeZone.UTC

  private fun day(day: Int) = LocalDate(2026, 11, day)

  private fun save(day: Int, vararg items: Pair<AccountContent, Int>) {
    val date = day(day).atStartOfDayIn(zone) + 12.hours
    session.transactionDao.save(createTransaction(*items).copy(date = date))
  }

  @BeforeEach
  fun createAccounts() {
    session.save(currency, money, source, first, second)
    session.commit()
  }

  @Test
  fun `weights use the rest before the period and movements inside it`() {
    save(1, money to 100, first to 100)
    save(9, money to 30, second to 30)
    save(11, money to 500, second to 500)
    session.commit()

    val weights = session.transactionDao.balanceWeights(setOf(first.id, second.id), day(8), day(10), zone)

    assertThat(weights).containsEntry(first.id, 300L).containsEntry(second.id, 60L)
    assertThat(session.transactionDao.restAtEndOf(second.id, day(10), zone)).isEqualTo(RawMoney(30))
  }

  @Test
  fun `last distribution is a transfer from the source to a target`() {
    val targets = setOf(first.id, second.id)
    save(1, money to 100, source to 100)
    assertThat(session.transactionDao.lastInterestDistributionDate(source.id, targets, zone)).isNull()

    save(3, source to -40, first to 40)
    // money is spent right from the source, it is not a distribution
    save(5, money to -10, source to -10)
    session.commit()

    assertThat(session.transactionDao.lastInterestDistributionDate(source.id, targets, zone)).isEqualTo(day(3))
  }
}
