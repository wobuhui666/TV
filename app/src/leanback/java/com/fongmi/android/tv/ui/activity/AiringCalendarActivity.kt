package com.fongmi.android.tv.ui.activity

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.viewbinding.ViewBinding
import com.fongmi.android.tv.App
import com.fongmi.android.tv.BuildConfig
import com.fongmi.android.tv.R
import com.fongmi.android.tv.api.TmdbLibraryApi
import com.fongmi.android.tv.bean.DiscoverMediaKey
import com.fongmi.android.tv.bean.Keep
import com.fongmi.android.tv.bean.LibraryMedia
import com.fongmi.android.tv.bean.Vod
import com.fongmi.android.tv.calendar.AiringCalendarEntry
import com.fongmi.android.tv.calendar.AiringCalendarRepository
import com.fongmi.android.tv.calendar.AiringCalendarResult
import com.fongmi.android.tv.calendar.CalendarAccountStore
import com.fongmi.android.tv.calendar.CalendarProvider
import com.fongmi.android.tv.calendar.*
import com.fongmi.android.tv.ui.calendar.CalendarBrowserDialogs
import com.fongmi.android.tv.utils.Notify
import com.fongmi.android.tv.databinding.ActivityAiringCalendarBinding
import com.fongmi.android.tv.event.RefreshEvent
import com.fongmi.android.tv.ui.base.BaseActivity
import com.fongmi.android.tv.ui.calendar.AiringCalendarDay
import com.fongmi.android.tv.ui.calendar.AiringCalendarItem
import com.fongmi.android.tv.ui.calendar.AiringCalendarPreview
import com.fongmi.android.tv.ui.calendar.AiringCalendarState
import com.fongmi.android.tv.ui.calendar.AiringCalendarView
import com.fongmi.android.tv.ui.calendar.CalendarAccountDialogs
import com.fongmi.android.tv.ui.custom.JetStreamDialogDecor
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Calendar facts describe broadcast schedules, independent of playable source availability. */
class AiringCalendarActivity : BaseActivity(), AiringCalendarView.Listener {
    companion object {
        @JvmStatic fun start(activity: Activity) {
            activity.startActivity(Intent(activity, AiringCalendarActivity::class.java))
        }

        private val WEEKDAYS = intArrayOf(R.string.calendar_monday, R.string.calendar_tuesday,
            R.string.calendar_wednesday, R.string.calendar_thursday, R.string.calendar_friday,
            R.string.calendar_saturday, R.string.calendar_sunday)
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("M/d", Locale.ROOT)
    }

    private lateinit var binding: ActivityAiringCalendarBinding
    private lateinit var repository: AiringCalendarRepository
    private lateinit var browser: CalendarBrowserRepository
    private lateinit var browserDialogs: CalendarBrowserDialogs
    private lateinit var followCoordinator: CalendarFollowCoordinator
    private var selection = CalendarSelection.ALL
    private var query = CalendarQuery()
    private var visibleLimit = 40
    private var writeResult: CalendarWriteResult? = null
    private val focusedDetails = mutableMapOf<String, AiringCalendarEntry>()
    private lateinit var accountDialogs: CalendarAccountDialogs
    private var provider = CalendarProvider.TMDB
    private var accountBusy = false
    private var mode = "public"
    private var today = LocalDate.now(AiringCalendarRepository.TIME_ZONE)
    private var selectedDate = today
    private var weekStart = AiringCalendarRepository.weekStart(today)
    private var result = AiringCalendarResult(emptyList(), false, false)
    private var rawResult = result
    private val displayWorker = java.util.concurrent.Executors.newSingleThreadExecutor { task -> Thread(task, "calendar-display").apply { isDaemon = true } }
    private val projection = CalendarProjection({ task -> displayWorker.execute(task) }, { task -> App.post(Runnable { task() }) })
    private var loadGeneration = 0
    private var keepGeneration = 0
    private var localKeeps = emptyList<Keep>()
    private var localFollowIds = emptySet<String>()
    private var savedTargets = CalendarPreferences.targets
    private var imageAcceleration = CalendarPreferences.imageAcceleration
    private var renderedEntries: List<AiringCalendarEntry>? = null
    private var renderedItems = emptyList<AiringCalendarItem>()
    private var renderedLimit = 0
    private var renderedImageAcceleration = true
    private var reloadOnResume = false
    private var resumed = false
    private var keepsDirty = false
    private var previewKey = ""
    private var enrichmentKey = ""
    private var preview = AiringCalendarPreview()
    private val openTag = Any()
    private var opening: AiringCalendarEntry? = null
    private val openTimeout = Runnable { finishOpening(null) }
    private val artworkTag = Any()
    private var artworkGeneration = 0
    private val logos = linkedMapOf<String, List<String>>()
    private val originalLanguages = linkedMapOf<String, String>()
    private val logoFallbacks = mutableSetOf<String>()
    private val failedLogos = mutableSetOf<String>()
    private var activeFallback: String? = null
    private var artworkTask: Runnable? = null

    override fun getBinding(): ViewBinding {
        binding = ActivityAiringCalendarBinding.inflate(layoutInflater)
        return binding
    }

    override fun customWall() = false

    override fun initView(savedInstanceState: Bundle?) {
        selection = CalendarSelection.fromId(savedInstanceState?.getString("provider") ?: CalendarPreferences.selection.id)
        provider = selection.provider ?: CalendarProvider.TMDB
        mode = savedInstanceState?.getString("mode")?.takeIf { it == "public" || it == "following" }
            ?: CalendarPreferences.defaultMode
        selectedDate = parseDate(savedInstanceState?.getString("date")) ?: today
        weekStart = AiringCalendarRepository.weekStart(selectedDate)
        binding.calendarRoot.setListener(this)
        accountDialogs = CalendarAccountDialogs(this, { sync ->
            if (sync) mode = "following"
            createRepository()
            load(sync)
        }, { busy -> accountBusy = busy || writeResult?.busy == true; render() })
        browserDialogs = CalendarBrowserDialogs(this, accountDialogs::show) { reload ->
            query = CalendarPreferences.query(selection, mode)
            savedTargets = CalendarPreferences.targets
            imageAcceleration = CalendarPreferences.imageAcceleration
            visibleLimit = 40
            if (reload) { createRepository(); load() } else projectResult(rawResult)
        }
        followCoordinator = CalendarFollowCoordinator { value ->
            writeResult = value
            accountBusy = value.busy
            render()
            if (!value.busy) {
                refreshKeeps()
                val message = value.targets.entries.joinToString(" · ") { (target, status) ->
                    targetName(target) + ": " + getString(when (status) {
                        CalendarWriteStatus.SAVED -> R.string.calendar_saved
                        CalendarWriteStatus.REMOVED -> R.string.calendar_removed
                        CalendarWriteStatus.DISCONNECTED -> R.string.calendar_connected_required
                        CalendarWriteStatus.NO_LINK -> R.string.calendar_no_link
                        CalendarWriteStatus.UNCHANGED -> R.string.calendar_kept_completed
                        else -> R.string.calendar_action_failed
                    })
                }
                if (value.targets.values.all { it == CalendarWriteStatus.SAVED || it == CalendarWriteStatus.REMOVED }) Notify.show(message)
                else JetStreamDialogDecor.tintButtons(MaterialAlertDialogBuilder(this).setTitle(R.string.calendar_save_targets)
                    .setMessage(message).apply {
                        if (CalendarWriteStatus.FAILED in value.targets.values) setPositiveButton(R.string.calendar_retry) { _, _ -> followCoordinator.retry() }
                    }.setNegativeButton(R.string.dialog_positive, null).show())
                if (mode == "following") load()
            }
        }
        createRepository()
        load()
        binding.calendarRoot.focusKey(savedInstanceState?.getString("focus") ?: "content")
    }

    private fun createRepository() {
        if (::repository.isInitialized) repository.close()
        repository = AiringCalendarRepository(BuildConfig.TMDB_API_KEY, 1) { }
        if (::browser.isInitialized) browser.close()
        browser = CalendarBrowserRepository(BuildConfig.TMDB_API_KEY, CalendarAccountStore.traktClientId, ::projectResult)
    }

    private fun projectResult(value: AiringCalendarResult) {
        rawResult = value
        projection.submit(value, selection == CalendarSelection.ALL, query, selectedDate) { projected ->
            if (!isFinishing && !isDestroyed) {
                val items = if (focusedDetails.isEmpty()) projected.items else projected.items.map { entry -> focusedDetails[entry.stableKey]?.let { detail ->
                    if (entry.provider == CalendarProvider.BANGUMI) entry.copy(media = detail.media)
                    else entry.copy(episodes = detail.episodes, episodeDetails = detail.episodeDetails)
                } ?: entry }
                acceptResult(projected.copy(items = items))
            }
        }
    }

    private fun refreshKeeps(done: (() -> Unit)? = null) {
        val ticket = keepGeneration
        displayWorker.execute {
            val keeps = Keep.getVodAndDiscover()
            val ids = keeps.flatMap { listOf(it.mediaRef, if (it.type == Keep.TYPE_DISCOVER) it.key else "") }.filter(String::isNotBlank).toSet()
            App.post {
                if (ticket == keepGeneration && !isFinishing && !isDestroyed) {
                    localKeeps = keeps; localFollowIds = ids
                    done?.invoke() ?: render()
                }
            }
        }
    }

    private fun isFollowing(entry: AiringCalendarEntry, target: CalendarFollowTarget): Boolean =
        if (target == CalendarFollowTarget.LOCAL) entry.media.id in localFollowIds
        else followCoordinator.followed(entry, target)

    private fun acceptResult(value: AiringCalendarResult) {
        if (!isFinishing && !isDestroyed) {
            if (value.loading && !result.loading) cancelArtwork()
            result = value
            val entries = selectedEntries()
            val retained = entries.firstOrNull { it.stableKey == previewKey }
            if (retained == null) setPreview(entries.firstOrNull())
            else if (enrichmentKey != retained.stableKey) setPreview(retained)
            else preview = previewFor(retained, metadataFor(retained))
            render()
            requestLogoFallback()
        }
    }

    override fun onAction(action: String, key: String) {
        if (opening != null && action != "logoFailed" && action != "loadMore") {
            if (action == "open" && key == opening?.stableKey) return
            cancelOpening()
        }
        when (action) {
            "provider" -> {
                val labels = arrayOf(getString(R.string.calendar_aggregate), "TMDB", "Trakt", "Bangumi")
                val dialog = MaterialAlertDialogBuilder(this).setTitle(R.string.calendar_provider)
                    .setNegativeButton(R.string.dialog_negative, null)
                    .setSingleChoiceItems(labels, selection.ordinal) { choice, index ->
                        choice.dismiss()
                        val next = CalendarSelection.entries[index]
                        if (next != selection) {
                            accountDialogs.cancel()
                            selection = next
                            provider = next.provider ?: CalendarProvider.TMDB
                            CalendarPreferences.selection = next
                            createRepository()
                            load()
                        }
                    }.show()
                JetStreamDialogDecor.tintButtons(dialog)
            }
            "account" -> if (selection.provider == CalendarProvider.TRAKT || selection.provider == CalendarProvider.BANGUMI) accountDialogs.show(provider) else browserDialogs.settings()
            "settings" -> browserDialogs.settings()
            "filters" -> browserDialogs.filters(selection, mode, rawResult.items)
            "follow" -> selectedEntries().firstOrNull { it.stableKey == previewKey }?.takeUnless { accountBusy }?.let { entry ->
                val followed = savedTargets.all { isFollowing(entry, it) }
                followCoordinator.apply(entry, !followed, savedTargets)
            }
            "unfollow" -> selectedEntries().firstOrNull { it.stableKey == previewKey }?.takeUnless { accountBusy }?.let {
                followCoordinator.apply(it, false, savedTargets)
            }
            "mode" -> if (key in listOf("public", "following") && key != mode) {
                mode = key
                load()
            }
            "date" -> parseDate(key)?.let { date ->
                if (date != selectedDate && AiringCalendarRepository.weekStart(date) == weekStart) {
                    selectedDate = date
                    setPreview(null)
                    if (mode == "public") load() else {
                        projectResult(rawResult)
                    }
                }
            }
            "week" -> {
                val shift = when (key) { "previous" -> -7L; "next" -> 7L; else -> return }
                selectedDate = selectedDate.plusDays(shift)
                weekStart = AiringCalendarRepository.weekStart(selectedDate)
                load()
            }
            "today" -> {
                today = LocalDate.now(AiringCalendarRepository.TIME_ZONE)
                selectedDate = today
                weekStart = AiringCalendarRepository.weekStart(today)
                load()
            }
            "keeps" -> KeepActivity.start(this)
            "retry" -> browser.retry()
            "loadMore" -> { visibleLimit += 40; render() }
            "open" -> selectedEntries().firstOrNull { it.stableKey == key }?.let { entry ->
                if (CalendarLocalFollows.nativeProvider(entry.media.id) == CalendarProvider.BANGUMI) openBangumi(entry)
                else if (entry.keep != null) LibraryNavigation.keep(this, entry.keep, null)
                else if (DiscoverMediaKey.parse(entry.media.id) == null) SearchActivity.start(this, entry.media.name)
                else LibraryNavigation.open(this, entry.media, null)
            }
            "logoFailed" -> if (key == previewKey) nextLogo()
        }
    }

    private fun openBangumi(entry: AiringCalendarEntry) {
        opening = entry
        render()
        binding.calendarRoot.postDelayed(openTimeout, 5_000)
        BangumiTmdbLookup.resolve(entry, { query, listener ->
            TmdbLibraryApi.searchAnimation(query, BuildConfig.TMDB_API_KEY, openTag, listener)
        }, ::finishOpening)
    }

    private fun finishOpening(match: Vod?) {
        val entry = opening ?: return
        cancelOpening()
        if (!resumed || isFinishing || isDestroyed || selectedEntries().none { it.stableKey == entry.stableKey }) return
        if (match != null) LibraryNavigation.open(this, match, null)
        else SearchActivity.start(this, entry.media.name)
    }

    private fun cancelOpening() {
        if (opening == null) return
        opening = null
        binding.calendarRoot.removeCallbacks(openTimeout)
        TmdbLibraryApi.cancel(openTag)
        if (resumed) render()
    }

    override fun onFocused(key: String) {
        if (opening != null && key != "item:${opening?.stableKey}") cancelOpening()
        if (key.startsWith("item:")) selectedEntries().firstOrNull { it.stableKey == key.removePrefix("item:") }?.let {
            if (it.stableKey != previewKey || enrichmentKey != it.stableKey) {
                setPreview(it)
                render()
            }
        }
    }

    private fun remoteFollowing() = mode == "following" && selection.provider in listOf(CalendarProvider.TRAKT, CalendarProvider.BANGUMI)

    private fun load(sync: Boolean = false) {
        if (!::browser.isInitialized) return
        cancelOpening()
        repository.cancel()
        browser.cancel()
        projection.cancel()
        val ticket = ++loadGeneration
        focusedDetails.clear()
        setPreview(null)
        query = CalendarPreferences.query(selection, mode)
        result = AiringCalendarResult(emptyList(), true, false)
        rawResult = result
        visibleLimit = 40
        keepsDirty = false
        render()
        if (mode == "public") {
            browser.loadPublic(selection, selectedDate)
            refreshKeeps()
        } else refreshKeeps {
            if (ticket == loadGeneration) browser.loadFollowing(selection, weekStart, localKeeps, BuildConfig.TMDB_API_KEY, sync)
        }
    }

    private fun selectedEntries() = result.items

    private fun cardItems(entries: List<AiringCalendarEntry>): List<AiringCalendarItem> {
        if (renderedEntries !== entries || renderedLimit != visibleLimit || renderedImageAcceleration != imageAcceleration) {
            renderedEntries = entries; renderedLimit = visibleLimit; renderedImageAcceleration = imageAcceleration
            renderedItems = entries.take(visibleLimit).map {
                AiringCalendarItem(it.stableKey, it.media.name, artwork(it.media.pic), episodeLabel(it), episodeStill(it), actualBackdrop(it))
            }
        }
        return renderedItems
    }

    private fun targetName(target: CalendarFollowTarget) = when (target) {
        CalendarFollowTarget.LOCAL -> getString(R.string.calendar_local)
        CalendarFollowTarget.TRAKT -> "Trakt"
        CalendarFollowTarget.BANGUMI -> "Bangumi"
    }

    private fun artwork(url: String) = BangumiNetwork.image(url, imageAcceleration)

    private fun render() {
        if (!::binding.isInitialized) return
        val entries = selectedEntries()
        val selected = entries.firstOrNull { it.stableKey == previewKey }
        val focusedIndex = entries.indexOfFirst { it.stableKey == previewKey }
        if (focusedIndex >= visibleLimit) visibleLimit = (focusedIndex / 40 + 1) * 40
        val connected = selection.provider?.let { it != CalendarProvider.TMDB && CalendarAccountStore.token(it) != null } == true
        val allFollowed = selected != null && ::followCoordinator.isInitialized && savedTargets.all { isFollowing(selected, it) }
        val anyFollowed = selected != null && ::followCoordinator.isInitialized && savedTargets.any { isFollowing(selected, it) }
        val end = weekStart.plusDays(6)
        val range = if (weekStart.year == end.year) {
            "${weekStart.format(DATE_FORMAT)} – ${end.format(DATE_FORMAT)}"
        } else {
            "${weekStart.year}/${weekStart.format(DATE_FORMAT)} – ${end.year}/${end.format(DATE_FORMAT)}"
        }
        binding.calendarRoot.submit(AiringCalendarState(
            mode = mode, weekStart = weekStart.toString(), selectedDate = selectedDate.toString(),
            weekLabel = range,
            days = (0..6).map { offset ->
                val date = weekStart.plusDays(offset.toLong())
                AiringCalendarDay(date.toString(), getString(WEEKDAYS[offset]), date == today,
                    date in result.knownUpdateDates)
            },
            items = cardItems(entries),
            // A rejected token is shown as a reconnect prompt; retrying the same token cannot help.
            preview = preview.copy(backdrop = artwork(preview.backdrop)), loading = result.loading, failed = result.failed,
            enriching = result.enriching || opening != null,
            hasKeeps = result.hasKeeps, hasMore = entries.size > visibleLimit,
            emptyMessage = getString(when {
                remoteFollowing() && !connected -> R.string.calendar_connected_required
                remoteFollowing() && result.unauthorized -> R.string.calendar_auth_failed
                mode == "public" && provider == CalendarProvider.TRAKT && CalendarAccountStore.traktClientId.isBlank() -> R.string.calendar_client_id_required
                mode == "public" && provider == CalendarProvider.BANGUMI && weekStart != AiringCalendarRepository.weekStart(today) -> R.string.calendar_weekly_scope
                remoteFollowing() && !result.hasKeeps -> R.string.calendar_account_follow_empty
                mode == "following" && !result.hasKeeps -> R.string.calendar_empty_following
                else -> R.string.calendar_empty_day
            }),
            todayDate = today.toString(), provider = selection.id,
            connected = connected, canFollow = selected != null,
            followingTitle = allFollowed, accountBusy = accountBusy,
            followLabel = getString(if (allFollowed) R.string.calendar_unfollow else if (anyFollowed) R.string.calendar_complete_follow else R.string.calendar_follow),
            canUnfollow = anyFollowed && !allFollowed,
            statusMessage = result.issues.entries.joinToString(" · ") { (source, reason) ->
                source.name + ": " + getString(when (reason) {
                    "limit" -> R.string.calendar_incomplete
                    "account" -> R.string.calendar_connected_required
                    "metadata" -> R.string.calendar_metadata_failed
                    else -> if (source == CalendarProvider.TRAKT && CalendarAccountStore.traktClientId.isBlank()) R.string.calendar_client_id_required else R.string.calendar_partial_failed
                })
            }
        ))
    }

    private fun episodeLabel(entry: AiringCalendarEntry) = entry.episodeLabel.ifBlank { entry.episodes.joinToString(" · ") {
        String.format(Locale.ROOT, "S%02dE%02d", it.season(), it.number())
    } }

    private fun episodeStill(entry: AiringCalendarEntry) =
        entry.episodeDetails.firstOrNull { it.still().isNotBlank() }?.still().orEmpty()

    private fun actualBackdrop(entry: AiringCalendarEntry) =
        entry.media.backdrop.takeUnless { it == entry.media.pic }.orEmpty()

    private fun metadataFor(entry: AiringCalendarEntry) =
        DiscoverMediaKey.parse(entry.media.id)?.let(repository::metadataFor)

    private fun previewFor(entry: AiringCalendarEntry, metadata: LibraryMedia.Metadata?): AiringCalendarPreview {
        val detail = metadata?.detail()
        val runtime = entry.episodes.map { it.runtime() }.filter { it > 0 }.distinct()
            .ifEmpty { detail?.runtimeMinutes?.takeIf { it > 0 }?.let { listOf(it) } ?: emptyList() }
        val facts = buildList {
            (if (entry.provider != CalendarProvider.TMDB) entry.media.remarks else detail?.rating?.ifBlank { entry.media.remarks } ?: entry.media.remarks).takeIf { it.isNotBlank() }?.let(::add)
            episodeLabel(entry).takeIf { it.isNotBlank() }?.let(::add)
            if (runtime.isNotEmpty()) add(runtime.joinToString(" / ") { getString(R.string.calendar_runtime_minutes, it) })
            metadata?.networkNames()?.takeIf { it.isNotEmpty() }?.joinToString(" · ")?.let(::add)
            if (entry.scheduleKind == CalendarScheduleKind.EXACT) add(entry.date.toString())
        }
        return AiringCalendarPreview(
            key = entry.stableKey, title = entry.media.name.ifBlank { detail?.title.orEmpty() },
            backdrop = episodeStill(entry).ifBlank { detail?.backdrop.orEmpty() }
                .ifBlank { actualBackdrop(entry) }.ifBlank { entry.media.pic },
            logo = logos[entry.media.id]?.firstOrNull() ?: entry.logo.takeUnless { it in failedLogos }.orEmpty(),
            subtitle = entry.episodeDetails.map { it.name() }.filter { it.isNotBlank() }.distinct().joinToString(" · "),
            overview = entry.episodeDetails.firstOrNull { CalendarCatalogApi.chinese(it.overview()) }?.overview()
                ?: entry.media.content.takeIf { CalendarCatalogApi.chinese(it) }
                ?: entry.episodeDetails.firstOrNull { it.overview().isNotBlank() }?.overview()
                ?: entry.media.content.ifBlank { detail?.overview.orEmpty() },
            metadata = facts,
            airingStatus = when {
                entry.scheduleKind == CalendarScheduleKind.WEEKLY -> "weekly"
                entry.date.isBefore(today) -> "aired"
                entry.date.isAfter(today) -> "upcoming"
                else -> "today"
            }
        )
    }

    private fun setPreview(entry: AiringCalendarEntry?) {
        cancelArtwork()
        previewKey = entry?.stableKey.orEmpty()
        preview = if (entry == null) AiringCalendarPreview() else previewFor(entry, metadataFor(entry))
        if (entry == null || result.loading) return
        enrichmentKey = entry.stableKey
        val ticket = artworkGeneration
        artworkTask = Runnable {
            if (entry.provider == CalendarProvider.BANGUMI && entry.media.content.isBlank()) {
                BangumiCalendarApi.detail(entry, artworkTag, object : TmdbLibraryApi.Listener<AiringCalendarEntry> {
                    override fun onSuccess(value: AiringCalendarEntry) {
                        if (!artworkCurrent(ticket, entry.stableKey)) return
                        focusedDetails[entry.stableKey] = value
                        result = result.copy(items = result.items.map { if (it.stableKey == entry.stableKey) value else it })
                        preview = previewFor(value, null); render()
                    }
                    override fun onError(error: Exception) = Unit
                })
                return@Runnable
            }
            repository.focus(entry) { focused ->
                if (!artworkCurrent(ticket, entry.stableKey)) return@focus
                focused.metadata?.let { value ->
                    val id = focused.entry.media.id
                    originalLanguages[id] = value.originalLanguage()
                    if (!logos.containsKey(id)) logos[id] = value.logos().filter { it !in failedLogos }
                }
                focusedDetails[entry.stableKey] = focused.entry
                result = result.copy(items = result.items.map { value -> if (value.stableKey == entry.stableKey)
                    value.copy(episodes = focused.entry.episodes, episodeDetails = focused.entry.episodeDetails) else value })
                val current = selectedEntries().firstOrNull { it.stableKey == previewKey }
                preview = previewFor(focused.entry.copy(media = current?.media ?: entry.media), focused.metadata)
                render()
                requestLogoFallback()
            }
        }.also { binding.calendarRoot.postDelayed(it, 180) }
    }

    private fun nextLogo() {
        val entry = selectedEntries().firstOrNull { it.stableKey == previewKey } ?: return
        if (preview.logo.isNotEmpty()) failedLogos.add(preview.logo)
        logos[entry.media.id] = logos[entry.media.id].orEmpty().filter { it !in failedLogos }
        preview = preview.copy(logo = logos[entry.media.id]?.firstOrNull().orEmpty())
        render()
        requestLogoFallback()
    }

    private fun requestLogoFallback() {
        if (result.loading || preview.logo.isNotEmpty() || activeFallback != null || repository.hasPendingRequests()) return
        val entry = selectedEntries().firstOrNull { it.stableKey == previewKey } ?: return
        val key = DiscoverMediaKey.parse(entry.media.id) ?: return
        if (!logos.containsKey(key.toString()) || key.toString() in logoFallbacks) return
        activeFallback = key.toString()
        val ticket = artworkGeneration
        val selected = previewKey
        TmdbLibraryApi.logos(key, originalLanguages[key.toString()].orEmpty(), BuildConfig.TMDB_API_KEY,
            artworkTag, object : TmdbLibraryApi.Listener<List<String>> {
                override fun onSuccess(value: List<String>) {
                    if (!artworkCurrent(ticket, selected)) return
                    activeFallback = null
                    logoFallbacks.add(key.toString())
                    logos[key.toString()] = value.filter { it !in failedLogos }
                    preview = preview.copy(logo = logos[key.toString()]?.firstOrNull().orEmpty())
                    render()
                }
                override fun onError(error: Exception) {
                    if (artworkCurrent(ticket, selected)) {
                        activeFallback = null
                        logoFallbacks.add(key.toString())
                    }
                }
            })
    }

    private fun artworkCurrent(ticket: Int, key: String) =
        ticket == artworkGeneration && key == previewKey && !isFinishing && !isDestroyed

    private fun cancelArtwork() {
        artworkGeneration++
        artworkTask?.let { binding.calendarRoot.removeCallbacks(it) }
        artworkTask = null
        activeFallback = null
        enrichmentKey = ""
        if (::repository.isInitialized) repository.cancelFocus()
        TmdbLibraryApi.cancel(artworkTag)
        CalendarHttpClient.cancel(artworkTag)
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun onCalendarRefresh(event: RefreshEvent) {
        if (event.type != RefreshEvent.Type.KEEP) return
        keepsDirty = true
        refreshKeeps()
        if (resumed && mode == "following" && !accountBusy) load()
    }

    override fun onResume() {
        super.onResume()
        if (!::repository.isInitialized) return
        binding.calendarRoot.refreshTheme()
        refreshKeeps()
        val now = LocalDate.now(AiringCalendarRepository.TIME_ZONE)
        if (now != today) {
            val browsingCurrentWeek = weekStart == AiringCalendarRepository.weekStart(today)
            if (browsingCurrentWeek && (selectedDate == today || now.dayOfWeek.value < today.dayOfWeek.value)) {
                selectedDate = now
                weekStart = AiringCalendarRepository.weekStart(now)
                reloadOnResume = true
            }
            today = now
        }
        resumed = true
        val staleAccount = mode == "following" && (selection.provider?.let(::listOf) ?: CalendarProvider.entries)
            .filter { it != CalendarProvider.TMDB }.any {
                CalendarAccountStore.token(it) != null && System.currentTimeMillis() - CalendarAccountStore.lastSync(it) >= 5 * 60_000
            }
        if (staleAccount) load()
        else if (keepsDirty && mode == "following") load()
        else if (reloadOnResume) load()
        reloadOnResume = false
        val current = selectedEntries().firstOrNull { it.stableKey == previewKey } ?: selectedEntries().firstOrNull()
        if (current != null && enrichmentKey != current.stableKey) setPreview(current)
        render()
    }

    override fun onPause() {
        resumed = false
        cancelOpening()
        reloadOnResume = result.loading || result.failed || result.enriching
        loadGeneration++; keepGeneration++; projection.cancel()
        if (::repository.isInitialized) repository.cancel()
        if (::browser.isInitialized) browser.cancel()
        if (::followCoordinator.isInitialized) followCoordinator.cancel()
        writeResult = writeResult?.copy(busy = false)
        accountBusy = false
        if (::accountDialogs.isInitialized) accountDialogs.cancel()
        cancelArtwork()
        super.onPause()
    }

    override fun onThemeChanged() { if (::binding.isInitialized) binding.calendarRoot.refreshTheme() }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("mode", mode)
        outState.putString("provider", selection.id)
        outState.putString("date", selectedDate.toString())
        outState.putString("focus", binding.calendarRoot.focusedKey())
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        if (::repository.isInitialized) repository.close()
        if (::browser.isInitialized) browser.close()
        if (::followCoordinator.isInitialized) followCoordinator.cancel()
        if (::accountDialogs.isInitialized) accountDialogs.close()
        if (::binding.isInitialized) cancelArtwork()
        projection.cancel(); keepGeneration++; loadGeneration++; displayWorker.shutdownNow()
        super.onDestroy()
    }

    private fun parseDate(value: String?): LocalDate? = try {
        value?.let(LocalDate::parse)
    } catch (_: RuntimeException) { null }
}
