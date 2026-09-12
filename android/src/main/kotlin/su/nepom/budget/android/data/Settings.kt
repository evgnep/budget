package su.nepom.budget.android.data

import android.content.Context

/** Small key-value settings kept outside the event-sourced DB (device-local). */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("budget", Context.MODE_PRIVATE)

    var place: String?
        get() = prefs.getString("place", null)?.ifBlank { null }
        set(value) = prefs.edit().putString("place", value).apply()

    var eventsFolder: String?
        get() = prefs.getString("eventsFolder", null)?.ifBlank { null }
        set(value) = prefs.edit().putString("eventsFolder", value).apply()
}
