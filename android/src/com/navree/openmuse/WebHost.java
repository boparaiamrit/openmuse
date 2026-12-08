package com.navree.openmuse;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Sets up a WebView for OpenMuse's UI: pages come from the APK's assets at
 * https://appassets.androidplatform.net/ (a secure origin, no local server),
 * the bridge is attached, and any other navigation leaves the app.
 */
final class WebHost {
    static final String ORIGIN = "https://appassets.androidplatform.net";
    private static final Map<String, String> MIME = new HashMap<>();
    static {
        MIME.put("html", "text/html");
        MIME.put("js", "text/javascript");
        MIME.put("css", "text/css");
        MIME.put("svg", "image/svg+xml");
        MIME.put("png", "image/png");
        MIME.put("jpg", "image/jpeg");
        MIME.put("webp", "image/webp");
        MIME.put("json", "application/json");
        MIME.put("wasm", "application/wasm");
        MIME.put("riv", "application/octet-stream");
        MIME.put("woff2", "font/woff2");
    }

    private WebHost() {}

    static boolean isOurs(String url) { return url != null && (url.startsWith(ORIGIN + "/") || url.startsWith("about:")); }

    /** Allows only http, https, and mailto links to leave the WebView. */
    static Uri safeExternalUri(String url) {
        if (url == null) return null;
        Uri u = Uri.parse(url);
        String s = u.getScheme() == null ? "" : u.getScheme().toLowerCase();
        return (s.equals("http") || s.equals("https") || s.equals("mailto")) ? u : null;
    }

    /** Serves /path from assets/web/path, or null for anything else. */
    static WebResourceResponse serve(Context c, Uri u) {
        if (u == null || !"https".equals(u.getScheme()) || !"appassets.androidplatform.net".equals(u.getHost())) return null;
        String path = u.getPath() == null ? "/" : u.getPath();
        if (path.equals("/")) path = "/index.html";
        if (path.contains("..")) return notFound();
        try {
            InputStream in;
            try {
                in = c.getAssets().open("web" + path);
            } catch (Exception first) {
                in = c.getAssets().open("web" + path.replace('/', '\\'));
            }
            String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase();
            String mime = MIME.containsKey(ext) ? MIME.get(ext) : "application/octet-stream";
            WebResourceResponse r = new WebResourceResponse(mime, mime.startsWith("text") || mime.contains("json") || mime.contains("svg") ? "utf-8" : null, in);
            Map<String, String> h = new HashMap<>();
            h.put("Cache-Control", "no-cache");
            h.put("X-Content-Type-Options", "nosniff");
            r.setResponseHeaders(h);
            return r;
        } catch (Exception e) {
            return notFound();
        }
    }

    static WebResourceResponse notFound() {
        WebResourceResponse r = new WebResourceResponse("text/plain", "utf-8", new java.io.ByteArrayInputStream(new byte[0]));
        r.setStatusCodeAndReasonPhrase(404, "Not Found");
        return r;
    }

    /** Builds a WebView for a host (app, bubble or assistant). */
    static WebView create(final Host host, boolean transparent) {
        final Context c = host.context();
        WebView web = new WebView(c);
        web.setBackgroundColor(transparent ? Color.TRANSPARENT : Color.parseColor("#08090C"));
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        Gpu.accelerateWebView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setGeolocationEnabled(false);
        web.addJavascriptInterface(new Bridge(host), "MuseBridge");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                WebResourceResponse r = serve(c, req.getUrl());
                if (r != null) return r;
                // nothing else may load inside our pages (no network, no CDN)
                return notFound();
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                String url = req.getUrl().toString();
                if (isOurs(url)) return false;
                host.openExternal(url);
                return true;
            }
        });
        Brain.get(c).attach(web);
        return web;
    }

    static void destroy(WebView web) {
        if (web == null) return;
        Brain b = Brain.peek();
        if (b != null) b.detach(web);
        try { web.destroy(); } catch (Exception ignored) {}
    }
}
