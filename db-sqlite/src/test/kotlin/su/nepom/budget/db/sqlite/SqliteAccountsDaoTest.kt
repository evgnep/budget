package su.nepom.budget.db.sqlite

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlinx.datetime.LocalDate
import su.nepom.budget.Global
import su.nepom.budget.db.dao.AccountDao
import kotlinx.datetime.DayOfWeek
import su.nepom.budget.event.AccountBudget
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.DailyAllowance
import su.nepom.budget.event.EventType
import su.nepom.budget.event.Reserve
import su.nepom.budget.event.RevisionPeriod
import su.nepom.budget.event.RevisionSchedule
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.no
import java.util.function.Consumer

internal class SqliteAccountsDaoTest : AbstractDbTest() {
    private lateinit var currency1: CurrencyContent

    private var eventNo = 0

    @BeforeEach
    fun createCurrency() {
        currency1 = createCurrency("rub", "rubles")
        session.currencyDao.save(currency1)
        session.commit()
        eventNo = session.eventDao.getLastEventCoords()[Global.currentPlace]!!
    }

    @Test
    fun createNew() {
        val account = createAccount("account", currency1)
        session.accountDao.save(account)
        session.commit()
        // then
        assertThat(session.accountDao.getAll())
            .singleElement()
            .usingRecursiveComparison()
            .ignoringFields("id.readable", "currency.readable")
            .isEqualTo(account)
        assertThat(session.accountDao.count()).isEqualTo(1)
        assertThat(eventDao.getLastEventCoords()).containsExactlyInAnyOrderEntriesOf(mapOf(Global.currentPlace to eventNo + 1))
        assertThat(eventDao.getEventsForSourceFrom(Global.currentPlace, eventNo + 1))
            .singleElement()
            .satisfies(Consumer {
                assertThat(it.coords).isEqualTo(Global.currentPlace no eventNo + 1)
                assertThat(it.creator).isEqualTo(Global.currentUser)
                assertThat(it.type).isEqualTo(EventType.NEW)
                assertThat(it.basedOn).isEmpty()
                assertThat(it.content).isEqualTo(account)
            })
        assertThat(eventDao.getLastEventForObject(account.uuid, ObjectKind.ACCOUNT))
            .satisfies(Consumer {
                requireNotNull(it)
                assertThat(it.coords).isEqualTo(Global.currentPlace no eventNo + 1)
            })
    }

    @Test
    fun `interest role is saved`() {
        val account = createAccount("account", currency1)
            .copy(kind = AccountKind.BUDGET, interestRole = InterestRole.TARGET)
        session.accountDao.save(account)
        session.commit()
        // then
        assertThat(session.accountDao.getById(account.uuid)?.interestRole).isEqualTo(InterestRole.TARGET)
    }

    @Test
    fun `interest role is not allowed for money accounts`() {
        val account = createAccount("account", currency1)
            .copy(kind = AccountKind.MONEY, interestRole = InterestRole.SOURCE)
        assertThatThrownBy { session.accountDao.save(account) }
            .hasMessageContaining("interestRole is only allowed for BUDGET accounts")
    }

    @Test
    fun `cover overspend is saved`() {
        val account = createAccount("account", currency1).copy(kind = AccountKind.BUDGET, coverOverspend = true)
        session.accountDao.save(account)
        session.commit()
        // then
        assertThat(session.accountDao.getById(account.uuid)?.coverOverspend).isTrue()
    }

    @Test
    fun `cover overspend is not allowed for money accounts`() {
        val account = createAccount("account", currency1).copy(kind = AccountKind.MONEY, coverOverspend = true)
        assertThatThrownBy { session.accountDao.save(account) }
            .hasMessageContaining("coverOverspend is only allowed for BUDGET accounts")
    }

    @Test
    fun `exclude from coverage is saved`() {
        val account = createAccount("account", currency1).copy(kind = AccountKind.MONEY, excludeFromCoverage = true)
        session.accountDao.save(account)
        session.commit()
        // then
        assertThat(session.accountDao.getById(account.uuid)?.excludeFromCoverage).isTrue()
    }

    @Test
    fun `budget account can be excluded from coverage and has a priority`() {
        val account = createAccount("account", currency1)
            .copy(kind = AccountKind.BUDGET, excludeFromCoverage = true, coveragePriority = 2)
        session.accountDao.save(account)
        session.commit()
        // then
        val saved = session.accountDao.getById(account.uuid)
        assertThat(saved?.excludeFromCoverage).isTrue()
        assertThat(saved?.coveragePriority).isEqualTo(2)
    }

    @Test
    fun `coverage priority is not allowed for money accounts`() {
        val account = createAccount("account", currency1).copy(kind = AccountKind.MONEY, coveragePriority = 1)
        assertThatThrownBy { session.accountDao.save(account) }
            .hasMessageContaining("coveragePriority is only allowed for BUDGET accounts")
    }

    @Test
    fun `coverage priority can't be negative`() {
        val account = createAccount("account", currency1).copy(kind = AccountKind.BUDGET, coveragePriority = -1)
        assertThatThrownBy { session.accountDao.save(account) }
            .hasMessageContaining("coveragePriority must not be negative")
    }

    @Test
    fun getAllTags() {
        session.accountDao.save(createAccount("account1", currency1).copy(tags = setOf("food", "home")))
        session.accountDao.save(createAccount("account2", currency1).copy(tags = setOf("home", "car")))
        session.commit()
        // then
        assertThat(session.accountDao.getAllTags()).containsExactlyInAnyOrder("food", "home", "car")
    }

    @Test
    fun update() {
        val account1 = createAccount("account", currency1)
        val account2 = account1.copy(name = "other", description = "other desc", tags = setOf("<>"))
        // when
        session.accountDao.save(account1)
        session.commit()
        //--
        session.accountDao.save(account2)
        session.commit()
        // then
        assertThat(session.accountDao.getAll())
            .singleElement()
            .usingRecursiveComparison()
            .ignoringFields("id.readable", "currency.readable")
            .isEqualTo(account2)
        assertThat(eventDao.getLastEventCoords()).containsExactlyInAnyOrderEntriesOf(mapOf(Global.currentPlace to eventNo + 2))
    }

    @Test
    fun `budget is stored and read back`() {
        val account = createAccount("budget account", currency1, AccountKind.BUDGET).copy(
            budget = AccountBudget(
                replenishDay = 10,
                dailyAllowances = listOf(DailyAllowance(RawMoney(700), to = LocalDate(2026, 9, 5))),
                reserves = listOf(Reserve(RawMoney(5000), from = LocalDate(2026, 8, 1), to = LocalDate(2026, 8, 31))),
            )
        )
        session.accountDao.save(account)
        session.commit()
        // then
        assertThat(session.accountDao.getAll())
            .singleElement()
            .usingRecursiveComparison()
            .ignoringFields("id.readable", "currency.readable")
            .isEqualTo(account)
    }

    @Test
    fun `revisionSchedule, owner and aiDescription are stored and read back`() {
        val account = createAccount("money account", currency1).copy(
            revisionSchedule = RevisionSchedule(period = RevisionPeriod.WEEK, dayOfWeek = DayOfWeek.FRIDAY),
            owner = "spouse",
            aiDescription = "two bank cards\nin one account",
        )
        session.accountDao.save(account)
        session.commit()
        // then
        assertThat(session.accountDao.getAll())
            .singleElement()
            .usingRecursiveComparison()
            .ignoringFields("id.readable", "currency.readable")
            .isEqualTo(account)
    }

    @Test
    fun `getCurrencyExchangeAccounts finds a configured pair`() {
        val currency2 = createCurrency("kzt", "tenge")
        session.currencyDao.save(currency2)
        val one = createAccount("rub for kzt", currency1, AccountKind.BUDGET).copy(pairCurrency = currency2.id)
        val two = createAccount("kzt for rub", currency2, AccountKind.BUDGET).copy(pairCurrency = currency1.id)
        session.accountDao.save(one)
        session.accountDao.save(two)
        session.commit()
        // then
        assertThat(session.accountDao.getCurrencyExchangeAccounts(currency1.id, currency2.id))
            .isEqualTo(AccountDao.CurrencyExchangeAccount.Success(one, two))
        // order of the arguments does not matter
        assertThat(session.accountDao.getCurrencyExchangeAccounts(currency2.id, currency1.id))
            .isEqualTo(AccountDao.CurrencyExchangeAccount.Success(two, one))
    }

    @Test
    fun `getCurrencyExchangeAccounts returns NotFound for an unrelated currency`() {
        val currency2 = createCurrency("kzt", "tenge")
        val currency3 = createCurrency("usd", "dollars")
        session.currencyDao.save(currency2)
        session.currencyDao.save(currency3)
        session.commit()
        // then
        assertThat(session.accountDao.getCurrencyExchangeAccounts(currency1.id, currency3.id))
            .isEqualTo(AccountDao.CurrencyExchangeAccount.NotFound)
    }

    @Test
    fun `getCurrencyExchangeAccounts returns NO_PAIR when only one side is configured`() {
        val currency2 = createCurrency("kzt", "tenge")
        session.currencyDao.save(currency2)
        val one = createAccount("rub for kzt", currency1, AccountKind.BUDGET).copy(pairCurrency = currency2.id)
        session.accountDao.save(one)
        session.commit()
        // then
        assertThat(session.accountDao.getCurrencyExchangeAccounts(currency1.id, currency2.id))
            .isEqualTo(AccountDao.CurrencyExchangeAccount.Failure.NO_PAIR)
    }

    @Test
    fun `getCurrencyExchangeAccounts returns TOO_MANY_PAIRS when a currency has several candidates`() {
        val currency2 = createCurrency("kzt", "tenge")
        session.currencyDao.save(currency2)
        val one1 = createAccount("rub for kzt 1", currency1, AccountKind.BUDGET).copy(pairCurrency = currency2.id)
        val one2 = createAccount("rub for kzt 2", currency1, AccountKind.BUDGET).copy(pairCurrency = currency2.id)
        val two = createAccount("kzt for rub", currency2, AccountKind.BUDGET).copy(pairCurrency = currency1.id)
        session.accountDao.save(one1)
        session.accountDao.save(one2)
        session.accountDao.save(two)
        session.commit()
        // then
        assertThat(session.accountDao.getCurrencyExchangeAccounts(currency1.id, currency2.id))
            .isEqualTo(AccountDao.CurrencyExchangeAccount.Failure.TOO_MANY_PAIRS)
    }

    @Test
    fun `save rejects pairCurrency on a non-BUDGET account`() {
        val currency2 = createCurrency("kzt", "tenge")
        session.currencyDao.save(currency2)
        val account = createAccount("money", currency1).copy(pairCurrency = currency2.id)
        assertThatThrownBy { session.accountDao.save(account) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `save rejects pairCurrency equal to the account's own currency`() {
        val account = createAccount("budget", currency1, AccountKind.BUDGET).copy(pairCurrency = currency1.id)
        assertThatThrownBy { session.accountDao.save(account) }.isInstanceOf(IllegalArgumentException::class.java)
    }
}