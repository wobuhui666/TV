package com.fongmi.android.tv.ui.calendar

import android.app.Activity
import android.widget.EditText
import com.fongmi.android.tv.R
import com.fongmi.android.tv.calendar.*
import com.fongmi.android.tv.ui.custom.JetStreamDialogDecor
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

internal class CalendarBrowserDialogs(private val activity: Activity,
    private val accounts: (CalendarProvider) -> Unit, private val changed: (Boolean) -> Unit) {
    private fun text(id: Int) = activity.getString(id)
    private fun choices(title: Int, labels: List<String>, selected: Int, pick: (Int) -> Unit) {
        val dialog = MaterialAlertDialogBuilder(activity).setTitle(title)
            .setNegativeButton(R.string.dialog_negative, null)
            .setSingleChoiceItems(labels.toTypedArray(), selected) { choice, index ->
                choice.dismiss()
                pick(index)
            }.show()
        JetStreamDialogDecor.tintButtons(dialog)
    }

    fun settings() {
        val labels = listOf(text(R.string.calendar_default_mode) + ": " +
            text(if (CalendarPreferences.defaultMode == "following") R.string.calendar_following else R.string.calendar_public),
            text(R.string.calendar_save_targets), text(R.string.calendar_bangumi_connection),
            text(R.string.calendar_bangumi_images) + ": " + text(if (CalendarPreferences.imageAcceleration) R.string.calendar_on else R.string.calendar_off),
            "Trakt · ${text(R.string.calendar_account)}", "Bangumi · ${text(R.string.calendar_account)}")
        JetStreamDialogDecor.tintButtons(MaterialAlertDialogBuilder(activity).setTitle(R.string.calendar_settings)
            .setItems(labels.toTypedArray()) { _, index -> when (index) {
                0 -> defaultMode()
                1 -> targets()
                2 -> connection()
                3 -> { CalendarPreferences.imageAcceleration = !CalendarPreferences.imageAcceleration; changed(false) }
                4 -> accounts(CalendarProvider.TRAKT)
                5 -> accounts(CalendarProvider.BANGUMI)
            } }.setNegativeButton(R.string.dialog_negative, null).show())
    }

    private fun defaultMode() = choices(R.string.calendar_default_mode,
        listOf(text(R.string.calendar_public), text(R.string.calendar_following)),
        if (CalendarPreferences.defaultMode == "following") 1 else 0) { index ->
        CalendarPreferences.defaultMode = if (index == 1) "following" else "public"
    }

    private fun targets() {
        val targets = CalendarFollowTarget.entries
        val checked = targets.map { it in CalendarPreferences.targets }.toBooleanArray()
        val dialog = MaterialAlertDialogBuilder(activity).setTitle(R.string.calendar_save_targets)
            .setMultiChoiceItems(arrayOf(text(R.string.calendar_local), "Trakt", "Bangumi"), checked) { _, index, value -> checked[index] = value }
            .setNeutralButton(R.string.calendar_select_all) { _, _ -> CalendarPreferences.targets = targets.toSet(); changed(false) }
            .setPositiveButton(R.string.dialog_positive, null)
            .setNegativeButton(R.string.dialog_negative, null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (checked.none { it }) com.fongmi.android.tv.utils.Notify.show(R.string.calendar_select_target)
                else {
                    CalendarPreferences.targets = targets.filterIndexed { index, _ -> checked[index] }.toSet()
                    dialog.dismiss(); changed(false)
                }
            }
        }
        dialog.show(); JetStreamDialogDecor.tintButtons(dialog)
    }

    private fun connection() = choices(R.string.calendar_bangumi_connection,
        listOf(text(R.string.calendar_default_mirror), text(R.string.calendar_direct), text(R.string.calendar_custom_proxy)), CalendarPreferences.bangumiMode) { index ->
        if (index != 2) { CalendarPreferences.bangumiMode = index; changed(true) }
        else {
            val input = EditText(activity).apply { setSingleLine(); setText(CalendarPreferences.bangumiProxy); hint = "https://example.com/" }
            val dialog = MaterialAlertDialogBuilder(activity).setTitle(R.string.calendar_custom_proxy).setView(input)
                .setPositiveButton(R.string.dialog_positive, null).setNegativeButton(R.string.dialog_negative, null).create()
            dialog.setOnShowListener {
                dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    val root = BangumiNetwork.root(input.text.toString())
                    if (root == null) input.error = text(R.string.calendar_invalid_proxy)
                    else { CalendarPreferences.bangumiProxy = root.toString(); CalendarPreferences.bangumiMode = 2; dialog.dismiss(); changed(true) }
                }
            }
            dialog.show(); JetStreamDialogDecor.tintButtons(dialog)
        }
    }

    fun filters(selection: CalendarSelection, mode: String, entries: List<AiringCalendarEntry>) {
        val query = CalendarPreferences.query(selection, mode)
        fun save(value: CalendarQuery) { CalendarPreferences.saveQuery(selection, mode, value); changed(false) }
        val all = text(R.string.calendar_all)
        val labels = listOf(
            text(R.string.calendar_filter_genre) + ": " + query.genre.ifBlank { all },
            text(R.string.calendar_filter_country) + ": " + query.country.takeIf(String::isNotBlank)?.let { Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.getDefault()) }.orEmpty().ifBlank { all },
            text(R.string.calendar_filter_year) + ": " + query.year.takeIf { it > 0 }?.toString().orEmpty().ifBlank { all },
            text(R.string.calendar_filter_rating) + ": " + query.minimumRating.takeIf { it > 0 }?.let { "$it+" }.orEmpty().ifBlank { all },
            text(R.string.calendar_sort) + ": " + text(sortLabel(query.sort)),
            text(if (query.ascending) R.string.calendar_ascending else R.string.calendar_descending))
        JetStreamDialogDecor.tintButtons(MaterialAlertDialogBuilder(activity).setTitle(R.string.calendar_filters).setItems(labels.toTypedArray()) { _, index -> when (index) {
            0 -> {
                val values = listOf("") + (entries.flatMap { it.facts.genres } + query.genre + listOf("动画", "剧情", "喜剧", "动作冒险", "纪录", "悬疑", "真人秀", "脱口秀", "科幻奇幻", "新闻", "儿童", "家庭", "犯罪", "爱情", "战争政治", "西部", "肥皂剧")).filter(String::isNotBlank).distinct().sorted()
                choices(R.string.calendar_filter_genre, values.map { it.ifBlank { all } }, values.indexOf(query.genre)) { save(query.copy(genre = values[it])) }
            }
            1 -> {
                val values = listOf("") + (listOf("CN", "HK", "TW", "JP", "KR", "US", "GB", "FR", "DE", "CA", "AU", "IN", "TH", "ES", "IT", "RU", "BR") + entries.flatMap { it.facts.countries } + query.country).filter(String::isNotBlank).distinct()
                choices(R.string.calendar_filter_country, values.map { if (it.isBlank()) all else Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.getDefault()) }, values.indexOf(query.country)) { save(query.copy(country = values[it])) }
            }
            2 -> {
                val years = listOf(0) + (entries.mapNotNull { it.facts.premiere?.year } + query.year).filter { it > 0 }.distinct().sortedDescending()
                choices(R.string.calendar_filter_year, years.map { if (it == 0) all else it.toString() }, years.indexOf(query.year)) { save(query.copy(year = years[it])) }
            }
            3 -> {
                val values = listOf(0, 5, 6, 7, 8, 9)
                choices(R.string.calendar_filter_rating, values.map { if (it == 0) all else "$it+" }, values.indexOf(query.minimumRating)) { save(query.copy(minimumRating = values[it])) }
            }
            4 -> choices(R.string.calendar_sort, CalendarSort.entries.map { text(sortLabel(it)) }, query.sort.ordinal) { save(query.copy(sort = CalendarSort.entries[it], ascending = CalendarSort.entries[it] == CalendarSort.TITLE)) }
            5 -> save(query.copy(ascending = !query.ascending))
        } }.setNeutralButton(R.string.calendar_reset) { _, _ -> save(CalendarQuery()) }
            .setNegativeButton(R.string.dialog_negative, null).show())
    }

    private fun sortLabel(sort: CalendarSort) = when (sort) {
        CalendarSort.HEAT -> R.string.calendar_sort_heat
        CalendarSort.RATING -> R.string.calendar_sort_rating
        CalendarSort.PREMIERE -> R.string.calendar_sort_premiere
        CalendarSort.TITLE -> R.string.calendar_sort_title
    }
}
