package su.nepom.budget.desktop.service

import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.beans.InvalidationListener
import javafx.collections.ObservableList
import javafx.collections.transformation.FilteredList
import su.nepom.budget.db.Db
import su.nepom.budget.desktop.model.TagGroupObservable
import su.nepom.budget.desktop.util.db.ObservableEntitiesList
import su.nepom.budget.event.Event
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.event.tagGroupDao

/**
 * All tag groups, also hidden ones. Updates live when groups change.
 */
@Singleton
class TagGroupService @Inject constructor(
    dbService: DbService,
    accountService: AccountService,
) {
    val groups =
        ObservableEntitiesList(
            dbService.sessionProperty,
            { session -> session.tagGroupDao.getAll(withHidden = true).map { TagGroupObservable(it) } },
            ::processEvents,
            setOf(Db.SubscribeKind.SIMPLE_OBJECT)
        )

    private val _ungroupedTags = FilteredList(accountService.tags)

    /** Tags of accounts which are not in a visible group, for tag lists and filters. */
    val ungroupedTags: ObservableList<String> get() = _ungroupedTags

    init {
        groups.addListener(InvalidationListener { updateUngroupedTags() })
        updateUngroupedTags()
    }

    private fun updateUngroupedTags() {
        val grouped = groups.filter { !it.content.isHidden }.flatMapTo(mutableSetOf()) { it.content.tags }
        _ungroupedTags.setPredicate { it !in grouped }
    }

    private fun processEvents(
        events: Collection<Event<*>>,
        target: ObservableEntitiesList<TagGroupObservable>
    ) {
        events.forEach { event ->
            val content = event.content
            if (content is TagGroupContent) {
                val current = target[event.uuid]
                if (current != null) current.contentProperty.set(content)
                else target.add(TagGroupObservable(content))
            }
        }
    }
}
