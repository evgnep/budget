package su.nepom.budget.android.dashboard

import kotlinx.coroutines.CoroutineScope
import su.nepom.budget.android.util.StateFlowStore
import su.nepom.budget.android.util.MutableStateFlowStore
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.event.DashboardContent
import su.nepom.budget.event.Event
import su.nepom.budget.model.ObjectKind

class DashboardRepository(session: Session, scope: CoroutineScope) {
  private val mutableDashboards = MutableStateFlowStore(
    "dashboards",
    session,
    scope,
    setOf(Db.SubscribeKind.SIMPLE_OBJECT),
    { simpleObjectDao<DashboardContent>(ObjectKind.DASHBOARD).getAll(withHidden = true) },
    ::processEvents,
  )

  val dashboards: StateFlowStore<DashboardContent> = mutableDashboards

  private fun processEvents(
    events: Collection<Event<*>>,
    target: MutableStateFlowStore<DashboardContent>,
  ) {
    events.forEach { event ->
      val content = event.content
      if (content is DashboardContent) {
        target.addOrUpdate(event.uuid, content)
      }
    }
  }
}
