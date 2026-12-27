package com.shot.premium;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class MainActivity extends Activity {
    static final String HOME = "http://" + Engine.VHOST + "/";
    private static final int BG = 0xFF070B12;

    private WebView web;
    private Engine engine;
    private FrameLayout root;
    private ProgressBar progress;
    private View errorView;
    private TextView errorText;
    private View fullscreenView;
    private WebChromeClient.CustomViewCallback fullscreenCb;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(BG);
        w.setNavigationBarColor(BG);
        w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 21) {
            w.setStatusBarColor(BG);
            w.setNavigationBarColor(BG);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);

        engine = new Engine(this);
        web = new WebView(this);
        web.setBackgroundColor(BG);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setLoadsImagesAutomatically(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setTextZoom(100);
        s.setUserAgentString(s.getUserAgentString().replace("; wv", ""));
        if (Build.VERSION.SDK_INT >= 21) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
            CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        }
        if (Build.VERSION.SDK_INT >= 26) {
            web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }

        web.addJavascriptInterface(new Bridge(), "Android");

        progress = new ProgressBar(this);
        progress.setIndeterminate(true);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(96, 96);
        plp.gravity = android.view.Gravity.CENTER;
        root.addView(progress, plp);

        errorView = buildErrorView();
        errorView.setVisibility(View.GONE);
        root.addView(errorView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request == null ? null : request.getUrl();
                if (u == null) return false;
                if (Engine.VHOST.equalsIgnoreCase(u.getHost())) return false;
                openExternal(u.toString());
                return true;
            }

            @Override
            @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url == null) return false;
                Uri u = Uri.parse(url);
                if (Engine.VHOST.equalsIgnoreCase(u.getHost())) return false;
                openExternal(url);
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                try {
                    Uri u = request == null ? null : request.getUrl();
                    if (u == null || !Engine.VHOST.equalsIgnoreCase(u.getHost())) return null;
                    String path = u.getPath();
                    if (path == null || path.isEmpty()) path = "/";
                    if (path.equals("/") || path.equals("/index.html")) return engine.asset("index.html", "text/html");
                    if (path.equals("/hls.min.js")) return engine.asset("hls.min.js", "application/javascript");
                    if (path.startsWith("/api/")) return engine.handleApi(path, u);
                    if (path.equals("/proxy")) return engine.handleProxy(request, u);
                    return engine.simple(404, "Not Found", "text/plain", "not found");
                } catch (Exception e) {
                    return engine.simple(500, "Internal Server Error", "text/plain", String.valueOf(e.getMessage()));
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    showError(error == null ? "تعذر التحميل" : String.valueOf(error.getDescription()));
                }
            }

            @Override
            @SuppressWarnings("deprecation")
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                if (Build.VERSION.SDK_INT < 23) showError(description);
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, android.net.http.SslError error) {
                String host = "";
                try { if (error != null && error.getUrl() != null) host = Uri.parse(error.getUrl()).getHost(); } catch (Exception ignored) { }
                if ("127.0.0.1".equals(host) || "localhost".equals(host)) handler.proceed();
                else handler.cancel();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                enterFullscreen(view, callback);
            }

            @Override
            public void onHideCustomView() {
                exitFullscreen();
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage msg) {
                return false;
            }
        });

        web.loadUrl(HOME);
    }

    private View buildErrorView() {
        FrameLayout f = new FrameLayout(this);
        f.setBackgroundColor(BG);
        TextView tv = new TextView(this);
        tv.setText("تعذر تحميل التطبيق.\nاضغط لإعادة المحاولة");
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(16);
        tv.setGravity(android.view.Gravity.CENTER);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        f.addView(tv, lp);
        f.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                errorView.setVisibility(View.GONE);
                progress.setVisibility(View.VISIBLE);
                web.reload();
            }
        });
        return f;
    }

    private void showError(String msg) {
        progress.setVisibility(View.GONE);
        errorView.setVisibility(View.VISIBLE);
    }

    private void enterFullscreen(View view, WebChromeClient.CustomViewCallback callback) {
        if (fullscreenView != null) {
            if (callback != null) callback.onCustomViewHidden();
            return;
        }
        fullscreenView = view;
        fullscreenCb = callback;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(view, lp);
        web.setVisibility(View.GONE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        applyImmersive(true);
    }

    private void exitFullscreen() {
        if (fullscreenView == null) return;
        View v = fullscreenView;
        fullscreenView = null;
        root.removeView(v);
        web.setVisibility(View.VISIBLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        applyImmersive(false);
        WebChromeClient.CustomViewCallback cb = fullscreenCb;
        fullscreenCb = null;
        if (cb != null) {
            try { cb.onCustomViewHidden(); } catch (Exception ignored) { }
        }
    }

    private void applyImmersive(boolean on) {
        View decor = getWindow().getDecorView();
        if (on) {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        } else {
            decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private void openExternal(String url) {
        if (url == null || url.isEmpty()) return;
        String low = url.toLowerCase(Locale.ROOT);
        if (!(low.startsWith("http://") || low.startsWith("https://") || low.startsWith("intent:") || low.startsWith("market:") || low.startsWith("vlc:"))) {
            toast("رابط غير مدعوم");
            return;
        }
        try {
            Intent i;
            if (low.startsWith("intent:")) {
                i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                i.setComponent(null);
            } else {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            toast("لا يوجد تطبيق لفتح هذا الرابط");
        } catch (Exception e) {
            toast("تعذر فتح الرابط");
        }
    }

    private void toast(String msg) {
        try { Toast.makeText(this, msg, Toast.LENGTH_SHORT).show(); } catch (Exception ignored) { }
    }

    public class Bridge {
        @JavascriptInterface
        public void openExternal(String url) {
            runOnUiThread(new Runnable() { public void run() { MainActivity.this.openExternal(url); } });
        }

        @JavascriptInterface
        public void share(String text) {
            if (text == null) return;
            try {
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("text/plain");
                i.putExtra(Intent.EXTRA_TEXT, text);
                Intent chooser = Intent.createChooser(i, "مشاركة");
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(chooser);
            } catch (Exception ignored) { }
        }

        @JavascriptInterface
        public void toast(String msg) {
            runOnUiThread(new Runnable() { public void run() { MainActivity.this.toast(msg); } });
        }

        @JavascriptInterface
        public void setKeepAwake(boolean on) {
            runOnUiThread(new Runnable() {
                public void run() {
                    if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                }
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (fullscreenView != null) {
            exitFullscreen();
            return;
        }
        if (web == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("(window.__back && window.__back()) ? 'true' : 'false'", new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String value) {
                if (!"true".equals(value)) {
                    try { finish(); } catch (Exception ignored) { }
                }
            }
        });
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                web.stopLoading();
                web.removeAllViews();
                web.destroy();
                web = null;
            }
        } catch (Exception ignored) { }
        super.onDestroy();
    }
}
