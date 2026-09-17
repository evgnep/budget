package su.nepom.budget.desktop.util.fx

import javafx.scene.image.Image
import javafx.stage.Stage

private val iconsSizes = listOf(16, 24, 32, 48, 64, 128, 256)

// use this file's own class, not Stage's - Stage is loaded by the javafx module classloader
// (gradle :desktop:run puts javafx on the module path), which can't see app classpath resources
private val resourceLoaderClass = object {}.javaClass

fun Stage.setIcon(icon: String) {
  iconsSizes.forEach { size ->
    icons.add(Image(resourceLoaderClass.getResourceAsStream("/icons/$icon-$size.png")))
  }
}
