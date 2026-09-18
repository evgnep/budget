package su.nepom.budget.db.android

import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import su.nepom.budget.db.dao.TransactionDao
import su.nepom.budget.db.dao.TransactionDao.Filter
import su.nepom.budget.db.dao.TransactionDao.Query
import su.nepom.budget.event.AccountContent
import su.nepom.budget.model.AccountKind
import kotlin.time.Duration.Companion.seconds

class AndroidTransactionFilterTest : AndroidDbTestBase() {
    private val rub = currency("rub", "rubles")
    private val money = account("money", rub, AccountKind.MONEY)
    private val budget = account("budget", rub, AccountKind.BUDGET)
    private val budget2 = account("budget2", rub, AccountKind.BUDGET)

    private val dao get() = session.transactionDao

    @Before
    fun setUp() {
        session.save(rub, money, budget, budget2)

        fun save(description: String, secondsDiff: Int, deleted: Boolean, flag: Boolean, vararg accs: AccountContent) {
            session.save(
                transaction(
                    *accs.map { it to 10 }.toTypedArray(),
                    description = "$description ${secondsDiff}s",
                    secondsDiff = secondsDiff,
                    deleted = deleted,
                    flag = flag,
                )
            )
        }

        save("some", 10, false, false, money, budget2)
        save("some", 11, false, false, money, budget)
        save("other some", 12, false, false, money, budget2)
        save("deleted", 13, true, false, money, budget2)
        save("flagged", 14, false, true, money, budget2)
        session.commit()
    }

    private fun check(query: Query, expectedCount: Int, vararg expectedSeconds: Int) {
        val actual = dao.getByQuery(query).map { (it.transaction.date - TIME_MOMENT).inWholeSeconds.toInt() }
        assertThat(actual).containsExactly(*expectedSeconds.toTypedArray())
        assertThat(dao.countByFilter(query.filter)).isEqualTo(expectedCount)
    }

    @Test fun default() = check(Query(), 4, 14, 12, 11, 10)

    @Test fun fromTo() =
        check(Query(Filter(from = TIME_MOMENT + 11.seconds, to = TIME_MOMENT + 13.seconds)), 2, 12, 11)

    @Test fun byAccount() = check(Query(Filter(accounts = setOf(budget.id))), 1, 11)

    @Test fun byAccounts() =
        check(Query(Filter(accounts = setOf(money.id, budget.id))), 4, 14, 12, 11, 10)

    @Test fun withDeleted() = check(Query(Filter(deleted = null)), 5, 14, 13, 12, 11, 10)

    @Test fun deletedOnly() = check(Query(Filter(deleted = true)), 1, 13)

    @Test fun flagged() = check(Query(Filter(flag = true)), 1, 14)

    @Test fun sortAsc() = check(Query(sortBy = TransactionDao.Sort(asc = true)), 4, 10, 11, 12, 14)

    @Test fun page1() = check(Query(limit = 2), 4, 14, 12)

    @Test fun page2() = check(Query(offset = 2, limit = 1), 4, 11)
}
