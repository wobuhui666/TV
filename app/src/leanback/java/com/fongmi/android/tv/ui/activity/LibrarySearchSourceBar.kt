package com.fongmi.android.tv.ui.activity

import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.fongmi.android.tv.R
import com.fongmi.android.tv.databinding.AdapterTypeBinding
import com.fongmi.android.tv.ui.adapter.LibrarySearchAdapter
import com.fongmi.android.tv.ui.custom.JetStreamHorizontalGridView
import com.fongmi.android.tv.ui.custom.JetStreamRoundTypeView
import com.fongmi.android.tv.ui.custom.LibraryViews
import com.fongmi.android.tv.ui.theme.JetStreamPalette

internal class LibrarySearchSourceBar(
    private val view: JetStreamHorizontalGridView,
    private val results: RecyclerView,
    private val grid: GridLayoutManager,
    private val changeSite: Listener
) {
    fun interface Listener { fun select(site: String) }

    private data class SiteTab(val key: String, val label: String, val selected: Boolean)

    private var anchor = RecyclerView.NO_POSITION
    private val tabs = Tabs()
    private val clipBounds = Rect()
    private var clippedHeight = 0
    private val applyFocused = Runnable {
        if (view.isShown && view.hasWindowFocus()) focusedSite()?.let(changeSite::select)
    }

    init {
        view.setRowHeight(ViewGroup.LayoutParams.WRAP_CONTENT)
        view.setHorizontalSpacing(LibraryViews.dp(8))
        view.itemAnimator = null
        view.adapter = tabs
        LibraryViews.bindAppearance(view) {
            view.setBackgroundColor(JetStreamPalette.resolveColor(view.context, R.color.jetstream_background))
        }
    }

    fun show(groups: List<LibrarySearchAdapter.SourceGroup>, selected: String, position: Int) {
        anchor = position
        val next = if (groups.isEmpty()) emptyList() else listOf(SiteTab("", view.context.getString(R.string.all), selected.isEmpty())) +
            groups.map { SiteTab(it.key, it.label, it.key == selected) }
        if (next != tabs.currentList) tabs.submitList(next)
        if (position == RecyclerView.NO_POSITION) updatePosition()
    }

    fun updatePosition() {
        val first = grid.findFirstVisibleItemPosition()
        val viewportTop = results.paddingTop
        val top = if (anchor >= 0) grid.findViewByPosition(anchor)?.let(grid::getDecoratedTop) else null
        val passed = first != RecyclerView.NO_POSITION && first > anchor
        val visible = anchor >= 0 && (passed || top != null && top < results.height)
        view.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        val pinned = visible && (passed || top != null && top <= viewportTop)
        if (visible) view.translationY = (if (pinned) viewportTop else requireNotNull(top)).toFloat()
        val clip = if (pinned) viewportTop + view.height else 0
        if (clippedHeight != clip || clip > 0 && (clipBounds.right != results.width || clipBounds.bottom != results.height)) {
            clippedHeight = clip
            clipBounds.set(0, clip, results.width, results.height)
            results.clipBounds = if (clip == 0) null else clipBounds
        }
    }

    fun visibleTop(): Int = maxOf(results.paddingTop, clippedHeight)

    fun isFullyVisible(): Boolean = view.isShown && view.height > 0 && view.translationY + view.height <= results.height

    fun focus(site: String): Boolean {
        val position = tabs.currentList.indexOfFirst { it.key == site }
        if (!isFullyVisible() || position < 0) return false
        val child = view.findViewHolderForAdapterPosition(position)?.itemView
        if (child != null) return child.requestFocus()
        view.setSelectedPosition(position)
        return false
    }

    fun focusedSite(): String? = view.focusedChild?.tag as? String

    fun cancelPendingSelection() { view.removeCallbacks(applyFocused) }

    private inner class Tabs : ListAdapter<SiteTab, TabHolder>(object : DiffUtil.ItemCallback<SiteTab>() {
        override fun areItemsTheSame(oldItem: SiteTab, newItem: SiteTab) = oldItem.key == newItem.key
        override fun areContentsTheSame(oldItem: SiteTab, newItem: SiteTab) = oldItem == newItem
    }) {
        private val ids = HashMap<String, Long>()

        init { setHasStableIds(true) }

        override fun getItemId(position: Int): Long = ids.getOrPut(getItem(position).key) { ids.size.toLong() }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TabHolder {
            val label = AdapterTypeBinding.inflate(LayoutInflater.from(parent.context), parent, false).root
            label.setOnFocusChangeListener { _, focused ->
                cancelPendingSelection()
                if (focused) view.postDelayed(applyFocused, 100)
            }
            label.setOnClickListener {
                cancelPendingSelection()
                (label.tag as? String)?.let(changeSite::select)
            }
            return TabHolder(label)
        }

        override fun onBindViewHolder(holder: TabHolder, position: Int) {
            val tab = getItem(position)
            holder.label.text = tab.label
            holder.label.contentDescription = tab.label
            holder.label.tag = tab.key
            holder.label.isSelected = tab.selected
        }
    }

    private class TabHolder(val label: JetStreamRoundTypeView) : RecyclerView.ViewHolder(label)
}
