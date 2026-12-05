package su.nepom.budget.events.synchronizer

import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.CleanupMode
import org.junit.jupiter.api.io.TempDir
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.sqlite.createSqliteDatabase
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.events.EventStoreReader
import su.nepom.budget.events.EventStoreWriter
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Place
import java.nio.file.Path

class CurrencyCodeSyncTest {
    // sqlite files can be still locked on Windows when JUnit removes the folder
    @TempDir(cleanup = CleanupMode.ON_SUCCESS)
    lateinit var folder: Path

    private val places = mutableListOf<TestPlace>()

    @AfterEach
    fun close() = places.forEach { it.db.close() }

    @Test
    fun `the same code on two places is solved by renaming on one of them`() {
        val a = TestPlace("a")
        val b = TestPlace("b")
        val ofA = currency("euro of a")
        val ofB = currency("euro of b")
        a.save(ofA)
        a.publish()
        b.save(ofB)
        b.publish()

        assertThat(a.synchronize().error).contains("EUR", "euro of a")
        assertThat(b.synchronize().error).contains("EUR", "euro of b")

        // the failed synchronization keeps the database as it was, so the currency can be changed
        val renamed = ofA.copy(officialCode = "EUR_OLD")
        a.save(renamed)
        assertThat(a.synchronize().error).isNull()
        assertThat(a.currencies()).containsExactlyInAnyOrder(renamed, ofB)

        // the new code is not published yet
        assertThat(b.synchronize().error).isNotNull()

        a.publish()
        assertThat(b.synchronize().error).isNull()
        assertThat(b.currencies()).containsExactlyInAnyOrder(renamed, ofB)
    }

    private fun currency(name: String) = CurrencyContent(CurrencyId(CurrencyCode("EUR")), name, 2, "EUR")

    private inner class TestPlace(code: String) {
        private val place = Place(code)
        private val store = folder.resolve("store")
        val db: Db = run {
            activate()
            createSqliteDatabase(folder.resolve("$code.sqlite"))
        }
        private var published = 0

        init {
            places.add(this)
        }

        private fun activate() {
            Global.setCurrentUser("user")
            Global.setCurrentPlace(place)
        }

        private fun <T> withSession(block: (Session) -> T): T {
            activate()
            return db.createSession("test", autoCommit = true).use(block)
        }

        fun save(currency: CurrencyContent) = withSession { it.currencyDao.save(currency) }

        fun currencies() = withSession { it.currencyDao.getAll() }

        fun publish() {
            val events = withSession { it.eventDao.getEventsForSourceFrom(place, published + 1) }
            EventStoreWriter(store, place).writeEvents(events)
            published = events.last().coords.no
        }

        fun synchronize(): EventSynchronizeResult {
            activate()
            return EventSynchronizer(EventStoreReader(store, place), db, mockk<ConflictResolver>()).synchronize()
        }
    }
}
