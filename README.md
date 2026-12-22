# Adzerk Android SDK

An Android SDK for the Adzerk Native and UserDB APIs

## Download

Grab via gradle

```gradle
implementation 'com.adzerk:sdk:3.1.+'
```

The SDK uses Java 17 and supports a minimum Android 5.1 (API level 22).

## Usage

Create an instance of the AdzerkSdk for your `networkId`:

```kotlin
AdzerkSdk sdk = new AdzerkSdk.Builder().networkId(23L).build();
```

Create an instance of the AdzerkSdk and also provide a hostname:

```kotlin
AdzerkSdk sdk = new AdzerkSdk.Builder().networkId(23L).hostname("custom.host.com").build();
```

Build a request for placements

```kotlin
Request request = new Request.Builder()
      .addPlacement(new Placement("div1", <site_id>, <ad_types...>))
      .addPlacement(new Placement("div2", <site_id>, <ad_types...>))
      .addPlacement(new Placement("div3", <site_id>, <ad_types...>))
      .build();
```

Submit the request and get a callback for the response

```kotlin
sdk.requestPlacement(request, listener);
```

Get content and decisions from the response

```kotlin
@Override
public void success(Response response) {
    Decision firstDecision = response.getDecisions("div1").get(0);
    // ...
}
```

@since SDK v2.2.0+

## Recording Impression & Clicks

Use with the fetch ad example above.

```kotlin
// Impression pixel; fire when user sees the ad
String impUrl = decision.getImpressionUrl();
sdk.firePixel(impUrl, listener);
```

```kotlin
// Click pixel; fire when user clicks on the ad
String clickUrl = decision.getClickUrl();
sdk.firePixel(clickUrl, listener);
```

Modifying the revenue
```kotlin
// Click pixel; fire when user clicks on the ad and modify the click revenue
//   OVERRIDE: replaces the revenue value of the click/event
//   ADDITIONAL: adds the specified value to the original revenue value of the click/event
String clickUrl = decision.getClickUrl();
sdk.firePixel(clickUrl, revenue, RevenueModifierType.OVERRIDE, null, listener);
```

Setting the gross merchandise value for the event.
```kotlin
// Click pixel; fire when user clicks on the ad and modify the click revenue
//   OVERRIDE: replaces the revenue value of the click/event
//   ADDITIONAL: adds the specified value to the original revenue value of the click/event
String clickUrl = decision.getClickUrl();
Float grossMerchandiseValue = 1.5f;
sdk.firePixel(clickUrl, revenue, RevenueModifierType.ADDITIONAL, grossMerchandiseValue, listener);
```

Handle the fire pixel response
```kotlin
// status: HTTP status code
// location: click target URL
@Override
public void success(FirePixelResponse response) {
   Log.d(TAG, "Fired! " +
      "status: " + response.getStatusCode() + " " +
      "location: " + response.getLocation());
}
```

## Showing Ads with DecisionView

`DecisionView` is an optional view that shows a `Decision` and records its impression. It works for direct ads and for programmatic (RTB) ads.

A decision from a programmatic partner has one `Content` with the type `rtb`. Its `body` is the HTML markup from the bidder, with tracking pixels. It has no `imageUrl` and no template fields, so code that reads only `getImageUrl()` or the template data shows nothing for it. The markup must be rendered in a WebView so that the pixels and scripts of the bidder run.

```xml
<com.adzerk.android.sdk.view.DecisionView
    android:id="@+id/ad"
    android:layout_width="match_parent"
    android:layout_height="wrap_content" />
```

```kotlin
DecisionView adView = findViewById(R.id.ad);

@Override
public void success(DecisionResponse response) {
    Decision decision = response.getDecisions("div1").get(0);
    if (!adView.show(sdk, decision)) {
        // The view cannot show this decision (for example a custom template with no image).
        // Render it in the app and fire the impression with sdk.firePixel(), as before.
    }
}
```

`show()` does the following:

- For an `rtb` content, it loads the `body` in a WebView that has the size of the creative (`width` and `height` from the content data, in dp).
- For a direct ad, it loads the `body` of an `html` content, or the `imageUrl` of any other content as an image that links to the click URL. It returns `false` for a decision that has none of these, for an `rtb` body that is JSON (native ad), and for VAST.
- It fires the impression URL one time for each decision, when the markup is loaded and the view is attached to a window and visible. A decision that is shown again, for example in a recycled list item, records no second impression. Do not call `sdk.firePixel(decision.getImpressionUrl(), ...)` for a decision that the view shows.
- When the user taps the ad, it records the click and opens the target with an `ACTION_VIEW` intent. For an `rtb` ad it fires the click URL of the decision and opens the link from the markup. For a direct ad it opens the click URL, which records the click and redirects to the target.
- A navigation counts as a click only if a tap on the view came a short time before it, and each tap permits one click. A script in the markup cannot open a URL or record a click without a tap. A long press, or a touch that scrolls or swipes, is not a tap.
- The view opens `http` and `https` URLs only. It drops all other schemes (for example `tel`, `sms`, `market`, and custom app schemes) and records no click for them.

To get the events, or to open the click target in the app, set a listener. All methods are optional:

```kotlin
adView.setListener(new DecisionView.Listener() {
    @Override
    public void onImpression(Decision decision) { }

    @Override
    public boolean onAdClicked(Decision decision, String url) {
        // return true if the app opens the url itself
        return false;
    }
});
```

Call `adView.destroy()` when the view is no longer needed (for example in `onDestroy()`).

The WebView has JavaScript on, because the markup of a bidder uses scripts. It has file access and content-provider access off, and no JavaScript interface to app code.

An app that does not use `DecisionView` keeps full control. Use `decision.isRtb()` or `content.isRtb()` (`Content.TYPE_RTB`) to find a programmatic ad, and render `content.getBody()` in your own WebView.

@since SDK v3.1.0+

## Additional Options
Additional optional parameters supported by the API may be specified via the Builder on the Request or Placement.

Example: to specify eCPM partitions for a Placement:

```kotlin
String[] ecpmPartitions = new String[]{"main", "detail", "footer"};
Request request = new Request.Builder()
    .addPlacement(new Placement("div1", 1133898L, 163)
        .setCount(ecpmPartitions.length)
        .addAdditionalOption("ecpmPartitions", ecpmPartitions))
    .build();
```

@since SDK v2.1.0+

## Distance Targeting

Distance Targeting is supported via Additional Options on the request.

```kotlin
val request = new Request.Builder()
    .addPlacement(Placement("div1", 1133898, (163)))
    .addAdditionalOption("intendedLatitude", 35.91868)
    .addAdditionalOption("intendedLongitude", -78.96001)
    .addAdditionalOption("radius", 50)
    .build()
```

## Multi-Winner Placements
A multi-winner placement returns multiple selections inside a single placement object.

To request multiple winners, specify a count for the Placement object. This requests the maximum number of winners (selections) that can be included in the placement.

```kotlin
Request request = new Request.Builder()
   .addPlacement(new Placement("div1", <site_id>, <ad_types...>).setCount(3))
   .build();
```

@since SDK v2.0.0+

## GDPR Consent

Consent preferences can be specified when building a request. For example, to set GDPR consent for tracking in the European Union (this defaults to false):

```kotlin
Request request = new Request.Builder(placements)
    .setUser(new User(key))
    .setConsent(new Consent(true))
    .build();
```

@since SDK v0.4.0+

## User-Agent

The SDK sends a `User-Agent` header that identifies the device with each request (ad requests, pixel and impression requests, and UserDB requests). Kevel uses this header to detect the device type, OS and model.

By default the SDK sends the system User-Agent of the device (the `http.agent` system property), for example:

```
Dalvik/2.1.0 (Linux; U; Android 14; Pixel 8 Build/UQ1A.240205.002)
```

`AdzerkSdk.getDefaultUserAgent()` returns this value.

To send a different value, set it on the builder. For example, to send the WebView User-Agent of the device:

```java
AdzerkSdk sdk = new AdzerkSdk.Builder()
    .networkId(23L)
    .userAgent(WebSettings.getDefaultUserAgent(context))
    .build();
```

Note that `WebSettings.getDefaultUserAgent` needs a `Context` and can throw if no WebView package is installed on the device.

Before SDK v3.1.0 the SDK did not set this header. Ad, pixel and UserDB requests went out with the OkHttp default (`okhttp/<version>`). Impression requests already went out with the system User-Agent, so their default does not change.

## Building
Use gradlew to build library archive

```
./gradlew assemble
```
output: `sdk/build/outputs/aar`

## Testing
Run unit tests

```
./gradlew test --rerun-tasks
```
Specify `--rerun-tasks` to rerun up-to-date tests. To view test reports see:

output: `sdk/build/reports/tests`

## Documentation
Generate the SDK documentation

```
./gradlew javadoc
```

output: `sdk/build/docs/javadoc`

## Publishing
Publishing to Maven Central is automated via GitHub Actions. When a new GitHub release is created, the [publish workflow](.github/workflows/publish.yml) will build, sign, and publish the package to Sonatype OSSRH. The version is derived from the release tag name.

The workflow requires the following repository secrets:
- `GPG_KEY_BASE64` - base64-encoded GPG signing key
- `GPG_PASSWORD` - passphrase for the GPG key
- `NEXUS_USERNAME` / `NEXUS_PASSWORD` - Sonatype OSSRH credentials

To publish to local Maven repository for testing:
```
./gradlew publishToMavenLocal
```

Login to Sonatype OSSRH, locate the staging package, and release it.
