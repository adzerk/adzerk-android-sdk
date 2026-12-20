package com.adzerk.android.sdk.view;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebView;
import android.widget.FrameLayout;

import com.adzerk.android.sdk.AdzerkSdk;
import com.adzerk.android.sdk.MockClient;
import com.adzerk.android.sdk.rest.Content;
import com.adzerk.android.sdk.rest.Decision;
import com.adzerk.android.sdk.rest.DecisionResponse;
import com.adzerk.android.sdk.rest.Placement;
import com.adzerk.android.sdk.rest.Request;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.shadows.ShadowWebView;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Response;

import static org.assertj.core.api.Java6Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class DecisionViewTest {

    static final String IMPRESSION_URL_RTB = "https://e-23.adzerk.net/i.gif?e=rtb";
    static final String CLICK_URL_RTB = "https://e-23.adzerk.net/r?e=rtb";
    static final String IMPRESSION_URL_RAW = "https://e-23.adzerk.net/i.gif?e=raw";
    static final String CLICK_URL_RAW = "https://e-23.adzerk.net/r?e=raw";
    static final String BIDDER_CLICK_URL = "https://bidder.example/click?id=1";

    AdzerkSdk sdk;
    Activity activity;
    DecisionView view;

    // urls of the pixels that the sdk fired (GET requests)
    final List<String> firedUrls = Collections.synchronizedList(new ArrayList<String>());

    Decision rtb;
    Decision raw;
    Decision template;
    Decision nativeRtb;

    @Before
    public void setUp() throws Exception {
        DecisionView.firedImpressionUrls.clear();
        OkHttpClient.Builder builder = new MockClient(JSON_RESPONSE).buildClient().newBuilder();
        builder.interceptors().add(0, new Interceptor() {
            @Override
            public Response intercept(Chain chain) throws IOException {
                if ("GET".equals(chain.request().method())) {
                    firedUrls.add(chain.request().url().toString());
                }
                return chain.proceed(chain.request());
            }
        });
        sdk = AdzerkSdk.createInstance(builder.build());

        DecisionResponse response = sdk.requestPlacementSynchronous(new Request.Builder()
                .addPlacement(new Placement("rtb", 9709L, 70464L, 5))
                .build());
        rtb = response.getDecisions("rtb").get(0);
        raw = response.getDecisions("raw").get(0);
        template = response.getDecisions("template").get(0);
        nativeRtb = response.getDecisions("nativeRtb").get(0);

        activity = Robolectric.buildActivity(Activity.class).setup().get();
        view = new DecisionView(activity);
    }

    @Test
    public void itShouldRecognizeRtbContent() {
        Content content = rtb.getContents().get(0);
        assertThat(content.getType()).isEqualTo(Content.TYPE_RTB);
        assertThat(content.isRtb()).isTrue();
        assertThat(content.isRawType()).isFalse();
        assertThat(content.getBody()).contains("https://bidder.example/creative-320x50.png");
        assertThat(content.getImageUrl()).isNull();
        assertThat(rtb.isRtb()).isTrue();

        assertThat(raw.getContents().get(0).isRtb()).isFalse();
        assertThat(raw.isRtb()).isFalse();
    }

    @Test
    public void itShouldBuildMarkupForRtbDecision() {
        AdMarkup markup = AdMarkup.from(rtb);
        assertThat(markup).isNotNull();
        assertThat(markup.html).startsWith(AdMarkup.HTML_PREFIX).endsWith(AdMarkup.HTML_SUFFIX);
        assertThat(markup.html).contains(rtb.getContents().get(0).getBody());
        assertThat(markup.width).isEqualTo(320);
        assertThat(markup.height).isEqualTo(50);
    }

    @Test
    public void itShouldBuildImageMarkupForDirectDecision() {
        AdMarkup markup = AdMarkup.from(raw);
        assertThat(markup).isNotNull();
        assertThat(markup.html).contains(
                "<a href=\"https://e-23.adzerk.net/r?e=raw\"><img src=\"https://static.adzerk.net/banner.png?a=1&amp;b=2\"></a>");
        assertThat(markup.width).isEqualTo(300);
        assertThat(markup.height).isEqualTo(250);
    }

    @Test
    public void itShouldNotBuildMarkupForDecisionsItCannotShow() {
        // custom template with no image
        assertThat(AdMarkup.from(template)).isNull();
        assertThat(DecisionView.canShow(template)).isFalse();
        // rtb bidder answered with JSON for a native ad
        assertThat(AdMarkup.from(nativeRtb)).isNull();
        assertThat(AdMarkup.from(null)).isNull();

        assertThat(DecisionView.canShow(rtb)).isTrue();
        assertThat(DecisionView.canShow(raw)).isTrue();
    }

    @Test
    public void itShouldLoadRtbMarkupInWebView() {
        activity.setContentView(view);
        assertThat(view.show(sdk, rtb)).isTrue();

        WebView webView = view.webView;
        assertThat(view.getChildCount()).isEqualTo(1);
        assertThat(view.getChildAt(0)).isSameAs(webView);

        ShadowWebView.LoadDataWithBaseURL loaded = shadowOf(webView).getLastLoadDataWithBaseURL();
        assertThat(loaded.baseUrl).isEqualTo(DecisionView.BASE_URL);
        assertThat(loaded.data).isEqualTo(AdMarkup.from(rtb).html);
        assertThat(loaded.mimeType).isEqualTo("text/html");

        assertThat(webView.getSettings().getJavaScriptEnabled()).isTrue();
        assertThat(webView.getSettings().getAllowFileAccess()).isFalse();
        assertThat(webView.getSettings().getAllowContentAccess()).isFalse();
        assertThat(webView.getSettings().getAllowFileAccessFromFileURLs()).isFalse();
        assertThat(webView.getSettings().getAllowUniversalAccessFromFileURLs()).isFalse();

        // creative size in dp
        float density = activity.getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) webView.getLayoutParams();
        assertThat(params.width).isEqualTo(Math.round(320 * density));
        assertThat(params.height).isEqualTo(Math.round(50 * density));
    }

    @Test
    public void itShouldNotShowCustomTemplateDecision() {
        activity.setContentView(view);
        assertThat(view.show(sdk, template)).isFalse();
        assertThat(view.getChildCount()).isEqualTo(0);
        assertThat(view.webView).isNull();
    }

    @Test
    public void itShouldFireImpressionOnceWhenLoadedAndShown() throws Exception {
        final List<Decision> impressions = new ArrayList<>();
        final List<Decision> loads = new ArrayList<>();
        view.setListener(new DecisionView.Listener() {
            @Override
            public void onAdLoaded(Decision decision) {
                loads.add(decision);
            }

            @Override
            public void onImpression(Decision decision) {
                impressions.add(decision);
            }
        });
        activity.setContentView(view);
        view.show(sdk, rtb);

        pageFinished();
        pageFinished();
        waitForFiredUrls(1);
        shadowOf(Looper.getMainLooper()).idle();

        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
        assertThat(loads).containsExactly(rtb);
        assertThat(impressions).containsExactly(rtb);
    }

    @Test
    public void itShouldNotFireImpressionUntilAttachedToWindow() throws Exception {
        view.show(sdk, rtb);
        pageFinished();
        Thread.sleep(200);
        assertThat(firedUrls).isEmpty();

        activity.setContentView(view);
        shadowOf(Looper.getMainLooper()).idle();
        waitForFiredUrls(1);
        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
    }

    @Test
    public void itShouldFireImpressionForEachDecisionShown() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        view.show(sdk, raw);
        pageFinished();
        waitForFiredUrls(2);
        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB, IMPRESSION_URL_RAW);
    }

    @Test
    public void itShouldFireOneImpressionForDecisionInRecycledViews() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        // the same view shows the decision again
        view.show(sdk, rtb);
        pageFinished();

        // a second view (a recycled list item) shows the decision
        DecisionView second = new DecisionView(activity);
        activity.setContentView(second);
        second.show(sdk, rtb);
        shadowOf(second.webView).getWebViewClient().onPageFinished(second.webView, DecisionView.BASE_URL);
        assertThat(second.impressionFired).isTrue();

        Thread.sleep(200);
        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
    }

    @Test
    public void itShouldKeepNewestUrlsInImpressionLog() {
        for (int i = 0; i < DecisionView.IMPRESSION_LOG_CAPACITY; i++) {
            assertThat(DecisionView.logImpression("https://e-23.adzerk.net/i.gif?e=" + i)).isTrue();
        }
        assertThat(DecisionView.logImpression("https://e-23.adzerk.net/i.gif?e=0")).isFalse();
        assertThat(DecisionView.logImpression("https://e-23.adzerk.net/i.gif?e=new")).isTrue();
        assertThat(DecisionView.firedImpressionUrls.size()).isEqualTo(DecisionView.IMPRESSION_LOG_CAPACITY);
        // the oldest url left the log
        assertThat(DecisionView.logImpression("https://e-23.adzerk.net/i.gif?e=0")).isTrue();
    }

    @Test
    public void itShouldRecordClickAndOpenTargetForRtbDecision() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        tap();
        assertThat(navigate(BIDDER_CLICK_URL)).isTrue();
        waitForFiredUrls(2);

        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB, CLICK_URL_RTB);
        Intent started = shadowOf(activity).getNextStartedActivity();
        assertThat(started.getAction()).isEqualTo(Intent.ACTION_VIEW);
        assertThat(started.getDataString()).isEqualTo(BIDDER_CLICK_URL);
    }

    @Test
    public void itShouldOpenClickUrlForDirectDecision() throws Exception {
        activity.setContentView(view);
        view.show(sdk, raw);
        pageFinished();
        waitForFiredUrls(1);

        tap();
        assertThat(navigate(CLICK_URL_RAW)).isTrue();
        Thread.sleep(200);

        // the click url records the click when the browser opens it; the view does not fire it a second time
        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RAW);
        assertThat(shadowOf(activity).getNextStartedActivity().getDataString()).isEqualTo(CLICK_URL_RAW);
    }

    @Test
    public void itShouldDropNavigationWithoutTap() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        assertThat(navigate("https://bidder.example/redirect")).isTrue();
        Thread.sleep(200);

        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
    }

    @Test
    public void itShouldLetListenerHandleClick() throws Exception {
        final List<String> clicked = new ArrayList<>();
        view.setListener(new DecisionView.Listener() {
            @Override
            public boolean onAdClicked(Decision decision, String url) {
                clicked.add(url);
                return true;
            }
        });
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        tap();
        navigate(BIDDER_CLICK_URL);
        waitForFiredUrls(2);

        assertThat(clicked).containsExactly(BIDDER_CLICK_URL);
        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB, CLICK_URL_RTB);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
    }

    @Test
    public void itShouldPermitOneClickForEachTap() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        tap();
        navigate(BIDDER_CLICK_URL);
        waitForFiredUrls(2);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNotNull();

        // a script navigates again after the click of the user
        navigate(BIDDER_CLICK_URL);
        Thread.sleep(200);
        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB, CLICK_URL_RTB);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
    }

    @Test
    public void itShouldDropNavigationLongAfterTap() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        // the user tapped the ad, and a script navigates later
        tap();
        ShadowSystemClock.advanceBy(Duration.ofMillis(DecisionView.TAP_WINDOW_MS + 100));
        navigate(BIDDER_CLICK_URL);
        Thread.sleep(200);

        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
    }

    @Test
    public void itShouldNotCountLongPressAsTap() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        long down = SystemClock.uptimeMillis();
        touch(down, down, MotionEvent.ACTION_DOWN, 10, 10);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 100));
        touch(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 10, 10);
        // a script navigates after the long press
        navigate(BIDDER_CLICK_URL);
        Thread.sleep(200);

        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
    }

    @Test
    public void itShouldNotCountSwipeAsTap() throws Exception {
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        long down = SystemClock.uptimeMillis();
        float distance = 4 * ViewConfiguration.get(activity).getScaledTouchSlop();
        touch(down, down, MotionEvent.ACTION_DOWN, 10, 10);
        touch(down, down + 50, MotionEvent.ACTION_MOVE, 10 + distance, 10);
        touch(down, down + 100, MotionEvent.ACTION_UP, 10 + distance, 10);
        // a script navigates after the swipe
        navigate(BIDDER_CLICK_URL);
        Thread.sleep(200);

        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
    }

    @Test
    public void itShouldOpenHttpAndHttpsOnly() throws Exception {
        assertThat(DecisionView.isAllowedToOpen("https://bidder.example/click")).isTrue();
        assertThat(DecisionView.isAllowedToOpen("http://bidder.example/click")).isTrue();
        assertThat(DecisionView.isAllowedToOpen("HTTPS://bidder.example/click")).isTrue();

        String[] dropped = {
                "tel:+15555550100", "sms:+15555550100", "mailto:someone@example.com",
                "file:///data/data/com.example/shared_prefs/secrets.xml", "content://com.example.provider/1",
                "javascript:alert(1)", "data:text/html,x", "about:blank", "intent://scan/#Intent;scheme=zxing;end",
                "market://details?id=com.example", "someapp://open", "bidder.example/click"
        };
        activity.setContentView(view);
        view.show(sdk, rtb);
        pageFinished();
        waitForFiredUrls(1);

        for (String url : dropped) {
            assertThat(DecisionView.isAllowedToOpen(url)).as(url).isFalse();
            tap();
            navigate(url);
        }
        Thread.sleep(200);

        // nothing opened and no click recorded
        assertThat(shadowOf(activity).getNextStartedActivity()).isNull();
        assertThat(firedUrls).containsExactly(IMPRESSION_URL_RTB);
    }

    @Test
    public void itShouldReleaseWebViewOnDestroy() {
        activity.setContentView(view);
        view.show(sdk, rtb);
        WebView webView = view.webView;

        view.destroy();
        assertThat(view.getChildCount()).isEqualTo(0);
        assertThat(view.webView).isNull();
        assertThat(shadowOf(webView).wasDestroyCalled()).isTrue();
    }

    @Test
    public void itShouldReleaseWebViewWhenRenderProcessIsGone() {
        activity.setContentView(view);
        view.show(sdk, rtb);
        WebView webView = view.webView;
        RenderProcessGoneDetail detail = mock(RenderProcessGoneDetail.class);
        when(detail.didCrash()).thenReturn(true);

        // true: the view handled it. With false, the system kills the app.
        assertThat(shadowOf(webView).getWebViewClient().onRenderProcessGone(webView, detail)).isTrue();
        assertThat(view.getChildCount()).isEqualTo(0);
        assertThat(view.webView).isNull();
        assertThat(shadowOf(webView).wasDestroyCalled()).isTrue();

        // the view can show an ad again
        assertThat(view.show(sdk, rtb)).isTrue();
        assertThat(view.webView).isNotNull();
    }

    private void pageFinished() {
        shadowOf(view.webView).getWebViewClient().onPageFinished(view.webView, DecisionView.BASE_URL);
    }

    private void tap() {
        long now = SystemClock.uptimeMillis();
        touch(now, now, MotionEvent.ACTION_DOWN, 10, 10);
        touch(now, now, MotionEvent.ACTION_UP, 10, 10);
    }

    private void touch(long downTime, long eventTime, int action, float x, float y) {
        view.webView.dispatchTouchEvent(MotionEvent.obtain(downTime, eventTime, action, x, y, 0));
    }

    @SuppressWarnings("deprecation")
    private boolean navigate(String url) {
        return shadowOf(view.webView).getWebViewClient().shouldOverrideUrlLoading(view.webView, url);
    }

    private void waitForFiredUrls(int count) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5000;
        while (firedUrls.size() < count && System.currentTimeMillis() < deadline) {
            Thread.sleep(10);
        }
        assertThat(firedUrls.size()).isEqualTo(count);
    }

    // Hand-made decisions. "rtb" has the shape that the ad server returns for a programmatic ad with HTML markup:
    // the body is the markup from the bidder with tracking pixels appended, and data has no imageUrl.
    static final String JSON_RESPONSE = "{" +
          "  \"user\": {" +
          "    \"key\": \"ad39231daeb043f2a9610414f08394b5\"" +
          "  }," +
          "  \"decisions\": {" +
          "    \"rtb\": {" +
          "      \"adId\": 111," +
          "      \"creativeId\": 222," +
          "      \"flightId\": 333," +
          "      \"campaignId\": 444," +
          "      \"clickUrl\": \"" + CLICK_URL_RTB + "\"," +
          "      \"contents\": [" +
          "        {" +
          "          \"type\": \"rtb\"," +
          "          \"body\": \"<img src='https://bidder.example/imp?price=1.23' width='1' height='1'>" +
          "<a href='" + BIDDER_CLICK_URL + "' target='_blank'><img src='https://bidder.example/creative-320x50.png' width='320' height='50'></a>" +
          "<script src='https://bidder.example/adchoices.js'></script>" +
          "<img src='https://partner.example/win?price=1.23'>\"," +
          "          \"data\": { \"height\": 50, \"width\": 320 }" +
          "        }" +
          "      ]," +
          "      \"height\": 50," +
          "      \"width\": 320," +
          "      \"events\": []," +
          "      \"impressionUrl\": \"" + IMPRESSION_URL_RTB + "\"" +
          "    }," +
          "    \"raw\": {" +
          "      \"adId\": 112," +
          "      \"creativeId\": 223," +
          "      \"flightId\": 334," +
          "      \"campaignId\": 445," +
          "      \"clickUrl\": \"" + CLICK_URL_RAW + "\"," +
          "      \"contents\": [" +
          "        {" +
          "          \"type\": \"raw\"," +
          "          \"body\": \"\"," +
          "          \"data\": {" +
          "            \"height\": 250," +
          "            \"width\": 300," +
          "            \"imageUrl\": \"https://static.adzerk.net/banner.png?a=1&b=2\"," +
          "            \"ctTitle\": \"Weekly deals\"" +
          "          }" +
          "        }" +
          "      ]," +
          "      \"events\": []," +
          "      \"impressionUrl\": \"" + IMPRESSION_URL_RAW + "\"" +
          "    }," +
          "    \"template\": {" +
          "      \"adId\": 113," +
          "      \"creativeId\": 224," +
          "      \"flightId\": 335," +
          "      \"campaignId\": 446," +
          "      \"clickUrl\": \"https://e-23.adzerk.net/r?e=template\"," +
          "      \"contents\": [" +
          "        {" +
          "          \"type\": \"raw\"," +
          "          \"body\": \"\"," +
          "          \"data\": { \"height\": 250, \"width\": 300, \"ctTitle\": \"Weekly deals\", \"ctBody\": \"Save now\" }" +
          "        }" +
          "      ]," +
          "      \"events\": []," +
          "      \"impressionUrl\": \"https://e-23.adzerk.net/i.gif?e=template\"" +
          "    }," +
          "    \"nativeRtb\": {" +
          "      \"adId\": 114," +
          "      \"creativeId\": 225," +
          "      \"flightId\": 336," +
          "      \"campaignId\": 447," +
          "      \"clickUrl\": \"https://e-23.adzerk.net/r?e=native\"," +
          "      \"contents\": [" +
          "        {" +
          "          \"type\": \"rtb\"," +
          "          \"body\": \"{\\\"title\\\":\\\"Weekly deals\\\"}\"," +
          "          \"data\": { \"height\": 250, \"width\": 300, \"rtb\": { \"pixels\": [\"https://partner.example/win\"] } }" +
          "        }" +
          "      ]," +
          "      \"events\": []," +
          "      \"impressionUrl\": \"https://e-23.adzerk.net/i.gif?e=native\"" +
          "    }" +
          "  }" +
          "}";
}
