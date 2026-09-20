package su.nepom.budget.android.currency

import kotlinx.coroutines.CoroutineScope
import su.nepom.budget.android.util.StateFlowStore
import su.nepom.budget.android.util.MutableStateFlowStore
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.Event

class CurrencyRepository(session: Session, scope: CoroutineScope) {
  private val mutableCurrencies = MutableStateFlowStore(
    "currencies",
    session,
    scope,
    setOf(Db.SubscribeKind.CURRENCY),
    { currencyDao.getAll() },
    ::processEvents,
  )

  val currencies: StateFlowStore<CurrencyContent> = mutableCurrencies

  private fun processEvents(
    events: Collection<Event<*>>,
    target: MutableStateFlowStore<CurrencyContent>,
  ) {
    events.forEach { event ->
      val content = event.content
      if (content is CurrencyContent) {
        target.addOrUpdate(event.uuid, content)
      }
    }
  }
}
