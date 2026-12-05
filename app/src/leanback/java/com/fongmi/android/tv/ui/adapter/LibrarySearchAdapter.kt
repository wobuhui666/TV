package com.fongmi.android.tv.ui.adapter

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.LayoutInflater
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.fongmi.android.tv.R
import com.fongmi.android.tv.bean.Vod
import com.fongmi.android.tv.databinding.AdapterRexPosterBinding
import com.fongmi.android.tv.databinding.AdapterVodListBinding
import com.fongmi.android.tv.databinding.AdapterVodRectBinding
import com.fongmi.android.tv.source.LibraryIdentity
import com.fongmi.android.tv.source.LibrarySearchIndex
import com.fongmi.android.tv.ui.holder.VodRectHolder
import com.fongmi.android.tv.ui.presenter.VodPresenter
import com.fongmi.android.tv.ui.custom.JetStreamAnimator
import com.fongmi.android.tv.ui.custom.JetStreamNativeSectionHeaderView
import com.fongmi.android.tv.ui.custom.LibraryViews
import com.fongmi.android.tv.ui.custom.PosterTitleMarquee
import com.fongmi.android.tv.utils.ImgUtil

/** Search recycles artwork and text; arriving sources never inflate the entire result set. */
class LibrarySearchAdapter(private val width: Int, private val open: OnOpenListener) :
    ListAdapter<LibrarySearchAdapter.Row, RecyclerView.ViewHolder>(DIFF) {

    fun interface OnOpenListener { fun open(item: Vod) }

    data class Row(val key: String, val item: Vod?, val resources: List<Vod> = emptyList(),
                   val source: Boolean = false, val heading: String = "") {
        val header: Boolean get() = item == null
        val navigation = item?.isAction == true
        val display = item?.let { listOf(it.name, it.year, it.pic, it.siteName, it.remarks) }
        val resourceKeys = resources.map(LibraryIdentity::sourceKey)
    }

    var createdCards = 0
        private set
    private val stableIds = mutableMapOf<String, Long>()
    private var nextId = 0L
    private val sourceClick = object : VodPresenter.OnClickListener {
        override fun onItemClick(item: Vod) = open.open(item)
        override fun onLongClick(item: Vod) = false
    }

    init { setHasStableIds(true) }

    override fun getItemId(position: Int): Long = stableIds.getOrPut(getItem(position).key) { nextId++ }

    fun clearRows() {
        submitList(null)
        stableIds.clear()
    }

    fun rows(snapshot: LibrarySearchIndex.Snapshot, siteOrder: List<String>): List<Row> = buildList {
        snapshot.works().forEach { add(Row("work:" + it.item().id, it.item(), it.resources())) }
        val sites = snapshot.supplements().groupBy(Vod::getSiteKey)
        if (sites.isNotEmpty()) add(Row(SUPPLEMENTS, null))
        for (site in (siteOrder.asSequence() + sites.keys.asSequence()).distinct()) {
            val items = sites[site] ?: continue
            add(Row(siteKey(site), null, heading = items.first().siteName.ifBlank { site }))
            items.forEach { add(Row("source:" + LibraryIdentity.sourceKey(it), it, source = true)) }
        }
    }

    fun submitRows(rows: List<Row>, recycler: RecyclerView, complete: Runnable) {
        val focused = recycler.focusedChild?.let(recycler::getChildViewHolder)?.let(::rowOf)
        // Preserve a selected source when later metadata attaches it to a work.
        val retained = focused?.takeIf { source ->
            source.source && rows.none { it.key == source.key } &&
                rows.any { source.key.removePrefix("source:") in it.resourceKeys }
        }
        val next = if (retained == null) rows else rows.toMutableList().apply {
            val headerKey = siteKey(requireNotNull(retained.item).siteKey)
            val oldHeader = currentList.indexOfFirst { it.key == headerKey }
            var header = indexOfFirst { it.key == headerKey }
            if (header < 0 && oldHeader >= 0) {
                if (none { it.key == SUPPLEMENTS }) add(Row(SUPPLEMENTS, null))
                val nextSite = currentList.asSequence().drop(oldHeader + 1)
                    .filter(Row::header).map { candidate -> indexOfFirst { it.key == candidate.key } }
                    .firstOrNull { it >= 0 }
                header = nextSite ?: size
                add(header, currentList[oldHeader])
            }
            val oldPosition = currentList.indexOfFirst { it.key == retained.key }
            val groupEnd = (header + 1 until size).firstOrNull { get(it).header } ?: size
            add((header + (oldPosition - oldHeader).coerceAtLeast(1)).coerceAtMost(groupEnd), retained)
        }
        submitList(next) {
            preserveSourceScroll(recycler)
            complete.run()
        }
    }

    private fun preserveSourceScroll(recycler: RecyclerView) {
        val grid = recycler.layoutManager as? GridLayoutManager ?: return
        val anchor = recycler.focusedChild ?: grid.findViewByPosition(grid.findFirstVisibleItemPosition()) ?: return
        val holder = recycler.getChildViewHolder(anchor)
        val row = rowOf(holder) ?: return
        if (!row.source && !row.header) return
        val position = positionOf(row.key)
        if (position < 0 || position == holder.layoutPosition) return
        val bounds = Rect()
        grid.getDecoratedBoundsWithMargins(anchor, bounds)
        grid.scrollToPositionWithOffset(position, bounds.top - recycler.paddingTop)
    }

    private fun rowOf(holder: RecyclerView.ViewHolder): Row? = when (holder) {
        is CardHolder -> holder.row
        is NavigationHolder -> holder.row
        is SourceHolder -> holder.row
        is HeaderHolder -> holder.row
        else -> null
    }

    private fun siteKey(site: String) = "source-site:$site"

    fun fullSpan(position: Int): Boolean = currentList.getOrNull(position)?.let { it.header || it.navigation } == true

    fun isHeader(position: Int): Boolean = currentList.getOrNull(position)?.header == true

    fun firstCardPosition(): Int = currentList.indexOfFirst { !it.header }

    fun sourceSections(): List<Row> = currentList.filter { it.key.startsWith("source-site:") }

    fun keyAt(position: Int): String? = currentList.getOrNull(position)?.key

    fun positionOf(key: String): Int = currentList.indexOfFirst { it.key == key }

    override fun getItemViewType(position: Int): Int = getItem(position).let {
        when {
            it.header -> 1
            it.navigation -> 2
            it.source -> 3
            else -> 0
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == 1) return HeaderHolder(JetStreamNativeSectionHeaderView(parent.context).apply {
            layoutParams = RecyclerView.LayoutParams(-1, -2)
        })
        if (viewType == 2) {
            val binding = AdapterVodListBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            binding.root.layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = LibraryViews.dp(8) }
            PosterTitleMarquee.bind(binding.name)
            return NavigationHolder(binding).also { holder ->
                binding.root.setOnClickListener { holder.row?.item?.let(open::open) }
            }
        }
        if (viewType == 3) {
            val binding = AdapterVodRectBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            val cardWidth = LibraryViews.dp(width)
            binding.root.layoutParams = RecyclerView.LayoutParams(cardWidth, -2).apply { bottomMargin = LibraryViews.dp(18) }
            createdCards++
            return SourceHolder(VodRectHolder(binding, sourceClick).size(intArrayOf(cardWidth, Math.round(cardWidth / 0.75f))))
        }
        val binding = AdapterRexPosterBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        binding.poster.layoutParams = binding.poster.layoutParams.apply {
            height = LibraryViews.dp(this@LibrarySearchAdapter.width) * 3 / 2
        }
        binding.root.layoutParams = RecyclerView.LayoutParams(LibraryViews.dp(width), -2).apply {
            bottomMargin = LibraryViews.dp(18)
        }
        createdCards++
        return CardHolder(binding).also { holder ->
            binding.root.setOnClickListener {
                val row = holder.row ?: return@setOnClickListener
                val item = row.item ?: return@setOnClickListener
                if (!row.source) item.setSourceCandidates(ArrayList(row.resources))
                open.open(item)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (holder is HeaderHolder) {
            val row = getItem(position)
            holder.row = row
            if (row.key == SUPPLEMENTS) holder.label.setText(R.string.library_source_supplement)
            else holder.label.setText(row.heading)
            return
        }
        if (holder is SourceHolder) {
            val row = getItem(position)
            holder.row = row
            holder.poster.initView(requireNotNull(row.item))
            return
        }
        if (holder is NavigationHolder) {
            val row = getItem(position)
            val previous = holder.row
            holder.row = row
            val item = row.item ?: return
            val metadata = sourceMetadata(item)
            holder.binding.name.text = item.name
            holder.binding.remark.text = metadata
            holder.binding.remark.visibility = if (metadata.isEmpty()) View.GONE else View.VISIBLE
            holder.itemView.contentDescription = listOf(item.name, metadata).filter(String::isNotBlank).joinToString(" · ")
            if (previous?.key != row.key || previous?.display?.get(2) != row.display?.get(2)) {
                if (item.pic.isBlank()) {
                    ImgUtil.clear(holder.binding.image)
                    holder.binding.image.setImageResource(R.drawable.ic_folder)
                } else ImgUtil.loadArtwork(item.name, item.pic, holder.binding.image, null)
            }
            return
        }
        if (holder !is CardHolder) return
        val row = getItem(position)
        val previous = holder.row
        holder.row = row
        val item = row.item ?: return
        val metadata = listOf(item.year, resourceStatus(holder, row)).filter(String::isNotBlank).joinToString(" · ")
        if (holder.binding.name.text.toString() != item.name) holder.binding.name.text = item.name
        if (holder.binding.meta.text.toString() != metadata) holder.binding.meta.text = metadata
        holder.binding.meta.visibility = if (metadata.isEmpty()) View.INVISIBLE else View.VISIBLE
        holder.itemView.contentDescription = listOf(item.name, metadata).filter(String::isNotBlank).joinToString(" · ")
        if (previous?.key != row.key || previous?.display?.get(2) != row.display?.get(2)) {
            ImgUtil.loadArtwork(item.name, item.pic, holder.binding.image, null)
        }
    }

    private fun sourceMetadata(item: Vod): String = listOf(item.siteName, item.remarks).filter(String::isNotBlank).joinToString(" · ")

    private fun resourceStatus(holder: CardHolder, row: Row): String = holder.itemView.context.run {
        if (row.resources.isNotEmpty()) getString(R.string.library_search_resource_count, row.resources.size)
        else ""
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is CardHolder) {
            ImgUtil.clear(holder.binding.image)
            JetStreamAnimator.reset(holder.itemView)
            holder.row = null
        } else if (holder is SourceHolder) {
            holder.poster.unbind()
            JetStreamAnimator.reset(holder.itemView)
            holder.row = null
        } else if (holder is NavigationHolder) {
            ImgUtil.clear(holder.binding.image)
            JetStreamAnimator.reset(holder.itemView)
            holder.row = null
        }
        super.onViewRecycled(holder)
    }

    private class HeaderHolder(val label: JetStreamNativeSectionHeaderView) : RecyclerView.ViewHolder(label) {
        var row: Row? = null
    }
    private class CardHolder(val binding: AdapterRexPosterBinding) : RecyclerView.ViewHolder(binding.root) {
        var row: Row? = null
    }
    private class NavigationHolder(val binding: AdapterVodListBinding) : RecyclerView.ViewHolder(binding.root) {
        var row: Row? = null
    }
    private class SourceHolder(val poster: VodRectHolder) : RecyclerView.ViewHolder(poster.view) {
        var row: Row? = null
    }

    companion object {
        private const val SUPPLEMENTS = "source-supplements"
        private val DIFF = object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(old: Row, new: Row) = old.key == new.key
            // These immutable List<String> snapshots have value equality; no Vod identity comparison.
            @android.annotation.SuppressLint("DiffUtilEquals")
            override fun areContentsTheSame(old: Row, new: Row) = old.display == new.display &&
                old.resourceKeys == new.resourceKeys && old.source == new.source && old.navigation == new.navigation &&
                old.heading == new.heading
        }
    }
}
