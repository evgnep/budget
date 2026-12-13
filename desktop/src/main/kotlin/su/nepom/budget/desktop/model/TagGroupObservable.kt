package su.nepom.budget.desktop.model

import javafx.beans.Observable
import su.nepom.budget.desktop.util.db.ObservableEntity
import su.nepom.budget.desktop.util.db.SimpleObjectWithIdProperty
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.model.Uuid

class TagGroupObservable(
  contentValue: TagGroupContent
) : ObservableEntity<TagGroupContent> {
  val contentProperty = SimpleObjectWithIdProperty(this, "content", contentValue)
  override val content: TagGroupContent get() = contentProperty.get()

  override val uuid: Uuid get() = content.uuid
  override val uuidObservable = contentProperty.map { it.uuid }

  override fun properties(): Array<Observable> = arrayOf(contentProperty)
}
