package com.fongmi.android.tv.model;

import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.fongmi.android.tv.Constant;
import com.fongmi.android.tv.api.SiteApi;
import com.fongmi.android.tv.api.config.VodConfig;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Config;
import com.fongmi.android.tv.bean.Site;
import com.fongmi.android.tv.exception.ExtractException;
import com.fongmi.android.tv.event.RefreshEvent;
import com.fongmi.android.tv.player.extractor.Source;
import com.fongmi.android.tv.source.health.SourceHealthManager;
import com.fongmi.android.tv.ui.dialog.SourceActionUi;
import com.github.catvod.Init;
import com.github.catvod.utils.Trans;

import java.util.HashMap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public class SiteViewModel extends ViewModel {

    private final MutableLiveData<Result> result;
    private final MutableLiveData<Result> player;
    private final MutableLiveData<Result> search;
    private final MutableLiveData<Result> action;

    private final ViewModelTaskRunner<TaskType> tasks;
    private final ViewModelSearchRunner searches;
    private SourceActionUi actionUi;
    private Consumer<Result> homeOutput;
    private Config homeConfig;
    private Site homeSite;
    private boolean loadingHome;

    public SiteViewModel() {
        result = new MutableLiveData<>();
        player = new MutableLiveData<>();
        search = new MutableLiveData<>();
        action = new MutableLiveData<>();
        tasks = new ViewModelTaskRunner<>(TaskType.class);
        searches = new ViewModelSearchRunner();
    }

    public LiveData<Result> getResult() {
        return result;
    }

    public LiveData<Result> getPlayer() {
        return player;
    }

    public LiveData<Result> getSearch() {
        return search;
    }

    public LiveData<Result> getAction() {
        return action;
    }

    public SiteViewModel init() {
        homeOutput = null;
        homeConfig = null;
        homeSite = null;
        loadingHome = false;
        cancelAction();
        searches.stop();
        tasks.cancelAll();
        search.setValue(null);
        result.setValue(null);
        player.setValue(null);
        action.setValue(null);
        return this;
    }

    public void homeContent() {
        homeContent(VodConfig.get().getHome(), result::setValue);
    }

    /** Captures the selected source before dispatch, so a later switch cannot change this request. */
    public void homeContent(Site site, Consumer<Result> onResult) {
        homeConfig = VodConfig.get().getConfig();
        homeSite = site;
        homeOutput = onResult;
        loadingHome = true;
        loadHomeContent(false);
    }

    public void refreshHomeContent(Site site) {
        if (site.isEmpty()) return;
        if (homeOutput == null || homeSite != site || homeConfig != VodConfig.get().getConfig()) {
            homeConfig = VodConfig.get().getConfig();
            homeSite = site;
            homeOutput = result::setValue;
            loadingHome = true;
        }
        loadHomeContent(true);
    }

    private void loadHomeContent(boolean notifyCategories) {
        Config config = homeConfig;
        Site site = homeSite;
        Consumer<Result> output = homeOutput;
        BooleanSupplier current = () -> config == VodConfig.get().getConfig()
                && (site == VodConfig.get().getHome() || site.isEmpty() && VodConfig.get().getHome().isEmpty())
                && (site.isEmpty() || site == VodConfig.get().getSite(site.getKey()));
        tasks.execute(TaskType.RESULT, Constant.TIMEOUT_VOD, () -> SiteApi.homeContent(site), value -> {
            if (!current.getAsBoolean()) return;
            boolean success = value != null && value.getCode() == 0;
            if (!loadingHome && !success) return;
            loadingHome = false;
            output.accept(value == null ? Result.empty() : value);
            if (notifyCategories && success && current.getAsBoolean()) RefreshEvent.homeContentLoaded(config, site.getKey(), value);
        }, error -> {
            if (!current.getAsBoolean()) return;
            // A failed background refresh must leave the last usable categories intact.
            if (loadingHome) output.accept(error instanceof ExtractException ? Result.error(error.getMessage()) : Result.empty());
            loadingHome = false;
            error.printStackTrace();
        });
    }

    public void categoryContent(String key, String tid, String page, boolean filter, HashMap<String, String> extend) {
        HashMap<String, String> requestExtend = new HashMap<>(extend);
        execute(TaskType.RESULT, result, () -> SiteApi.categoryContent(key, tid, page, filter, requestExtend));
    }

    public void action(String key, String act) {
        if (Init.activity() instanceof FragmentActivity owner) action(owner, owner, key, act, () -> true);
    }

    public void action(FragmentActivity owner, LifecycleOwner page, String key, String act, BooleanSupplier isCurrentPage) {
        var config = VodConfig.get().getConfig();
        Site site = VodConfig.get().getSite(key);
        executeAction(owner, page, key + "\n" + act, () -> isCurrentPage.getAsBoolean()
                && config == VodConfig.get().getConfig() && site == VodConfig.get().getSite(key), () -> SiteApi.action(key, act));
    }

    /** Legacy list sources use detailContent for configuration buttons as well as videos. */
    public void openListItem(FragmentActivity owner, LifecycleOwner page, String key, String id,
                             BooleanSupplier isCurrentPage, Consumer<Result> onPlayable) {
        var config = VodConfig.get().getConfig();
        Site site = VodConfig.get().getSite(key);
        SourceHealthManager.Attempt attempt = SourceHealthManager.attempt(key, SourceHealthManager.Phase.DETAIL);
        executeAction(owner, page, key + "\ndetail:" + id, () -> isCurrentPage.getAsBoolean()
                && config == VodConfig.get().getConfig() && site == VodConfig.get().getSite(key),
                () -> {
                    attempt.start();
                    try { return SiteApi.detailContent(key, id); }
                    finally { attempt.finish(); }
                }, (value, error) -> {
                    attempt.complete(error == null ? value : null, error);
                    if (error == null && value != null && !value.getVod().getFlags().isEmpty()) onPlayable.accept(value);
                    else action.setValue(value);
                }, true);
    }

    void executeAction(FragmentActivity owner, LifecycleOwner page, BooleanSupplier isCurrentPage, Callable<Result> callable) {
        executeAction(owner, page, "source-action", isCurrentPage, callable);
    }

    private void executeAction(FragmentActivity owner, LifecycleOwner page, String actionKey, BooleanSupplier isCurrentPage, Callable<Result> callable) {
        executeAction(owner, page, actionKey, isCurrentPage, callable, (value, error) -> action.setValue(value));
    }

    private void executeAction(FragmentActivity owner, LifecycleOwner page, String actionKey, BooleanSupplier isCurrentPage,
                               Callable<Result> callable, BiConsumer<Result, Throwable> onResult) {
        executeAction(owner, page, actionKey, isCurrentPage, callable, onResult, false);
    }

    private void executeAction(FragmentActivity owner, LifecycleOwner page, String actionKey, BooleanSupplier isCurrentPage,
                               Callable<Result> callable, BiConsumer<Result, Throwable> onResult, boolean retainCallingPage) {
        SourceActionUi request = SourceActionUi.start(owner, page, actionKey, isCurrentPage,
                () -> tasks.cancel(TaskType.ACTION), retainCallingPage);
        if (request == null) return;
        actionUi = request;
        Runnable restore = Init.enterActivity(request);
        try {
            tasks.execute(TaskType.ACTION, Constant.TIMEOUT_VOD, callable, value -> {
                request.finishAction(value != null && (!value.getMsg().isEmpty() || !value.getVod().getFlags().isEmpty() || value.hasWeb()));
                onResult.accept(value, null);
            }, error -> {
                request.cancel();
                onResult.accept(error instanceof ExtractException ? Result.error(error.getMessage()) : Result.empty(), error);
                error.printStackTrace();
            });
        } finally {
            restore.run();
        }
    }

    public void cancelAction() {
        if (actionUi != null) actionUi.cancel();
        actionUi = null;
        tasks.cancel(TaskType.ACTION);
    }

    public void detailContent(String key, String id) {
        detailContent(key, id, null);
    }

    public void detailContent(String key, String id, String prefetched) {
        if (prefetched != null) execute(TaskType.RESULT, result, () -> Result.fromJson(prefetched));
        else executeHealth(key, SourceHealthManager.Phase.DETAIL, () -> SiteApi.detailContent(key, id));
    }

    public void playerContent(String key, String flag, String id) {
        Source.ResolveRequest request = Source.get().beginResolve();
        execute(TaskType.PLAYER, player, () -> SiteApi.playerContent(request, key, flag, id));
    }

    public void searchContent(Site site, String keyword, boolean quick, String page) {
        if (quick && !site.isQuickSearch()) execute(TaskType.RESULT, result, () -> Result.empty());
        else executeHealth(site.getKey(), SourceHealthManager.Phase.SEARCH, SearchTask.create(site, keyword, quick, page));
    }

    public void searchContent(List<Site> sites, String keyword, boolean quick) {
        List<Site> ordered = SourceHealthManager.sort(sites);
        if (quick) ordered.removeIf(site -> !site.isQuickSearch());
        searches.start(ordered, site -> SearchTask.create(site, keyword, quick), search::setValue);
    }

    /** Uses the same global concurrency budget and generation cancellation as ordinary search. */
    public void searchRawContent(List<Site> sites, String keyword) {
        String query = Trans.t2s(keyword);
        searches.start(SourceHealthManager.sort(sites), site -> () -> SiteApi.searchRawContent(site, query, false, "1", null), search::setValue);
    }

    private void executeHealth(String siteKey, SourceHealthManager.Phase phase, Callable<Result> callable) {
        SourceHealthManager.Attempt attempt = SourceHealthManager.attempt(siteKey, phase);
        tasks.execute(TaskType.RESULT, Constant.TIMEOUT_VOD, () -> {
            attempt.start();
            try { return callable.call(); }
            finally { attempt.finish(); }
        }, value -> {
            attempt.complete(value, null);
            result.setValue(value);
        }, error -> {
            attempt.complete(null, error);
            if (error instanceof ExtractException) result.setValue(Result.error(error.getMessage()));
            else result.setValue(Result.empty());
            error.printStackTrace();
        });
    }

    private void execute(TaskType type, MutableLiveData<Result> liveData, Callable<Result> callable) {
        execute(type, liveData::setValue, callable);
    }

    private void execute(TaskType type, Consumer<Result> onResult, Callable<Result> callable) {
        tasks.execute(type, Constant.TIMEOUT_VOD, callable, onResult, error -> {
            if (error instanceof ExtractException) onResult.accept(Result.error(error.getMessage()));
            else onResult.accept(Result.empty());
            error.printStackTrace();
        });
    }

    public void stopSearch() {
        searches.stop();
    }

    @Override
    protected void onCleared() {
        homeOutput = null;
        cancelAction();
        stopSearch();
        tasks.cancelAll();
    }

    private record SearchTask(Site site, String keyword, boolean quick, String page) implements Callable<Result> {

        private static final String FIRST_PAGE = "1";

        SearchTask {
            keyword = Trans.t2s(keyword);
        }

        private static SearchTask create(Site site, String keyword, boolean quick) {
            return create(site, keyword, quick, FIRST_PAGE);
        }

        private static SearchTask create(Site site, String keyword, boolean quick, String page) {
            return new SearchTask(site, keyword, quick, page);
        }

        @Override
        public Result call() throws Exception {
            if (quick && !site.isQuickSearch()) return Result.empty();
            return SiteApi.searchContent(site, keyword, quick, page);
        }
    }

    private enum TaskType {RESULT, PLAYER, ACTION}
}
