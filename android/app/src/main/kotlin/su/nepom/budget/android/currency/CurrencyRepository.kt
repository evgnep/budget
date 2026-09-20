package su.nepom.budget.android.currency

import kotlinx.coroutines.CoroutineScope
import su.nepom.budget.android.util.live.LiveEntityList
import su.nepom.budget.android.util.live.MutableLiveEntity
import su.nepom.budget.android.util.live.MutableLiveEntityList
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.Event

class CurrencyRepository(session: Session, scope: CoroutineScope) {
  private val mutableCurrencies = MutableLiveEntityList(
    "currencies",
    session,
    scope,
    setOf(Db.SubscribeKind.CURRENCY),
    { currencyDao.getAll().map { MutableLiveEntity(it) } },
    ::processEvents,
  )

  val currencies: LiveEntityList<CurrencyContent> = mutableCurrencies

  private fun processEvents(
    events: Collection<Event<*>>,
    target: MutableLiveEntityList<CurrencyContent>,
  ) {
    events.forEach { event ->
      val content = event.content
      if (content is CurrencyContent) {
        val current = target[event.uuid]
        if (current != null) current.update(content) else target.add(MutableLiveEntity(content))
      }
    }
  }
}
