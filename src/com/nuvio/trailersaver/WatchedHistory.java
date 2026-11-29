package com.nuvio.trailersaver;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Smart No-Repeat Memory: persists played trailer IDs across screensaver sessions & TV reboots
 * so the entire 370+ movie pool plays through before repeating.
 */
public class WatchedHistory {
    private static final String TAG = "NuvioTrailers";
    private static final String PREFS = "nuvio_watched_history";
    private static final String KEY_SEEN = "seen_ids";
    private static final int MAX_STORED_IDS = 1200;

    public static synchronized Set<String> getSeenIds(Context ctx) {
        if (ctx == null) return new HashSet<>();
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> stored = sp.getStringSet(KEY_SEEN, null);
        return stored != null ? new HashSet<>(stored) : new HashSet<>();
    }

    public static synchronized int getSeenCount(Context ctx) {
        return getSeenIds(ctx).size();
    }

    public static synchronized void markWatched(Context ctx, TrailerItem item) {
        if (ctx == null || item == null) return;
        String key = itemKey(item);
        if (key.isEmpty()) return;

        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> set = getSeenIds(ctx);
        if (set.size() >= MAX_STORED_IDS) {
            set.clear();
        }
        if (set.add(key)) {
            sp.edit().putStringSet(KEY_SEEN, set).apply();
        }
    }

    public static synchronized void clear(Context ctx) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_SEEN)
                .apply();
        Log.i(TAG, "Smart No-Repeat watched history reset");
    }

    /**
     * Orders a shuffled trailer list so unwatched movies always play first.
     * If every trailer in the list has already been watched, automatically clears
     * history for a fresh cycle.
     */
    public static synchronized List<TrailerItem> prioritizeUnwatched(
            Context ctx,
            List<TrailerItem> list,
            boolean resetIfExhausted) {
        if (ctx == null || list == null || list.isEmpty()) return list;
        Set<String> seen = getSeenIds(ctx);
        if (seen.isEmpty()) return list;

        List<TrailerItem> unwatched = new ArrayList<>();
        List<TrailerItem> watched = new ArrayList<>();
        for (TrailerItem item : list) {
            if (seen.contains(itemKey(item))) {
                watched.add(item);
            } else {
                unwatched.add(item);
            }
        }

        if (unwatched.isEmpty()) {
            if (resetIfExhausted) {
                Log.i(TAG, "All " + list.size() + " trailers watched — starting a fresh cycle");
                clear(ctx);
            }
            Collections.shuffle(watched);
            return watched;
        }

        Collections.shuffle(unwatched);
        Collections.shuffle(watched);
        List<TrailerItem> ordered = new ArrayList<>(list.size());
        ordered.addAll(unwatched);
        ordered.addAll(watched);
        return ordered;
    }

    public static String itemKey(TrailerItem item) {
        if (item == null) return "";
        if (item.id != null && !item.id.isEmpty()) return item.id;
        return item.youtubeId != null ? item.youtubeId : "";
    }
}
