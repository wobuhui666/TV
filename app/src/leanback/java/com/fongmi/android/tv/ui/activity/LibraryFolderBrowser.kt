package com.fongmi.android.tv.ui.activity

import com.fongmi.android.tv.App
import com.fongmi.android.tv.Constant
import com.fongmi.android.tv.api.SiteApi
import com.fongmi.android.tv.api.config.VodConfig
import com.fongmi.android.tv.bean.Cache
import com.fongmi.android.tv.bean.Result
import com.fongmi.android.tv.bean.Site
import com.fongmi.android.tv.bean.Vod
import com.fongmi.android.tv.source.LibraryIdentity
import com.fongmi.android.tv.ui.library.LibraryDetailFolder
import com.fongmi.android.tv.ui.library.LibraryDetailItem
import com.fongmi.android.tv.utils.Task
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.MoreExecutors
import java.util.concurrent.Future

/** Shows the same provider pages as the classic directory, one explicitly opened level at a time. */
internal class LibraryFolderBrowser(private val changed: Listener) {
    fun interface Listener { fun onChanged(focus: String?) }

    private data class Key(val site: String, val id: String, val filters: Map<String, String>)
    private data class Level(val key: Key, val title: String, val parentFocus: String)
    internal class Page(previous: Map<String, Vod>, incoming: Map<String, Vod>, val number: Int, pageCount: Int) {
        val entries = LinkedHashMap(previous)
        private val firstAdded = incoming.keys.firstOrNull { it !in previous }
        val more = if (pageCount == 0) firstAdded != null else number < pageCount

        init {
            for ((key, item) in incoming) entries.putIfAbsent(key, item)
        }

        fun focusAfterLoad(): String = when {
            firstAdded != null -> firstAdded
            more -> "folderMore"
            else -> entries.keys.firstOrNull() ?: "folderBack"
        }
    }

    private val path = ArrayList<Level>()
    private val cache = LinkedHashMap<Key, Page>(16, 0.75f, true)
    private val sites = HashMap<String, Site>()
    private var configId = VodConfig.getCid()
    private var pending: Future<*>? = null
    private var request = 0
    private var loading = false
    private var failed = false

    fun isOpen(): Boolean = path.isNotEmpty()

    fun ownerKey(): String? = path.firstOrNull()?.parentFocus

    fun item(key: String): Vod? = path.lastOrNull()?.let { cache[it.key]?.entries?.get(key) }

    fun state(): LibraryDetailFolder? {
        val level = path.lastOrNull() ?: return null
        val page = cache[level.key]
        val rows = page?.entries?.map { (key, item) ->
            LibraryDetailItem(key, item.name, item.remarks, image = item.pic)
        }.orEmpty()
        return LibraryDetailFolder(level.title, rows, loading, failed, page?.more == true)
    }

    fun open(folder: Vod, owner: String) {
        if (ownerKey() == owner) {
            dismiss(true)
            return
        }
        dismiss(false)
        val site = VodConfig.get().getSite(folder.siteKey)
        if (site.isEmpty) return
        if (configId != VodConfig.getCid()) {
            cache.clear()
            sites.clear()
            configId = VodConfig.getCid()
        }
        if (sites.put(site.key, site) !== site) cache.keys.removeAll { it.site == site.key }
        // Classic folders use these same saved initial category filters.
        val filters = Cache.get(Result.folder(folder).types.first()).mapNotNull { filter ->
            filter.init?.let { filter.key to it }
        }.toMap()
        enter(Level(Key(site.key, folder.id, filters), folder.name, owner))
    }

    fun openChild(folder: Vod, owner: String) {
        val parent = path.lastOrNull() ?: return
        val key = parent.key.copy(id = folder.id)
        if (folder.id.isBlank() || path.any { it.key == key }) return
        enter(Level(key, folder.name, owner))
    }

    private fun enter(level: Level) {
        cancel()
        path.add(level)
        if (cache.containsKey(level.key)) changed.onChanged(cache[level.key]?.entries?.keys?.firstOrNull() ?: "folderBack")
        else load()
    }

    fun back() {
        if (!isOpen()) return
        cancel()
        val previous = path.removeAt(path.lastIndex)
        changed.onChanged(previous.parentFocus)
        if (isOpen() && !cache.containsKey(path.last().key)) load()
    }

    fun dismiss(restore: Boolean) {
        val owner = ownerKey() ?: return
        cancel()
        path.clear()
        changed.onChanged(owner.takeIf { restore })
    }

    fun close() {
        cancel()
        path.clear()
        cache.clear()
    }

    private fun cancel() {
        request++
        pending?.cancel(true)
        pending = null
        loading = false
        failed = false
    }

    fun load() {
        val level = path.lastOrNull() ?: return
        val page = cache[level.key]
        if (loading || (page != null && !page.more)) return
        val site = sites[level.key.site] ?: return
        if (!currentSite(site)) return
        val next = (page?.number ?: 0) + 1
        val ticket = ++request
        loading = true
        failed = false
        changed.onChanged(null)
        val task = Task.submit({
            val result = SiteApi.categoryContent(site.key, level.key.id, next.toString(), true, HashMap(level.key.filters))
            check(result.list.isNotEmpty() || result.msg.isEmpty())
            val entries = LinkedHashMap<String, Vod>()
            for (item in result.list.filterNotNull()) {
                if (item.id.isBlank() && !item.isAction) continue
                item.site = site
                entries.putIfAbsent(LibraryIdentity.folderItemKey(item), item)
            }
            entries to result.pageCount
        }, Constant.TIMEOUT_VOD, true)
        pending = task
        Futures.addCallback(task, Task.callback({ (entries, pageCount) ->
            App.post {
                if (ticket != request || !currentSite(site)) return@post
                pending = null
                loading = false
                val loaded = Page(page?.entries.orEmpty(), entries, next, pageCount)
                cache[level.key] = loaded
                if (cache.size > 24) cache.remove(cache.keys.first())
                changed.onChanged(loaded.focusAfterLoad())
            }
        }, {
            App.post {
                if (ticket != request || !currentSite(site)) return@post
                pending = null
                loading = false
                failed = true
                changed.onChanged("folderRetry")
            }
        }), MoreExecutors.directExecutor())
    }

    private fun currentSite(site: Site): Boolean =
        configId == VodConfig.getCid() && VodConfig.get().getSite(site.key) === site
}
