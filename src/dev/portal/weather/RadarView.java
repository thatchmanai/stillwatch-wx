package dev.portal.weather;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

/**
 * Animated radar page (v2.58): RainViewer precipitation tiles
 * composited over an Esri dark base map, drawn natively — no
 * WebView. Pinch zooms (re-fetched at the new zoom on release),
 * one-finger drag pans (committed on release), double-tap
 * returns home. Frames are pre-composited bitmaps so the
 * animation loop is just a draw.
 */
public class RadarView extends View {
    private static final int CW = 896, CH = 640;
    private static final int FRAME_COUNT = 6;

    // Map styles (v2.59): 0 Dark, 1 Color streets, 2 Satellite.
    // Volatile: read on the frame-builder threads.
    private volatile int style = 1;
    private android.graphics.Path roundPath;
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private double homeLat, homeLon;
    private double centerLat, centerLon;
    private int zoom = 7;

    private final ArrayList<Bitmap> frames = new ArrayList<>();
    private final ArrayList<Long> frameTimes = new ArrayList<>();
    // Per-frame layer state (v2.86): 0 = both layers present,
    // 1 = radar layer missing, 2 = base map missing. A frame
    // with NEITHER layer is never published at all.
    private final ArrayList<Integer> frameLayer = new ArrayList<>();
    private int frameIdx = 0;
    // Fetch outcome state (v2.86): distinguishes "loading"
    // from "dead" on the empty canvas, and ages stale frames.
    private boolean fetchAttempted = false;
    private boolean fetchFailed = false;
    private long lastFrameOkMs = 0;
    private float markerX = -1, markerY = -1;

    private final HashMap<String, Bitmap> baseCache = new HashMap<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean running = false;
    private volatile int fetchGen = 0;
    private long lastFetch = 0;
    // Set on the UI thread at fetch() entry (every fetch()
    // caller is a UI-thread path) and cleared in the
    // UI-thread completion posts: a second fetch never
    // launches while one is in flight (review fix — the
    // 60 s failure retry otherwise spawned a fresh thread
    // set every minute into a blackholed tile host).
    private boolean fetchInFlight = false;

    private float visOffX = 0, visOffY = 0, visScale = 1f;
    private float downX = 0, downY = 0, accOffX = 0, accOffY = 0;
    private float pinchTotal = 1f;
    private boolean pinching = false;
    private ScaleGestureDetector pinchDet;
    private GestureDetector gestureDet;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Runnable animTick = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (!frames.isEmpty()) {
                frameIdx = (frameIdx + 1) % frames.size();
                invalidate();
            }
            // After a failure, retry in about a minute instead
            // of waiting out the full refresh interval (v2.86).
            long staleMs = fetchFailed ? 60 * 1000L : 5 * 60 * 1000L;
            if (System.currentTimeMillis() - lastFetch > staleMs) {
                fetch();
            }
            long delay = (!frames.isEmpty() && frameIdx == frames.size() - 1)
                ? 1800 : 750;
            ui.postDelayed(this, delay);
        }
    };

    public RadarView(Context ctx) {
        super(ctx);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(2);
        borderPaint.setColor(0x59FFFFFF);
        textPaint.setColor(0xFFB9C4C9);
        textPaint.setTextSize(21);
        textPaint.setShadowLayer(3, 0, 1, Color.BLACK);
        dotPaint.setColor(0xFF7EC8F7);
        pinchDet = new ScaleGestureDetector(ctx,
            new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                    pinching = true;
                    pinchTotal = 1f;
                    return true;
                }
                @Override public boolean onScale(ScaleGestureDetector d) {
                    pinchTotal *= d.getScaleFactor();
                    visScale = pinchTotal;
                    invalidate();
                    return true;
                }
                @Override public void onScaleEnd(ScaleGestureDetector d) {
                    pinching = false;
                    visScale = 1f;
                    if (pinchTotal > 1.25f && zoom < 10) { zoom++; fetchSuperseding(); }
                    else if (pinchTotal < 0.8f && zoom > 5) { zoom--; fetchSuperseding(); }
                    else invalidate();
                }
            });
        gestureDet = new GestureDetector(ctx,
            new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDoubleTap(MotionEvent e) {
                    centerLat = homeLat;
                    centerLon = homeLon;
                    zoom = 7;
                    fetchSuperseding();
                    return true;
                }
            });
    }

    public void setStyle(int s) {
        if (s == style && !frames.isEmpty()) return;
        style = s;
        // The cache lock is held only around map operations
        // (review fix) — the clear can never block behind a
        // tile download.
        synchronized (baseCache) {
            baseCache.clear();
        }
        // A style change supersedes any in-flight fetch:
        // its frames are the old style's — whether or not
        // the view is currently running.
        supersedeFetch();
        if (running) fetch();
    }

    public void setLocation(double lat, double lon) {
        // Same place (adversarial-review fix): goPage()
        // calls this on EVERY swipe to the radar page. It
        // must be a no-op then — the old body destroyed the
        // frames (during an outage the user lost the
        // last-good radar and got "unavailable" instead of
        // stale frames), and even with frames empty it reset
        // the failure state on every swipe, reverting
        // "Radar unavailable" to "Loading…" and spawning a
        // fresh thread set against a dead host. start()
        // owns refetch decisions for the same place.
        if (lat == homeLat && lon == homeLon) return;
        homeLat = lat; homeLon = lon;
        centerLat = lat; centerLon = lon;
        for (Bitmap b : frames) b.recycle();
        frames.clear();
        frameTimes.clear();
        frameLayer.clear();
        // A real location change resets the outcome state
        // so the panel loads fresh for the new place
        // instead of wearing the previous state, and
        // supersedes any in-flight fetch (its frames are
        // the OLD place's).
        fetchAttempted = false;
        fetchFailed = false;
        lastFrameOkMs = 0;
        lastFetch = 0;
        synchronized (baseCache) { baseCache.clear(); }
        supersedeFetch();
        if (running) fetch();
    }

    public void start() {
        if (running) return;
        running = true;
        long staleMs = fetchFailed ? 60 * 1000L : 5 * 60 * 1000L;
        if (frames.isEmpty() || System.currentTimeMillis() - lastFetch > staleMs) {
            fetch();
        }
        ui.post(animTick);
    }

    /** Force a refetch now (v2.86): called by the activity
     *  when connectivity recovers while the radar page is up.
     *  Recovery supersedes an in-flight fetch — the point is
     *  fresh data now, not whenever the old fetch settles. */
    public void refreshNow() {
        if (running) fetchSuperseding();
    }

    public void stop() {
        running = false;
        ui.removeCallbacks(animTick);
    }

    // ---- Web Mercator tile math ----
    private static double tileXF(double lon, int z) {
        return (lon + 180.0) / 360.0 * (1 << z);
    }

    private static double tileYF(double lat, int z) {
        double sin = Math.sin(Math.toRadians(lat));
        return (0.5 - Math.log((1 + sin) / (1 - sin)) / (4 * Math.PI)) * (1 << z);
    }

    private static double lonFromTile(double x, int z) {
        return x / (1 << z) * 360.0 - 180.0;
    }

    private static double latFromTile(double y, int z) {
        double n = Math.PI - 2 * Math.PI * y / (1 << z);
        return Math.toDegrees(Math.atan(Math.sinh(n)));
    }

    private static byte[] httpBytes(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "PortalWeather/2.94");
        try {
            InputStream in = c.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return out.toByteArray();
        } finally {
            // No disconnect(): leaving the connection to the
            // pool makes the next tile to the same host reuse
            // it — the difference between a 5 s and a 40 s load.
        }
    }

    /** Esri dark-gray canvas tiles (attribution rendered on the
     *  radar). CARTO's raster endpoint went key-gated — its tiles
     *  now arrive as "API KEY REQUIRED" watermarks.
     *  The baseCache lock is held ONLY around the map
     *  get/put (adversarial-review fix): the old synchronized
     *  method held the monitor across the network download,
     *  serializing every frame-builder thread behind each
     *  tile (minutes against a blackholed host) and letting
     *  a Settings style change block the UI thread on the
     *  same monitor until ANR. */
    private Bitmap baseTile(String layer, int z, int x, int y) {
        String key = style + "/" + layer + "/" + z + "/" + x + "/" + y;
        synchronized (baseCache) {
            Bitmap b = baseCache.get(key);
            if (b != null) return b;
        }
        String svc;
        if (layer.equals("ref")) {
            svc = style == 0 ? "Canvas/World_Dark_Gray_Reference"
                : style == 2 ? "Reference/World_Boundaries_and_Places"
                : null;  // Color streets bake their labels in.
        } else {
            svc = style == 0 ? "Canvas/World_Dark_Gray_Base"
                : style == 2 ? "World_Imagery"
                : "World_Street_Map";
        }
        if (svc == null) return null;
        Bitmap b = null;
        try {
            byte[] data = httpBytes(
                "https://server.arcgisonline.com/ArcGIS/rest/services/"
                + svc + "/MapServer/tile/" + z + "/" + y + "/" + x);
            b = BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (Exception e) { b = null; }
        if (b != null) {
            synchronized (baseCache) {
                if (baseCache.size() > 90) baseCache.clear();
                baseCache.put(key, b);
            }
        }
        return b;
    }

    private Bitmap radarTile(String host, String path, int z, int x, int y) {
        try {
            byte[] data = httpBytes(host + path + "/256/" + z + "/" + x + "/" + y
                + "/2/1_1.png");
            return BitmapFactory.decodeByteArray(data, 0, data.length);
        } catch (Exception e) {
            return null;
        }
    }

    private void buildFrame(JSONObject fr, String host, int z,
            int tx0, int tx1, int ty0, int ty1, double g0x, double g0y,
            Bitmap[] outFrames, Long[] outTimes,
            int[] outBaseTiles, int[] outRadarTiles, int idx,
            int gen) throws Exception {
        String path = fr.getString("path");
        Bitmap comp = Bitmap.createBitmap(CW, CH, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(comp);
        cv.drawColor(0xFF0B0E10);
        // Base map, then radar, then the reference layer (labels
        // and roads) on top so place names stay readable.
        // Tile coverage is counted per layer (v2.86): the
        // caller refuses to publish a frame with no tiles at
        // all, and labels a frame missing a whole layer.
        int baseTiles = 0, radarTiles = 0;
        for (int pass = 0; pass < 3; pass++) {
            for (int tx = tx0; tx <= tx1; tx++) {
                // A superseded generation stops spending
                // network and CPU on frames that will be
                // discarded (review fix) — checked per tile
                // row, not just per pass: against a slow
                // host one pass is minutes.
                if (gen != fetchGen) { comp.recycle(); return; }
                for (int ty = ty0; ty <= ty1; ty++) {
                    float dx = (float) (tx * 256 - g0x);
                    float dy = (float) (ty * 256 - g0y);
                    Bitmap bt = pass == 1
                        ? radarTile(host, path, z, tx, ty)
                        : baseTile(pass == 0 ? "base" : "ref", z, tx, ty);
                    if (bt != null) {
                        cv.drawBitmap(bt, dx, dy, paint);
                        // Only the base pass proves the base
                        // map: reference/label tiles (pass 2)
                        // come from a different service and
                        // must not mask a dead base layer
                        // (Copilot review fix).
                        if (pass == 1) radarTiles++;
                        else if (pass == 0) baseTiles++;
                    }
                }
            }
        }
        outFrames[idx] = comp;
        outTimes[idx] = fr.getLong("time");
        outBaseTiles[idx] = baseTiles;
        outRadarTiles[idx] = radarTiles;
    }

    /** Periodic fetch (animTick, start): gated by the
     *  in-flight flag — a cycle that finds one running
     *  simply skips; the running fetch's data is newer than
     *  anything the cycle would have asked for. */
    private void fetch() {
        if (fetchInFlight) return;
        launchFetch();
    }

    /** User- or recovery-initiated fetch (review fix): a
     *  pinch-zoom, pan, double-tap, style change, location
     *  change, or connectivity recovery must SUPERSEDE the
     *  in-flight fetch, not be silently dropped by the
     *  gate — the old fetch's frames are for the old view.
     *  The superseded fetch's completion post sees the gen
     *  mismatch and returns without clearing the flag; the
     *  new launch owns it. */
    private void fetchSuperseding() {
        supersedeFetch();
        launchFetch();
    }

    /** Invalidate any in-flight fetch WITHOUT launching a
     *  new one (final-review fix): setLocation/setStyle run
     *  while the view is stopped (ZIP change stops it
     *  first), and superseding only inside the running
     *  branch left the old fetch's generation current — it
     *  published the old place's frames under the new ZIP,
     *  marker included, and the in-flight flag then blocked
     *  the new place's first fetch. */
    private void supersedeFetch() {
        fetchGen++;
        fetchInFlight = false;
    }

    private void launchFetch() {
        fetchInFlight = true;
        lastFetch = System.currentTimeMillis();
        final int gen = ++fetchGen;
        final double cLat = centerLat, cLon = centerLon;
        // Snapshot home too (final-review fix): the marker
        // is computed at completion time, and homeLat/Lon
        // may have been overwritten by a location change
        // while this fetch was in flight.
        final double hLat = homeLat, hLon = homeLon;
        final int z = zoom;
        new Thread(() -> {
            try {
                String json = new String(httpBytes(
                    "https://api.rainviewer.com/public/weather-maps.json"), "UTF-8");
                JSONObject root = new JSONObject(json);
                String host = root.getString("host");
                JSONArray past = root.getJSONObject("radar").getJSONArray("past");
                int from = Math.max(0, past.length() - FRAME_COUNT);
                int count = past.length() - from;
                double gx = tileXF(cLon, z) * 256, gy = tileYF(cLat, z) * 256;
                double g0x = gx - CW / 2.0, g0y = gy - CH / 2.0;
                int tx0 = (int) Math.floor(g0x / 256);
                int tx1 = (int) Math.floor((g0x + CW) / 256);
                int ty0 = (int) Math.floor(g0y / 256);
                int ty1 = (int) Math.floor((g0y + CH) / 256);
                // Frames build in parallel — sequential tile
                // fetches took ~40 s on the Portal's Wi-Fi.
                final Bitmap[] parFrames = new Bitmap[count];
                final Long[] parTimes = new Long[count];
                final int[] parBase = new int[count];
                final int[] parRadar = new int[count];
                java.util.concurrent.CountDownLatch latch =
                    new java.util.concurrent.CountDownLatch(count);
                for (int f = 0; f < count; f++) {
                    final int fi = f;
                    final JSONObject frObj = past.getJSONObject(from + f);
                    new Thread(() -> {
                        try {
                            buildFrame(frObj, host, z, tx0, tx1, ty0, ty1,
                                g0x, g0y, parFrames, parTimes,
                                parBase, parRadar, fi, gen);
                        } catch (Exception e) { /* frame skipped */ }
                        finally {
                            // In a finally (review fix): an
                            // Error here (OOM allocating a
                            // frame bitmap) must not leave the
                            // parent parked on the latch
                            // forever — that wedged the
                            // in-flight flag for the process
                            // lifetime.
                            latch.countDown();
                        }
                    }).start();
                }
                latch.await();
                ArrayList<Bitmap> newFrames = new ArrayList<>();
                ArrayList<Long> newTimes = new ArrayList<>();
                ArrayList<Integer> newLayer = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    if (parFrames[i] == null) continue;
                    if (parBase[i] == 0 && parRadar[i] == 0) {
                        // A frame composited from zero tiles is
                        // a dark rectangle wearing a live frame
                        // time — never publish it (v2.86).
                        parFrames[i].recycle();
                        Log.w("PortalWeather",
                            "radar frame dropped: zero tiles");
                        continue;
                    }
                    newFrames.add(parFrames[i]);
                    newTimes.add(parTimes[i]);
                    newLayer.add(parRadar[i] == 0 ? 1 : parBase[i] == 0 ? 2 : 0);
                }
                float mx = (float) (tileXF(hLon, z) * 256 - g0x);
                float my = (float) (tileYF(hLat, z) * 256 - g0y);
                ui.post(() -> {
                    if (gen != fetchGen) {
                        for (Bitmap b : newFrames) b.recycle();
                        return;
                    }
                    fetchInFlight = false;
                    fetchAttempted = true;
                    if (newFrames.isEmpty()) {
                        // Every frame failed: keep the previous
                        // frames if any, marked failed so the
                        // stale/unavailable labels take over.
                        fetchFailed = true;
                        Log.w("PortalWeather",
                            "radar: no usable frames this cycle");
                        invalidate();
                        return;
                    }
                    // Precip-layer outage (review fix): if
                    // EVERY new frame is basemap-only while
                    // live frames are in hand, publishing
                    // would replace real radar with empty maps
                    // that read as "no rain anywhere" — keep
                    // the previous frames and stay failed so
                    // the 60 s retry and the stale label keep
                    // working. On a cold start the basemaps
                    // publish (labeled), still marked failed.
                    boolean anyRadar = false;
                    for (int ls : newLayer) {
                        if (ls != 1) { anyRadar = true; break; }
                    }
                    if (!anyRadar && !frames.isEmpty()) {
                        for (Bitmap b : newFrames) b.recycle();
                        fetchFailed = true;
                        Log.w("PortalWeather",
                            "radar: precip layer down — keeping previous frames");
                        invalidate();
                        return;
                    }
                    for (Bitmap b : frames) b.recycle();
                    frames.clear();
                    frames.addAll(newFrames);
                    frameTimes.clear();
                    frameTimes.addAll(newTimes);
                    frameLayer.clear();
                    frameLayer.addAll(newLayer);
                    frameIdx = Math.max(0, frames.size() - 1);
                    markerX = mx; markerY = my;
                    fetchFailed = !anyRadar;
                    if (anyRadar) {
                        lastFrameOkMs = System.currentTimeMillis();
                    }
                    Log.i("PortalWeather", "radar frames=" + frames.size()
                        + " zoom=" + z);
                    invalidate();
                });
            } catch (Throwable e) {
                // Throwable, not Exception (review fix): an
                // Error in this thread must still reach the
                // completion post that clears the in-flight
                // flag.
                Log.i("PortalWeather", "radar fetch failed: " + e);
                ui.post(() -> {
                    if (gen != fetchGen) return;
                    fetchInFlight = false;
                    fetchAttempted = true;
                    fetchFailed = true;
                    invalidate();
                });
            }
        }).start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        roundPath = null;
    }

    @Override
    protected void onDraw(Canvas cv) {
        super.onDraw(cv);
        // The composite canvas is wider than the view (pan
        // margin); clip so it never bleeds under the glass
        // panels beside it.
        // Rounded panel corners (v2.59, Scott): same 28px
        // radius as the glass panels, with their hairline
        // border, so the radar reads as one of the face's
        // panels rather than a pasted rectangle.
        if (roundPath == null) {
            roundPath = new android.graphics.Path();
            roundPath.addRoundRect(new android.graphics.RectF(
                1, 1, getWidth() - 1, getHeight() - 1),
                28, 28, android.graphics.Path.Direction.CW);
        }
        cv.save();
        cv.clipPath(roundPath);
        cv.drawColor(0xFF0B0E10);
        float ox = (getWidth() - CW) / 2f + visOffX + accOffX;
        float oy = (getHeight() - CH) / 2f + visOffY + accOffY;
        if (frames.isEmpty()) {
            // Loading and dead are different states (v2.86):
            // before the first attempt settles it is loading;
            // after a failed attempt with nothing to show, the
            // panel says so instead of loading forever.
            String msg = (fetchAttempted && fetchFailed)
                ? "Radar unavailable — check connection"
                : "Loading radar…";
            textPaint.setTextAlign(Paint.Align.CENTER);
            cv.drawText(msg, getWidth() / 2f, getHeight() / 2f, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
            cv.restore();
            cv.drawRoundRect(new android.graphics.RectF(
                1, 1, getWidth() - 1, getHeight() - 1), 28, 28, borderPaint);
            return;
        }
        cv.save();
        if (visScale != 1f) {
            cv.scale(visScale, visScale, getWidth() / 2f, getHeight() / 2f);
        }
        Bitmap b = frames.get(Math.min(frameIdx, frames.size() - 1));
        cv.drawBitmap(b, ox, oy, paint);
        if (markerX >= 0 && markerX < CW && markerY >= 0 && markerY < CH) {
            dotPaint.setStyle(Paint.Style.STROKE);
            dotPaint.setStrokeWidth(3);
            cv.drawCircle(ox + markerX, oy + markerY, 13, dotPaint);
            dotPaint.setStyle(Paint.Style.FILL);
            cv.drawCircle(ox + markerX, oy + markerY, 5, dotPaint);
        }
        cv.restore();
        cv.restore();
        cv.drawRoundRect(new android.graphics.RectF(
            1, 1, getWidth() - 1, getHeight() - 1), 28, 28, borderPaint);
        // Dark chips behind the overlay text (v2.59): white
        // text vanished on the light Color map, so both the
        // frame time and the attribution sit on translucent
        // black, readable on every map style.
        Paint chip = new Paint(Paint.ANTI_ALIAS_FLAG);
        chip.setColor(0x66000000);
        if (frameIdx < frameTimes.size()) {
            String t = new SimpleDateFormat("h:mm a", Locale.US)
                .format(new Date(frameTimes.get(frameIdx) * 1000L));
            float tw = textPaint.measureText(t);
            cv.drawRoundRect(new android.graphics.RectF(
                16, 12, 24 + tw + 8, 46), 9, 9, chip);
            cv.drawText(t, 24, 37, textPaint);
        }
        String attr = "Radar © RainViewer · Map © Esri, OSM";
        float aw = textPaint.measureText(attr);
        cv.drawRoundRect(new android.graphics.RectF(
            getWidth() - aw - 32, getHeight() - 46,
            getWidth() - 16, getHeight() - 12), 9, 9, chip);
        textPaint.setTextAlign(Paint.Align.RIGHT);
        cv.drawText(attr, getWidth() - 24, getHeight() - 21, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
        // Stale + missing-layer labels (v2.86): old frames are
        // labeled with their age instead of looping as if
        // live, and a frame missing a whole layer names the
        // missing layer — precip over black is not a map, and
        // a clean map with no precip layer is not "no rain."
        int cur = Math.min(frameIdx, frames.size() - 1);
        if (lastFrameOkMs > 0
                && System.currentTimeMillis() - lastFrameOkMs > 10 * 60 * 1000L) {
            String s = "Radar stale — updated "
                + new SimpleDateFormat("h:mm a", Locale.US)
                    .format(new Date(lastFrameOkMs));
            float sw = textPaint.measureText(s);
            cv.drawRoundRect(new android.graphics.RectF(
                getWidth() - sw - 32, 12,
                getWidth() - 16, 46), 9, 9, chip);
            textPaint.setTextAlign(Paint.Align.RIGHT);
            cv.drawText(s, getWidth() - 24, 37, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
        }
        int layerState = (cur >= 0 && cur < frameLayer.size())
            ? frameLayer.get(cur) : 0;
        if (layerState != 0) {
            String s = layerState == 1
                ? "Radar layer unavailable" : "Map unavailable";
            float sw = textPaint.measureText(s);
            // Top-left, under the frame-time chip (review
            // fix): at the bottom it collided with the
            // attribution chip on the panel's narrow width.
            cv.drawRoundRect(new android.graphics.RectF(
                16, 54,
                24 + sw + 8, 88), 9, 9, chip);
            cv.drawText(s, 24, 79, textPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        pinchDet.onTouchEvent(e);
        gestureDet.onTouchEvent(e);
        if (pinching) return true;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getX(); downY = e.getY();
                accOffX = 0; accOffY = 0;
                return true;
            case MotionEvent.ACTION_MOVE:
                if (e.getPointerCount() == 1) {
                    visOffX = e.getX() - downX;
                    visOffY = e.getY() - downY;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (visOffX != 0 || visOffY != 0) {
                    double worldPx = 256.0 * (1 << zoom);
                    double dLon = -visOffX / worldPx * 360.0;
                    double cy = tileYF(centerLat, zoom) - visOffY / 256.0;
                    centerLon += dLon;
                    centerLat = latFromTile(
                        Math.max(0, Math.min((1 << zoom) - 0.001, cy)), zoom);
                    visOffX = 0; visOffY = 0;
                    fetchSuperseding();
                }
                return true;
            default:
                return true;
        }
    }
}
