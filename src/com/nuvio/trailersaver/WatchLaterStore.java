package com.nuvio.trailersaver;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Stores titles bookmarked with the Down button ("Save for Watch Later") locally
 * and mirrors them directly to Nuvio Core's Add-to-List receiver when installed.
 */
public class WatchLaterStore {
    private static final String TAG = "NuvioTrailers";
    private static final String PREFS = "nuvio_ambient_watch_later";
    private static final String KEY_ITEMS = "items_json";
    private static final int MAX_ITEMS = 120;

    public static final String ACTION_NUVIO_ADD_TO_LIST = "com.nuvio.tv.ACTION_ADD_TO_LIST";
    private static final String[] NUVIO_PACKAGES = {
        "com.nuvio.tv.core",
        "com.nuvio.tv.launcher",
        "com.nuvio.tv"
    };

    public static final class SaveOutcome {
        public final boolean newlyAddedLocal;
        public final boolean dispatchedToNuvio;

        public SaveOutcome(boolean newlyAddedLocal, boolean dispatchedToNuvio) {
            this.newlyAddedLocal = newlyAddedLocal;
            this.dispatchedToNuvio = dispatchedToNuvio;
        }
    }

    public static synchronized SaveOutcome save(Context ctx, TrailerItem item) {
        if (ctx == null || item == null) return new SaveOutcome(false, false);

        List<TrailerItem> existing = load(ctx);
        boolean alreadyPresent = false;
        String keyId = !item.id.isEmpty() ? item.id : item.youtubeId;
        for (TrailerItem cur : existing) {
            String curKey = !cur.id.isEmpty() ? cur.id : cur.youtubeId;
            if (!keyId.isEmpty() && keyId.equals(curKey)) {
                alreadyPresent = true;
                break;
            }
        }

        if (!alreadyPresent) {
            existing.add(0, item);
            while (existing.size() > MAX_ITEMS) {
                existing.remove(existing.size() - 1);
            }
            persist(ctx, existing);
        }

        boolean dispatched = dispatchToNuvio(ctx, item);
        return new SaveOutcome(!alreadyPresent, dispatched);
    }

    public static boolean dispatchToNuvio(Context ctx, TrailerItem item) {
        if (ctx == null || item == null || item.id.isEmpty()) return false;
        PackageManager pm = ctx.getPackageManager();
        boolean sent = false;
        for (String pkg : NUVIO_PACKAGES) {
            try {
                pm.getPackageInfo(pkg, 0);
                Intent intent = new Intent(ACTION_NUVIO_ADD_TO_LIST);
                intent.setPackage(pkg);
                intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                intent.putExtra("itemId", item.id);
                intent.putExtra("itemType", item.type);
                intent.putExtra("title", item.title);
                intent.putExtra("year", item.year);
                intent.putExtra("genres", item.genres);
                intent.putExtra("imdbRating", item.imdbRating);
                intent.putExtra("logo", item.logoUrl);
                intent.putExtra("backdrop", item.backdropUrl);
                intent.putExtra("showToast", false);
                ctx.sendBroadcast(intent);
                Log.i(TAG, "Sent Add-to-List broadcast to " + pkg + " for " + item.title + " (" + item.id + ")");
                sent = true;
            } catch (PackageManager.NameNotFoundException ignored) {
            } catch (Exception e) {
                Log.w(TAG, "Add-to-List broadcast failed for " + pkg + ": " + e.getMessage());
            }
        }
        return sent;
    }

    public static synchronized List<TrailerItem> load(Context ctx) {
        List<TrailerItem> list = new ArrayList<>();
        if (ctx == null) return list;
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_ITEMS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                list.add(new TrailerItem(
                        o.optString("id", ""),
                        o.optString("type", "movie"),
                        o.optString("title", ""),
                        o.optString("year", ""),
                        o.optString("genres", ""),
                        o.optString("imdbRating", ""),
                        o.optString("logoUrl", ""),
                        o.optString("backdropUrl", ""),
                        o.optString("youtubeId", "")
                ));
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static synchronized boolean contains(Context ctx, TrailerItem item) {
        if (ctx == null || item == null) return false;
        String keyId = !item.id.isEmpty() ? item.id : item.youtubeId;
        if (keyId.isEmpty()) return false;
        for (TrailerItem cur : load(ctx)) {
            String curKey = !cur.id.isEmpty() ? cur.id : cur.youtubeId;
            if (keyId.equals(curKey)) return true;
        }
        return false;
    }

    public static synchronized void removeAt(Context ctx, int index) {
        List<TrailerItem> list = load(ctx);
        if (index >= 0 && index < list.size()) {
            list.remove(index);
            persist(ctx, list);
        }
    }

    public static synchronized void clear(Context ctx) {
        if (ctx == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_ITEMS).apply();
    }

    private static void persist(Context ctx, List<TrailerItem> items) {
        JSONArray arr = new JSONArray();
        for (TrailerItem item : items) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", item.id);
                o.put("type", item.type);
                o.put("title", item.title);
                o.put("year", item.year);
                o.put("genres", item.genres);
                o.put("imdbRating", item.imdbRating);
                o.put("logoUrl", item.logoUrl);
                o.put("backdropUrl", item.backdropUrl);
                o.put("youtubeId", item.youtubeId);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ITEMS, arr.toString())
                .apply();
    }
}
