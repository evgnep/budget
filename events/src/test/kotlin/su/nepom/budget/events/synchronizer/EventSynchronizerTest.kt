package su.nepom.budget.events.synchronizer

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.verify
import kotlinx.datetime.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.CurrencyDao
import su.nepom.budget.db.dao.EventDao
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.Event
import su.nepom.budget.event.EventType
import su.nepom.budget.events.EventStoreReader
import su.nepom.budget.events.EventsSequence
import su.nepom.budget.model.CurrencyCode
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.EventCoords
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place
import su.nepom.budget.model.Uuid
import su.nepom.budget.model.no

private val PLACE_A = Place("a")
private val PLACE_B = Place("b")
private val PLACE_OUR = Place("our")
private const val CURRENT_USER = "petya"

class EventSynchronizerTest {
    private val events = mutableListOf<ActualEvent>()
    private val sequence = mockk<EventsSequence>(relaxed = true) {
        every { iterator() } answers { events.iterator() }
    }
    private val eventReader = mockk<EventStoreReader> {
        every { createEventsSequence(any()) } returns sequence
        every { ourPlace } returns PLACE_OUR
    }
    private val readerWithOurPlace = mockk<EventStoreReader> {
        every { createEventsSequence(any()) } returns sequence
        every { ourPlace } returns Place.NULL
    }
    private val currencyDao = mockk<CurrencyDao>(relaxed = true) {
        every { save(any()) } answers { arg(0) }
    }
    private val eventDao = mockk<EventDao>(relaxed = true) {
        every { getLastEventForObject(any(), any()) } returns null
    }
    private val session = mockk<Session>(relaxed = true) {
        every { dao(any()) } answers { callOriginal() }
        every { save(any()) } answers { callOriginal() }
        coEvery { coroUse<Any>(any()) } answers { callOriginal() }
        coEvery { coroDbOp<Any>(any()) } coAnswers {
            arg<suspend Session.() -> Any>(0).invoke(this@mockk)
        }
        every { currencyDao } returns this@EventSynchronizerTest.currencyDao
        every { eventDao } returns this@EventSynchronizerTest.eventDao
    }
    private val db = mockk<Db> {
        every { createSession(any(), blockingMode = true, createEvents = false) } returns session
        every { localEventsLocked } returns false
        every { localEventsLocked = any() } just Runs
    }
    private val conflictResolver = mockk<ConflictResolver>()
    private val underTest = EventSynchronizer(eventReader, db, conflictResolver)

    @BeforeEach
    fun beforeEach() {
        Global.setCurrentPlace(PLACE_OUR)
        Global.setCurrentUser(CURRENT_USER)
    }

    @Test
    fun `no new events`() {
        every { eventDao.getLastEventCoords() } returns mapOf(PLACE_A to 42, PLACE_B to 27)
        every { eventReader.getMaxEventsNo() } returns mapOf(PLACE_A to 42, PLACE_B to 27, PLACE_OUR to 10)
        // when
        val result = underTest.synchronize()
        // then
        assertThat(result.imported).isZero()
        assertThat(result.readingErrors).isEmpty()
        assertThat(result.error).isNull()
        verify { db.createSession(any(), blockingMode = true, createEvents = false) }
    }

    @Test
    fun `some new events, no conflicts, new object`() {
        every { eventDao.getLastEventCoords() } returns mapOf()
        every { eventReader.getMaxEventsNo() } returns mapOf(PLACE_A to 2, PLACE_B to 1)
        val ev1 = addEvent(PLACE_A no 1, "rubles", "rub")
        val ev2 = addEvent(PLACE_A no 2, "dollars", "usd")
        val ev3 = addEvent(PLACE_B no 1, ev1.uuid, "other", "rub", ev2.coords)
        // when
        val result = underTest.synchronize()
        // then
        assertThat(result.imported).isEqualTo(3)
        assertThat(result.readingErrors).isEmpty()
        assertThat(result.error).isNull()
        verify { eventDao.save(ev1) }
        verify { eventDao.save(ev2) }
        verify { eventDao.save(ev3) }
        verify { currencyDao.save(ev2.content) }
        verify { currencyDao.save(ev3.content) }
    }

    @Test
    fun `some new events, no conflicts, object already exists`() {
        every { eventDao.getLastEventCoords() } returns mapOf(PLACE_OUR to 1)
        every { eventReader.getMaxEventsNo() } returns mapOf(PLACE_A to 2, PLACE_B to 1)
        val ev0 = makeEvent(PLACE_OUR no 1, "rubles", "rub")
        val ev1 = addEvent(PLACE_A no 1, ev0.uuid, "rubles", "rub", PLACE_OUR no 1)
        val ev2 = addEvent(PLACE_A no 2, "dollars", "usd")
        val ev3 = addEvent(PLACE_B no 1, ev0.uuid, "other", "rub", ev2.coords)
        every { eventDao.getLastEventForObject(ev1.uuid, ObjectKind.CURRENCY) } returns ev0
        // when
        val result = underTest.synchronize()
        // then
        assertThat(result.imported).isEqualTo(3)
        assertThat(result.readingErrors).isEmpty()
        assertThat(result.error).isNull()
        verify(exactly = 0) { eventDao.save(ev0) }
        verify { eventDao.save(ev1) }
        verify { eventDao.save(ev2) }
        verify { eventDao.save(ev3) }
        verify { currencyDao.save(ev2.content) }
        verify { currencyDao.save(ev3.content) }
    }

    @Test
    fun `has conflict, abort`() {
        every { eventDao.getLastEventCoords() } returns mapOf()
        every { eventReader.getMaxEventsNo() } returns mapOf(PLACE_A to 1, PLACE_B to 1)
        val ev1 = addEvent(PLACE_A no 1, "rubles", "rub")
        addEvent(PLACE_B no 1, ev1.uuid, "dollars", "usd")
        coEvery { conflictResolver.resolve(any(), any()) } returns
                ConflictResolver.Result(ConflictResolver.Action.CANCEL, null)
        // when
        val result = underTest.synchronize()
        // then
        assertThat(result.imported).isZero()
        verify(exactly = 0) { eventDao.save(any()) }
        verify(exactly = 0) { currencyDao.save(any()) }
    }

    @Test
    fun `has conflict, resolve`() {
        every { eventDao.getLastEventCoords() } returns mapOf()
        every { eventReader.getMaxEventsNo() } returns mapOf(PLACE_A to 1, PLACE_B to 1)
        val ev1 = addEvent(PLACE_A no 1, "rubles", "rub")
        val ev2 = addEvent(PLACE_B no 1, ev1.uuid, "dollars", "usd")
        val resolved = ev1.content.copy(name = "other")
        coEvery { conflictResolver.resolve(any(), any()) } returns
                ConflictResolver.Result(ConflictResolver.Action.RESOLVE, resolved)
        // when
        val result = underTest.synchronize()
        // then
        assertThat(result.imported).isEqualTo(2)
        verify { eventDao.save(withArg {
            assertThat(it.coords.source).isEqualTo(PLACE_OUR)
            assertThat(it.content).isSameAs(resolved)
            assertThat(it.conflictResolve).containsExactlyInAnyOrder(ev1.coords, ev2.coords)
        }) }
        verify { currencyDao.save(resolved) }
    }

    @Test
    fun `has conflict with the same content, resolved without asking`() {
        every { eventDao.getLastEventCoords() } returns mapOf()
        every { eventReader.getMaxEventsNo() } returns mapOf(PLACE_A to 1, PLACE_B to 1)
        val ev1 = addEvent(PLACE_A no 1, "rubles", "rub")
        val ev2 = addEvent(PLACE_B no 1, ev1.uuid, "rubles", "rub")
        // when
        val result = underTest.synchronize()
        // then
        assertThat(result.imported).isEqualTo(2)
        coVerify(exactly = 0) { conflictResolver.resolve(any(), any()) }
        verify { eventDao.save(withArg {
            assertThat(it.coords.source).isEqualTo(PLACE_OUR)
            assertThat(it.content).isEqualTo(ev1.content)
            assertThat(it.conflictResolve).containsExactlyInAnyOrder(ev1.coords, ev2.coords)
        }) }
    }

    @Test
    fun `first import, events of our place are imported and local events are allowed`() {
        every { db.localEventsLocked } returns true
        every { eventReader.withOurPlace() } returns readerWithOurPlace
        every { eventDao.getLastEventCoords() } returnsMany listOf(mapOf(), mapOf(PLACE_OUR to 1, PLACE_A to 1))
        every { readerWithOurPlace.getMaxEventsNo() } returns mapOf(PLACE_OUR to 1, PLACE_A to 1)
        every { readerWithOurPlace.getMaxEventNoForSource(PLACE_OUR) } returns 1
        val ev1 = addEvent(PLACE_OUR no 1, "rubles", "rub")
        val ev2 = addEvent(PLACE_A no 1, "dollars", "usd", ev1.coords)
        // when
        val result = underTest.synchronize()
        // then
        assertThat(result.imported).isEqualTo(2)
        assertThat(result.error).isNull()
        verify { eventDao.save(ev1) }
        verify { eventDao.save(ev2) }
        verify { readerWithOurPlace.createEventsSequence(any()) }
        verify { db.localEventsLocked = false }
    }

    @Test
    fun `first import, not all events of our place are imported, local events stay locked`() {
        every { db.localEventsLocked } returns true
        every { eventReader.withOurPlace() } returns readerWithOurPlace
        every { eventDao.getLastEventCoords() } returnsMany listOf(mapOf(), mapOf(PLACE_OUR to 1))
        every { readerWithOurPlace.getMaxEventsNo() } returns mapOf(PLACE_OUR to 2)
        every { readerWithOurPlace.getMaxEventNoForSource(PLACE_OUR) } returns 2
        addEvent(PLACE_OUR no 1, "rubles", "rub")
        // when
        underTest.synchronize()
        // then
        verify(exactly = 0) { db.localEventsLocked = false }
    }

    @Test
    fun `not the first import, our place is not read`() {
        every { eventDao.getLastEventCoords() } returns mapOf()
        every { eventReader.getMaxEventsNo() } returns mapOf(PLACE_A to 1)
        addEvent(PLACE_A no 1, "rubles", "rub")
        // when
        underTest.synchronize()
        // then
        verify(exactly = 0) { eventReader.withOurPlace() }
        verify(exactly = 0) { db.localEventsLocked = any() }
    }

    private fun makeEvent(
        coords: EventCoords,
        uuid: Uuid,
        name: String,
        code: String,
        vararg basedOn: EventCoords
    ): Event<CurrencyContent> {
        val content = CurrencyContent(CurrencyId(uuid, CurrencyCode(code)), name, 2, code)
        val event = Event<CurrencyContent>(
            coords,
            Instant.fromEpochSeconds(0),
            "some",
            EventType.UPDATE,
            basedOn.toList(),
            content
        )
        return event
    }

    private fun makeEvent(
        coords: EventCoords,
        name: String,
        code: String,
        vararg basedOn: EventCoords
    ) = makeEvent(coords, Uuid.generate(), name, code, *basedOn)

    private fun addEvent(
        coords: EventCoords,
        uuid: Uuid,
        name: String,
        code: String,
        vararg basedOn: EventCoords
    ): Event<CurrencyContent> = makeEvent(coords, uuid, name, code, *basedOn).also { events.add(it) }

    private fun addEvent(coords: EventCoords, name: String, code: String, vararg basedOn: EventCoords) =
        addEvent(coords, Uuid.generate(), name, code, *basedOn)
}