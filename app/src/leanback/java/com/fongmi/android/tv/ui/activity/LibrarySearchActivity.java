package com.fongmi.android.tv.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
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
import com.fongmi.android.tv.source.MediaIdentity;
import com.fongmi.android.tv.source.MediaMatcher;
import com.fongmi.android.tv.ui.adapter.LibrarySearchAdapter;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.ui.custom.JetStreamDialogDecor;
import com.fongmi.android.tv.ui.custom.LibraryPalette;
import com.fongmi.android.tv.ui.custom.LibraryViews;
import com.fongmi.android.tv.utils.Notify;
import com.fongmi.android.tv.utils.SearchResultFilter;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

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
    private final Runnable focusFirst = this::requestInitialFocus;
    private ActivityLibrarySearchBinding binding;
    private LibrarySearchAdapter adapter;
    private SiteViewModel siteViewModel;
    private GridLayoutManager grid;
    private List<String> siteOrder = List.of();
    private Predicate<Vod> supplementFilter;
    private String keyword, type = "";
    private long person;
    private int page, totalPages = 1, generation, focusRequest;
    private boolean tmdbLoading, sourceLoading, tmdbError, sourceError, matching, matchScheduled, renderPending, initialFocus;
    private final ActivityResultLauncher<Intent> queryEditor = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != RESULT_OK || result.getData() == null || isInactive()) return;
                String query = result.getData().getStringExtra(SearchActivity.EXTRA_KEYWORD);
                if (query == null || query.isBlank() || query.equals(keyword)) return;
                keyword = query;
                type = "";
                updateQuery();
                reset(true);
            });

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
        LibraryViews.bindAppearance(binding.getRoot(), () -> {
            binding.getRoot().setBackgroundColor(LibraryPalette.surface());
            binding.title.setTextColor(LibraryPalette.primary());
            binding.status.setTextColor(LibraryPalette.secondary());
            binding.emptyMessage.setTextColor(LibraryPalette.secondary());
        });
        LibraryViews.applyTypeface(binding.title);
        LibraryViews.applyTypeface(binding.status);
        LibraryViews.applyTypeface(binding.emptyMessage);
        for (TextView control : new TextView[]{binding.editQuery, binding.filter, binding.filterMovies, binding.filterSeries,
                binding.relevance, binding.sources, binding.more, binding.retrySearch}) {
            LibraryViews.applyTypeface(control);
            LibraryViews.chip(control);
            LibraryViews.bindFocusMotion(control);
        }
        siteViewModel = new ViewModelProvider(this).get(SiteViewModel.class);
        siteViewModel.getAction().observe(this, result -> { if (result != null) Notify.show(result.getMsg()); });
        adapter = new LibrarySearchAdapter(cardWidth(), item -> {
            if (item.isAction()) siteViewModel.action(item.getSiteKey(), item.getAction());
            else LibraryNavigation.open(this, item, null);
        });
        grid = new GridLayoutManager(this, columns());
        grid.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) { return adapter.fullSpan(position) ? columns() : 1; }
        });
        grid.getSpanSizeLookup().setSpanIndexCacheEnabled(true);
        // Keep scrolled posters inside the list, away from the fixed search controls.
        binding.results.setClipChildren(true);
        binding.results.setLayoutManager(grid);
        binding.results.setItemAnimator(null);
        binding.results.setAdapter(adapter);
        binding.results.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override public void getItemOffsets(@NonNull Rect out, @NonNull View view, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                int position = parent.getChildAdapterPosition(view);
                if (position >= 0 && !adapter.fullSpan(position) && grid.getSpanSizeLookup().getSpanIndex(position, columns()) < columns() - 1) out.right = LibraryViews.dp(16);
            }
        });
        String requested = saved == null ? getIntent().getStringExtra(SearchActivity.EXTRA_KEYWORD) : saved.getString(SearchActivity.EXTRA_KEYWORD);
        keyword = requested == null ? "" : requested.trim();
        person = getIntent().getLongExtra("person", 0);
        if (saved != null) type = saved.getString("type", "");
        if (person > 0) {
            binding.title.setText(getString(R.string.library_credit_works, getIntent().getStringExtra("name")));
            binding.title.setVisibility(View.VISIBLE);
            binding.editQuery.setVisibility(View.GONE);
        } else {
            updateQuery();
        }
        binding.filters.setVisibility(person > 0 ? View.GONE : View.VISIBLE);
        reset(true);
    }
    @Override protected void initEvent() {
        binding.editQuery.setOnClickListener(view -> {
            cancelRequestedFocus();
            queryEditor.launch(SearchActivity.editQueryIntent(this, keyword));
        });
        binding.retrySearch.setOnClickListener(view -> {
            if (person == 0) binding.editQuery.requestFocus();
            reset(true);
        });
        binding.more.setOnClickListener(view -> load(page + 1));
        binding.filter.setOnClickListener(view -> selectType(""));
        binding.filterMovies.setOnClickListener(view -> selectType("movie"));
        binding.filterSeries.setOnClickListener(view -> selectType("tv"));
        binding.relevance.setOnClickListener(view -> {
            cancelRequestedFocus();
            int mode = BrowseExperienceSettings.getSearchFilterMode();
            JetStreamDialogDecor.setSingleChoiceItems(
                    new MaterialAlertDialogBuilder(this).setTitle(R.string.search_relevance_title),
                    getResources().getStringArray(R.array.search_relevance_modes), mode, (dialog, selected) -> {
                        dialog.dismiss();
                        if (selected == mode) return;
                        BrowseExperienceSettings.putSearchFilterMode(selected);
                        updateRelevance();
                        scheduleMatch();
                    }).show();
        });
        binding.sources.setOnClickListener(view -> chooseSource());
        binding.results.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(@NonNull RecyclerView recycler, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) cancelRequestedFocus();
            }

            @Override public void onScrolled(@NonNull RecyclerView recycler, int dx, int dy) {
                if (dy > 0 && !tmdbLoading && !tmdbError && page < totalPages && grid.findFirstVisibleItemPosition() < snapshot.works().size()
                        && grid.findLastVisibleItemPosition() >= snapshot.works().size() - columns()) load(page + 1);
            }
        });
    }

    private void chooseSource() {
        List<LibrarySearchAdapter.Row> sites = adapter.sourceSections();
        if (sites.size() <= 1) {
            focusResult(adapter.firstSourcePosition());
            return;
        }
        cancelRequestedFocus();
        String[] labels = sites.stream().map(LibrarySearchAdapter.Row::getHeading).toArray(String[]::new);
        JetStreamDialogDecor.setSingleChoiceItems(
                new MaterialAlertDialogBuilder(this).setTitle(R.string.library_search_sources), labels, -1, (dialog, selected) -> {
                    dialog.dismiss();
                    String key = sites.get(selected).getKey();
                    binding.results.post(() -> focusResult(adapter.positionOf(key)));
                }).show();
    }

    private void updateRelevance() {
        int mode = BrowseExperienceSettings.getSearchFilterMode();
        supplementFilter = SearchResultFilter.matcher(keyword, mode);
        binding.relevance.setText(mode == 2 ? R.string.search_relevance_strict
                : mode == 1 ? R.string.search_relevance_related : R.string.search_relevance_legacy);
    }

    private void updateQuery() {
        binding.editQuery.setText(keyword.isEmpty() ? getString(R.string.home_search) : keyword);
        binding.editQuery.setContentDescription(keyword.isEmpty() ? getString(R.string.home_search) : getString(R.string.library_search_edit_query, keyword));
    }

    private void selectType(String selected) {
        if (type.equals(selected)) return;
        type = selected;
        reset(false);
    }

    private void reset(boolean focusResults) {
        generation++;
        focusRequest++;
        binding.results.removeCallbacks(matchPending);
        binding.results.removeCallbacks(focusFirst);
        if (matcher != null) matcher.shutdownNow();
        matcher = Executors.newSingleThreadExecutor(runnable -> new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            runnable.run();
        }, "library-match"));
        sourceSearch.stop(); TmdbLibraryApi.cancel(tag);
        // A running old session owns its index until cancellation completes; reset never waits for it.
        index = new LibrarySearchIndex();
        snapshot = new LibrarySearchIndex.Snapshot(List.of(), List.of(), 0);
        pendingWorks.clear(); pendingSources.clear(); adapter.clearRows();
        List<Site> sites = VodConfig.get().getSites();
        siteOrder = sites.stream().filter(Site::isSearchable).map(Site::getKey).toList();
        updateRelevance();
        page = 0; totalPages = 1;
        tmdbLoading = matching = matchScheduled = renderPending = false; initialFocus = focusResults;
        sourceLoading = person == 0 && !keyword.isEmpty();
        sourceError = tmdbError = false;
        binding.filter.setSelected(type.isEmpty());
        binding.filterMovies.setSelected("movie".equals(type));
        binding.filterSeries.setSelected("tv".equals(type));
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
        else TmdbLibraryApi.search(keyword, type, targetPage, BuildConfig.TMDB_API_KEY, tag, listener);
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
        String selectedType = type;
        Predicate<Vod> filter = supplementFilter;
        List<String> orderedSites = siteOrder;
        LibrarySearchIndex current = index;
        List<List<Vod>> works = new ArrayList<>(pendingWorks), sources = new ArrayList<>(pendingSources);
        pendingWorks.clear(); pendingSources.clear();
        matcher.execute(() -> {
            try {
                for (List<Vod> items : works) current.addWorks(items);
                for (List<Vod> items : sources) current.addSources(items.stream().filter(item -> {
                    if (item == null) return false;
                    if (item.isFolder() || item.isAction()) return true;
                    MediaIdentity.Kind kind = MediaMatcher.kind(item.getTypeName());
                    return selectedType.isEmpty() || kind == MediaIdentity.Kind.UNKNOWN
                            || kind == ("movie".equals(selectedType) ? MediaIdentity.Kind.MOVIE : MediaIdentity.Kind.SERIES);
                }).toList());
                if (Thread.currentThread().isInterrupted()) return;
                LibrarySearchIndex.Snapshot ready;
                try { ready = current.snapshot(filter); } catch (java.util.concurrent.CancellationException cancelled) { return; }
                List<LibrarySearchAdapter.Row> rows = adapter.rows(ready, orderedSites);
                binding.results.post(() -> {
                    if (isInactive() || ticket != generation) return;
                    matching = false;
                    if (filter != supplementFilter) {
                        scheduleMatch();
                        return;
                    }
                    snapshot = ready;
                    boolean newer = !pendingWorks.isEmpty() || !pendingSources.isEmpty();
                    renderPending = true;
                    adapter.submitRows(rows, binding.results, () -> {
                        if (isInactive() || ticket != generation || filter != supplementFilter) return;
                        renderPending = matching || matchScheduled || !pendingWorks.isEmpty() || !pendingSources.isEmpty();
                        updateStatus();
                        requestInitialFocus();
                    });
                    updateStatus();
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

    private void requestInitialFocus() {
        if (!initialFocus || isInactive() || !hasWindowFocus() || adapter.getItemCount() == 0) return;
        int position = 0;
        while (position < adapter.getItemCount() && adapter.isHeader(position)) position++;
        if (position == adapter.getItemCount()) return;
        RecyclerView.ViewHolder first = binding.results.findViewHolderForAdapterPosition(position);
        if (first != null && first.itemView.requestFocus()) initialFocus = false;
        else { binding.results.removeCallbacks(focusFirst); binding.results.postDelayed(focusFirst, 32); }
    }

    private View selectedFilter() {
        return "movie".equals(type) ? binding.filterMovies : "tv".equals(type) ? binding.filterSeries : binding.filter;
    }

    private boolean isToolbarControl(View view) {
        return view == binding.editQuery || view == binding.filter || view == binding.filterMovies
                || view == binding.filterSeries || view == binding.relevance || view == binding.sources;
    }

    private void cancelRequestedFocus() {
        initialFocus = false;
        focusRequest++;
        binding.results.removeCallbacks(focusFirst);
    }

    /** The toolbar and the grid are separate focus groups; async arrivals never undo a remote action. */
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && adapter != null) {
            int key = event.getKeyCode();
            if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN
                    || key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT
                    || key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) {
                cancelRequestedFocus();
            }
            View focused = getCurrentFocus();
            if (key == KeyEvent.KEYCODE_DPAD_DOWN && isToolbarControl(focused)) {
                if (adapter.getItemCount() > 0) {
                    int position = Math.max(adapter.firstCardPosition(), grid.findFirstCompletelyVisibleItemPosition());
                    focusResult(position);
                    return true;
                }
                if (binding.retrySearch.isShown()) return binding.retrySearch.requestFocus();
            }
            if (key == KeyEvent.KEYCODE_DPAD_UP && focused != null && person == 0) {
                View card = binding.results.findContainingItemView(focused);
                int position = card == null ? RecyclerView.NO_POSITION : binding.results.getChildAdapterPosition(card);
                int first = adapter.firstCardPosition();
                if (position >= 0 && first >= 0 && grid.getSpanSizeLookup().getSpanGroupIndex(position, columns())
                        == grid.getSpanSizeLookup().getSpanGroupIndex(first, columns())) {
                    selectedFilter().requestFocus();
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void focusResult(int position) {
        initialFocus = false;
        if (position < 0) return;
        while (position < adapter.getItemCount() && adapter.isHeader(position)) position++;
        String key = adapter.keyAt(position);
        if (key != null) focusResult(key, generation, ++focusRequest, 0);
    }

    private void focusResult(String key, int ticket, int request, int attempt) {
        if (ticket != generation || request != focusRequest || isInactive()) return;
        int position = adapter.positionOf(key);
        if (position < 0) return;
        RecyclerView.ViewHolder holder = binding.results.findViewHolderForAdapterPosition(position);
        if (holder != null && holder.itemView.requestFocus()) return;
        if (attempt == 0) grid.scrollToPositionWithOffset(position, LibraryViews.dp(8));
        if (attempt < 12) {
            binding.results.postOnAnimation(() -> focusResult(key, ticket, request, attempt + 1));
        }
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
        boolean hasSources = adapter.firstSourcePosition() >= 0;
        if (!hasSources && binding.sources.hasFocus()) selectedFilter().requestFocus();
        binding.sources.setVisibility(hasSources ? View.VISIBLE : View.GONE);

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

        String text = "";
        if (hasResults) {
            text = getString(R.string.library_search_result_count, snapshot.works().size() + snapshot.supplements().size());
            int detail = progress;
            if (detail == 0 && tmdbError) detail = page > 0 ? R.string.library_search_more_error : R.string.library_search_metadata_unavailable;
            if (detail == 0 && sourceError) detail = R.string.library_search_sources_unavailable;
            if (detail != 0) text = getString(R.string.library_search_status_detail, text, getString(detail));
        }
        setStatusText(binding.status, text);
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
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString(SearchActivity.EXTRA_KEYWORD, keyword);
        state.putString("type", type);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() {
        generation++; binding.results.removeCallbacks(matchPending); binding.results.removeCallbacks(focusFirst);
        if (matcher != null) matcher.shutdownNow();
        sourceSearch.stop(); TmdbLibraryApi.cancel(tag); super.onDestroy();
    }
}
