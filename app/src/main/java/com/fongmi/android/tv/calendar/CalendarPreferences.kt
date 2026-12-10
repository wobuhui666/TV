package com.fongmi.android.tv.calendar

import android.content.Context
import com.fongmi.android.tv.App
import com.google.gson.JsonObject
import com.google.gson.JsonParser

enum class CalendarFollowTarget { LOCAL, TRAKT, BANGUMI }

object CalendarPreferences {
    private val prefs get() = App.get().getSharedPreferences("calendar_display", Context.MODE_PRIVATE)
    var selection: CalendarSelection
        get() = CalendarSelection.fromId(prefs.getString("selection", null) ?: CalendarAccountStore.savedProviderId())
        set(value) { prefs.edit().putString("selection", value.id).apply() }
    var defaultMode: String
        get() = prefs.getString("default_mode", "public")?.takeIf { it == "following" } ?: "public"
        set(value) { prefs.edit().putString("default_mode", value.takeIf { it == "following" } ?: "public").apply() }
    var targets: Set<CalendarFollowTarget>
        get() = prefs.getStringSet("targets", setOf("LOCAL")).orEmpty().mapNotNull { raw ->
            CalendarFollowTarget.entries.firstOrNull { it.name == raw }
        }.toSet().ifEmpty { setOf(CalendarFollowTarget.LOCAL) }
        set(value) { prefs.edit().putStringSet("targets", value.ifEmpty { setOf(CalendarFollowTarget.LOCAL) }.map { it.name }.toSet()).apply() }
    var bangumiMode: Int
        get() = prefs.getInt("bangumi_mode", 0).coerceIn(0, 2)
        set(value) { prefs.edit().putInt("bangumi_mode", value.coerceIn(0, 2)).apply() }
    var bangumiProxy: String
        get() = prefs.getString("bangumi_proxy", "").orEmpty()
        set(value) { prefs.edit().putString("bangumi_proxy", value.trim()).apply() }
    var imageAcceleration: Boolean
        get() = prefs.getBoolean("bangumi_images", true)
        set(value) { prefs.edit().putBoolean("bangumi_images", value).apply() }

    fun query(selection: CalendarSelection, mode: String): CalendarQuery = try {
        val obj = JsonParser.parseString(prefs.getString("query_${selection.id}_$mode", "{}")).asJsonObject
        CalendarQuery(obj.get("genre")?.asString.orEmpty(), obj.get("country")?.asString.orEmpty().takeIf { it.matches(Regex("[A-Z]{2}")) }.orEmpty(),
            obj.get("year")?.asInt ?: 0, (obj.get("rating")?.asInt ?: 0).coerceIn(0, 10),
            CalendarSort.entries.firstOrNull { it.name == obj.get("sort")?.asString } ?: CalendarSort.HEAT,
            obj.get("ascending")?.asBoolean ?: false)
    } catch (_: RuntimeException) { CalendarQuery() }

    fun saveQuery(selection: CalendarSelection, mode: String, query: CalendarQuery) {
        val obj = JsonObject().apply {
            addProperty("genre", query.genre); addProperty("country", query.country); addProperty("year", query.year)
            addProperty("rating", query.minimumRating); addProperty("sort", query.sort.name); addProperty("ascending", query.ascending)
        }
        prefs.edit().putString("query_${selection.id}_$mode", obj.toString()).apply()
    }
}
