package com.fongmi.android.tv.ui.activity

import com.fongmi.android.tv.bean.Vod
import com.fongmi.android.tv.ui.activity.LibraryFolderBrowser.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFolderPageTest {
    @Test fun declaredPageCountKeepsLaterFilesReachableAcrossEmptyAndDuplicatePages() {
        val firstFile = Vod()
        val first = Page(emptyMap(), mapOf("file1" to firstFile), 1, 4)
        val duplicate = Page(first.entries, mapOf("file1" to Vod()), 2, 4)
        val empty = Page(duplicate.entries, emptyMap(), 3, 4)
        val last = Page(empty.entries, mapOf("file2" to Vod()), 4, 4)

        for (page in listOf(duplicate, empty)) {
            assertTrue(page.more)
            assertEquals("folderMore", page.focusAfterLoad())
            assertSame(firstFile, page.entries["file1"])
        }
        assertEquals(listOf("file1", "file2"), last.entries.keys.toList())
        assertEquals("file2", last.focusAfterLoad())
        assertFalse(last.more)
    }

    @Test fun unknownPageCountStopsWhenNoNewFilesArrive() {
        val first = Page(emptyMap(), mapOf("file" to Vod()), 1, 0)
        val duplicate = Page(first.entries, mapOf("file" to Vod()), 2, 0)
        val empty = Page(emptyMap(), emptyMap(), 1, 0)

        assertTrue(first.more)
        assertFalse(duplicate.more)
        assertEquals("file", duplicate.focusAfterLoad())
        assertFalse(empty.more)
        assertEquals("folderBack", empty.focusAfterLoad())
    }
}
