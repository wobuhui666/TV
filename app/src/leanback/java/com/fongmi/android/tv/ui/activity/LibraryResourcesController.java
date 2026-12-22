package com.fongmi.android.tv.ui.activity;

import android.os.SystemClock;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Episode;
import com.fongmi.android.tv.bean.Flag;
import com.fongmi.android.tv.bean.History;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.model.DiscoverSourceSearch;
import com.fongmi.android.tv.setting.PosterSourcePrioritySetting;
import com.fongmi.android.tv.source.EpisodeTarget;
import com.fongmi.android.tv.source.LibraryIdentity;
import com.fongmi.android.tv.source.LibrarySourceMatcher;
import com.fongmi.android.tv.source.LibrarySourceVersions;
import com.fongmi.android.tv.source.MediaMatcher;
import com.fongmi.android.tv.source.SmartSourceSelector;
import com.fongmi.android.tv.source.SourceReliabilityStore;
import com.fongmi.android.tv.utils.Task;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.common.util.concurrent.MoreExecutors;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Future;

/** Bounded resource search followed by one cancellable, explicit media selection. */
final class LibraryResourcesController {
    interface Listener {
        void onResources(List<Vod> resources, boolean running, boolean partialError);
        void onSelected(Vod source, Flag flag, Episode episode);
        void onSelectionFailed(Vod source, int playbackMessage, int selectionMessage);
        default void onSourceDetail(Vod source) { }
        default void onPrepared(Vod source, Flag flag, Episode episode) { }
        default void onVersionsLoaded(LibrarySourceVersions versions, SmartSourceSelector.FlagSelection single) { }
        default void onVersionsFailed(Vod source) { }
    }
    private final Listener listener;
    private final DiscoverSourceSearch search = new DiscoverSourceSearch();
    private final Map<String, Vod> sources = new LinkedHashMap<>();
    private final Map<String, Found> sourceFolders = new LinkedHashMap<>();
    private final Map<String, SourceSeason> sourceSeasons = new LinkedHashMap<>();
    private final Set<String> conflictingSeasonSites = new HashSet<>();
    private Set<Integer> catalogSeasons = Set.of();
    private final Map<String, Vod> hydrated = new LinkedHashMap<>();
    private final Set<String> attempted = new HashSet<>();
    private final LibrarySelectionFailure failure = new LibrarySelectionFailure();
    private String title = "", year = "", previousSite = "", previousId = "", originalKey = "";
    private List<String> aliases = List.of();
    private LibrarySourceMatcher.PreparedWork work = LibrarySourceMatcher.prepareWork("", List.of(), "", false, null);
    private boolean movie, running, error, searchTimedOut, closed, selecting;
    private boolean preparing;
    private record Prepared(Vod source, Flag flag, Episode episode, EpisodeTarget target) { }
    private record Resolved(Vod source, SmartSourceSelector.FlagSelection selection, boolean matchedWork) { }
    private record VersionsResolved(LibrarySourceVersions versions, SmartSourceSelector.FlagSelection single) { }
    private record Found(Vod source, LibrarySourceMatcher.PreparedSource summary) { }
    record SourceSeason(Vod source, int season) {
        String key() { return "sourceSeason:" + LibraryIdentity.sourceKey(source); }
    }
    /** Beyond this many summaries, refined metadata searches again rather than holding them all. */
    private static final int FOUND_LIMIT = 2000;
    private final List<Found> found = new ArrayList<>();
    /** Whether found holds every summary of a search that no deadline has cut short. */
    private boolean reusable;
    private Prepared prepared;
    private EpisodeTarget lastPreparedTarget;
    private long preparedAttemptAt;
    private String lastPreparedContext = "";
    private Integer season;
    private EpisodeTarget target;
    private History history;
    private int generation;
    private Future<?> pending;
    private Future<?> browsing;
    private long selectionDeadline;
    private final Runnable selectionTimeout = this::selectionExpired;

    LibraryResourcesController(Listener listener) { this.listener = listener; }

    void metadata(String title, List<String> aliases, String year, boolean movie, Integer season, History history, Vod original,
                  Set<Integer> catalogSeasons) {
        // A player result can refine the season during the same automatic fallback chain.
        cancelRequest(); prepared = null;
        boolean differentWork = !this.title.equals(title) || !this.year.equals(year) || !this.aliases.equals(aliases)
                || this.movie != movie;
        boolean differentCatalog = !this.catalogSeasons.equals(catalogSeasons);
        this.title = title; this.aliases = List.copyOf(aliases); this.movie = movie; this.season = season;
        this.year = year;
        this.catalogSeasons = Set.copyOf(catalogSeasons);
        // Search responses, candidate ranking and detail confirmation reuse this one parse of the title and aliases.
        work = LibrarySourceMatcher.prepareWork(title, this.aliases, year, movie, season);
        this.history = history == null ? null : history.copy();
        previousSite = history == null ? "" : history.getSiteKey();
        previousId = history == null ? "" : history.getVodId();
        originalKey = original == null ? "" : LibraryIdentity.sourceKey(original);
        sources.entrySet().removeIf(entry -> !entry.getKey().equals(originalKey) && !matchesCatalog(LibrarySourceMatcher.prepareSource(entry.getValue())));
        if (differentWork) conflictingSeasonSites.clear();
        if (differentWork || differentCatalog) {
            sourceSeasons.values().removeIf(entry -> work.missingSourceSeason(LibrarySourceMatcher.prepareSource(entry.source()), catalogSeasons) == 0);
            collectSourceSeasons(found);
        }
        sourceFolders.values().removeIf(entry -> !matchesFolder(entry.summary(), entry.source().getSiteKey()));
        for (Found entry : found) if (entry.source().isFolder()) collectFolder(entry);
    }

    void seed(List<Vod> items) {
        if (items != null) for (Vod item : items) if (item != null && !item.getSiteKey().isEmpty()) {
            sources.put(LibraryIdentity.sourceKey(item), item);
            if (!item.getFlags().isEmpty()) hydrated.put(LibraryIdentity.sourceKey(item), item);
        }
    }

    void browse(Vod source) {
        if (source == null || closed) return;
        if (browsing != null) browsing.cancel(true);
        ListenableFuture<Vod> request = Task.submit(() -> hydrate(source), Constant.TIMEOUT_VOD, false);
        browsing = request;
        Futures.addCallback(request, Task.callback(value -> App.post(() -> {
            if (closed || browsing != request) return;
            browsing = null;
            hydrated.put(LibraryIdentity.sourceKey(source), value);
            sources.put(LibraryIdentity.sourceKey(source), value);
            listener.onSourceDetail(value);
            render();
        }), problem -> App.post(() -> {
            if (closed || browsing != request) return;
            browsing = null;
        })), MoreExecutors.directExecutor());
    }

    List<Vod> snapshot() { return List.copyOf(sources.values()); }
    List<Vod> sourceFolders() {
        if (sourceFolders.isEmpty()) return List.of();
        Map<String, List<Vod>> sites = sourceFolders.values().stream().map(Found::source)
                .collect(java.util.stream.Collectors.groupingBy(Vod::getSiteKey));
        return VodConfig.get().getSites().stream().filter(Site::isSearchable)
                .flatMap(site -> sites.getOrDefault(site.getKey(), List.of()).stream()).toList();
    }
    List<SourceSeason> sourceSeasons() {
        if (sourceSeasons.isEmpty()) return List.of();
        Map<String, Integer> siteOrder = new LinkedHashMap<>();
        VodConfig.get().getSites().forEach(site -> {
            if (site.isSearchable()) siteOrder.putIfAbsent(site.getKey(), siteOrder.size());
        });
        return sourceSeasons.values().stream().filter(entry -> siteOrder.containsKey(entry.source().getSiteKey()))
                .sorted(Comparator.<SourceSeason>comparingInt(entry -> siteOrder.get(entry.source().getSiteKey()))
                        .thenComparingInt(SourceSeason::season))
                .toList();
    }
    boolean isRunning() { return running; }
    boolean isSelecting() { return selecting && !preparing; }
    boolean isPreparing() { return selecting && preparing; }

    void prepare(EpisodeTarget target) {
        if (closed || isSelecting() || running) return;
        if (isPreparing()) {
            if (sameTarget(this.target, target)) return;
            cancelSelection();
        }
        if (prepared != null && sameTarget(prepared.target(), target)) {
            listener.onPrepared(prepared.source(), prepared.flag(), prepared.episode());
            return;
        }
        String context = title + ":" + season + ":" + sources.size();
        if (context.equals(lastPreparedContext) && sameTarget(lastPreparedTarget, target) && SystemClock.elapsedRealtime() - preparedAttemptAt < 15_000) return;
        cancelSelection();
        lastPreparedContext = context;
        lastPreparedTarget = target; preparedAttemptAt = SystemClock.elapsedRealtime();
        this.target = target;
        preparing = selecting = true;
        attempted.clear();
        beginDeadline(false);
        attemptNext();
    }

    private static boolean sameTarget(EpisodeTarget first, EpisodeTarget second) {
        return first == null ? second == null : first.sameSelection(second);
    }

    private static List<Found> prepareResults(Result result) {
        List<Found> summaries = new ArrayList<>(result.getList().size());
        for (Vod source : result.getList()) if (source != null) summaries.add(new Found(source, source.isFolder()
                ? LibrarySourceMatcher.prepareFolder(source) : LibrarySourceMatcher.prepareSource(source)));
        return summaries;
    }

    void start() {
        if (preparing) cancelSelection();
        prepared = null;
        preparedAttemptAt = 0;
        search.stop();
        running = true; error = searchTimedOut = false;
        found.clear(); reusable = true;
        render();
        search.start(PosterSourcePrioritySetting.orderSites(VodConfig.get().getSites()), names(), PosterSourcePrioritySetting.getOrderedKeys(),
                LibraryResourcesController::prepareResults, new DiscoverSourceSearch.ResultListener<>() {
            @Override public void onResult(List<Found> result, int returned, int total) {
                if (closed) return;
                boolean changed = result == null && !error;
                if (result == null) error = true;
                else {
                    changed = collectSourceSeasons(result);
                    for (Found item : result) {
                        keep(item);
                        Vod source = item.source();
                        if (source.isFolder()) changed |= collectFolder(item);
                        else if (matchesCatalog(item.summary()) && sources.putIfAbsent(LibraryIdentity.sourceKey(source), source) == null) changed = true;
                    }
                }
                if (changed) render();
                if (selecting && pending == null) attemptNext();
            }
            @Override public void onComplete(boolean deadline) {
                if (closed) return;
                running = false; error |= deadline; searchTimedOut = deadline;
                // Sources that never answered deserve a new attempt once the metadata is refined.
                if (deadline) forget();
                render();
                if (selecting && pending == null) attemptNext();
            }
        });
    }

    /**
     * Refined metadata rarely changes the requests. An identical search keeps running, or stays
     * complete, and its summaries are matched again instead of asking every source a second time.
     */
    void refresh() {
        if (!reusable || !search.covers(PosterSourcePrioritySetting.orderSites(VodConfig.get().getSites()), names(), PosterSourcePrioritySetting.getOrderedKeys())) {
            start();
            return;
        }
        if (preparing) cancelSelection();
        prepared = null;
        preparedAttemptAt = 0;
        for (Found item : found) {
            if (!item.source().isFolder() && matchesCatalog(item.summary())) sources.putIfAbsent(LibraryIdentity.sourceKey(item.source()), item.source());
        }
        render();
        if (selecting && pending == null) attemptNext();
    }

    private List<String> names() {
        List<String> names = new ArrayList<>();
        if (!movie && season != null && season > 1) names.add(title + " 第" + season + "季");
        names.add(title);
        if (!aliases.isEmpty()) names.add(aliases.get(0));
        return names;
    }

    private void keep(Found item) {
        if (!reusable) return;
        if (found.size() < FOUND_LIMIT) found.add(item);
        else forget();
    }

    private void forget() { found.clear(); reusable = false; }

    private boolean matchesCatalog(LibrarySourceMatcher.PreparedSource source) {
        return work.match(source).matches() && work.missingSourceSeason(source, catalogSeasons) == 0;
    }

    private boolean matchesFolder(LibrarySourceMatcher.PreparedSource source, String site) {
        return work.match(source).matches() || !conflictingSeasonSites.contains(site) && work.missingSourceSeason(source, catalogSeasons) > 0;
    }

    private boolean collectFolder(Found entry) {
        Vod folder = entry.source();
        return !folder.getSiteKey().isEmpty() && matchesFolder(entry.summary(), folder.getSiteKey())
                && sourceFolders.putIfAbsent(LibraryIdentity.sourceKey(folder), entry) == null;
    }

    private boolean collectSourceSeasons(List<Found> batch) {
        if (catalogSeasons.isEmpty()) return false;
        boolean conflict = false;
        for (Found item : batch) {
            if (work.conflictingFirstSeason(item.summary())) conflict |= conflictingSeasonSites.add(item.source().getSiteKey());
        }
        boolean changed = conflict && sourceSeasons.values().removeIf(entry -> conflictingSeasonSites.contains(entry.source().getSiteKey()));
        if (conflict) changed |= sourceFolders.values().removeIf(entry -> !matchesFolder(entry.summary(), entry.source().getSiteKey()));
        for (Found item : batch) {
            Vod source = item.source();
            if (source.isFolder() || source.getId().isEmpty() || source.getSiteKey().isEmpty() || conflictingSeasonSites.contains(source.getSiteKey())) continue;
            int number = work.missingSourceSeason(item.summary(), catalogSeasons);
            if (number > 0) {
                SourceSeason entry = new SourceSeason(source, number);
                changed |= sourceSeasons.putIfAbsent(entry.key(), entry) == null;
            }
        }
        return changed;
    }

    void choose(EpisodeTarget target, Vod manual) {
        if (closed) return;
        cancelSelection();
        this.target = target;
        if (prepared != null && sameTarget(prepared.target(), target)
                && (manual == null || LibraryIdentity.sourceKey(manual).equals(LibraryIdentity.sourceKey(prepared.source())))) {
            attempted.clear(); attempted.add(LibraryIdentity.sourceKey(prepared.source()));
            listener.onSelected(prepared.source(), prepared.flag(), prepared.episode());
            return;
        }
        attempted.clear();
        selecting = true;
        beginDeadline(manual != null);
        if (manual != null) attempt(manual, true);
        else attemptNext();
    }

    /** Manual browsing reuses hydrated detail, never the automatic/prepared file choice. */
    void loadVersions(EpisodeTarget target, Vod source) {
        loadVersions(target, source, false);
    }

    void loadVersions(EpisodeTarget target, Vod source, boolean refresh) {
        loadVersions(target, source, refresh, false);
    }

    void loadSourceSeason(Vod source, boolean refresh) {
        loadVersions(null, source, refresh, true);
    }

    private void loadVersions(EpisodeTarget target, Vod source, boolean refresh, boolean sourceSeason) {
        if (closed) return;
        cancelSelection();
        selecting = true;
        int ticket = generation;
        Vod cached = refresh ? null : hydrated.get(LibraryIdentity.sourceKey(source));
        History requestHistory = history;
        boolean requestMovie = movie;
        Integer requestSeason = season;
        boolean previous = requestHistory != null && source.getSiteKey().equals(previousSite) && source.getId().equals(previousId);
        ListenableFuture<VersionsResolved> request = Task.submit(() -> {
            Vod detail = cached == null ? hydrate(source) : cached;
            History progress = sourceSeason ? History.findByMedia(LibraryIdentity.reference(source, VodConfig.getCid())) : requestHistory;
            LibrarySourceVersions versions = LibrarySourceVersions.create(detail, target, progress, sourceSeason ? source.getPlayId() : "");
            SmartSourceSelector.FlagSelection single = !sourceSeason && versions.getFileCount() == 1
                    ? find(detail, requestMovie, target, previous, requestHistory, requestSeason) : null;
            return new VersionsResolved(versions, single);
        }, Constant.TIMEOUT_VOD, true);
        pending = request;
        Futures.addCallback(request, Task.callback(result -> App.post(() -> {
            if (closed || !selecting || ticket != generation) return;
            pending = null;
            finishSelection();
            hydrated.put(LibraryIdentity.sourceKey(source), result.versions().getSource());
            listener.onVersionsLoaded(result.versions(), result.single());
        }), problem -> App.post(() -> {
            if (closed || !selecting || ticket != generation) return;
            pending = null;
            finishSelection();
            listener.onVersionsFailed(source);
        })), MoreExecutors.directExecutor());
    }

    void playbackFailed(Vod failed, int message) {
        if (closed) return;
        failure.playbackFailed(message);
        // A later explicit retry should fetch fresh links, not replay the failed detail snapshot.
        prepared = null;
        if (failed == null) return;
        String key = LibraryIdentity.sourceKey(failed);
        attempted.add(key);
        hydrated.remove(key);
    }

    /** Original-list playback bypasses choose(), but is still a new explicit play action. */
    void beginManualPlayback(Vod source) {
        if (closed) return;
        cancelSelection();
        prepared = null;
        if (source != null) attempted.add(LibraryIdentity.sourceKey(source));
    }

    void retryAfterPlayback(EpisodeTarget current) {
        if (closed) return;
        cancelRequest();
        selecting = true;
        beginDeadline(false);
        if (current != null) target = current;
        attemptNext();
    }

    private void attemptNext() {
        if (closed || !selecting || pending != null) return;
        if (SystemClock.elapsedRealtime() >= selectionDeadline) { selectionExpired(); return; }
        List<Vod> candidates = new ArrayList<>(sources.values());
        List<String> priorities = PosterSourcePrioritySetting.getOrderedKeys();
        Map<String, Integer> configuredOrder = new LinkedHashMap<>();
        for (int i = 0; i < VodConfig.get().getSites().size(); i++) configuredOrder.putIfAbsent(VodConfig.get().getSites().get(i).getKey(), i);
        SourceReliabilityStore reliability = new SourceReliabilityStore();
        candidates.removeIf(source -> attempted.contains(LibraryIdentity.sourceKey(source))
                || !work.match(source).matches()
                && !LibraryIdentity.sourceKey(source).equals(originalKey)
                && !(source.getSiteKey().equals(previousSite) && source.getId().equals(previousId)));
        // Minimal search summaries often omit type/year. The hydrated detail must confirm them before playback.
        Vod best = candidates.stream().min(Comparator.comparingInt((Vod source) -> source.getSiteKey().equals(previousSite) && source.getId().equals(previousId) ? 0 : 1)
                .thenComparingInt(source -> priorities.indexOf(source.getSiteKey()) < 0 ? Integer.MAX_VALUE : priorities.indexOf(source.getSiteKey()))
                .thenComparing(Comparator.comparingInt((Vod source) -> reliability.score(source)).reversed())
                .thenComparingInt(source -> configuredOrder.getOrDefault(source.getSiteKey(), Integer.MAX_VALUE))
                .thenComparing(LibraryIdentity::sourceKey)).orElse(null);
        if (best != null) attempt(best, false);
        else if (!running) selectionFailed(null);
    }

    private void attempt(Vod candidate, boolean manual) {
        attempted.add(LibraryIdentity.sourceKey(candidate));
        int ticket = ++generation;
        Vod cached = hydrated.get(LibraryIdentity.sourceKey(candidate));
        LibrarySourceMatcher.PreparedWork requestWork = work;
        boolean requestMovie = movie;
        Integer requestSeason = season;
        EpisodeTarget requestTarget = target;
        History requestHistory = history;
        boolean previous = requestHistory != null && candidate.getSiteKey().equals(previousSite) && candidate.getId().equals(previousId);
        boolean trusted = manual || candidate.getSiteKey().equals(previousSite) && candidate.getId().equals(previousId)
                || LibraryIdentity.sourceKey(candidate).equals(originalKey);
        long timeout = manual ? Constant.TIMEOUT_VOD : Math.max(1, Math.min(10_000, selectionDeadline - SystemClock.elapsedRealtime()));
        // Freeze the selection context before leaving the main thread. Cancellation/generation
        // checks below reject results from an older season or a superseded remote action.
        ListenableFuture<Resolved> request = Task.submit(() -> {
            Vod selected = cached == null ? hydrate(candidate) : cached;
            boolean valid = trusted || requestWork.match(selected).automatic();
            return new Resolved(selected, valid ? find(selected, requestMovie, requestTarget, previous, requestHistory, requestSeason) : null, valid);
        }, timeout, manual);
        pending = request;
        Futures.addCallback(request, Task.callback(resolved -> App.post(() -> {
            if (closed || !selecting || ticket != generation) return;
            pending = null;
            Vod selected = resolved.source();
            hydrated.put(LibraryIdentity.sourceKey(candidate), selected);
            SmartSourceSelector.FlagSelection selection = resolved.selection();
            if (selection == null) {
                if (resolved.matchedWork() && !selected.getFlags().isEmpty()) failure.noMatchingFile();
                if (manual) selectionFailed(selected);
                else attemptNext();
            } else {
                boolean preview = preparing;
                finishSelection();
                failure.selectionSucceeded();
                prepared = new Prepared(selected, selection.flag(), selection.episode(), requestTarget);
                if (preview) listener.onPrepared(selected, selection.flag(), selection.episode());
                else listener.onSelected(selected, selection.flag(), selection.episode());
            }
        }), problem -> App.post(() -> {
            if (closed || !selecting || ticket != generation) return;
            pending = null;
            if (problem instanceof CancellationException || problem instanceof InterruptedException) {
                boolean preview = preparing;
                cancelSelection();
                if (!preview) listener.onSelectionFailed(null, 0, 0);
                return;
            }
            failure.requestFailed(problem);
            if (manual) selectionFailed(candidate);
            else attemptNext();
        })), MoreExecutors.directExecutor());
    }

    private static Vod hydrate(Vod candidate) throws Exception {
        Result response = SiteApi.detailContent(candidate.getSiteKey(), candidate.getId());
        if (response.getList().isEmpty()) throw new IllegalArgumentException("Empty source detail");
        Vod item = response.getVod();
        item.setSite(VodConfig.get().getSite(candidate.getSiteKey()));
        item.setId(candidate.getId());
        item.checkName(candidate.getName());
        item.checkPic(candidate.getPic());
        return item;
    }

    private static SmartSourceSelector.FlagSelection find(Vod source, boolean movie, EpisodeTarget target,
                                                         boolean previous, History history, Integer season) {
        String flagName = previous ? history.getVodFlag() : "";
        if (movie || target == null) {
            return SmartSourceSelector.selectMovie(source, previous ? history.getEpisodeUrl() : "", flagName);
        }
        Integer sourceSeason = SmartSourceSelector.implicitEpisodeSeason(source);
        List<Flag> flags = new ArrayList<>(source.getFlags());
        flags.sort(Comparator.comparingInt(flag -> flag.getFlag().equals(flagName) ? 0 : 1));
        if (previous && java.util.Objects.equals(history.getMediaSeason(), season)
                && java.util.Objects.equals(history.getMediaEpisode(), target.getNumber())) {
            SmartSourceSelector.FlagSelection saved = SmartSourceSelector.selectExplicitEpisode(source, history.getEpisodeUrl(), flagName);
            if (saved != null && target.matches(saved.episode(), sourceSeason)) return saved;
        }
        for (Flag flag : flags) {
            Episode episode = SmartSourceSelector.findEpisode(flag, target, sourceSeason);
            if (episode != null) return new SmartSourceSelector.FlagSelection(flag, episode, 0, flag.getEpisodes().size());
        }
        return null;
    }

    private void render() { listener.onResources(snapshot(), running, error); }

    private void beginDeadline(boolean manual) {
        App.removeCallbacks(selectionTimeout);
        selectionDeadline = manual ? Long.MAX_VALUE : SystemClock.elapsedRealtime() + Constant.TIMEOUT_VOD;
        if (!manual) App.post(selectionTimeout, Constant.TIMEOUT_VOD);
    }

    private void selectionExpired() {
        if (!selecting || closed) return;
        boolean preview = preparing;
        cancelRequest();
        if (!preview) listener.onSelectionFailed(null, failure.firstPlaybackMessage(), failure.selectionMessage(true, error, movie));
    }

    private void selectionFailed(Vod source) {
        boolean preview = preparing;
        finishSelection();
        if (!preview) listener.onSelectionFailed(source, failure.firstPlaybackMessage(), failure.selectionMessage(searchTimedOut, error, movie));
    }

    private void finishSelection() { selecting = preparing = false; App.removeCallbacks(selectionTimeout); }

    void cancelSelection() {
        cancelRequest();
        failure.reset();
        attempted.clear();
    }

    private void cancelRequest() {
        finishSelection();
        generation++;
        if (pending != null) pending.cancel(true);
        pending = null;
    }

    void close() {
        closed = true; cancelSelection(); search.stop(); found.clear();
        if (browsing != null) browsing.cancel(true);
        browsing = null;
    }
}
