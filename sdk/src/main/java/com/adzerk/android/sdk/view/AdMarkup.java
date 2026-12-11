package com.adzerk.android.sdk.view;

import android.text.TextUtils;

import com.adzerk.android.sdk.rest.Content;
import com.adzerk.android.sdk.rest.Decision;

import java.util.List;

/**
 * The HTML document and the size that {@link DecisionView} uses to show a {@link Decision}. Not intended for API
 * consumers.
 */
final class AdMarkup {

    static final String HTML_PREFIX = "<!DOCTYPE html><html><head><meta charset=\"utf-8\">" +
          "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">" +
          "<style>html,body{margin:0;padding:0;background:transparent;}img{max-width:100%;height:auto;}</style>" +
          "</head><body>";
    static final String HTML_SUFFIX = "</body></html>";

    // complete html document for the ad
    final String html;

    // creative size in density-independent pixels; 0 if the decision does not give it
    final int width;
    final int height;

    private AdMarkup(String body, int width, int height) {
        this.html = HTML_PREFIX + body + HTML_SUFFIX;
        this.width = width;
        this.height = height;
    }

    /**
     * Returns the markup for the first Content of the decision, or null if the SDK cannot show the decision:
     * <ul>
     *   <li>rtb content: the body from the bidder, if it is HTML (not JSON for a native ad, not VAST)</li>
     *   <li>html content: the rendered body</li>
     *   <li>other content with an 'imageUrl': an image that links to the click url</li>
     * </ul>
     */
    static AdMarkup from(Decision decision) {
        if (decision == null) {
            return null;
        }
        List<Content> contents = decision.getContents();
        if (contents == null || contents.isEmpty() || contents.get(0) == null) {
            return null;
        }
        Content content = contents.get(0);
        String body = bodyFor(decision, content);
        if (body == null) {
            return null;
        }
        return new AdMarkup(body, dimension(content, "width"), dimension(content, "height"));
    }

    private static String bodyFor(Decision decision, Content content) {
        String body = content.getBody();
        if (content.isRtb()) {
            return isHtml(body) ? body : null;
        }
        if (Content.TYPE_HTML.equals(content.getType()) && !TextUtils.isEmpty(body)) {
            return body;
        }
        String imageUrl = content.getImageUrl();
        if (TextUtils.isEmpty(imageUrl)) {
            return null;
        }
        String image = "<img src=\"" + TextUtils.htmlEncode(imageUrl) + "\">";
        if (TextUtils.isEmpty(decision.getClickUrl())) {
            return image;
        }
        return "<a href=\"" + TextUtils.htmlEncode(decision.getClickUrl()) + "\">" + image + "</a>";
    }

    // A bidder can also answer with JSON (native ad) or VAST (video); a WebView cannot show those as they are.
    private static boolean isHtml(String body) {
        if (body == null) {
            return false;
        }
        String trimmed = body.trim();
        return !trimmed.isEmpty()
              && !trimmed.startsWith("{")
              && !trimmed.startsWith("[")
              && !trimmed.startsWith("<?xml")
              && !trimmed.startsWith("<VAST");
    }

    private static int dimension(Content content, String key) {
        Object value = content.getCreativeData(key);
        if (value instanceof Number) {
            return Math.max(0, ((Number) value).intValue());
        }
        return 0;
    }
}
