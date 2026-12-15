package su.nepom.budget.desktop.service

import jakarta.inject.Inject
import jakarta.inject.Singleton
import su.nepom.budget.db.Db
import su.nepom.budget.desktop.model.CoveragePoolObservable
import su.nepom.budget.desktop.util.db.ObservableEntitiesList
import su.nepom.budget.event.CoveragePoolContent
import su.nepom.budget.event.Event
import su.nepom.budget.event.coveragePoolDao

/**
 * All coverage pools, also hidden ones. Updates live when pools change. See docs/coverage.md.
 */
@Singleton
class CoveragePoolService @Inject constructor(
    dbService: DbService,
) {
    val pools =
        ObservableEntitiesList(
            dbService.sessionProperty,
            { session -> session.coveragePoolDao.getAll(withHidden = true).map { CoveragePoolObservable(it) } },
            ::processEvents,
            setOf(Db.SubscribeKind.SIMPLE_OBJECT)
        )

    private fun processEvents(
        events: Collection<Event<*>>,
        target: ObservableEntitiesList<CoveragePoolObservable>
    ) {
        events.forEach { event ->
            val content = event.content
            if (content is CoveragePoolContent) {
                val current = target[event.uuid]
                if (current != null) current.contentProperty.set(content)
                else target.add(CoveragePoolObservable(content))
            }
        }
    }
}
