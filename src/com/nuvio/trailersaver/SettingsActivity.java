package com.nuvio.trailersaver;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class SettingsActivity extends Activity {
    private static final String DREAM_COMPONENT =
            "com.nuvio.trailersaver/com.nuvio.trailersaver.TrailerDreamService";

    private AppConfig config;
    private TextView dreamStatusValue;
    private TextView noAdbStatusValue;
    private TextView idleTimerValue;
    private TextView feedValue;
    private TextView genreValue;
    private TextView durationValue;
    private TextView audioValue;
    private TextView clockValue;
    private TextView okActionValue;
    private TextView fillScreenValue;
    private TextView logosValue;
    private TextView weatherValue;
    private TextView tempUnitValue;
    private TextView historyValue;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        config = AppConfig.load(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#0A0C12"));

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(64);
        int padV = dp(40);
        container.setPadding(padH, padV, padH, padV);
        scroll.addView(container, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView header = new TextView(this);
        header.setText("Nuvio Ambient");
        header.setTextColor(Color.WHITE);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        header.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        container.addView(header);

        TextView sub = new TextView(this);
        sub.setText("Live full-screen movie trailers for Android TV & Google TV. Press OK on any option to customize.");
        sub.setTextColor(Color.parseColor("#99FFFFFF"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        subLp.bottomMargin = dp(24);
        container.addView(sub, subLp);

        // 1. Preview button
        LinearLayout previewRow = addRow(
                container,
                "Preview Ambient Mode",
                "Test live trailers, logos, IMDb/RT ratings & animated weather",
                "Launch ▶");
        previewRow.setOnClickListener(v -> startActivity(new Intent(this, PreviewActivity.class)));

        // 2. Native System Screensaver (Android TV, Shield, Mi Box, Sony, Philips, or ADB/Shizuku)
        LinearLayout dreamRow = addRow(
                container,
                "Set as Default TV Screensaver",
                "Native system screensaver (Nvidia Shield, Android TV, Mi Box, or ADB/Shizuku)",
                "Configure ⚙");
        dreamStatusValue = dreamRow.findViewWithTag("value");
        dreamRow.setOnClickListener(v -> activateOrOpenDreamSettings());

        // 3. Zero-ADB Auto-Ambient Mode (Google TV, Onn 4K, Chromecast, Fire TV)
        LinearLayout noAdbRow = addRow(
                container,
                "No-ADB Auto-Ambient (Google TV / Onn)",
                "Zero-PC mode: enable Nuvio Ambient in Accessibility to auto-start on idle",
                "Off — Tap to Enable");
        noAdbStatusValue = noAdbRow.findViewWithTag("value");
        noAdbRow.setOnClickListener(v -> openAccessibilitySetup());

        idleTimerValue = addRowValue(
                container,
                "Auto-Ambient Idle Timer",
                "Wait time before No-ADB Auto-Ambient launches (never interrupts playback)",
                config.idleMinutes + " minutes",
                () -> {
                    int idx = 0;
                    for (int i = 0; i < AppConfig.IDLE_MINUTES.length; i++) {
                        if (AppConfig.IDLE_MINUTES[i] == config.idleMinutes) { idx = i; break; }
                    }
                    config.idleMinutes = AppConfig.IDLE_MINUTES[(idx + 1) % AppConfig.IDLE_MINUTES.length];
                    config.save(this);
                    idleTimerValue.setText(config.idleMinutes + " minutes");
                    refreshActivationBadges();
                });

        feedValue = addRowValue(container, "Trailer Feed", "Choose global mix, Tamil & Malayalam, Indo Horror, or Series", config.getFeedLabel(), () -> {
            int idx = 0;
            for (int i = 0; i < AppConfig.FEEDS.length; i++) {
                if (AppConfig.FEEDS[i].equals(config.feed)) { idx = i; break; }
            }
            config.feed = AppConfig.FEEDS[(idx + 1) % AppConfig.FEEDS.length];
            config.save(this);
            feedValue.setText(config.getFeedLabel());
        });

        genreValue = addRowValue(container, "Genre Filter", "Limit trailers to a specific genre", config.genre, () -> {
            int idx = 0;
            for (int i = 0; i < AppConfig.GENRES.length; i++) {
                if (AppConfig.GENRES[i].equalsIgnoreCase(config.genre)) { idx = i; break; }
            }
            config.genre = AppConfig.GENRES[(idx + 1) % AppConfig.GENRES.length];
            config.save(this);
            genreValue.setText(config.genre);
        });

        durationValue = addRowValue(container, "Clip Length", "How long each trailer plays before switching", config.getClipDurationLabel(), () -> {
            int idx = 0;
            for (int i = 0; i < AppConfig.CLIP_DURATIONS.length; i++) {
                if (AppConfig.CLIP_DURATIONS[i] == config.clipDurationSec) { idx = i; break; }
            }
            config.clipDurationSec = AppConfig.CLIP_DURATIONS[(idx + 1) % AppConfig.CLIP_DURATIONS.length];
            config.save(this);
            durationValue.setText(config.getClipDurationLabel());
        });

        audioValue = addRowValue(container, "Trailer Audio", "Keep silent or play trailer sound", config.muted ? "Muted" : "Sound On", () -> {
            config.muted = !config.muted;
            config.save(this);
            audioValue.setText(config.muted ? "Muted" : "Sound On");
        });

        clockValue = addRowValue(container, "Clock Format", "Bottom-right corner clock format", config.use24Hour ? "24-hour (13:35)" : "12-hour (1:35 PM)", () -> {
            config.use24Hour = !config.use24Hour;
            config.save(this);
            clockValue.setText(config.use24Hour ? "24-hour (13:35)" : "12-hour (1:35 PM)");
        });

        okActionValue = addRowValue(container, "OK Button Action", "App to open when pressing OK during a trailer", config.getOkActionLabel(), () -> {
            int idx = 0;
            for (int i = 0; i < AppConfig.OK_ACTIONS.length; i++) {
                if (AppConfig.OK_ACTIONS[i].equals(config.okAction)) { idx = i; break; }
            }
            config.okAction = AppConfig.OK_ACTIONS[(idx + 1) % AppConfig.OK_ACTIONS.length];
            config.openInNuvioOnOk = AppConfig.OK_ACTION_NUVIO.equals(config.okAction);
            config.save(this);
            okActionValue.setText(config.getOkActionLabel());
        });

        fillScreenValue = addRowValue(container, "Video Scaling", "Auto-zoom widescreen trailers to remove black bars", config.fillScreen ? "Fill Screen (No Bars)" : "Original Aspect", () -> {
            config.fillScreen = !config.fillScreen;
            config.save(this);
            fillScreenValue.setText(config.fillScreen ? "Fill Screen (No Bars)" : "Original Aspect");
        });

        logosValue = addRowValue(container, "Movie Title Logos", "Show official movie logo artwork in bottom-left", config.showLogos ? "Official Logos" : "Clean Text", () -> {
            config.showLogos = !config.showLogos;
            config.save(this);
            logosValue.setText(config.showLogos ? "Official Logos" : "Clean Text");
        });

        weatherValue = addRowValue(container, "Live Local Weather", "Show animated weather icon & condition beside date", config.showWeather ? "On" : "Off", () -> {
            config.showWeather = !config.showWeather;
            config.save(this);
            weatherValue.setText(config.showWeather ? "On" : "Off");
        });

        tempUnitValue = addRowValue(container, "Temperature Unit", "Choose Celsius or Fahrenheit for weather", config.useFahrenheit ? "Fahrenheit (°F)" : "Celsius (°C)", () -> {
            config.useFahrenheit = !config.useFahrenheit;
            config.save(this);
            tempUnitValue.setText(config.useFahrenheit ? "Fahrenheit (°F)" : "Celsius (°C)");
        });

        int seenCount = WatchedHistory.getSeenCount(this);
        historyValue = addRowValue(
                container,
                "Smart No-Repeat Memory",
                "Remembers watched trailers across restarts — press OK to reset",
                seenCount + " watched (Reset)",
                () -> {
                    WatchedHistory.clear(this);
                    historyValue.setText("0 watched (Reset)");
                });

        setContentView(scroll);
        refreshActivationBadges();
        previewRow.requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshActivationBadges();
        if (historyValue != null) {
            historyValue.setText(WatchedHistory.getSeenCount(this) + " watched (Reset)");
        }
    }

    private void refreshActivationBadges() {
        boolean isDefaultDream = isDefaultSystemDream();
        if (dreamStatusValue != null) {
            if (isDefaultDream) {
                dreamStatusValue.setText("✓ Active Default");
                dreamStatusValue.setTextColor(Color.parseColor("#4ADE80"));
            } else {
                dreamStatusValue.setText("Set Default ⚙");
                dreamStatusValue.setTextColor(Color.parseColor("#6EA8FE"));
            }
        }

        boolean noAdbOn = AmbientIdleService.isEnabled(this);
        if (noAdbStatusValue != null) {
            if (noAdbOn) {
                noAdbStatusValue.setText("✓ Active (" + config.idleMinutes + "m)");
                noAdbStatusValue.setTextColor(Color.parseColor("#4ADE80"));
            } else {
                noAdbStatusValue.setText("Off — Tap to Enable");
                noAdbStatusValue.setTextColor(Color.parseColor("#6EA8FE"));
            }
        }
    }

    private boolean isDefaultSystemDream() {
        try {
            String comp = Settings.Secure.getString(getContentResolver(), "screensaver_components");
            int enabled = Settings.Secure.getInt(getContentResolver(), "screensaver_enabled", 0);
            return enabled == 1 && comp != null && comp.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void activateOrOpenDreamSettings() {
        // 1. If WRITE_SECURE_SETTINGS was granted (via ADB / atvTools / Shizuku), activate in 1 click!
        if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED) {
            try {
                Settings.Secure.putInt(getContentResolver(), "screensaver_enabled", 1);
                Settings.Secure.putString(getContentResolver(), "screensaver_components", DREAM_COMPONENT);
                refreshActivationBadges();
                Toast.makeText(this, "Nuvio Ambient is now your default TV screensaver!", Toast.LENGTH_LONG).show();
                return;
            } catch (Exception ignored) {
            }
        }

        // 2. Try opening Android TV / hidden Google TV native Screen Saver picker directly
        Intent[] intents = new Intent[] {
            new Intent().setComponent(new ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.device.display.daydream.DaydreamActivity")),
            new Intent().setComponent(new ComponentName(
                    "com.android.tv.settings",
                    "com.android.tv.settings.system.ScreenSaverActivity")),
            new Intent(Settings.ACTION_DREAM_SETTINGS),
            new Intent("android.settings.DREAM_SETTINGS")
        };

        for (Intent intent : intents) {
            try {
                if (intent.resolveActivity(getPackageManager()) != null) {
                    startActivity(intent);
                    Toast.makeText(this, "Select \"Nuvio Ambient\" as your Screen Saver", Toast.LENGTH_LONG).show();
                    return;
                }
            } catch (Exception ignored) {
            }
        }

        // 3. Fallback guidance dialog for Google TV / Fire TV boxes that completely removed the Dream picker
        new AlertDialog.Builder(this)
                .setTitle("Google TV / Restricted Device Detected")
                .setMessage("This TV hides the native Screen Saver picker.\n\n"
                        + "Easiest (Zero PC / Zero ADB):\n"
                        + "Choose \"No-ADB Auto-Ambient\" below and flip Nuvio Ambient ON in Accessibility.\n\n"
                        + "Or via ADB / atvTools:\n"
                        + "adb shell settings put secure screensaver_components " + DREAM_COMPONENT)
                .setPositiveButton("Open No-ADB Mode", (d, w) -> openAccessibilitySetup())
                .setNegativeButton("Close", null)
                .show();
    }

    private void openAccessibilitySetup() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            Toast.makeText(
                    this,
                    "Enable \"Nuvio Ambient (No-ADB Auto-Start)\" to auto-launch on idle",
                    Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(
                    this,
                    "Open TV Settings > System > Accessibility > Nuvio Ambient",
                    Toast.LENGTH_LONG).show();
        }
    }

    private LinearLayout addRow(LinearLayout parent, String title, String subtitle, String initialValue) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setClickable(true);
        row.setBackgroundResource(R.drawable.setting_row_bg);
        row.setPadding(dp(22), dp(16), dp(22), dp(16));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        left.setLayoutParams(leftLp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        left.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(Color.parseColor("#88FFFFFF"));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        left.addView(s);

        TextView val = new TextView(this);
        val.setTag("value");
        val.setText(initialValue);
        val.setTextColor(Color.parseColor("#6EA8FE"));
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        val.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        row.addView(left);
        row.addView(val);
        parent.addView(row, lp);
        return row;
    }

    private TextView addRowValue(LinearLayout parent, String title, String subtitle, String initialValue, Runnable onClick) {
        LinearLayout row = addRow(parent, title, subtitle, initialValue);
        row.setOnClickListener(v -> onClick.run());
        return row.findViewWithTag("value");
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
