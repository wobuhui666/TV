package com.fongmi.android.tv.ui.dialog

import android.content.Context
import com.fongmi.android.tv.R
import com.fongmi.android.tv.setting.Setting
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.function.Consumer

object CommunitySkipDialog {
    private val options = intArrayOf(R.string.player_skip_auto, R.string.player_skip_manual, R.string.setting_off)

    private fun selected() = when {
        !Setting.isCommunitySkipEnabled() -> 2
        Setting.isCommunitySkipManual() -> 1
        else -> 0
    }

    @JvmStatic
    fun value(context: Context): String = context.getString(options[selected()])

    @JvmStatic
    fun show(context: Context, onChanged: Consumer<String>) {
        val labels = options.map { context.getString(it) }.toTypedArray()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.player_community_skip)
            .setSingleChoiceItems(labels, selected()) { dialog, index ->
                Setting.putCommunitySkipManual(index == 1)
                Setting.putCommunitySkipEnabled(index != 2)
                onChanged.accept(labels[index])
                dialog.dismiss()
            }
            .show()
    }
}
