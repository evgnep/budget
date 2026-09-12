package su.nepom.budget.desktop.model

import javafx.beans.Observable
import su.nepom.budget.Global
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.util.db.ObservableEntity
import su.nepom.budget.desktop.util.db.ObservableEntityBuilder
import su.nepom.budget.desktop.util.db.ObservableEntityFactory
import su.nepom.budget.desktop.util.db.SimpleObjectWithIdProperty
import su.nepom.budget.event.DashboardContent
import su.nepom.budget.event.Widget
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place
import su.nepom.budget.model.Uuid

class DashboardObservable(
  contentValue: DashboardContent
) : ObservableEntity<DashboardContent> {
  val contentProperty = SimpleObjectWithIdProperty(this, "content", contentValue)
  override val content: DashboardContent get() = contentProperty.get()

  override val uuid: Uuid get() = content.uuid
  override val uuidObservable = contentProperty.map { it.uuid }
  val owner = contentProperty.map { it.owner }
  val name = contentProperty.map { it.name }
  val order = contentProperty.map { it.order }
  val showEverywhere = contentProperty.map { it.showEverywhere }
  val showAtPlaces = contentProperty.map { it.showAtPlaces }
  val hideAtPlaces = contentProperty.map { it.hideAtPlaces }
  val widgets = contentProperty.map { it.widgets }
  val hidden = contentProperty.map { it.isHidden }

  override fun properties(): Array<Observable> =
    arrayOf(uuidObservable, owner, name, order, showEverywhere, showAtPlaces, hideAtPlaces, widgets, hidden)

  class Builder(source: DashboardObservable) : ObservableEntityBuilder<DashboardObservable> {
    private val id = source.content.uuid
    var owner: String = source.content.owner
    var name: String = source.content.name
    var order: Int = source.content.order
    var showEverywhere: Boolean = source.content.showEverywhere
    var showAtPlaces: List<Place> = source.content.showAtPlaces
    var hideAtPlaces: List<Place> = source.content.hideAtPlaces
    var widgets: List<Widget> = source.content.widgets
    var hidden: Boolean = source.content.isHidden

    override fun buildContent() =
      DashboardContent(id, owner, name, order, showEverywhere, showAtPlaces, hideAtPlaces, widgets, hidden)

    override fun saveAndUpdate(session: Session, target: DashboardObservable) {
      val content = buildContent()
      session.simpleObjectDao<DashboardContent>(ObjectKind.DASHBOARD).save(content)
      target.contentProperty.set(content)
    }
  }

  class Factory : ObservableEntityFactory<DashboardObservable, Builder> {
    override fun createNew(): DashboardObservable =
      DashboardObservable(
        DashboardContent(
          Uuid.generate(),
          Global.currentUser,
          "",
          0,
          false,
          emptyList(),
          emptyList(),
          emptyList(),
        )
      )

    override fun builder(entity: DashboardObservable) = Builder(entity)
  }
}
