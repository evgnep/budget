package su.nepom.budget.event

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid

/**
 * User rules for AI agents, common for all accounts. There is only one record, with id [ID].
 */
@Serializable
@SerialName("AiRulesContentV1")
data class AiRulesContentV1(
  val text: String,
) : StorableContent, ActualVersionContent {
  override val id get() = ID
  override val objectKind: ObjectKind get() = ObjectKind.AI_RULES
  override val isHidden: Boolean get() = false

  companion object {
    // the same in all places, so that sync sees one object
    val ID = Uuid("8f4a2c1e-6b7d-4e39-9a15-3d0c7f52b8a4")
  }
}

/**
 * Actual version of AiRulesContent
 */
typealias AiRulesContent = AiRulesContentV1

val Session.aiRulesDao: SimpleObjectDao<AiRulesContent>
  get() = simpleObjectDao(ObjectKind.AI_RULES)

fun Session.aiRulesText(): String = aiRulesDao.getById(AiRulesContent.ID)?.text.orEmpty()
