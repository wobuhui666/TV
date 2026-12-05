package com.fongmi.android.tv.calendar

import com.fongmi.android.tv.bean.DiscoverMediaKey
import com.fongmi.android.tv.bean.Keep
import com.fongmi.android.tv.event.RefreshEvent

/** Uses the existing favorites table and backup format, including native calendar identities. */
object CalendarLocalFollows {
    private val native = Regex("^(bangumi:subject|trakt:show):([1-9][0-9]*)$")
    @JvmStatic fun nativeProvider(key: String?): CalendarProvider? {
        val match = native.matchEntire(key.orEmpty()) ?: return null
        if (match.groupValues[2].toLongOrNull() == null) return null
        return if (match.groupValues[1] == "bangumi:subject") CalendarProvider.BANGUMI else CalendarProvider.TRAKT
    }
    internal fun nativeId(key: String): Long? = if (nativeProvider(key) == null) null else key.substringAfterLast(':').toLongOrNull()

    fun matching(entry: AiringCalendarEntry): List<Keep> = Keep.getVodAndDiscover().filter {
        it.mediaRef == entry.media.id || it.type == Keep.TYPE_DISCOVER && it.key == entry.media.id
    }

    fun setFollowing(entry: AiringCalendarEntry, following: Boolean) {
        require(DiscoverMediaKey.parse(entry.media.id)?.isMovie == false || nativeProvider(entry.media.id) != null) { "Invalid local calendar identity" }
        val matches = matching(entry)
        if (!following) matches.forEach { it.delete() }
        else if (matches.isEmpty()) Keep().apply {
            key = entry.media.id; mediaRef = entry.media.id; type = Keep.TYPE_DISCOVER; cid = 0
            vodName = entry.media.name; vodPic = entry.media.pic
            siteName = entry.provider.name; createTime = System.currentTimeMillis()
            save()
        }
        RefreshEvent.keep()
    }
}
