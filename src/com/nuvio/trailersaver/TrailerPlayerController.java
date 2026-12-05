package com.nuvio.trailersaver;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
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
        final List<CastClient.CastMember> castMembers;

        PreparedTrailer(
                int index,
                TrailerItem item,
                YouTubeExtractor.StreamResult stream,
                YouTubeMediaDataSource videoDataSource,
                YouTubeMediaDataSource audioDataSource,
                Bitmap logoBitmap,
                RatingsClient.ExtraRatings extraRatings,
                List<CastClient.CastMember> castMembers) {
            this.index = index;
            this.item = item;
            this.stream = stream;
            this.videoDataSource = videoDataSource;
            this.audioDataSource = audioDataSource;
            this.logoBitmap = logoBitmap;
            this.extraRatings = extraRatings;
            this.castMembers = castMembers;
        }

        void close() {
            if (videoDataSource != null) videoDataSource.close();
            if (audioDataSource != null) audioDataSource.close();
            if (logoBitmap != null && !logoBitmap.isRecycled()) {
                logoBitmap.recycle();
            }
            if (castMembers != null) {
                for (CastClient.CastMember m : castMembers) {
                    if (m != null) m.recycle();
                }
            }
        }
    }

    private final Host host;
    private final AppConfig config;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(5);
    private final ExecutorService prefetchExecutor = Executors.newFixedThreadPool(2);
    private final ExecutorService assetPool = Executors.newCachedThreadPool();
    private final AtomicInteger loadToken = new AtomicInteger(0);
    private final AtomicInteger prefetchToken = new AtomicInteger(0);

    private ImageView logoImage;
    private TextureView videoView;
    private View videoCurtain;
    private TextView titleText;
    private View imdbPill;
    private TextView ratingBadge;
    private TextView rtCriticsBadge;
    private TextView rtAudienceBadge;
    private TextView metacriticBadge;
    private LinearLayout castContainer;
    private TextView subtitleText;
    private TextView hintText;
    private WeatherIconView weatherIcon;
    private TextView weatherText;
    private TextClock clockText;
    private TextView statusPill;

    private Surface videoSurface;
    private MediaPlayer videoPlayer;
    private MediaPlayer audioPlayer;
    private YouTubeMediaDataSource activeVideoSource;
    private YouTubeMediaDataSource activeAudioSource;
    private YouTubeExtractor.StreamResult currentStream;
    private Bitmap activeLogoBitmap;

    private boolean videoPrepared = false;
    private boolean audioPrepared = false;
    private boolean audioNeeded = false;
    private boolean videoSeekDone = false;
    private boolean audioSeekIssued = false;
    private boolean audioSeekDone = false;
    private boolean playbackStarted = false;
    private boolean audioPausedForBuffer = false;
    private boolean playingSingleHls = false;
    private int targetStartSeekMs = 0;
    private float currentAudioSpeed = 1.0f;

    private static final int MAX_PREFETCH = 1;
    private final Object prefetchLock = new Object();
    private final Queue<PreparedTrailer> prefetchedQueue = new LinkedList<>();
    private int prefetchedTailIndex = -1;
    private boolean prefetchInFlight = false;
    private final Runnable delayedPrefetchRunnable = this::schedulePrefetchNext;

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
    private boolean transitionPending = false;
    private ValueAnimator zoomAnimator;

    private static class RatingAnimTarget {
        final View pillView;
        final TextView scoreView;
        final float targetValue;
        final String targetText;
        final boolean isDecimal;
        final String suffix;

        RatingAnimTarget(View pillView, TextView scoreView, float targetValue, String targetText,
                         boolean isDecimal, String suffix) {
            this.pillView = pillView;
            this.scoreView = scoreView;
            this.targetValue = targetValue;
            this.targetText = targetText;
            this.isDecimal = isDecimal;
            this.suffix = suffix;
        }
    }

    private final List<ValueAnimator> ratingAnimators = new ArrayList<>();
    private final List<RatingAnimTarget> pendingRatingIntros = new ArrayList<>();
    private final List<ValueAnimator> castAnimators = new ArrayList<>();
    private final List<View> pendingCastIntros = new ArrayList<>();
    private final List<CastClient.CastMember> activeCastMembers = new ArrayList<>();
    private static boolean blurReflectionChecked = false;
    private static Method createBlurEffectMethod;
    private static Method setRenderEffectMethod;

    private final Runnable advanceRunnable = new Runnable() {
        @Override
        public void run() {
            if (!destroyed) {
                playNext();
            }
        }
    };

    private final Runnable hideStatusRunnable = new Runnable() {
        @Override
        public void run() {
            if (statusPill != null) {
                statusPill.animate().alpha(0f).setDuration(220).withEndAction(() -> {
                    if (statusPill != null) statusPill.setVisibility(View.GONE);
                }).start();
            }
        }
    };

    private final Runnable syncCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (destroyed || !playbackStarted) return;
            syncAudioToVideoTick();
            mainHandler.postDelayed(this, 400L);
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
        videoCurtain = root.findViewById(R.id.videoCurtain);
        titleText = root.findViewById(R.id.titleText);
        imdbPill = root.findViewById(R.id.imdbPill);
        ratingBadge = root.findViewById(R.id.ratingBadge);
        rtCriticsBadge = root.findViewById(R.id.rtCriticsBadge);
        rtAudienceBadge = root.findViewById(R.id.rtAudienceBadge);
        metacriticBadge = root.findViewById(R.id.metacriticBadge);
        castContainer = root.findViewById(R.id.castContainer);
        subtitleText = root.findViewById(R.id.subtitleText);
        hintText = root.findViewById(R.id.hintText);
        weatherIcon = root.findViewById(R.id.weatherIcon);
        weatherText = root.findViewById(R.id.weatherText);
        clockText = root.findViewById(R.id.clockText);
        statusPill = root.findViewById(R.id.statusPill);

        String clockFmt = config.use24Hour ? "HH:mm" : "h:mm a";
        clockText.setFormat12Hour(clockFmt);
        clockText.setFormat24Hour(clockFmt);
        applyClockStyle();

        updateHintText();

        titleText.setText("");
        subtitleText.setText("");
        if (imdbPill != null) imdbPill.setVisibility(View.GONE);
        rtCriticsBadge.setVisibility(View.GONE);
        rtAudienceBadge.setVisibility(View.GONE);
        if (metacriticBadge != null) metacriticBadge.setVisibility(View.GONE);
        logoImage.setVisibility(View.GONE);
        if (weatherIcon != null) weatherIcon.setVisibility(View.GONE);
        if (videoCurtain != null) videoCurtain.setAlpha(1f);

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
            WeatherClient.WeatherInfo info = WeatherClient.fetchWeather(host.getHostContext(), config);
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
        if (destroyed || items.isEmpty() || transitionPending) return;
        if (videoCurtain != null && playbackStarted && videoRevealed && videoCurtain.getAlpha() < 0.8f) {
            transitionPending = true;
            videoCurtain.animate().cancel();
            videoCurtain.animate()
                    .alpha(1f)
                    .setDuration(280L)
                    .setInterpolator(new AccelerateInterpolator(1.3f))
                    .withEndAction(() -> {
                        transitionPending = false;
                        if (!destroyed) performAdvanceNext();
                    })
                    .start();
            return;
        }
        performAdvanceNext();
    }

    private void performAdvanceNext() {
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

    private void applyMetadataUi(
            TrailerItem item,
            Bitmap logoBmp,
            RatingsClient.ExtraRatings extra,
            List<CastClient.CastMember> cast) {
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

        cancelRatingAnimations();
        cancelCastAnimations();

        if (item.imdbRating != null && !item.imdbRating.isEmpty() && !"N/A".equalsIgnoreCase(item.imdbRating)) {
            if (imdbPill != null) {
                float parsed = parseRatingFloat(item.imdbRating);
                if (parsed >= 0f) {
                    queueOrAnimateRating(imdbPill, ratingBadge, parsed, item.imdbRating, true, "");
                } else {
                    ratingBadge.setText(item.imdbRating);
                    resetPillVisualState(imdbPill);
                    imdbPill.setVisibility(View.VISIBLE);
                }
            }
        } else {
            if (imdbPill != null) imdbPill.setVisibility(View.GONE);
        }

        applyExtraRatingsUi(extra);
        applyCastUi(cast);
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
                queueOrAnimateRating(rtCriticsBadge, rtCriticsBadge, extra.rtCritics,
                        extra.rtCritics + "%", false, "%");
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
                queueOrAnimateRating(rtAudienceBadge, rtAudienceBadge, extra.rtAudience,
                        extra.rtAudience + "%", false, "%");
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
                queueOrAnimateRating(metacriticBadge, metacriticBadge, extra.metacritic,
                        String.valueOf(extra.metacritic), false, "");
            } else {
                metacriticBadge.setVisibility(View.GONE);
            }
        }
    }

    private float parseRatingFloat(String text) {
        try {
            return Float.parseFloat(text.trim());
        } catch (Exception e) {
            return -1f;
        }
    }

    private void cancelRatingAnimations() {
        pendingRatingIntros.clear();
        for (ValueAnimator anim : ratingAnimators) {
            try {
                anim.cancel();
            } catch (Exception ignored) {
            }
        }
        ratingAnimators.clear();
    }

    private void resetPillVisualState(View pillView) {
        if (pillView == null) return;
        pillView.setAlpha(1f);
        pillView.setScaleX(1f);
        pillView.setScaleY(1f);
        pillView.setTranslationY(0f);
        applyPillBlurIfSupported(pillView, 0f);
    }

    private void queueOrAnimateRating(View pillView, TextView scoreView, float targetValue,
                                      String targetText, boolean isDecimal, String suffix) {
        if (pillView == null || scoreView == null) return;
        scoreView.setFontFeatureSettings("tnum");
        int fixedWidth = scoreView.getCompoundPaddingLeft()
                + scoreView.getCompoundPaddingRight()
                + (int) Math.ceil(scoreView.getPaint().measureText(targetText));
        scoreView.setMinWidth(fixedWidth);
        scoreView.setGravity(Gravity.CENTER_VERTICAL);
        scoreView.setText(isDecimal ? "0.0" : ("0" + suffix));

        float density = host.getHostContext().getResources().getDisplayMetrics().density;
        pillView.setAlpha(0f);
        pillView.setScaleX(0.84f);
        pillView.setScaleY(0.84f);
        pillView.setTranslationY(6f * density);
        applyPillBlurIfSupported(pillView, 6f);
        pillView.setVisibility(View.VISIBLE);

        RatingAnimTarget target = new RatingAnimTarget(pillView, scoreView, targetValue, targetText, isDecimal, suffix);
        if (videoRevealed) {
            int staggerIdx = ratingAnimators.size();
            startRatingPopAnimator(target, staggerIdx);
        } else {
            pendingRatingIntros.add(target);
        }
    }

    private void playPendingRatingsIntro() {
        if (pendingRatingIntros.isEmpty()) return;
        List<RatingAnimTarget> batch = new ArrayList<>(pendingRatingIntros);
        pendingRatingIntros.clear();
        for (int i = 0; i < batch.size(); i++) {
            startRatingPopAnimator(batch.get(i), i);
        }
    }

    private void startRatingPopAnimator(RatingAnimTarget target, int staggerIndex) {
        final float density = host.getHostContext().getResources().getDisplayMetrics().density;
        final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        final long durationMs = 1650L;
        anim.setDuration(durationMs);
        anim.setStartDelay(180L + (staggerIndex * 170L));
        anim.setInterpolator(new LinearInterpolator());

        anim.addUpdateListener(a -> {
            if (destroyed) return;
            float t = (Float) a.getAnimatedValue();
            float elapsedMs = t * durationMs;
            float slideP = Math.min(1f, elapsedMs / 920f);
            float countP = Math.min(1f, Math.max(0f, (elapsedMs - 90f) / 1560f));

            float invSlide = 1f - slideP;
            float easedSlide = 1f - (invSlide * invSlide * invSlide * invSlide);
            float c1 = 1.25f;
            float c3 = c1 + 1f;
            float sMinus1 = slideP - 1f;
            float springBack = 1f + c3 * (sMinus1 * sMinus1 * sMinus1) + c1 * (sMinus1 * sMinus1);

            float invCount = 1f - countP;
            float easedCount = 1f - (invCount * invCount * invCount * invCount);

            target.pillView.setAlpha(Math.min(1f, slideP * 1.45f));
            float scale = 0.84f + 0.16f * springBack;
            target.pillView.setScaleX(scale);
            target.pillView.setScaleY(scale);
            target.pillView.setTranslationY((7f * density) * (1f - easedSlide));

            float blurPx = 7f * (1f - Math.min(1f, slideP * 1.25f));
            applyPillBlurIfSupported(target.pillView, blurPx <= 0.25f ? 0f : blurPx);

            float currentVal = target.targetValue * easedCount;
            if (target.isDecimal) {
                target.scoreView.setText(String.format(Locale.US, "%.1f", currentVal));
            } else {
                target.scoreView.setText(Math.round(currentVal) + target.suffix);
            }
        });

        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                ratingAnimators.remove(anim);
                if (destroyed) return;
                target.scoreView.setMinWidth(0);
                target.scoreView.setText(target.targetText);
                resetPillVisualState(target.pillView);
            }
        });

        ratingAnimators.add(anim);
        anim.start();
    }

    private void cancelCastAnimations() {
        pendingCastIntros.clear();
        for (ValueAnimator anim : castAnimators) {
            try {
                anim.cancel();
            } catch (Exception ignored) {
            }
        }
        castAnimators.clear();
        if (castContainer != null) {
            castContainer.removeAllViews();
            castContainer.setVisibility(View.GONE);
        }
        for (CastClient.CastMember m : activeCastMembers) {
            if (m != null) m.recycle();
        }
        activeCastMembers.clear();
    }

    private void applyCastUi(List<CastClient.CastMember> members) {
        if (castContainer == null) return;
        castContainer.removeAllViews();
        pendingCastIntros.clear();

        if (!config.showCast || members == null || members.isEmpty()) {
            castContainer.setVisibility(View.GONE);
            return;
        }

        activeCastMembers.clear();
        activeCastMembers.addAll(members);

        Context ctx = host.getHostContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        int maxRowWidthPx = Math.round(880f * density);
        int pillGapPx = Math.round(8f * density);
        int rowGapPx = Math.round(6f * density);

        LinearLayout currentRow = createCastRow(ctx);
        int currentRowWidth = 0;
        castContainer.addView(currentRow);

        int count = Math.min(5, members.size());
        for (int i = 0; i < count; i++) {
            CastClient.CastMember m = members.get(i);
            View pill = createCastGlassPill(ctx, m, density);
            pill.measure(
                    View.MeasureSpec.makeMeasureSpec(maxRowWidthPx, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int pillW = pill.getMeasuredWidth();

            if (currentRow.getChildCount() > 0 && (currentRowWidth + pillGapPx + pillW) > maxRowWidthPx) {
                currentRow = createCastRow(ctx);
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rlp.topMargin = rowGapPx;
                castContainer.addView(currentRow, rlp);
                currentRowWidth = 0;
            }

            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            plp.setMarginEnd(pillGapPx);
            currentRow.addView(pill, plp);
            currentRowWidth += pillW + pillGapPx;

            pill.setAlpha(0f);
            pill.setScaleX(1.16f);
            pill.setScaleY(1.16f);
            pill.setTranslationY(-4f * density);
            applyPillBlurIfSupported(pill, 6.5f);

            if (videoRevealed) {
                startCastFocusBloomAnimator(pill, i);
            } else {
                pendingCastIntros.add(pill);
            }
        }
        castContainer.setVisibility(View.VISIBLE);
    }

    private LinearLayout createCastRow(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        return row;
    }

    private View createCastGlassPill(Context ctx, CastClient.CastMember member, float density) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackgroundResource(R.drawable.satin_pill_bg);
        int padS = Math.round(4.5f * density);
        int padV = Math.round(3.5f * density);
        int padE = Math.round(12f * density);
        pill.setPadding(padS, padV, padE, padV);

        int avatarPx = Math.round(46f * density);
        ImageView avatar = new ImageView(ctx);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (member.avatarBitmap != null && !member.avatarBitmap.isRecycled()) {
            avatar.setImageBitmap(member.avatarBitmap);
        }
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(avatarPx, avatarPx);
        alp.setMarginEnd(Math.round(8f * density));
        pill.addView(avatar, alp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);

        int maxTextPx = Math.round(102f * density);
        TextView nameTv = new TextView(ctx);
        nameTv.setText(member.name);
        nameTv.setTextColor(0xFFF8FAFC);
        nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameTv.setMaxWidth(maxTextPx);
        textCol.addView(nameTv);

        if (member.character != null && !member.character.isEmpty()) {
            TextView roleTv = new TextView(ctx);
            roleTv.setText(member.character);
            roleTv.setTextColor(0xFFB4BFCE);
            roleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            roleTv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            roleTv.setSingleLine(true);
            roleTv.setEllipsize(TextUtils.TruncateAt.END);
            roleTv.setMaxWidth(maxTextPx);
            textCol.addView(roleTv);
        }

        pill.addView(textCol);
        return pill;
    }

    private void playPendingCastIntro() {
        if (pendingCastIntros.isEmpty()) return;
        List<View> batch = new ArrayList<>(pendingCastIntros);
        pendingCastIntros.clear();
        for (int i = 0; i < batch.size(); i++) {
            startCastFocusBloomAnimator(batch.get(i), i);
        }
    }

    private void startCastFocusBloomAnimator(final View pill, int index) {
        final float density = host.getHostContext().getResources().getDisplayMetrics().density;
        final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1150L);
        anim.setStartDelay(320L + (index * 130L));
        anim.setInterpolator(new DecelerateInterpolator(2.3f));

        anim.addUpdateListener(a -> {
            if (destroyed) return;
            float p = (Float) a.getAnimatedValue();
            pill.setAlpha(Math.min(1f, p * 1.4f));
            float scale = 1.16f - (0.16f * p);
            pill.setScaleX(scale);
            pill.setScaleY(scale);
            pill.setTranslationY((-4f * density) * (1f - p));
            float blurPx = 6.5f * (1f - Math.min(1f, p * 1.25f));
            applyPillBlurIfSupported(pill, blurPx <= 0.25f ? 0f : blurPx);
        });

        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                castAnimators.remove(anim);
                if (destroyed) return;
                resetPillVisualState(pill);
            }
        });

        castAnimators.add(anim);
        anim.start();
    }

    private void loadCastAsync(TrailerItem item, int token) {
        if (!config.showCast) return;
        final int avatarPx = Math.round(52f * host.getHostContext().getResources().getDisplayMetrics().density);
        executor.execute(() -> {
            List<CastClient.CastMember> cast = CastClient.fetchCastWithPhotos(host.getHostContext(), item, avatarPx);
            if (destroyed || cast.isEmpty()) {
                for (CastClient.CastMember m : cast) m.recycle();
                return;
            }
            mainHandler.post(() -> {
                if (destroyed || token != loadToken.get() || currentItem != item) {
                    for (CastClient.CastMember m : cast) m.recycle();
                    return;
                }
                applyCastUi(cast);
                Log.i(TAG, "Cast loaded for " + item.title + ": " + cast.size() + " artists");
            });
        });
    }

    private static void applyPillBlurIfSupported(View view, float radiusPx) {
        if (Build.VERSION.SDK_INT < 31 || view == null) return;
        try {
            if (!blurReflectionChecked) {
                blurReflectionChecked = true;
                Class<?> renderEffectCls = Class.forName("android.graphics.RenderEffect");
                createBlurEffectMethod = renderEffectCls.getMethod(
                        "createBlurEffect", float.class, float.class, Shader.TileMode.class);
                setRenderEffectMethod = View.class.getMethod("setRenderEffect", renderEffectCls);
            }
            if (setRenderEffectMethod == null || createBlurEffectMethod == null) return;
            if (radiusPx <= 0.25f) {
                setRenderEffectMethod.invoke(view, new Object[] { null });
            } else {
                Object effect = createBlurEffectMethod.invoke(null, radiusPx, radiusPx, Shader.TileMode.CLAMP);
                setRenderEffectMethod.invoke(view, effect);
            }
        } catch (Throwable ignored) {
        }
    }

    private void resetVideoSurfaceSize() {
        if (videoView == null) return;
        videoView.setTransform(new Matrix());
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
        if (videoCurtain != null) {
            videoCurtain.animate().cancel();
            videoCurtain.setAlpha(1f);
        }
        resetVideoSurfaceSize();
        mainHandler.removeCallbacks(delayedPrefetchRunnable);
        releasePlayers();

        applyMetadataUi(ready.item, ready.logoBitmap, ready.extraRatings, ready.castMembers);
        if (ready.extraRatings == null) {
            loadExtraRatingsAsync(ready.item, token);
        }
        if ((ready.castMembers == null || ready.castMembers.isEmpty()) && config.showCast) {
            loadCastAsync(ready.item, token);
        }
        startPlayback(ready.stream, ready.videoDataSource, ready.audioDataSource, token);
    }

    private void playIndex(int idx) {
        if (destroyed || items.isEmpty()) return;
        mainHandler.removeCallbacks(advanceRunnable);
        mainHandler.removeCallbacks(delayedPrefetchRunnable);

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

        if (videoCurtain != null) {
            videoCurtain.animate().cancel();
            videoCurtain.setAlpha(1f);
        }
        resetVideoSurfaceSize();
        releasePlayers();
        currentIndex = idx;
        synchronized (items) {
            if (idx >= 0 && idx < items.size()) {
                currentItem = items.get(idx);
                applyMetadataUi(currentItem, null, null, null);
            }
        }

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
                applyMetadataUi(prepared.item, prepared.logoBitmap, prepared.extraRatings, prepared.castMembers);
                if (prepared.logoBitmap == null && config.showLogos && !prepared.item.logoUrl.isEmpty()) {
                    loadLogoAsync(prepared.item, token);
                }
                if (prepared.extraRatings == null) {
                    loadExtraRatingsAsync(prepared.item, token);
                }
                if ((prepared.castMembers == null || prepared.castMembers.isEmpty()) && config.showCast) {
                    loadCastAsync(prepared.item, token);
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
            if (stream == null || (stream.videoUrl == null && stream.hlsProxyUrl == null)) continue;

            YouTubeMediaDataSource vds = null;
            YouTubeMediaDataSource ads = null;
            if (stream.hlsProxyUrl == null) {
                if (stream.videoSize > 0) {
                    vds = new YouTubeMediaDataSource(stream.videoUrl, stream.userAgent, stream.videoSize);
                    if (!vds.prefetchFirstChunk(!isPrefetch)) {
                        vds.close();
                        continue;
                    }
                }

                if (!config.muted && stream.audioUrl != null && !stream.audioUrl.isEmpty() && stream.audioSize > 0) {
                    ads = new YouTubeMediaDataSource(stream.audioUrl, stream.userAgent, stream.audioSize);
                    if (!ads.prefetchFirstChunk(!isPrefetch)) {
                        Log.w(TAG, "Audio chunk 0 prefetch failed for " + item.youtubeId);
                        ads.close();
                        ads = null;
                    }
                }
            }

            Bitmap logoBmp = null;
            RatingsClient.ExtraRatings extraRatings = null;
            List<CastClient.CastMember> castMembers = null;

            if (isPrefetch) {
                final java.util.concurrent.Future<Bitmap> logoFut = (config.showLogos && !item.logoUrl.isEmpty())
                        ? assetPool.submit(() -> downloadLogoBitmap(item.logoUrl))
                        : null;
                final java.util.concurrent.Future<RatingsClient.ExtraRatings> rateFut =
                        assetPool.submit(() -> RatingsClient.fetch(host.getHostContext(), item));
                final int avatarPx = Math.round(52f * host.getHostContext().getResources().getDisplayMetrics().density);
                final java.util.concurrent.Future<List<CastClient.CastMember>> castFut = config.showCast
                        ? assetPool.submit(() -> CastClient.fetchCastWithPhotos(host.getHostContext(), item, avatarPx))
                        : null;

                if (logoFut != null) {
                    try { logoBmp = logoFut.get(2200L, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
                }
                try { extraRatings = rateFut.get(2200L, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
                if (castFut != null) {
                    try { castMembers = castFut.get(2400L, java.util.concurrent.TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
                }
            }

            return new PreparedTrailer(idx, item, stream, vds, ads, logoBmp, extraRatings, castMembers);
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
        final int nextIdx;
        final int pToken;
        synchronized (prefetchLock) {
            if (prefetchedQueue.size() >= MAX_PREFETCH || prefetchInFlight) return;
            prefetchInFlight = true;
            int base = (prefetchedTailIndex >= 0) ? prefetchedTailIndex : Math.max(0, currentIndex);
            nextIdx = (base + 1) % size;
            pToken = prefetchToken.incrementAndGet();
        }

        prefetchExecutor.execute(() -> {
            boolean shouldChainAnother = false;
            try {
                PreparedTrailer ready = prepareInBackground(nextIdx, pToken, true);
                if (ready == null) return;
                if (destroyed || pToken != prefetchToken.get()) {
                    ready.close();
                    return;
                }
                synchronized (prefetchLock) {
                    if (prefetchedQueue.size() >= MAX_PREFETCH) {
                        ready.close();
                        return;
                    }
                    prefetchedQueue.offer(ready);
                    prefetchedTailIndex = ready.index;
                    shouldChainAnother = prefetchedQueue.size() < MAX_PREFETCH;
                }
                String rtTag = "";
                if (ready.extraRatings != null && ready.extraRatings.hasAny()) {
                    rtTag = " (+RT " + ready.extraRatings.rtCritics + "%/" + ready.extraRatings.rtAudience
                            + "% MC " + ready.extraRatings.metacritic + ")";
                }
                String castTag = (ready.castMembers != null && !ready.castMembers.isEmpty())
                        ? (" (+cast " + ready.castMembers.size() + ")")
                        : "";
                Log.i(TAG, "Pre-loaded & buffered next trailer in RAM: " + ready.item.title
                        + (ready.logoBitmap != null ? " (+logo)" : "") + rtTag + castTag);
            } finally {
                synchronized (prefetchLock) {
                    if (pToken == prefetchToken.get()) {
                        prefetchInFlight = false;
                    }
                }
                if (shouldChainAnother && !destroyed) {
                    schedulePrefetchNext();
                }
            }
        });
    }

    private PreparedTrailer takePrefetched() {
        synchronized (prefetchLock) {
            PreparedTrailer next = prefetchedQueue.poll();
            if (prefetchedQueue.isEmpty()) {
                prefetchedTailIndex = -1;
            }
            return next;
        }
    }

    private void clearPrefetched() {
        prefetchToken.incrementAndGet();
        synchronized (prefetchLock) {
            prefetchInFlight = false;
            prefetchedTailIndex = -1;
            while (!prefetchedQueue.isEmpty()) {
                PreparedTrailer p = prefetchedQueue.poll();
                if (p != null) p.close();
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

    private void updateHintText() {
        if (hintText == null) return;
        String okPart;
        if (AppConfig.OK_ACTION_STREMIO.equals(config.okAction)) {
            okPart = "OK Stremio";
        } else if (AppConfig.OK_ACTION_YOUTUBE.equals(config.okAction)) {
            okPart = "OK YouTube";
        } else if (AppConfig.OK_ACTION_EXIT.equals(config.okAction)) {
            okPart = "Back Exit";
        } else {
            okPart = "OK Nuvio";
        }
        String soundPart = config.muted ? "▲ Sound On" : "▲ Mute";
        hintText.setText(okPart + "  •  " + soundPart + "  •  ▼ Save to List  •  ▶ Next");
    }

    private void showStatusPill(String text) {
        if (statusPill == null || destroyed) return;
        mainHandler.removeCallbacks(hideStatusRunnable);
        statusPill.animate().cancel();
        statusPill.setText(text);
        statusPill.setAlpha(0f);
        statusPill.setVisibility(View.VISIBLE);
        statusPill.animate().alpha(1f).setDuration(160).start();
        mainHandler.postDelayed(hideStatusRunnable, 2400L);
    }

    private void startPlayback(
            YouTubeExtractor.StreamResult stream,
            YouTubeMediaDataSource videoDs,
            YouTubeMediaDataSource audioDs,
            int token) {
        if (videoSurface == null || !videoSurface.isValid()) {
            mainHandler.postDelayed(() -> {
                if (!destroyed && token == loadToken.get()) {
                    startPlayback(stream, videoDs, audioDs, token);
                } else {
                    if (videoDs != null) videoDs.close();
                    if (audioDs != null) audioDs.close();
                }
            }, 150);
            return;
        }

        releasePlayers();

        currentStream = stream;
        videoPrepared = false;
        audioPrepared = false;
        videoSeekDone = false;
        audioSeekIssued = false;
        audioSeekDone = false;
        playbackStarted = false;
        audioPausedForBuffer = false;
        targetStartSeekMs = 0;
        currentAudioSpeed = 1.0f;

        final boolean useHls = stream != null && stream.hlsProxyUrl != null && !stream.hlsProxyUrl.isEmpty();
        playingSingleHls = useHls;
        boolean hasAudioUrl = !useHls && stream != null && stream.audioUrl != null && !stream.audioUrl.isEmpty();
        audioNeeded = !useHls && !config.muted && (audioDs != null || hasAudioUrl);

        try {
            final MediaPlayer mp = new MediaPlayer();
            videoPlayer = mp;
            activeVideoSource = useHls ? null : videoDs;
            mp.setSurface(videoSurface);
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());

            if (useHls) {
                if (videoDs != null) videoDs.close();
                if (audioDs != null) audioDs.close();
                mp.setDataSource(stream.hlsProxyUrl);
            } else if (videoDs != null) {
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
                if (token != loadToken.get() || destroyed) return false;
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    Log.i(TAG, "Video rendering started (hidden for pre-crop)!");
                    consecutiveFailures = 0;
                    if (currentItem != null) {
                        WatchedHistory.markWatched(host.getHostContext(), currentItem);
                    }
                    beginPreCropAndReveal(token);
                    mainHandler.removeCallbacks(delayedPrefetchRunnable);
                    mainHandler.postDelayed(delayedPrefetchRunnable, 2800L);
                    return true;
                }
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                    if (audioPlayer != null && !config.muted) {
                        try {
                            if (audioPlayer.isPlaying()) {
                                audioPlayer.pause();
                                audioPausedForBuffer = true;
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    return false;
                }
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) {
                    if (audioPausedForBuffer && audioPlayer != null && !config.muted) {
                        audioPausedForBuffer = false;
                        try {
                            int pos = player.getCurrentPosition();
                            if (pos >= 0) audioPlayer.seekTo(pos);
                            audioPlayer.start();
                        } catch (Exception ignored) {
                        }
                    }
                    return false;
                }
                return false;
            });

            mp.setOnSeekCompleteListener(player -> {
                if (destroyed || token != loadToken.get()) return;
                videoSeekDone = true;
                maybeBeginSynchronizedStart(token, true);
            });

            mp.setOnPreparedListener(player -> {
                if (destroyed || token != loadToken.get()) {
                    releasePlayers();
                    return;
                }
                int duration = player.getDuration();
                targetStartSeekMs = useHls ? 0 : (duration > 40000 ? 5000 : 0);
                videoPrepared = true;
                Log.i(TAG, "Video MediaPlayer prepared! duration=" + duration + "ms audioNeeded=" + audioNeeded);
                maybeBeginSynchronizedStart(token, false);
            });

            mp.setOnCompletionListener(player -> {
                if (!destroyed && token == loadToken.get()) {
                    playNext();
                }
            });

            mp.setOnErrorListener((player, what, extra) -> {
                Log.w(TAG, "Video MediaPlayer error what=" + what + " extra=" + extra + " hls=" + useHls);
                if (!destroyed && token == loadToken.get()) {
                    if (useHls && stream.videoUrl != null && !stream.videoUrl.isEmpty()) {
                        YouTubeExtractor.StreamResult adaptiveOnly = new YouTubeExtractor.StreamResult(
                                stream.videoUrl,
                                stream.videoSize,
                                stream.audioUrl,
                                stream.audioSize,
                                stream.userAgent,
                                stream.width,
                                stream.height,
                                stream.clientName,
                                null);
                        executor.execute(() -> {
                            YouTubeMediaDataSource fv = null;
                            if (adaptiveOnly.videoSize > 0) {
                                fv = new YouTubeMediaDataSource(adaptiveOnly.videoUrl, adaptiveOnly.userAgent, adaptiveOnly.videoSize);
                                if (!fv.prefetchFirstChunk(true)) {
                                    fv.close();
                                    fv = null;
                                }
                            }
                            YouTubeMediaDataSource fa = null;
                            if (!config.muted && adaptiveOnly.audioUrl != null && adaptiveOnly.audioSize > 0) {
                                fa = new YouTubeMediaDataSource(adaptiveOnly.audioUrl, adaptiveOnly.userAgent, adaptiveOnly.audioSize);
                                if (!fa.prefetchFirstChunk(true)) {
                                    fa.close();
                                    fa = null;
                                }
                            }
                            final YouTubeMediaDataSource rv = fv;
                            final YouTubeMediaDataSource ra = fa;
                            mainHandler.post(() -> {
                                if (!destroyed && token == loadToken.get()) {
                                    startPlayback(adaptiveOnly, rv, ra, token);
                                } else {
                                    if (rv != null) rv.close();
                                    if (ra != null) ra.close();
                                }
                            });
                        });
                        return true;
                    }
                    onTrailerUnavailable(token);
                }
                return true;
            });

            mp.prepareAsync();

            if (audioNeeded) {
                prepareAudioTrackParallel(stream.audioUrl, audioDs, stream.userAgent, token);
            } else if (audioDs != null) {
                audioDs.close();
            }
        } catch (Exception e) {
            Log.w(TAG, "Failed to start MediaPlayer: " + e.getMessage());
            onTrailerUnavailable(token);
        }
    }

    private void prepareAudioTrackParallel(
            String audioUrl,
            YouTubeMediaDataSource audioDs,
            String userAgent,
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
            if (config.muted) {
                ap.setVolume(0f, 0f);
            }
            ap.setOnSeekCompleteListener(player -> {
                if (destroyed || token != loadToken.get()) return;
                audioSeekDone = true;
                maybeBeginSynchronizedStart(token, true);
            });
            ap.setOnPreparedListener(player -> {
                if (destroyed || token != loadToken.get()) {
                    try { player.release(); } catch (Exception ignored) {}
                    return;
                }
                audioPrepared = true;
                Log.i(TAG, "Audio MediaPlayer prepared in parallel!");
                maybeBeginSynchronizedStart(token, false);
            });
            ap.setOnErrorListener((player, what, extra) -> {
                Log.w(TAG, "Audio MediaPlayer error what=" + what + " extra=" + extra);
                if (token == loadToken.get()) {
                    audioNeeded = false;
                    audioPrepared = false;
                    audioSeekDone = true;
                    try { player.release(); } catch (Exception ignored) {}
                    if (audioPlayer == player) audioPlayer = null;
                    maybeBeginSynchronizedStart(token, false);
                }
                return true;
            });
            ap.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "Audio setup failed: " + e.getMessage());
            audioNeeded = false;
            audioPrepared = false;
            audioSeekDone = true;
            maybeBeginSynchronizedStart(token, false);
        }
    }

    private void maybeBeginSynchronizedStart(int token, boolean fromSeekComplete) {
        if (destroyed || token != loadToken.get() || playbackStarted) return;
        if (!videoPrepared || (audioNeeded && !audioPrepared)) return;

        if (!fromSeekComplete && targetStartSeekMs > 0) {
            videoSeekDone = false;
            audioSeekIssued = false;
            audioSeekDone = !audioNeeded;
            try {
                if (videoPlayer != null) videoPlayer.seekTo(targetStartSeekMs);
            } catch (Exception ignored) {
                videoSeekDone = true;
            }
            // Safety timeout in case a device decoder omits OnSeekCompleteListener
            mainHandler.postDelayed(() -> {
                if (!destroyed && token == loadToken.get() && !playbackStarted) {
                    videoSeekDone = true;
                    audioSeekIssued = true;
                    audioSeekDone = true;
                    maybeBeginSynchronizedStart(token, true);
                }
            }, 800L);
            return;
        }

        // Wait for video keyframe seek first so audio can match the exact keyframe timestamp
        if (targetStartSeekMs > 0 && !videoSeekDone) {
            return;
        }

        if (targetStartSeekMs > 0 && audioNeeded && !audioSeekIssued) {
            audioSeekIssued = true;
            int actualVideoPos = targetStartSeekMs;
            try {
                if (videoPlayer != null) {
                    int vp = videoPlayer.getCurrentPosition();
                    if (vp >= 0) actualVideoPos = vp;
                }
            } catch (Exception ignored) {
            }
            try {
                if (audioPlayer != null) audioPlayer.seekTo(actualVideoPos);
                return;
            } catch (Exception ignored) {
                audioSeekDone = true;
            }
        }

        if (targetStartSeekMs > 0 && audioNeeded && !audioSeekDone) {
            return;
        }

        playbackStarted = true;
        currentAudioSpeed = 1.0f;

        try {
            if (audioNeeded && audioPlayer != null && !config.muted) {
                audioPlayer.start();
            }
            if (videoPlayer != null) {
                videoPlayer.start();
            }
        } catch (Exception e) {
            Log.w(TAG, "Start playback error: " + e.getMessage());
        }

        // Safety net if a decoder skips MEDIA_INFO_VIDEO_RENDERING_START
        mainHandler.postDelayed(() -> {
            if (!destroyed && token == loadToken.get() && !probeStarted) {
                beginPreCropAndReveal(token);
            }
        }, 420L);

        if (audioNeeded && audioPlayer != null && !config.muted) {
            mainHandler.removeCallbacks(syncCheckRunnable);
            mainHandler.postDelayed(syncCheckRunnable, 400L);
        }

        if (config.clipDurationSec > 0) {
            mainHandler.removeCallbacks(advanceRunnable);
            mainHandler.postDelayed(advanceRunnable, config.clipDurationSec * 1000L);
        }
    }

    private void syncAudioToVideoTick() {
        MediaPlayer mp = videoPlayer;
        MediaPlayer ap = audioPlayer;
        if (mp == null || ap == null || config.muted || audioPausedForBuffer) return;
        try {
            if (!mp.isPlaying() || !ap.isPlaying()) return;
            int vPos = mp.getCurrentPosition();
            int aPos = ap.getCurrentPosition();
            if (vPos < 0 || aPos < 0) return;
            int driftMs = vPos - aPos;

            if (Math.abs(driftMs) > 500) {
                setAudioSpeed(ap, 1.0f);
                ap.seekTo(vPos);
                Log.d(TAG, "A/V re-aligned jump drift=" + driftMs + "ms -> " + vPos + "ms");
            } else if (driftMs > 140) {
                setAudioSpeed(ap, 1.035f);
            } else if (driftMs < -140) {
                setAudioSpeed(ap, 0.965f);
            } else if (Math.abs(driftMs) <= 60 && currentAudioSpeed != 1.0f) {
                setAudioSpeed(ap, 1.0f);
            }
        } catch (Exception ignored) {
        }
    }

    private void setAudioSpeed(MediaPlayer ap, float speed) {
        if (ap == null || Math.abs(currentAudioSpeed - speed) < 0.005f) return;
        try {
            PlaybackParams params = ap.getPlaybackParams();
            params.setSpeed(speed);
            ap.setPlaybackParams(params);
            currentAudioSpeed = speed;
        } catch (Exception ignored) {
        }
    }

    private void toggleAudioLive() {
        Context ctx = host.getHostContext();
        config.muted = !config.muted;
        config.save(ctx);
        updateHintText();

        if (config.muted) {
            mainHandler.removeCallbacks(syncCheckRunnable);
            if (videoPlayer != null) {
                try { videoPlayer.setVolume(0f, 0f); } catch (Exception ignored) {}
            }
            if (audioPlayer != null) {
                try {
                    audioPlayer.setVolume(0f, 0f);
                    if (audioPlayer.isPlaying()) audioPlayer.pause();
                } catch (Exception ignored) {
                }
            }
            showStatusPill("Audio Muted");
            return;
        }

        showStatusPill("Audio On");
        boolean hasSeparateAudio = !playingSingleHls && currentStream != null
                && currentStream.audioUrl != null && !currentStream.audioUrl.isEmpty();

        if (!hasSeparateAudio) {
            if (videoPlayer != null) {
                try { videoPlayer.setVolume(1f, 1f); } catch (Exception ignored) {}
            }
            return;
        }

        if (audioPlayer != null) {
            try {
                audioNeeded = true;
                audioPlayer.setVolume(1f, 1f);
                int vPos = videoPlayer != null ? videoPlayer.getCurrentPosition() : 0;
                if (vPos >= 0) audioPlayer.seekTo(vPos);
                audioPlayer.start();
                mainHandler.removeCallbacks(syncCheckRunnable);
                mainHandler.postDelayed(syncCheckRunnable, 250L);
            } catch (Exception ignored) {
            }
            return;
        }

        // Trailer started muted without an audio DataSource; spin it up now locked to current position
        final int token = loadToken.get();
        final YouTubeExtractor.StreamResult stream = currentStream;
        executor.execute(() -> {
            YouTubeMediaDataSource ads = null;
            if (stream.audioSize > 0) {
                ads = new YouTubeMediaDataSource(stream.audioUrl, stream.userAgent, stream.audioSize);
                if (!ads.prefetchFirstChunk(true)) {
                    ads.close();
                    ads = null;
                }
            }
            final YouTubeMediaDataSource readyAudioDs = ads;
            mainHandler.post(() -> {
                if (destroyed || token != loadToken.get() || config.muted) {
                    if (readyAudioDs != null) readyAudioDs.close();
                    return;
                }
                startLiveUnmutedAudio(stream.audioUrl, readyAudioDs, stream.userAgent, token);
            });
        });
    }

    private void startLiveUnmutedAudio(
            String audioUrl,
            YouTubeMediaDataSource audioDs,
            String userAgent,
            int token) {
        try {
            MediaPlayer ap = new MediaPlayer();
            audioPlayer = ap;
            activeAudioSource = audioDs;
            audioNeeded = true;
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
                if (destroyed || token != loadToken.get() || config.muted) {
                    try { player.release(); } catch (Exception ignored) {}
                    return;
                }
                try {
                    int pos = videoPlayer != null ? videoPlayer.getCurrentPosition() : 0;
                    if (pos > 0) player.seekTo(pos);
                    player.start();
                    audioPrepared = true;
                    audioSeekDone = true;
                    mainHandler.removeCallbacks(syncCheckRunnable);
                    mainHandler.postDelayed(syncCheckRunnable, 250L);
                } catch (Exception ignored) {
                }
            });
            ap.setOnErrorListener((player, what, extra) -> {
                Log.w(TAG, "Live audio enable error what=" + what + " extra=" + extra);
                return true;
            });
            ap.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "Failed live audio attach: " + e.getMessage());
        }
    }

    private void saveCurrentForWatchLater() {
        final TrailerItem item = currentItem;
        if (item == null) return;
        final Context ctx = host.getHostContext();
        executor.execute(() -> {
            WatchLaterStore.SaveOutcome outcome = WatchLaterStore.save(ctx, item);
            mainHandler.post(() -> {
                if (destroyed) return;
                if (outcome.dispatchedToNuvio) {
                    showStatusPill(outcome.newlyAddedLocal
                            ? "Added \"" + item.title + "\" to Nuvio List"
                            : "Already in Nuvio List");
                } else {
                    showStatusPill(outcome.newlyAddedLocal
                            ? "Saved \"" + item.title + "\" to Watch Later"
                            : "Already in Watch Later");
                }
            });
        });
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

        // Probe decoded frames behind videoCurtain BEFORE reveal so horizontal + vertical black bars crop cleanly!
        mainHandler.postDelayed(() -> probeLetterboxThenReveal(token, 0), 40);
    }

    private void probeLetterboxThenReveal(int token, int attempt) {
        if (destroyed || token != loadToken.get() || videoRevealed) return;

        int res = detectLetterboxAndZoom(token, false);
        if (res == SCAN_CROPPED) {
            Log.i(TAG, "Pre-cropped bars before reveal (attempt=" + attempt + ", zoom=" + letterboxZoom + ")");
            revealVideo(token);
            return;
        }
        if (res == SCAN_FULL_16_9 && attempt >= 1) {
            revealVideo(token);
            scheduleFollowUpBarChecks(token);
            return;
        }
        if (attempt < 7) {
            mainHandler.postDelayed(() -> probeLetterboxThenReveal(token, attempt + 1), 100);
        } else {
            revealVideo(token);
            scheduleFollowUpBarChecks(token);
        }
    }

    private void scheduleFollowUpBarChecks(int token) {
        mainHandler.postDelayed(() -> {
            if (!destroyed && token == loadToken.get() && !letterboxLocked) {
                detectLetterboxAndZoom(token, true);
            }
        }, 1600L);
        mainHandler.postDelayed(() -> {
            if (!destroyed && token == loadToken.get() && !letterboxLocked) {
                detectLetterboxAndZoom(token, true);
            }
        }, 3800L);
    }

    private void revealVideo(int token) {
        if (destroyed || token != loadToken.get() || videoRevealed) return;
        videoRevealed = true;
        Log.i(TAG, "Revealing pre-cropped video (zoom=" + letterboxZoom + ")");
        if (videoCurtain != null) {
            videoCurtain.animate().cancel();
            videoCurtain.animate()
                    .alpha(0f)
                    .setDuration(600L)
                    .setInterpolator(new DecelerateInterpolator(1.6f))
                    .start();
        }
        playPendingRatingsIntro();
        playPendingCastIntro();
        mainHandler.removeCallbacks(delayedPrefetchRunnable);
        mainHandler.postDelayed(delayedPrefetchRunnable, 2800L);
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
            for (int y = 24; y < 66; y += 2) {
                for (int x = 30; x < w - 30; x += 3) {
                    centerLumaSum += pixelLuma(pixels[y * w + x]);
                    centerCount++;
                }
            }
            if (centerCount == 0 || (centerLumaSum / centerCount) < 12) {
                return SCAN_TOO_DARK;
            }

            int topBars = scanHorizontalBars(pixels, w, h, true);
            int bottomBars = scanHorizontalBars(pixels, w, h, false);
            int leftBars = scanVerticalBars(pixels, w, h, true);
            int rightBars = scanVerticalBars(pixels, w, h, false);

            float zoomH = 1.0f;
            int maxRowBar = Math.max(topBars, bottomBars);
            if (maxRowBar >= 2) {
                int effBar = Math.min(28, maxRowBar + 2);
                float visH = Math.max(24f, h - 2f * effBar);
                zoomH = h / visH;
            }

            float zoomV = 1.0f;
            int maxColBar = Math.max(leftBars, rightBars);
            if (maxColBar >= 2) {
                int effCol = Math.min(48, maxColBar + 2);
                float visW = Math.max(40f, w - 2f * effCol);
                zoomV = w / visW;
            }

            float targetZoom = Math.min(1.90f, Math.max(zoomH, zoomV));
            if (targetZoom > 1.03f && targetZoom > letterboxZoom + 0.03f) {
                letterboxLocked = true;
                Log.i(TAG, "Strict bar crop: H=(" + topBars + "," + bottomBars + ") V=("
                        + leftBars + "," + rightBars + ") -> zoom=" + targetZoom);
                if (animateZoom) {
                    animateLetterboxZoom(token, letterboxZoom, targetZoom);
                } else {
                    letterboxZoom = targetZoom;
                    applyCenterCropTransform(currentVideoWidth, currentVideoHeight, letterboxZoom);
                }
                return SCAN_CROPPED;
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
        zoomAnimator.setDuration(260L);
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

    private static int scanHorizontalBars(int[] pixels, int w, int h, boolean fromTop) {
        int bars = 0;
        int misses = 0;
        for (int step = 0; step < 30; step++) {
            int y = fromTop ? step : (h - 1 - step);
            if (isBlackBarRow(pixels, w, y)) {
                bars = step + 1;
                misses = 0;
            } else {
                misses++;
                if (misses >= 2) break;
            }
        }
        return bars;
    }

    private static int scanVerticalBars(int[] pixels, int w, int h, boolean fromLeft) {
        int bars = 0;
        int misses = 0;
        for (int step = 0; step < 48; step++) {
            int x = fromLeft ? step : (w - 1 - step);
            if (isBlackBarCol(pixels, w, h, x)) {
                bars = step + 1;
                misses = 0;
            } else {
                misses++;
                if (misses >= 2) break;
            }
        }
        return bars;
    }

    private static boolean isBlackBarRow(int[] pixels, int w, int y) {
        int darkCount = 0;
        int total = 0;
        long lumaSum = 0;
        int rowOff = y * w;
        for (int x = 12; x < w - 12; x += 2) {
            int luma = pixelLuma(pixels[rowOff + x]);
            lumaSum += luma;
            if (luma <= 24) darkCount++;
            total++;
        }
        return total > 0 && (lumaSum / total) <= 16 && (darkCount * 100 / total) >= 86;
    }

    private static boolean isBlackBarCol(int[] pixels, int w, int h, int x) {
        int darkCount = 0;
        int total = 0;
        long lumaSum = 0;
        for (int y = 10; y < h - 10; y += 2) {
            int luma = pixelLuma(pixels[y * w + x]);
            lumaSum += luma;
            if (luma <= 24) darkCount++;
            total++;
        }
        return total > 0 && (lumaSum / total) <= 16 && (darkCount * 100 / total) >= 86;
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
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
                || keyCode == KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK) {
            toggleAudioLive();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_BOOKMARK) {
            saveCurrentForWatchLater();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return false; // Let TV hardware handle volume keys without exiting ambient mode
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
            String[] pkgs = { "com.nuvio.tv.core", "com.nuvio.tv.launcher", "com.nuvio.tv", null };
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
        mainHandler.removeCallbacks(syncCheckRunnable);
        playbackStarted = false;
        videoPrepared = false;
        audioPrepared = false;
        audioNeeded = false;
        videoSeekDone = false;
        audioSeekIssued = false;
        audioSeekDone = false;
        audioPausedForBuffer = false;
        currentAudioSpeed = 1.0f;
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
        cancelRatingAnimations();
        cancelCastAnimations();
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
        prefetchExecutor.shutdownNow();
        assetPool.shutdownNow();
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
