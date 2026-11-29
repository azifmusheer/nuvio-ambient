package com.nuvio.trailersaver;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Optional zero-ADB Auto-Ambient idle service for Google TV, Onn 4K, and Fire TV devices
 * where Android hides the native Screen Saver picker.
 *
 * Privacy-safe: canRetrieveWindowContent is false. Only monitors remote key timestamps
 * and checks AudioManager.isMusicActive() so it never interrupts active movies or music.
 */
public class AmbientIdleService extends AccessibilityService {
    private static final String TAG = "NuvioTrailers";
    private static final long CHECK_INTERVAL_MS = 15_000L;

    private static volatile long lastActivityMs = SystemClock.elapsedRealtime();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean running = false;

    private final Runnable idleChecker = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            checkAndLaunchIfIdle();
            handler.postDelayed(this, CHECK_INTERVAL_MS);
        }
    };

    public static void notifyUserActivity() {
        lastActivityMs = SystemClock.elapsedRealtime();
    }

    public static boolean isEnabled(Context ctx) {
        if (ctx == null) return false;
        try {
            String enabled = Settings.Secure.getString(
                    ctx.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            return enabled.contains(ctx.getPackageName() + "/" + AmbientIdleService.class.getName())
                    || enabled.contains(ctx.getPackageName() + "/.AmbientIdleService");
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        running = true;
        notifyUserActivity();
        handler.removeCallbacks(idleChecker);
        handler.postDelayed(idleChecker, CHECK_INTERVAL_MS);
        Log.i(TAG, "No-ADB AmbientIdleService connected");
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        notifyUserActivity();
        return false; // Never intercept or block any remote button
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event != null && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkg = event.getPackageName();
            if (pkg != null && !getPackageName().contentEquals(pkg)) {
                notifyUserActivity();
            }
        }
    }

    @Override
    public void onInterrupt() {
        // No-op
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(idleChecker);
        super.onDestroy();
    }

    private void checkAndLaunchIfIdle() {
        try {
            // Never launch if already showing ambient mode
            if (TrailerDreamService.isActive || PreviewActivity.isActive) {
                notifyUserActivity();
                return;
            }

            // Never launch while TV screen is off / asleep
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                notifyUserActivity();
                return;
            }

            // Never interrupt active video or music playback (Netflix, YouTube, Nuvio, Stremio, Spotify)
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null && am.isMusicActive()) {
                notifyUserActivity();
                return;
            }

            AppConfig cfg = AppConfig.load(this);
            long timeoutMs = Math.max(1, cfg.idleMinutes) * 60_000L;
            long idleFor = SystemClock.elapsedRealtime() - lastActivityMs;
            if (idleFor >= timeoutMs) {
                Log.i(TAG, "TV idle for " + (idleFor / 1000) + "s — launching Nuvio Ambient");
                notifyUserActivity();
                Intent intent = new Intent(this, PreviewActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                startActivity(intent);
            }
        } catch (Exception e) {
            Log.w(TAG, "Idle check error: " + e.getMessage());
        }
    }
}
