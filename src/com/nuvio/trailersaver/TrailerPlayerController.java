package com.nuvio.trailersaver;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class TrailerPlayerController implements TextureView.SurfaceTextureListener {
    private static final String TAG = "NuvioTrailers";
    private static final long WEATHER_REFRESH_MS = 30L * 60L * 1000L;

    public interface Host {
        Context getHostContext();
        void finishHost();
    }

    private static class PreparedTrailer {
        final int index;
        final TrailerItem item;
        final YouTubeExtractor.StreamResult stream;
        final YouTubeMediaDataSource videoDataSource;
        final YouTubeMediaDataSource audioDataSource;
        final Bitmap logoBitmap;
        final RatingsClient.ExtraRatings extraRatings;

        PreparedTrailer(
                int index,
                TrailerItem item,
                YouTubeExtractor.StreamResult stream,
                YouTubeMediaDataSource videoDataSource,
                YouTubeMediaDataSource audioDataSource,
                Bitmap logoBitmap,
                RatingsClient.ExtraRatings extraRatings) {
            this.index = index;
            this.item = item;
            this.stream = stream;
            this.videoDataSource = videoDataSource;
            this.audioDataSource = audioDataSource;
            this.logoBitmap = logoBitmap;
            this.extraRatings = extraRatings;
        }

        void close() {
            if (videoDataSource != null) videoDataSource.close();
            if (audioDataSource != null) audioDataSource.close();
            if (logoBitmap != null && !logoBitmap.isRecycled()) {
                logoBitmap.recycle();
            }
        }
    }

    private final Host host;
    private final AppConfig config;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(4);
    private final AtomicInteger loadToken = new AtomicInteger(0);
    private final AtomicInteger prefetchToken = new AtomicInteger(0);

    private ImageView logoImage;
    private TextureView videoView;
    private TextView titleText;
    private View imdbPill;
    private TextView ratingBadge;
    private TextView rtCriticsBadge;
    private TextView rtAudienceBadge;
    private TextView metacriticBadge;
    private TextView subtitleText;
    private TextView hintText;
    private WeatherIconView weatherIcon;
    private TextView weatherText;
    private TextClock clockText;

    private Surface videoSurface;
    private MediaPlayer videoPlayer;
    private MediaPlayer audioPlayer;
    private YouTubeMediaDataSource activeVideoSource;
    private YouTubeMediaDataSource activeAudioSource;
    private Bitmap activeLogoBitmap;

    private final Object prefetchLock = new Object();
    private PreparedTrailer prefetchedNext = null;
    private boolean prefetchInFlight = false;

    private final List<TrailerItem> items = new ArrayList<>();
    private final Set<String> seenYtIds = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> seenItemIds = Collections.synchronizedSet(new HashSet<>());
    private int currentIndex = -1;
    private TrailerItem currentItem = null;
    private boolean destroyed = false;
    private int consecutiveFailures = 0;
    private int currentVideoWidth = 0;
    private int currentVideoHeight = 0;
    private float letterboxZoom = 1.0f;
    private boolean letterboxLocked = false;
    private boolean videoRevealed = false;
    private boolean probeStarted = false;
    private ValueAnimator zoomAnimator;

    private final Runnable advanceRunnable = new Runnable() {
        @Override
        public void run() {
            if (!destroyed) {
                playNext();
            }
        }
    };

    private final Runnable weatherRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!destroyed && config.showWeather) {
                refreshWeatherAsync();
                mainHandler.postDelayed(this, WEATHER_REFRESH_MS);
            }
        }
    };

    public TrailerPlayerController(Host host) {
        this.host = host;
        this.config = AppConfig.load(host.getHostContext());
    }

    public void attach(View root) {
        View backdropImage = root.findViewById(R.id.backdropImage);
        if (backdropImage != null) backdropImage.setVisibility(View.GONE);

        logoImage = root.findViewById(R.id.logoImage);
        videoView = root.findViewById(R.id.videoView);
        titleText = root.findViewById(R.id.titleText);
        imdbPill = root.findViewById(R.id.imdbPill);
        ratingBadge = root.findViewById(R.id.ratingBadge);
        rtCriticsBadge = root.findViewById(R.id.rtCriticsBadge);
        rtAudienceBadge = root.findViewById(R.id.rtAudienceBadge);
        metacriticBadge = root.findViewById(R.id.metacriticBadge);
        subtitleText = root.findViewById(R.id.subtitleText);
        hintText = root.findViewById(R.id.hintText);
        weatherIcon = root.findViewById(R.id.weatherIcon);
        weatherText = root.findViewById(R.id.weatherText);
        clockText = root.findViewById(R.id.clockText);

        String clockFmt = config.use24Hour ? "HH:mm" : "h:mm a";
        clockText.setFormat12Hour(clockFmt);
        clockText.setFormat24Hour(clockFmt);
        applyClockStyle();

        if (AppConfig.OK_ACTION_STREMIO.equals(config.okAction)) {
            hintText.setText("OK to open in Stremio  •  ▶ Next");
        } else if (AppConfig.OK_ACTION_YOUTUBE.equals(config.okAction)) {
            hintText.setText("OK to watch on YouTube  •  ▶ Next");
        } else if (AppConfig.OK_ACTION_EXIT.equals(config.okAction)) {
            hintText.setText("▶ Next Trailer  •  Back to Exit");
        } else {
            hintText.setText("OK to open in Nuvio  •  ▶ Next");
        }

        titleText.setText("");
        subtitleText.setText("");
        if (imdbPill != null) imdbPill.setVisibility(View.GONE);
        rtCriticsBadge.setVisibility(View.GONE);
        rtAudienceBadge.setVisibility(View.GONE);
        if (metacriticBadge != null) metacriticBadge.setVisibility(View.GONE);
        logoImage.setVisibility(View.GONE);
        if (weatherIcon != null) weatherIcon.setVisibility(View.GONE);

        videoView.setSurfaceTextureListener(this);
        if (videoView.isAvailable()) {
            videoSurface = new Surface(videoView.getSurfaceTexture());
        }

        if (config.showWeather) {
            refreshWeatherAsync();
            mainHandler.postDelayed(weatherRefreshRunnable, WEATHER_REFRESH_MS);
        }

        loadCatalogAsync();
    }

    private void applyClockStyle() {
        if (clockText == null) return;
        clockText.setTextSize(TypedValue.COMPLEX_UNIT_SP, config.clockSizeSp);
        switch (config.clockWeight) {
            case 0: // Thin
                clockText.setTypeface(Typeface.create("sans-serif-thin", Typeface.NORMAL));
                break;
            case 2: // Regular
                clockText.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
                break;
            case 3: // Medium
                clockText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                break;
            case 4: // Bold
                clockText.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
                break;
            case 1: // Light (default)
            default:
                clockText.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
                break;
        }
    }

    private void refreshWeatherAsync() {
        executor.execute(() -> {
            WeatherClient.WeatherInfo info = WeatherClient.fetchWeather(host.getHostContext(), config.useFahrenheit);
            if (destroyed || info == null || info.label == null || info.label.isEmpty()) return;
            mainHandler.post(() -> {
                if (destroyed || weatherText == null) return;
                weatherText.setText(info.label + "  •  ");
                weatherText.setVisibility(View.VISIBLE);
                if (weatherIcon != null) {
                    weatherIcon.setWmoWeather(info.wmoCode, info.isDay);
                    weatherIcon.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void loadCatalogAsync() {
        executor.execute(() -> {
            final Context ctx = host.getHostContext();

            // 0. Fast-start from cached full mixed pool (600+ Hollywood + Tamil + Malayalam + Indo Horror)
            //    so screensaver NEVER gets stuck repeating the same top-40 trending list!
            List<TrailerItem> snap = RegionalCatalogClient.loadPoolSnapshot(ctx, config);
            if (snap != null && snap.size() >= 25 && (config.customMovies == null || config.customMovies.isEmpty())) {
                final List<TrailerItem> ordered = WatchedHistory.prioritizeUnwatched(ctx, snap, true);
                if (destroyed) return;
                mainHandler.post(() -> {
                    if (destroyed) return;
                    synchronized (items) {
                        items.clear();
                        items.addAll(ordered);
                    }
                    int seenCount = WatchedHistory.getSeenCount(ctx);
                    Log.i(TAG, "Instant mixed pool ready from cache: " + ordered.size()
                            + " rated trailers (no-repeat seen=" + seenCount + ")");
                    playNext();
                });
                return;
            }

            // Dedicated regional / horror feeds
            if (AppConfig.FEED_TAMIL_MALAYALAM.equals(config.feed)
                    || AppConfig.FEED_INDO_HORROR.equals(config.feed)) {
                List<TrailerItem> reg = AppConfig.FEED_TAMIL_MALAYALAM.equals(config.feed)
                        ? RegionalCatalogClient.fetchTamilAndMalayalam(ctx, seenYtIds, seenItemIds)
                        : RegionalCatalogClient.fetchIndoHorror(ctx, seenYtIds, seenItemIds);
                RegionalCatalogClient.savePoolSnapshot(ctx, config, reg);
                final List<TrailerItem> ordered = WatchedHistory.prioritizeUnwatched(ctx, reg, true);
                if (destroyed) return;
                mainHandler.post(() -> {
                    if (destroyed) return;
                    synchronized (items) {
                        items.clear();
                        items.addAll(ordered);
                    }
                    Log.i(TAG, "Regional feed ready: " + ordered.size() + " trailers (" + config.feed + ")");
                    if (ordered.isEmpty()) {
                        titleText.setText("No trailers available");
                        subtitleText.setText("Check internet connection");
                        return;
                    }
                    playNext();
                });
                return;
            }

            // 1. Load primary catalog fast (~40 rated trailers) so video starts right away
            List<TrailerItem> primaryRaw = CinemetaClient.fetchUrls(
                    ctx,
                    config,
                    CinemetaClient.buildPrimaryUrls(config),
                    seenYtIds,
                    seenItemIds,
                    true);
            final List<TrailerItem> primary = WatchedHistory.prioritizeUnwatched(ctx, primaryRaw, false);

            if (destroyed) return;
            mainHandler.post(() -> {
                if (destroyed) return;
                synchronized (items) {
                    items.clear();
                    items.addAll(primary);
                }
                int seenCount = WatchedHistory.getSeenCount(ctx);
                Log.i(TAG, "Primary catalog ready: " + primary.size() + " rated trailers (no-repeat seen=" + seenCount + ")");
                if (primary.isEmpty()) {
                    titleText.setText("No trailers available");
                    subtitleText.setText("Check internet connection");
                    return;
                }
                playNext();
            });

            // 2. Expand in background: all Cinemeta genres + Tamil + Malayalam + Indonesian Horror!
            List<TrailerItem> combinedExtra = new ArrayList<>();
            List<String> expansionUrls = CinemetaClient.buildExpansionUrls(config);
            if (!expansionUrls.isEmpty() && !destroyed) {
                combinedExtra.addAll(CinemetaClient.fetchUrls(
                        ctx, config, expansionUrls, seenYtIds, seenItemIds, false));
            }

            boolean includeRegional = (AppConfig.FEED_TRENDING_MOVIES.equals(config.feed)
                    || AppConfig.FEED_MIXED.equals(config.feed))
                    && (config.genre == null || config.genre.equalsIgnoreCase("All"));
            if (includeRegional && !destroyed) {
                combinedExtra.addAll(RegionalCatalogClient.fetchTamilAndMalayalam(ctx, seenYtIds, seenItemIds));
                if (!destroyed) {
                    combinedExtra.addAll(RegionalCatalogClient.fetchIndoHorror(ctx, seenYtIds, seenItemIds));
                }
            }

            if (!destroyed && !combinedExtra.isEmpty()) {
                // Save full combined pool snapshot so next launch starts mixed from trailer #1!
                List<TrailerItem> fullPool = new ArrayList<>(primary.size() + combinedExtra.size());
                fullPool.addAll(primary);
                fullPool.addAll(combinedExtra);
                RegionalCatalogClient.savePoolSnapshot(ctx, config, fullPool);

                mainHandler.post(() -> {
                    if (destroyed) return;
                    int newSize;
                    synchronized (items) {
                        // Mix the newly loaded expansion + regional movies RIGHT INTO the upcoming queue
                        // so trailer #2+ already draws from Tamil, Malayalam, Indo Horror & all genres!
                        int tailStart = Math.min(items.size(), Math.max(0, currentIndex + 1));
                        List<TrailerItem> tail = new ArrayList<>(items.subList(tailStart, items.size()));
                        tail.addAll(combinedExtra);
                        List<TrailerItem> mixedTail = WatchedHistory.prioritizeUnwatched(ctx, tail, false);
                        while (items.size() > tailStart) {
                            items.remove(items.size() - 1);
                        }
                        items.addAll(mixedTail);
                        newSize = items.size();
                    }
                    Log.i(TAG, "Expanded & mixed trailer pool to " + newSize + " unique rated trailers (incl. Tamil, Malayalam & Indo Horror)");
                });
            }
        });
    }

    public void playNext() {
        if (destroyed || items.isEmpty()) return;

        PreparedTrailer ready = takePrefetched();
        if (ready != null) {
            currentIndex = ready.index;
            playPrepared(ready);
            return;
        }

        currentIndex = (currentIndex + 1) % items.size();
        playIndex(currentIndex);
    }

    public void playPrevious() {
        if (destroyed || items.isEmpty()) return;
        clearPrefetched();
        currentIndex = (currentIndex - 1 + items.size()) % items.size();
        playIndex(currentIndex);
    }

    private void applyMetadataUi(TrailerItem item, Bitmap logoBmp, RatingsClient.ExtraRatings extra) {
        // Swap logo bitmap safely
        if (activeLogoBitmap != null && activeLogoBitmap != logoBmp && !activeLogoBitmap.isRecycled()) {
            logoImage.setImageDrawable(null);
            activeLogoBitmap.recycle();
            activeLogoBitmap = null;
        }

        if (config.showLogos && logoBmp != null && !logoBmp.isRecycled()) {
            activeLogoBitmap = logoBmp;
            logoImage.setImageBitmap(logoBmp);
            logoImage.setVisibility(View.VISIBLE);
            titleText.setVisibility(View.GONE);
        } else {
            if (logoBmp != null && !logoBmp.isRecycled()) {
                logoBmp.recycle();
            }
            logoImage.setImageDrawable(null);
            logoImage.setVisibility(View.GONE);
            titleText.setText(item.title);
            titleText.setVisibility(View.VISIBLE);
        }

        if (item.imdbRating != null && !item.imdbRating.isEmpty() && !"N/A".equalsIgnoreCase(item.imdbRating)) {
            ratingBadge.setText(item.imdbRating);
            if (imdbPill != null) imdbPill.setVisibility(View.VISIBLE);
        } else {
            if (imdbPill != null) imdbPill.setVisibility(View.GONE);
        }

        applyExtraRatingsUi(extra);
        subtitleText.setText(item.getSubtitle());
    }

    private void applyExtraRatingsUi(RatingsClient.ExtraRatings extra) {
        if (rtCriticsBadge != null) {
            if (extra != null && extra.rtCritics >= 0) {
                boolean fresh = extra.rtCritics >= 60;
                rtCriticsBadge.setBackgroundResource(R.drawable.satin_pill_bg);
                rtCriticsBadge.setCompoundDrawablesRelativeWithIntrinsicBounds(
                        fresh ? R.drawable.ic_rt_tomato : R.drawable.ic_rt_splat, 0, 0, 0);
                rtCriticsBadge.setTextColor(0xFFF8FAFC);
                rtCriticsBadge.setText(extra.rtCritics + "%");
                rtCriticsBadge.setVisibility(View.VISIBLE);
            } else {
                rtCriticsBadge.setVisibility(View.GONE);
            }
        }

        if (rtAudienceBadge != null) {
            if (extra != null && extra.rtAudience >= 0) {
                rtAudienceBadge.setBackgroundResource(R.drawable.satin_pill_bg);
                rtAudienceBadge.setCompoundDrawablesRelativeWithIntrinsicBounds(
                        R.drawable.ic_rt_popcorn, 0, 0, 0);
                rtAudienceBadge.setTextColor(0xFFF8FAFC);
                rtAudienceBadge.setText(extra.rtAudience + "%");
                rtAudienceBadge.setVisibility(View.VISIBLE);
            } else {
                rtAudienceBadge.setVisibility(View.GONE);
            }
        }

        if (metacriticBadge != null) {
            if (extra != null && extra.metacritic >= 0) {
                int iconRes = extra.metacritic >= 61
                        ? R.drawable.ic_metacritic_green
                        : (extra.metacritic >= 40 ? R.drawable.ic_metacritic_yellow : R.drawable.ic_metacritic_red);
                metacriticBadge.setBackgroundResource(R.drawable.satin_pill_bg);
                metacriticBadge.setCompoundDrawablesRelativeWithIntrinsicBounds(iconRes, 0, 0, 0);
                metacriticBadge.setTextColor(0xFFF8FAFC);
                metacriticBadge.setText(String.valueOf(extra.metacritic));
                metacriticBadge.setVisibility(View.VISIBLE);
            } else {
                metacriticBadge.setVisibility(View.GONE);
            }
        }
    }

    private void playPrepared(PreparedTrailer ready) {
        if (destroyed) {
            ready.close();
            return;
        }
        mainHandler.removeCallbacks(advanceRunnable);
        final int token = loadToken.incrementAndGet();
        currentItem = ready.item;
        currentVideoWidth = 0;
        currentVideoHeight = 0;
        letterboxZoom = 1.0f;
        letterboxLocked = false;
        videoRevealed = false;
        probeStarted = false;
        if (zoomAnimator != null) {
            zoomAnimator.cancel();
            zoomAnimator = null;
        }

        Log.i(TAG, "Instant switch to pre-buffered trailer: " + ready.item.title);
        videoView.animate().cancel();
        videoView.setAlpha(0f);
        releasePlayers();

        applyMetadataUi(ready.item, ready.logoBitmap, ready.extraRatings);
        if (ready.extraRatings == null) {
            loadExtraRatingsAsync(ready.item, token);
        }
        startPlayback(ready.stream, ready.videoDataSource, ready.audioDataSource, token);
    }

    private void playIndex(int idx) {
        if (destroyed || items.isEmpty()) return;
        mainHandler.removeCallbacks(advanceRunnable);

        final int token = loadToken.incrementAndGet();
        currentVideoWidth = 0;
        currentVideoHeight = 0;
        letterboxZoom = 1.0f;
        letterboxLocked = false;
        videoRevealed = false;
        probeStarted = false;
        if (zoomAnimator != null) {
            zoomAnimator.cancel();
            zoomAnimator = null;
        }

        videoView.animate().cancel();
        videoView.setAlpha(0f);
        releasePlayers();

        executor.execute(() -> {
            PreparedTrailer prepared = prepareInBackground(idx, token, false);
            if (destroyed || token != loadToken.get()) {
                if (prepared != null) prepared.close();
                return;
            }
            if (prepared == null) {
                mainHandler.post(() -> onTrailerUnavailable(token));
                return;
            }
            mainHandler.post(() -> {
                if (destroyed || token != loadToken.get()) {
                    prepared.close();
                    return;
                }
                currentIndex = prepared.index;
                currentItem = prepared.item;
                applyMetadataUi(prepared.item, prepared.logoBitmap, prepared.extraRatings);
                if (prepared.logoBitmap == null && config.showLogos && !prepared.item.logoUrl.isEmpty()) {
                    loadLogoAsync(prepared.item, token);
                }
                if (prepared.extraRatings == null) {
                    loadExtraRatingsAsync(prepared.item, token);
                }
                startPlayback(prepared.stream, prepared.videoDataSource, prepared.audioDataSource, token);
            });
        });
    }

    private PreparedTrailer prepareInBackground(int startIdx, int token, boolean isPrefetch) {
        int total;
        synchronized (items) {
            total = items.size();
        }
        if (total == 0) return null;
        int maxTries = Math.min(total, 8);
        for (int attempt = 0; attempt < maxTries; attempt++) {
            if (destroyed) return null;
            if (!isPrefetch && token != loadToken.get()) return null;
            if (isPrefetch && token != prefetchToken.get()) return null;

            int idx;
            TrailerItem item;
            synchronized (items) {
                if (items.isEmpty()) return null;
                idx = (startIdx + attempt) % items.size();
                item = items.get(idx);
            }
            YouTubeExtractor.StreamResult stream = YouTubeExtractor.extract(item.youtubeId);
            if (stream == null || stream.videoUrl == null) continue;

            YouTubeMediaDataSource vds = null;
            if (stream.videoSize > 0) {
                vds = new YouTubeMediaDataSource(stream.videoUrl, stream.userAgent, stream.videoSize);
                if (!vds.prefetchFirstChunk(!isPrefetch)) {
                    vds.close();
                    continue;
                }
            }

            YouTubeMediaDataSource ads = null;
            if (!config.muted && stream.audioUrl != null && !stream.audioUrl.isEmpty() && stream.audioSize > 0) {
                ads = new YouTubeMediaDataSource(stream.audioUrl, stream.userAgent, stream.audioSize);
                ads.prefetchFirstChunk(!isPrefetch);
            }

            Bitmap logoBmp = null;
            if (isPrefetch && config.showLogos && !item.logoUrl.isEmpty()) {
                logoBmp = downloadLogoBitmap(item.logoUrl);
            }

            RatingsClient.ExtraRatings extraRatings = null;
            if (isPrefetch) {
                extraRatings = RatingsClient.fetch(host.getHostContext(), item);
            }

            return new PreparedTrailer(idx, item, stream, vds, ads, logoBmp, extraRatings);
        }
        return null;
    }

    private void loadLogoAsync(TrailerItem item, int token) {
        executor.execute(() -> {
            Bitmap bmp = downloadLogoBitmap(item.logoUrl);
            if (bmp == null) return;
            mainHandler.post(() -> {
                if (destroyed || token != loadToken.get() || currentItem != item) {
                    if (!bmp.isRecycled()) bmp.recycle();
                    return;
                }
                if (activeLogoBitmap != null && activeLogoBitmap != bmp && !activeLogoBitmap.isRecycled()) {
                    logoImage.setImageDrawable(null);
                    activeLogoBitmap.recycle();
                }
                activeLogoBitmap = bmp;
                logoImage.setImageBitmap(bmp);
                logoImage.setVisibility(View.VISIBLE);
                titleText.setVisibility(View.GONE);
            });
        });
    }

    private void loadExtraRatingsAsync(TrailerItem item, int token) {
        executor.execute(() -> {
            RatingsClient.ExtraRatings extra = RatingsClient.fetch(host.getHostContext(), item);
            if (destroyed || extra == null || !extra.hasAny()) return;
            mainHandler.post(() -> {
                if (destroyed || token != loadToken.get() || currentItem != item) return;
                applyExtraRatingsUi(extra);
                Log.i(TAG, "Ratings loaded for " + item.title
                        + ": RT=" + extra.rtCritics + "%/" + extra.rtAudience + "% MC=" + extra.metacritic);
            });
        });
    }

    private static Bitmap downloadLogoBitmap(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = Ipv4Http.openGetWithRedirects(urlStr, 2500, 3500, "NuvioTrailers/1.0");
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            try (InputStream is = conn.getInputStream()) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp = BitmapFactory.decodeStream(is, null, opts);
                if (bmp != null && bmp.getWidth() >= 32 && bmp.getHeight() >= 12) {
                    return bmp;
                }
                if (bmp != null) bmp.recycle();
                return null;
            }
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void schedulePrefetchNext() {
        int size;
        synchronized (items) {
            size = items.size();
        }
        if (destroyed || size <= 1) return;
        synchronized (prefetchLock) {
            if (prefetchedNext != null || prefetchInFlight) return;
            prefetchInFlight = true;
        }
        final int pToken = prefetchToken.incrementAndGet();
        final int nextIdx = (currentIndex + 1) % size;

        executor.execute(() -> {
            try {
                PreparedTrailer ready = prepareInBackground(nextIdx, pToken, true);
                if (ready == null) return;
                if (destroyed || pToken != prefetchToken.get()) {
                    ready.close();
                    return;
                }
                synchronized (prefetchLock) {
                    if (prefetchedNext != null) {
                        prefetchedNext.close();
                    }
                    prefetchedNext = ready;
                }
                String rtTag = "";
                if (ready.extraRatings != null && ready.extraRatings.hasAny()) {
                    rtTag = " (+RT " + ready.extraRatings.rtCritics + "%/" + ready.extraRatings.rtAudience
                            + "% MC " + ready.extraRatings.metacritic + ")";
                }
                Log.i(TAG, "Pre-loaded & buffered next trailer in RAM: " + ready.item.title
                        + (ready.logoBitmap != null ? " (+logo)" : "") + rtTag);
            } finally {
                synchronized (prefetchLock) {
                    if (pToken == prefetchToken.get()) {
                        prefetchInFlight = false;
                    }
                }
            }
        });
    }

    private PreparedTrailer takePrefetched() {
        synchronized (prefetchLock) {
            PreparedTrailer p = prefetchedNext;
            prefetchedNext = null;
            return p;
        }
    }

    private void clearPrefetched() {
        prefetchToken.incrementAndGet();
        synchronized (prefetchLock) {
            prefetchInFlight = false;
            if (prefetchedNext != null) {
                prefetchedNext.close();
                prefetchedNext = null;
            }
        }
    }

    private void onTrailerUnavailable(int token) {
        if (destroyed || token != loadToken.get()) return;
        consecutiveFailures++;
        long delay = consecutiveFailures >= 5 ? 1500L : 300L;
        if (consecutiveFailures >= 5) consecutiveFailures = 0;
        mainHandler.postDelayed(advanceRunnable, delay);
    }

    private void startPlayback(
            YouTubeExtractor.StreamResult stream,
            YouTubeMediaDataSource videoDs,
            YouTubeMediaDataSource audioDs,
            int token) {
        if (videoSurface == null) {
            mainHandler.postDelayed(() -> {
                if (!destroyed && token == loadToken.get()) {
                    startPlayback(stream, videoDs, audioDs, token);
                } else {
                    if (videoDs != null) videoDs.close();
                    if (audioDs != null) audioDs.close();
                }
            }, 200);
            return;
        }

        releasePlayers();

        try {
            final MediaPlayer mp = new MediaPlayer();
            videoPlayer = mp;
            activeVideoSource = videoDs;
            mp.setSurface(videoSurface);
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());

            if (videoDs != null) {
                mp.setDataSource(videoDs);
            } else {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", stream.userAgent);
                mp.setDataSource(host.getHostContext(), Uri.parse(stream.videoUrl), headers);
            }

            if (config.muted) {
                mp.setVolume(0f, 0f);
            }

            mp.setOnVideoSizeChangedListener((player, width, height) -> {
                if (!destroyed && token == loadToken.get() && width > 0 && height > 0) {
                    currentVideoWidth = width;
                    currentVideoHeight = height;
                    applyCenterCropTransform(width, height, letterboxZoom);
                }
            });

            mp.setOnInfoListener((player, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START && token == loadToken.get()) {
                    Log.i(TAG, "Video rendering started (hidden for pre-crop)!");
                    consecutiveFailures = 0;
                    if (currentItem != null) {
                        WatchedHistory.markWatched(host.getHostContext(), currentItem);
                    }
                    beginPreCropAndReveal(token);
                    schedulePrefetchNext();
                    return true;
                }
                return false;
            });

            mp.setOnPreparedListener(player -> {
                if (destroyed || token != loadToken.get()) {
                    releasePlayers();
                    return;
                }
                Log.i(TAG, "MediaPlayer prepared! duration=" + player.getDuration() + "ms");
                int duration = player.getDuration();
                if (duration > 35000) {
                    try {
                        player.seekTo(5000);
                    } catch (Exception ignored) {
                    }
                }
                player.start();
                schedulePrefetchNext();

                // Safety net if a decoder skips MEDIA_INFO_VIDEO_RENDERING_START
                mainHandler.postDelayed(() -> {
                    if (!destroyed && token == loadToken.get() && !probeStarted) {
                        beginPreCropAndReveal(token);
                    }
                }, 420);

                if (!config.muted && (audioDs != null || (stream.audioUrl != null && !stream.audioUrl.isEmpty()))) {
                    startAudioTrack(stream.audioUrl, audioDs, stream.userAgent, duration > 35000 ? 5000 : 0, token);
                }

                if (config.clipDurationSec > 0) {
                    mainHandler.removeCallbacks(advanceRunnable);
                    mainHandler.postDelayed(advanceRunnable, config.clipDurationSec * 1000L);
                }
            });

            mp.setOnCompletionListener(player -> {
                if (!destroyed && token == loadToken.get()) {
                    playNext();
                }
            });

            mp.setOnErrorListener((player, what, extra) -> {
                Log.w(TAG, "MediaPlayer error what=" + what + " extra=" + extra);
                if (!destroyed && token == loadToken.get()) {
                    onTrailerUnavailable(token);
                }
                return true;
            });

            mp.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "Failed to start MediaPlayer: " + e.getMessage());
            onTrailerUnavailable(token);
        }
    }

    private void startAudioTrack(
            String audioUrl,
            YouTubeMediaDataSource audioDs,
            String userAgent,
            int seekMs,
            int token) {
        try {
            MediaPlayer ap = new MediaPlayer();
            audioPlayer = ap;
            activeAudioSource = audioDs;
            ap.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            if (audioDs != null) {
                ap.setDataSource(audioDs);
            } else {
                Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", userAgent);
                ap.setDataSource(host.getHostContext(), Uri.parse(audioUrl), headers);
            }
            ap.setOnPreparedListener(player -> {
                if (destroyed || token != loadToken.get()) {
                    try { player.release(); } catch (Exception ignored) {}
                    return;
                }
                try {
                    if (videoPlayer != null && videoPlayer.isPlaying()) {
                        player.seekTo(videoPlayer.getCurrentPosition());
                    } else if (seekMs > 0) {
                        player.seekTo(seekMs);
                    }
                    player.start();
                } catch (Exception ignored) {
                }
            });
            ap.setOnErrorListener((player, what, extra) -> true);
            ap.prepareAsync();
        } catch (Exception ignored) {
        }
    }

    private static final int SCAN_TOO_DARK = 0;
    private static final int SCAN_FULL_16_9 = 1;
    private static final int SCAN_CROPPED = 2;

    private void beginPreCropAndReveal(int token) {
        if (destroyed || token != loadToken.get() || probeStarted) return;
        probeStarted = true;

        if (!config.fillScreen) {
            revealVideo(token);
            return;
        }
        // Natively widescreen streams (no baked-in bars) are already center-cropped by onVideoSizeChanged
        if (currentVideoWidth > 0 && currentVideoHeight > 0
                && ((float) currentVideoWidth / currentVideoHeight) > 1.85f) {
            letterboxLocked = true;
            revealVideo(token);
            return;
        }

        // Probe decoded frames while TextureView is still alpha=0f so black bars are cropped BEFORE reveal!
        mainHandler.postDelayed(() -> probeLetterboxThenReveal(token, 0), 50);
    }

    private void probeLetterboxThenReveal(int token, int attempt) {
        if (destroyed || token != loadToken.get()) return;
        if (videoRevealed) return;

        int res = detectLetterboxAndZoom(token, false);
        if (res == SCAN_CROPPED) {
            Log.i(TAG, "Pre-cropped before reveal (attempt=" + attempt + ", zoom=" + letterboxZoom + ")");
            revealVideo(token);
            return;
        }
        if (res == SCAN_FULL_16_9) {
            letterboxLocked = true;
            revealVideo(token);
            return;
        }
        // Frame was too dark (fade-in/black frame) — retry briefly while staying hidden
        if (attempt < 5) {
            mainHandler.postDelayed(() -> probeLetterboxThenReveal(token, attempt + 1), 110);
        } else {
            revealVideo(token);
            // One gentle animated fallback check in case a long dark intro clears later
            mainHandler.postDelayed(() -> {
                if (!destroyed && token == loadToken.get() && !letterboxLocked) {
                    detectLetterboxAndZoom(token, true);
                }
            }, 2000);
        }
    }

    private void revealVideo(int token) {
        if (destroyed || token != loadToken.get() || videoRevealed) return;
        videoRevealed = true;
        Log.i(TAG, "Revealing pre-cropped video (zoom=" + letterboxZoom + ")");
        videoView.animate().cancel();
        videoView.animate().alpha(1f).setDuration(320).start();
    }

    private int detectLetterboxAndZoom(int token, boolean animateZoom) {
        if (!config.fillScreen || !videoView.isAvailable()) return SCAN_FULL_16_9;
        final int w = 160;
        final int h = 90;
        Bitmap bmp = null;
        try {
            bmp = videoView.getBitmap(w, h);
            if (bmp == null) return SCAN_TOO_DARK;

            int[] pixels = new int[w * h];
            bmp.getPixels(pixels, 0, w, 0, 0, w, h);

            long centerLumaSum = 0;
            int centerCount = 0;
            for (int y = 28; y < 62; y += 2) {
                for (int x = 16; x < w - 16; x += 4) {
                    centerLumaSum += pixelLuma(pixels[y * w + x]);
                    centerCount++;
                }
            }
            if (centerCount == 0 || (centerLumaSum / centerCount) < 14) {
                return SCAN_TOO_DARK;
            }

            int topBars = 0;
            for (int y = 0; y < 22; y++) {
                if (isBlackBarRow(pixels, w, y)) topBars++;
                else break;
            }

            int bottomBars = 0;
            for (int y = h - 1; y >= h - 22; y--) {
                if (isBlackBarRow(pixels, w, y)) bottomBars++;
                else break;
            }

            if (topBars >= 2 && bottomBars >= 2) {
                int bars = Math.min(14, Math.max(topBars, bottomBars));
                if (bars >= 4) {
                    float visibleRatio = (h - 2f * (bars + 1f)) / (float) h;
                    if (visibleRatio > 0.55f && visibleRatio < 0.96f) {
                        final float targetZoom = Math.min(1.45f, 1.0f / visibleRatio);
                        letterboxLocked = true;
                        Log.i(TAG, "Letterbox cropped: top=" + topBars + " bottom=" + bottomBars + " -> zoom=" + targetZoom);
                        if (animateZoom) {
                            animateLetterboxZoom(token, letterboxZoom, targetZoom);
                        } else {
                            letterboxZoom = targetZoom;
                            applyCenterCropTransform(currentVideoWidth, currentVideoHeight, letterboxZoom);
                        }
                        return SCAN_CROPPED;
                    }
                }
            }
            return SCAN_FULL_16_9;
        } catch (Exception ignored) {
            return SCAN_TOO_DARK;
        } finally {
            if (bmp != null) bmp.recycle();
        }
    }

    private void animateLetterboxZoom(int token, float fromZoom, float toZoom) {
        if (zoomAnimator != null) zoomAnimator.cancel();
        zoomAnimator = ValueAnimator.ofFloat(fromZoom, toZoom);
        zoomAnimator.setDuration(260);
        zoomAnimator.addUpdateListener(anim -> {
            if (destroyed || token != loadToken.get()) {
                anim.cancel();
                return;
            }
            letterboxZoom = (Float) anim.getAnimatedValue();
            applyCenterCropTransform(currentVideoWidth, currentVideoHeight, letterboxZoom);
        });
        zoomAnimator.start();
    }

    private static boolean isBlackBarRow(int[] pixels, int w, int y) {
        int darkCount = 0;
        int total = 0;
        long lumaSum = 0;
        int rowOff = y * w;
        for (int x = 8; x < w - 8; x += 2) {
            int luma = pixelLuma(pixels[rowOff + x]);
            lumaSum += luma;
            if (luma <= 18) darkCount++;
            total++;
        }
        return total > 0 && (lumaSum / total) <= 12 && (darkCount * 100 / total) >= 92;
    }

    private static int pixelLuma(int color) {
        int r = (color >> 16) & 0xFF;
        int g = (color >> 8) & 0xFF;
        int b = color & 0xFF;
        return (r * 299 + g * 587 + b * 114) / 1000;
    }

    private void applyCenterCropTransform(int videoWidth, int videoHeight, float extraZoom) {
        int viewWidth = videoView.getWidth();
        int viewHeight = videoView.getHeight();
        if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return;

        float viewRatio = (float) viewWidth / viewHeight;
        float videoRatio = (float) videoWidth / videoHeight;

        float scaleX = 1f;
        float scaleY = 1f;
        if (config.fillScreen) {
            if (videoRatio > viewRatio) {
                scaleX = videoRatio / viewRatio;
            } else {
                scaleY = viewRatio / videoRatio;
            }
            scaleX *= extraZoom;
            scaleY *= extraZoom;
        } else {
            if (videoRatio > viewRatio) {
                scaleY = viewRatio / videoRatio;
            } else {
                scaleX = videoRatio / viewRatio;
            }
        }

        Matrix matrix = new Matrix();
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f);
        videoView.setTransform(matrix);
    }

    public boolean handleKeyEvent(KeyEvent event) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        int keyCode = event.getKeyCode();

        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_MEDIA_NEXT) {
            playNext();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            playPrevious();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (!AppConfig.OK_ACTION_EXIT.equals(config.okAction) && currentItem != null) {
                openCurrentItem(currentItem);
                host.finishHost();
                return true;
            }
            host.finishHost();
            return true;
        }
        host.finishHost();
        return true;
    }

    private void openCurrentItem(TrailerItem item) {
        Context ctx = host.getHostContext();
        if (AppConfig.OK_ACTION_YOUTUBE.equals(config.okAction) && !item.youtubeId.isEmpty()) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + item.youtubeId));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(intent);
                return;
            } catch (Exception ignored) {
            }
        }
        if (AppConfig.OK_ACTION_STREMIO.equals(config.okAction) && !item.id.isEmpty()) {
            Uri uri = Uri.parse("stremio:///detail/" + item.type + "/" + item.id);
            String[] pkgs = { "com.stremio.one", null };
            for (String pkg : pkgs) {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (pkg != null) intent.setPackage(pkg);
                    ctx.startActivity(intent);
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        if (!item.id.isEmpty()) {
            Uri uri = Uri.parse("nuvio://detail/" + item.type + "/" + item.id);
            String[] pkgs = { "com.nuvio.tv.launcher", "com.nuvio.tv", null };
            for (String pkg : pkgs) {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (pkg != null) intent.setPackage(pkg);
                    ctx.startActivity(intent);
                    return;
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void releasePlayers() {
        if (videoPlayer != null) {
            try { videoPlayer.stop(); } catch (Exception ignored) {}
            try { videoPlayer.reset(); } catch (Exception ignored) {}
            try { videoPlayer.release(); } catch (Exception ignored) {}
            videoPlayer = null;
        }
        if (audioPlayer != null) {
            try { audioPlayer.stop(); } catch (Exception ignored) {}
            try { audioPlayer.reset(); } catch (Exception ignored) {}
            try { audioPlayer.release(); } catch (Exception ignored) {}
            audioPlayer = null;
        }
        if (activeVideoSource != null) {
            activeVideoSource.close();
            activeVideoSource = null;
        }
        if (activeAudioSource != null) {
            activeAudioSource.close();
            activeAudioSource = null;
        }
    }

    public void destroy() {
        destroyed = true;
        loadToken.incrementAndGet();
        clearPrefetched();
        mainHandler.removeCallbacksAndMessages(null);
        releasePlayers();
        if (activeLogoBitmap != null && !activeLogoBitmap.isRecycled()) {
            if (logoImage != null) logoImage.setImageDrawable(null);
            activeLogoBitmap.recycle();
            activeLogoBitmap = null;
        }
        if (videoSurface != null) {
            try { videoSurface.release(); } catch (Exception ignored) {}
            videoSurface = null;
        }
        executor.shutdownNow();
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
        videoSurface = new Surface(surface);
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
        if (currentVideoWidth > 0 && currentVideoHeight > 0) {
            applyCenterCropTransform(currentVideoWidth, currentVideoHeight, letterboxZoom);
        }
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
        releasePlayers();
        if (videoSurface != null) {
            try { videoSurface.release(); } catch (Exception ignored) {}
            videoSurface = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture surface) {
    }
}
