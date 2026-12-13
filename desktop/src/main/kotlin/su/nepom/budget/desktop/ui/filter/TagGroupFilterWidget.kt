package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.util.StringConverter
import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.event.TagGroupValueFilter
import su.nepom.budget.model.Uuid

/**
 * Filter by the value of one tag group, see docs/tag-groups.md. A screen makes one widget per visible
 * group. [source] tells what the values of an account are: by default its saved tags, but the window of
 * tag groups passes the not saved state.
 */
class TagGroupFilterWidget(
    private val source: Source,
    initial: TagGroupValueFilter = TagGroupValueFilter.All,
) : AbstractFilterWidget<TagGroupCondition>(
    "tagGroup:${source.group.id.id}",
    TagGroupCondition(source.group.id, TagGroupValueFilter.All),
) {
    class Source(
        val group: TagGroupContent,
        val appliesTo: (AccountContent) -> Boolean = group::appliesTo,
        val valuesOf: (AccountContent) -> List<String> = group::valuesOf,
    )

    private val comboBox = ComboBox<TagGroupValueFilter>().apply {
        items.setAll(
            listOf(TagGroupValueFilter.All, TagGroupValueFilter.NotSpecified, TagGroupValueFilter.Several) +
                source.group.tags.map { TagGroupValueFilter.Value(it) }
        )
        prefWidth = 120.0
        converter = object : StringConverter<TagGroupValueFilter>() {
            override fun toString(value: TagGroupValueFilter?) = value?.let(::label) ?: ""
            override fun fromString(string: String?): TagGroupValueFilter? = null
        }
        value = TagGroupValueFilter.All
    }

    override val node: Node = HBox(5.0, Label(source.group.name), comboBox).apply { alignment = Pos.CENTER_LEFT }

    init {
        comboBox.valueProperty().addListener { _, _, value ->
            updateCondition(TagGroupCondition(source.group.id, value ?: TagGroupValueFilter.All))
        }
        comboBox.value = initial
    }

    fun matches(account: AccountContent): Boolean =
        conditionProperty.value.filter.matches(source.appliesTo(account), source.valuesOf(account))

    override fun reset() {
        comboBox.value = TagGroupValueFilter.All
        flush()
    }

    companion object {
        fun label(filter: TagGroupValueFilter) = when (filter) {
            TagGroupValueFilter.All -> "все"
            TagGroupValueFilter.NotSpecified -> "не указан"
            TagGroupValueFilter.Several -> "два значения"
            is TagGroupValueFilter.Value -> filter.name
        }

        /** Widgets for the visible groups, in their order. */
        fun forGroups(groups: List<TagGroupContent>): List<TagGroupFilterWidget> =
            visibleSorted(groups).map { TagGroupFilterWidget(Source(it)) }

        fun visibleSorted(groups: List<TagGroupContent>) =
            groups.filter { !it.isHidden }.sortedWith(compareBy({ it.orderNo }, { it.name }))
    }
}

data class TagGroupCondition(val groupId: Uuid, val filter: TagGroupValueFilter) : FilterCondition
