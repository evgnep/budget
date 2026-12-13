package su.nepom.budget.db.sqlite

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import su.nepom.budget.db.Session
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.event.tagGroupDao
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid
import su.nepom.budget.utils.TagGroupDraft
import su.nepom.budget.utils.saveTagGroupPlan

internal class SqliteTagGroupTest : AbstractDbTest() {
    private val currency = createCurrency("C1", "Валюта 1")
    private val account1 = createAccount("Счёт 1", currency).copy(tags = setOf("Банк А", "вклад"))
    private val account2 = createAccount("Счёт 2", currency).copy(tags = setOf("Банк Б"))
    private val group = TagGroupContent(id = Uuid.generate(), name = "Банк", tags = listOf("Банк А", "Банк Б"))

    private fun prepare(s: Session = session) {
        s.currencyDao.save(currency)
        s.accountDao.save(account1)
        s.accountDao.save(account2)
        s.tagGroupDao.save(group)
        if (s === session) s.commit()
    }

    @Test
    fun `group and accounts are saved together`() {
        prepare()
        val draft = TagGroupDraft(session.tagGroupDao.getById(group.id))
        draft.renameValue(draft.value("Банк А")!!, "Банк В")
        draft.assign(account2.id, draft.value("Банк В"))
        val plan = draft.plan(session.accountDao.getAll(), session.tagGroupDao.getAll(withHidden = true))
        // when
        session.saveTagGroupPlan(plan)
        // then
        assertThat(session.tagGroupDao.getById(group.id)!!.tags).containsExactly("Банк В", "Банк Б")
        assertThat(session.accountDao.getById(account1.id.uuid)!!.tags).containsExactlyInAnyOrder("Банк В", "вклад")
        assertThat(session.accountDao.getById(account2.id.uuid)!!.tags).containsExactly("Банк В")
        assertThat(eventDao.getEventsForObject(group.id, ObjectKind.TAG_GROUP)).hasSize(2)
    }

    @Test
    fun `nothing is saved if an account was changed after the plan`() {
        prepare()
        val draft = TagGroupDraft(group)
        draft.renameValue(draft.value("Банк Б")!!, "Банк В")
        draft.renameValue(draft.value("Банк А")!!, "Банк Г")
        val plan = draft.plan(session.accountDao.getAll(), emptyList())
        // the last account in the plan, so the first one is already saved when the check fails
        val last = plan.accounts.last().before
        session.accountDao.save(last.copy(name = "Счёт новый"))
        session.commit()
        // when
        assertThatThrownBy { session.saveTagGroupPlan(plan) }.hasMessageContaining(last.name)
        // then
        assertThat(session.tagGroupDao.getById(group.id)).isEqualTo(group)
        assertThat(session.accountDao.getById(account1.id.uuid)!!.tags).containsExactlyInAnyOrder("Банк А", "вклад")
        assertThat(session.accountDao.getById(account2.id.uuid)!!.tags).containsExactly("Банк Б")
    }

    @Test
    fun `nothing is saved if the group was changed after the plan`() {
        prepare()
        val draft = TagGroupDraft(group)
        draft.renameValue(draft.value("Банк А")!!, "Банк В")
        val plan = draft.plan(session.accountDao.getAll(), emptyList())
        val remote = group.copy(tags = group.tags + "Банк Г")
        session.tagGroupDao.save(remote)
        session.commit()
        // when
        assertThatThrownBy { session.saveTagGroupPlan(plan) }.hasMessageContaining("изменилась")
        // then
        assertThat(session.tagGroupDao.getById(group.id)).isEqualTo(remote)
        assertThat(session.accountDao.getById(account1.id.uuid)!!.tags).containsExactlyInAnyOrder("Банк А", "вклад")
    }

    @Test
    fun `save works in an auto commit session`() {
        db.createSession("ui", autoCommit = true).use { ui ->
            prepare(ui)
            val draft = TagGroupDraft(group)
            draft.renameValue(draft.value("Банк А")!!, "Банк В")
            // when
            ui.saveTagGroupPlan(draft.plan(ui.accountDao.getAll(), emptyList()))
            // then
            assertThat(ui.accountDao.getById(account1.id.uuid)!!.tags).containsExactlyInAnyOrder("Банк В", "вклад")
        }
    }

    @Test
    fun `wrong group is refused by the dao`() {
        assertThatThrownBy { session.tagGroupDao.save(group.copy(tags = listOf("x", "x"))) }
            .isInstanceOf(IllegalArgumentException::class.java)
    }
}
