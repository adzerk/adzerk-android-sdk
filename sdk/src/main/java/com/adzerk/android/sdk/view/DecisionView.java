package com.adzerk.android.sdk.view;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import com.adzerk.android.sdk.AdzerkSdk;
import com.adzerk.android.sdk.rest.Decision;
import com.adzerk.android.sdk.rest.FirePixelResponse;

import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * A view that shows a {@link Decision} and records its impression. It works for an ad from a programmatic (RTB)
 * partner and for a direct ad.
 * <p>
 * <pre>
 * {@code
 * DecisionView adView = findViewById(R.id.ad);
 * if (!adView.show(sdk, decision)) {
 *     // the SDK cannot show this decision (for example a custom template); render it in the app
 * }
 * }
 * </pre>
 * The view renders the ad markup in a WebView that has the size of the creative, so the pixels and scripts of the
 * bidder run. It fires the impression url of the decision one time, when the markup is loaded and the view is
 * attached to a window and visible. A decision that is shown again, in this view or in a different one (for example
 * in a recycled list item), records no second impression. When the user taps the ad, the view records the click and
 * opens the target. The view opens http and https urls only.
 * <p>
 * Use of this view is optional. An app that reads the {@link Decision} and calls
 * {@link AdzerkSdk#firePixel(String, AdzerkSdk.FirePixelListener)} itself continues to work.
 */
public class DecisionView extends FrameLayout {
    static final String TAG = DecisionView.class.getSimpleName();

    // Origin of the ad document. It lets protocol-relative urls in the markup resolve to https, and it is not a real host.
    static final String BASE_URL = "https://decision-view.invalid/";

    /**
     * Listener for the events of a {@link DecisionView}. All methods are optional.
     */
    public interface Listener {
        /**
         * The ad markup is loaded.
         */
        default void onAdLoaded(Decision decision) {
        }

        /**
         * The view fired the impression url of the decision.
         */
        default void onImpression(Decision decision) {
        }

        /**
         * The user tapped the ad. The click is recorded in all cases.
         *
         * @param url the url that the ad wants to open. For a direct ad this is the click url of the decision, which
         *            redirects to the target.
         * @return true if the app opens the url itself; false to let the view open it
         */
        default boolean onAdClicked(Decision decision, String url) {
            return false;
        }
    }

    // The longest time between a tap and the navigation that it starts
    static final long TAP_WINDOW_MS = 3000;

    static final int IMPRESSION_LOG_CAPACITY = 1000;

    // The impression urls that the views fired in this process, oldest first. An impression url identifies one
    // decision. Used on the main thread only.
    static final Set<String> firedImpressionUrls = new LinkedHashSet<>();

    AdzerkSdk sdk;
    Decision decision;
    Listener listener;
    WebView webView;

    boolean loaded;
    boolean impressionFired;

    // uptime of the last tap that did not start a click yet; 0 if there is none
    long tappedAt;

    public DecisionView(@NonNull Context context) {
        super(context);
    }

    public DecisionView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public DecisionView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    /**
     * Returns TRUE if {@link #show(AdzerkSdk, Decision)} can render the decision: an rtb content with HTML markup,
     * an html content, or a content with an 'imageUrl'.
     */
    public static boolean canShow(Decision decision) {
        return AdMarkup.from(decision) != null;
    }

    /**
     * Shows the decision in this view and replaces the ad that the view showed before. Call on the main thread.
     *
     * @param sdk       used to fire the impression and click urls
     * @param decision  the ad to show
     * @return false if the view cannot render the decision; the view is then empty and fires no impression
     */
    public boolean show(@NonNull AdzerkSdk sdk, Decision decision) {
        destroy();

        AdMarkup markup = AdMarkup.from(decision);
        if (markup == null) {
            return false;
        }

        try {
            webView = createWebView();
        } catch (RuntimeException e) {
            // the device has no usable WebView implementation
            Log.e(TAG, "Failed to create WebView", e);
            return false;
        }

        this.sdk = sdk;
        this.decision = decision;

        float density = getResources().getDisplayMetrics().density;
        int width = markup.width > 0 ? Math.round(markup.width * density) : LayoutParams.MATCH_PARENT;
        int height = markup.height > 0 ? Math.round(markup.height * density) : LayoutParams.WRAP_CONTENT;
        addView(webView, new LayoutParams(width, height, Gravity.CENTER));

        webView.loadDataWithBaseURL(BASE_URL, markup.html, "text/html", "UTF-8", null);
        return true;
    }

    /**
     * Removes the ad and releases the WebView. Call when the view is no longer needed.
     */
    public void destroy() {
        if (webView != null) {
            removeView(webView);
            webView.destroy();
            webView = null;
        }
        sdk = null;
        decision = null;
        loaded = false;
        impressionFired = false;
        tappedAt = 0;
    }

    // JavaScript is necessary: the markup of a bidder has scripts (AdChoices, measurement). The markup gets no
    // access to files, content providers or app code (no JavaScript interface).
    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    private WebView createWebView() {
        WebView view = new WebView(getContext());
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setGeolocationEnabled(false);
        settings.setSupportMultipleWindows(false);

        view.setBackgroundColor(Color.TRANSPARENT);
        view.setHorizontalScrollBarEnabled(false);
        view.setVerticalScrollBarEnabled(false);
        // A long press, or a touch that scrolls or swipes, also ends with ACTION_UP. GestureDetector reports a tap
        // only for a short touch that does not move.
        final GestureDetector tapDetector = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                tappedAt = SystemClock.uptimeMillis();
                return false;
            }
        });
        // each tap of a double tap is a tap
        tapDetector.setOnDoubleTapListener(null);
        view.setOnTouchListener(new OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                tapDetector.onTouchEvent(event);
                // the WebView gets all touches as before
                return false;
            }
        });
        view.setWebViewClient(new AdWebViewClient());
        return view;
    }

    private class AdWebViewClient extends WebViewClient {

        @Override
        public void onPageFinished(WebView view, String url) {
            if (view != webView || loaded) {
                return;
            }
            loaded = true;
            if (listener != null) {
                listener.onAdLoaded(decision);
            }
            fireImpressionIfShown();
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return handleNavigation(view, request.getUrl().toString(), request.isForMainFrame());
        }

        // API 22 and 23
        @Override
        @SuppressWarnings("deprecation")
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return handleNavigation(view, url, true);
        }

        // The render process of the WebView crashed (for example because of the ad markup), or the system killed it
        // to free memory. If this method does not return true, the system kills the app too. The WebView cannot be
        // used again, so the view releases it and is empty until the next show().
        @Override
        @RequiresApi(api = Build.VERSION_CODES.O)
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            Log.w(TAG, "WebView render process gone, crashed: " + detail.didCrash());
            if (view == webView) {
                destroy();
            }
            return true;
        }
    }

    // The ad document never navigates inside the WebView. A navigation a short time after a tap is a click, and each
    // tap permits one click. A navigation that the user did not start (a redirect or a click() call from a script)
    // is dropped.
    private boolean handleNavigation(WebView view, String url, boolean mainFrame) {
        if (!mainFrame) {
            return false;
        }
        if (view == webView && consumeTap()) {
            onClick(url);
        }
        return true;
    }

    private boolean consumeTap() {
        long tapped = tappedAt;
        tappedAt = 0;
        if (tapped == 0) {
            return false;
        }
        long elapsed = SystemClock.uptimeMillis() - tapped;
        return elapsed >= 0 && elapsed <= TAP_WINDOW_MS;
    }

    private void onClick(String url) {
        // A url with a different scheme (for example tel, sms, file, a custom app scheme) opens nothing and records
        // no click.
        if (!isAllowedToOpen(url)) {
            Log.w(TAG, "Did not open url from ad: " + url);
            return;
        }

        // The click url of a direct ad records the click when it is opened. The markup of a bidder links to the
        // target of the bidder, so the click url is fired separately.
        String clickUrl = decision.getClickUrl();
        if (clickUrl != null && !clickUrl.equals(url)) {
            firePixel(clickUrl, false);
        }

        if (listener != null && listener.onAdClicked(decision, url)) {
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to open url from ad: " + url, e);
        }
    }

    // The view opens http and https urls only.
    static boolean isAllowedToOpen(String url) {
        String scheme = url != null ? Uri.parse(url).getScheme() : null;
        if (scheme == null) {
            return false;
        }
        scheme = scheme.toLowerCase(Locale.US);
        return scheme.equals("http") || scheme.equals("https");
    }

    private void fireImpressionIfShown() {
        if (impressionFired || !loaded || decision == null || !isAttachedToWindow() || !isShown()) {
            return;
        }
        impressionFired = true;
        // one impression for each decision, also if a recycled view shows the decision again
        String impressionUrl = decision.getImpressionUrl();
        if (impressionUrl != null && logImpression(impressionUrl)) {
            firePixel(impressionUrl, true);
        }
    }

    // Returns true the first time for an impression url, and false if a view fired it before.
    static boolean logImpression(String impressionUrl) {
        if (!firedImpressionUrls.add(impressionUrl)) {
            return false;
        }
        if (firedImpressionUrls.size() > IMPRESSION_LOG_CAPACITY) {
            Iterator<String> oldest = firedImpressionUrls.iterator();
            oldest.next();
            oldest.remove();
        }
        return true;
    }

    private void firePixel(final String url, final boolean impression) {
        final Decision firedFor = decision;
        sdk.firePixel(url, new AdzerkSdk.FirePixelListener() {
            @Override
            public void success(FirePixelResponse response) {
                if (impression && listener != null) {
                    listener.onImpression(firedFor);
                }
            }

            @Override
            public void error(AdzerkSdk.AdzerkError error) {
                Log.e(TAG, "Failed to fire pixel on url: " + url + " " + error.getReason());
            }
        });
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        fireImpressionIfShown();
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        fireImpressionIfShown();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        fireImpressionIfShown();
    }
}
