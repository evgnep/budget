package su.nepom.budget.android.dashboard

import kotlinx.coroutines.CoroutineScope
import su.nepom.budget.android.util.live.LiveEntityList
import su.nepom.budget.android.util.live.MutableLiveEntity
import su.nepom.budget.android.util.live.MutableLiveEntityList
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.event.DashboardContent
import su.nepom.budget.event.Event
import su.nepom.budget.model.ObjectKind

class DashboardRepository(session: Session, scope: CoroutineScope) {
  private val mutableDashboards = MutableLiveEntityList(
    "dashboards",
    session,
    scope,
    setOf(Db.SubscribeKind.SIMPLE_OBJECT),
    { simpleObjectDao<DashboardContent>(ObjectKind.DASHBOARD).getAll(withHidden = true).map { MutableLiveEntity(it) } },
    ::processEvents,
  )

  val dashboards: LiveEntityList<DashboardContent> = mutableDashboards

  private fun processEvents(
    events: Collection<Event<*>>,
    target: MutableLiveEntityList<DashboardContent>,
  ) {
    events.forEach { event ->
      val content = event.content
      if (content is DashboardContent) {
        val current = target[event.uuid]
        if (current != null) current.update(content) else target.add(MutableLiveEntity(content))
      }
    }
  }
}
