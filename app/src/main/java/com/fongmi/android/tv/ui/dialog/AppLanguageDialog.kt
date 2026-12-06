package com.fongmi.android.tv.ui.dialog

import android.content.Context
import com.fongmi.android.tv.R
import com.fongmi.android.tv.setting.AppLanguage
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.function.Consumer

object AppLanguageDialog {
    @JvmStatic
    fun value(context: Context): String = context.getString(AppLanguage.current(context).label)

    @JvmStatic
    fun show(context: Context, onChanged: Consumer<String>) {
        val current = AppLanguage.current(context)
        val choices = AppLanguage.entries.map { context.getString(it.label) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.setting_app_language)
            .setSingleChoiceItems(choices, current.ordinal) { dialog, index ->
                dialog.dismiss()
                val selected = AppLanguage.entries[index]
                if (selected != current) {
                    selected.apply(context)
                    onChanged.accept(context.getString(selected.label))
                }
            }
            .show()
    }
}
