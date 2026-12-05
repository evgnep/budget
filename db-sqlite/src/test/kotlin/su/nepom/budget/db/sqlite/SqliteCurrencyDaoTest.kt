package su.nepom.budget.db.sqlite

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.data.Index
import org.junit.jupiter.api.Test
import su.nepom.budget.Global
import su.nepom.budget.event.AiOrigin
import su.nepom.budget.event.EventType
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.no
import java.util.function.Consumer

internal class SqliteCurrencyDaoTest : AbstractDbTest() {
    private val dao by lazy { session.currencyDao }

    @Test
    fun createNew() {
        val currency = createCurrency("rub", "rubles")
        dao.save(currency)
        session.commit()
        // then
        assertThat(dao.getAll()).containsExactlyInAnyOrder(currency)
        assertThat(dao.count()).isEqualTo(1)
        assertThat(eventDao.getLastEventCoords()).containsExactlyInAnyOrderEntriesOf(mapOf(Global.currentPlace to 1))
        assertThat(eventDao.getEventsForSourceFrom(Global.currentPlace, 1))
            .singleElement()
            .satisfies(Consumer {
                assertThat(it.coords).isEqualTo(Global.currentPlace no 1)
                assertThat(it.creator).isEqualTo(Global.currentUser)
                assertThat(it.type).isEqualTo(EventType.NEW)
                assertThat(it.basedOn).isEmpty()
                assertThat(it.content).isEqualTo(currency)
            })
        assertThat(eventDao.getLastEventForObject(currency.uuid, ObjectKind.CURRENCY))
            .satisfies(Consumer {
                requireNotNull(it)
                assertThat(it.coords).isEqualTo(Global.currentPlace no 1)
            })
        assertThat(receivedEvents).singleElement()
            .satisfies(Consumer {
                assertThat(it.coords).isEqualTo(Global.currentPlace no 0)
                assertThat(it.creator).isEqualTo(Global.currentUser)
                assertThat(it.type).isEqualTo(EventType.NEW)
                assertThat(it.content).isEqualTo(currency)
            })
    }

    @Test
    fun `code of currency is unique`() {
        val currency = createCurrency("rub", "rubles")
        dao.save(currency)
        session.commit()
        // when
        val other = currency.copy(id = CurrencyId(Uuid.generate()), name = "other")
        assertThatThrownBy { dao.save(other) }.hasStackTraceContaining("UNIQUE constraint failed")
        session.rollback()
        // then
        assertThat(dao.getAll()).containsExactly(currency)
        assertThat(eventDao.getLastEventCoords()).containsExactlyInAnyOrderEntriesOf(mapOf(Global.currentPlace to 1))
    }

    @Test
    fun `failed save in autocommit session leaves no event`() {
        val currency = createCurrency("rub", "rubles")
        db.createSession("autocommit", autoCommit = true).use {
            it.currencyDao.save(currency)
            assertThatThrownBy { it.currencyDao.save(currency.copy(id = CurrencyId(Uuid.generate()))) }
                .hasStackTraceContaining("UNIQUE constraint failed")
            it.currencyDao.save(createCurrency("kzt", "tenge"))
        }
        // then
        assertThat(dao.getAll()).hasSize(2)
        assertThat(eventDao.getLastEventCoords()).containsExactlyInAnyOrderEntriesOf(mapOf(Global.currentPlace to 2))
    }

    @Test
    fun `event keeps the origin of a change made by an agent`() {
        val currency = createCurrency("rub", "rubles")
        val ai = AiOrigin("new currency", "agent 1.0")
        dao.save(currency, ai)
        dao.save(currency.copy(name = "other"))
        session.commit()
        // then
        assertThat(eventDao.getEventsForSourceFrom(Global.currentPlace, 1).map { it.ai }).containsExactly(ai, null)
    }

    @Test
    fun update() {
        val currency1 = createCurrency("rub", "rubles")
        val currency2 = currency1.copy(name = "other")
        // when
        dao.save(currency1)
        session.commit()
        //--
        dao.save(currency2)
        assertThat(eventDao.getLastEventCoords()).containsExactlyInAnyOrderEntriesOf(mapOf(Global.currentPlace to 1))
        session.commit()
        // then
        assertThat(dao.getAll()).containsExactlyInAnyOrder(currency2)
        assertThat(eventDao.getLastEventCoords()).containsExactlyInAnyOrderEntriesOf(mapOf(Global.currentPlace to 2))
        assertThat(eventDao.getEventsForSourceFrom(Global.currentPlace, 1))
            .satisfies({
                assertThat(it.coords).isEqualTo(Global.currentPlace no 1)
                assertThat(it.creator).isEqualTo(Global.currentUser)
                assertThat(it.type).isEqualTo(EventType.NEW)
                assertThat(it.basedOn).isEmpty()
                assertThat(it.content).isEqualTo(currency1)
            }, Index.atIndex(0))
            .satisfies({
                assertThat(it.coords).isEqualTo(Global.currentPlace no 2)
                assertThat(it.creator).isEqualTo(Global.currentUser)
                assertThat(it.type).isEqualTo(EventType.UPDATE)
                assertThat(it.basedOn).isEmpty()
                assertThat(it.content).isEqualTo(currency2)
            }, Index.atIndex(1))
        assertThat(eventDao.getLastEventForObject(currency1.uuid, ObjectKind.CURRENCY))
            .satisfies(Consumer {
                requireNotNull(it)
                assertThat(it.coords).isEqualTo(Global.currentPlace no 2)
            })
        assertThat(receivedEvents)
            .hasSize(2)
            .satisfies(Consumer {
                assertThat(it.coords).isEqualTo(Global.currentPlace no 0)
                assertThat(it.creator).isEqualTo(Global.currentUser)
                assertThat(it.type).isEqualTo(EventType.UPDATE)
                assertThat(it.content).isEqualTo(currency2)
            }, Index.atIndex(1))
    }
}