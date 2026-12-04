package su.nepom.budget.db.sqlite

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AiRulesContent
import su.nepom.budget.event.aiRulesDao
import su.nepom.budget.event.aiRulesText
import su.nepom.budget.model.ObjectKind

internal class SqliteAiRulesDaoTest : AbstractDbTest() {

    @Test
    fun `text is empty when nothing was saved`() {
        assertThat(session.aiRulesText()).isEmpty()
    }

    @Test
    fun `there is only one record and it is overwritten`() {
        session.aiRulesDao.save(AiRulesContent("first"))
        session.commit()
        // when
        session.aiRulesDao.save(AiRulesContent("second\nline"))
        session.commit()
        // then
        assertThat(session.aiRulesText()).isEqualTo("second\nline")
        assertThat(session.aiRulesDao.count()).isEqualTo(1)
        assertThat(eventDao.getEventsForObject(AiRulesContent.ID, ObjectKind.AI_RULES).map { it.content })
            .containsExactlyInAnyOrder(AiRulesContent("first"), AiRulesContent("second\nline"))
    }
}
