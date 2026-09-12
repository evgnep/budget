package su.nepom.budget.desktop.service

import jakarta.inject.Inject
import jakarta.inject.Singleton
import su.nepom.budget.db.Db
import su.nepom.budget.desktop.model.DashboardObservable
import su.nepom.budget.desktop.util.db.ObservableEntitiesList
import su.nepom.budget.event.DashboardContent
import su.nepom.budget.event.Event
import su.nepom.budget.model.ObjectKind

@Singleton
class DashboardService @Inject constructor(
    dbService: DbService,
) {
    val dashboards =
        ObservableEntitiesList(
            dbService.sessionProperty,
            { session ->
                session.simpleObjectDao<DashboardContent>(ObjectKind.DASHBOARD)
                    .getAll(withHidden = true)
                    .map { DashboardObservable(it) }
            },
            ::processEvents,
            setOf(Db.SubscribeKind.SIMPLE_OBJECT)
        )

    private fun processEvents(
        events: Collection<Event<*>>,
        target: ObservableEntitiesList<DashboardObservable>
    ) {
        events.forEach { event ->
            val content = event.content
            if (content is DashboardContent) {
                val current = target[event.uuid]
                if (current != null) current.contentProperty.set(content)
                else target.add(DashboardObservable(content))
            }
        }
    }
}
