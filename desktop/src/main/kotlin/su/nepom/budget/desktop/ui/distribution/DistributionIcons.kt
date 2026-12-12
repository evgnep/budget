package su.nepom.budget.desktop.ui.distribution

import javafx.scene.Group
import javafx.scene.control.Button
import javafx.scene.control.Tooltip
import javafx.scene.shape.SVGPath

// paths are drawn in a 24x24 square
internal enum class Icon(val path: String) {
    ADD("M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"),
    EDIT(
        "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04c.39-.39.39-1.02 0-1.41l-2.34-2.34" +
                "c-.39-.39-1.02-.39-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"
    ),
    DELETE("M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z"),
    UP("M4 12l1.41 1.41L11 7.83V20h2V7.83l5.58 5.59L20 12l-8-8-8 8z"),
    DOWN("M20 12l-1.41-1.41L13 16.17V4h-2v12.17l-5.58-5.59L4 12l8 8 8-8z"),
    HIDE(
        "M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75" +
                "-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7z" +
                "M2 4.27l2.28 2.28.46.46C3.08 8.3 1.78 10.02 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84" +
                "l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3" +
                " .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2z" +
                "m4.31-.78l3.15 3.15.02-.16c0-1.66-1.34-3-3-3l-.17.01z"
    ),
}

/** Button with an icon instead of a text, [hint] is shown as a tooltip. */
internal fun iconButton(icon: Icon, hint: String) = Button().apply {
    val shape = SVGPath().apply {
        content = icon.path
        style = "-fx-fill: -color-fg-default;"
        scaleX = 0.7
        scaleY = 0.7
    }
    // the group makes the layout use the size after scaling
    graphic = Group(shape)
    tooltip = Tooltip(hint)
    accessibleText = hint
}
