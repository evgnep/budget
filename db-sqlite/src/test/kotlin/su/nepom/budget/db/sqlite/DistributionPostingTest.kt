package su.nepom.budget.db.sqlite

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.DistributionContent
import su.nepom.budget.event.FixedRule
import su.nepom.budget.event.Row
import su.nepom.budget.event.Section
import su.nepom.budget.event.Transfer
import su.nepom.budget.event.distributionDao
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.DistributionPostingException
import su.nepom.budget.utils.applyDistributionPosting
import su.nepom.budget.utils.deleteDistribution
import su.nepom.budget.utils.distributionDescription
import su.nepom.budget.utils.distributionTransactions
import su.nepom.budget.utils.loadDistributionData
import su.nepom.budget.utils.planDistributionPosting

internal class DistributionPostingTest : AbstractDbTest() {
  private val rub = createCurrency("rub", "rubles")
  private val kzt = createCurrency("kzt", "tenge")
  private val zone = TimeZone.UTC
  private val date = LocalDate(2026, 12, 6)

  private val sourceRub = createAccount("Source", rub, AccountKind.BUDGET)
  private val sourceKzt = createAccount("Source", kzt, AccountKind.BUDGET)
  private val lenaRub = createAccount("Lena", rub, AccountKind.BUDGET).copy(budget = AccountBudget(replenishDay = 5))
  private val lenaKzt = createAccount("Lena", kzt, AccountKind.BUDGET)
  private val homeRub = createAccount("Home", rub, AccountKind.BUDGET)
  private val exchangeRub = createAccount("Exchange rub", rub, AccountKind.BUDGET).copy(pairCurrency = kzt.id)
  private val exchangeKzt = createAccount("Exchange kzt", kzt, AccountKind.BUDGET).copy(pairCurrency = rub.id)

  private val rubId = rub.id.uuid
  private val kztId = kzt.id.uuid

  private fun money(vararg amounts: Pair<Uuid, Long>) = amounts.associate { it.first to RawMoney(it.second) }

  private fun document(
    rows: List<Row>,
    transfers: List<Transfer> = emptyList(),
    day: LocalDate = date,
  ) = DistributionContent(
    id = Uuid("doc"),
    date = day,
    title = "12-26",
    baseCurrency = rub.id,
    sourceArticle = "Source",
    sections = listOf(Section("S", "Main", rows = rows)),
    transfers = transfers,
  )

  private fun row(article: String, vararg amounts: Pair<Uuid, Long>) =
    Row(article, FixedRule(money(*amounts)), result = money(*amounts))

  private fun post(new: DistributionContent, old: DistributionContent?) {
    val data = session.loadDistributionData(new.date, old?.transactions.orEmpty().toSet(), zone)
    val plan = session.planDistributionPosting(new, old, data, timeZone = zone)
    session.applyDistributionPosting(plan)
    lastPlan = plan
  }

  private lateinit var lastPlan: su.nepom.budget.utils.DistributionPostingPlan

  private fun saved(): DistributionContent = session.distributionDao.getById(Uuid("doc"))!!

  private fun rest(account: su.nepom.budget.event.AccountContent) =
    session.transactionDao.accountRest(setOf(account.id))[account.id] ?: RawMoney.ZERO

  @BeforeEach
  fun createAccounts() {
    session.save(rub, kzt, sourceRub, sourceKzt, lenaRub, lenaKzt, homeRub, exchangeRub, exchangeKzt)
    session.commit()
  }

  @Test
  fun `one transaction per currency moves money from the source to articles`() {
    val doc = document(
      listOf(
        row("Lena", rubId to 1500, kztId to 700),
        row("Home", rubId to 500),
      )
    )

    post(doc, null)

    assertThat(rest(sourceRub)).isEqualTo(RawMoney(-2000))
    assertThat(rest(sourceKzt)).isEqualTo(RawMoney(-700))
    assertThat(rest(lenaRub)).isEqualTo(RawMoney(1500))
    assertThat(rest(homeRub)).isEqualTo(RawMoney(500))
    val transactions = session.distributionTransactions(saved())
    assertThat(transactions).hasSize(2)
    assertThat(transactions.map { it.description }.toSet()).containsExactly(distributionDescription(doc))
    assertThat(lastPlan.created).isEqualTo(2)
    // Lena has the replenish day 5, the next one after 6 December is 5 January
    val lenaItem = transactions.flatMap { it.items }.single { it.account == lenaRub.id }
    assertThat(lenaItem.reservedUntil).isEqualTo(LocalDate(2027, 1, 5))
    assertThat(transactions.flatMap { it.items }.single { it.account == homeRub.id }.reservedUntil).isNull()
  }

  @Test
  fun `transfer is a currency transfer through exchange accounts`() {
    val doc = document(emptyList(), listOf(Transfer("Source", rubId, RawMoney(1000), kztId, RawMoney(5900))))

    post(doc, null)

    assertThat(rest(sourceRub)).isEqualTo(RawMoney(-1000))
    assertThat(rest(exchangeRub)).isEqualTo(RawMoney(1000))
    assertThat(rest(sourceKzt)).isEqualTo(RawMoney(5900))
    assertThat(rest(exchangeKzt)).isEqualTo(RawMoney(-5900))
    assertThat(session.distributionTransactions(saved())).hasSize(1)
  }

  @Test
  fun `transfer without exchange accounts is an error`() {
    session.accountDao.save(exchangeRub.copy(pairCurrency = null))
    session.commit()
    val doc = document(emptyList(), listOf(Transfer("Source", rubId, RawMoney(1000), kztId, RawMoney(5900))))
    val data = session.loadDistributionData(date, timeZone = zone)

    assertThatThrownBy { session.planDistributionPosting(doc, null, data, timeZone = zone) }
      .isInstanceOf(DistributionPostingException::class.java)
  }

  @Test
  fun `changed document updates its transactions without creating new ones`() {
    val first = document(listOf(row("Lena", rubId to 1500, kztId to 700)))
    post(first, null)
    val ids = saved().transactions

    val second = saved().copy(sections = listOf(Section("S", "Main", rows = listOf(row("Lena", rubId to 1000)))))
    post(second, saved())

    assertThat(rest(lenaRub)).isEqualTo(RawMoney(1000))
    assertThat(rest(lenaKzt)).isEqualTo(RawMoney.ZERO)
    assertThat(rest(sourceKzt)).isEqualTo(RawMoney.ZERO)
    assertThat(lastPlan.created).isEqualTo(0)
    assertThat(lastPlan.changed).isEqualTo(2)
    assertThat(lastPlan.editedByHand).isEmpty()
    assertThat(saved().transactions).containsExactly(ids[0])
    assertThat(session.distributionTransactions(saved())).hasSize(1)
  }

  @Test
  fun `unchanged document changes nothing`() {
    val doc = document(listOf(row("Lena", rubId to 1500)))
    post(doc, null)

    post(saved(), saved())

    assertThat(lastPlan.isEmpty).isTrue()
  }

  @Test
  fun `changes made by hand are reported and lost`() {
    post(document(listOf(row("Lena", rubId to 1500))), null)
    val id = saved().transactions.single()
    val edited = session.transactionDao.getById(id)!!
    session.transactionDao.save(edited.copy(items = listOf(
      edited.items[0].copy(money = RawMoney(-1400)), edited.items[1].copy(money = RawMoney(1400)),
    )))
    session.commit()

    val second = saved().copy(sections = listOf(Section("S", "Main", rows = listOf(row("Lena", rubId to 1000)))))
    post(second, saved())

    assertThat(lastPlan.editedByHand.map { it.id }).containsExactly(id)
    assertThat(rest(lenaRub)).isEqualTo(RawMoney(1000))
  }

  @Test
  fun `transaction deleted by hand is created again`() {
    post(document(listOf(row("Lena", rubId to 1500))), null)
    val id = saved().transactions.single()
    session.transactionDao.save(session.transactionDao.getById(id)!!.copy(deleted = true))
    session.commit()
    assertThat(rest(lenaRub)).isEqualTo(RawMoney.ZERO)

    post(saved(), saved())

    assertThat(rest(lenaRub)).isEqualTo(RawMoney(1500))
    assertThat(saved().transactions).containsExactly(id)
    assertThat(lastPlan.editedByHand).isEmpty()
  }

  @Test
  fun `deleting the document can delete its transactions`() {
    post(document(listOf(row("Lena", rubId to 1500))), null)

    session.deleteDistribution(saved(), withTransactions = true)

    assertThat(rest(lenaRub)).isEqualTo(RawMoney.ZERO)
    assertThat(session.distributionDao.getById(Uuid("doc"))!!.isHidden).isTrue()
  }

  @Test
  fun `deleting the document can keep its transactions`() {
    post(document(listOf(row("Lena", rubId to 1500))), null)

    session.deleteDistribution(saved(), withTransactions = false)

    assertThat(rest(lenaRub)).isEqualTo(RawMoney(1500))
  }
}
