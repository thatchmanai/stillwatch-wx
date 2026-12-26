package dev.portal.weather;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Stillwatch WX — a purpose-built weather face for a Gen 1 Portal.
 * Android 9 / API 28, framework APIs only, no Google services.
 * Data: Open-Meteo (no API key). Location comes from Settings (ZIP code);
 * no location is baked in — a fresh install opens on the ZIP prompt
 * (v2.84). v2.2 (Dec 6, 2026): settings page (location,
 * display mode, night mode) and a New Photo button.
 */
public class MainActivity extends Activity {

    private static final int BG = Color.rgb(9, 13, 26);
    private static final int FG = Color.rgb(235, 240, 248);
    private static final int DIM = Color.rgb(150, 163, 184);
    private static final int ACCENT = Color.rgb(125, 211, 252);
    // Night-face palette (v2.11): softer grays so the text isn't biting
    // in a dark room; FG/ACCENT/DIM are restored when night ends.
    private static final int NIGHT_FG = Color.rgb(156, 168, 188);
    // The clock goes a clear step darker still (Scott, v2.13).
    private static final int NIGHT_CLOCK = Color.argb(205, 115, 127, 148);
    // Day clock (v2.16, Scott's reference photo): warm cream, slightly
    // translucent so the photo ghosts through the digits.
    // v2.55 (Scott): the old cream (250,226,192, ~a 3400K-feeling
    // tint once blended) read "a bit too creamy white" by day.
    // Day text is now a 6000K daylight white (255,246,237 by the
    // Kelvin-to-RGB conversion) — still a breath warm, no longer
    // creamy. Alpha 222 (v2.16 translucency) is unchanged, and
    // this one constant covers clock, date, temp and condition.
    private static final int CLOCK_DAY = Color.argb(222, 255, 246, 237);
    // Night clock (v2.23, Scott's reference photo, second pass): the
    // reference's clock is a huge translucent warm-cream overlay at the
    // TOP of the photo, the photo ghosting through the digits, with
    // nothing else competing. This supersedes the v2.21 pure-black
    // night text at Scott's direction ("even more inspired by this").
    private static final int NIGHT_REF_CLOCK = Color.argb(140, 255, 231, 199);
    private static final int NIGHT_REF_TEMP = Color.argb(160, 255, 231, 199);
    private static final int NIGHT_REF_TEXT = Color.argb(125, 255, 231, 199);
    // In-app bezel (v2.16): black band + rounded inner corners around
    // the picture, mimicking a physical display border.
    // Frame geometry (v2.87, simplified by Scott Dec 12, 2026,
    // 12:45 AM ET): there is NO user-facing screen-profile
    // feature and no setting for it. The original Portal
    // (aloha) has curved glass and gets the rounded frame —
    // the 6px inset / 64px radius geometry preserved from the
    // v2.27-v2.29 bezel sessions (Dec 7, 2026, Scott). Every
    // newer unit gets square corners: no inset, no radius,
    // true full-bleed. Assigned from Build.DEVICE in loadPrefs;
    // nothing is persisted and nothing is switchable.
    private static final int ROUNDED_BEZEL = 6;
    private static final float ROUNDED_RADIUS = 64f;
    private static final int NIGHT_DIM = Color.rgb(116, 129, 152);
    private static final int NIGHT_ACCENT = Color.rgb(104, 128, 156);

    /** Every bundled background, in browse order for the New Photo button. */
    private static final String[] ALL_BGS = {
        "clear-day", "partly", "overcast", "fog", "drizzle", "rain", "storm", "snow",
        "clear-night", "partly-night", "overcast-night", "fog-night",
        "drizzle-night", "rain-night", "storm-night", "snow-night",
        "christmas", "newyear", "valentines", "stpatricks", "easter", "july4",
        "halloween", "thanksgiving", "mothersday", "fathersday",
        "beach", "beach2"
    };

    // ---- Settings (SharedPreferences; v2.84: neutral defaults —
    // ---- no location is baked in. Until the user sets a ZIP in
    // ---- Settings, locationSet stays false, nothing is fetched,
    // ---- and the app opens on the Settings ZIP prompt. Saved
    // ---- prefs (an existing install) are unaffected.) ----
    private SharedPreferences prefs;
    private String placeLabel = "";
    private String locZip = "";
    private volatile String countySame = ""; // SAME geocode, resolved at ZIP setup (v2.81); volatile since v2.86 — the county retry writes it from a background thread while IPAWS reads it on another
    private volatile double locLat = 0, locLon = 0;
    private boolean locationSet = false;
    private double tonightLowF = Double.NaN;
    private boolean freezeTonight = false;
    private String locTz = "";
    private int displayDimMin = 0; // 0 = always on; else dim after N minutes idle
    private int frameBezel = 6; // live frame inset, assigned by device at startup
    private float frameRadius = 64f; // live corner radius, assigned by device at startup
    private boolean nightEnabled = true;
    private int nightStartMin = 22 * 60;
    private int nightEndMin = 7 * 60;

    private TextView clockView, dateView, tempView, condView, detailView;
    private TextView sunView, aqiView, narrativeView;
    private View bandRow;
    // Radar page (v2.58, Phase B).
    private boolean optRadar = false;
    private int radarStyle = 1;
    private boolean alertArmed = true;
    private String toneStyle = "classic"; // "stutter" | "classic" (v2.84; default classic since v2.88)
    private Button alertArmView;
    private Button toneStyleView;
    // Units (v2.88): false = US customary (degF, mph, inHg),
    // true = metric (degC, km/h, hPa). The "units" pref is
    // written only when the user picks it in Settings; until
    // then the value derives from countryCode (US -> US
    // units, anything else -> metric).
    private boolean metricUnits = false;
    private String countryCode = "US"; // resolved at ZIP setup (v2.88)
    private Button unitsView;
    // Opposite Skies (v2.89): the backdrop's one exception to
    // mirroring the weather — a dreary daytime gets somewhere
    // warm instead. Like units, the "oppositeSkies" pref is
    // written only by its Settings toggle; until then the
    // effective value is the seasonal default (ON in local
    // winter, Nov-Feb; OFF otherwise). savePrefs() never
    // writes it. oppositeSkiesActive records whether the
    // swap is on screen right now, for the Settings label.
    private Button oppositeSkiesView;
    private boolean oppositeSkiesActive = false;
    // Alert sound-state line in the alerts card (v2.89).
    private TextView alertSoundView;
    private LinearLayout alertsCardView, alertsNonUsCardView;
    private TextView alertChipView;
    private String lastToneAlertId = "";
    // The toned alert's cross-feed dedupe key (review fix):
    // the pulse tracks the alert by key as well as id, so
    // it survives the alert's id changing when the other
    // feed's copy takes over the merge.
    private String lastToneAlertKey = "";
    private android.animation.ObjectAnimator chipPulse;
    private Button mapStyleView;
    private int page = 0;
    private RadarView radarView;
    private TextView page2View, dotsView, dotsView2;
    private View page2RowView;
    private String lastTempCond = "";
    private boolean twoFinger = false, twoEnded = false;
    private boolean twoOverRight = false;
    private boolean twoOverLeft = false;
    private boolean optConditions = false;
    private int leftPage = 0;
    private View condPanel;
    private final TextView[] condVal = new TextView[8];
    private float twoMidStart = 0, twoSpanStart = 0, twoMidEnd = 0, twoSpanEnd = 0;
    // Optional detail toggles (v2.57, Scott's Phase A).
    private boolean optNarrative = false, optSunTimes = false,
        optWindGusts = false, optUv = false, optPrecipAmt = false,
        optAqi = false;
    private final java.util.HashMap<String, View> optToggleViews =
        new java.util.HashMap<>();
    private int aqiNow = -1;
    private String sunText = "";
    private volatile long aqiFetchedAt = 0;
    private volatile boolean aqiInFlight = false;
    private TextView statusView, creditView;
    private String footerStatus = "", footerCredit = "";
    private TextView madeWithView, pillPhotoBtn, pillSettingsBtn, pillAlexaBtn;
    private View dateTempSpacer;
    private final TextView[] hrHour = new TextView[10];
    private final TextView[] hrTemp = new TextView[10];
    private final TextView[] hrIcon = new TextView[10];
    private final TextView[] hrPop = new TextView[10];
    private final TextView[] dailyDay = new TextView[7];
    private final TextView[] dailyIcon = new TextView[7];
    private final TextView[] dailyTemp = new TextView[7];
    private final TextView[] dailyCond = new TextView[7];
    private final TextView[] dailyPop = new TextView[7];
    private ImageView bgView;
    private String currentBg = "";
    private String lastMatchedBg = null;
    private String overrideForKey = null;
    private final Handler ui = new Handler(Looper.getMainLooper());

    // Main root layout (v2.24): held so the night pixel-shift can
    // translate the whole face a few pixels on a slow cycle.
    private View mainRoot;
    private FrameLayout frameLayout; // the bezel frame (profile geometry target)
    private int lastShiftIdx = -1;
    // Face controls row + idle-chrome state (v2.25, guide §3:
    // ambient state carries zero interactive chrome).
    private View controlsRow;
    private boolean controlsShown = true;

    // Severe weather alerts (v2.56, Scott): NWS api.weather.gov
    // active alerts for the set location, polled every 5 minutes.
    // A banner shows while any alert is active (tap = full text);
    // the NWS 1050 Hz warning alarm tone sounds once per new
    // qualifying Warning (see processAlerts). The first fetch
    // after install (or a location change) is a silent baseline —
    // alerts already in progress show in the banner but never
    // sound, so an install can never blast for a stale warning.
    private TextView alertBanner;
    private View alertPanel;
    private TextView alertTitleView, alertBodyView;
    private final List<JSONObject> activeAlerts = new ArrayList<>();
    private int alertRotateIdx = 0;
    private JSONObject bannerAlert = null;
    private final Set<String> soundedAlertIds = new HashSet<>();
    private boolean alertBaselineDone = false;
    // Per-source baselines (final-review fix): the silent
    // baseline is per FEED, not global. A global baseline
    // that only completes on a complete poll meant that
    // during a partial outage every NEW warning on the
    // healthy feed was silently baselined forever — the
    // opposite failure from the one the complete-poll gate
    // fixed. Each feed now baselines on its own first
    // successful poll; alertBaselineDone stays as the
    // conjunction for compatibility.
    private boolean nwsBaselineDone = false;
    private boolean ipawsBaselineDone = false;
    private volatile boolean tonePlaying = false;
    // v2.85: forecast-source redundancy + staleness + history +
    // night takeover state.
    private String forecastSource = "auto";
    private volatile int fetchGen = 0;   // weather-fetch generation (review fix)
    private volatile int alertGen = 0;   // alert-fetch generation (review fix) // "auto" | "openmeteo" | "nws"
    private Button sourceView;
    // Volatile (review fix): read on the connectivity
    // callback thread by stateFromCaps — a non-volatile long
    // can tear or read stale there.
    private volatile long lastForecastOkMs = 0, lastAlertsOkMs = 0;
    private String lastSourceLabel = "Open-Meteo";
    private boolean currentDataNws = false;
    private String crossNote = "";
    private boolean narrativeForced = false;
    private JSONArray alertHistory = new JSONArray();
    private TextView historyView;
    private final Set<String> ackedAlertIds = new HashSet<>();
    private View takeoverPanel;
    private TextView takeoverEventView, takeoverHeadlineView, takeoverMetaView;
    private String takeoverAlertId = "";
    /** Immutable NWS points result (review fix): one
     *  volatile reference, swapped whole — see
     *  fetchNwsNormalized. */
    private static class NwsUrls {
        final String key, hourlyUrl, dailyUrl;
        NwsUrls(String k, String h, String d) {
            key = k; hourlyUrl = h; dailyUrl = d;
        }
    }
    private volatile NwsUrls nwsUrls = null;
    // v2.86: offline & failure states (OFFLINE-STATES.md) —
    // connectivity awareness, per-fetch classification, alert
    // partial-failure honesty, and recovery/backoff.
    // Per-fetch result codes, recorded beside the success
    // timestamps above: -1 = never attempted.
    private static final int FETCH_OK = 0, FETCH_HTTP = 1,
        FETCH_UNREACHABLE = 2, FETCH_BAD_DATA = 3;
    private volatile int omResult = -1, nwsFcResult = -1;
    private volatile int nwsAlertResult = -1, ipawsResult = -1;
    private volatile long omFailMs = 0, nwsFcFailMs = 0;
    private volatile long nwsAlertFailMs = 0, ipawsFailMs = 0;
    // Connectivity state, maintained by a ConnectivityManager
    // callback. SOURCE_DOWN is derived from the per-source
    // results (forecastDown / alertsPartial / alertsDown),
    // not stored in this enum.
    private static final int NET_ONLINE = 0, NET_NO_WIFI = 1,
        NET_NO_INTERNET = 2, NET_UNKNOWN = 3;
    private volatile int netState = NET_UNKNOWN;
    private volatile long lastNetChangeMs = 0;
    // When the system last reported capabilities (final-
    // review fix): the fetch-success override in
    // stateFromCaps anchors to THIS, not to the last state
    // transition — anchoring to transitions let a stale
    // success mask a later WAN drop forever, and let
    // fetch-success transitions invalidate their own
    // override.
    private volatile long lastCapsChangeMs = 0;
    private ConnectivityManager connMgr;
    private ConnectivityManager.NetworkCallback netCallback;
    private volatile boolean forecastDown = false;
    private volatile boolean alertsPartial = false;
    private volatile boolean alertsDown = false;
    private volatile String alertDownName = "";
    // Each alert source's most recent successful list, kept
    // separately so one source's outage cannot clear the
    // other's alerts (item 5).
    private JSONArray lastNwsFeatures = null, lastIpawsFeatures = null;
    private boolean hasRenderedData = false;
    private boolean noDataFace = false;
    private volatile boolean firstCycleDone = false;
    private boolean displayError = false;
    private volatile boolean countyLookupFailed = false;
    private volatile boolean countyRetryInFlight = false;
    private volatile int weatherFailCount = 0, alertFailCount = 0;
    private TextView netBanner;
    private TextView noDataView;
    private TextView countyWarnView;
    private Button countyRetryBtn;
    // Subtle night-face positions (v2.24, widescreen guide's burn-in
    // note): ±8px at most, stepping every 10 minutes of the night
    // window. The Portal panel is LCD, so this is persistence
    // insurance, not a fix — and it keeps the face from sitting
    // perfectly static for 9 hours.
    private static final int[][] NIGHT_SHIFTS = {
        {0, 0}, {8, 0}, {8, 8}, {0, 8}, {-8, 8},
        {-8, 0}, {-8, -8}, {0, -8}, {8, -8}
    };
    // Swipe tracking for photo cycling (v2.24).
    private float swipeDownX, swipeDownY;

    // Views the night face hides.
    private View rightCol, bottomBlockView;
    private LinearLayout leftCol;
    // Settings panel widgets.
    private View settingsPanel;
    // Tap-for-definition overlay (v2.90): one shared popover
    // for every Settings "?" — title and text swap per card.
    private View defOverlay;
    private TextView defTitleView, defTextView;
    private TextView zipDisplay, zipResult, nightToggleView, nightStartView, nightEndView;
    private final TextView[] displayBtns = new TextView[4];
    private String zipBuffer = "";
    private View keypadSection;
    private Button changeBtn;
    private boolean keypadOpen = false;
    // ZIP suggestion (v2.87): the geo-IP detect flow's banner and
    // its pending result, plus the Reset two-tap arm state.
    private View suggestBanner;
    private TextView suggestText;
    private Button detectBtn, suggestUseBtn;
    private String suggestedZip = "";
    private int detectGen = 0; // stale-callback guard for detectZip
    private boolean resetArmed = false;
    private Button resetBtn;
    private long lastTouchMs = System.currentTimeMillis();
    private boolean nightFaceOn = false;
    private float lastBrightness = -2f;

    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            Date now = new Date();
            clockView.setText(new SimpleDateFormat("h:mm", Locale.US).format(now));
            dateView.setText(new SimpleDateFormat("EEEE, MMMM d", Locale.US).format(now));
            // Cycle the banner when several alerts are active.
            if (activeAlerts.size() > 1) {
                alertRotateIdx++;
                updateAlertBanner();
            }
            refreshStaleFooter();
            // Keep the offline surfaces current as states age
            // (v2.86): the no-data line's "Loading…" gives way
            // to the failure line after the first failed cycle,
            // and a banner alert past expiry is re-marked
            // UNVERIFIED while the feeds are unreachable.
            updateOfflineUi();
            if (alertsDown || alertsPartial) updateAlertBanner();
            // Unconditional (review fix): the takeover meta
            // must also UN-mark when the feeds recover, which
            // the outage-gated call never did.
            refreshTakeoverMeta();
            if (leftPage == 1
                    && System.currentTimeMillis() - lastTouchMs > 5 * 60 * 1000L) {
                goLeftPage(0);
            }
            if (page == 1) {
                updatePage2Line();
                // Page 2 is an inspection page: after 5 idle
                // minutes the home face comes back on its own.
                if (System.currentTimeMillis() - lastTouchMs > 5 * 60 * 1000L) {
                    goPage(0);
                }
            }
            ui.postDelayed(this, 15000);
        }
    };

    private final Runnable weatherTick = new Runnable() {
        @Override public void run() {
            fetchWeather();
            ui.postDelayed(this, 15 * 60 * 1000);
        }
    };

    private final Runnable policyTick = new Runnable() {
        @Override public void run() {
            applyPolicy();
            ui.postDelayed(this, 5000);
        }
    };

    private final Runnable alertTick = new Runnable() {
        @Override public void run() {
            fetchAlerts();
            ui.postDelayed(this, 5 * 60 * 1000);
        }
    };

    // Failure retries (v2.86, item 8): one-shot, scheduled by
    // the fetch outcomes at 1 min then 5 min before the normal
    // tick cadence takes over again. The base ticks above are
    // unchanged; these only pull a retry earlier after a
    // failure, and any success cancels the pending one.
    private final Runnable weatherRetry = new Runnable() {
        @Override public void run() {
            Log.i("PortalWeather", "forecast retry firing");
            fetchWeather();
        }
    };

    private final Runnable alertRetry = new Runnable() {
        @Override public void run() {
            Log.i("PortalWeather", "alert retry firing");
            fetchAlerts();
        }
    };

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN
                && ev.getPointerCount() == 2) {
            twoFinger = true;
            twoEnded = false;
            twoMidStart = (ev.getX(0) + ev.getX(1)) / 2f;
            // Panel-scoped paging (v2.65, Scott): a two-finger
            // swipe only turns the page of the box it starts
            // over. Record whether this gesture began over the
            // right slot (NEXT HOURS by day, the radar itself
            // on page 2); a swipe over the clock box is not
            // the right panel's to obey.
            float midY = (ev.getY(0) + ev.getY(1)) / 2f;
            View slot = (page == 1 && radarView != null) ? radarView : rightCol;
            twoOverRight = false;
            if (slot != null && slot.getVisibility() == View.VISIBLE) {
                int[] loc = new int[2];
                slot.getLocationInWindow(loc);
                twoOverRight = twoMidStart >= loc[0]
                    && twoMidStart < loc[0] + slot.getWidth()
                    && midY >= loc[1] && midY < loc[1] + slot.getHeight();
            }
            View lslot = leftPage == 1 ? condPanel : leftCol;
            twoOverLeft = false;
            if (lslot != null && lslot.getVisibility() == View.VISIBLE) {
                int[] loc = new int[2];
                lslot.getLocationInWindow(loc);
                twoOverLeft = twoMidStart >= loc[0]
                    && twoMidStart < loc[0] + lslot.getWidth()
                    && midY >= loc[1] && midY < loc[1] + lslot.getHeight();
            }
            float ddx = ev.getX(0) - ev.getX(1);
            float ddy = ev.getY(0) - ev.getY(1);
            twoSpanStart = (float) Math.sqrt(ddx * ddx + ddy * ddy);
        } else if (ev.getActionMasked() == MotionEvent.ACTION_POINTER_UP
                && twoFinger && ev.getPointerCount() == 2) {
            twoMidEnd = (ev.getX(0) + ev.getX(1)) / 2f;
            float ddx = ev.getX(0) - ev.getX(1);
            float ddy = ev.getY(0) - ev.getY(1);
            twoSpanEnd = (float) Math.sqrt(ddx * ddx + ddy * ddy);
            twoEnded = true;
            // Two-finger swipe turns the page (v2.58): both
            // fingers travel together sideways. A pinch (span
            // change) belongs to the radar view, not the pager.
            boolean panelsClosed = (settingsPanel == null
                    || settingsPanel.getVisibility() != View.VISIBLE)
                && (alertPanel == null
                    || alertPanel.getVisibility() != View.VISIBLE);
            // The no-data face owns its screen (review fix):
            // a two-finger swipe must not page it away into
            // the empty Conditions board or panels.
            if (panelsClosed && !nightFaceOn && !noDataFace) {
                float dMid = twoMidEnd - twoMidStart;
                float dSpan = Math.abs(twoSpanEnd - twoSpanStart);
                Log.i("PortalWeather", "twoFingerSwipe dMid=" + dMid
                    + " dSpan=" + dSpan + " overRight=" + twoOverRight
                    + " overLeft=" + twoOverLeft);
                if (twoOverRight && optRadar && dSpan < 60 && dMid < -90) goPage(1);
                else if (twoOverRight && optRadar && dSpan < 60 && dMid > 90) goPage(0);
                else if (twoOverLeft && optConditions && dSpan < 60 && dMid < -90) goLeftPage(1);
                else if (twoOverLeft && optConditions && dSpan < 60 && dMid > 90) goLeftPage(0);
            }
        }
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            twoFinger = false;
            twoEnded = false;
            lastTouchMs = System.currentTimeMillis();
            if (!controlsShown && !nightFaceOn) {
                controlsShown = true;
                fadeInControls();
            }
            swipeDownX = ev.getX();
            swipeDownY = ev.getY();
        } else if (ev.getAction() == MotionEvent.ACTION_UP) {
            // Swipe photo cycling (v2.24, widescreen guide's gesture
            // model for ambient faces): a firm horizontal swipe cycles
            // the background photo — left = next, right = previous —
            // with no added chrome. The New Photo pill does the same
            // by day; at night the pill stays hidden (v2.15) and the
            // gesture is the quiet way to change the photo. Observed
            // only: taps and button presses pass through untouched,
            // and swipes are ignored while Settings is open (its
            // ScrollView owns vertical gestures there).
            float dx = ev.getX() - swipeDownX;
            float dy = ev.getY() - swipeDownY;
            if (!twoFinger && page == 0 && (settingsPanel == null
                    || settingsPanel.getVisibility() != View.VISIBLE)
                    && Math.abs(dx) > 140
                    && Math.abs(dx) > 2 * Math.abs(dy)) {
                if (dx < 0) nextPhoto(); else prevPhoto();
            } else if (!twoFinger && (settingsPanel == null
                    || settingsPanel.getVisibility() != View.VISIBLE)
                    && dy < -140 && Math.abs(dy) > 2 * Math.abs(dx)
                    && swipeDownY > getResources().getDisplayMetrics().heightPixels - 180) {
                // Swipe up from the bottom edge (v2.25, guide §5):
                // the ambient face's route into the interactive state
                // (Settings), alongside the Settings pill.
                openSettings();
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    /** Defensive pref parse (review fix): a malformed saved
     *  coordinate must never crash startup. */
    private static double parsePrefDouble(String s, double fallback) {
        if (s == null) return fallback;
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return fallback;
        }
    }

    private void loadPrefs() {
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        placeLabel = prefs.getString("placeLabel", placeLabel);
        locZip = prefs.getString("zip", locZip);
        locationSet = !locZip.isEmpty();
        toneStyle = prefs.getString("toneStyle", "classic");
        // v2.94: the alternate style's stored value was
        // renamed; map the old value to the current style.
        if ("eas".equals(toneStyle)) toneStyle = "stutter";
        countryCode = prefs.getString("countryCode", "US");
        metricUnits = prefs.contains("units")
            ? "metric".equals(prefs.getString("units", "us"))
            : !"US".equals(countryCode);
        countySame = prefs.getString("countySame", countySame);
        countyLookupFailed = prefs.getBoolean("countyFailed", false);
        locLat = parsePrefDouble(prefs.getString("lat", null), locLat);
        locLon = parsePrefDouble(prefs.getString("lon", null), locLon);
        locTz = prefs.getString("tz", locTz);
        displayDimMin = prefs.getInt("dimMin", 0);
        // Frame geometry by device (v2.87, Scott's rule): the
        // original Portal (Build.DEVICE "aloha") gets the
        // rounded frame; anything newer gets square corners.
        // No preference, no Settings control — the hardware
        // decides. A saved "profile" value from the brief
        // switchable build is simply never read again.
        boolean originalPortal = "aloha".equalsIgnoreCase(
            android.os.Build.DEVICE == null ? "" : android.os.Build.DEVICE);
        frameBezel = originalPortal ? ROUNDED_BEZEL : 0;
        frameRadius = originalPortal ? ROUNDED_RADIUS : 0f;
        nightEnabled = prefs.getBoolean("nightEnabled", true);
        optNarrative = prefs.getBoolean("optNarrative", false);
        optSunTimes = prefs.getBoolean("optSunTimes", false);
        optWindGusts = prefs.getBoolean("optWindGusts", false);
        optUv = prefs.getBoolean("optUv", false);
        optPrecipAmt = prefs.getBoolean("optPrecipAmt", false);
        optAqi = prefs.getBoolean("optAqi", false);
        optRadar = prefs.getBoolean("optRadar", false);
        optConditions = prefs.getBoolean("optConditions", false);
        radarStyle = prefs.getInt("radarStyle", 1);
        alertArmed = prefs.getBoolean("alertArmed", true);
        nightStartMin = prefs.getInt("nightStart", 22 * 60);
        nightEndMin = prefs.getInt("nightEnd", 7 * 60);
        alertBaselineDone = prefs.getBoolean("alertBaselineDone", false);
        // Migration: a legacy completed baseline counts for
        // both feeds.
        nwsBaselineDone = prefs.getBoolean("alertNwsBaselineDone",
            alertBaselineDone);
        ipawsBaselineDone = prefs.getBoolean("alertIpawsBaselineDone",
            alertBaselineDone);
        lastToneAlertId = prefs.getString("alertLastToneId", "");
        lastToneAlertKey = prefs.getString("alertLastToneKey", "");
        Set<String> saved = prefs.getStringSet("alertSoundedIds", null);
        if (saved != null) soundedAlertIds.addAll(saved);
        forecastSource = prefs.getString("forecastSource", "auto");
        lastForecastOkMs = prefs.getLong("lastForecastOkMs", 0);
        lastAlertsOkMs = prefs.getLong("lastAlertsOkMs", 0);
        lastSourceLabel = prefs.getString("lastSourceLabel", "Open-Meteo");
        Set<String> acked = prefs.getStringSet("alertAckedIds", null);
        if (acked != null) ackedAlertIds.addAll(acked);
        try {
            alertHistory = new JSONArray(prefs.getString("alertHistory", "[]"));
        } catch (Exception e) {
            alertHistory = new JSONArray();
        }
    }

    private void saveAlertPrefs() {
        prefs.edit()
            .putBoolean("alertBaselineDone", alertBaselineDone)
            .putBoolean("alertNwsBaselineDone", nwsBaselineDone)
            .putBoolean("alertIpawsBaselineDone", ipawsBaselineDone)
            .putString("alertLastToneId", lastToneAlertId)
            .putString("alertLastToneKey", lastToneAlertKey)
            .putStringSet("alertSoundedIds", new HashSet<>(soundedAlertIds))
            .putStringSet("alertAckedIds", new HashSet<>(ackedAlertIds))
            .putString("alertHistory", alertHistory.toString())
            .apply();
    }

    private void saveFetchPrefs() {
        prefs.edit()
            .putLong("lastForecastOkMs", lastForecastOkMs)
            .putLong("lastAlertsOkMs", lastAlertsOkMs)
            .putString("lastSourceLabel", lastSourceLabel)
            .apply();
    }

    private void savePrefs() {
        prefs.edit()
            .putString("placeLabel", placeLabel)
            .putString("zip", locZip)
            .putString("countySame", countySame)
            .putBoolean("countyFailed", countyLookupFailed)
            .putString("lat", String.valueOf(locLat))
            .putString("lon", String.valueOf(locLon))
            .putString("tz", locTz)
            .putInt("dimMin", displayDimMin)
            .putBoolean("nightEnabled", nightEnabled)
            .putBoolean("optNarrative", optNarrative)
            .putBoolean("optSunTimes", optSunTimes)
            .putBoolean("optWindGusts", optWindGusts)
            .putBoolean("optUv", optUv)
            .putBoolean("optPrecipAmt", optPrecipAmt)
            .putBoolean("optAqi", optAqi)
            .putBoolean("optRadar", optRadar)
            .putBoolean("optConditions", optConditions)
            .putInt("radarStyle", radarStyle)
            .putBoolean("alertArmed", alertArmed)
            .putString("toneStyle", toneStyle)
            .putString("countryCode", countryCode)
            .putString("forecastSource", forecastSource)
            .putInt("nightStart", nightStartMin)
            .putInt("nightEnd", nightEndMin)
            .apply();
    }

    private String apiUrl() {
        String tz;
        try {
            tz = (locTz == null || locTz.isEmpty()) ? "auto"
                : URLEncoder.encode(locTz, "UTF-8");
        } catch (Exception e) {
            tz = "auto";
        }
        return "https://api.open-meteo.com/v1/forecast?latitude=" + locLat
            + "&longitude=" + locLon
            + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m,wind_direction_10m,wind_gusts_10m,is_day,pressure_msl,dew_point_2m"
            + "&hourly=temperature_2m,weather_code,precipitation_probability,precipitation,wind_speed_10m,is_day,uv_index,visibility,pressure_msl"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,uv_index_max,precipitation_sum"
            + "&temperature_unit=" + (metricUnits ? "celsius" : "fahrenheit")
            + "&wind_speed_unit=" + (metricUnits ? "kmh" : "mph")
            + "&timezone=" + tz
            + "&forecast_days=7";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        loadPrefs();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // True black behind the app (v2.17): the bezel's clip outline
        // also clips the frame's own background, so the band shows the
        // WINDOW background — the default theme's dark gray read as
        // mid-gray on device. Black here makes the edge black-black.
        getWindow().setBackgroundDrawable(
            new android.graphics.drawable.ColorDrawable(Color.BLACK));

        FrameLayout frame = new FrameLayout(this);
        frameLayout = frame;
        frame.setBackgroundColor(Color.BLACK);
        // Bezel (v2.16): content insets by BEZEL on a black frame, and
        // the frame clips its children to a rounded rect at that inset,
        // so the photo area gets rounded corners inside a black band —
        // the look of a physical display border.
        frame.setPadding(frameBezel, frameBezel, frameBezel, frameBezel);
        frame.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(frameBezel, frameBezel,
                    view.getWidth() - frameBezel, view.getHeight() - frameBezel, frameRadius);
            }
        });
        frame.setClipToOutline(true);
        bgView = new ImageView(this);
        bgView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        frame.addView(bgView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        creditView = new TextView(this);
        creditView.setTextSize(13);
        creditView.setTextColor(DIM);
        FrameLayout.LayoutParams creditLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        creditLp.gravity = Gravity.BOTTOM | Gravity.END;
        creditLp.setMargins(0, 0, 24, 12);
        // v2.38: creditView is no longer added — its text feeds the
        // single consolidated footer line (updateFooter).

        // Status line lives at the bottom-left, same small size as the
        // photo credit at bottom-right, as a counterbalance (Scott,
        // Dec 6, 2026).
        statusView = new TextView(this);
        statusView.setTextSize(13);
        statusView.setTextColor(Color.argb(165, 190, 198, 205)); // one quiet footer line (v2.38)
        statusView.setShadowLayer(6, 0, 2, Color.argb(200, 0, 0, 0));
        FrameLayout.LayoutParams statusLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        // v2.79 (Scott): the consolidated footer line sits
        // centered, a few pixels lower than before.
        statusLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        statusLp.setMargins(0, 0, 0, 7);
        frame.addView(statusView, statusLp);

        // Bottom-center controls: New Photo + Settings (v2.2). Since v2.4
        // they live in the root layout flow under the 7-day strip instead
        // of floating over it, so they never cover the precip-% row.
        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controlsRow = controls;
        TextView newPhotoBtn = pillButton("↻ New photo");
        pillPhotoBtn = newPhotoBtn;
        newPhotoBtn.setOnClickListener(v -> nextPhoto());
        controls.addView(newPhotoBtn);
        TextView settingsBtn = pillButton("⚙ Settings");
        pillSettingsBtn = settingsBtn;
        settingsBtn.setOnClickListener(v -> openSettings());
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.setMargins(14, 0, 0, 0);
        settingsBtn.setLayoutParams(sbLp);
        controls.addView(settingsBtn);
        TextView alexaBtn = pillButton("Alexa");
        pillAlexaBtn = alexaBtn;
        alexaBtn.setOnClickListener(v -> launchAlexa());
        LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        abLp.setMargins(14, 0, 0, 0);
        alexaBtn.setLayoutParams(abLp);
        alexaBtn.setVisibility(View.GONE);
        controls.addView(alexaBtn);

        // v1.5 layout (Scott, Dec 6, 2026): use more of the full screen —
        // top row is clock/current + an enlarged NEXT HOURS column, and the
        // 7-day forecast runs horizontally across the bottom.
        LinearLayout root = new LinearLayout(this);
        mainRoot = root;
        // v2.46: the hourly panel is translated right into the frame's
        // corner sweep (v2.44-45); intermediate parents must not clip
        // it at their padding box — the frame's own rounded outline
        // remains the only clip, and the panel's corner arc sits
        // inside that arc.
        root.setClipChildren(false);
        root.setOrientation(LinearLayout.VERTICAL);
        // Bottom padding reserves the bottom credit line's zone (status
        // left, Made with Muse center, photo credit right — all FrameLayout
        // overlays), so the in-flow controls row ends above it (v2.8).
        // v2.48: Scott asked to squeeze the palette out a few more
        // pixels — sides 28->23 (+10 of width), top 6->3 and bottom
        // 30->27 (+6 of height, keeping the content box's aspect).
        // The frame band itself (Profile 1: 6px / 64px) is untouched.
        root.setPadding(23, 3, 23, 27);
        frame.addView(root, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Severe-alert banner (v2.56): first child of the root, so
        // it sits above everything on both faces (it is NOT one of
        // the views the night face hides — an alert matters more
        // than the night composition). GONE until an alert is
        // active; its color is set per alert in updateAlertBanner.
        alertBanner = text("", 20, FG, TF_MED);
        alertBanner.setGravity(Gravity.CENTER);
        alertBanner.setSingleLine(true);
        alertBanner.setPadding(18, 9, 18, 9);
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        aLp.setMargins(0, 5, 0, 7);
        alertBanner.setLayoutParams(aLp);
        alertBanner.setVisibility(View.GONE);
        alertBanner.setOnClickListener(v -> openAlertDetail());
        root.addView(alertBanner);

        // Connectivity status banner (v2.86): a slim neutral
        // line naming a network problem, visually distinct
        // from the alarm-colored alert banner above it. The
        // footer keeps its own job (data age); this banner
        // says what is wrong. GONE unless a problem state is
        // active (see updateOfflineUi).
        netBanner = text("", 18, FG, TF_MED);
        netBanner.setGravity(Gravity.CENTER);
        netBanner.setSingleLine(true);
        netBanner.setPadding(18, 7, 18, 7);
        GradientDrawable nbBg = new GradientDrawable();
        nbBg.setColor(Color.rgb(51, 65, 85));
        nbBg.setCornerRadius(14);
        netBanner.setBackground(nbBg);
        LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        nbLp.setMargins(0, 0, 0, 7);
        netBanner.setLayoutParams(nbLp);
        netBanner.setVisibility(View.GONE);
        root.addView(netBanner);

        LinearLayout top = new LinearLayout(this);
        top.setClipChildren(false);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));

        // ---- Left column: clock + current conditions ----
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f));
        leftCol = left;
        setLeftFrame(true);

        clockView = text("–:––", 146, CLOCK_DAY, TF_THIN);
        clockView.setLetterSpacing(-0.01f);
        clockView.setIncludeFontPadding(false);
        // v2.75: tighten the hero lines' internal leading —
        // the glyphs keep their size, the line boxes give back
        // the ~20px the two-line detail block was overflowing.
        clockView.setLineSpacing(0, 0.88f);
        dateView = text("", 36, CLOCK_DAY, Typeface.NORMAL);
        dateView.setLineSpacing(0, 0.92f);
        tempView = text("––°", 94, CLOCK_DAY, TF_THIN);
        tempView.setLetterSpacing(-0.01f);
        tempView.setIncludeFontPadding(false);
        tempView.setLineSpacing(0, 0.88f);
        condView = text("Loading…", 35, CLOCK_DAY, Typeface.NORMAL);
        condView.setLineSpacing(0, 0.92f);
        detailView = text("", 20, DIM, Typeface.NORMAL);
        // v2.74: two wrapped detail lines overflowed the clock
        // box's bottom edge by a few pixels (Scott's screenshot,
        // Dec 7, 2026 — "UV max 3" sliced). Font padding off and
        // tighter line spacing buy the room back without
        // shrinking the clock or the temperature.
        detailView.setIncludeFontPadding(false);
        detailView.setLineSpacing(0, 0.92f);

        left.addView(clockView);
        left.addView(dateView);
        dateTempSpacer = spacer(2);
        left.addView(dateTempSpacer);
        left.addView(tempView);
        left.addView(condView);
        left.addView(spacer(0));
        left.addView(detailView);
        detailView.setMaxLines(2);
        // No-data line (v2.86): shown only in the no-data
        // state (nothing has ever rendered), in place of the
        // temperature/condition/detail block — one plain
        // sentence naming the problem, driven by NetState.
        // The gap above it is a top margin, not a spacer
        // view (review fix): an always-visible spacer stole
        // 12px from fitDetailText()'s height math, while a
        // GONE view's margins collapse to zero.
        noDataView = text("", 26, CLOCK_DAY, Typeface.NORMAL);
        noDataView.setLineSpacing(0, 1.05f);
        noDataView.setVisibility(View.GONE);
        LinearLayout.LayoutParams ndLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        ndLp.setMargins(0, 12, 0, 0);
        noDataView.setLayoutParams(ndLp);
        left.addView(noDataView);

        // ---- Right column: hourly, enlarged to fill the freed space ----
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f));
        right.setPadding(24, 10, 20, 10);
        // Simulated Liquid Glass (v2.25, guide §6): high-alpha fill +
        // 1px specular border; no backdrop blur exists on API 28.
        right.setBackground(glassBgTopRight(150));
        // v2.44: Scott asked for the block right 5, then 5 more. A
        // translation moves the whole panel (a left-margin change
        // would only narrow it — its right edge is pinned by the
        // root padding). Layout is untouched, so the 7-day strip's
        // spacing below is unaffected.
        // v2.50: pulled back 14->4. The v2.48 palette expansion (+5
        // layout) and the v2.49 canvas shift (+2) stacked on the 14
        // and put the panel's right edge ~1px from the frame outline,
        // so the frame's corner arc cropped the edge. At 4 the edge
        // sits ~15px in — matching the ~16px top inset and the
        // Backup-state-2 corner gap Scott approved.
        right.setTranslationX(4);
        LinearLayout.LayoutParams rLp =
            (LinearLayout.LayoutParams) right.getLayoutParams();
        // v2.43: Scott's nudge — panel down 3 so its corner settles
        // into the frame sweep instead of crowding it.
        rLp.setMargins(16, 7, 0, 0); // down 3 (v2.43) + 4 (v2.45, Scott)
        right.setLayoutParams(rLp);
        rightCol = right;

        TextView hTitle = text("NEXT HOURS", 26, FG, TF_MED);
        hTitle.setLetterSpacing(0.02f);

        right.addView(hTitle);
        right.addView(spacer(6));
        // Hourly rows are structured fixed-width columns (v2.9): padding
        // a single monospace string misaligned the precip column whenever
        // an icon's string length differed (the plain-cloud rows).
        for (int i = 0; i < 10; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f);
            rowLp.setMargins(0, 1, 0, 1);
            row.setLayoutParams(rowLp);
            hrHour[i] = fixedText(26, FG, Typeface.NORMAL, 104);
            hrHour[i].setGravity(Gravity.RIGHT);
            hrTemp[i] = fixedText(26, FG, Typeface.NORMAL, 84);
            hrTemp[i].setGravity(Gravity.RIGHT);
            hrIcon[i] = fixedText(24, FG, Typeface.NORMAL, 64);
            hrIcon[i].setGravity(Gravity.CENTER);
            hrPop[i] = fixedText(26, ACCENT, Typeface.NORMAL, 76);
            hrPop[i].setGravity(Gravity.RIGHT);
            row.addView(hrHour[i]);
            row.addView(hrTemp[i]);
            row.addView(hrIcon[i]);
            row.addView(hrPop[i]);
            right.addView(row);
        }

        radarView = new RadarView(this);
        // v2.60 (Scott): the radar swaps with NEXT HOURS, not
        // with the clock column, so it carries that panel's
        // exact layout params — same slot, same size.
        LinearLayout.LayoutParams radLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f);
        radLp.setMargins(16, 7, 0, 0);
        radarView.setLayoutParams(radLp);
        radarView.setTranslationX(4);
        radarView.setVisibility(View.GONE);
        radarView.setStyle(radarStyle);
        // Conditions board (v2.66, Scott's pick): the clock
        // box's second page — every current number as big
        // tiles, in a glass panel identical to the clock box.
        LinearLayout cond = new LinearLayout(this);
        cond.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f);
        cLp.setMargins(0, 7, 16, 0);
        cond.setLayoutParams(cLp);
        cond.setTranslationX(-4);
        cond.setPadding(20, 8, 24, 8);
        cond.setBackground(glassBgTopLeft(150));
        cond.setVisibility(View.GONE);
        TextView cTitle = text("CONDITIONS", 26, FG, TF_MED);
        cTitle.setLetterSpacing(0.02f);
        cond.addView(cTitle);
        cond.addView(spacer(10));
        String[] condLabels = {"FEELS-LIKE", "HUMIDITY", "WIND", "GUSTS",
            "UV NOW", "PRESSURE", "DEW POINT", "VISIBILITY"};
        for (int r = 0; r < 4; r++) {
            LinearLayout crow = new LinearLayout(this);
            crow.setOrientation(LinearLayout.HORIZONTAL);
            crow.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f));
            for (int c = 0; c < 2; c++) {
                int k = r * 2 + c;
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f));
                TextView lab = text(condLabels[k], 14, DIM, TF_MED);
                lab.setLetterSpacing(0.05f);
                tile.addView(lab);
                condVal[k] = text("—", 31, FG, TF_MED);
                if (k == 5) condVal[k].setTextSize(24);
                tile.addView(condVal[k]);
                crow.addView(tile);
            }
            cond.addView(crow);
        }
        condPanel = cond;
        top.addView(left);
        top.addView(condPanel);
        top.addView(right);
        top.addView(radarView);
        root.addView(top);
        // Middle band (v2.57): the optional sun/AQI line on the
        // left and the narrative line centered share one row
        // between the top area and the 7-day strip — the left
        // column has no vertical room for another line.
        LinearLayout band = new LinearLayout(this);
        band.setOrientation(LinearLayout.HORIZONTAL);
        band.setGravity(Gravity.CENTER_VERTICAL);
        band.setVisibility(View.GONE);
        sunView = text("", 18, CLOCK_DAY, Typeface.NORMAL);
        sunView.setVisibility(View.GONE);
        LinearLayout.LayoutParams sunLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        sunView.setLayoutParams(sunLp);
        sunView.setGravity(Gravity.CENTER);
        sunView.setPadding(0, 2, 0, 2);
        band.addView(sunView);
        narrativeView = text("", 18, CLOCK_DAY, Typeface.NORMAL);
        narrativeView.setGravity(Gravity.CENTER);
        narrativeView.setVisibility(View.GONE);
        // v2.62 (Scott): the band's two halves mirror the two
        // panels — sun/AQI centered under the clock box, the
        // narrative (peak temp) centered under NEXT HOURS, in
        // one matched font. The dots overlay the right half so
        // they never shift the centering.
        android.widget.FrameLayout bandRight = new android.widget.FrameLayout(this);
        bandRight.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
        narrativeView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        narrativeView.setMaxLines(2);
        bandRight.addView(narrativeView);
        dotsView = text("● ○", 13, DIM, Typeface.NORMAL);
        dotsView.setGravity(Gravity.CENTER);
        dotsView.setVisibility(View.GONE);
        dotsView.setPadding(0, 8, 30, 8);
        dotsView.setLayoutParams(new android.widget.FrameLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            Gravity.RIGHT | Gravity.CENTER_VERTICAL));
        dotsView.setOnClickListener(v -> goPage(page == 0 ? 1 : 0));
        bandRight.addView(dotsView);
        band.addView(bandRight);
        bandRow = band;
        root.addView(band);
        LinearLayout page2Row = new LinearLayout(this);
        page2Row.setOrientation(LinearLayout.HORIZONTAL);
        page2Row.setGravity(Gravity.CENTER_VERTICAL);
        page2Row.setVisibility(View.GONE);
        page2View = text("", 20, CLOCK_DAY, Typeface.NORMAL);
        page2View.setVisibility(View.GONE); // v2.60: dots-only strip
        page2View.setGravity(Gravity.CENTER);
        page2View.setPadding(40, 4, 40, 4);
        page2View.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
        page2Row.addView(page2View);
        dotsView2 = text("○ ●", 13, DIM, Typeface.NORMAL);
        dotsView2.setGravity(Gravity.CENTER);
        dotsView2.setPadding(0, 8, 30, 8);
        dotsView2.setOnClickListener(v -> goPage(page == 0 ? 1 : 0));
        page2Row.addView(dotsView2);
        page2RowView = page2Row;
        root.addView(page2Row);

        // ---- Bottom block: 7-day forecast across the full width, with
        // ---- Bottom strip: 7-day forecast. v2.36 (panel feedback
        // ---- step 2): the rotated edge label is gone — "7-DAY" now
        // ---- heads the panel like NEXT HOURS heads the hourly one,
        // ---- and the day columns take the full panel width.
        LinearLayout bottomBlock = new LinearLayout(this);
        bottomBlock.setOrientation(LinearLayout.VERTICAL);
        bottomBlockView = bottomBlock;
        bottomBlock.setBackground(glassBg(150));
        // v2.53 (Scott): the "7" in 7-DAY crowded the panel's left
        // edge at the old 16px inset. Apple card layout insets
        // header text on the 8pt grid at 24px here — the same
        // left inset NEXT HOURS already uses (24px) — so both
        // panel headers now share one inset and the title clears
        // the 36px corner radius optically. Right inset matched
        // for symmetry (the Sun column was equally close).
        bottomBlock.setPadding(24, 6, 24, 6);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        bLp.setMargins(0, 6, 0, 0);
        bottomBlock.setLayoutParams(bLp);
        View divider = new View(this);
        divider.setBackgroundColor(Color.argb(90, 255, 255, 255));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 2);
        divLp.setMargins(0, 4, 0, 8);
        divider.setLayoutParams(divLp);
        LinearLayout headRow = new LinearLayout(this);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bTitle = text("7-DAY", 20, FG, TF_MED);
        bTitle.setLetterSpacing(0.02f);
        bTitle.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
        headRow.addView(bTitle);
        alertChipView = text("", 14, FG, TF_MED);
        alertChipView.setLetterSpacing(0.04f);
        alertChipView.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        // v2.75 (Scott): the chip itself is the arm switch —
        // tapping it toggles the NWS tone, same as the
        // Settings row. Padding widens the tap target.
        alertChipView.setPadding(12, 8, 4, 8);
        alertChipView.setOnClickListener(v -> {
            alertArmed = !alertArmed;
            savePrefs();
            refreshSettingsWidgets();
            refreshAlertChip();
        });
        headRow.addView(alertChipView);
        bottomBlock.addView(headRow);
        refreshAlertChip();
        bottomBlock.addView(divider);
        LinearLayout stripRow = new LinearLayout(this);
        stripRow.setOrientation(LinearLayout.HORIZONTAL);
        stripRow.setGravity(Gravity.CENTER_VERTICAL);
        stripRow.setClipChildren(false);
        LinearLayout dailyRow = new LinearLayout(this);
        dailyRow.setOrientation(LinearLayout.HORIZONTAL);
        dailyRow.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
        for (int i = 0; i < 7; i++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
            dailyDay[i] = centered(text("", 19, FG, TF_MED));
            dailyIcon[i] = centered(text("", 24, FG, Typeface.NORMAL));
            dailyTemp[i] = centered(text("", 20, FG, TF_MED));
            dailyCond[i] = centered(text("", 14, DIM, Typeface.NORMAL));
            dailyPop[i] = centered(text("", 16, ACCENT, Typeface.NORMAL));
            col.addView(dailyDay[i]);
            col.addView(dailyIcon[i]);
            col.addView(dailyTemp[i]);
            col.addView(dailyCond[i]);
            col.addView(dailyPop[i]);
            dailyRow.addView(col);
        }
        stripRow.addView(dailyRow);
        bottomBlock.addView(stripRow);
        root.addView(bottomBlock);

        // Controls row in the flow at the bottom (v2.4).
        LinearLayout.LayoutParams controlsLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        controlsLp.setMargins(0, 6, 0, 0);
        controls.setLayoutParams(controlsLp);
        root.addView(controls);

        // "Made with Muse" credit (Scott, v2.5). v2.8: it was the last
        // in-flow child of root and got squeezed to a 15px-high view at
        // the screen edge, clipping the glyphs in half. It now lives as
        // a FrameLayout overlay on the bottom credit line, centered
        // between the status line (left) and the photo credit (right),
        // measured at its full height like those two views.
        TextView madeWith = text("Made with Muse", 11, DIM, Typeface.NORMAL);
        madeWithView = madeWith;
        madeWith.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams mwLp = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        mwLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        mwLp.setMargins(0, 0, 0, 12);
        // v2.38: not added as its own view — "Made with Muse" is the
        // tail of the consolidated footer line now.

        settingsPanel = buildSettingsPanel();
        settingsPanel.setVisibility(View.GONE);
        frame.addView(settingsPanel, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        alertPanel = buildAlertPanel();
        alertPanel.setVisibility(View.GONE);
        frame.addView(alertPanel, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        takeoverPanel = buildTakeoverPanel();
        takeoverPanel.setVisibility(View.GONE);
        frame.addView(takeoverPanel, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Tap-for-definition overlay (v2.90): topmost, so a
        // definition opened from Settings draws over the
        // panel it explains.
        defOverlay = buildDefOverlay();
        defOverlay.setVisibility(View.GONE);
        frame.addView(defOverlay, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(frame);
        refreshPageChrome();
        loadForecastCache();
        // v2.86: connectivity layer live from the start, and
        // if a location exists but nothing has ever rendered
        // (no cache, first fetch still to come), the face
        // opens in the designed no-data state instead of the
        // construction placeholders.
        initConnectivity();
        // The designed no-data face owns every pre-first-
        // render state, including a fresh install with no
        // ZIP yet — its line says to set the ZIP (review
        // fix: gating on locationSet left the fresh-install
        // face on the construction placeholders).
        if (!hasRenderedData) enterNoDataFace();
        if (countyLookupFailed) retryCountyLookup();
        updateOfflineUi();
        if (!locationSet) {
            // First run (v2.84): no location chosen yet — open
            // straight to the Settings ZIP prompt. Nothing is
            // fetched until a ZIP is set.
            openSettings();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(clockTick);
        ui.removeCallbacks(weatherTick);
        ui.removeCallbacks(policyTick);
        ui.removeCallbacks(alertTick);
        // The ticks below fetch immediately, so a backoff
        // retry left pending from before the pause would
        // double-fire (review fix).
        ui.removeCallbacks(weatherRetry);
        ui.removeCallbacks(alertRetry);
        ui.post(clockTick);
        ui.post(weatherTick);
        ui.post(policyTick);
        ui.post(alertTick);
        // Radar was stopped in onPause; restart it if its page
        // is the one showing (review fix).
        if (radarView != null && page == 1 && optRadar && !nightFaceOn) {
            radarView.start();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(clockTick);
        ui.removeCallbacks(weatherTick);
        ui.removeCallbacks(policyTick);
        ui.removeCallbacks(alertTick);
        // Backoff retries stop with the ticks (review fix):
        // a pending retry must not fetch against a paused —
        // or worse, destroyed — activity. onResume's ticks
        // refetch immediately, so no recovery is lost.
        ui.removeCallbacks(weatherRetry);
        ui.removeCallbacks(alertRetry);
        // The radar animates and fetches on its own handler;
        // stop it with everything else (review fix).
        if (radarView != null) radarView.stop();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(weatherRetry);
        ui.removeCallbacks(alertRetry);
        // Supersede in-flight fetches (review fix): a late
        // commit post must not render or schedule retries
        // against a destroyed activity.
        fetchGen++;
        alertGen++;
        if (connMgr != null && netCallback != null) {
            try { connMgr.unregisterNetworkCallback(netCallback); }
            catch (Exception ignore) { }
        }
        super.onDestroy();
    }

    // ================= Display policy: dimming + night mode =================

    static boolean inWindow(int nowMin, int startMin, int endMin) {
        if (startMin == endMin) return false;
        if (startMin < endMin) return nowMin >= startMin && nowMin < endMin;
        return nowMin >= startMin || nowMin < endMin;
    }

    // ================= Alexa (optional, presence-detected) =================

    private boolean packagePresent(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // Show the Alexa pill only when one of the Alexa builds installed
    // Dec 6 is on the unit (falcon, or the millennium hey listener).
    private long lastAlexaCheckMs = 0;

    private void refreshAlexaPill() {
        if (pillAlexaBtn == null) return;
        // v2.52 (Scott): installs/uninstalls are rare events — checking
        // on every 5 s policy tick was wasteful. Once a minute is
        // plenty; the first call (lastAlexaCheckMs = 0) runs at once.
        long nowMs = System.currentTimeMillis();
        if (nowMs - lastAlexaCheckMs < 60000) return;
        lastAlexaCheckMs = nowMs;
        boolean present = packagePresent("com.amazon.alexa.multimodal.falcon")
                || packagePresent("com.millennium");
        pillAlexaBtn.setVisibility(present ? View.VISIBLE : View.GONE);
    }

    // Falcon has no launcher UI by design (voice-first; its apps-screen
    // icons are dead ends, diagnosed Dec 6). Its one real screen is
    // Alexa Settings, verified launchable that night; the fallback is
    // millennium's launcher activity.
    private void launchAlexa() {
        lastTouchMs = System.currentTimeMillis();
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName("com.amazon.alexa.multimodal.falcon",
                    "com.amazon.alexa.settings.ui.LaunchSettingsActivity"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            return;
        } catch (Exception e) { /* fall through */ }
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.millennium");
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        } catch (Exception e) { /* nothing launchable; voice still works */ }
    }

    // Elegant pill transitions (v2.54, Scott): fade + a small
    // 10px settle, decelerating — the ambient-face way to leave,
    // instead of a one-frame GONE. Fade-out ends INVISIBLE, not
    // GONE, on purpose: the row keeps its layout slot, so the
    // 7-day panel and everything above it don't jump down into
    // the freed space at the end of the fade. Fade-in is a touch
    // quicker (350 ms) so a tap feels responsive; fade-out is
    // 600 ms so leaving feels unhurried. A tap mid-fade cancels
    // and fades back in from wherever the alpha had reached.
    private void fadeOutControls() {
        if (controlsRow == null) return;
        controlsRow.animate().cancel();
        controlsRow.animate()
            .alpha(0f)
            .translationY(10f)
            .setDuration(600)
            .setInterpolator(new DecelerateInterpolator())
            .withEndAction(new Runnable() {
                @Override public void run() {
                    if (!controlsShown && controlsRow != null) {
                        controlsRow.setVisibility(View.INVISIBLE);
                    }
                }
            });
    }

    private void fadeInControls() {
        if (controlsRow == null) return;
        controlsRow.animate().cancel();
        float fromAlpha = controlsRow.getAlpha();
        controlsRow.setVisibility(View.VISIBLE);
        controlsRow.setAlpha(fromAlpha);
        controlsRow.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(350)
            .setInterpolator(new DecelerateInterpolator());
    }

    private void applyPolicy() {
        refreshAlexaPill();
        Calendar cal = Calendar.getInstance();
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        boolean night = nightEnabled && inWindow(nowMin, nightStartMin, nightEndMin);
        if (night != nightFaceOn) {
            nightFaceOn = night;
            refreshOptVisibility();
            // The no-data line and the night banner states
            // restyle with the face (review fix).
            updateOfflineUi();
            if (night && page == 1) goPage(0);
            if (night && leftPage == 1) goLeftPage(0);
            refreshPageChrome();
            int vis = night ? View.GONE : View.VISIBLE;
            // The no-data face (v2.86) keeps the panels hidden
            // day and night until the first render.
            if (noDataFace) vis = View.GONE;
            rightCol.setVisibility(vis);
            bottomBlockView.setVisibility(vis);
            setLeftFrame(!night);
            // Night-face styling (v2.11, Scott): softer gray text, a
            // darker photo, and the clock block centered in the freed
            // screen. Day restores every value, so nothing leaks.
            if (night) {
                // Reference-photo night face (v2.23, Scott): the clock
                // goes to the TOP of the screen, much bigger, in
                // translucent warm cream so the photo ghosts through
                // the digits — the reference's whole effect. Flat, no
                // shadow. (270sp + a 1.22 stretch gets the reference's
                // width without the height: at 320sp the clock line
                // pushed the condition/detail lines off the bottom —
                // caught on the first v2.23 screenshot.)
                // This supersedes the v2.21 pure-black text
                // (Scott sent the reference again asking for more of
                // it). The weather lines shrink and drop below a wide
                // gap, so the photo owns the middle of the screen.
                clockView.setTextColor(NIGHT_REF_CLOCK);
                clockView.setTextSize(270);
                // Natural proportions (Dec 7, Scott: the 1.22 stretch
                // read as "stretched too far horizontally" on the
                // real screen). 270sp thin is wide enough on its own.
                clockView.setTextScaleX(1.0f);
                clockView.setShadowLayer(0, 0, 0, 0);
                tempView.setTextColor(NIGHT_REF_TEMP);
                tempView.setTextSize(64);
                tempView.setShadowLayer(0, 0, 0, 0);
                condView.setTextColor(NIGHT_REF_TEXT);
                condView.setTextSize(28);
                condView.setShadowLayer(0, 0, 0, 0);
                dateView.setTextColor(NIGHT_REF_TEXT);
                dateView.setTextSize(28);
                dateView.setShadowLayer(0, 0, 0, 0);
                detailView.setTextColor(NIGHT_REF_TEXT);
                detailView.setTextSize(18);
                detailView.setShadowLayer(0, 0, 0, 0);
                // Photo carries more of the screen than the old 0.5
                // dim; the 0.12 brightness cap still keeps the room
                // dark.
                bgView.setAlpha(0.7f);
                // Footer text goes away entirely at night (v2.13,
                // Scott): status, photo credit, and the Muse credit
                // hide; the pills stay but tone down with the palette.
                statusView.setVisibility(View.GONE);
                creditView.setVisibility(View.GONE);
                madeWithView.setVisibility(View.GONE);
                pillPhotoBtn.setTextColor(NIGHT_REF_TEXT);
                pillSettingsBtn.setTextColor(NIGHT_REF_TEXT);
                if (pillAlexaBtn != null) pillAlexaBtn.setTextColor(NIGHT_REF_TEXT);
                // No photo cycling at night (v2.15, Scott): the New
                // Photo pill hides; Settings stays.
                pillPhotoBtn.setVisibility(View.GONE);
                // Wide breathing room between the clock/date block at
                // the top and the weather lines below (v2.23; was the
                // v2.14 34px date→temp gap). The day gap is 6px.
                ViewGroup.LayoutParams sp = dateTempSpacer.getLayoutParams();
                sp.height = 50;
                dateTempSpacer.setLayoutParams(sp);
                leftCol.setGravity(Gravity.TOP);
                // The column's children are full-width (LinearLayout
                // default), so centering also needs each view's own
                // text gravity set — layout gravity alone can't move
                // a match-parent child (v2.12 fix).
                for (TextView v : new TextView[]{clockView, dateView,
                        tempView, condView, detailView}) {
                    v.setGravity(Gravity.CENTER);
                }
            } else {
                clockView.setTextColor(CLOCK_DAY);
                tempView.setTextColor(CLOCK_DAY);
                condView.setTextColor(CLOCK_DAY);
                dateView.setTextColor(CLOCK_DAY);
                detailView.setTextColor(DIM);
                // Restore the day sizes / shadow / scale the night
                // face overrides (v2.23).
                clockView.setTextSize(146);
                clockView.setTextScaleX(1.0f);
                tempView.setTextSize(94);
                condView.setTextSize(35);
                dateView.setTextSize(36);
                detailView.setTextSize(20);
                for (TextView v : new TextView[]{clockView, dateView,
                        tempView, condView, detailView}) {
                    v.setShadowLayer(6, 0, 2, Color.argb(200, 0, 0, 0));
                }
                bgView.setAlpha(1.0f);
                statusView.setVisibility(View.VISIBLE);
                creditView.setVisibility(View.VISIBLE);
                madeWithView.setVisibility(View.VISIBLE);
                pillPhotoBtn.setTextColor(FG);
                pillSettingsBtn.setTextColor(FG);
                if (pillAlexaBtn != null) pillAlexaBtn.setTextColor(FG);
                pillPhotoBtn.setVisibility(View.VISIBLE);
                ViewGroup.LayoutParams sp2 = dateTempSpacer.getLayoutParams();
                sp2.height = 6;
                dateTempSpacer.setLayoutParams(sp2);
                leftCol.setGravity(Gravity.NO_GRAVITY);
                for (TextView v : new TextView[]{clockView, dateView,
                        tempView, condView, detailView}) {
                    v.setGravity(Gravity.TOP | Gravity.START);
                }
            }
            // Face flipped: a tone-worthy alert takes over the
            // fresh night face; daybreak retires the takeover
            // (the banner carries the alert by day). v2.85.
            if (night) maybeShowTakeover(); else hideTakeover();
        }
        // Night pixel-shift (v2.24): step the whole face through a
        // 9-position ±8px cycle, one step per 10 minutes, while the
        // night face is up; day resets to dead center. Runs on every
        // policy tick, independent of the face-transition block above.
        if (night) {
            int idx = (nowMin / 10) % NIGHT_SHIFTS.length;
            if (idx != lastShiftIdx) {
                lastShiftIdx = idx;
                mainRoot.setTranslationX(2 + NIGHT_SHIFTS[idx][0]);
                mainRoot.setTranslationY(NIGHT_SHIFTS[idx][1]);
            }
        } else if (lastShiftIdx != -1) {
            lastShiftIdx = -1;
            // +2 X is Scott's canvas centering (v2.49): the whole
            // layout rides 2px right, day and night.
            mainRoot.setTranslationX(2);
            mainRoot.setTranslationY(0);
        }
        // Ambient idle chrome (v2.25, guide §3): by day, after 60 s
        // without a touch the control pills leave the face; any tap
        // brings them back (dispatchTouchEvent). At night the lone
        // Settings pill stays, per Scott's v2.15 call.
        boolean settingsOpen = settingsPanel != null
            && settingsPanel.getVisibility() == View.VISIBLE;
        boolean wantControls = night || settingsOpen
            || System.currentTimeMillis() - lastTouchMs < 60000;
        if (wantControls != controlsShown && controlsRow != null) {
            controlsShown = wantControls;
            // v2.54 (Scott): the pills used to vanish in one frame
            // (setVisibility GONE on a policy tick) — a hard click
            // out of the face. They now fade: see fadeOutControls.
            if (wantControls) fadeInControls(); else fadeOutControls();
        }
        float target;
        if (takeoverPanel != null
                && takeoverPanel.getVisibility() == View.VISIBLE) {
            // The night takeover must be visible across a dark
            // room: it overrides the night brightness cap while
            // it is up (v2.85).
            target = 0.85f;
        } else if (night) {
            target = 0.12f;
        } else if (displayDimMin > 0
                && System.currentTimeMillis() - lastTouchMs > displayDimMin * 60000L) {
            target = 0.08f;
        } else {
            target = -1f; // system default (full)
        }
        if (Float.compare(target, lastBrightness) != 0) {
            lastBrightness = target;
            WindowManager.LayoutParams attrs = getWindow().getAttributes();
            attrs.screenBrightness = target;
            getWindow().setAttributes(attrs);
        }
    }

    // ================= New Photo =================

    private void nextPhoto() {
        cyclePhoto(1);
    }

    private void prevPhoto() {
        cyclePhoto(-1);
    }

    private void cyclePhoto(int delta) {
        int idx = -1;
        for (int i = 0; i < ALL_BGS.length; i++) {
            if (ALL_BGS[i].equals(currentBg)) { idx = i; break; }
        }
        String next = ALL_BGS[(idx + delta + ALL_BGS.length) % ALL_BGS.length];
        // Hold the manual choice until the weather-matched photo changes.
        overrideForKey = (lastMatchedBg != null) ? lastMatchedBg : currentBg;
        showBackground(next);
    }

    private void showBackground(String bg) {
        try (InputStream in = getAssets().open("bg_" + bg + ".jpg")) {
            Bitmap bmp = BitmapFactory.decodeStream(in);
            if (bmp != null) {
                bgView.setImageBitmap(bmp);
                currentBg = bg;
                footerCredit = creditFor(bg); updateFooter();
            }
        } catch (Exception ignored) {
            // Keep the plain dark background if a photo fails to load.
        }
    }

    /** One consolidated footer line (v2.38, panel feedback step 4):
     *  status, photo credit and the Muse credit share a single
     *  low-opacity line instead of three competing microcopy rows.
     *  Attribution is preserved, just quieter. */
    private void updateFooter() {
        StringBuilder sb = new StringBuilder(footerStatus);
        if (!footerCredit.isEmpty()) {
            if (sb.length() > 0) sb.append("  ·  ");
            sb.append(footerCredit);
        }
        if (sb.length() > 0) sb.append("  ·  ");
        sb.append("Made with Muse");
        statusView.setText(sb.toString());
    }

    private static final int FOOTER_FRESH = Color.argb(165, 190, 198, 205);
    private static final int FOOTER_AMBER = 0xFFFFB84D;
    private static final int FOOTER_RED = 0xFFFF6B5E;

    /** Staleness cue (v2.85, Scott): the footer status is a
     *  function of the last successful forecast fetch, not of
     *  the last render. Fresh (<30 min): "Updated h:mm a".
     *  30 min–2 h: "Updated N min ago" in amber. Past 2 h: red
     *  and marked STALE. Last-good data stays on screen either
     *  way — it is now visibly aged instead of silently old.
     *  Recomputed on every clock tick so the cue ages in place. */
    private void refreshStaleFooter() {
        if (statusView == null) return;
        if (displayError) {
            // A render failure is a real signal; the 15 s tick
            // must not age it away within seconds (item 10).
            // It clears on the next successful render.
            footerStatus = "Display error — will retry";
            statusView.setTextColor(FOOTER_RED);
            updateFooter();
            return;
        }
        if (lastForecastOkMs <= 0) {
            footerStatus = locationSet ? "Waiting for first update…" : "";
            statusView.setTextColor(FOOTER_FRESH);
        } else {
            // Age by the OLDER of the forecast and alert
            // timestamps: if either feed dies, the footer says
            // so instead of hiding behind the healthy one
            // (adversarial-review fix).
            long basis = lastForecastOkMs;
            if (lastAlertsOkMs > 0 && lastAlertsOkMs < basis) basis = lastAlertsOkMs;
            long ageMin = Math.max(0,
                (System.currentTimeMillis() - basis) / 60000);
            String base = placeLabel + " · " + lastSourceLabel + " · ";
            if (ageMin < 30) {
                footerStatus = base + "Updated " + new SimpleDateFormat(
                    "h:mm a", Locale.US).format(new Date(basis));
                statusView.setTextColor(FOOTER_FRESH);
            } else if (ageMin < 120) {
                footerStatus = base + "Updated " + ageMin + " min ago";
                statusView.setTextColor(FOOTER_AMBER);
            } else {
                footerStatus = base + "Updated " + ageMin + " min ago · STALE";
                statusView.setTextColor(FOOTER_RED);
            }
        }
        updateFooter();
    }

    private void applyBackground(String bg) {
        if (bg.equals(currentBg)) return;
        showBackground(bg);
    }

    // ================= Connectivity & offline UI (v2.86) =================

    /** Connectivity layer (item 2): a default-network
     *  callback keeps netState current; every transition is
     *  logged. NO_WIFI vs NO_INTERNET follows OFFLINE-STATES
     *  Section 3: no active network at all reads as NO_WIFI
     *  (the Portal is Wi-Fi-only); an active network the
     *  system cannot validate as internet reads NO_INTERNET.
     *  The app's own all-sources-failed evidence is carried
     *  separately by forecastDown/alertsDown. */
    private void initConnectivity() {
        try {
            connMgr = (ConnectivityManager)
                getSystemService(Context.CONNECTIVITY_SERVICE);
            netState = computeNetState();
            lastNetChangeMs = System.currentTimeMillis();
            lastCapsChangeMs = lastNetChangeMs;
            Log.i("PortalWeather", "netState init=" + netStateName(netState));
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(Network n) {
                    lastCapsChangeMs = System.currentTimeMillis();
                    onNetTransition("available");
                }
                @Override public void onLost(Network n) {
                    lastCapsChangeMs = System.currentTimeMillis();
                    onNetTransition("lost");
                }
                @Override public void onCapabilitiesChanged(
                        Network n, NetworkCapabilities caps) {
                    lastCapsChangeMs = System.currentTimeMillis();
                    // Judge from the capabilities DELIVERED
                    // with the callback (review fix): the
                    // synchronous query can lag the event on
                    // API 28.
                    handleNetState(stateFromCaps(caps),
                        "capabilities");
                }
            };
            connMgr.registerDefaultNetworkCallback(netCallback);
        } catch (Exception e) {
            Log.w("PortalWeather", "connectivity init failed: "
                + e.getClass().getSimpleName());
        }
    }

    private int computeNetState() {
        if (connMgr == null) return NET_UNKNOWN;
        try {
            Network n = connMgr.getActiveNetwork();
            if (n == null) return NET_NO_WIFI;
            NetworkCapabilities caps = connMgr.getNetworkCapabilities(n);
            if (caps == null) return NET_NO_WIFI;
            return stateFromCaps(caps);
        } catch (Exception e) {
            return NET_UNKNOWN;
        }
    }

    /** Map capabilities to a NetState. VALIDATED is strong
     *  evidence, not sole proof (OFFLINE-STATES Section 3b,
     *  enforced after the adversarial review): on a
     *  Google-services-free device the system's validation
     *  can lag or never complete, so recent fetch success
     *  overrides an unvalidated reading — without that
     *  override the banner could pin "internet unreachable"
     *  forever over live, updating weather. The override is
     *  bounded (see the body) so it cannot mask a real WAN
     *  drop. */
    private int stateFromCaps(NetworkCapabilities caps) {
        if (caps == null) return NET_NO_WIFI;
        if (!caps.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
            // Evidence override, bounded two ways (final-
            // review fix): a fetch that succeeded AFTER the
            // system's latest capabilities report disproves
            // that report; and a success within the last two
            // minutes is still evidence. A WAN drop fires a
            // fresh capabilities report and then fetches
            // start failing, so both bounds expire and the
            // NO_INTERNET reading lands — the earlier
            // transition-anchored version let one stale
            // success mask a drop forever.
            long lastOk = lastFetchSuccessMs();
            if (lastOk > lastCapsChangeMs
                    || (lastOk > 0
                        && System.currentTimeMillis() - lastOk
                            < 120 * 1000L)) {
                return NET_ONLINE;
            }
            return NET_NO_INTERNET;
        }
        return NET_ONLINE;
    }

    private long lastFetchSuccessMs() {
        return Math.max(lastForecastOkMs, lastAlertsOkMs);
    }

    private static String netStateName(int s) {
        switch (s) {
            case NET_ONLINE: return "ONLINE";
            case NET_NO_WIFI: return "NO_WIFI";
            case NET_NO_INTERNET: return "NO_INTERNET";
            default: return "UNKNOWN";
        }
    }

    private void onNetTransition(String why) {
        handleNetState(computeNetState(), why);
    }

    // Synchronized (review fix): invoked from the
    // connectivity callback thread AND the UI thread
    // (fetch-success) — unsynchronized, two transitions
    // could interleave and a stale ONLINE could overwrite
    // a real NO_WIFI.
    private synchronized void handleNetState(int ns, String why) {
        if (ns == netState) {
            ui.post(this::updateOfflineUi);
            return;
        }
        Log.i("PortalWeather", "netState " + netStateName(netState)
            + " -> " + netStateName(ns) + " (" + why + ")");
        boolean wasOffline = netState == NET_NO_WIFI
            || netState == NET_NO_INTERNET;
        netState = ns;
        lastNetChangeMs = System.currentTimeMillis();
        ui.post(this::updateOfflineUi);
        // A fetch-success transition does not fire the
        // recovery refetch (final-review fix): the success
        // IS the recovery evidence and just refreshed its
        // stream — refetching everything from it churned a
        // full cycle per success. Capabilities-driven
        // recoveries still refetch immediately.
        if (ns == NET_ONLINE && wasOffline
                && !"fetch-success".equals(why)) {
            // Recovery (item 8): refetch everything at once
            // instead of waiting out the normal cadence —
            // recovery is visible within seconds of the Wi-Fi
            // returning. A pending county retry rides along.
            Log.i("PortalWeather",
                "connectivity recovered — immediate refetch");
            ui.post(() -> {
                fetchWeather();
                fetchAlerts();
                if (radarView != null && page == 1) radarView.refreshNow();
                if (countyLookupFailed) retryCountyLookup();
            });
        }
    }

    /** Enter the no-data face (item 1): clock and date stay
     *  (they are local and always correct); the weather
     *  block, panels, strips and tiles hide — a row of "—"
     *  tiles reads as data, an absent strip reads as
     *  "nothing yet." No glyph stands in for weather that
     *  does not exist. */
    private void enterNoDataFace() {
        // Come home first (adversarial-review fix): if the
        // Conditions board or the radar page is showing when
        // this face is entered (ZIP change from Settings),
        // those panels belong to the old data — the board
        // would otherwise sit over the hidden clock column
        // and the radar over the no-data line, with the
        // two-finger swipe (the way back) disabled by the
        // no-data gate.
        if (leftPage != 0) goLeftPage(0);
        if (page != 0) goPage(0);
        noDataFace = true;
        tempView.setVisibility(View.GONE);
        condView.setVisibility(View.GONE);
        detailView.setVisibility(View.GONE);
        if (rightCol != null) rightCol.setVisibility(View.GONE);
        if (bottomBlockView != null) bottomBlockView.setVisibility(View.GONE);
        if (bandRow != null) bandRow.setVisibility(View.GONE);
        if (noDataView != null) noDataView.setVisibility(View.VISIBLE);
        Log.i("PortalWeather",
            "no-data face shown (no successful render yet)");
    }

    private void exitNoDataFace() {
        if (!noDataFace) return;
        noDataFace = false;
        tempView.setVisibility(View.VISIBLE);
        condView.setVisibility(View.VISIBLE);
        detailView.setVisibility(View.VISIBLE);
        if (noDataView != null) noDataView.setVisibility(View.GONE);
        int vis = nightFaceOn ? View.GONE : View.VISIBLE;
        if (rightCol != null && page == 0) rightCol.setVisibility(vis);
        if (bottomBlockView != null) bottomBlockView.setVisibility(vis);
        refreshOptVisibility();
        Log.i("PortalWeather", "no-data face retired — first data rendered");
    }

    /** The one owner of the offline surfaces (items 1+3):
     *  the no-data line when nothing has ever rendered, the
     *  status banner over a warm face. The footer keeps its
     *  separate job — data age — and is not duplicated here. */
    private void updateOfflineUi() {
        if (noDataFace) {
            if (netBanner != null) netBanner.setVisibility(View.GONE);
            if (noDataView != null) {
                noDataView.setTextColor(
                    nightFaceOn ? NIGHT_REF_TEXT : CLOCK_DAY);
                noDataView.setGravity(
                    nightFaceOn ? Gravity.CENTER : Gravity.START);
                // Match the other faces' shadow discipline:
                // day text carries the drop shadow, night
                // text does not (adversarial-review fix —
                // applyPolicy restyles every other view on
                // the night transition but never this one).
                if (nightFaceOn) {
                    noDataView.setShadowLayer(0, 0, 0, 0);
                } else {
                    noDataView.setShadowLayer(6, 0, 2,
                        Color.argb(200, 0, 0, 0));
                }
                String line;
                if (!locationSet) {
                    line = "Set your ZIP in Settings to begin.";
                } else if (netState == NET_NO_WIFI) {
                    line = "No Wi-Fi connection — weather will appear "
                        + "when the connection returns.";
                } else if (netState == NET_NO_INTERNET) {
                    line = "Connected to Wi-Fi, but the internet is "
                        + "unreachable.";
                } else if (!firstCycleDone) {
                    line = "Loading…";
                } else {
                    line = "Weather service unreachable — retrying "
                        + "automatically.";
                }
                noDataView.setText(line);
            }
            return;
        }
        if (netBanner != null) {
            String msg = null;
            if (locationSet) {
                if (netState == NET_NO_WIFI) {
                    msg = "No Wi-Fi connection";
                } else if (netState == NET_NO_INTERNET) {
                    msg = "Wi-Fi connected — internet unreachable";
                } else if (forecastDown) {
                    msg = "Weather service unreachable — showing last reading";
                } else if (nightFaceOn && alertsDown) {
                    // At night the chip and footer that carry
                    // the alert-outage states are hidden with
                    // the bottom block (adversarial-review
                    // fix): without this line the night face
                    // read all-clear through an alert outage.
                    msg = "Alerts unreachable";
                    if (lastAlertsOkMs > 0) {
                        msg += " — last checked "
                            + new SimpleDateFormat("h:mm a",
                                Locale.US).format(
                                    new Date(lastAlertsOkMs));
                    }
                } else if (nightFaceOn && alertsPartial) {
                    msg = "Alert check partial — " + alertDownName
                        + " unreachable";
                }
            }
            if (msg == null) {
                netBanner.setVisibility(View.GONE);
            } else {
                netBanner.setText(msg);
                netBanner.setVisibility(View.VISIBLE);
            }
        }
    }

    /** Failure backoff (item 8): after the first consecutive
     *  failure a retry is pulled to 1 min, after the second
     *  to 5 min; beyond that the normal tick cadence owns
     *  the schedule. Any success cancels the pending retry. */
    private void scheduleWeatherRetry() {
        // No ui.post wrapper (review fix): every caller is
        // already on the UI thread (the fetch commit posts),
        // and the wrapper made the postDelayed invisible to
        // onPause/onDestroy's removeCallbacks.
        ui.removeCallbacks(weatherRetry);
        if (weatherFailCount == 1) {
            ui.postDelayed(weatherRetry, 60 * 1000L);
            Log.i("PortalWeather", "forecast retry in 60s (failCount=1)");
        } else if (weatherFailCount == 2) {
            ui.postDelayed(weatherRetry, 5 * 60 * 1000L);
            Log.i("PortalWeather", "forecast retry in 5m (failCount=2)");
        }
    }

    private void scheduleAlertRetry() {
        ui.removeCallbacks(alertRetry);
        if (alertFailCount == 1) {
            ui.postDelayed(alertRetry, 60 * 1000L);
            Log.i("PortalWeather", "alert retry in 60s (failCount=1)");
        } else if (alertFailCount == 2) {
            ui.postDelayed(alertRetry, 5 * 60 * 1000L);
            Log.i("PortalWeather", "alert retry in 5m (failCount=2)");
        }
    }

    // ================= Settings panel =================

    /** Simulated-glass surface (guide §6): #181E1D fill at the
     *  given alpha + a 1px specular border at 15% white (#26FFFFFF).
     *  API 28 has no backdrop blur; the fill does the work. */
    /** Hourly panel variant (v2.42, Scott's corner catch): the panel's
     *  top inset (~12px) is much smaller than its right inset (~34px),
     *  so a uniform 36px corner cut across the frame's 64px sweep and
     *  left a pinched crescent of photo. The top-right corner gets
     *  the frame arc; the other corners keep 36. v2.47: after the
     *  panel moved down 7 and right 14 (top inset now ~19, right
     *  ~20), 52 crowded the frame arc mid-corner — the "peeled" look
     *  Scott flagged. 44 = 64 − 20 restores an even gap at the new
     *  seat. (v2.46's clipChildren change made no pixel difference;
     *  it stays, harmless, but it was not the cause.) */
    private GradientDrawable glassBgTopRight(int alpha) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(alpha, 24, 30, 29));
        gd.setCornerRadii(new float[]{36, 36, 44, 44, 36, 36, 36, 36});
        gd.setStroke(1, Color.argb(38, 255, 255, 255));
        return gd;
    }

    // Mirror of glassBgTopRight (v2.61, Scott): the clock
    // column gets its own matching glass box, radii flipped
    // horizontally so the outer top corner carries the 44.
    private GradientDrawable glassBgTopLeft(int alpha) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(alpha, 24, 30, 29));
        gd.setCornerRadii(new float[]{44, 44, 36, 36, 36, 36, 36, 36});
        gd.setStroke(1, Color.argb(38, 255, 255, 255));
        return gd;
    }

    // Frame/unframe the clock column. Framed (day): glass box
    // mirroring NEXT HOURS — equal weight, mirrored margins
    // and translation, mirrored padding. Unframed (night):
    // exactly the pre-v2.61 night face, text on the photo.
    private void setLeftFrame(boolean framed) {
        if (leftCol == null) return;
        LinearLayout.LayoutParams lp =
            (LinearLayout.LayoutParams) leftCol.getLayoutParams();
        if (framed) {
            lp.setMargins(0, 7, 16, 0);
            leftCol.setTranslationX(-4);
            leftCol.setPadding(20, 5, 24, 5);
            leftCol.setBackground(glassBgTopLeft(150));
        } else {
            lp.setMargins(0, 0, 0, 0);
            leftCol.setTranslationX(0);
            leftCol.setPadding(0, 0, 0, 0);
            leftCol.setBackground(null);
        }
        leftCol.setLayoutParams(lp);
    }

    private GradientDrawable glassBg(int alpha) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(alpha, 24, 30, 29));
        // 36px (v2.35, panel feedback step 1): Instinct's concentric
        // math — outer 64 minus the ~28px panel inset. (28px in v2.34
        // was Scott's pick from the mockup; this is her refinement.)
        gd.setCornerRadius(36);
        gd.setStroke(1, Color.argb(38, 255, 255, 255));
        return gd;
    }

    /** Tactile press feedback (guide §7): a 0.94 scale-down over
     *  120 ms on press, restored on release. No chime — this is an
     *  ambient face in a quiet room. */
    private void pressFeedback(View v) {
        v.setOnTouchListener((view, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.94f).scaleY(0.94f)
                    .setDuration(120).start();
            } else if (ev.getAction() == MotionEvent.ACTION_UP
                    || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f)
                    .setDuration(120).start();
            }
            return false;
        });
    }

    private TextView pillButton(String label) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(15);
        t.setTextColor(FG);
        // v2.79 (Scott): pill height cut in about half —
        // slimmer padding, no tall minimum.
        t.setPadding(24, 6, 24, 6);
        t.setMinHeight(28);
        // One width for every pill (v2.39, panel feedback step 5):
        // the three controls read as a matched set, not three
        // unrelated buttons that happen to share a row.
        t.setMinWidth(196);
        t.setGravity(Gravity.CENTER);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(110, 8, 10, 18));
        gd.setCornerRadius(15);
        gd.setStroke(1, Color.argb(38, 255, 255, 255));
        pressFeedback(t);
        t.setBackground(gd);
        return t;
    }

    private Button settingsButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(17);
        b.setTextColor(FG);
        b.setMinHeight(56);
        pressFeedback(b);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(38, 255, 255, 255));
        // Pill controls (v2.87, house style sheet): full-round
        // ends at the 56px control height, not the old 10px card
        // radius.
        gd.setCornerRadius(28);
        gd.setStroke(1, Color.argb(38, 255, 255, 255));
        b.setBackground(gd);
        return b;
    }

    private void styleSelected(TextView v, boolean selected) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(selected ? Color.argb(120, 56, 130, 190) : Color.argb(38, 255, 255, 255));
        gd.setCornerRadius(28);
        gd.setStroke(1, Color.argb(38, 255, 255, 255));
        v.setBackground(gd);
        v.setTextColor(selected ? Color.WHITE : FG);
    }

    /** A Settings section as a glass card (v2.87, house style
     *  sheet): white-at-13% simulated glass with the 1px specular
     *  hairline and 22px corners on the #101216 sheet ground, the
     *  section title inside the card. */
    private LinearLayout settingsCard(String title) {
        return settingsCard(title, null, null);
    }

    /** A Settings card whose title row carries a circled "?"
     *  (v2.90, tap-for-definition): the definition lives behind
     *  the tap instead of in permanent text, so the one-screen
     *  Settings stays uncluttered and the words are one tap away
     *  for whoever wants them. */
    private LinearLayout settingsCard(String title, String defTitle,
                                      String defText) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(16, 10, 16, 12);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(33, 255, 255, 255));
        gd.setCornerRadius(22);
        gd.setStroke(1, Color.argb(38, 255, 255, 255));
        card.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, 10);
        card.setLayoutParams(lp);
        if (title != null) {
            if (defText == null) {
                card.addView(sectionTitle(title));
            } else {
                LinearLayout head = new LinearLayout(this);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);
                TextView t = sectionTitle(title);
                t.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f));
                head.addView(t);
                head.addView(defButton(defTitle, defText));
                card.addView(head);
            }
        }
        return card;
    }

    private TextView sectionTitle(String s) {
        TextView t = text(s, 22, ACCENT, TF_MED);
        t.setLetterSpacing(0.02f);
        t.setShadowLayer(0, 0, 0, 0);
        return t;
    }

    /** The circled "?" (v2.90): a 40dp glass circle riding in a
     *  64dp touch target — the Portal guidance minimum — via an
     *  inset drawable, so the glyph stays small beside the title
     *  while the hit area stays generous. Tapping it opens the
     *  shared definition overlay with this feature's text. */
    private View defButton(final String defTitle, final String defText) {
        TextView q = new TextView(this);
        q.setText("?");
        q.setTextSize(20);
        q.setTextColor(FG);
        q.setTypeface(TF_MED);
        q.setGravity(Gravity.CENTER);
        q.setContentDescription("About " + defTitle);
        float density = getResources().getDisplayMetrics().density;
        int target = Math.round(64 * density);
        int inset = Math.round((64 - 40) / 2 * density);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.argb(38, 255, 255, 255));
        circle.setStroke(1, Color.argb(38, 255, 255, 255));
        q.setBackground(new InsetDrawable(circle, inset));
        q.setLayoutParams(new LinearLayout.LayoutParams(target, target));
        pressFeedback(q);
        q.setOnClickListener(v -> showDefinition(defTitle, defText));
        return q;
    }

    /** The definition overlay (v2.90): a dim scrim over the
     *  Settings sheet with one centered glass card — title,
     *  definition, Close. Tapping the scrim or Close dismisses
     *  it; tapping the card itself does not fall through. No new
     *  screen, no navigation — Settings stays exactly where it
     *  was underneath. */
    private View buildDefOverlay() {
        FrameLayout scrim = new FrameLayout(this);
        scrim.setBackgroundColor(Color.argb(160, 0, 0, 0));
        scrim.setOnClickListener(v -> hideDefinition());
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(24, 18, 24, 18);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.argb(235, 26, 29, 35));
        gd.setCornerRadius(22);
        gd.setStroke(1, Color.argb(60, 255, 255, 255));
        card.setBackground(gd);
        float density = getResources().getDisplayMetrics().density;
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
            Math.round(560 * density),
            FrameLayout.LayoutParams.WRAP_CONTENT);
        cLp.gravity = Gravity.CENTER;
        card.setLayoutParams(cLp);
        card.setOnClickListener(v -> { });
        defTitleView = text("", 22, ACCENT, TF_MED);
        defTitleView.setLetterSpacing(0.02f);
        defTitleView.setShadowLayer(0, 0, 0, 0);
        card.addView(defTitleView);
        card.addView(spacer(8));
        defTextView = text("", 18, FG, Typeface.NORMAL);
        defTextView.setShadowLayer(0, 0, 0, 0);
        card.addView(defTextView);
        card.addView(spacer(14));
        Button close = settingsButton("Close");
        close.setOnClickListener(v -> hideDefinition());
        card.addView(close);
        scrim.addView(card);
        return scrim;
    }

    private void showDefinition(String title, String body) {
        if (defOverlay == null) return;
        defTitleView.setText(title);
        defTextView.setText(body);
        defOverlay.setVisibility(View.VISIBLE);
        defOverlay.bringToFront();
    }

    private void hideDefinition() {
        if (defOverlay != null) defOverlay.setVisibility(View.GONE);
    }

    // ================= Severe weather alerts (v2.56) =================

    private void fetchAlerts() {
        if (!locationSet) {
            Log.i("PortalWeather", "alert fetch skipped — no location set");
            return;
        }
        final int gen = ++alertGen;
        new Thread(() -> {
            // The two alert sources fail independently
            // (adversarial-review fix): an NWS outage must
            // never blind the IPAWS feed, or vice versa — the
            // redundancy is the point of having two.
            JSONArray nwsFeatures = null;
            boolean nwsOk = false;
            try {
                String u = String.format(Locale.US,
                    "https://api.weather.gov/alerts/active?point=%.4f,%.4f",
                    locLat, locLon);
                JSONObject root = new JSONObject(httpGet(u));
                nwsFeatures = root.optJSONArray("features");
                // An empty features array is a valid "no
                // alerts" answer; a MISSING one is a malformed
                // response — BAD_DATA, not a successful empty
                // poll that would wipe the cached list and
                // advance freshness (Copilot review fix).
                if (nwsFeatures == null) {
                    throw new BadDataException(
                        "nws alerts: response missing features array");
                }
                nwsOk = true;
                recordFetch("nwsalert", FETCH_OK, null);
            } catch (Exception e) {
                // Log the exception type only: the message of
                // an HTTP error can contain the request URL,
                // coordinates included (review fix).
                Log.w("PortalWeather", "nws alert fetch failed: "
                    + e.getClass().getSimpleName());
                recordFetch("nwsalert", classifyError(e), e);
            }
            JSONArray ipawsFeatures = fetchIpawsFeatures();
            boolean ipawsOk = ipawsFeatures != null;
            final boolean fNwsOk = nwsOk, fIpawsOk = ipawsOk;
            final JSONArray fNws = nwsFeatures, fIpaws = ipawsFeatures;
            // All state commits happen in ONE UI-thread
            // runnable behind the generation re-check
            // (Copilot review fix): generation bumps all
            // originate on the UI thread, so a superseded
            // fetch's caches, timestamps and retry state can
            // never land after a newer generation has taken
            // over — the check and the commits are serialized.
            ui.post(() -> {
                if (gen != alertGen) {
                    Log.i("PortalWeather",
                        "alert result superseded gen=" + gen);
                    return;
                }
                // Alert partial-failure honesty (v2.86, item 5):
                // each source's last successful list is kept
                // separately and merged, so a source that is
                // down neither clears its own alerts on the
                // strength of the survivor nor lets the
                // freshness timestamp advance — the footer and
                // the chip say PARTIAL instead of reading
                // "all clear."
                if (fNwsOk) lastNwsFeatures = fNws;
                if (fIpawsOk) lastIpawsFeatures = fIpaws;
                boolean complete = fNwsOk && fIpawsOk;
                if (complete) {
                    lastAlertsOkMs = System.currentTimeMillis();
                    saveFetchPrefs();
                    alertsPartial = false;
                    alertsDown = false;
                    alertFailCount = 0;
                    ui.removeCallbacks(alertRetry);
                    // A success is also connectivity evidence:
                    // if the system never validated this
                    // network, let the fetch outcome override
                    // the NO_INTERNET reading (review fix).
                    if (netState == NET_NO_INTERNET) {
                        onNetTransition("fetch-success");
                    }
                } else if (fNwsOk || fIpawsOk) {
                    alertsPartial = true;
                    alertsDown = false;
                    alertDownName = fNwsOk ? "IPAWS" : "NWS";
                    alertFailCount++;
                    scheduleAlertRetry();
                    Log.w("PortalWeather", "alert poll partial — "
                        + alertDownName + " down; its alerts held from "
                        + "its last success, freshness not advanced");
                } else {
                    // Both sources down: keep whatever banner
                    // state we have; a failed poll must never
                    // clear a live alert or invent one. The
                    // alerts timestamp stays put, so the
                    // footer ages honestly, and the chip reads
                    // UNREACHABLE.
                    alertsDown = true;
                    alertsPartial = false;
                    alertFailCount++;
                    scheduleAlertRetry();
                    Log.w("PortalWeather",
                        "alert fetch failed: both sources");
                    if (lastNwsFeatures == null
                            && lastIpawsFeatures == null) {
                        // Neither source has ever answered:
                        // nothing to reprocess — only the chip
                        // state changes.
                        refreshAlertChip();
                        onNetTransition("fetch-failure");
                        return;
                    }
                    onNetTransition("fetch-failure");
                }
                processAlerts(mergeAlertFeatures(
                    lastNwsFeatures, lastIpawsFeatures),
                    fNwsOk, fIpawsOk);
                // Footer/banner freshness reflects the new
                // alert timestamp now, not at the next 15 s
                // tick (review fix).
                refreshStaleFooter();
                updateOfflineUi();
            });
        }).start();
    }

    /** FEMA IPAWS EAS feed (v2.81, Scott): the public,
     *  no-authentication CAP stream of everything FEMA makes
     *  available for EAS delivery — the non-weather slice
     *  (civil emergencies, AMBER, evacuations) that
     *  api.weather.gov never carries. The fixed 2019
     *  timestamp is deliberate: the server returns the
     *  currently active window regardless of the date asked.
     *  Alerts are filtered to this county (SAME geocode,
     *  statewide, or national), converted to the NWS feature
     *  shape, and merged by fetchAlerts. Failures return an
     *  empty array — an IPAWS outage must never disturb the
     *  NWS path. Polled on the same 5-minute cycle as NWS,
     *  inside FEMA's 2-minute-minimum guidance. */
    private JSONArray fetchIpawsFeatures() {
        JSONArray out = new JSONArray();
        int total = 0;
        try {
            String xml = httpGet("https://apps.fema.gov/IPAWSOPEN_EAS_SERVICE/rest/eas/recent/2019-12-31T11:59:59Z");
            javax.xml.parsers.DocumentBuilderFactory dbf =
                javax.xml.parsers.DocumentBuilderFactory.newInstance();
            try { dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); }
            catch (Exception ignore) { }
            dbf.setExpandEntityReferences(false);
            org.w3c.dom.Document doc = dbf.newDocumentBuilder().parse(
                new java.io.ByteArrayInputStream(xml.getBytes("UTF-8")));
            org.w3c.dom.NodeList alerts = doc.getElementsByTagName("alert");
            total = alerts.getLength();
            // Snapshot the county once (review fix): the
            // field is volatile and written from the UI
            // thread — reading it twice could pair a length
            // check on one value with a substring of another.
            final String cs = countySame;
            String county5 = cs.length() == 6 ? cs.substring(1) : "";
            String stateAll = cs.length() == 6 ? cs.substring(0, 3) + "000" : "";
            long now = System.currentTimeMillis();
            for (int i = 0; i < alerts.getLength(); i++) {
                org.w3c.dom.Element alert = (org.w3c.dom.Element) alerts.item(i);
                if (!"Actual".equals(childText(alert, "status"))) continue;
                String msgType = childText(alert, "msgType");
                if (!("Alert".equals(msgType) || "Update".equals(msgType))) continue;
                String scope = childText(alert, "scope");
                if ("Private".equals(scope) || "Restricted".equals(scope)) continue;
                org.w3c.dom.Element info = firstChildEl(alert, "info");
                if (info == null) continue;
                // County match across every area's geocodes.
                boolean matched = false;
                String areaDesc = "";
                for (org.w3c.dom.Element area : childEls(info, "area")) {
                    if (areaDesc.isEmpty()) areaDesc = childText(area, "areaDesc");
                    for (org.w3c.dom.Element geo : childEls(area, "geocode")) {
                        String vn = childText(geo, "valueName");
                        String v = childText(geo, "value");
                        if (!("SAME".equals(vn) || "FIPS6".equals(vn))) continue;
                        if (v.equals("000000") || v.equals(stateAll)
                            || (v.length() == 6 && v.substring(1).equals(county5))) {
                            matched = true;
                        }
                    }
                }
                if (!matched) continue;
                String expires = childText(info, "expires");
                if (!expires.isEmpty()) {
                    try {
                        long exp = java.time.OffsetDateTime.parse(expires)
                            .toInstant().toEpochMilli();
                        if (exp < now) continue;
                    } catch (Exception ignore) { }
                }
                JSONObject props = new JSONObject();
                props.put("event", childText(info, "event"));
                props.put("severity", childText(info, "severity"));
                props.put("headline", childText(info, "headline"));
                props.put("description", childText(info, "description"));
                props.put("instruction", childText(info, "instruction"));
                props.put("areaDesc", areaDesc);
                props.put("status", "Actual");
                props.put("messageType", msgType);
                props.put("onset", childText(info, "onset"));
                props.put("expires", expires);
                props.put("senderName", childText(info, "senderName"));
                JSONObject feat = new JSONObject();
                feat.put("id", "ipaws:" + childText(alert, "identifier"));
                feat.put("properties", props);
                out.put(feat);
            }
        } catch (Exception e) {
            Log.w("PortalWeather", "ipaws fetch failed: "
                + e.getClass().getSimpleName());
            recordFetch("ipaws", classifyError(e), e);
            return null;
        }
        recordFetch("ipaws", FETCH_OK, null);
        Log.i("PortalWeather", "ipaws feed=" + total + " matched=" + out.length());
        return out;
    }

    private static String childText(org.w3c.dom.Element parent, String tag) {
        org.w3c.dom.NodeList kids = parent.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            org.w3c.dom.Node n = kids.item(i);
            if (n.getNodeType() == org.w3c.dom.Node.ELEMENT_NODE
                && tag.equals(n.getNodeName())) {
                String t = n.getTextContent();
                return t == null ? "" : t.trim();
            }
        }
        return "";
    }

    private static org.w3c.dom.Element firstChildEl(org.w3c.dom.Element parent, String tag) {
        java.util.List<org.w3c.dom.Element> all = childEls(parent, tag);
        return all.isEmpty() ? null : all.get(0);
    }

    private static java.util.List<org.w3c.dom.Element> childEls(
            org.w3c.dom.Element parent, String tag) {
        java.util.List<org.w3c.dom.Element> out = new java.util.ArrayList<>();
        org.w3c.dom.NodeList kids = parent.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            org.w3c.dom.Node n = kids.item(i);
            if (n.getNodeType() == org.w3c.dom.Node.ELEMENT_NODE
                && tag.equals(n.getNodeName())) {
                out.add((org.w3c.dom.Element) n);
            }
        }
        return out;
    }

    /** Dedupe key shared by both feeds: the same warning
     *  usually arrives via NWS and IPAWS both; event + onset
     *  minute identifies it across the two. */
    private static String alertDedupeKey(JSONObject props) {
        String ev = props.optString("event", "").trim().toLowerCase(Locale.US);
        String mid;
        try {
            mid = "" + (java.time.OffsetDateTime.parse(
                props.optString("onset", "")).toEpochSecond() / 60);
        } catch (Exception e) {
            // Onset is optional in CAP: fall back to the
            // headline, then the area — never to the bare
            // event alone, which collapsed DISTINCT
            // onset-less warnings of the same event into one
            // identity (adversarial-review fix).
            String h = props.optString("headline", "")
                .trim().toLowerCase(Locale.US);
            mid = !h.isEmpty() ? h
                : props.optString("areaDesc", "")
                    .trim().toLowerCase(Locale.US);
        }
        // The expiry minute discriminates further; parsed to
        // an epoch minute so the two feeds' different string
        // formats for the same instant still match. The "k:"
        // prefix keeps keys out of the raw-id namespace the
        // sounded/acked sets share.
        long exp = alertExpiryMs(props);
        String tail = exp > 0 ? "" + (exp / 60000) : "";
        return "k:" + ev + "|" + mid + "|" + tail;
    }

    private static JSONArray mergeAlertFeatures(JSONArray nws, JSONArray ipaws) {
        if (ipaws == null || ipaws.length() == 0)
            return nws != null ? nws : new JSONArray();
        JSONArray out = new JSONArray();
        java.util.Set<String> keys = new java.util.HashSet<>();
        if (nws != null) {
            for (int i = 0; i < nws.length(); i++) {
                JSONObject f = nws.optJSONObject(i);
                if (f == null) continue;
                out.put(f);
                keys.add(alertDedupeKey(propsOf(f)));
            }
        }
        for (int i = 0; i < ipaws.length(); i++) {
            JSONObject f = ipaws.optJSONObject(i);
            if (f == null) continue;
            if (keys.add(alertDedupeKey(propsOf(f)))) out.put(f);
        }
        return out;
    }

    private static JSONObject propsOf(JSONObject feature) {
        JSONObject p = feature.optJSONObject("properties");
        return p != null ? p : new JSONObject();
    }

    private static int alertRank(JSONObject props) {
        String ev = props.optString("event", "");
        if (ev.endsWith("Warning") || ev.contains("Emergency")) return 0;
        if (ev.endsWith("Watch")) return 1;
        if (ev.endsWith("Advisory")) return 2;
        return 3;
    }

    private static int severityRank(JSONObject props) {
        switch (props.optString("severity", "")) {
            case "Extreme": return 0;
            case "Severe": return 1;
            case "Moderate": return 2;
            case "Minor": return 3;
            default: return 4;
        }
    }

    // The tone follows NWS practice: the 1050 Hz warning alarm
    // tone is reserved for the most imminent life/property
    // hazards. Here: an actual Warning (not a Watch or Advisory)
    // rated Severe or Extreme. Watches and advisories get the
    // banner only — a weather radio that cries wolf gets unplugged.
    private static boolean isToneWorthy(JSONObject props) {
        String ev = props.optString("event", "");
        String sev = props.optString("severity", "");
        return ev.endsWith("Warning")
            && (sev.equals("Severe") || sev.equals("Extreme"));
    }

    private void processAlerts(JSONArray features,
                               boolean fNwsOk, boolean fIpawsOk) {
        final boolean complete = fNwsOk && fIpawsOk;
        List<JSONObject> fresh = new ArrayList<>();
        Set<String> activeIds = new HashSet<>();
        if (features != null) {
            for (int i = 0; i < features.length(); i++) {
                JSONObject f = features.optJSONObject(i);
                if (f == null) continue;
                JSONObject p = propsOf(f);
                if (!"Actual".equals(p.optString("status", "Actual"))) continue;
                if ("Cancel".equals(p.optString("messageType", ""))) continue;
                fresh.add(f);
                activeIds.add(f.optString("id", p.optString("headline", "")));
                // The cross-feed dedupe key rides along in
                // the id sets (adversarial-review fix): the
                // SAME physical alert carries a different id
                // on NWS than on IPAWS, so keying sounded /
                // acked state on the raw id alone re-sounds
                // (and re-takes-over) the alert when the
                // surviving feed's copy replaces the other's.
                activeIds.add(alertDedupeKey(p));
            }
        }
        fresh.sort((a, b) -> {
            int r = Integer.compare(alertRank(propsOf(a)), alertRank(propsOf(b)));
            return r != 0 ? r
                : Integer.compare(severityRank(propsOf(a)), severityRank(propsOf(b)));
        });

        boolean baseline = !nwsBaselineDone || !ipawsBaselineDone;
        boolean shouldSound = false;
        String firstNewToneId = null;
        Set<String> tonedNow = new HashSet<>();
        long nowMs = System.currentTimeMillis();
        for (JSONObject f : fresh) {
            JSONObject p = propsOf(f);
            if (!isToneWorthy(p)) continue;
            String id = f.optString("id", p.optString("headline", ""));
            String key = alertDedupeKey(p);
            // The silent baseline applies per SOURCE feed
            // (final-review fix): an alert is baselined
            // only while ITS feed has not yet completed a
            // first successful poll. A warning arriving on
            // the healthy feed during the other feed's
            // outage sounds normally.
            boolean srcBaseline = id.startsWith("ipaws:")
                ? !ipawsBaselineDone : !nwsBaselineDone;
            if (srcBaseline) {
                soundedAlertIds.add(id);
                soundedAlertIds.add(key);
            } else if (!soundedAlertIds.contains(id)
                    && !soundedAlertIds.contains(key)) {
                soundedAlertIds.add(id);
                soundedAlertIds.add(key);
                long exp = alertExpiryMs(p);
                if (exp > 0 && exp < nowMs) {
                    // First seen already expired (a feed
                    // recovering late): registered above, but
                    // an expired warning must not blast the
                    // tone.
                    Log.i("PortalWeather",
                        "alert first seen expired — no tone id=" + id);
                } else {
                    shouldSound = true;
                    if (alertArmed) tonedNow.add(id);
                    if (firstNewToneId == null) firstNewToneId = id;
                }
            }
        }
        // Retention is a COMPLETE-poll act only (review
        // fix): on a partial poll the down source's ids are
        // absent from activeIds, so retainAll would erase
        // its sounded/acked state (re-sound on recovery).
        // The baseline, by contrast, completes per source
        // (below), so the down source's pre-existing
        // warnings still baseline silently when it first
        // answers.
        if (complete) {
            soundedAlertIds.retainAll(activeIds);
            ackedAlertIds.retainAll(activeIds);
        } else if (soundedAlertIds.size() > 500
                || ackedAlertIds.size() > 500) {
            // Safety cap (review fix): during a weeks-long
            // single-source outage no complete poll ever
            // prunes the sets. Past 500 entries, prune to
            // the active set — the theoretical cost is a
            // re-sound for an ancient alert; the alternative
            // is unbounded persisted growth.
            soundedAlertIds.retainAll(activeIds);
            ackedAlertIds.retainAll(activeIds);
            Log.w("PortalWeather",
                "alert id sets pruned at safety cap");
        }
        // Each feed's baseline completes on its own first
        // successful poll (final-review fix).
        if (fNwsOk) nwsBaselineDone = true;
        if (fIpawsOk) ipawsBaselineDone = true;
        alertBaselineDone = nwsBaselineDone && ipawsBaselineDone;
        recordAlertHistory(fresh, tonedNow);
        saveAlertPrefs();

        activeAlerts.clear();
        activeAlerts.addAll(fresh);
        if (alertRotateIdx >= activeAlerts.size()) alertRotateIdx = 0;
        updateAlertBanner();
        Log.i("PortalWeather", "alerts active=" + activeAlerts.size()
            + " tone=" + shouldSound + " baseline=" + baseline
            + " armed=" + alertArmed);
        if (shouldSound && alertArmed) {
            playAlertTone();
            if (firstNewToneId != null) {
                lastToneAlertId = firstNewToneId;
                for (JSONObject f : fresh) {
                    JSONObject p = propsOf(f);
                    if (firstNewToneId.equals(f.optString("id",
                            p.optString("headline", "")))) {
                        lastToneAlertKey = alertDedupeKey(p);
                        break;
                    }
                }
                saveAlertPrefs();
            }
        }
        refreshAlertChip();
        maybeShowTakeover();
    }

    /** Alert history (v2.85, Scott): the "while you were out"
     *  record. Every alert is written down the first time its
     *  ID is seen — event, onset, source (NWS or IPAWS), and
     *  whether the tone sounded for it — newest first, last
     *  20 kept, persisted across restarts. Shown in Settings
     *  under RECENT ALERTS. */
    private void recordAlertHistory(List<JSONObject> fresh, Set<String> tonedNow) {
        Set<String> known = new HashSet<>();
        for (int i = 0; i < alertHistory.length(); i++) {
            JSONObject e = alertHistory.optJSONObject(i);
            if (e != null) {
                // Non-empty only (review fix): legacy
                // entries have no "key", and adding "" would
                // suppress history for id-less alerts.
                String hid = e.optString("id", "");
                if (!hid.isEmpty()) known.add(hid);
                // Cross-feed identity (review fix): an
                // entry also blocks the same physical alert
                // arriving later under the other feed's id.
                String hkey = e.optString("key", "");
                if (!hkey.isEmpty()) known.add(hkey);
            }
        }
        JSONArray batch = new JSONArray();
        long now = System.currentTimeMillis();
        for (JSONObject f : fresh) {
            JSONObject p = propsOf(f);
            String id = f.optString("id", p.optString("headline", ""));
            String key = alertDedupeKey(p);
            if (known.contains(id) || known.contains(key)) continue;
            known.add(id);
            known.add(key);
            JSONObject e = new JSONObject();
            try {
                e.put("id", id);
                e.put("key", key);
                e.put("event", p.optString("event", "Alert"));
                e.put("onset", p.optString("onset", ""));
                e.put("source", id.startsWith("ipaws:") ? "IPAWS" : "NWS");
                e.put("toned", tonedNow.contains(id));
                e.put("seen", now);
            } catch (Exception ignore) { }
            batch.put(e);
        }
        if (batch.length() == 0) return;
        JSONArray merged = new JSONArray();
        for (int i = 0; i < batch.length(); i++) merged.put(batch.opt(i));
        for (int i = 0; i < alertHistory.length() && merged.length() < 20; i++)
            merged.put(alertHistory.opt(i));
        alertHistory = merged;
        Log.i("PortalWeather", "alertHistory recorded " + batch.length()
            + " new (total " + alertHistory.length() + ")");
    }

    // ARMED/DISARMED chip in the 7-DAY header (v2.62, Scott):
    // the main screen always shows whether the emergency
    // alert tone will sound. Disarming silences the tone
    // only — the banner still appears.
    private void setChipIcon(int color) {
        SpeakerDrawable icon = new SpeakerDrawable(alertArmed, color);
        icon.setBounds(0, 0, icon.getIntrinsicWidth(), icon.getIntrinsicHeight());
        alertChipView.setCompoundDrawables(icon, null, null, null);
        alertChipView.setCompoundDrawablePadding(7);
    }

    private void refreshAlertChip() {
        if (alertChipView == null) return;
        // PARTIAL / UNREACHABLE (v2.86, item 5): an
        // unreachable alert source is a displayed state in
        // the chip, never an implied all-clear. Amber, with
        // the last complete check's time when there is one.
        // The arm state itself is unchanged — the speaker
        // icon still carries it.
        if (locationSet && alertsDown) {
            String t = "ALERTS UNREACHABLE";
            if (lastAlertsOkMs > 0) {
                t += " · checked " + new SimpleDateFormat(
                    "h:mm a", Locale.US).format(new Date(lastAlertsOkMs));
            }
            alertChipView.setText(t);
            alertChipView.setTextColor(FOOTER_AMBER);
            setChipIcon(FOOTER_AMBER);
            updateChipPulse();
            return;
        }
        if (locationSet && alertsPartial) {
            alertChipView.setText("ALERTS PARTIAL — " + alertDownName + " DOWN");
            alertChipView.setTextColor(FOOTER_AMBER);
            setChipIcon(FOOTER_AMBER);
            updateChipPulse();
            return;
        }
        alertChipView.setText(alertArmed ? "NWS ALERT ARMED" : "NWS ALERT DISARMED");
        // v2.73 (Scott): the words wear the palette's alarm
        // red and the drawn loudspeaker carries the state —
        // sound arcs when armed, an X when disarmed. v2.75
        // (Scott): disarmed grays out, text and icon alike.
        int chipColor = alertArmed ? 0xFFFF6B5E : 0xFF8A8F98;
        alertChipView.setTextColor(chipColor);
        setChipIcon(chipColor);
        updateChipPulse();
    }

    /** After the tone has sounded, the chip pulses for as
     *  long as that alert stays active — the pulse means "it
     *  went off, and that warning is still live," never a
     *  stale badge. A soft fade, not a strobe (v2.73, Scott). */
    private void updateChipPulse() {
        if (alertChipView == null) return;
        boolean live = false;
        if (!lastToneAlertId.isEmpty()) {
            for (JSONObject f : activeAlerts) {
                if (lastToneAlertId.equals(f.optString("id", ""))
                        || (!lastToneAlertKey.isEmpty()
                            && lastToneAlertKey.equals(
                                alertDedupeKey(propsOf(f))))) {
                    live = true;
                    break;
                }
            }
        }
        if (live && chipPulse == null) {
            chipPulse = android.animation.ObjectAnimator.ofFloat(
                alertChipView, "alpha", 1f, 0.3f);
            chipPulse.setDuration(850);
            chipPulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
            chipPulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            chipPulse.start();
        } else if (!live && chipPulse != null) {
            chipPulse.cancel();
            chipPulse = null;
            alertChipView.setAlpha(1f);
        }
    }

    /** Loudspeaker icon drawn in code (v2.73): flat, single
     *  color, sized to the chip text — the app's chrome is
     *  drawn, not emoji. Geometry matched to the approved
     *  preview (chip-icon-preview-v273.png). */
    private static class SpeakerDrawable extends android.graphics.drawable.Drawable {
        private final boolean armed;
        private final android.graphics.Paint fill =
            new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Paint stroke =
            new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        SpeakerDrawable(boolean armed, int color) {
            this.armed = armed;
            fill.setColor(color);
            fill.setStyle(android.graphics.Paint.Style.FILL);
            stroke.setColor(color);
            stroke.setStyle(android.graphics.Paint.Style.STROKE);
            stroke.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override public int getIntrinsicWidth() { return 32; }
        @Override public int getIntrinsicHeight() { return 32; }

        @Override public void draw(android.graphics.Canvas c) {
            android.graphics.Rect b = getBounds();
            float u = Math.min(b.width(), b.height()) / 24f;
            float ox = b.left, oy = b.top;
            android.graphics.Path body = new android.graphics.Path();
            body.moveTo(ox + 3 * u, oy + 9.5f * u);
            body.lineTo(ox + 8 * u, oy + 9.5f * u);
            body.lineTo(ox + 16 * u, oy + 4 * u);
            body.lineTo(ox + 16 * u, oy + 20 * u);
            body.lineTo(ox + 8 * u, oy + 14.5f * u);
            body.lineTo(ox + 3 * u, oy + 14.5f * u);
            body.close();
            c.drawPath(body, fill);
            stroke.setStrokeWidth(1.9f * u);
            if (armed) {
                android.graphics.RectF arc = new android.graphics.RectF();
                for (float r : new float[]{4.2f, 7.2f}) {
                    arc.set(ox + (17.5f - r) * u, oy + (12 - r) * u,
                            ox + (17.5f + r) * u, oy + (12 + r) * u);
                    c.drawArc(arc, -55, 110, false, stroke);
                }
            } else {
                c.drawLine(ox + 15.5f * u, oy + 8.5f * u,
                           ox + 21.5f * u, oy + 15.5f * u, stroke);
                c.drawLine(ox + 21.5f * u, oy + 8.5f * u,
                           ox + 15.5f * u, oy + 15.5f * u, stroke);
            }
        }

        @Override public void setAlpha(int a) { fill.setAlpha(a); stroke.setAlpha(a); }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
    }

    private void updateAlertBanner() {
        if (alertBanner == null) return;
        if (activeAlerts.isEmpty()) {
            bannerAlert = null;
            alertBanner.setVisibility(View.GONE);
            return;
        }
        JSONObject f = activeAlerts.get(alertRotateIdx % activeAlerts.size());
        bannerAlert = f;
        JSONObject p = propsOf(f);
        String ev = p.optString("event", "Weather Alert");
        String until = alertUntilIso(p);
        String txt = "⚠ " + ev;
        String t = fmtAlertTime(until);
        if (!t.isEmpty()) txt += " · until " + t;
        // Unverified marking (v2.86, item 5): while the feed
        // that owns this alert is unreachable, an alert past
        // its expiry is labeled unverified rather than
        // presented as live — the banner keeps the state,
        // honestly marked.
        if (alertUnverified(f)) txt += " · UNVERIFIED";
        // Sound-state note (v2.89): when the alert tone
        // could not be heard right now, the banner says so
        // at the moment it matters.
        if (alertSoundOffReason() != null) txt += " (sound off)";
        if (activeAlerts.size() > 1) {
            txt += "  (" + (alertRotateIdx % activeAlerts.size() + 1)
                + "/" + activeAlerts.size() + ")";
        }
        alertBanner.setText(txt);
        int rank = alertRank(p);
        int color = rank == 0 ? Color.rgb(176, 28, 28)
            : rank == 1 ? Color.rgb(178, 96, 8)
            : Color.rgb(133, 100, 12);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(14);
        alertBanner.setBackground(bg);
        alertBanner.setVisibility(View.VISIBLE);
    }

    /** Expiry of an alert's properties in epoch ms, or 0
     *  when absent/unparseable. JSON-null aware (optString
     *  would return the literal "null" for a null expires
     *  and never fall back to ends) and OffsetDateTime-based,
     *  so fractional seconds and Z offsets parse — the
     *  SimpleDateFormat pattern rejected both, which
     *  silently skipped the UNVERIFIED marking
     *  (adversarial-review fix). */
    private static long alertExpiryMs(JSONObject p) {
        String until = "";
        if (!p.isNull("expires")) until = p.optString("expires", "");
        if (until.isEmpty() && !p.isNull("ends")) {
            until = p.optString("ends", "");
        }
        if (until.isEmpty() || "null".equals(until)) return 0;
        try {
            return java.time.OffsetDateTime.parse(until)
                .toInstant().toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }

    /** True when this alert is past its expiry AND the feed
     *  that owns it is currently unreachable (both feeds
     *  down, or the partial outage names its feed). */
    private boolean alertUnverified(JSONObject f) {
        if (!alertsDown && !alertsPartial) return false;
        long exp = alertExpiryMs(propsOf(f));
        if (exp <= 0 || exp >= System.currentTimeMillis()) {
            return false;
        }
        if (alertsDown) return true;
        boolean fromIpaws = f.optString("id", "")
            .startsWith("ipaws:");
        return "IPAWS".equals(alertDownName) == fromIpaws;
    }

    /** The alert's expiry ISO string with the JSON-null
     *  trap removed (review fix): optString("expires",
     *  fallback) returns the literal "null" for a JSON-null
     *  expires and never reaches the ends fallback. */
    private static String alertUntilIso(JSONObject p) {
        if (!p.isNull("expires")) {
            String s = p.optString("expires", "");
            if (!s.isEmpty() && !"null".equals(s)) return s;
        }
        if (!p.isNull("ends")) {
            String s = p.optString("ends", "");
            if (!s.isEmpty() && !"null".equals(s)) return s;
        }
        return "";
    }

    private static String fmtAlertTime(String iso) {
        if (iso == null || iso.isEmpty() || "null".equals(iso)) {
            return "";
        }
        try {
            long ms = java.time.OffsetDateTime.parse(iso)
                .toInstant().toEpochMilli();
            return new SimpleDateFormat("h:mm a", Locale.US)
                .format(new Date(ms));
        } catch (Exception e) {
            try {
                SimpleDateFormat in = new SimpleDateFormat(
                    "yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US);
                Date d = in.parse(iso);
                return new SimpleDateFormat("h:mm a", Locale.US).format(d);
            } catch (Exception e2) {
                return "";
            }
        }
    }

    private View buildAlertPanel() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.argb(255, 24, 30, 29));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(36, 18, 36, 20);
        scroll.addView(col);
        alertTitleView = text("", 28, FG, TF_MED);
        alertTitleView.setShadowLayer(0, 0, 0, 0);
        col.addView(alertTitleView);
        col.addView(spacer(8));
        alertBodyView = text("", 19, FG, Typeface.NORMAL);
        alertBodyView.setShadowLayer(0, 0, 0, 0);
        col.addView(alertBodyView);
        col.addView(spacer(14));
        Button done = settingsButton("Done");
        done.setOnClickListener(v -> alertPanel.setVisibility(View.GONE));
        col.addView(done);
        return scroll;
    }

    /** Night severe takeover (v2.85, Scott): while the night
     *  face is up, a tone-worthy alert that has not been
     *  acknowledged replaces the minimal night face with this
     *  full-screen red alert face. It persists until tapped;
     *  acknowledgment is per alert ID, and a new tone-worthy
     *  alert re-escalates. Visual only — the tone path is
     *  untouched. The day face never sees it. */
    private View buildTakeoverPanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setPadding(64, 48, 64, 48);
        col.setBackgroundColor(Color.rgb(146, 22, 18));
        TextView label = text("SEVERE WEATHER ALERT", 24, 0xFFFFD9D4, TF_MED);
        label.setGravity(Gravity.CENTER);
        label.setShadowLayer(0, 0, 0, 0);
        col.addView(label);
        col.addView(spacer(18));
        takeoverEventView = text("", 52, Color.WHITE, TF_MED);
        takeoverEventView.setGravity(Gravity.CENTER);
        takeoverEventView.setShadowLayer(0, 0, 0, 0);
        col.addView(takeoverEventView);
        col.addView(spacer(16));
        takeoverHeadlineView = text("", 25, 0xFFFFE9E6, Typeface.NORMAL);
        takeoverHeadlineView.setGravity(Gravity.CENTER);
        takeoverHeadlineView.setShadowLayer(0, 0, 0, 0);
        col.addView(takeoverHeadlineView);
        col.addView(spacer(22));
        takeoverMetaView = text("", 22, 0xFFFFD9D4, Typeface.NORMAL);
        takeoverMetaView.setGravity(Gravity.CENTER);
        takeoverMetaView.setShadowLayer(0, 0, 0, 0);
        col.addView(takeoverMetaView);
        col.addView(spacer(40));
        TextView hint = text("Tap to acknowledge", 19, 0xFFFFC4BE, Typeface.NORMAL);
        hint.setGravity(Gravity.CENTER);
        hint.setShadowLayer(0, 0, 0, 0);
        col.addView(hint);
        col.setOnClickListener(v -> {
            if (!takeoverAlertId.isEmpty()) {
                ackedAlertIds.add(takeoverAlertId);
                // Also record the cross-feed dedupe key, so
                // the same alert under the other feed's id
                // stays acknowledged (review fix).
                for (JSONObject f : activeAlerts) {
                    JSONObject p = propsOf(f);
                    if (takeoverAlertId.equals(f.optString("id",
                            p.optString("headline", "")))) {
                        ackedAlertIds.add(alertDedupeKey(p));
                        break;
                    }
                }
                saveAlertPrefs();
                Log.i("PortalWeather", "takeover acknowledged id=" + takeoverAlertId);
            }
            hideTakeover();
            maybeShowTakeover();
        });
        return col;
    }

    private void showTakeover(JSONObject feature) {
        JSONObject p = propsOf(feature);
        takeoverAlertId = feature.optString("id",
            p.optString("headline", ""));
        takeoverEventView.setText(p.optString("event", "Weather Alert"));
        String head = p.optString("headline", "");
        takeoverHeadlineView.setText(!head.isEmpty() ? head
            : p.optString("event", ""));
        refreshTakeoverMeta();
        takeoverPanel.setVisibility(View.VISIBLE);
        Log.i("PortalWeather", "takeover shown event="
            + p.optString("event", "") + " id=" + takeoverAlertId);
        applyPolicy();
    }

    /** (Re)build the takeover meta line for the alert it is
     *  showing, including the UNVERIFIED mark when the alert
     *  is past expiry and its feed is unreachable. Called at
     *  show time and from clockTick while the takeover is
     *  up, so a feed dying mid-takeover marks it
     *  (adversarial-review fix — the banner's marking alone
     *  is hidden behind the takeover panel). */
    private void refreshTakeoverMeta() {
        if (takeoverPanel == null || takeoverAlertId.isEmpty()) {
            return;
        }
        for (JSONObject f : activeAlerts) {
            JSONObject p = propsOf(f);
            String id = f.optString("id",
                p.optString("headline", ""));
            if (!id.equals(takeoverAlertId)) continue;
            String until = fmtAlertTime(alertUntilIso(p));
            String area = p.optString("areaDesc", "");
            String meta = (!until.isEmpty() ? "Until " + until : "")
                + (!area.isEmpty()
                    ? (!until.isEmpty() ? "  ·  " : "") + area : "");
            if (alertUnverified(f)) {
                meta += (meta.isEmpty() ? "" : "  ·  ")
                    + "UNVERIFIED";
            }
            takeoverMetaView.setText(meta);
            return;
        }
    }

    private void hideTakeover() {
        if (takeoverPanel != null
                && takeoverPanel.getVisibility() == View.VISIBLE) {
            takeoverPanel.setVisibility(View.GONE);
            takeoverAlertId = "";
            applyPolicy();
        }
    }

    /** Show the takeover if the night face is up and an
     *  unacknowledged tone-worthy alert is active; hide it
     *  when the condition no longer holds. */
    private void maybeShowTakeover() {
        if (takeoverPanel == null) return;
        if (!nightFaceOn) { hideTakeover(); return; }
        if (settingsPanel != null
                && settingsPanel.getVisibility() == View.VISIBLE) return;
        for (JSONObject f : activeAlerts) {
            JSONObject p = propsOf(f);
            if (!isToneWorthy(p)) continue;
            // An already-expired alert never takes over the
            // night face (review fix): with feed retention
            // it can linger through an outage, and the red
            // full-screen face is for live warnings — the
            // banner carries it, marked UNVERIFIED.
            long expMs = alertExpiryMs(p);
            if (expMs > 0 && expMs < System.currentTimeMillis()) {
                continue;
            }
            String id = f.optString("id", p.optString("headline", ""));
            // Ack state is keyed by id AND cross-feed dedupe
            // key (review fix): an alert acked under one
            // feed's id must not re-take-over under the
            // other's.
            if (ackedAlertIds.contains(id)
                    || ackedAlertIds.contains(alertDedupeKey(p))) {
                continue;
            }
            if (takeoverPanel.getVisibility() == View.VISIBLE
                    && id.equals(takeoverAlertId)) return;
            showTakeover(f);
            return;
        }
        hideTakeover();
    }

    private void openAlertDetail() {
        if (bannerAlert == null || alertPanel == null) return;
        JSONObject p = propsOf(bannerAlert);
        alertTitleView.setText(p.optString("event", "Weather Alert"));
        StringBuilder sb = new StringBuilder();
        String head = p.optString("headline", "");
        if (!head.isEmpty()) sb.append(head);
        String desc = p.optString("description", "");
        if (!desc.isEmpty()) sb.append("\n\n").append(desc);
        String ins = p.optString("instruction", "");
        if (!ins.isEmpty() && !ins.equals("null")) sb.append("\n\n").append(ins);
        String until = fmtAlertTime(alertUntilIso(p));
        if (!until.isEmpty()) sb.append("\n\nExpires ").append(until).append(".");
        if (alertUnverified(bannerAlert)) {
            sb.append("\n\nThis alert has expired and its alert"
                + " feed is unreachable — treat it as unverified.");
        }
        String area = p.optString("areaDesc", "");
        if (!area.isEmpty()) sb.append("\n\nArea: ").append(area);
        alertBodyView.setText(sb.toString());
        alertPanel.setVisibility(View.VISIBLE);
    }

    /** Why the alert tone would not be heard right now, or
     *  null when it would (v2.89). The tone plays on the
     *  ALARM stream (USAGE_ALARM in playAlertTone), so that
     *  is the stream checked: muted, at zero volume, or
     *  suppressed by Do Not Disturb (total silence, or a
     *  priority policy that excludes alarms). Ringer mode
     *  is NOT checked: silent/vibrate does not mute the
     *  alarm stream on Android. Evaluated on the existing
     *  settings / banner refresh cycle — no polling. */
    private String alertSoundOffReason() {
        try {
            AudioManager am = (AudioManager)
                getSystemService(AUDIO_SERVICE);
            if (am == null) return null;
            if (am.isStreamMute(AudioManager.STREAM_ALARM)) {
                return "muted";
            }
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) <= 0) {
                return "volume 0";
            }
            NotificationManager nm = (NotificationManager)
                getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                int filter = nm.getCurrentInterruptionFilter();
                if (filter
                        == NotificationManager.INTERRUPTION_FILTER_NONE) {
                    return "Do Not Disturb";
                }
                if (filter
                        == NotificationManager.INTERRUPTION_FILTER_PRIORITY) {
                    NotificationManager.Policy policy =
                        nm.getNotificationPolicy();
                    if (policy != null && (policy.priorityCategories
                            & NotificationManager.Policy
                                .PRIORITY_CATEGORY_ALARMS) == 0) {
                        return "Do Not Disturb";
                    }
                }
            }
        } catch (Exception e) {
            // A sound check must never break the face.
            return null;
        }
        return null;
    }

    // The alert tones are synthesized in code — no audio
    // file. Played on the ALARM stream so a warning is
    // heard even if media volume is low.
    private void playAlertTone() {
        if (tonePlaying) return;
        tonePlaying = true;
        new Thread(() -> {
            AudioTrack track = null;
            try {
                int sr = 44100;
                AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
                AudioFormat fmt = new AudioFormat.Builder()
                    .setSampleRate(sr)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build();
                track = new AudioTrack(attrs, fmt, sr * 2,
                    AudioTrack.MODE_STREAM, 0);
                track.play();
                // The alert sound is synthesized in code — no
                // audio file. toneStyle picks the builder:
                // "classic" (a plain 1050 Hz sine) or
                // "stutter" (a chopped two-tone pattern).
                boolean classic = "classic".equals(toneStyle);
                short[] samples = classic ? buildClassicSamples(sr) : buildStutterSamples(sr);
                Log.i("PortalWeather", "alert tone started ("
                    + (classic ? "classic 1050 Hz" : "stutter")
                    + ", " + Math.round(samples.length / (double) sr) + " s)");
                int written = 0;
                while (written < samples.length) {
                    int n = Math.min(sr / 10, samples.length - written);
                    track.write(samples, written, n);
                    written += n;
                }
                // write() returns once samples are buffered,
                // not played: wait for the playback head to
                // reach the end so release() does not cut off
                // the buffered tail (up to the buffer size).
                // The wait is capped at the buffer tail plus
                // margin, and ends early if the head stops
                // advancing (a stalled head never reaches the
                // exact final frame on some devices).
                long deadline = System.currentTimeMillis() + 2500;
                int lastHead = -1, stillPolls = 0;
                while (track.getPlaybackHeadPosition() < samples.length
                        && System.currentTimeMillis() < deadline) {
                    int head = track.getPlaybackHeadPosition();
                    if (head == lastHead) {
                        if (++stillPolls >= 4) break;
                    } else {
                        stillPolls = 0;
                        lastHead = head;
                    }
                    Thread.sleep(50);
                }
                track.stop();
                Log.i("PortalWeather", "alert tone finished");
            } catch (Exception e) {
                Log.w("PortalWeather", "alert tone failed: " + e.getMessage());
            } finally {
                if (track != null) track.release();
                tonePlaying = false;
            }
        }).start();
    }

    /** The classic alert tone (pre-v2.80, restored as an
     *  option in v2.84): a plain 1050 Hz sine for 8 seconds —
     *  the synthesized NWS attention tone the app shipped
     *  with through v2.79. Envelope: 0.12 s attack, 0.3 s
     *  release, 0.85 amplitude — identical to the original
     *  generator, which streamed the same samples in chunks. */
    private static short[] buildClassicSamples(int sr) {
        int total = sr * 8;
        short[] out = new short[total];
        for (int pos = 0; pos < total; pos++) {
            double env = Math.min(1.0,
                Math.min(pos / (sr * 0.12), (total - pos) / (sr * 0.3)));
            out[pos] = (short) (Math.sin(2 * Math.PI * 1050.0 * pos / sr)
                * 0.85 * env * Short.MAX_VALUE);
        }
        return out;
    }

    /** The Stutter alert tone (v2.94): a 1150 + 1257 Hz
     *  two-tone pair chopped into short bursts — eight
     *  0.18 s bursts with 0.12 s gaps and 10 ms ramps, a
     *  0.42 s pause, then eight bursts again. About 5 s
     *  total. */
    private static short[] buildStutterSamples(int sr) {
        ToneWriter w = new ToneWriter(sr * 6);
        for (int group = 0; group < 2; group++) {
            for (int i = 0; i < 8; i++) {
                w.pair(1150, 1257, 0.18, sr);
                if (i < 7) w.silence(0.12, sr);
            }
            if (group == 0) w.silence(0.42, sr);
        }
        short[] out = new short[w.pos];
        System.arraycopy(w.buf, 0, out, 0, w.pos);
        return out;
    }

    private static class ToneWriter {
        final short[] buf;
        int pos = 0;

        ToneWriter(int capacity) { buf = new short[capacity]; }

        void silence(double secs, int sr) { pos += (int) (sr * secs); }

        void pair(double f1, double f2, double secs, int sr) {
            int total = (int) (sr * secs);
            int ramp = (int) (sr * 0.01);
            for (int n = 0; n < total; n++) {
                double t = n / (double) sr;
                double env = Math.min(1.0,
                    Math.min(n / (double) ramp, (total - n) / (double) ramp));
                double v = (Math.sin(2 * Math.PI * f1 * t)
                    + Math.sin(2 * Math.PI * f2 * t)) * 0.42;
                buf[pos++] = (short) (v * env * Short.MAX_VALUE);
            }
        }
    }

    private View buildSettingsPanel() {
        // v2.87 Settings rework (Scott, Dec 11-12, 2026; house
        // style sheet STYLE-SHEET.md): a pinned top strip carries
        // Settings / location / Done — there is no Save, every
        // control already applies instantly — and the sections
        // below are glass cards in two columns sized to fit one
        // screen with no scrolling in the normal state. The
        // ScrollView survives only as the safety net for the
        // transient keypad-open state. Sheet ground is the house
        // near-black #101216.
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(16, 18, 22)); // #101216
        root.setPadding(28, 14, 28, 10);

        // ---- Top strip ----
        LinearLayout strip = new LinearLayout(this);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setPadding(18, 10, 18, 10);
        GradientDrawable stripBg = new GradientDrawable();
        stripBg.setColor(Color.argb(33, 255, 255, 255));
        stripBg.setCornerRadius(22);
        stripBg.setStroke(1, Color.argb(38, 255, 255, 255));
        strip.setBackground(stripBg);
        LinearLayout.LayoutParams stripLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        stripLp.setMargins(0, 0, 0, 10);
        strip.setLayoutParams(stripLp);
        TextView title = text("Settings", 26, FG, TF_MED);
        title.setShadowLayer(0, 0, 0, 0);
        strip.addView(title);
        zipDisplay = text("", 20, FG, TF_MED);
        zipDisplay.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams zipLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        zipLp.setMargins(18, 0, 12, 0);
        zipDisplay.setLayoutParams(zipLp);
        strip.addView(zipDisplay);
        detectBtn = settingsButton("Detect ZIP");
        detectBtn.setOnClickListener(v -> detectZip());
        strip.addView(detectBtn);
        changeBtn = settingsButton("Change");
        changeBtn.setOnClickListener(v -> toggleKeypad());
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        chLp.setMargins(8, 0, 0, 0);
        changeBtn.setLayoutParams(chLp);
        strip.addView(changeBtn);
        Button doneBtn = settingsButton("Done");
        doneBtn.setOnClickListener(v -> {
            hideDefinition();
            settingsPanel.setVisibility(View.GONE);
            fetchWeather();
            applyPolicy();
        });
        LinearLayout.LayoutParams dnLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        dnLp.setMargins(8, 0, 0, 0);
        doneBtn.setLayoutParams(dnLp);
        strip.addView(doneBtn);
        root.addView(strip);

        // ---- Status line (lookup messages; hidden when empty) ----
        zipResult = text("", 17, FG, Typeface.NORMAL);
        zipResult.setShadowLayer(0, 0, 0, 0);
        zipResult.setVisibility(View.GONE);
        root.addView(zipResult);

        // ---- ZIP suggestion banner (v2.87): the geo-IP detect
        // ---- result, offered for confirmation, never auto-set. ----
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(18, 8, 18, 8);
        GradientDrawable banBg = new GradientDrawable();
        banBg.setColor(Color.argb(33, 255, 255, 255));
        banBg.setCornerRadius(22);
        banBg.setStroke(1, Color.argb(38, 255, 255, 255));
        banner.setBackground(banBg);
        LinearLayout.LayoutParams banLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        banLp.setMargins(0, 8, 0, 2);
        banner.setLayoutParams(banLp);
        suggestText = text("", 18, FG, Typeface.NORMAL);
        suggestText.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams sgLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        suggestText.setLayoutParams(sgLp);
        banner.addView(suggestText);
        suggestUseBtn = settingsButton("Use");
        suggestUseBtn.setOnClickListener(v -> {
            if (suggestedZip.length() == 5) {
                zipBuffer = suggestedZip;
                suggestBanner.setVisibility(View.GONE);
                lookupZip();
            }
        });
        banner.addView(suggestUseBtn);
        Button dismissBtn = settingsButton("Not now");
        dismissBtn.setOnClickListener(v ->
            suggestBanner.setVisibility(View.GONE));
        LinearLayout.LayoutParams disLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT);
        disLp.setMargins(8, 0, 0, 0);
        dismissBtn.setLayoutParams(disLp);
        banner.addView(dismissBtn);
        banner.setVisibility(View.GONE);
        suggestBanner = banner;
        root.addView(banner);

        // ---- ZIP keypad band (collapsed behind Change) ----
        LinearLayout keypad = new LinearLayout(this);
        keypad.setOrientation(LinearLayout.VERTICAL);
        keypad.setPadding(0, 8, 0, 0);
        keypadSection = keypad;
        Button detect2 = settingsButton("Detect ZIP from the network");
        detect2.setOnClickListener(v -> detectZip());
        keypad.addView(detect2);
        keypad.addView(spacer(6));
        String[][] keys = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"⌫", "0", "Clear"}};
        for (String[] rowKeys : keys) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (String k : rowKeys) {
                Button b = settingsButton(k);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                lp.setMargins(4, 4, 4, 4);
                b.setLayoutParams(lp);
                b.setOnClickListener(v -> {
                    if (k.equals("⌫")) {
                        if (zipBuffer.length() > 0)
                            zipBuffer = zipBuffer.substring(0, zipBuffer.length() - 1);
                    } else if (k.equals("Clear")) {
                        zipBuffer = "";
                    } else if (zipBuffer.length() < 5) {
                        zipBuffer += k;
                    }
                    refreshSettingsWidgets();
                });
                row.addView(b);
            }
            keypad.addView(row);
        }
        keypad.addView(spacer(6));
        Button lookup = settingsButton("Look up ZIP");
        lookup.setOnClickListener(v -> lookupZip());
        keypad.addView(lookup);
        keypad.setVisibility(View.GONE);
        root.addView(keypad);

        // ---- Two glass-card columns ----
        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f);
        scLp.setMargins(0, 8, 0, 0);
        scroll.setLayoutParams(scLp);
        // Aligned column bottoms (v2.91): the two columns
        // share one bottom edge. fillViewport stretches cols
        // to at least the viewport height, cols takes the
        // taller column's height when the content runs long,
        // both columns are MATCH_PARENT height inside it, and
        // each column's LAST card (About left, Optional
        // Details right) carries height 0 + weight 1 where it
        // is added below, so it flexes to fill its column and
        // the two cards' bottom edges land on the same y.
        scroll.setFillViewport(true);
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        cols.setLayoutParams(new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout leftCol = new LinearLayout(this);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        leftCol.setLayoutParams(new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f));
        LinearLayout rightCol = new LinearLayout(this);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.MATCH_PARENT, 1.0f);
        rcLp.setMargins(12, 0, 0, 0);
        rightCol.setLayoutParams(rcLp);
        cols.addView(leftCol);
        cols.addView(rightCol);
        scroll.addView(cols);
        root.addView(scroll);

        // ---- LEFT: Display ----
        LinearLayout displayCard = settingsCard("DISPLAY", "Display",
            "Choose how long the screen stays at full brightness "
            + "after the last touch: Always On, or dim after 5, "
            + "15, or 30 minutes. Any touch brings it back to "
            + "full brightness.");
        LinearLayout dRow = new LinearLayout(this);
        dRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] dLabels = {"Always on", "Dim 5 min", "Dim 15 min", "Dim 30 min"};
        final int[] dValues = {0, 5, 15, 30};
        for (int i = 0; i < dLabels.length; i++) {
            final int val = dValues[i];
            Button b = settingsButton(dLabels[i]);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            lp.setMargins(4, 4, 4, 4);
            b.setLayoutParams(lp);
            b.setOnClickListener(v -> {
                displayDimMin = val;
                savePrefs();
                lastTouchMs = System.currentTimeMillis();
                refreshSettingsWidgets();
                applyPolicy();
            });
            displayBtns[i] = b;
            dRow.addView(b);
        }
        displayCard.addView(dRow);
        displayCard.addView(spacer(8));
        // Opposite Skies (v2.89): the backdrop's one
        // exception to mirroring the weather outside, with
        // its definition in the card's own words — a user
        // flipping it on at night or in summer can see why
        // nothing changed.
        TextView oppNote = text("In winter, when the weather "
            + "turns dreary between 7 AM and 7 PM, show a "
            + "warm, sunny place instead.", 15, DIM, Typeface.NORMAL);
        oppNote.setShadowLayer(0, 0, 0, 0);
        displayCard.addView(oppNote);
        displayCard.addView(spacer(6));
        oppositeSkiesView = settingsButton("");
        oppositeSkiesView.setOnClickListener(v -> {
            boolean now = !oppositeSkiesEffective();
            prefs.edit().putBoolean("oppositeSkies", now).apply();
            refreshSettingsWidgets();
            fetchWeather();
        });
        // Opposite Skies' own "?" (v2.90): its description line
        // above already says what it does and when; the
        // definition adds what the line has no room for — the
        // seasonal default and the holiday priority.
        LinearLayout oppRow = new LinearLayout(this);
        oppRow.setOrientation(LinearLayout.HORIZONTAL);
        oppRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams oppLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        oppLp.setMargins(0, 0, 8, 0);
        oppositeSkiesView.setLayoutParams(oppLp);
        oppRow.addView(oppositeSkiesView);
        oppRow.addView(defButton("Opposite Skies",
            "From November through February this is on by "
            + "default, until you change it here. Holiday "
            + "photos still take priority, and the warm scene "
            + "alternates between two beach photos from day "
            + "to day."));
        displayCard.addView(oppRow);
        leftCol.addView(displayCard);

        // ---- LEFT: Night mode ----
        LinearLayout nightCard = settingsCard("NIGHT MODE", "Night Mode",
            "Between the hours you set, the screen switches to "
            + "a simple, dim clock face \u2014 just the time and "
            + "weather over a darkened photo \u2014 so it stays "
            + "easy on the eyes overnight. Weather and alerts "
            + "keep updating, and the alert sound still follows "
            + "its own setting.");
        nightToggleView = settingsButton("");
        ((Button) nightToggleView).setOnClickListener(v -> {
            nightEnabled = !nightEnabled;
            savePrefs();
            refreshSettingsWidgets();
            applyPolicy();
        });
        nightCard.addView(nightToggleView);
        nightCard.addView(spacer(6));
        nightCard.addView(timeRow("Night starts", true));
        nightCard.addView(spacer(4));
        nightCard.addView(timeRow("Night ends", false));
        leftCol.addView(nightCard);

        // ---- LEFT: About ----
        LinearLayout aboutCard = settingsCard("ABOUT");
        String ver = "2.94";
        try {
            ver = getPackageManager().getPackageInfo(
                getPackageName(), 0).versionName;
        } catch (Exception ignore) { }
        TextView aboutVer = text("Stillwatch WX " + ver, 18, FG, TF_MED);
        aboutVer.setShadowLayer(0, 0, 0, 0);
        aboutCard.addView(aboutVer);
        TextView aboutLic = text("PolyForm Noncommercial License 1.0.0",
            15, DIM, Typeface.NORMAL);
        aboutLic.setShadowLayer(0, 0, 0, 0);
        aboutCard.addView(aboutLic);
        TextView aboutSrc = text("Weather: Open-Meteo \u00b7 NOAA / NWS \u00b7 "
            + "FEMA IPAWS \u00b7 County: FCC",
            14, DIM, Typeface.NORMAL);
        aboutSrc.setShadowLayer(0, 0, 0, 0);
        aboutCard.addView(aboutSrc);
        // Geography (v2.89): the app states its own coverage
        // — most installs arrive as a bare APK with no
        // listing in the user's path, so About is the honest
        // surface. Same wording as the README.
        TextView aboutGeo = text("Forecasts: worldwide \u00b7 "
            + "Alerts: US only \u00b7 Setup: 5-digit postal code",
            14, DIM, Typeface.NORMAL);
        aboutGeo.setShadowLayer(0, 0, 0, 0);
        aboutCard.addView(aboutGeo);
        // The alerts disclaimer (v2.89) also lives in About:
        // it fits the block's existing small-print stack.
        TextView aboutAlertNote = text("Alerts are the "
            + "least-tested part of Stillwatch. Don\u2019t rely "
            + "on it as your only source of weather safety "
            + "information \u2014 feedback is welcomed.",
            14, DIM, Typeface.NORMAL);
        aboutAlertNote.setShadowLayer(0, 0, 0, 0);
        aboutCard.addView(aboutAlertNote);
        aboutCard.addView(spacer(8));
        resetBtn = settingsButton("Reset to defaults");
        resetBtn.setOnClickListener(v -> {
            if (!resetArmed) {
                resetArmed = true;
                resetBtn.setText("Tap again to erase everything");
            } else {
                resetAll();
            }
        });
        aboutCard.addView(resetBtn);
        TextView resetNote = text("Reset erases the ZIP and every "
            + "setting on this device.", 14, DIM, Typeface.NORMAL);
        resetNote.setShadowLayer(0, 0, 0, 0);
        aboutCard.addView(resetNote);
        // Last card in the left column (v2.91): height 0 +
        // weight 1 replaces the settingsCard WRAP_CONTENT
        // params (same MATCH_PARENT width, same 10px bottom
        // margin) so About flexes to fill the column and its
        // bottom edge aligns with Optional Details'.
        LinearLayout.LayoutParams aboutLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f);
        aboutLp.setMargins(0, 0, 0, 10);
        aboutCard.setLayoutParams(aboutLp);
        leftCol.addView(aboutCard);

        // ---- RIGHT: Weather source (v2.85) ----
        LinearLayout sourceCard = settingsCard("WEATHER SOURCE",
            "Weather Source",
            "Auto fetches both sources: Open-Meteo provides "
            + "the forecast, and the National Weather Service "
            + "checks it and takes over if Open-Meteo fails. "
            + "You can also use either source on its own.");
        TextView srcNote = text("Auto: Open-Meteo first, the National "
            + "Weather Service as backup.", 15, DIM, Typeface.NORMAL);
        srcNote.setShadowLayer(0, 0, 0, 0);
        sourceCard.addView(srcNote);
        sourceCard.addView(spacer(6));
        sourceView = settingsButton("");
        sourceView.setOnClickListener(v -> {
            forecastSource = "auto".equals(forecastSource) ? "openmeteo"
                : "openmeteo".equals(forecastSource) ? "nws" : "auto";
            savePrefs();
            refreshSettingsWidgets();
            fetchWeather();
        });
        sourceCard.addView(sourceView);
        sourceCard.addView(spacer(6));
        // Units (v2.88): US customary or metric. The choice
        // drives the API request and every label that names
        // a unit. It sits with Weather source, not in the
        // alerts card, so the non-US gating below can never
        // hide it from the metric users it serves.
        unitsView = settingsButton("");
        unitsView.setOnClickListener(v -> {
            metricUnits = !metricUnits;
            prefs.edit().putString("units",
                metricUnits ? "metric" : "us").apply();
            refreshSettingsWidgets();
            fetchWeather();
        });
        // Units rides inside the source card but answers a
        // different question, so it carries its own "?" (v2.90).
        LinearLayout unitsRow = new LinearLayout(this);
        unitsRow.setOrientation(LinearLayout.HORIZONTAL);
        unitsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        uLp.setMargins(0, 0, 8, 0);
        unitsView.setLayoutParams(uLp);
        unitsRow.addView(unitsView);
        unitsRow.addView(defButton("Units",
            "US shows Fahrenheit, mph, and inHg; Metric shows "
            + "Celsius, km/h, and hPa. Until you pick one "
            + "here, the choice follows your location's "
            + "country."));
        sourceCard.addView(unitsRow);
        rightCol.addView(sourceCard);

        // ---- RIGHT: Weather alerts (v2.56) ----
        LinearLayout alertsCard = settingsCard("WEATHER ALERTS",
            "Weather Alerts",
            "When the alert sound is armed, the tone sounds "
            + "once for each new Warning rated Severe or "
            + "Extreme. Watches, advisories, and other "
            + "warnings appear as an on-screen banner only.");
        alertsCardView = alertsCard;
        TextView alertNote = text("Tone: once per new severe Warning. "
            + "Watches/advisories: banner only.", 14, DIM, Typeface.NORMAL);
        alertNote.setShadowLayer(0, 0, 0, 0);
        alertsCard.addView(alertNote);
        alertsCard.addView(spacer(4));
        // Alerts disclaimer (v2.89, Scott's wording): the
        // alerts path is the least-tested part of the app,
        // and Settings says so where the controls live.
        TextView alertDisclaimer = text("Alerts are the "
            + "least-tested part of Stillwatch. Don\u2019t rely "
            + "on it as your only source of weather safety "
            + "information \u2014 feedback is welcomed.",
            14, DIM, Typeface.NORMAL);
        alertDisclaimer.setShadowLayer(0, 0, 0, 0);
        alertsCard.addView(alertDisclaimer);
        alertsCard.addView(spacer(4));
        // Arm and tone-style share a row (v2.87 fit pass): the
        // two are one subject — how the alert sounds.
        LinearLayout armRow = new LinearLayout(this);
        armRow.setOrientation(LinearLayout.HORIZONTAL);
        alertArmView = settingsButton("");
        alertArmView.setOnClickListener(v -> {
            alertArmed = !alertArmed;
            savePrefs();
            refreshSettingsWidgets();
            refreshAlertChip();
        });
        LinearLayout.LayoutParams armLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        armLp.setMargins(0, 0, 4, 0);
        alertArmView.setLayoutParams(armLp);
        armRow.addView(alertArmView);
        // Alert sound choice (v2.84): the Stutter tone or
        // the classic 1050 Hz tone.
        toneStyleView = settingsButton("");
        toneStyleView.setOnClickListener(v -> {
            toneStyle = "stutter".equals(toneStyle) ? "classic" : "stutter";
            savePrefs();
            refreshSettingsWidgets();
        });
        LinearLayout.LayoutParams toneLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        toneLp.setMargins(4, 0, 0, 0);
        toneStyleView.setLayoutParams(toneLp);
        armRow.addView(toneStyleView);
        alertsCard.addView(armRow);
        alertsCard.addView(spacer(4));
        // Sound-state line (v2.89): quiet while the alert
        // tone would be heard; a loud warning when it
        // wouldn't. Text and style are set on every
        // refreshSettingsWidgets() pass.
        alertSoundView = text("", 14, DIM, Typeface.NORMAL);
        alertSoundView.setShadowLayer(0, 0, 0, 0);
        alertsCard.addView(alertSoundView);
        alertsCard.addView(spacer(4));
        Button testTone = settingsButton("Test Alert Sound");
        testTone.setOnClickListener(v -> playAlertTone());
        alertsCard.addView(testTone);
        // County-lookup failure state (v2.86, item 9) lives with
        // the alerts it limits: when the FCC lookup failed,
        // IPAWS is limited to national alerts — Settings says
        // so, with a retry, instead of staying silent.
        countyWarnView = text("", 16, FOOTER_AMBER, Typeface.NORMAL);
        countyWarnView.setShadowLayer(0, 0, 0, 0);
        countyWarnView.setVisibility(View.GONE);
        alertsCard.addView(countyWarnView);
        countyRetryBtn = settingsButton("Retry county lookup");
        countyRetryBtn.setOnClickListener(v -> {
            zipResult.setText("Retrying county lookup\u2026");
            zipResult.setVisibility(View.VISIBLE);
            retryCountyLookup();
        });
        countyRetryBtn.setVisibility(View.GONE);
        alertsCard.addView(countyRetryBtn);
        alertsCard.addView(spacer(10));
        // Recent alerts (v2.85): the "while you were out"
        // record, newest first, latest six on this page.
        TextView recentTitle = text("RECENT ALERTS", 18, ACCENT, TF_MED);
        recentTitle.setLetterSpacing(0.02f);
        recentTitle.setShadowLayer(0, 0, 0, 0);
        alertsCard.addView(recentTitle);
        historyView = text("", 16, FG, Typeface.NORMAL);
        historyView.setShadowLayer(0, 0, 0, 0);
        alertsCard.addView(historyView);
        rightCol.addView(alertsCard);
        // Non-US locations (v2.88): alerts are US-only (NWS /
        // IPAWS), so every control in the alerts card would
        // be dead there. The card hides entirely and this
        // quiet line stands in its place; it returns on its
        // own if the location changes back to a US one. The
        // gating keys off the resolved location's country,
        // never the device's region or IP.
        alertsNonUsCardView = settingsCard("WEATHER ALERTS");
        TextView nonUsNote = text("Weather alerts are available "
            + "for US locations", 15, DIM, Typeface.NORMAL);
        nonUsNote.setShadowLayer(0, 0, 0, 0);
        alertsNonUsCardView.addView(nonUsNote);
        alertsNonUsCardView.setVisibility(View.GONE);
        rightCol.addView(alertsNonUsCardView);

        // ---- RIGHT: Optional details (v2.57) ----
        LinearLayout optCard = settingsCard("OPTIONAL DETAILS");
        // Toggle chips, three across (v2.87 fit pass): the
        // selected color carries the on/off state — the same
        // language as the Display segmented row — so a chip
        // needs only its short name, no ": ON" suffix.
        String[][] optRows = {
            {"optNarrative", "Narrative", "optSunTimes", "Sun times", "optWindGusts", "Wind & gusts"},
            {"optUv", "UV max", "optPrecipAmt", "Precip amt", "optAqi", "Air quality"},
        };
        for (String[] r : optRows) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int j = 0; j < 3; j++) {
                row.addView(optChip(r[j * 2], r[j * 2 + 1]));
            }
            optCard.addView(row);
        }
        LinearLayout lastRow = new LinearLayout(this);
        lastRow.setOrientation(LinearLayout.HORIZONTAL);
        lastRow.addView(optChip("optRadar", "Radar page"));
        lastRow.addView(optChip("optConditions", "Conditions"));
        // The map-style cycler rides as the ninth chip.
        mapStyleView = settingsButton("");
        mapStyleView.setTextSize(15);
        mapStyleView.setOnClickListener(v -> {
            radarStyle = (radarStyle + 1) % 3;
            savePrefs();
            refreshSettingsWidgets();
            if (radarView != null) radarView.setStyle(radarStyle);
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        mlp.setMargins(3, 3, 3, 3);
        mapStyleView.setLayoutParams(mlp);
        lastRow.addView(mapStyleView);
        optCard.addView(lastRow);
        // Last card in the right column (v2.91): height 0 +
        // weight 1, same width and bottom margin as the
        // settingsCard params it replaces, so Optional
        // Details flexes to fill the column and its bottom
        // edge aligns with About's.
        LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1.0f);
        optLp.setMargins(0, 0, 0, 10);
        optCard.setLayoutParams(optLp);
        rightCol.addView(optCard);

        return root;
    }

    /** Geo-IP ZIP suggestion (v2.87): the Portal has no GPS and
     *  no location service an app may read, so the household
     *  public IP is the one signal available. Suggest-and-confirm
     *  only — the banner offers the result and "Use" applies it
     *  through the normal ZIP lookup; nothing is set silently,
     *  because county-accurate alerts depend on the right ZIP. */
    private void detectZip() {
        final int gen = ++detectGen;
        suggestBanner.setVisibility(View.VISIBLE);
        suggestText.setText("Detecting from the network connection\u2026");
        suggestUseBtn.setVisibility(View.GONE);
        new Thread(() -> {
            String zip = "", label = "";
            try {
                JSONObject r = new JSONObject(httpGet("https://ipwho.is/"));
                if (r.optBoolean("success", false)) {
                    String postal = r.optString("postal", "").trim();
                    if (postal.length() == 5
                            && postal.matches("\\d{5}")) {
                        zip = postal;
                        String city = r.optString("city", "");
                        String region = r.optString("region_code", "");
                        label = region.isEmpty() ? city
                            : city + ", " + region;
                    }
                }
            } catch (Exception e) {
                zip = "";
            }
            final String fZip = zip, fLabel = label;
            ui.post(() -> {
                // A newer Detect (or a dismissal followed by a
                // fresh Detect) supersedes this callback
                // (Copilot review fix).
                if (gen != detectGen) return;
                if (!fZip.isEmpty()) {
                    suggestedZip = fZip;
                    suggestText.setText("Looks like " + fLabel
                        + " \u2014 " + fZip);
                    suggestUseBtn.setText("Use " + fZip);
                    suggestUseBtn.setVisibility(View.VISIBLE);
                } else {
                    suggestText.setText("Couldn't detect a ZIP from "
                        + "the network \u2014 enter it with the keypad.");
                    suggestUseBtn.setVisibility(View.GONE);
                }
            });
        }).start();
    }

    /** Reset to defaults (v2.87): erase every saved preference
     *  and the forecast cache, then restart the activity so the
     *  app comes up exactly as a fresh install does. */
    private void resetAll() {
        try {
            prefs.edit().clear().apply();
            java.io.File cf = new java.io.File(
                getFilesDir(), "last-forecast.json");
            if (cf.exists()) cf.delete();
        } catch (Exception ignore) { }
        finish();
        startActivity(new android.content.Intent(this, MainActivity.class));
    }

    private boolean optGet(String key) {
        switch (key) {
            case "optNarrative": return optNarrative;
            case "optSunTimes": return optSunTimes;
            case "optWindGusts": return optWindGusts;
            case "optUv": return optUv;
            case "optPrecipAmt": return optPrecipAmt;
            case "optAqi": return optAqi;
            case "optRadar": return optRadar;
            case "optConditions": return optConditions;
            default: return false;
        }
    }

    private void optSet(String key, boolean v) {
        switch (key) {
            case "optNarrative": optNarrative = v; break;
            case "optSunTimes": optSunTimes = v; break;
            case "optWindGusts": optWindGusts = v; break;
            case "optUv": optUv = v; break;
            case "optPrecipAmt": optPrecipAmt = v; break;
            case "optAqi": optAqi = v; break;
            case "optRadar": optRadar = v; break;
            case "optConditions": optConditions = v; break;
        }
    }

    private View optToggleRow(String key, String label) {
        Button b = settingsButton("");
        b.setTag(label);
        optToggleViews.put(key, b);
        b.setOnClickListener(v -> {
            optSet(key, !optGet(key));
            savePrefs();
            refreshSettingsWidgets();
            refreshOptVisibility();
            refreshPageChrome();
            fetchWeather();
        });
        return b;
    }

    /** One Optional Details chip (v2.87): the toggle button at
     *  chip size and grid margins. */
    private View optChip(String key, String label) {
        View v = optToggleRow(key, label);
        ((Button) v).setTextSize(15);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        lp.setMargins(3, 3, 3, 3);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout timeRow(String label, boolean isStart) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView lab = text(label, 20, FG, Typeface.NORMAL);
        lab.setShadowLayer(0, 0, 0, 0);
        LinearLayout.LayoutParams labLp = new LinearLayout.LayoutParams(
            0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        lab.setLayoutParams(labLp);
        row.addView(lab);
        Button minus = settingsButton("−");
        minus.setOnClickListener(v -> stepTime(isStart, -30));
        row.addView(minus);
        TextView val = text("", 22, FG, TF_MED);
        val.setShadowLayer(0, 0, 0, 0);
        val.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams valLp = new LinearLayout.LayoutParams(
            170, LinearLayout.LayoutParams.WRAP_CONTENT);
        val.setLayoutParams(valLp);
        if (isStart) nightStartView = val; else nightEndView = val;
        row.addView(val);
        Button plus = settingsButton("+");
        plus.setOnClickListener(v -> stepTime(isStart, 30));
        row.addView(plus);
        return row;
    }

    private void stepTime(boolean isStart, int delta) {
        if (isStart) {
            nightStartMin = (nightStartMin + delta + 1440) % 1440;
        } else {
            nightEndMin = (nightEndMin + delta + 1440) % 1440;
        }
        savePrefs();
        refreshSettingsWidgets();
        applyPolicy();
    }

    static String fmtTime(int minutes) {
        int h24 = (minutes / 60) % 24;
        int m = minutes % 60;
        int h = h24 % 12;
        if (h == 0) h = 12;
        return String.format(Locale.US, "%d:%02d %s", h, m, h24 < 12 ? "AM" : "PM");
    }

    private void openSettings() {
        zipBuffer = locZip;
        if (!locationSet) {
            // v2.93: no location yet — manual entry must not hide
            // behind Change (Scott's bug report, Dec 17, 2026).
            // Open with the keypad already up.
            keypadOpen = true;
            keypadSection.setVisibility(View.VISIBLE);
            changeBtn.setText("Cancel");
        } else {
            keypadOpen = false;
            keypadSection.setVisibility(View.GONE);
            changeBtn.setText("Change");
        }
        if (suggestBanner != null) suggestBanner.setVisibility(View.GONE);
        resetArmed = false;
        if (resetBtn != null) resetBtn.setText("Reset to defaults");
        refreshSettingsWidgets();
        settingsPanel.setVisibility(View.VISIBLE);
    }

    private void toggleKeypad() {
        if (keypadOpen) {
            // Cancel: restore the saved ZIP and collapse.
            zipBuffer = locZip;
            collapseKeypad();
        } else {
            keypadOpen = true;
            zipBuffer = locZip;
            keypadSection.setVisibility(View.VISIBLE);
            changeBtn.setText("Cancel");
        }
        refreshSettingsWidgets();
    }

    private void collapseKeypad() {
        keypadOpen = false;
        keypadSection.setVisibility(View.GONE);
        // v2.93: until a location exists, the button names what it
        // actually does — it is the manual entry path.
        changeBtn.setText(locationSet ? "Change" : "Enter ZIP");
    }

    private void refreshSettingsWidgets() {
        if (zipDisplay == null) return;
        // v2.87: the strip's center line is the location itself
        // (or the ZIP being typed while the keypad is open); the
        // status row under the strip carries messages and hides
        // when it has nothing to say.
        if (keypadOpen) {
            zipDisplay.setText("ZIP: " + (zipBuffer.isEmpty() ? "_____" : zipBuffer));
        } else if (locationSet) {
            zipDisplay.setText(placeLabel + " \u00b7 " + locZip);
        } else {
            zipDisplay.setText("No location set");
        }
        zipResult.setText(locationSet
            ? ""
            : "Set your ZIP to begin \u2014 no location has been chosen yet.");
        zipResult.setVisibility(
            zipResult.getText().length() == 0 ? View.GONE : View.VISIBLE);
        if (detectBtn != null) {
            detectBtn.setVisibility(
                locationSet ? View.GONE : View.VISIBLE);
        }
        if (countyWarnView != null) {
            countyWarnView.setText(countyLookupFailed
                ? "County alert lookup failed — civil alerts (IPAWS) "
                    + "are limited to national alerts until this succeeds."
                : "");
            countyWarnView.setVisibility(
                countyLookupFailed ? View.VISIBLE : View.GONE);
        }
        if (countyRetryBtn != null) {
            countyRetryBtn.setVisibility(
                countyLookupFailed ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < displayBtns.length; i++) {
            int val = new int[]{0, 5, 15, 30}[i];
            styleSelected(displayBtns[i], displayDimMin == val);
        }
        ((Button) nightToggleView).setText(nightEnabled ? "Night mode: ON" : "Night mode: OFF");
        styleSelected(nightToggleView, nightEnabled);
        nightStartView.setText(fmtTime(nightStartMin));
        nightEndView.setText(fmtTime(nightEndMin));
        for (java.util.Map.Entry<String, View> e : optToggleViews.entrySet()) {
            Button b = (Button) e.getValue();
            boolean on = optGet(e.getKey());
            // Chips (v2.87 fit pass): the name alone; the
            // selected color is the state.
            b.setText(String.valueOf(b.getTag()));
            styleSelected(b, on);
        }
        if (alertArmView != null) {
            alertArmView.setText("NWS alert sound: "
                + (alertArmed ? "ARMED" : "DISARMED"));
            styleSelected(alertArmView, alertArmed);
        }
        if (toneStyleView != null) {
            toneStyleView.setText("Alert sound: "
                + ("classic".equals(toneStyle) ? "Classic (1050 Hz)" : "Stutter"));
            styleSelected(toneStyleView, false);
        }
        if (unitsView != null) {
            unitsView.setText("Units: "
                + (metricUnits ? "Metric (\u00b0C, km/h)" : "US (\u00b0F, mph)"));
            styleSelected(unitsView, false);
        }
        if (oppositeSkiesView != null) {
            boolean on = oppositeSkiesEffective();
            // Stateful label (v2.89): "ACTIVE NOW" separates
            // a swap that is on screen at this moment from
            // one that is merely armed — on-but-idle (night,
            // summer default aside, sunny weather) must not
            // read as broken.
            oppositeSkiesView.setText("Opposite Skies: "
                + (!on ? "OFF"
                    : oppositeSkiesActive
                        ? "ON \u2014 ACTIVE NOW" : "ON"));
            styleSelected(oppositeSkiesView, on);
        }
        if (alertSoundView != null) {
            String off = alertSoundOffReason();
            if (off == null) {
                // Audible: the line stays quiet.
                alertSoundView.setText("Sound: on");
                alertSoundView.setTextColor(DIM);
                alertSoundView.setTypeface(
                    Typeface.create("sans-serif", Typeface.NORMAL));
            } else {
                // Inaudible: the card's strongest text style,
                // with the cause named.
                alertSoundView.setText("SOUND: OFF \u2014 YOU "
                    + "WON'T HEAR ALERTS ("
                    + off.toUpperCase(Locale.US) + ")");
                alertSoundView.setTextColor(FG);
                alertSoundView.setTypeface(TF_MED);
            }
        }
        if (alertsCardView != null) {
            boolean us = "US".equals(countryCode);
            alertsCardView.setVisibility(us ? View.VISIBLE : View.GONE);
            alertsNonUsCardView.setVisibility(us ? View.GONE : View.VISIBLE);
        }
        if (sourceView != null) {
            sourceView.setText("Weather source: "
                + ("auto".equals(forecastSource) ? "Auto"
                    : "openmeteo".equals(forecastSource) ? "Open-Meteo" : "NWS"));
            styleSelected(sourceView, false);
        }
        if (historyView != null) {
            if (alertHistory.length() == 0) {
                historyView.setText("No alerts recorded yet.");
            } else {
                // Latest three on the Settings page (v2.87
                // fit pass): the two-column layout has no room
                // for all twenty, and the count line says so
                // rather than letting the list silently
                // truncate.
                StringBuilder hb = new StringBuilder();
                SimpleDateFormat hf = new SimpleDateFormat(
                    "MMM d, h:mm a", Locale.US);
                int shown = Math.min(3, alertHistory.length());
                for (int i = 0; i < shown; i++) {
                    JSONObject e = alertHistory.optJSONObject(i);
                    if (e == null) continue;
                    if (hb.length() > 0) hb.append("\n");
                    hb.append(hf.format(new Date(e.optLong("seen", 0))));
                    hb.append(" — ").append(e.optString("event", "Alert"));
                    hb.append(" · ").append(e.optString("source", "NWS"));
                    hb.append(e.optBoolean("toned", false)
                        ? " · tone sounded" : " · banner only");
                }
                if (alertHistory.length() > shown) {
                    hb.append("\n\u2026and ")
                        .append(alertHistory.length() - shown)
                        .append(" earlier");
                }
                historyView.setText(hb.toString());
            }
        }
        if (mapStyleView != null) {
            mapStyleView.setText("Map: "
                + new String[]{"Dark", "Color", "Satellite"}[radarStyle]);
            styleSelected(mapStyleView, false);
        }
    }

    private void lookupZip() {
        if (zipBuffer.length() != 5) {
            zipResult.setText("Enter all 5 digits of the ZIP code.");
        zipResult.setVisibility(View.VISIBLE);
            return;
        }
        final String zip = zipBuffer;
        zipResult.setText("Looking up " + zip + "…");
        zipResult.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String label = null, tz = "", country = "US";
            double la = 0, lo = 0;
            try {
                // Open-Meteo geocoding: one call returns coords, name, timezone.
                String u = "https://geocoding-api.open-meteo.com/v1/search?name="
                    + zip + "&count=1&language=en&format=json";
                JSONObject root = new JSONObject(httpGet(u));
                JSONArray results = root.getJSONArray("results");
                JSONObject r = results.getJSONObject(0);
                la = r.getDouble("latitude");
                lo = r.getDouble("longitude");
                String name = r.optString("name", zip);
                String admin = r.optString("admin1", "");
                label = admin.isEmpty() ? name : name + ", " + admin;
                tz = r.optString("timezone", "");
                // Open-Meteo geocoding carries the country
                // (v2.88); the Zippopotam fallback below is
                // US-only, so its path leaves the "US" default.
                String cc = r.optString("country_code", "");
                country = cc.isEmpty() ? "US" : cc.toUpperCase(Locale.US);
            } catch (Exception e1) {
                try {
                    // Fallback: Zippopotam (coords + place name; timezone auto).
                    JSONObject root = new JSONObject(
                        httpGet("https://api.zippopotam.us/us/" + zip));
                    JSONObject p = root.getJSONArray("places").getJSONObject(0);
                    la = Double.parseDouble(p.getString("latitude"));
                    lo = Double.parseDouble(p.getString("longitude"));
                    label = p.getString("place name") + ", "
                        + p.getString("state abbreviation");
                    tz = "";
                } catch (Exception e2) {
                    label = null;
                }
            }
            // County SAME geocode for the IPAWS county filter
            // (v2.81): FCC census block lookup from the coords.
            String same = null;
            if (label != null) {
                try {
                    JSONObject fcc = new JSONObject(httpGetCounty(String.format(Locale.US,
                        "https://geo.fcc.gov/api/census/block/find?latitude=%.4f&longitude=%.4f&censusYear=2020&format=json",
                        la, lo)));
                    String f = fcc.getJSONObject("County").getString("FIPS");
                    if (f.length() == 5) same = "0" + f;
                } catch (Exception e3) {
                    same = null;
                }
            }
            final String fSame = same;
            final String fLabel = label, fTz = tz, fCountry = country;
            final double fLa = la, fLo = lo;
            ui.post(() -> {
                if (fLabel == null) {
                    // Honest failure wording (v2.86, item 9):
                    // both geocoders failing is a connection
                    // problem until proven otherwise — the old
                    // text blamed the user's ZIP for it.
                    zipResult.setText("Couldn't reach the location "
                        + "service — check the connection and retry.");
                    zipResult.setVisibility(View.VISIBLE);
                } else {
                    placeLabel = fLabel;
                    locLat = fLa;
                    locLon = fLo;
                    locTz = fTz;
                    locZip = zip;
                    locationSet = true;
                    // The county belongs to the NEW ZIP or to
                    // none: a failed FCC lookup clears it (and
                    // raises the Settings flag) rather than
                    // silently keeping the old ZIP's county
                    // (v2.86, item 9).
                    countySame = fSame != null ? fSame : "";
                    countyLookupFailed = fSame == null;
                    countryCode = fCountry;
                    // The units default follows the new
                    // location's geography (v2.88) — unless
                    // the user has picked units in Settings,
                    // which always wins.
                    if (!prefs.contains("units")) {
                        metricUnits = !"US".equals(countryCode);
                    }
                    if (countyLookupFailed) {
                        Log.w("PortalWeather", "county lookup failed at "
                            + "ZIP setup — IPAWS county filter unset, "
                            + "flagged in Settings");
                    }
                    savePrefs();
                    // New location: the cached forecast and its
                    // timestamp belong to the old place — drop
                    // both so a cold start never renders or ages
                    // the previous ZIP's weather (review fix).
                    lastForecastOkMs = 0;
                    lastSourceLabel = "Open-Meteo";
                    currentDataNws = false;
                    crossNote = "";
                    // The old place's failure/display state
                    // goes too (review fix): a stale fail
                    // count would skip the new place's backoff
                    // retries, a stale display error would
                    // headline its footer, and its AQI / sun /
                    // summary strings would wear the new
                    // place's name until the next success.
                    weatherFailCount = 0;
                    ui.removeCallbacks(weatherRetry);
                    displayError = false;
                    aqiNow = -1;
                    aqiFetchedAt = 0;
                    lastTempCond = "";
                    sunText = "";
                    freezeTonight = false;
                    saveFetchPrefs();
                    refreshStaleFooter();
                    try {
                        java.io.File cf = new java.io.File(
                            getFilesDir(), "last-forecast.json");
                        if (cf.exists()) cf.delete();
                    } catch (Exception ignore) { }
                    // New location: re-baseline alerts so warnings
                    // already in progress there show silently.
                    alertBaselineDone = false;
                    nwsBaselineDone = false;
                    ipawsBaselineDone = false;
                    soundedAlertIds.clear();
                    // The per-source alert caches and the
                    // outage state belong to the OLD location
                    // (adversarial-review fix): a both-sources-
                    // down first poll for the new ZIP must find
                    // them empty, exactly like a fresh install —
                    // never process the old ZIP's alerts under
                    // the new one, and never let doing so
                    // consume the new location's silent
                    // baseline (a pre-existing warning there
                    // would then blast the tone on recovery).
                    lastNwsFeatures = null;
                    lastIpawsFeatures = null;
                    activeAlerts.clear();
                    ackedAlertIds.clear();
                    lastAlertsOkMs = 0;
                    alertsDown = false;
                    alertsPartial = false;
                    alertFailCount = 0;
                    ui.removeCallbacks(alertRetry);
                    saveFetchPrefs();
                    saveAlertPrefs();
                    updateAlertBanner();
                    refreshAlertChip();
                    // The face has no data for the new place
                    // yet (review fix): the designed no-data
                    // face replaces the old city's weather —
                    // leaving it on screen under the new
                    // city's name was the dishonest state.
                    hasRenderedData = false;
                    firstCycleDone = false;
                    forecastDown = false;
                    enterNoDataFace();
                    updateOfflineUi();
                    // Supersede any in-flight forecast fetch
                    // and start the new place's at once
                    // (Copilot confirmation fix): the fetch
                    // commit post keys on fetchGen, and
                    // without the bump an old-location result
                    // landing after this apply would exit the
                    // no-data face and render the WRONG city.
                    fetchGen++;
                    fetchWeather();
                    fetchAlerts();
                    if (radarView != null) radarView.setLocation(locLat, locLon);
                    collapseKeypad();
                    refreshSettingsWidgets();
                    zipResult.setText("Location set: " + fLabel);
                    zipResult.setVisibility(View.VISIBLE);
                    // If the setup county attempt failed, the
                    // patient background retry chain starts now
                    // (v2.87) instead of waiting for a launch, a
                    // recovery, or a human at the Retry button.
                    if (countyLookupFailed) retryCountyLookup();
                }
            });
        }).start();
    }

    /** County-lookup retry (v2.86, item 9): re-runs the FCC
     *  census lookup for the current coordinates. Called from
     *  the Settings retry button, at launch when the failure
     *  flag is persisted, and on connectivity recovery. */
    private void retryCountyLookup() {
        if (!locationSet) return;
        // In-flight guard (review fix): the launch retry,
        // the recovery retry, and a Settings button mash
        // must not fan out duplicate FCC lookups.
        if (countyRetryInFlight) return;
        synchronized (this) {
            if (countyRetryInFlight) return;
            countyRetryInFlight = true;
        }
        // Capture the coordinates this retry is FOR: if the
        // user changes ZIP while it is in flight, its result
        // must not land on the new location (Copilot review
        // fix — the wrong-county failure item 9 exists to
        // prevent).
        final double la = locLat, lo = locLon;
        new Thread(() -> {
            String same = null;
            Exception err = null;
            // Patient retries (v2.87): the FCC endpoint is slow
            // and occasionally unresponsive; three attempts with
            // a pause between them, all inside this worker, so a
            // single slow response no longer strands the county
            // until a human notices the Settings warning.
            for (int attempt = 1; attempt <= 3 && same == null; attempt++) {
                if (attempt > 1) {
                    try {
                        Thread.sleep(5000);
                    } catch (InterruptedException ie) {
                        break;
                    }
                }
                try {
                    JSONObject fcc = new JSONObject(httpGetCounty(String.format(Locale.US,
                        "https://geo.fcc.gov/api/census/block/find?latitude=%.4f&longitude=%.4f&censusYear=2020&format=json",
                        la, lo)));
                    String f = fcc.getJSONObject("County").getString("FIPS");
                    if (f.length() == 5) same = "0" + f;
                } catch (Exception e) {
                    err = e;
                }
            }
            final String fSame = same;
            final Exception fErr = err;
            // ONE completion post for every outcome (review
            // fix): it clears the in-flight flag on the UI
            // thread FIRST, then handles supersede — if the
            // location moved mid-flight and the new place
            // still needs its county, chain a fresh retry
            // for it instead of silently dropping the
            // request (the Settings button had already told
            // the user "Retrying…").
            ui.post(() -> {
                synchronized (MainActivity.this) {
                    countyRetryInFlight = false;
                }
                if (la != locLat || lo != locLon) {
                    Log.i("PortalWeather", "county retry superseded "
                        + "by location change — dropped");
                    if (countyLookupFailed) retryCountyLookup();
                    refreshSettingsWidgets();
                    return;
                }
                if (fSame != null) {
                    // The coordinate re-check and the write
                    // are serialized against ZIP-apply on
                    // this thread — no window for a stale
                    // county to land after a ZIP change
                    // (Copilot review fix).
                    countySame = fSame;
                    countyLookupFailed = false;
                    savePrefs();
                    Log.i("PortalWeather", "county lookup retry ok");
                    refreshSettingsWidgets();
                    if (zipResult != null) {
                        zipResult.setText("County alert lookup restored.");
                        zipResult.setVisibility(View.VISIBLE);
                    }
                    // Poll now with the county in hand
                    // instead of leaving IPAWS county-blind
                    // until the next 5-minute tick (review
                    // fix).
                    fetchAlerts();
                } else {
                    Log.w("PortalWeather", "county lookup retry failed: "
                        + (fErr != null
                            ? fErr.getClass().getSimpleName()
                            : "bad data"));
                    refreshSettingsWidgets();
                }
            });
        }).start();
    }

    /** An HTTP error status, carried as its own type so the
     *  fetch layer can classify it (item 4) instead of seeing
     *  the same opaque throw as a dead network. */
    private static class HttpStatusException extends Exception {
        final int code;
        HttpStatusException(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }

    /** The fetch succeeded at the transport level but the
     *  payload was unusable (item 4's BAD_DATA class). */
    private static class BadDataException extends Exception {
        BadDataException(String msg) { super(msg); }
    }

    private static int classifyError(Exception e) {
        if (e instanceof HttpStatusException) return FETCH_HTTP;
        if (e instanceof BadDataException
                || e instanceof org.json.JSONException
                // A 200 response whose XML will not parse is
                // bad data, not a dead network (review fix).
                || e instanceof org.xml.sax.SAXException) {
            return FETCH_BAD_DATA;
        }
        return FETCH_UNREACHABLE;
    }

    private static String fetchResultName(int r) {
        switch (r) {
            case FETCH_OK: return "OK";
            case FETCH_HTTP: return "HTTP_ERROR";
            case FETCH_UNREACHABLE: return "UNREACHABLE";
            case FETCH_BAD_DATA: return "BAD_DATA";
            default: return "NONE";
        }
    }

    /** Per-fetch bookkeeping (item 4): every source records
     *  its last result, and failures keep a timestamp beside
     *  the existing success timestamps. Pure record + log;
     *  the behavior built on it lives in the fetch callers. */
    private void recordFetch(String source, int result, Exception err) {
        long now = System.currentTimeMillis();
        switch (source) {
            case "openmeteo":
                omResult = result;
                if (result != FETCH_OK) omFailMs = now;
                break;
            case "nwsfc":
                nwsFcResult = result;
                if (result != FETCH_OK) nwsFcFailMs = now;
                break;
            case "nwsalert":
                nwsAlertResult = result;
                if (result != FETCH_OK) nwsAlertFailMs = now;
                break;
            case "ipaws":
                ipawsResult = result;
                if (result != FETCH_OK) ipawsFailMs = now;
                break;
            default: break;
        }
        int http = (err instanceof HttpStatusException)
            ? ((HttpStatusException) err).code : 0;
        Log.i("PortalWeather", "fetchResult source=" + source
            + " result=" + fetchResultName(result)
            + (http > 0 ? " http=" + http : "")
            + (result == FETCH_OK ? "" : " at=" + now));
    }

    private static String httpGet(String url) throws Exception {
        return httpGet(url, 10000, 10000);
    }

    /** The FCC census endpoint is slow — it took 10.2 s to answer
     *  a live test on Dec 11, 2026, right at the standard 10 s
     *  read timeout, which is why the Mini's first county lookup
     *  failed. County calls get patient timeouts (v2.87). */
    private static String httpGetCounty(String url) throws Exception {
        return httpGet(url, 20000, 45000);
    }

    private static String httpGet(String url, int connectMs, int readMs)
            throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setRequestProperty("User-Agent", "StillwatchWX/2.94");
        StringBuilder sb = new StringBuilder();
        try {
            int rc = c.getResponseCode();
            // The status throw lives inside the try (review
            // fix): thrown before it, every HTTP error leaked
            // the connection — during an upstream outage,
            // exactly when errors are frequent.
            if (rc < 200 || rc >= 300) throw new HttpStatusException(rc);
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                String line;
                while ((line = r.readLine()) != null) {
                    // Keep the newline: stripping it can fuse XML
                    // tokens in the CAP feed and merges words in
                    // alert text (adversarial-review fix). The size
                    // cap bounds memory on a hostile or broken
                    // upstream.
                    sb.append(line).append('\n');
                    if (sb.length() > 8 * 1024 * 1024) {
                        throw new java.io.IOException("response too large");
                    }
                }
            }
        } finally {
            c.disconnect();
        }
        return sb.toString();
    }

    /** A text view with a fixed pixel width, for structured columns. */
    private TextView fixedText(int sp, int color, int style, int widthPx) {
        TextView t = text("", sp, color, style);
        t.setLayoutParams(new LinearLayout.LayoutParams(
            widthPx, LinearLayout.LayoutParams.WRAP_CONTENT));
        t.setSingleLine(true);
        return t;
    }

    private TextView text(String s, int sp, int color, int style) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", style));
        // Tabular figures (guide §6): numerals keep fixed width, so
        // clocks and columns never jitter as digits change.
        t.setFontFeatureSettings("tnum");
        t.setGravity(Gravity.START);
        t.setShadowLayer(6, 0, 2, Color.argb(200, 0, 0, 0));
        return t;
    }

    // Light-weight hierarchy (v2.22, Scott's Apple Weather reference):
    // hairline thin for the big numerals, medium at most for labels,
    // regular for everything else. No bold on the faces.
    private static final Typeface TF_THIN =
        Typeface.create("sans-serif-thin", Typeface.NORMAL);
    private static final Typeface TF_LIGHT =
        Typeface.create("sans-serif-light", Typeface.NORMAL);
    private static final Typeface TF_MED =
        Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private TextView text(String s, int sp, int color, Typeface tf) {
        TextView t = text(s, sp, color, Typeface.NORMAL);
        t.setTypeface(tf);
        return t;
    }

    /** Background photo key for a WMO code + day flag. Every condition has
     *  a night variant (night set added Dec 6, 2026, Scott's request). */
    static String bgFor(int code, boolean day) {
        switch (code) {
            case 0: case 1: return day ? "clear-day" : "clear-night";
            case 2: return day ? "partly" : "partly-night";
            case 3: return day ? "overcast" : "overcast-night";
            case 45: case 48: return day ? "fog" : "fog-night";
            case 51: case 53: case 55: case 56: case 57: return day ? "drizzle" : "drizzle-night";
            case 71: case 73: case 75: case 77: case 85: case 86: return day ? "snow" : "snow-night";
            case 95: case 96: case 99: return day ? "storm" : "storm-night";
            default: return day ? "rain" : "rain-night";
        }
    }

    /** Dreary conditions for Opposite Skies (v2.89), by WMO
     *  code: the grey, wet set — cloudy, fog, drizzle, rain
     *  (including showers) and snow. Storm is NOT in the
     *  set: it is dramatic rather than dreary, so it keeps
     *  its mirrored photo. */
    static boolean isDreary(int code) {
        switch (code) {
            case 2: case 3:                    // partly cloudy, overcast
            case 45: case 48:                  // fog
            case 51: case 53: case 55:         // drizzle
            case 56: case 57:                  // icy drizzle
            case 61: case 63: case 65:         // rain
            case 66: case 67:                  // icy rain
            case 80: case 81: case 82:         // showers
            case 71: case 73: case 75: case 77: // snow
            case 85: case 86:                  // snow showers
                return true;
            default: return false;
        }
    }

    /** Local winter for the Opposite Skies seasonal default
     *  (v2.89): November 1 through the end of February. */
    static boolean isLocalWinter(Calendar cal) {
        int m = cal.get(Calendar.MONTH);
        return m == Calendar.NOVEMBER || m == Calendar.DECEMBER
            || m == Calendar.JANUARY || m == Calendar.FEBRUARY;
    }

    /** The Opposite Skies clock window (v2.89, Scott): fixed
     *  hours, 7:00 AM to 7:00 PM device local time —
     *  deliberately NOT the sunrise/sunset period and NOT
     *  the Night Mode window. */
    static boolean inOppositeSkiesWindow(Calendar cal) {
        int mins = cal.get(Calendar.HOUR_OF_DAY) * 60
            + cal.get(Calendar.MINUTE);
        return mins >= 7 * 60 && mins < 19 * 60;
    }

    /** Opposite Skies effective state (v2.89): the saved
     *  toggle choice when one exists, otherwise the seasonal
     *  default. Mirrors the units pref semantics. */
    private boolean oppositeSkiesEffective() {
        if (prefs != null && prefs.contains("oppositeSkies")) {
            return prefs.getBoolean("oppositeSkies", false);
        }
        return isLocalWinter(Calendar.getInstance());
    }

    /** Which warm backdrop Opposite Skies shows (v2.89):
     *  alternates between the two bundled beach photos by
     *  day of year — the view changes day to day but stays
     *  put within a day. */
    static String oppositeSkiesBg(Calendar cal) {
        return (cal.get(Calendar.DAY_OF_YEAR) % 2 == 0)
            ? "beach" : "beach2";
    }

    /**
     * Holiday background key for a date, or null on ordinary days.
     * Holidays take over the background for the day (Scott, Dec 6, 2026).
     * month is 1-12; dayOfWeek uses Calendar constants (SUNDAY=1..SATURDAY=7).
     */
    static String holidayFor(int year, int month, int day, int dayOfWeek) {
        if (month == 1 && day == 1) return "newyear";
        if (month == 12 && day == 31) return "newyear";
        if (month == 2 && day == 14) return "valentines";
        if (month == 3 && day == 17) return "stpatricks";
        if (month == 7 && day == 4) return "july4";
        if (month == 10 && day == 31) return "halloween";
        // Christmas runs the whole week (Scott, Dec 6, 2026).
        if (month == 12 && day >= 20 && day <= 26) return "christmas";
        // Mother's Day: second Sunday of May. Father's Day: third Sunday of June.
        if (month == 5 && dayOfWeek == Calendar.SUNDAY && day >= 8 && day <= 14)
            return "mothersday";
        if (month == 6 && dayOfWeek == Calendar.SUNDAY && day >= 15 && day <= 21)
            return "fathersday";
        // Thanksgiving: fourth Thursday of November.
        if (month == 11 && dayOfWeek == Calendar.THURSDAY && day >= 22 && day <= 28)
            return "thanksgiving";
        // Easter Sunday (Gregorian computus).
        int a = year % 19, b = year / 100, c = year % 100;
        int d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4, k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int easterMonth = (h + l - 7 * m + 114) / 31;
        int easterDay = ((h + l - 7 * m + 114) % 31) + 1;
        if (month == easterMonth && day == easterDay) return "easter";
        return null;
    }

    static String creditFor(String bg) {
        switch (bg) {
            case "clear-day":   return "Photo: kosun · CC BY-SA · via Openverse";
            case "clear-night": return "Photo: ESO/Y. Beletsky · CC BY · via Openverse";
            case "partly":      return "Photo: shirishpoudel07 · CC0 · via Openverse";
            case "overcast":    return "Photo: Provko · CC BY-SA · via Openverse";
            case "drizzle":     return "Photo: Gabriele Diwald · CC0 · via Openverse";
            case "rain":        return "Photo: Ian Livesey · CC0 · via Openverse";
            case "storm":       return "Photo: Bidgee · CC BY-SA · via Openverse";
            case "snow":        return "Photo: Elliott Chau · CC0 · via Openverse";
            case "fog":         return "Photo: Bonnie Moreland · CC0 · via Openverse";
            case "partly-night":   return "Photo: Rawpixel · CC0 · via Openverse";
            case "overcast-night": return "Photo: Patrick Fore · CC0 · via Openverse";
            case "drizzle-night":  return "Photo: Rawpixel · CC0 · via Openverse";
            case "rain-night":     return "Photo: Mary · CC0 · via Openverse";
            case "storm-night":    return "Photo: Rawpixel · CC0 · via Openverse";
            case "snow-night":     return "Photo: Teddy Kelley · CC0 · via Openverse";
            case "fog-night":      return "Photo: Aleks Dahlberg · CC0 · via Openverse";
            case "christmas":    return "Photo: Rawpixel · CC0 · via Openverse";
            case "newyear":      return "Photo: Adam Whitlock · CC0 · via Openverse";
            case "halloween":    return "Photo: Jonathan Desrosiers · CC0 · via Openverse";
            case "july4":        return "Photo: Travel Photographer · CC0 · via Openverse";
            case "valentines":   return "Photo: Element5 Digital · CC0 · via Openverse";
            case "stpatricks":   return "Photo: Y. Jauregui-Sánchez · CC BY-SA · via Openverse";
            case "easter":       return "Photo: Bonnie Moreland · CC0 · via Openverse";
            case "thanksgiving": return "Photo: Bonnie Moreland · CC0 · via Openverse";
            case "mothersday":   return "Photo: Free Nature Stock · CC0 · via Openverse";
            case "fathersday":   return "Photo: Rok B · CC BY-SA · via Openverse";
            case "beach":        return "Photo: KevinMena · CC0 · via Openverse";
            case "beach2":       return "Photo: Matheenfaiz · CC BY-SA · via Openverse";
            default:            return "";
        }
    }

    private TextView centered(TextView t) {
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private View spacer(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, h));
        return v;
    }

    static String compass(double deg) {
        String[] pts = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        return pts[(int) Math.round(((deg % 360) / 45.0)) % 8];
    }

    static String fmtIsoTime(String iso) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US).parse(iso);
            return new SimpleDateFormat("h:mm a", Locale.US).format(d);
        } catch (Exception e) { return iso; }
    }

    static String fmtAmt(double inches) {
        String t = String.format(Locale.US, "%.2f", inches);
        if (t.contains(".")) t = t.replaceAll("0+$", "").replaceAll("\\.$", ".0");
        return t;
    }

    /** One-line story of the day (v2.57): precip timing first, then
     *  the high and any real wind — Apple Weather's sentence, from
     *  data already on hand. */
    private String composeNarrative(JSONObject root, int start) {
        try {
            JSONObject hourly = root.getJSONObject("hourly");
            JSONArray hTime = hourly.getJSONArray("time");
            JSONArray hTemp = hourly.getJSONArray("temperature_2m");
            JSONArray hCode = hourly.getJSONArray("weather_code");
            JSONArray hPop = hourly.getJSONArray("precipitation_probability");
            JSONArray hWind = hourly.getJSONArray("wind_speed_10m");
            SimpleDateFormat inFmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
            SimpleDateFormat outFmt = new SimpleDateFormat("h a", Locale.US);
            String event = null;
            int curPop = (start < hPop.length() && !hPop.isNull(start)) ? hPop.getInt(start) : 0;
            if (curPop >= 40) {
                for (int i = start + 1; i < Math.min(start + 14, hPop.length()); i++) {
                    int p = hPop.isNull(i) ? 0 : hPop.getInt(i);
                    if (p < 20) {
                        event = precipWord(hCode.getInt(start)) + " tapering off by "
                            + outFmt.format(inFmt.parse(hTime.getString(i)));
                        break;
                    }
                }
                if (event == null) event = precipWord(hCode.getInt(start)) + " continuing";
            } else {
                for (int i = start + 1; i < Math.min(start + 13, hPop.length()); i++) {
                    int p = hPop.isNull(i) ? 0 : hPop.getInt(i);
                    if (p >= 40) {
                        event = precipWord(hCode.getInt(i)) + " likely starting around "
                            + outFmt.format(inFmt.parse(hTime.getString(i)));
                        break;
                    }
                }
            }
            // Today's high (the DAILY max — the hourly max from now
            // on misses a high that already happened) and when it
            // occurs, plus the day's remaining peak wind.
            Calendar now = Calendar.getInstance();
            double hi = root.getJSONObject("daily")
                .getJSONArray("temperature_2m_max").getDouble(0);
            String hiAt = null; double peakWind = 0;
            double bestDiff = 1e9;
            for (int i = 0; i < hTemp.length(); i++) {
                Date d = inFmt.parse(hTime.getString(i));
                Calendar c = Calendar.getInstance(); c.setTime(d);
                if (c.get(Calendar.DAY_OF_YEAR) != now.get(Calendar.DAY_OF_YEAR)) {
                    if (i > start) break; else continue;
                }
                double diff = Math.abs(hTemp.getDouble(i) - hi);
                if (diff < bestDiff) { bestDiff = diff; hiAt = outFmt.format(d); }
                if (i >= start && !hWind.isNull(i)) {
                    peakWind = Math.max(peakWind, hWind.getDouble(i));
                }
            }
            java.util.ArrayList<String> parts = new java.util.ArrayList<>();
            if (event != null) parts.add(event);
            if (hiAt != null) parts.add("High " + Math.round(hi) + "° at " + hiAt);
            if (peakWind >= 18) parts.add("peak wind " + Math.round(peakWind) + " " + windUnit());
            return android.text.TextUtils.join(" · ", parts);
        } catch (Exception e) { return ""; }
    }

    static String precipWord(int code) {
        if (code >= 95) return "Storms";
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return "Snow";
        if (code >= 51 && code <= 57) return "Drizzle";
        return "Rain";
    }

    /** Diagnostic (v2.78): exact left-column geometry, logged
     *  after layout settles, so fit fixes are computed from
     *  measured pixels instead of estimates. */
    private void logLayoutHeights() {
        if (leftCol == null || detailView == null) return;
        leftCol.post(() -> {
            StringBuilder sb = new StringBuilder("layoutHeights");
            sb.append(" leftCol=").append(leftCol.getHeight());
            sb.append(" clock=").append(clockView.getHeight());
            sb.append(" date=").append(dateView.getHeight());
            sb.append(" spacer=").append(dateTempSpacer.getHeight());
            sb.append(" temp=").append(tempView.getHeight());
            sb.append(" cond=").append(condView.getHeight());
            sb.append(" detail=").append(detailView.getHeight());
            android.text.Layout dl = detailView.getLayout();
            if (dl != null) {
                sb.append(" detailLines=").append(dl.getLineCount());
                if (dl.getLineCount() > 0)
                    sb.append(" detailLastBottom=").append(dl.getLineBottom(dl.getLineCount() - 1));
            }
            sb.append(" detailTextSize=").append(detailView.getTextSize());
            if (alertChipView != null) sb.append(" chip=").append(alertChipView.getHeight());
            Log.i("PortalWeather", sb.toString());
        });
    }

    /** Auto-fit the detail block (v2.79, Scott): choose the
     *  largest size in 13–22sp whose wrapped text (at most 2
     *  lines) fits the height the clock box actually leaves
     *  for it — computed with a real text measurement against
     *  measured sibling heights, never estimated. Short
     *  content grows; long content shrinks; it never
     *  truncates. Day face only. */
    private void fitDetailText() {
        if (detailView == null || nightFaceOn) return;
        detailView.post(() -> {
            if (nightFaceOn || detailView == null || leftCol == null) return;
            if (detailView.getWidth() == 0 || leftCol.getHeight() == 0) return;
            String text = detailView.getText().toString();
            if (text.isEmpty()) return;
            int avail = leftCol.getHeight()
                - leftCol.getPaddingTop() - leftCol.getPaddingBottom()
                - clockView.getHeight() - dateView.getHeight()
                - dateTempSpacer.getHeight() - tempView.getHeight()
                - condView.getHeight();
            int width = detailView.getWidth()
                - detailView.getPaddingLeft() - detailView.getPaddingRight();
            if (avail <= 0 || width <= 0) return;
            float scaled = getResources().getDisplayMetrics().scaledDensity;
            android.text.TextPaint paint =
                new android.text.TextPaint(detailView.getPaint());
            float chosen = 13f;
            for (float sp = 22f; sp >= 13f; sp -= 0.5f) {
                paint.setTextSize(sp * scaled);
                android.text.StaticLayout sl = android.text.StaticLayout.Builder
                    .obtain(text, 0, text.length(), paint, width)
                    .setLineSpacing(0, 0.92f)
                    .setIncludePad(false)
                    .setMaxLines(2)
                    .build();
                if (sl.getHeight() <= avail) { chosen = sp; break; }
            }
            detailView.setTextSize(chosen);
            Log.i("PortalWeather", "fitDetail avail=" + avail
                + " chosen=" + chosen);
        });
    }

    private void refreshOptVisibility() {
        boolean day = !nightFaceOn;
        if (sunView != null) {
            android.text.SpannableStringBuilder sb =
                new android.text.SpannableStringBuilder();
            if (optSunTimes && day && sunText.length() > 0) sb.append(sunText);
            if (optAqi && day && aqiNow >= 0 && !currentDataNws) {
                String band; int color;
                if (aqiNow <= 50) { band = "Good"; color = 0xFF7ED491; }
                else if (aqiNow <= 100) { band = "Moderate"; color = 0xFFFFD94D; }
                else if (aqiNow <= 150) { band = "Unhealthy for some"; color = 0xFFFF9F43; }
                else if (aqiNow <= 200) { band = "Unhealthy"; color = 0xFFFF6B5E; }
                else { band = "Very unhealthy"; color = 0xFFC77DFF; }
                if (sb.length() > 0) sb.append(" · ");
                int dotAt = sb.length();
                sb.append("● AQI " + aqiNow + " · " + band);
                sb.setSpan(new android.text.style.ForegroundColorSpan(color),
                    dotAt, dotAt + 1,
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            sunView.setText(sb);
            sunView.setVisibility(sb.length() > 0 ? View.VISIBLE : View.GONE);
        }
        boolean narShow = narrativeView != null
            && (optNarrative || freezeTonight || narrativeForced) && day
            && narrativeView.getText().length() > 0;
        if (narrativeView != null) narrativeView.setVisibility(
            narShow ? View.VISIBLE : View.GONE);
        if (bandRow != null) {
            boolean sunShow = sunView != null
                && sunView.getVisibility() == View.VISIBLE;
            // The band row stays hidden while the no-data
            // face owns the screen (review fix).
            bandRow.setVisibility((sunShow || narShow) && !noDataFace
                ? View.VISIBLE : View.GONE);
        }
        fitDetailText();
    }

    /** Page switching (v2.58; layout revised v2.60, Scott):
     *  page 0 is the home face, page 1 swaps NEXT HOURS for
     *  the radar in the same slot; the clock column, the band,
     *  and the 7-day never move. */
    private void goPage(int n) {
        if (n == 1 && (!optRadar || nightFaceOn)) n = 0;
        // No paging while the no-data face owns the screen,
        // and its hidden right column stays hidden (review
        // fix: goPage(0) was re-showing the empty panels).
        if (noDataFace) n = 0;
        page = n;
        boolean radar = n == 1;
        if (rightCol != null) rightCol.setVisibility(radar || noDataFace ? View.GONE : View.VISIBLE);
        if (radarView != null) {
            radarView.setVisibility(radar ? View.VISIBLE : View.GONE);
            if (radar) {
                radarView.setLocation(locLat, locLon);
                radarView.start();
            } else {
                radarView.stop();
            }
        }
        if (page2RowView != null) page2RowView.setVisibility(radar ? View.VISIBLE : View.GONE);
        if (radar) {
            if (bandRow != null) bandRow.setVisibility(View.GONE);
        } else {
            refreshOptVisibility();
        }
        updateDots();
    }

    private void updateDots() {
        String t = page == 1 ? "○ ●" : "● ○";
        int vis = optRadar && !nightFaceOn ? View.VISIBLE : View.GONE;
        if (dotsView != null) { dotsView.setText(t); dotsView.setVisibility(vis); }
        if (dotsView2 != null) { dotsView2.setText(t); dotsView2.setVisibility(vis); }
    }

    private void updatePage2Line() {
        if (page2View == null) return;
        String t = clockView.getText() + " · " + dateView.getText();
        if (!lastTempCond.isEmpty()) t += " · " + lastTempCond;
        page2View.setText(t);
    }

    private void refreshPageChrome() {
        if (!optConditions && leftPage == 1) goLeftPage(0);
        if (!optRadar && page == 1) { goPage(0); return; }
        updateDots();
    }

    /** The clock box's own page turn (v2.66): page 0 is the
     *  clock face, page 1 is the Conditions board, same slot,
     *  same box. Independent of the right panel's page. */
    private void goLeftPage(int n) {
        if (n == 1 && (!optConditions || nightFaceOn)) n = 0;
        if (noDataFace) n = 0;
        leftPage = n;
        boolean board = n == 1;
        if (leftCol != null) leftCol.setVisibility(board ? View.GONE : View.VISIBLE);
        if (condPanel != null) condPanel.setVisibility(board ? View.VISIBLE : View.GONE);
    }

    private void fetchAqi() {
        // In-flight guard (review fix): rapid fetchWeather
        // calls inside the 45-minute window must not fan out
        // duplicate AQI threads.
        if (aqiInFlight) return;
        aqiInFlight = true;
        new Thread(() -> {
            try {
                String url = "https://air-quality-api.open-meteo.com/v1/air-quality"
                    + "?latitude=" + locLat + "&longitude=" + locLon
                    + "&hourly=us_aqi&forecast_days=2&timezone=auto";
                JSONObject root = new JSONObject(httpGet(url));
                JSONObject hourly = root.getJSONObject("hourly");
                JSONArray times = hourly.getJSONArray("time");
                JSONArray vals = hourly.getJSONArray("us_aqi");
                String want = new SimpleDateFormat("yyyy-MM-dd'T'HH:00", Locale.US)
                    .format(new Date());
                int best = -1;
                for (int i = 0; i < times.length(); i++) {
                    if (times.getString(i).compareTo(want) <= 0 && !vals.isNull(i)) {
                        best = vals.getInt(i);
                    } else if (times.getString(i).compareTo(want) > 0) break;
                }
                // Stamp the fetch time only on success: the
                // old stamp-before-attempt let one failure
                // suppress retries for 45 minutes (item 10).
                aqiFetchedAt = System.currentTimeMillis();
                final int found = best;
                ui.post(() -> { aqiNow = found; refreshOptVisibility(); });
            } catch (Exception e) { /* AQI is optional; stay silent. */ }
            aqiInFlight = false;
        }).start();
    }

    private void fetchWeather() {
        if (!locationSet) {
            // v2.84: never fetch weather for a place the user
            // has not chosen.
            Log.i("PortalWeather", "weather fetch skipped — no location set");
            return;
        }
        if (optAqi && !"nws".equals(forecastSource)
                && System.currentTimeMillis() - aqiFetchedAt > 45 * 60 * 1000L) {
            fetchAqi();
        }
        // v2.85: two forecast sources with a mode switch
        // (Settings, forecastSource): "auto" fetches both —
        // Open-Meteo renders, NWS cross-checks, and NWS takes
        // over if Open-Meteo fails. "openmeteo" / "nws" fetch
        // only that source. Either way the last-good payload
        // is cached for cold starts and outages.
        final int gen = ++fetchGen;
        new Thread(() -> {
            JSONObject om = null;
            String omRaw = null;
            JSONObject nws = null;
            Exception omErr = null, nwsErr = null;
            if (!"nws".equals(forecastSource)) {
                try {
                    omRaw = httpGet(apiUrl());
                    // Parse into a local and publish to om
                    // only after validation: assigning om
                    // before the check let a rejected payload
                    // flow into the success branch anyway
                    // (Copilot review fix).
                    JSONObject parsed = new JSONObject(omRaw);
                    // Payload sanity (Copilot review fix): a
                    // 200 response that parses but lacks the
                    // fields render() requires is BAD_DATA,
                    // not a success — it must not advance
                    // freshness or overwrite the last-good
                    // cache.
                    JSONObject c0 = parsed.optJSONObject("current");
                    JSONObject h0 = parsed.optJSONObject("hourly");
                    JSONObject d0 = parsed.optJSONObject("daily");
                    // Deepened after the adversarial review:
                    // render() also reads current wind
                    // unconditionally and the hourly/daily
                    // arrays by name — a payload null or
                    // missing in any of them would otherwise
                    // be accepted, cached, and then throw in
                    // render() as a "display error" instead of
                    // failing over to NWS.
                    if (c0 == null || c0.isNull("temperature_2m")
                            || c0.isNull("weather_code")
                            || c0.isNull("wind_speed_10m")
                            || c0.isNull("time")
                            || h0 == null
                            || h0.optJSONArray("time") == null
                            || h0.optJSONArray("temperature_2m") == null
                            || h0.optJSONArray("weather_code") == null
                            || h0.optJSONArray("precipitation_probability") == null
                            || h0.optJSONArray("is_day") == null
                            || d0 == null
                            || d0.optJSONArray("time") == null
                            || d0.optJSONArray("temperature_2m_max") == null
                            || d0.optJSONArray("temperature_2m_min") == null
                            || d0.optJSONArray("weather_code") == null
                            || d0.optJSONArray("precipitation_probability_max") == null) {
                        throw new BadDataException(
                            "openmeteo: payload missing required fields");
                    }
                    om = parsed;
                } catch (Exception e) {
                    omErr = e;
                    Log.w("PortalWeather", "openmeteo fetch failed: "
                        + e.getClass().getSimpleName());
                }
                recordFetch("openmeteo",
                    om != null ? FETCH_OK : classifyError(omErr), omErr);
            }
            if (!"openmeteo".equals(forecastSource)) {
                try {
                    nws = fetchNwsNormalized();
                } catch (Exception e) {
                    nwsErr = e;
                    Log.w("PortalWeather", "nws fetch failed: "
                        + e.getClass().getSimpleName());
                }
                recordFetch("nwsfc",
                    nws != null ? FETCH_OK : classifyError(nwsErr), nwsErr);
            }
            // Every state commit happens in ONE UI-thread
            // post behind the generation check
            // (adversarial-review fix, mirroring the alert
            // path): committing from this background thread
            // let a superseded fetch interleave with a ZIP
            // change — re-creating the old place's cache
            // after the ZIP apply deleted it, cancelling the
            // new fetch's retry, or raising the down banner
            // over fresher data.
            final JSONObject fOm = om, fNws = nws;
            final String fOmRaw = omRaw;
            ui.post(() -> {
                if (gen != fetchGen) {
                    Log.i("PortalWeather",
                        "forecast result superseded gen=" + gen);
                    return;
                }
                if (fOm != null) {
                    forecastDown = false;
                    firstCycleDone = true;
                    weatherFailCount = 0;
                    ui.removeCallbacks(weatherRetry);
                    lastForecastOkMs = System.currentTimeMillis();
                    lastSourceLabel = "Open-Meteo";
                    currentDataNws = false;
                    crossNote = ("auto".equals(forecastSource)
                            && fNws != null)
                        ? computeCrossNote(fOm, fNws) : "";
                    saveFetchPrefs();
                    Log.i("PortalWeather", "forecast source=openmeteo mode="
                        + forecastSource
                        + (crossNote.isEmpty() ? "" : " crosscheck=\"" + crossNote + "\""));
                    render(fOm);
                    // Cache only what actually rendered
                    // (review fix): a payload that breaks
                    // render() must not become the cold-start
                    // "last-good."
                    if (!displayError) {
                        saveForecastCache(fOmRaw, "Open-Meteo");
                    } else {
                        Log.w("PortalWeather",
                            "forecast rendered with display error — cache not updated");
                    }
                    if (netState == NET_NO_INTERNET) {
                        onNetTransition("fetch-success");
                    }
                } else if (fNws != null) {
                    forecastDown = false;
                    firstCycleDone = true;
                    weatherFailCount = 0;
                    ui.removeCallbacks(weatherRetry);
                    lastForecastOkMs = System.currentTimeMillis();
                    lastSourceLabel = "NWS";
                    currentDataNws = true;
                    crossNote = "";
                    saveFetchPrefs();
                    Log.i("PortalWeather", "forecast source="
                        + ("nws".equals(forecastSource) ? "nws" : "nws-failover")
                        + " mode=" + forecastSource);
                    render(fNws);
                    if (!displayError) {
                        saveForecastCache(fNws.toString(), "NWS");
                    } else {
                        Log.w("PortalWeather",
                            "forecast rendered with display error — cache not updated");
                    }
                    if (netState == NET_NO_INTERNET) {
                        onNetTransition("fetch-success");
                    }
                } else {
                    // Every attempted source failed (item
                    // 4/8): last-good stays, the banner names
                    // it, and a backoff retry is pulled
                    // earlier than the 15-minute tick.
                    forecastDown = true;
                    firstCycleDone = true;
                    weatherFailCount++;
                    scheduleWeatherRetry();
                    Log.w("PortalWeather", "forecast fetch failed mode="
                        + forecastSource + " — keeping last-good data");
                    refreshStaleFooter();
                    updateOfflineUi();
                    // Failures re-evaluate connectivity too
                    // (final-review fix): if the WAN dropped
                    // just after a success, the capabilities
                    // override's grace can hold ONLINE — only
                    // a re-evaluation after the grace expires
                    // lands the NO_INTERNET reading when no
                    // further callback arrives.
                    onNetTransition("fetch-failure");
                }
            });
        }).start();
    }

    /** Cross-check (v2.85): when both sources are in hand
     *  (Auto mode), a material disagreement about today's or
     *  tomorrow's high (5 degF or more) or rain chance (30
     *  points or more) earns one factual note naming both
     *  values. Anything smaller is weather being weather. */
    private static String computeCrossNote(JSONObject om, JSONObject nws) {
        try {
            JSONObject od = om.getJSONObject("daily"), nd = nws.getJSONObject("daily");
            JSONArray omMax = od.getJSONArray("temperature_2m_max");
            JSONArray nwMax = nd.getJSONArray("temperature_2m_max");
            JSONArray omPop = od.getJSONArray("precipitation_probability_max");
            JSONArray nwPop = nd.getJSONArray("precipitation_probability_max");
            String[] when = {"today", "tomorrow"};
            // When the NWS index-0 high was borrowed from
            // tomorrow (evening forecasts), comparing it as
            // "today" manufactures disagreements — start the
            // high comparison at tomorrow in that case.
            int highStart = nd.optBoolean("borrowedMax0", false) ? 1 : 0;
            for (int i = highStart; i < 2 && i < omMax.length() && i < nwMax.length(); i++) {
                double a = omMax.getDouble(i), b = nwMax.getDouble(i);
                if (Math.abs(b - a) >= 5) {
                    Log.i("PortalWeather", "crosscheck high day" + i
                        + " nws=" + Math.round(b) + " openmeteo=" + Math.round(a));
                    return "Sources disagree — high " + when[i] + ": NWS "
                        + Math.round(b) + "°, Open-Meteo " + Math.round(a) + "°";
                }
            }
            for (int i = 0; i < 2 && i < omPop.length() && i < nwPop.length(); i++) {
                if (omPop.isNull(i) || nwPop.isNull(i)) continue;
                int a = omPop.getInt(i), b = nwPop.getInt(i);
                if (Math.abs(b - a) >= 30) {
                    Log.i("PortalWeather", "crosscheck pop day" + i
                        + " nws=" + b + " openmeteo=" + a);
                    return "Sources disagree — rain chance " + when[i] + ": NWS "
                        + b + "%, Open-Meteo " + a + "%";
                }
            }
        } catch (Exception ignore) { }
        return "";
    }

    /** Rain sentence (v2.85, Scott): when rain is likely
     *  (50%+ probability, or measurable precipitation) within
     *  the next 12 hours, say so in plain words — "Rain starts
     *  around 4 PM, ends by 7 PM". Snow wording when the codes
     *  say snow. Shown in the narrative slot on the day face. */
    private String rainSentence(JSONObject root, int start) {
        try {
            JSONObject hourly = root.getJSONObject("hourly");
            JSONArray hTime = hourly.getJSONArray("time");
            JSONArray hPop = hourly.getJSONArray("precipitation_probability");
            JSONArray hCode = hourly.getJSONArray("weather_code");
            JSONArray hPrecip = hourly.optJSONArray("precipitation");
            int n = Math.min(start + 12, hTime.length());
            java.util.function.IntPredicate wet = i -> {
                int p = (i < hPop.length() && !hPop.isNull(i)) ? hPop.optInt(i, 0) : 0;
                double mm = (hPrecip != null && i < hPrecip.length()
                    && !hPrecip.isNull(i)) ? hPrecip.optDouble(i, 0) : 0;
                return p >= 50 || mm >= 0.25;
            };
            int s = -1;
            for (int i = start; i < n; i++) {
                if (wet.test(i)) { s = i; break; }
            }
            if (s < 0) return "";
            int e = -1;
            for (int i = s + 1; i < n; i++) {
                if (!wet.test(i) && (i + 1 >= n || !wet.test(i + 1))) { e = i; break; }
            }
            int sc = hCode.getInt(s);
            String word = (sc == 71 || sc == 73 || sc == 75 || sc == 77
                || sc == 85 || sc == 86) ? "Snow" : "Rain";
            SimpleDateFormat inFmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
            SimpleDateFormat outFmt = new SimpleDateFormat("h a", Locale.US);
            String out;
            if (s == start) {
                out = (e >= 0)
                    ? word + " until about " + outFmt.format(inFmt.parse(hTime.getString(e)))
                    : word + " continuing";
            } else {
                out = word + " starts around " + outFmt.format(inFmt.parse(hTime.getString(s)))
                    + (e >= 0 ? ", ends by " + outFmt.format(inFmt.parse(hTime.getString(e))) : "");
            }
            Log.i("PortalWeather", "rainSentence=\"" + out + "\"");
            return out;
        } catch (Exception ex) {
            return "";
        }
    }

    /** Cold-start cache (v2.85): the last-good forecast
     *  payload, kept on disk. Saved on every successful fetch;
     *  rendered at launch so the face is never blank while
     *  the first fetch is in flight — the staleness cue ages
     *  it honestly. */
    private void saveForecastCache(String json, String source) {
        try {
            java.io.File f = new java.io.File(getFilesDir(), "last-forecast.json");
            // Write-then-rename (review fix): a reader can
            // never catch a half-written cache, even if a
            // future caller overlaps saves.
            java.io.File tmp = new java.io.File(
                getFilesDir(), "last-forecast.json.tmp");
            java.io.FileWriter w = new java.io.FileWriter(tmp);
            w.write(json);
            w.close();
            if (!tmp.renameTo(f)) {
                java.io.FileWriter w2 = new java.io.FileWriter(f);
                w2.write(json);
                w2.close();
                tmp.delete();
            }
            prefs.edit().putString("lastCacheSource", source).apply();
        } catch (Exception e) {
            Log.w("PortalWeather", "forecast cache save failed: " + e.getMessage());
        }
    }

    private void loadForecastCache() {
        if (!locationSet || lastForecastOkMs <= 0) return;
        try {
            java.io.File f = new java.io.File(getFilesDir(), "last-forecast.json");
            if (!f.exists()) return;
            StringBuilder sb = new StringBuilder();
            BufferedReader r = new BufferedReader(new java.io.FileReader(f));
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            JSONObject root = new JSONObject(sb.toString());
            String source = prefs.getString("lastCacheSource", "Open-Meteo");
            lastSourceLabel = source;
            currentDataNws = "NWS".equals(source);
            long ageMin = (System.currentTimeMillis() - lastForecastOkMs) / 60000;
            Log.i("PortalWeather", "forecast cache rendered age=" + ageMin
                + " min source=" + source);
            render(root);
        } catch (Exception e) {
            Log.w("PortalWeather", "forecast cache load failed: " + e.getMessage());
        }
    }

    /** NWS gridpoint forecast (v2.85): the second source.
     *  api.weather.gov points -> forecast + forecastHourly,
     *  normalized into the Open-Meteo payload shape render()
     *  already speaks, so the failover face is the same face.
     *  Fields NWS does not publish in these products (UV,
     *  pressure, precipitation amounts, sunrise/sunset) are
     *  simply absent — render() hides what is absent rather
     *  than faking it. */
    private JSONObject fetchNwsNormalized() throws Exception {
        String key = String.format(Locale.US, "%.4f,%.4f", locLat, locLon);
        // The points URLs travel as ONE immutable tuple in a
        // single volatile reference (adversarial-review fix):
        // three separate fields let two overlapping fetches
        // interleave their writes and pair one city's key
        // with another's URLs. A stale thread may replace the
        // tuple with its own older one — the key check then
        // simply refetches points next time; a torn pair is
        // impossible.
        NwsUrls u = nwsUrls;
        if (u == null || !key.equals(u.key)) {
            JSONObject pts = new JSONObject(httpGet(
                "https://api.weather.gov/points/" + key));
            JSONObject pp = pts.getJSONObject("properties");
            u = new NwsUrls(key,
                pp.getString("forecastHourly"),
                pp.getString("forecast"));
            nwsUrls = u;
        }
        JSONArray hp = new JSONObject(httpGet(u.hourlyUrl))
            .getJSONObject("properties").getJSONArray("periods");
        JSONArray dp = new JSONObject(httpGet(u.dailyUrl))
            .getJSONObject("properties").getJSONArray("periods");

        JSONArray hTime = new JSONArray(), hTemp = new JSONArray(),
            hCode = new JSONArray(), hPop = new JSONArray(),
            hDay = new JSONArray(), hWind = new JSONArray();
        // Per-period guards (adversarial-review fix): one
        // malformed period must not kill the whole failover —
        // skip it and keep the rest. If nothing usable
        // survives, throw and let the caller treat NWS as down.
        JSONObject cur0 = null;
        for (int i = 0; i < hp.length(); i++) {
            JSONObject per = hp.optJSONObject(i);
            if (per == null) continue;
            String st = per.optString("startTime", "");
            if (st.length() < 16) continue;
            try {
                double t = tempF(per);
                hTime.put(st.substring(0, 16));
                hTemp.put(t);
                hCode.put(nwsCodeFor(per));
                // An unpublished PoP is stored as a real null,
                // never as 0 — 0% is a measurement, absence is
                // not (v2.86, item 6).
                Integer pv = popOf(per);
                hPop.put(pv == null ? JSONObject.NULL : (int) pv);
                hDay.put(per.optBoolean("isDaytime", true) ? 1 : 0);
                // The hourly series feeds only the
                // narrative's peak-wind computation, where a
                // 0 can never inflate a maximum — the
                // displayed current value omits the key
                // instead (see cur below).
                Integer hw = parseWindMph(per.optString("windSpeed", ""));
                hWind.put(hw == null ? 0 : windFromMph(hw));
                if (cur0 == null) cur0 = per;
            } catch (Exception skip) { }
        }
        if (hTime.length() == 0 || cur0 == null) {
            throw new BadDataException("nws: no usable hourly periods");
        }
        JSONObject hourly = new JSONObject();
        hourly.put("time", hTime);
        hourly.put("temperature_2m", hTemp);
        hourly.put("weather_code", hCode);
        hourly.put("precipitation_probability", hPop);
        hourly.put("is_day", hDay);
        hourly.put("wind_speed_10m", hWind);

        JSONObject cur = new JSONObject();
        cur.put("time", cur0.getString("startTime").substring(0, 16));
        cur.put("temperature_2m", tempF(cur0));
        // No apparent_temperature: NWS does not publish one in
        // this product, and render() hides the Feels segment
        // when the key is absent rather than faking it from
        // the air temperature (review fix).
        JSONObject rh = cur0.optJSONObject("relativeHumidity");
        // Absent humidity omits the key (like feels-like
        // above): writing 0 put a fabricated "Humidity 0%" on
        // the failover face as if it were a measurement
        // (v2.86, item 6).
        if (rh != null && !rh.isNull("value")) {
            // -1 sentinel (review fix): optInt's 0 default
            // also answers for a non-numeric value ("N/A"),
            // fabricating a 0% reading.
            int rhv = rh.optInt("value", -1);
            if (rhv >= 0) cur.put("relative_humidity_2m", rhv);
        }
        cur.put("weather_code", nwsCodeFor(cur0));
        // Wind, same discipline as humidity (review fix): an
        // omitted or unparseable windSpeed omits the key —
        // render() and the Conditions tile show absence
        // rather than a fabricated "Wind 0 mph".
        Integer cw = parseWindMph(cur0.optString("windSpeed", ""));
        if (cw != null) cur.put("wind_speed_10m", windFromMph(cw));
        double wd = compassDeg(cur0.optString("windDirection", ""));
        if (wd >= 0) cur.put("wind_direction_10m", wd);
        JSONObject dew = cur0.optJSONObject("dewpoint");
        if (dew != null && !dew.isNull("value")) {
            double c = dew.getDouble("value");
            cur.put("dew_point_2m", toSelectedUnit(c,
                "wmoUnit:degF".equals(dew.optString("unitCode", ""))));
        }
        cur.put("is_day", cur0.optBoolean("isDaytime", true) ? 1 : 0);

        // Daily: group periods by calendar date. An evening
        // forecast's first date often carries tonight's low
        // but no high (the day is over); it borrows the next
        // date's high so tonight's low stays at index 0,
        // where the freeze check looks for it.
        java.util.LinkedHashMap<String, JSONObject> days =
            new java.util.LinkedHashMap<>();
        for (int i = 0; i < dp.length(); i++) {
            JSONObject per = dp.optJSONObject(i);
            if (per == null) continue;
            String st = per.optString("startTime", "");
            if (st.length() < 10) continue;
            try {
                String date = st.substring(0, 10);
                JSONObject d = days.get(date);
                if (d == null) { d = new JSONObject(); days.put(date, d); }
                if (per.optBoolean("isDaytime", true)) {
                    d.put("max", tempF(per));
                    d.put("code", nwsCodeFor(per));
                } else {
                    d.put("min", tempF(per));
                    if (!d.has("code")) d.put("code", nwsCodeFor(per));
                }
                Integer dpv = popOf(per);
                if (dpv != null) {
                    d.put("pop", Math.max(d.optInt("pop", 0), dpv));
                }
            } catch (Exception skip) { }
        }
        JSONArray dTime = new JSONArray(), dMax = new JSONArray(),
            dMin = new JSONArray(), dCode = new JSONArray(), dPop = new JSONArray();
        JSONObject prev = null;
        for (java.util.Map.Entry<String, JSONObject> en : days.entrySet()) {
            JSONObject d = en.getValue();
            if (!d.has("min")) continue;
            if (!d.has("max")) {
                if (prev != null) continue;
                // First date, low only: hold it aside; the next
                // date's high fills in below.
                d.put("borrowMax", true);
            }
            if (d.optBoolean("borrowMax", false)) {
                // find next date with a max
                boolean filled = false;
                for (java.util.Map.Entry<String, JSONObject> en2 : days.entrySet()) {
                    if (en2.getValue() == d) continue;
                    if (en2.getValue().has("max")) {
                        d.put("max", en2.getValue().getDouble("max"));
                        filled = true;
                        break;
                    }
                }
                if (!filled) continue;
            }
            if (dTime.length() >= 7) break;
            dTime.put(en.getKey());
            dMax.put(d.getDouble("max"));
            dMin.put(d.getDouble("min"));
            dCode.put(d.optInt("code", 2));
            // No published PoP for the day at all -> null, so
            // the strip shows the absence mark, not 0 (item 6).
            dPop.put(d.has("pop") ? d.getInt("pop") : JSONObject.NULL);
            prev = d;
        }
        JSONObject daily = new JSONObject();
        daily.put("time", dTime);
        daily.put("weather_code", dCode);
        daily.put("temperature_2m_max", dMax);
        daily.put("temperature_2m_min", dMin);
        daily.put("precipitation_probability_max", dPop);
        // If index 0's high was borrowed from tomorrow, say so:
        // the cross-check must not compare it against
        // Open-Meteo's real today (adversarial-review fix).
        if (dTime.length() > 0) {
            JSONObject first = days.get(dTime.getString(0));
            if (first != null && first.optBoolean("borrowMax", false)) {
                daily.put("borrowedMax0", true);
            }
        }

        JSONObject out = new JSONObject();
        out.put("current", cur);
        out.put("hourly", hourly);
        out.put("daily", daily);
        return out;
    }

    /** An NWS temperature normalized to the selected unit
     *  (v2.88): the normalized payload must carry the same
     *  unit the Open-Meteo request asked for, or render()
     *  and the cross-check would mix units. */
    private double tempF(JSONObject per) throws Exception {
        double t = per.getDouble("temperature");
        return toSelectedUnit(t,
            !"C".equals(per.optString("temperatureUnit", "F")));
    }

    private double toSelectedUnit(double t, boolean isF) {
        if (metricUnits) return isF ? (t - 32.0) * 5.0 / 9.0 : t;
        return isF ? t : t * 9.0 / 5.0 + 32.0;
    }

    private String windUnit() {
        return metricUnits ? "km/h" : "mph";
    }

    /** An NWS wind speed (published in mph) expressed in
     *  the selected unit, matching the Open-Meteo payload. */
    private int windFromMph(int mph) {
        return metricUnits ? (int) Math.round(mph * 1.60934) : mph;
    }

    /** The period's precipitation probability, or null
     *  when NWS does not publish one for it — absence must
     *  stay distinguishable from a real 0% (v2.86, item 6). */
    private static Integer popOf(JSONObject per) {
        JSONObject p = per.optJSONObject("probabilityOfPrecipitation");
        if (p == null || p.isNull("value")) return null;
        // -1 sentinel (review fix): a non-numeric value must
        // read as unpublished, not as a fabricated 0%.
        int v = p.optInt("value", -1);
        return v >= 0 ? v : null;
    }

    /** Wind speed in mph parsed from an NWS string ("5 to
     *  10 mph" -> the last number), or null when the string
     *  carries no number at all — absence stays absence
     *  (review fix: the old 0 default rendered as a
     *  measured "Wind 0 mph"). "Calm" is a real 0. */
    private static Integer parseWindMph(String s) {
        if (s != null && s.trim().equalsIgnoreCase("calm")) {
            return 0;
        }
        Integer last = null;
        java.util.regex.Matcher m =
            java.util.regex.Pattern.compile("\\d+").matcher(s == null ? "" : s);
        while (m.find()) {
            // Cap the run length: an absurd digit string from a
            // malformed upstream must not throw here
            // (adversarial-review fix).
            if (m.group().length() > 9) continue;
            last = Integer.parseInt(m.group());
        }
        return last;
    }

    private static double compassDeg(String s) {
        if (s == null) return -1;
        s = s.trim().toUpperCase(Locale.US);
        String[] pts = {"N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE",
            "S", "SSW", "SW", "WSW", "W", "WNW", "NW", "NNW"};
        for (int i = 0; i < pts.length; i++)
            if (pts[i].equals(s)) return i * 22.5;
        try {
            return Double.parseDouble(s);
        } catch (Exception e) {
            return -1;
        }
    }

    /** NWS icon/short-forecast to WMO weather code — the
     *  vocabulary render() speaks. Approximate by design: the
     *  failover face needs a sky, not a survey. */
    private static int nwsCodeFor(JSONObject per) {
        String icon = per.optString("icon", "");
        String code = "";
        int slash = icon.lastIndexOf('/');
        if (slash >= 0 && slash + 1 < icon.length()) {
            code = icon.substring(slash + 1);
            int q = code.indexOf('?');
            if (q >= 0) code = code.substring(0, q);
            int c = code.indexOf(',');
            if (c >= 0) code = code.substring(0, c);
        }
        if (code.startsWith("wind_")) code = code.substring(5);
        switch (code) {
            case "skc": return 0;
            case "few": case "hot": case "cold": return 1;
            case "sct": return 2;
            case "bkn": return 2;
            case "ovc": return 3;
            case "fog": case "haze": case "smoke": case "dust": return 45;
            case "drizzle": return 53;
            case "rain": return 63;
            case "rain_showers": case "shra": return 80;
            case "fzra": case "rain_fzra": case "ice": return 66;
            case "snow": return 73;
            case "blizzard": return 75;
            case "rain_snow": case "sleet": case "snow_sleet": return 71;
            case "tsra": case "tsra_hi": case "tornado":
            case "hurricane": case "tropical_storm": return 95;
            default: break;
        }
        String sf = per.optString("shortForecast", "").toLowerCase(Locale.US);
        if (sf.contains("thunder")) return 95;
        if (sf.contains("blizzard")) return 75;
        if (sf.contains("snow") || sf.contains("flurr")) return 73;
        if (sf.contains("sleet")) return 71;
        if (sf.contains("freezing")) return 66;
        if (sf.contains("drizzle")) return 53;
        if (sf.contains("rain") || sf.contains("shower")) return 63;
        if (sf.contains("fog")) return 45;
        if (sf.contains("overcast")) return 3;
        if (sf.contains("partly")) return 2;
        if (sf.contains("cloudy")) return 3;
        if (sf.contains("sunny") || sf.contains("clear")) return 0;
        return 2;
    }

    private int startIdxFor(JSONObject root, JSONObject cur) {
        try {
            JSONArray hTime = root.getJSONObject("hourly").getJSONArray("time");
            String curTime = cur.getString("time");
            for (int i = 0; i < hTime.length(); i++) {
                if (hTime.getString(i).compareTo(curTime) >= 0) return i;
            }
        } catch (Exception e) { /* fall through */ }
        return 0;
    }

    // Conditions board tiles (v2.66), filled on every render
    // so the board is current whenever Scott flips to it.
    private void updateConditions(JSONObject cur, JSONObject root, int start) {
        if (condVal[0] == null) return;
        try {
            // has() + !isNull throughout (review fix): a
            // JSON-null value passes has() and throws in
            // getDouble, aborting the remaining tiles.
            if (cur.has("apparent_temperature")
                    && !cur.isNull("apparent_temperature")) {
                condVal[0].setText(Math.round(cur.getDouble("apparent_temperature")) + "°");
            } else {
                condVal[0].setText("—");
            }
            if (cur.has("relative_humidity_2m")
                    && !cur.isNull("relative_humidity_2m")) {
                condVal[1].setText(cur.getInt("relative_humidity_2m") + "%");
            } else {
                condVal[1].setText("—");
            }
            if (cur.has("wind_speed_10m")
                    && !cur.isNull("wind_speed_10m")) {
                double wdir = cur.optDouble("wind_direction_10m", -1);
                condVal[2].setText((wdir >= 0 ? compass(wdir) + " " : "")
                    + Math.round(cur.getDouble("wind_speed_10m")) + " " + windUnit());
            } else {
                condVal[2].setText("—");
            }
            if (cur.has("wind_gusts_10m")
                    && !cur.isNull("wind_gusts_10m")) {
                condVal[3].setText(Math.round(cur.getDouble("wind_gusts_10m")) + " " + windUnit());
            } else {
                condVal[3].setText("—");
            }
            JSONObject hourly = root.getJSONObject("hourly");
            // Array guards are has + !isNull(array) +
            // !isNull(element) (review fix): a JSON-null
            // ARRAY passes has() and throws in getJSONArray.
            if (hourly.has("uv_index") && !hourly.isNull("uv_index")
                    && !hourly.getJSONArray("uv_index").isNull(start)) {
                double uv = hourly.getJSONArray("uv_index").getDouble(start);
                String band = uv < 3 ? "Low" : uv < 6 ? "Moderate" : uv < 8 ? "High"
                    : uv < 11 ? "Very high" : "Extreme";
                condVal[4].setText(Math.round(uv) + " · " + band);
            } else {
                condVal[4].setText("—");
            }
            if (cur.has("pressure_msl") && !cur.isNull("pressure_msl")) {
                double hpa = cur.getDouble("pressure_msl");
                String trend = "";
                if (hourly.has("pressure_msl") && !hourly.isNull("pressure_msl")
                        && start >= 3
                        && !hourly.getJSONArray("pressure_msl").isNull(start - 3)) {
                    double d = hpa - hourly.getJSONArray("pressure_msl").getDouble(start - 3);
                    trend = d > 1 ? " · Rising" : d < -1 ? " · Falling" : " · Steady";
                }
                condVal[5].setText(metricUnits
                    ? String.format(Locale.US, "%.0f hPa", hpa) + trend
                    : String.format(Locale.US, "%.2f inHg", hpa * 0.02953) + trend);
            } else {
                condVal[5].setText("—");
            }
            if (cur.has("dew_point_2m") && !cur.isNull("dew_point_2m")) {
                condVal[6].setText(Math.round(cur.getDouble("dew_point_2m")) + "°");
            } else {
                condVal[6].setText("—");
            }
            if (hourly.has("visibility") && !hourly.isNull("visibility")
                    && !hourly.getJSONArray("visibility").isNull(start)) {
                double mi = hourly.getJSONArray("visibility").getDouble(start) / 1609.34;
                condVal[7].setText((mi >= 9.95 ? String.valueOf(Math.round(mi))
                    : String.format(Locale.US, "%.1f", mi)) + " mi");
            } else {
                condVal[7].setText("—");
            }
        } catch (Exception e) {
            Log.w("PortalWeather", "conditions fill failed", e);
        }
    }

    private void render(JSONObject root) {
        try {
            JSONObject cur = root.getJSONObject("current");
            int code = cur.getInt("weather_code");
            String bg = bgFor(code, cur.optInt("is_day", 1) == 1);
            Calendar cal = Calendar.getInstance();
            String holiday = holidayFor(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH), cal.get(Calendar.DAY_OF_WEEK));
            // Opposite Skies (v2.89): a dreary daytime gets a
            // warm backdrop instead of its mirrored photo.
            // Holidays still win; sunny weather and anything
            // outside the 7 AM-7 PM window are untouched.
            oppositeSkiesActive = false;
            if (holiday != null) {
                bg = holiday;
            } else if (oppositeSkiesEffective() && isDreary(code)
                    && inOppositeSkiesWindow(cal)) {
                bg = oppositeSkiesBg(cal);
                oppositeSkiesActive = true;
            }
            lastMatchedBg = bg;
            if (overrideForKey != null && overrideForKey.equals(bg)) {
                // The user skipped this photo with New Photo; hold their
                // choice until the matched photo actually changes.
            } else {
                overrideForKey = null;
                applyBackground(bg);
            }
            tempView.setText(Math.round(cur.getDouble("temperature_2m")) + "°");
            condView.setText(condition(code));
            lastTempCond = tempView.getText() + " · " + condView.getText();
            if (page == 1) updatePage2Line();
            // v2.9: single-space separators + the smaller size above keep
            // this to ONE line in the narrowed left column — at 28sp with
            // wide separators it sat exactly at the column edge and any
            // wider digit (Wind 18, Feels 50) wrapped "mph" onto line two.
            JSONObject daily0 = root.getJSONObject("daily");
            double uvToday = (daily0.has("uv_index_max")
                && !daily0.isNull("uv_index_max")
                && !daily0.getJSONArray("uv_index_max").isNull(0))
                ? daily0.getJSONArray("uv_index_max").getDouble(0) : -1;
            // Wind segment only when the source publishes a
            // wind speed (review fix): the NWS payload now
            // omits the key when unpublished, and the old
            // unconditional read both fabricated "Wind 0
            // mph" (via the parser's 0 default) and would
            // throw here on the absent key.
            boolean hasWind = cur.has("wind_speed_10m")
                && !cur.isNull("wind_speed_10m");
            long windSpd = hasWind
                ? Math.round(cur.getDouble("wind_speed_10m")) : -1;
            String windSeg;
            if (!hasWind) {
                windSeg = "";
            } else if (optWindGusts) {
                double wdir = cur.optDouble("wind_direction_10m", -1);
                long gust = Math.round(cur.optDouble("wind_gusts_10m", 0));
                windSeg = "Wind " + (wdir >= 0 ? compass(wdir) + " " : "")
                    + windSpd + " " + windUnit()
                    + (gust > windSpd + 2 ? " · gusts " + gust + " " + windUnit() : "");
            } else {
                windSeg = "Wind " + windSpd + " " + windUnit();
            }
            // Pressure trend on the main face (v2.85): the same
            // 3-hour slope the Conditions board uses, as an
            // arrow beside the detail text. Absent data (the
            // NWS failover payload carries no pressure) simply
            // omits the segment.
            String pressureSeg = "";
            try {
                if (cur.has("pressure_msl") && !cur.isNull("pressure_msl")) {
                    JSONArray hp = root.getJSONObject("hourly")
                        .getJSONArray("pressure_msl");
                    int s0 = startIdxFor(root, cur);
                    if (s0 >= 3 && !hp.isNull(s0 - 3)) {
                        double dP = cur.getDouble("pressure_msl")
                            - hp.getDouble(s0 - 3);
                        String arrow = dP > 1 ? "↑" : dP < -1 ? "↓" : "→";
                        pressureSeg = metricUnits
                            ? String.format(Locale.US,
                                " · %.0f hPa %s",
                                cur.getDouble("pressure_msl"), arrow)
                            : String.format(Locale.US,
                                " · %.2f inHg %s",
                                cur.getDouble("pressure_msl") * 0.02953, arrow);
                        Log.i("PortalWeather", String.format(Locale.US,
                            "pressureTrend d=%+.1f hPa arrow=%s", dP, arrow));
                    }
                }
            } catch (Exception ignore) { }
            // Feels-like segment only when the source actually
            // publishes an apparent temperature (review fix).
            // has() alone is not enough (review fix): a JSON
            // null value passes has() and then throws in
            // getDouble — display error instead of weather.
            String feelsSeg = (cur.has("apparent_temperature")
                && !cur.isNull("apparent_temperature"))
                ? "Feels " + Math.round(cur.getDouble("apparent_temperature")) + "° · "
                : "";
            // Humidity segment likewise: the NWS payload now
            // omits the key when unpublished (item 6), and a
            // missing segment beats a fabricated 0%.
            String humSeg = (cur.has("relative_humidity_2m")
                && !cur.isNull("relative_humidity_2m"))
                ? "Humidity " + cur.getInt("relative_humidity_2m") + "% · "
                : "";
            String det = feelsSeg + humSeg + windSeg
                + ((optUv && uvToday >= 0) ? " · UV\u00A0max\u00A0" + Math.round(uvToday) : "")
                + pressureSeg;
            // With a segment absent, separators can double or
            // dangle — tidy them rather than ship " ·  · ".
            det = det.replace(" ·  · ", " · ");
            while (det.endsWith(" · ")) {
                det = det.substring(0, det.length() - 3);
            }
            if (det.startsWith(" · ")) {
                det = det.substring(3);
            }
            detailView.setText(det);
            updateConditions(cur, root, startIdxFor(root, cur));
            if (daily0.has("sunrise") && !daily0.isNull("sunrise")) {
                sunText = "Sunrise " + fmtIsoTime(daily0.getJSONArray("sunrise").getString(0))
                    + " · Sunset " + fmtIsoTime(daily0.getJSONArray("sunset").getString(0));
            } else if (currentDataNws) {
                // The NWS payload carries no sunrise/sunset —
                // clear the last Open-Meteo values rather than
                // presenting them as current (v2.85).
                sunText = "";
            }

            // Hourly: next 8 hours starting at the current hour.
            JSONObject hourly = root.getJSONObject("hourly");
            JSONArray hTime = hourly.getJSONArray("time");
            JSONArray hTemp = hourly.getJSONArray("temperature_2m");
            JSONArray hCode = hourly.getJSONArray("weather_code");
            JSONArray hPop = hourly.getJSONArray("precipitation_probability");
            JSONArray hDay = hourly.getJSONArray("is_day");
            String curTime = cur.getString("time");
            int start = 0;
            for (int i = 0; i < hTime.length(); i++) {
                if (hTime.getString(i).compareTo(curTime) >= 0) { start = i; break; }
            }
            SimpleDateFormat inFmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.US);
            SimpleDateFormat outFmt = new SimpleDateFormat("h a", Locale.US);
            boolean moonLogged = false;
            for (int i = 0; i < 10; i++) {
                int idx = start + i;
                if (idx < hTime.length()) {
                    Date d = inFmt.parse(hTime.getString(idx));
                    hrHour[i].setText(outFmt.format(d));
                    hrTemp[i].setText(Math.round(hTemp.getDouble(idx)) + "°");
                    int wcode = hCode.getInt(idx);
                    boolean day = hDay.getInt(idx) == 1;
                    if (!day && (wcode == 0 || wcode == 1)) {
                        // v2.82 (Scott): no more yellow crescent
                        // emoji — a drawn gray-blue moon showing
                        // tonight's real phase, sized by the
                        // Moon's actual apparent size that day.
                        double ph = moonPhase(d.getTime());
                        double sc = moonScale(d.getTime());
                        int dia = Math.max(24, (int) Math.round(34 * sc));
                        hrIcon[i].setText("");
                        hrIcon[i].setBackground(new MoonPhaseDrawable(ph, dia));
                        if (!moonLogged) {
                            moonLogged = true;
                            Log.i("PortalWeather", String.format(Locale.US,
                                "moon phase=%.2f illum=%.0f%% dist=%.0f km scale=%.3f dia=%d",
                                ph, 100 * (1 - Math.cos(2 * Math.PI * ph)) / 2,
                                moonDistanceKm(d.getTime()), sc, dia));
                        }
                    } else {
                        hrIcon[i].setBackground(null);
                        hrIcon[i].setText(iconFor(wcode, day));
                    }
                    int hp = hPop.isNull(idx) ? 0 : hPop.getInt(idx);
                    hrPop[i].setText(hp == 0 ? "—" : hp + "%");
                    hrPop[i].setTextColor(hp == 0 ? DIM : ACCENT);
                } else {
                    hrHour[i].setText("");
                    hrTemp[i].setText("");
                    hrIcon[i].setBackground(null);
                    hrIcon[i].setText("");
                    hrPop[i].setText("");
                }
            }

            // Daily: 7 days, one column each across the bottom strip.
            // Daily codes have no is_day flag; icons use the day variant.
            JSONObject daily = root.getJSONObject("daily");
            JSONArray dTime = daily.getJSONArray("time");
            JSONArray dMax = daily.getJSONArray("temperature_2m_max");
            JSONArray dMin = daily.getJSONArray("temperature_2m_min");
            JSONArray dCode = daily.getJSONArray("weather_code");
            JSONArray dPop = daily.getJSONArray("precipitation_probability_max");
            SimpleDateFormat dIn = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            SimpleDateFormat dOut = new SimpleDateFormat("EEE", Locale.US);
            for (int i = 0; i < Math.min(7, dTime.length()); i++) {
                dailyDay[i].setText((i == 0) ? "Today" : dOut.format(dIn.parse(dTime.getString(i))));
                dailyIcon[i].setText(iconFor(dCode.getInt(i), true));
                dailyTemp[i].setText(Math.round(dMax.getDouble(i)) + "°/" + Math.round(dMin.getDouble(i)) + "°");
                dailyCond[i].setText(shortCondition(dCode.getInt(i)));
                int dp = dPop.isNull(i) ? 0 : dPop.getInt(i);
                String popTxt = dp == 0 ? "—" : dp + "%";
                if (optPrecipAmt && daily.has("precipitation_sum")
                        && !daily.getJSONArray("precipitation_sum").isNull(i)) {
                    double inches = daily.getJSONArray("precipitation_sum").getDouble(i) / 25.4;
                    if (inches >= 0.01) popTxt += " · " + fmtAmt(inches) + "″";
                }
                dailyPop[i].setText(popTxt);
                dailyPop[i].setTextColor(dp == 0 ? DIM : ACCENT);
            }
            // Blank leftover columns when a payload carries
            // fewer than 7 days: the previous render's days
            // must not stand in the remaining columns
            // unlabeled as stale (v2.86, item 10 — the hourly
            // strip above already blanks its leftovers).
            for (int i = dTime.length(); i < 7; i++) {
                dailyDay[i].setText("");
                dailyIcon[i].setText("");
                dailyTemp[i].setText("");
                dailyCond[i].setText("");
                dailyPop[i].setText("");
            }

            // Predictive freeze notice (v2.71, Scott): "tonight"
            // is the coming night — before noon its low is
            // tomorrow's daily min; after noon it is the lower
            // of today's and tomorrow's daily mins.
            freezeTonight = false; tonightLowF = Double.NaN;
            if (dMin.length() > 1) {
                int hr = java.util.Calendar.getInstance()
                    .get(java.util.Calendar.HOUR_OF_DAY);
                double t = (hr < 12) ? dMin.getDouble(1)
                    : Math.min(dMin.getDouble(0), dMin.getDouble(1));
                tonightLowF = t;
                // The low arrives in the selected unit
                // (v2.88): freezing is 32 in degF, 0 in degC.
                freezeTonight = t <= (metricUnits ? 0.0 : 32.0);
                Log.i("PortalWeather", "freezeCheck hour=" + hr
                    + " tonightLow=" + Math.round(t)
                    + " freeze=" + freezeTonight);
            }
            // Narrative slot priority (v2.85): the freeze
            // notice first, then the rain sentence, then a
            // source-disagreement note, then the optional
            // composed narrative. The first three show whether
            // or not the narrative toggle is on (narrativeForced
            // carries that into refreshOptVisibility).
            String rain = rainSentence(root, start);
            if (freezeTonight) {
                narrativeForced = true;
                narrativeView.setTextColor(0xFFBFE3FF);
                narrativeView.setText("Freeze tonight · low "
                    + Math.round(tonightLowF) + "°");
            } else if (!rain.isEmpty()) {
                narrativeForced = true;
                narrativeView.setTextColor(CLOCK_DAY);
                narrativeView.setText(rain);
            } else if (!crossNote.isEmpty()) {
                narrativeForced = true;
                narrativeView.setTextColor(CLOCK_DAY);
                narrativeView.setText(crossNote);
            } else if (optNarrative) {
                narrativeForced = false;
                narrativeView.setTextColor(CLOCK_DAY);
                narrativeView.setText(composeNarrative(root, start));
            } else {
                narrativeForced = false;
                narrativeView.setText("");
            }
            refreshOptVisibility();
            logLayoutHeights();
            // A successful render clears the display-error
            // state (item 10) and retires the no-data face
            // (item 1) — this is the moment data exists.
            displayError = false;
            hasRenderedData = true;
            exitNoDataFace();
            updateOfflineUi();
            refreshStaleFooter();
        } catch (Exception e) {
            displayError = true;
            // Through refreshStaleFooter (review fix): it
            // owns the display-error text AND its red color —
            // setting the text directly here skipped the
            // color until the next tick.
            refreshStaleFooter();
        }
    }

    /** Sky glyphs for the hourly column (Scott's pick, Dec 5, 2026). */
    /** Lunar phase as a 0..1 fraction of the synodic cycle
     *  (0 = new, 0.5 = full), from the Jan 6, 2000 new-moon
     *  epoch. Validated against reported lunations (Dec 24,
     *  2026 full moon reads 0.501). v2.82. */
    static double moonPhase(long epochMs) {
        double jd = epochMs / 86400000.0 + 2440587.5;
        double age = (jd - 2451550.1) % 29.530588853;
        if (age < 0) age += 29.530588853;
        return age / 29.530588853;
    }

    /** Moon distance in km (Meeus' main periodic terms —
     *  good to a few hundred km, plenty for a size cue). */
    static double moonDistanceKm(long epochMs) {
        double jd = epochMs / 86400000.0 + 2440587.5;
        double t = (jd - 2451545.0) / 36525.0;
        double d = Math.toRadians(297.8502 + 445267.1115 * t);
        double mMoon = Math.toRadians(134.9634 + 477198.8676 * t);
        return 385000.56 - 20905.36 * Math.cos(mMoon)
            - 3699.11 * Math.cos(2 * d - mMoon)
            - 2955.97 * Math.cos(2 * d)
            - 569.93 * Math.cos(2 * mMoon);
    }

    /** Apparent size relative to the mean Moon (31.07
     *  arcmin at 384,400 km): ~0.95 near apogee, ~1.08
     *  near perigee. The glyph's diameter scales by this. */
    static double moonScale(long epochMs) {
        double angMin = Math.toDegrees(2 * Math.atan(1737.4 / moonDistanceKm(epochMs))) * 60.0;
        return angMin / 31.07;
    }

    /** A gray-blue moon drawn for a real phase (v2.82,
     *  Scott): pale steel-blue lit face, darker slate for
     *  the unlit part so the full disc still reads, thin
     *  rim. The lit region is the outer semicircle on the
     *  lit side closed by the terminator ellipse — waxing
     *  lit from the right, waning from the left. Drawn
     *  centered in its bounds at the diameter it was built
     *  with (which carries the apparent-size scale). */
    static class MoonPhaseDrawable extends Drawable {
        private final double phase;
        private final int diameterPx;
        private final Paint litPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint unlitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        MoonPhaseDrawable(double phase, int diameterPx) {
            this.phase = phase;
            this.diameterPx = diameterPx;
            litPaint.setColor(0xFFB7C7D6);
            litPaint.setStyle(Paint.Style.FILL);
            // v2.83 (Scott): no rim — the unlit part is a mid
            // gray-blue fill, so even a new moon reads as one
            // solid gray circle, never an outline.
            unlitPaint.setColor(0xFF66788E);
            unlitPaint.setStyle(Paint.Style.FILL);
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            float cx = b.exactCenterX(), cy = b.exactCenterY();
            float r = diameterPx / 2f;
            canvas.drawCircle(cx, cy, r, unlitPaint);
            double k = Math.cos(2 * Math.PI * phase);
            boolean waxing = phase <= 0.5;
            RectF outer = new RectF(cx - r, cy - r, cx + r, cy + r);
            float rx = (float) (Math.abs(k) * r);
            RectF term = new RectF(cx - rx, cy - r, cx + rx, cy + r);
            Path p = new Path();
            if (waxing) {
                p.arcTo(outer, -90, 180);
                p.arcTo(term, 90, k > 0 ? -180 : 180);
            } else {
                p.arcTo(outer, 90, 180);
                p.arcTo(term, -90, k < 0 ? 180 : -180);
            }
            p.close();
            canvas.drawPath(p, litPaint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static String iconFor(int code, boolean day) {
        switch (code) {
            case 0: return day ? "☀️" : "🌙";
            case 1: return day ? "🌤️" : "🌙";
            case 2: return day ? "⛅" : "☁️";
            case 3: return "☁️";
            case 45: case 48: return "🌫️";
            case 51: case 53: case 55: case 56: case 57: return "🌦️";
            case 61: case 63: case 65: case 66: case 67: return "🌧️";
            case 71: case 73: case 75: case 77: return "🌨️";
            case 80: case 81: case 82: return "🌦️";
            case 85: case 86: return "🌨️";
            case 95: case 96: case 99: return "⛈️";
            default: return "·";
        }
    }

    /** Compact labels for the monospace list columns (max ~8 chars). */
    static String shortCondition(int code) {
        switch (code) {
            case 0: return "Clear";
            case 1: return "M.Clear";
            case 2: return "P.Cloudy";
            case 3: return "Overcast";
            case 45: case 48: return "Fog";
            case 51: case 53: case 55: case 56: case 57: return "Drizzle";
            case 61: case 63: case 65: case 66: case 67: return "Rain";
            case 71: case 73: case 75: case 77: return "Snow";
            case 80: case 81: case 82: return "Showers";
            case 85: case 86: return "Snow";
            case 95: case 96: case 99: return "T-Storm";
            default: return "—";
        }
    }

    /** WMO weather codes (Open-Meteo) to short labels. */
    static String condition(int code) {
        switch (code) {
            case 0: return "Clear";
            case 1: return "Mostly clear";
            case 2: return "Partly cloudy";
            case 3: return "Overcast";
            case 45: case 48: return "Fog";
            case 51: case 53: case 55: return "Drizzle";
            case 56: case 57: return "Icy drizzle";
            case 61: case 63: case 65: return "Rain";
            case 66: case 67: return "Icy rain";
            case 71: case 73: case 75: return "Snow";
            case 77: return "Snow grains";
            case 80: case 81: case 82: return "Showers";
            case 85: case 86: return "Snow showers";
            case 95: return "Thunderstorm";
            case 96: case 99: return "Storm + hail";
            default: return "—";
        }
    }
}
