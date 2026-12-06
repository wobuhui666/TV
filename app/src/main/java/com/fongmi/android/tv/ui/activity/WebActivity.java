package com.fongmi.android.tv.ui.activity;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.R;
import com.fongmi.android.tv.bean.Result;
import com.fongmi.android.tv.bean.Web;
import com.fongmi.android.tv.databinding.ActivityWebBinding;
import com.fongmi.android.tv.setting.Setting;
import com.fongmi.android.tv.ui.base.BaseActivity;
import com.fongmi.android.tv.utils.Notify;
import com.github.catvod.utils.UriUtil;
import com.github.catvod.Init;
import com.github.catvod.utils.CallTimeout;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

public final class WebActivity extends BaseActivity {

    private static final String EXTRA_WEB = "web";

    private ActivityWebBinding binding;
    private WebView webView;
    private Web options;
    private final Runnable loginCheck = this::checkLogin;

    public static boolean openWeb(String json) {
        CallTimeout.requireDialogsAllowed();
        Web options = Web.objectFrom(json);
        Supplier<Activity> owner = Init.activityOwner();
        Activity activity = owner.get();
        if (activity == null || options == null) return false;
        if (Looper.myLooper() == Looper.getMainLooper()) return startInteractive(owner, activity, options);
        CallTimeout timeout = CallTimeout.current();
        CompletableFuture<Boolean> result = new CompletableFuture<>();
        CallTimeout.trackCurrent(result);
        App.post(() -> {
            if (result.isDone()) return;
            Runnable restore = timeout == null ? () -> {} : timeout.enter();
            try {
                result.complete(startInteractive(owner, activity, options));
            } catch (RuntimeException error) {
                result.complete(false);
            } finally {
                restore.run();
            }
        });
        try {
            return result.get(1, TimeUnit.SECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | java.util.concurrent.CancellationException error) {
        }
        result.cancel(false);
        return false;
    }

    private static boolean startInteractive(Supplier<Activity> owner, Activity activity, Web options) {
        CallTimeout.requireDialogsAllowed();
        if (owner.get() != activity || activity != App.activity()) return false;
        return start(activity, options);
    }

    private static boolean openWeb(Activity activity, Web options) {
        if (activity == null || options == null || !options.isValid()) return false;
        App.post(() -> start(activity, options));
        return true;
    }

    public static void handleAction(Activity activity, Result result) {
        if (result == null) return;
        Web options = result.takeWeb();
        if (options != null && !openWeb(activity, options)) {
            Notify.show(R.string.error_play_url);
            return;
        }
        Notify.show(result.getMsg());
    }

    public static String getUserAgent() {
        String userAgent = Setting.getUa();
        return userAgent.isEmpty() ? WebSettings.getDefaultUserAgent(App.get()) : userAgent;
    }

    private static boolean start(Activity activity, Web options) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (activity instanceof LifecycleOwner owner && !owner.getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) return false;
        Intent intent = new Intent(activity, WebActivity.class).putExtra(EXTRA_WEB, App.gson().toJson(options));
        activity.startActivity(intent);
        if (activity instanceof VideoActivity) activity.finish();
        return true;
    }

    @Override
    protected ActivityWebBinding getBinding() {
        return binding = ActivityWebBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView(Bundle savedInstanceState) {
        if (!initOptions(Web.objectFrom(getIntent().getStringExtra(EXTRA_WEB)))) return;
        webView = createWebView();
        binding.container.addView(webView, new ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        webView.loadUrl(options.getUrl());
        webView.requestFocus();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private WebView createWebView() {
        WebView view = new WebView(this);
        WebSettings setting = view.getSettings();
        setting.setSupportZoom(true);
        setting.setUseWideViewPort(true);
        setting.setDatabaseEnabled(true);
        setting.setDomStorageEnabled(true);
        setting.setJavaScriptEnabled(true);
        setting.setBuiltInZoomControls(true);
        setting.setDisplayZoomControls(false);
        setting.setLoadWithOverviewMode(true);
        String userAgent = Setting.getUa();
        if (!userAgent.isEmpty()) setting.setUserAgentString(userAgent);
        setting.setMediaPlaybackRequiresUserGesture(false);
        setting.setJavaScriptCanOpenWindowsAutomatically(false);
        setting.setAllowContentAccess(false);
        setting.setAllowFileAccess(false);
        setting.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager manager = CookieManager.getInstance();
        manager.setAcceptCookie(true);
        manager.setAcceptThirdPartyCookies(view, true);
        view.setWebChromeClient(new WebChromeClient());
        view.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(@NonNull WebView web, @NonNull WebResourceRequest request) {
                Uri uri = request.getUrl();
                if ("tv-spider://close".equals(uri.toString())) {
                    finish();
                    return true;
                }
                String scheme = UriUtil.scheme(uri);
                return !"http".equals(scheme) && !"https".equals(scheme);
            }
        });
        return view;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        Web next = Web.objectFrom(intent.getStringExtra(EXTRA_WEB));
        if (!initOptions(next) || webView == null || options.getUrl().equals(webView.getUrl())) return;
        webView.loadUrl(options.getUrl());
    }

    private boolean initOptions(Web next) {
        options = next;
        if (options == null) {
            finish();
            return false;
        }
        options.snapshot(url -> CookieManager.getInstance().getCookie(url));
        if (webView != null) {
            webView.removeCallbacks(loginCheck);
            if (options.hasCookies()) webView.postDelayed(loginCheck, 1000);
        }
        return true;
    }

    private void checkLogin() {
        if (webView == null || options == null || !options.hasCookies() || isFinishing()) return;
        if (options.isComplete(webView.getUrl(), url -> CookieManager.getInstance().getCookie(url))) {
            CookieManager.getInstance().flush();
            finish();
            return;
        }
        webView.postDelayed(loginCheck, 1000);
    }

    @Override
    protected boolean customWall() {
        return false;
    }

    @Override
    protected void onBackInvoked() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        super.onBackInvoked();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            webView.removeCallbacks(loginCheck);
            if (options != null && options.hasCookies()) webView.postDelayed(loginCheck, 1000);
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.removeCallbacks(loginCheck);
            webView.onPause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            binding.container.removeView(webView);
            webView.removeCallbacks(loginCheck);
            webView.stopLoading();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}
