package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewbinding.ViewBinding;

import com.fongmi.android.tv.BuildConfig;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.api.TmdbLibraryApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.bean.Vod;
import com.fongmi.android.tv.databinding.ActivityLibrarySearchBinding;
import com.fongmi.android.tv.model.DiscoverSourceSearch;
import com.fongmi.android.tv.model.SiteViewModel;
import com.fongmi.android.tv.setting.BrowseExperienceSettings;
import com.fongmi.android.tv.setting.PosterSourcePrioritySetting;
import com.fongmi.android.tv.source.LibrarySearchIndex;
import com.fongmi.android.tv.ui.adapter.LibrarySearchAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.LibraryViews;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.SearchResultFilter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

/** TMDB owns the work list; matching runs off the UI thread and artwork is recycled. */
public final class LibrarySearchActivity extends BaseActivity {
    private final Object tag = new Object();
    private final DiscoverSourceSearch sourceSearch = new DiscoverSourceSearch();
    private LibrarySearchIndex index = new LibrarySearchIndex();
    private LibrarySearchIndex.Snapshot snapshot = new LibrarySearchIndex.Snapshot(List.of(), List.of(), 0);
    private final List<List<Vod>> pendingWorks = new ArrayList<>(), pendingSources = new ArrayList<>();
    private ExecutorService matcher;
    private final Runnable matchPending = this::matchPending;
    private final ViewTreeObserver.OnGlobalLayoutListener focusFirst = this::requestInitialFocus;
    private ActivityLibrarySearchBinding binding;
    private LibrarySearchAdapter adapter;
    private LibrarySearchSourceBar sourceBar;
    private LibrarySearchAdapter.Results prepared = new LibrarySearchAdapter.Results(List.of(), List.of());
    private SiteViewModel siteViewModel;
    private GridLayoutManager grid;
    private List<String> siteOrder = List.of();
    private Predicate<Vod> supplementFilter;
    private String keyword;
    private long person;
    private int page, totalPages = 1, generation;
    private String selectedSite = "";
    private String lastSourceCard, pendingPoster;
    private boolean pendingBar, enterSource, alignSource;
    private boolean tmdbLoading, sourceLoading, tmdbError, sourceError, matching, matchScheduled, renderPending, initialFocus;
    public static void start(Activity activity, String query) {
        activity.startActivity(new Intent(activity, LibrarySearchActivity.class).putExtra(SearchActivity.EXTRA_KEYWORD, query));
    }
    public static void credits(Activity activity, long id, String name) {
        activity.startActivity(new Intent(activity, LibrarySearchActivity.class).putExtra("person", id).putExtra("name", name));
    }

    @Override protected ViewBinding getBinding() { return binding = ActivityLibrarySearchBinding.inflate(getLayoutInflater()); }
    @Override protected boolean customWall() { return false; }
    @Override protected void onThemeChanged() {
        // The shared native components refresh in place, preserving results and focus.
    }
    @Override protected void initView(Bundle saved) {
        siteViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        siteViewModel.getAction().observe(this, result -> { if (result != null) Notify.show(result.getMsg()); });
        adapter = new LibrarySearchAdapter(cardWidth(), getResources().getDimensionPixelSize(R.dimen.library_search_source_bar_height), item -> {
            cancelRequestedFocus();
            if (item.isAction()) siteViewModel.action(item.getSiteKey(), item.getAction());
            else LibraryNavigation.open(this, item, null);
        });
        grid = new GridLayoutManager(this, columns());
        grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) { return adapter.fullSpan(position) ? columns() : 1; }
        });
        grid.getSpanSizeLookup().setSpanIndexCacheEnabled(true);
        grid.getSpanSizeLookup().setSpanGroupIndexCacheEnabled(true);
        // Keep scrolled posters inside the list, away from the fixed title.
        binding.results.setClipChildren(true);
        binding.results.setLayoutManager(grid);
        binding.results.setItemAnimator(null);
        binding.results.setAdapter(adapter);
        sourceBar = new LibrarySearchSourceBar(binding.sourceBar, binding.results, grid, this::selectSite);
        binding.results.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override public void getItemOffsets(@NonNull Rect out, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                int position = parent.getChildAdapterPosition(view);
                if (position >= 0 && !adapter.fullSpan(position) && grid.getSpanSizeLookup().getSpanIndex(position, columns()) < columns() - 1) out.right = LibraryViews.dp(16);
            }
        });
        String requested = getIntent().getStringExtra(SearchActivity.EXTRA_KEYWORD);
        keyword = requested == null ? "" : requested.trim();
        person = getIntent().getLongExtra("person", 0);
        binding.title.setText(person > 0
                ? getString(R.string.library_credit_works, getIntent().getStringExtra("name"))
                : getString(R.string.tv_search_results_title, keyword));
        reset();
    }
    @Override protected void initEvent() {
        binding.results.getViewTreeObserver().addOnGlobalLayoutListener(focusFirst);
        binding.retrySearch.setOnClickListener(view -> reset());
        binding.more.setOnClickListener(view -> load(page + 1));
        binding.results.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(@NonNull RecyclerView recycler, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) cancelRequestedFocus();
            }

            @Override public void onScrolled(@NonNull RecyclerView recycler, int dx, int dy) {
                sourceBar.updatePosition();
                if (dy > 0 && !tmdbLoading && !tmdbError && page < totalPages && grid.findFirstVisibleItemPosition() < snapshot.works().size()
                        && grid.findLastVisibleItemPosition() >= snapshot.works().size() - columns()) load(page + 1);
            }
        });
    }

    private void reset() {
        generation++;
        binding.results.removeCallbacks(matchPending);
        if (matcher != null) matcher.shutdownNow();
        matcher = Executors.newSingleThreadExecutor(runnable -> new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            runnable.run();
        }, "library-match"));
        sourceSearch.stop(); TmdbLibraryApi.cancel(tag);
        // A running old session owns its index until cancellation completes; reset never waits for it.
        index = new LibrarySearchIndex();
        snapshot = new LibrarySearchIndex.Snapshot(List.of(), List.of(), 0);
        prepared = new LibrarySearchAdapter.Results(List.of(), List.of());
        selectedSite = "";
        lastSourceCard = pendingPoster = null;
        pendingBar = enterSource = alignSource = false;
        pendingWorks.clear(); pendingSources.clear(); adapter.clearRows();
        sourceBar.cancelPendingSelection();
        sourceBar.show(List.of(), "", RecyclerView.NO_POSITION);
        List<Site> sites = VodConfig.get().getSites();
        siteOrder = sites.stream().filter(Site::isSearchable).map(Site::getKey).toList();
        supplementFilter = SearchResultFilter.matcher(keyword, BrowseExperienceSettings.getLibrarySearchFilterMode());
        page = 0; totalPages = 1;
        tmdbLoading = matching = matchScheduled = renderPending = false; initialFocus = true;
        sourceLoading = person == 0 && !keyword.isEmpty();
        sourceError = tmdbError = false;
        binding.results.scrollToPosition(0);
        if (person == 0 && keyword.isEmpty()) {
            updateStatus();
            return;
        }
        load(1);
        if (person > 0) return;
        int ticket = generation;
        sourceSearch.start(PosterSourcePrioritySetting.orderSites(sites), List.of(keyword), PosterSourcePrioritySetting.getOrderedKeys(), new DiscoverSourceSearch.Listener() {
            @Override public void onResult(Result result, int returned, int total) {
                if (isInactive() || ticket != generation) return;
                if (result == null) {
                    sourceError = true;
                } else if (!result.getList().isEmpty()) {
                    pendingSources.add(result.getList());
                    scheduleMatch();
                }
            }
            @Override public void onComplete(boolean deadline) {
                if (isInactive() || ticket != generation) return;
                sourceLoading = false; sourceError |= deadline; updateStatus();
            }
        });
        updateStatus();
    }

    private void load(int targetPage) {
        if (tmdbLoading || isInactive()) return;
        tmdbLoading = true;
        updateStatus();
        int ticket = generation;
        TmdbLibraryApi.Listener<TmdbLibraryApi.Page> listener = new TmdbLibraryApi.Listener<>() {
            @Override public void onSuccess(TmdbLibraryApi.Page result) {
                if (isInactive() || ticket != generation) return;
                tmdbLoading = false; tmdbError = false; page = Math.max(targetPage, result.page()); totalPages = result.totalPages();
                if (result.items().isEmpty()) updateStatus();
                else { pendingWorks.add(result.items()); scheduleMatch(); }
            }
            @Override public void onError(Exception error) {
                if (isInactive() || ticket != generation) return;
                tmdbLoading = false; tmdbError = true; updateStatus();
            }
        };
        if (person > 0) TmdbLibraryApi.credits(person, BuildConfig.TMDB_API_KEY, tag, listener);
        else TmdbLibraryApi.search(keyword, "", targetPage, BuildConfig.TMDB_API_KEY, tag, listener);
    }

    private void scheduleMatch() {
        renderPending = true;
        if (!matching && !matchScheduled) { matchScheduled = true; binding.results.postDelayed(matchPending, 48); }
        updateStatus();
    }

    private void matchPending() {
        matchScheduled = false;
        if (matching || isInactive()) return;
        matching = true;
        int ticket = generation;
        Predicate<Vod> filter = supplementFilter;
        List<String> orderedSites = siteOrder;
        LibrarySearchIndex current = index;
        List<List<Vod>> works = new ArrayList<>(pendingWorks), sources = new ArrayList<>(pendingSources);
        pendingWorks.clear(); pendingSources.clear();
        matcher.execute(() -> {
            try {
                for (List<Vod> items : works) current.addWorks(items);
                for (List<Vod> items : sources) current.addSources(items);
                if (Thread.currentThread().isInterrupted()) return;
                LibrarySearchIndex.Snapshot ready;
                try { ready = current.snapshot(filter); } catch (java.util.concurrent.CancellationException cancelled) { return; }
                LibrarySearchAdapter.Results next = adapter.prepare(ready, orderedSites);
                binding.results.post(() -> {
                    if (isInactive() || ticket != generation) return;
                    matching = false;
                    snapshot = ready;
                    prepared = next;
                    boolean newer = !pendingWorks.isEmpty() || !pendingSources.isEmpty();
                    renderResults(true);
                    if (newer) scheduleMatch();
                });
            } catch (RuntimeException error) {
                if (Thread.currentThread().isInterrupted()) return;
                binding.results.post(() -> {
                    if (isInactive() || ticket != generation) return;
                    matching = renderPending = false; sourceError = true; updateStatus();
                    if (!pendingWorks.isEmpty() || !pendingSources.isEmpty()) scheduleMatch();
                });
            }
        });
    }

    private void renderResults(boolean preserve) {
        LibrarySearchAdapter.Results rows = preserve && !initialFocus ? adapter.retainFocused(prepared, binding.results, siteOrder) : prepared;
        if (!selectedSite.isEmpty() && rows.getGroups().stream().noneMatch(group -> group.getKey().equals(selectedSite))) {
            selectedSite = "";
            lastSourceCard = null;
            pendingBar = binding.sourceBar.hasFocus() && !rows.getGroups().isEmpty();
        }
        int ticket = generation;
        String site = selectedSite;
        renderPending = true;
        adapter.submitRows(rows.rows(site), binding.results, preserve && !initialFocus && !alignSource, () -> {
            if (isInactive() || ticket != generation) return;
            if (initialFocus) grid.scrollToPositionWithOffset(0, 0);
            int anchor = adapter.sourceBarPosition();
            int offset = Math.max(0, (int) binding.sourceBar.getTranslationY() - binding.results.getPaddingTop());
            sourceBar.show(rows.getGroups(), site, anchor);
            if (alignSource && anchor >= 0) {
                grid.scrollToPositionWithOffset(anchor, Math.min(offset, binding.results.getHeight() / 3));
            }
            alignSource = false;
            if (enterSource) enterSourcePoster();
            renderPending = matching || matchScheduled || !pendingWorks.isEmpty() || !pendingSources.isEmpty();
            updateStatus();
        });
        updateStatus();
    }

    private void selectSite(String site) {
        if (isInactive() || site.equals(selectedSite)) return;
        if (!site.isEmpty() && prepared.getGroups().stream().noneMatch(group -> group.getKey().equals(site))) return;
        selectedSite = site;
        lastSourceCard = null;
        alignSource = true;
        sourceBar.cancelPendingSelection();
        renderResults(false);
    }

    private void enterSourcePoster() {
        enterSource = false;
        int focused = adapter.positionOf(lastSourceCard != null ? lastSourceCard : "");
        movePosterFocus(focused >= 0 ? focused : adapter.firstSourcePosition());
    }

    private void movePosterFocus(int position) {
        if (!adapter.isCard(position)) return;
        pendingBar = false;
        pendingPoster = adapter.keyAt(position);
        if (requestPosterFocus(position)) return;
        int inset = adapter.isSource(position) ? binding.sourceBar.getHeight() : 0;
        grid.scrollToPositionWithOffset(position, inset);
    }

    private boolean requestPosterFocus(int position) {
        RecyclerView.ViewHolder holder = binding.results.findViewHolderForAdapterPosition(position);
        if (holder == null || holder.getItemId() != adapter.getItemId(position)) return false;
        View child = holder.itemView;
        int visibleTop = adapter.isSource(position) ? sourceBar.visibleTop() : binding.results.getPaddingTop();
        if (grid.getDecoratedTop(child) < visibleTop || grid.getDecoratedTop(child) >= binding.results.getHeight()
                || !child.requestFocus()) return false;
        pendingPoster = null;
        return true;
    }

    private void requestInitialFocus() {
        if (isInactive()) return;
        sourceBar.updatePosition();
        if (!hasWindowFocus()) return;
        if (pendingBar) {
            if (sourceBar.focus(selectedSite)) pendingBar = false;
            return;
        }
        if (pendingPoster != null) {
            int position = adapter.positionOf(pendingPoster);
            if (position >= 0) requestPosterFocus(position);
            else pendingPoster = null;
            return;
        }
        if (!initialFocus) return;
        int position = adapter.firstCardPosition();
        if (position < 0) return;
        // Early source results must not finish initial focus before TMDB is rendered.
        if (adapter.isSource(position) && (tmdbLoading || renderPending)) return;
        if (requestPosterFocus(position)) {
            initialFocus = false;
            binding.results.stopScroll();
        }
        grid.scrollToPositionWithOffset(0, 0);
    }

    private void cancelRequestedFocus() {
        initialFocus = false;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) cancelRequestedFocus();
        return super.dispatchTouchEvent(event);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && getCurrentFocus() != null) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                    cancelRequestedFocus();
                    if (moveBetweenSourceBarAndResults(event.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN)) return true;
                }
                case KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    cancelRequestedFocus();
                    if (moveAcrossPosterRow(event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1)) return true;
                }
                case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> cancelRequestedFocus();
                default -> { }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean moveBetweenSourceBarAndResults(boolean down) {
        int anchor = adapter.sourceBarPosition();
        String tab = sourceBar.focusedSite();
        if (anchor >= 0 && tab != null) {
            sourceBar.cancelPendingSelection();
            if (down) {
                if (!tab.equals(selectedSite)) {
                    enterSource = true;
                    selectSite(tab);
                } else if (alignSource) enterSource = true;
                else enterSourcePoster();
            } else {
                int last = lastSourceCard == null ? RecyclerView.NO_POSITION : adapter.positionOf(lastSourceCard);
                int previous = last >= 0 ? adjacentCard(last, -1) : anchor - 2;
                movePosterFocus(previous);
            }
            return true;
        }
        int position = focusedPosterPosition();
        if (position < 0) return false;
        int next = adjacentCard(position, down ? 1 : -1);
        if (!down && !adapter.isSource(position) && next == RecyclerView.NO_POSITION) return true;
        if (anchor >= 0 && ((down && position < anchor && next > anchor) ||
                (!down && adapter.isSource(position) && (next <= anchor || isAboveSourceViewport(next))))) {
            lastSourceCard = adapter.isSource(position) ? adapter.keyAt(position) : null;
            pendingPoster = null;
            pendingBar = !sourceBar.focus(selectedSite);
            if (pendingBar && !sourceBar.isFullyVisible()) grid.scrollToPositionWithOffset(anchor - 1, 0);
            return true;
        }
        if (adapter.isSource(position) && adapter.isSource(next)) {
            movePosterFocus(next);
            return true;
        }
        return false;
    }

    private int focusedPosterPosition() {
        View child = binding.results.findContainingItemView(getCurrentFocus());
        return child == null ? RecyclerView.NO_POSITION : binding.results.getChildAdapterPosition(child);
    }

    private boolean moveAcrossPosterRow(int direction) {
        int position = focusedPosterPosition();
        if (position < 0) return false;
        int next = position + direction;
        if (adapter.isCard(next) && spanGroup(next) == spanGroup(position)) movePosterFocus(next);
        return true;
    }

    private int spanGroup(int position) {
        return grid.getSpanSizeLookup().getSpanGroupIndex(position, grid.getSpanCount());
    }

    private boolean isAboveSourceViewport(int position) {
        View child = grid.findViewByPosition(position);
        return child == null || grid.getDecoratedTop(child) < sourceBar.visibleTop();
    }

    private int adjacentCard(int position, int direction) {
        GridLayoutManager.SpanSizeLookup spans = grid.getSpanSizeLookup();
        int columns = grid.getSpanCount();
        int row = spans.getSpanGroupIndex(position, columns);
        int column = spans.getSpanIndex(position, columns);
        int adjacent = RecyclerView.NO_POSITION;
        int adjacentRow = -1, distance = columns;
        for (int item = position + direction; item >= 0 && item < adapter.getItemCount(); item += direction) {
            if (!adapter.isCard(item)) continue;
            int group = spans.getSpanGroupIndex(item, columns);
            if (group == row) continue;
            if (adjacentRow >= 0 && group != adjacentRow) break;
            int start = spans.getSpanIndex(item, columns);
            int end = start + spans.getSpanSize(item) - 1;
            int difference = Math.max(start - column, Math.max(column - end, 0));
            if (difference >= distance) continue;
            adjacent = item;
            adjacentRow = group;
            distance = difference;
            if (difference == 0) break;
        }
        return adjacent;
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && adapter != null) requestInitialFocus();
    }

    private int availableWidth() { return (int) (getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density) - 96; }
    private int columns() { return Math.max(2, Math.min(5, (availableWidth() + 16) / 160)); }
    private int cardWidth() { return Math.max(100, (availableWidth() - 16 * (columns() - 1)) / columns()); }

    private void updateStatus() {
        binding.more.setVisibility(page > 0 && page < totalPages ? View.VISIBLE : View.GONE);
        binding.more.setEnabled(!tmdbLoading);
        setStatusText(binding.more, getString(tmdbError ? R.string.library_retry : R.string.library_search_more));
        boolean hasResults = adapter.firstCardPosition() >= 0;
        int progress = searchProgress();
        boolean pending = progress != 0 || renderPending;
        int empty = pending ? (progress != 0 ? progress : R.string.library_search_loading_works)
                : tmdbError || sourceError ? R.string.library_search_unavailable : R.string.library_search_empty;
        binding.searchMessage.setVisibility(hasResults ? View.GONE : View.VISIBLE);
        if (!hasResults) {
            setStatusText(binding.emptyMessage, getString(empty));
        }
        binding.retrySearch.setVisibility(!hasResults && !pending && (tmdbError || sourceError) ? View.VISIBLE : View.GONE);
        // Empty/error responses can finish without another RecyclerView layout.
        requestInitialFocus();
    }

    private int searchProgress() {
        if (tmdbLoading && page > 0) return R.string.library_search_loading_more;
        if (tmdbLoading && sourceLoading) return R.string.library_search_pending;
        if (tmdbLoading) return R.string.library_search_loading_works;
        return sourceLoading ? R.string.library_search_loading_sources : 0;
    }

    private void setStatusText(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    private boolean isInactive() { return isFinishing() || isDestroyed(); }
    @Override protected void onDestroy() {
        generation++;
        binding.results.removeCallbacks(matchPending);
        binding.results.getViewTreeObserver().removeOnGlobalLayoutListener(focusFirst);
        sourceBar.cancelPendingSelection();
        if (matcher != null) matcher.shutdownNow();
        sourceSearch.stop(); TmdbLibraryApi.cancel(tag); super.onDestroy();
    }
}
