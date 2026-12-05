package su.nepom.budget.utils

import kotlinx.datetime.LocalDate
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import su.nepom.budget.model.RawMoney

class InterestDistributionTest {
  private fun day(day: Int) = LocalDate(2026, 11, day)

  private fun money(vararg values: Long) = values.map { RawMoney(it) }

  @Test
  fun `late income gets a small weight`() {
    val old = balanceWeight(RawMoney(100), emptyList(), day(1), day(30))
    val late = balanceWeight(RawMoney.ZERO, listOf(DatedAmount(day(28), RawMoney(100))), day(1), day(30))

    assertThat(old).isEqualTo(3000)
    assertThat(late).isEqualTo(300)
  }

  @Test
  fun `negative days count as zero`() {
    val movements = listOf(
      DatedAmount(day(2), RawMoney(-30)),
      DatedAmount(day(3), RawMoney(50)),
      DatedAmount(day(3), RawMoney(5)),
    )

    // rests: 10, -20, 35
    assertThat(balanceWeight(RawMoney(10), movements, day(1), day(3))).isEqualTo(45)
  }

  @Test
  fun `movements outside of the period are ignored`() {
    val movements = listOf(DatedAmount(day(1), RawMoney(7)), DatedAmount(day(5), RawMoney(7)))

    assertThat(balanceWeight(RawMoney(10), movements, day(3), day(3))).isEqualTo(10)
  }

  @Test
  fun `sum of shares is equal to total`() {
    val result = distribute(RawMoney(100), listOf(1, 1, 1))

    assertThat(result.amounts).isEqualTo(money(34, 33, 33))
    assertThat(result.unallocated).isEqualTo(RawMoney.ZERO)
  }

  @Test
  fun `extra unit goes to the largest remainder`() {
    assertThat(distribute(RawMoney(10), listOf(1, 2)).amounts).isEqualTo(money(3, 7))
  }

  @Test
  fun `big values do not overflow`() {
    val big = Long.MAX_VALUE / 4

    assertThat(distribute(RawMoney(big), listOf(big, big)).amounts.sumOf { it.value }).isEqualTo(big)
  }

  @Test
  fun `fixed amounts are kept and others share the rest`() {
    val result = distribute(RawMoney(100), listOf(5, 1, 3), mapOf(0 to RawMoney(20)))

    assertThat(result.amounts).isEqualTo(money(20, 20, 60))
  }

  @Test
  fun `money stays unallocated when nobody can get it`() {
    val zeroWeights = distribute(RawMoney(100), listOf(0, 0))
    val allFixed = distribute(RawMoney(100), listOf(1), mapOf(0 to RawMoney(40)))

    assertThat(zeroWeights.amounts).isEqualTo(money(0, 0))
    assertThat(zeroWeights.unallocated).isEqualTo(RawMoney(100))
    assertThat(allFixed.unallocated).isEqualTo(RawMoney(60))
  }

  @Test
  fun `fixed amounts can not be greater than total`() {
    assertThatThrownBy { distribute(RawMoney(10), listOf(1), mapOf(0 to RawMoney(11))) }
      .isInstanceOf(IllegalArgumentException::class.java)
  }

  @Test
  fun `default start of the period`() {
    assertThat(defaultInterestPeriodStart(day(10), day(30))).isEqualTo(day(11))
    assertThat(defaultInterestPeriodStart(day(30), day(30))).isEqualTo(day(30))
    assertThat(defaultInterestPeriodStart(null, day(30))).isEqualTo(LocalDate(2026, 10, 31))
  }
}
