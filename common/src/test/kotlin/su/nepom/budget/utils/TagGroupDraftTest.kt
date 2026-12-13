package su.nepom.budget.utils

import kotlinx.serialization.json.Json
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.StorableContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.event.TagGroupValueFilter
import su.nepom.budget.event.validate
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.Uuid

class TagGroupDraftTest {
  private val currency = CurrencyId(Uuid.generate())

  private fun account(name: String, vararg tags: String, kind: AccountKind = AccountKind.MONEY) = AccountContent(
    id = AccountId(Uuid.generate()),
    name = name,
    description = "",
    currency = currency,
    kind = kind,
    tags = tags.toSet(),
    orderNo = 0,
  )

  private val group = TagGroupContent(id = Uuid.generate(), name = "Банк", tags = listOf("Банк А", "Банк Б"))

  private val a1 = account("Счёт 1", "Банк А", "вклад")
  private val a2 = account("Счёт 2", "Банк А")
  private val b1 = account("Счёт 3", "Банк Б")
  private val none = account("Счёт 4", "вклад")
  private val accounts = listOf(a1, a2, b1, none)

  private fun TagGroupDraft.v(name: String) = value(name)!!

  private fun TagGroupPlan.changed() = accounts.associate { it.before.name to it.after.tags }

  @Test
  fun `group is kept in json and old values are read`() {
    val string = Json.encodeToString(group as StorableContent)
    assertThat(Json.decodeFromString<StorableContent>(string)).isEqualTo(group)
  }

  @Test
  fun `validation checks only the group itself`() {
    assertThatThrownBy { group.copy(name = " ").validate() }.isInstanceOf(IllegalArgumentException::class.java)
    assertThatThrownBy { group.copy(tags = listOf("x", "x")).validate() }
      .isInstanceOf(IllegalArgumentException::class.java)
    assertThatThrownBy { group.copy(tags = listOf("")).validate() }.isInstanceOf(IllegalArgumentException::class.java)
    group.validate()
  }

  @Test
  fun `no changes - empty plan`() {
    val plan = TagGroupDraft(group).plan(accounts, emptyList())

    assertThat(plan.isEmpty).isTrue()
    assertThat(plan.errors).isEmpty()
  }

  @Test
  fun `rename changes all accounts with the tag`() {
    val draft = TagGroupDraft(group)
    draft.renameValue(draft.v("Банк А"), " Банк В ")

    val plan = draft.plan(accounts, emptyList())

    assertThat(draft.values.map { it.name }).containsExactly("Банк В", "Банк Б")
    assertThat(draft.values.first().isRenamed).isTrue()
    assertThat(plan.group.tags).containsExactly("Банк В", "Банк Б")
    assertThat(plan.changed()).isEqualTo(
      mapOf("Счёт 1" to setOf("Банк В", "вклад"), "Счёт 2" to setOf("Банк В"))
    )
    assertThat(plan.accounts).allMatch { it.renamed && !it.assigned && !it.removed }
  }

  @Test
  fun `swap of names by renames`() {
    val draft = TagGroupDraft(group)
    val a = draft.v("Банк А")
    val b = draft.v("Банк Б")
    draft.renameValue(a, "tmp")
    draft.renameValue(b, "Банк А")
    draft.renameValue(a, "Банк Б")

    val plan = draft.plan(accounts, emptyList())

    assertThat(plan.changed()).isEqualTo(
      mapOf("Счёт 1" to setOf("Банк Б", "вклад"), "Счёт 2" to setOf("Банк Б"), "Счёт 3" to setOf("Банк А"))
    )
  }

  @Test
  fun `rename back gives no changes`() {
    val draft = TagGroupDraft(group)
    draft.renameValue(draft.v("Банк А"), "Банк В")
    draft.renameValue(draft.v("Банк В"), "Банк А")

    assertThat(draft.values.first().isRenamed).isFalse()
    assertThat(draft.plan(accounts, emptyList()).isEmpty).isTrue()
  }

  @Test
  fun `remove value with tags or keep tags`() {
    val removeTags = TagGroupDraft(group)
    removeTags.removeValue(removeTags.v("Банк А"), removeFromAccounts = true)
    val keepTags = TagGroupDraft(group)
    keepTags.removeValue(keepTags.v("Банк А"), removeFromAccounts = false)

    val removePlan = removeTags.plan(accounts, emptyList())
    val keepPlan = keepTags.plan(accounts, emptyList())

    assertThat(removePlan.group.tags).containsExactly("Банк Б")
    assertThat(removePlan.changed()).isEqualTo(mapOf("Счёт 1" to setOf("вклад"), "Счёт 2" to emptySet<String>()))
    assertThat(removePlan.accounts).allMatch { it.removed }
    assertThat(keepPlan.group.tags).containsExactly("Банк Б")
    assertThat(keepPlan.accounts).isEmpty()
    assertThat(keepPlan.groupChanged).isTrue()
  }

  @Test
  fun `removed value added again is restored`() {
    val draft = TagGroupDraft(group)
    draft.removeValue(draft.v("Банк А"), removeFromAccounts = true)
    draft.addValue("Банк А")

    val plan = draft.plan(accounts, emptyList())

    assertThat(plan.accounts).isEmpty()
    assertThat(plan.group.tags).containsExactly("Банк Б", "Банк А")
  }

  @Test
  fun `assign moves the account to another value`() {
    val draft = TagGroupDraft(group)
    draft.assign(a1.id, draft.v("Банк Б"))
    draft.assign(none.id, draft.v("Банк А"))
    draft.assign(b1.id, null)

    val plan = draft.plan(accounts, emptyList())

    assertThat(plan.changed()).isEqualTo(
      mapOf(
        "Счёт 1" to setOf("Банк Б", "вклад"),
        "Счёт 3" to emptySet(),
        "Счёт 4" to setOf("Банк А", "вклад"),
      )
    )
    assertThat(plan.accounts).allMatch { it.assigned }
    assertThat(draft.valuesOf(a1).map { it.name }).containsExactly("Банк Б")
  }

  @Test
  fun `assign fixes an account with two values`() {
    val both = account("Счёт 5", "Банк А", "Банк Б")
    val draft = TagGroupDraft(group)
    assertThat(draft.valuesOf(both).map { it.name }).containsExactly("Банк А", "Банк Б")

    draft.assign(both.id, draft.v("Банк Б"))

    assertThat(draft.tagsOf(both)).containsExactly("Банк Б")
  }

  @Test
  fun `assign and rename together`() {
    val draft = TagGroupDraft(group)
    val b = draft.v("Банк Б")
    draft.assign(a1.id, b)
    draft.renameValue(b, "Банк В")

    assertThat(draft.tagsOf(a1)).containsExactlyInAnyOrder("Банк В", "вклад")
    assertThat(draft.tagsOf(b1)).containsExactly("Банк В")
  }

  @Test
  fun `remove of a value drops its assignments`() {
    val draft = TagGroupDraft(group)
    val c = draft.addValue("Банк В")
    draft.assign(a1.id, c)
    draft.removeValue(c, removeFromAccounts = true)

    assertThat(draft.plan(accounts, emptyList()).isEmpty).isTrue()
  }

  @Test
  fun `new value with a tag already used by accounts takes them`() {
    val draft = TagGroupDraft(null)
    draft.name = "Тип"
    draft.addValue("вклад")

    val plan = draft.plan(accounts, emptyList())

    assertThat(plan.accounts).isEmpty()
    assertThat(plan.groupChanged).isTrue()
    assertThat(draft.valuesOf(a1).map { it.name }).containsExactly("вклад")
    assertThat(draft.valuesOf(a2)).isEmpty()
  }

  @Test
  fun `value added from a used tag can be renamed and removed`() {
    val renamed = TagGroupDraft(null)
    renamed.name = "Тип"
    renamed.renameValue(renamed.addValue("вклад"), "Тип 1")
    val removed = TagGroupDraft(null)
    removed.name = "Тип"
    removed.removeValue(removed.addValue("вклад"), removeFromAccounts = true)

    assertThat(renamed.plan(accounts, emptyList()).changed())
      .isEqualTo(mapOf("Счёт 1" to setOf("Банк А", "Тип 1"), "Счёт 4" to setOf("Тип 1")))
    assertThat(removed.plan(accounts, emptyList()).changed())
      .isEqualTo(mapOf("Счёт 1" to setOf("Банк А"), "Счёт 4" to emptySet()))
  }

  @Test
  fun `new value with the old name of a renamed value gets no accounts`() {
    val draft = TagGroupDraft(group)
    draft.renameValue(draft.v("Банк А"), "Банк В")
    val again = draft.addValue("Банк А")
    draft.removeValue(again, removeFromAccounts = true)

    assertThat(draft.tagsOf(a1)).containsExactlyInAnyOrder("Банк В", "вклад")
  }

  @Test
  fun `removed value kept as tag joins a value renamed to its name`() {
    val draft = TagGroupDraft(group)
    draft.removeValue(draft.v("Банк А"), removeFromAccounts = false)
    draft.renameValue(draft.v("Банк Б"), "Банк А")

    assertThat(draft.valuesOf(a1).map { it.name }).containsExactly("Банк А")
    assertThat(draft.tagsOf(b1)).containsExactly("Банк А")
  }

  @Test
  fun `wrong names are refused`() {
    val draft = TagGroupDraft(group)

    assertThatThrownBy { draft.addValue("  ") }.hasMessage("Значение не может быть пустым")
    assertThatThrownBy { draft.addValue("Банк Б") }.hasMessage("Значение \"Банк Б\" уже есть в группе")
    assertThatThrownBy { draft.renameValue(draft.v("Банк А"), "Банк Б") }
      .hasMessage("Значение \"Банк Б\" уже есть в группе")
    draft.renameValue(draft.v("Банк А"), "Банк А")
  }

  @Test
  fun `errors against other groups`() {
    val other = TagGroupContent(id = Uuid.generate(), name = "банк", tags = listOf("Банк Б", "Страна 1"))
    val hidden = TagGroupContent(id = Uuid.generate(), name = "Банк", tags = listOf("Банк А"), isHidden = true)

    val errors = TagGroupDraft(group).plan(accounts, listOf(other, hidden, group)).errors

    assertThat(errors).containsExactly("Группа \"банк\" уже есть")
  }

  @Test
  fun `tag of other group can not be renamed or removed from accounts`() {
    val other = TagGroupContent(id = Uuid.generate(), name = "Страна", tags = listOf("Банк А", "Банк Б"))
    val hidden = TagGroupContent(id = Uuid.generate(), name = "Старая", tags = listOf("Банк В"), isHidden = true)
    val draft = TagGroupDraft(group)
    draft.renameValue(draft.v("Банк А"), "Банк 1")
    draft.removeValue(draft.v("Банк Б"), removeFromAccounts = true)
    draft.removeValue(draft.addValue("Банк В"), removeFromAccounts = true)

    assertThat(draft.otherGroupWith("Банк А", listOf(other, hidden))).isEqualTo(other)
    assertThat(draft.otherGroupWith("Банк В", listOf(other, hidden))).isNull()
    assertThat(draft.plan(accounts, listOf(other, hidden)).errors).containsExactly(
      "Тег \"Банк А\" есть также в группе \"Страна\", его нельзя переименовать",
      "Тег \"Банк Б\" есть также в группе \"Страна\", его нельзя убрать со счетов",
    )
  }

  @Test
  fun `tag of other group can be removed from the group only`() {
    val other = TagGroupContent(id = Uuid.generate(), name = "Страна", tags = listOf("Банк Б"))
    val draft = TagGroupDraft(group)
    draft.removeValue(draft.v("Банк Б"), removeFromAccounts = false)

    assertThat(draft.plan(accounts, listOf(other)).errors).isEmpty()
  }

  @Test
  fun `hidden group is not checked against others`() {
    val other = TagGroupContent(id = Uuid.generate(), name = "Банк", tags = listOf("Банк А"))
    val draft = TagGroupDraft(group)
    draft.isHidden = true

    assertThat(draft.plan(accounts, listOf(other)).errors).isEmpty()
  }

  @Test
  fun `new group needs a name and account kinds`() {
    val draft = TagGroupDraft(null)
    draft.accountKinds = emptySet()

    assertThat(draft.plan(accounts, emptyList()).errors)
      .containsExactly("Не задано название группы", "Не выбран ни один вид счетов")
  }

  @Test
  fun `move value`() {
    val draft = TagGroupDraft(group)
    val c = draft.addValue("Банк В")
    draft.moveValue(c, -1)
    draft.moveValue(c, -5)

    assertThat(draft.values.map { it.name }).containsExactly("Банк В", "Банк А", "Банк Б")
  }

  @Test
  fun `filter by value`() {
    val both = account("Счёт 5", "Банк А", "Банк Б")
    val budget = account("Счёт 6", kind = AccountKind.BUDGET)
    fun matching(filter: TagGroupValueFilter) =
      listOf(a1, b1, none, both, budget).filter { filter.matches(group, it) }.map { it.name }

    assertThat(matching(TagGroupValueFilter.All)).containsExactly("Счёт 1", "Счёт 3", "Счёт 4", "Счёт 5", "Счёт 6")
    assertThat(matching(TagGroupValueFilter.NotSpecified)).containsExactly("Счёт 4")
    assertThat(matching(TagGroupValueFilter.Several)).containsExactly("Счёт 5")
    assertThat(matching(TagGroupValueFilter.Value("Банк Б"))).containsExactly("Счёт 3", "Счёт 5")
  }

  @Test
  fun `group applies only to its account kinds`() {
    val budget = account("Счёт 6", kind = AccountKind.BUDGET)

    assertThat(group.appliesTo(budget)).isFalse()
    assertThat(group.appliesTo(a1)).isTrue()
    assertThat(group.valueOf(a1)).isEqualTo("Банк А")
    assertThat(group.valueOf(none)).isNull()
  }
}
