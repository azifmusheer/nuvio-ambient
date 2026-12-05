package com.nuvio.trailersaver;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Clean 2-pane minimal Android TV / Google TV Settings UI for Nuvio Ambient.
 * Left sidebar for categories + live status + Preview CTA; right pane for focused option cards.
 */
public class SettingsActivity extends Activity {
    private static final String DREAM_COMPONENT =
            "com.nuvio.trailersaver/com.nuvio.trailersaver.TrailerDreamService";

    private static final int TAB_GENERAL = 0;
    private static final int TAB_CONTENT = 1;
    private static final int TAB_DISPLAY = 2;
    private static final int TAB_AUDIO = 3;
    private static final int TAB_WATCH_LATER = 4;

    private static final int[] TAB_IDS = { 1001, 1002, 1003, 1004, 1005 };
    private static final int FIRST_ROW_ID = 2001;

    private AppConfig config;
    private int activeTab = TAB_GENERAL;

    private final List<LinearLayout> tabViews = new ArrayList<>();
    private View statusDot;
    private TextView statusLabel;
    private TextView sectionTitle;
    private TextView sectionSubtitle;
    private ScrollView rightScroll;
    private LinearLayout rowsContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        config = AppConfig.load(this);

        // Root 2-pane horizontal layout
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#0A0C12"));

        // --- LEFT SIDEBAR ---
        LinearLayout sidebar = new LinearLayout(this);
        sidebar.setOrientation(LinearLayout.VERTICAL);
        sidebar.setBackgroundColor(Color.parseColor("#0F121B"));
        sidebar.setPadding(dp(24), dp(32), dp(24), dp(28));
        LinearLayout.LayoutParams sideLp = new LinearLayout.LayoutParams(
                dp(272), ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(sidebar, sideLp);

        // Hairline vertical divider
        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#18FFFFFF"));
        root.addView(divider, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));

        // Brand Header (Option B icon + Nuvio Ambient + Live Status)
        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams brandLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brandLp.bottomMargin = dp(28);
        brandRow.setPadding(dp(6), 0, dp(6), 0);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.app_icon);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
            }
        });
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(42), dp(42));
        logoLp.setMarginEnd(dp(12));
        brandRow.addView(logo, logoLp);

        LinearLayout brandText = new LinearLayout(this);
        brandText.setOrientation(LinearLayout.VERTICAL);

        TextView appName = new TextView(this);
        appName.setText("Nuvio Ambient");
        appName.setTextColor(Color.WHITE);
        appName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        appName.setSingleLine(true);
        appName.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        brandText.addView(appName);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams statusRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        statusRowLp.topMargin = dp(2);

        statusDot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.setMarginEnd(dp(6));
        statusRow.addView(statusDot, dotLp);

        statusLabel = new TextView(this);
        statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        statusRow.addView(statusLabel);

        brandText.addView(statusRow, statusRowLp);
        brandRow.addView(brandText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sidebar.addView(brandRow, brandLp);

        // Navigation Category Tabs
        LinearLayout navGroup = new LinearLayout(this);
        navGroup.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams navGroupLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);

        addNavTab(navGroup, TAB_GENERAL, R.drawable.ic_nav_tv, "General");
        addNavTab(navGroup, TAB_CONTENT, R.drawable.ic_nav_film, "Content");
        addNavTab(navGroup, TAB_DISPLAY, R.drawable.ic_nav_display, "Display");
        addNavTab(navGroup, TAB_AUDIO, R.drawable.ic_nav_sound, "Audio");
        addNavTab(navGroup, TAB_WATCH_LATER, R.drawable.ic_opt_check, "Watch Later");
        sidebar.addView(navGroup, navGroupLp);

        // Sidebar Bottom: Preview Ambient CTA + Remote Hint
        View sideDiv = new View(this);
        sideDiv.setBackgroundColor(Color.parseColor("#16FFFFFF"));
        LinearLayout.LayoutParams sideDivLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        sideDivLp.bottomMargin = dp(16);
        sidebar.addView(sideDiv, sideDivLp);

        LinearLayout previewBtn = new LinearLayout(this);
        previewBtn.setOrientation(LinearLayout.HORIZONTAL);
        previewBtn.setGravity(Gravity.CENTER);
        previewBtn.setFocusable(true);
        previewBtn.setClickable(true);
        previewBtn.setBackgroundResource(R.drawable.preview_btn_bg);
        previewBtn.setPadding(dp(16), dp(12), dp(16), dp(12));
        previewBtn.setNextFocusRightId(FIRST_ROW_ID);
        previewBtn.setOnClickListener(v -> startActivity(new Intent(this, PreviewActivity.class)));

        ImageView playIcon = new ImageView(this);
        playIcon.setImageResource(R.drawable.ic_opt_play);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(dp(14), dp(14));
        playLp.setMarginEnd(dp(8));
        previewBtn.addView(playIcon, playLp);

        TextView playLabel = new TextView(this);
        playLabel.setText("Preview Ambient");
        playLabel.setTextColor(Color.WHITE);
        playLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        playLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        previewBtn.addView(playLabel);

        sidebar.addView(previewBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView remoteHint = new TextView(this);
        remoteHint.setText("▲▼ Navigate  •  OK Select");
        remoteHint.setTextColor(Color.parseColor("#66FFFFFF"));
        remoteHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        remoteHint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(12);
        sidebar.addView(remoteHint, hintLp);

        // --- RIGHT CONTENT PANE ---
        LinearLayout rightPane = new LinearLayout(this);
        rightPane.setOrientation(LinearLayout.VERTICAL);
        rightPane.setPadding(dp(44), dp(36), dp(48), dp(28));
        root.addView(rightPane, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        sectionTitle = new TextView(this);
        sectionTitle.setTextColor(Color.WHITE);
        sectionTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        sectionTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        rightPane.addView(sectionTitle);

        sectionSubtitle = new TextView(this);
        sectionSubtitle.setTextColor(Color.parseColor("#80FFFFFF"));
        sectionSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams secSubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        secSubLp.topMargin = dp(4);
        secSubLp.bottomMargin = dp(24);
        rightPane.addView(sectionSubtitle, secSubLp);

        rightScroll = new ScrollView(this);
        rightScroll.setVerticalScrollBarEnabled(false);
        rowsContainer = new LinearLayout(this);
        rowsContainer.setOrientation(LinearLayout.VERTICAL);
        rowsContainer.setPadding(dp(2), dp(2), dp(2), dp(12));
        rightScroll.addView(rowsContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightPane.addView(rightScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        updateSidebarStatus();
        selectTab(TAB_GENERAL);
        tabViews.get(TAB_GENERAL).requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        config = AppConfig.load(this);
        updateSidebarStatus();
        View cur = getCurrentFocus();
        boolean focusInRows = false;
        if (cur != null) {
            for (int i = 0; i < rowsContainer.getChildCount(); i++) {
                if (rowsContainer.getChildAt(i) == cur) {
                    focusInRows = true;
                    break;
                }
            }
        }
        renderActiveTab(focusInRows);
    }

    private void addNavTab(LinearLayout parent, final int tabIndex, int iconRes, String label) {
        LinearLayout tab = new LinearLayout(this);
        tab.setId(TAB_IDS[tabIndex]);
        tab.setOrientation(LinearLayout.HORIZONTAL);
        tab.setGravity(Gravity.CENTER_VERTICAL);
        tab.setFocusable(true);
        tab.setClickable(true);
        tab.setBackgroundResource(R.drawable.nav_tab_bg);
        tab.setPadding(dp(14), dp(13), dp(14), dp(13));
        tab.setNextFocusRightId(FIRST_ROW_ID);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setTag("icon");
        LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        ivLp.setMarginEnd(dp(12));
        tab.addView(iv, ivLp);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setTag("label");
        tab.addView(tv);

        tab.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus && activeTab != tabIndex) {
                selectTab(tabIndex);
            }
        });
        tab.setOnClickListener(v -> {
            selectTab(tabIndex);
            View firstRow = rowsContainer.findViewById(FIRST_ROW_ID);
            if (firstRow != null) firstRow.requestFocus();
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        parent.addView(tab, lp);
        tabViews.add(tab);
    }

    private void selectTab(int tabIndex) {
        activeTab = tabIndex;
        for (int i = 0; i < tabViews.size(); i++) {
            LinearLayout t = tabViews.get(i);
            boolean selected = (i == tabIndex);
            t.setSelected(selected);
            TextView lbl = t.findViewWithTag("label");
            ImageView ic = t.findViewWithTag("icon");
            if (lbl != null) lbl.setTextColor(selected ? Color.WHITE : Color.parseColor("#99FFFFFF"));
            if (ic != null) ic.setAlpha(selected ? 1.0f : 0.65f);
        }
        renderActiveTab(false);
    }

    private void renderActiveTab(boolean restoreFocusIndex) {
        int focusedIdx = -1;
        final int savedScrollY = rightScroll != null ? rightScroll.getScrollY() : 0;
        if (restoreFocusIndex) {
            View cur = getCurrentFocus();
            for (int i = 0; i < rowsContainer.getChildCount(); i++) {
                if (rowsContainer.getChildAt(i) == cur) {
                    focusedIdx = i;
                    break;
                }
            }
        }

        rowsContainer.removeAllViews();
        int leftBackId = TAB_IDS[activeTab];

        switch (activeTab) {
            case TAB_GENERAL:
                sectionTitle.setText("General");
                sectionSubtitle.setText("Default screensaver activation & remote behavior");

                boolean isDefault = isDefaultSystemDream();
                addPillRow(
                        R.drawable.ic_opt_check,
                        "Default TV Screensaver",
                        "Open Android TV Screen Saver picker to choose Nuvio Ambient",
                        isDefault ? "✓ Active" : "Set Default",
                        isDefault,
                        leftBackId,
                        pill -> activateOrOpenDreamSettings());

                addPillRow(
                        R.drawable.ic_nav_tv,
                        "Google TV / Onn 4K Setup",
                        "View quick 2-line atvTools / ADB command for Google TV",
                        "Guide",
                        false,
                        leftBackId,
                        pill -> showGoogleTvGuide());

                addPillRow(
                        R.drawable.ic_opt_remote,
                        "OK Button Opens",
                        "App launched when pressing OK during a trailer",
                        config.getOkActionLabel(),
                        false,
                        leftBackId,
                        pill -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.OK_ACTIONS.length; i++) {
                                if (AppConfig.OK_ACTIONS[i].equals(config.okAction)) { idx = i; break; }
                            }
                            config.okAction = AppConfig.OK_ACTIONS[(idx + 1) % AppConfig.OK_ACTIONS.length];
                            config.openInNuvioOnOk = AppConfig.OK_ACTION_NUVIO.equals(config.okAction);
                            config.save(this);
                            pill.setText(config.getOkActionLabel());
                        });
                break;

            case TAB_CONTENT:
                sectionTitle.setText("Content");
                sectionSubtitle.setText("Languages, genres, trailer clip length & no-repeat history");

                addPillRow(
                        R.drawable.ic_opt_globe,
                        "Trailer Feed",
                        "Global mix (790+), Tamil & Malayalam, Indo Horror, or Series",
                        config.getFeedLabel(),
                        false,
                        leftBackId,
                        pill -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.FEEDS.length; i++) {
                                if (AppConfig.FEEDS[i].equals(config.feed)) { idx = i; break; }
                            }
                            config.feed = AppConfig.FEEDS[(idx + 1) % AppConfig.FEEDS.length];
                            config.save(this);
                            pill.setText(config.getFeedLabel());
                        });

                addPillRow(
                        R.drawable.ic_opt_tag,
                        "Genre Filter",
                        "Limit trailers to a specific genre",
                        config.genre,
                        false,
                        leftBackId,
                        pill -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.GENRES.length; i++) {
                                if (AppConfig.GENRES[i].equalsIgnoreCase(config.genre)) { idx = i; break; }
                            }
                            config.genre = AppConfig.GENRES[(idx + 1) % AppConfig.GENRES.length];
                            config.save(this);
                            pill.setText(config.genre);
                        });

                addPillRow(
                        R.drawable.ic_opt_clock,
                        "Clip Length",
                        "How long each trailer plays before switching",
                        config.getClipDurationLabel(),
                        false,
                        leftBackId,
                        pill -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.CLIP_DURATIONS.length; i++) {
                                if (AppConfig.CLIP_DURATIONS[i] == config.clipDurationSec) { idx = i; break; }
                            }
                            config.clipDurationSec = AppConfig.CLIP_DURATIONS[(idx + 1) % AppConfig.CLIP_DURATIONS.length];
                            config.save(this);
                            pill.setText(config.getClipDurationLabel());
                        });

                int seen = WatchedHistory.getSeenCount(this);
                addPillRow(
                        R.drawable.ic_opt_repeat,
                        "No-Repeat Memory",
                        "Remembers watched trailers across restarts — press OK to reset",
                        seen + " seen  •  Reset",
                        false,
                        leftBackId,
                        pill -> {
                            WatchedHistory.clear(this);
                            Toast.makeText(this, "Watched trailer history reset", Toast.LENGTH_SHORT).show();
                            pill.setText("0 seen  •  Reset");
                        });
                break;

            case TAB_DISPLAY:
                sectionTitle.setText("Display");
                sectionSubtitle.setText("Screen scaling, official logos, weather & clock");

                addToggleRow(
                        R.drawable.ic_opt_expand,
                        "Fill Screen (No Bars)",
                        "Auto-crop baked-in black bars on widescreen trailers",
                        config.fillScreen,
                        leftBackId,
                        () -> {
                            config.fillScreen = !config.fillScreen;
                            config.save(this);
                            return config.fillScreen;
                        });

                addToggleRow(
                        R.drawable.ic_opt_image,
                        "Movie Title Logos",
                        "Show official transparent title artwork in bottom-left",
                        config.showLogos,
                        leftBackId,
                        () -> {
                            config.showLogos = !config.showLogos;
                            config.save(this);
                            return config.showLogos;
                        });

                addToggleRow(
                        R.drawable.ic_opt_image,
                        "Show Cast & Artists",
                        "Show compact circular cast headshots & character names during trailers",
                        config.showCast,
                        leftBackId,
                        () -> {
                            config.showCast = !config.showCast;
                            config.save(this);
                            return config.showCast;
                        });

                addToggleRow(
                        R.drawable.ic_opt_cloud,
                        "Live Animated Weather",
                        "Show animated weather icon & local condition beside date",
                        config.showWeather,
                        leftBackId,
                        () -> {
                            config.showWeather = !config.showWeather;
                            config.save(this);
                            return config.showWeather;
                        });

                addPillRow(
                        R.drawable.ic_opt_cloud,
                        "Temperature Unit",
                        "Choose Celsius or Fahrenheit",
                        config.useFahrenheit ? "Fahrenheit (°F)" : "Celsius (°C)",
                        false,
                        leftBackId,
                        pill -> {
                            config.useFahrenheit = !config.useFahrenheit;
                            config.save(this);
                            WeatherClient.invalidateWeatherCache(this);
                            pill.setText(config.useFahrenheit ? "Fahrenheit (°F)" : "Celsius (°C)");
                        });

                addPillRow(
                        R.drawable.ic_opt_cloud,
                        "Weather Location",
                        "Choose Auto-Detect, browse Cities & Sub-Cities, or search",
                        getWeatherLocationSummary(),
                        "custom".equals(config.weatherLocationMode) && !config.weatherLocationName.isEmpty(),
                        leftBackId,
                        this::showWeatherLocationDialog);

                addToggleRow(
                        R.drawable.ic_opt_cloud,
                        "Show Location Name",
                        "Display selected city or sub-city name next to weather",
                        config.showWeatherLocation,
                        leftBackId,
                        () -> {
                            config.showWeatherLocation = !config.showWeatherLocation;
                            config.save(this);
                            WeatherClient.invalidateWeatherCache(this);
                            return config.showWeatherLocation;
                        });

                addToggleRow(
                        R.drawable.ic_opt_cloud,
                        "Feels Like Temperature",
                        "Show apparent ('Feels Like') temperature beside live weather",
                        config.showFeelsLike,
                        leftBackId,
                        () -> {
                            config.showFeelsLike = !config.showFeelsLike;
                            config.save(this);
                            WeatherClient.invalidateWeatherCache(this);
                            return config.showFeelsLike;
                        });

                addPillRow(
                        R.drawable.ic_opt_clock,
                        "Clock Format",
                        "Bottom-right corner clock display",
                        config.use24Hour ? "24-hour" : "12-hour",
                        false,
                        leftBackId,
                        pill -> {
                            config.use24Hour = !config.use24Hour;
                            config.save(this);
                            pill.setText(config.use24Hour ? "24-hour" : "12-hour");
                        });

                addSliderRow(
                        R.drawable.ic_opt_clock,
                        "Clock Size",
                        "Use ◀ ▶ or OK to adjust clock text size",
                        config.getClockSizeIndex(),
                        AppConfig.CLOCK_SIZES.length - 1,
                        config.getClockSizeLabel(),
                        leftBackId,
                        newIdx -> {
                            config.clockSizeSp = AppConfig.CLOCK_SIZES[newIdx];
                            config.save(this);
                            return config.getClockSizeLabel();
                        });

                addSliderRow(
                        R.drawable.ic_opt_clock,
                        "Clock Thickness",
                        "Use ◀ ▶ or OK to make clock thinner or bolder",
                        Math.max(0, Math.min(AppConfig.CLOCK_WEIGHT_LABELS.length - 1, config.clockWeight)),
                        AppConfig.CLOCK_WEIGHT_LABELS.length - 1,
                        config.getClockWeightLabel(),
                        leftBackId,
                        newIdx -> {
                            config.clockWeight = newIdx;
                            config.save(this);
                            return config.getClockWeightLabel();
                        });
                break;

            case TAB_AUDIO:
                sectionTitle.setText("Audio");
                sectionSubtitle.setText("Sound during playback (press ▲ Up while watching trailers to toggle live)");

                addToggleRow(
                        R.drawable.ic_nav_sound,
                        "Mute Trailers",
                        "Keep ambient mode silent by default (recommended)",
                        config.muted,
                        leftBackId,
                        () -> {
                            config.muted = !config.muted;
                            config.save(this);
                            return config.muted;
                        });
                break;

            case TAB_WATCH_LATER:
                sectionTitle.setText("Watch Later");
                sectionSubtitle.setText("Saved with ▼ Down during trailers (also synced to Nuvio List)");

                List<TrailerItem> saved = WatchLaterStore.load(this);
                if (saved.isEmpty()) {
                    addPillRow(
                            R.drawable.ic_opt_check,
                            "No Saved Titles Yet",
                            "Press ▼ Down while watching any trailer in Nuvio Ambient to save it here & to your Nuvio List",
                            "Empty",
                            false,
                            leftBackId,
                            pill -> {});
                } else {
                    addPillRow(
                            R.drawable.ic_opt_repeat,
                            "Clear Watch Later List",
                            saved.size() + " saved title(s) — press OK to clear local list",
                            "Clear All",
                            false,
                            leftBackId,
                            pill -> {
                                WatchLaterStore.clear(this);
                                Toast.makeText(this, "Watch Later list cleared", Toast.LENGTH_SHORT).show();
                                renderActiveTab(true);
                            });
                    for (int i = 0; i < saved.size(); i++) {
                        final TrailerItem item = saved.get(i);
                        String meta = item.getSubtitle();
                        if (!item.imdbRating.isEmpty()) {
                            meta = meta.isEmpty() ? ("IMDb " + item.imdbRating) : ("IMDb " + item.imdbRating + "  •  " + meta);
                        }
                        if (meta.isEmpty()) meta = item.type;
                        addPillRow(
                                R.drawable.ic_opt_play,
                                item.title,
                                meta,
                                "Open in Nuvio",
                                false,
                                leftBackId,
                                pill -> openSavedItem(item));
                    }
                }
                break;
        }

        if (rowsContainer.getChildCount() > 0) {
            rowsContainer.getChildAt(0).setId(FIRST_ROW_ID);
        }
        if (restoreFocusIndex && focusedIdx >= 0 && focusedIdx < rowsContainer.getChildCount()) {
            final View target = rowsContainer.getChildAt(focusedIdx);
            if (rightScroll != null) {
                rightScroll.post(() -> {
                    rightScroll.scrollTo(0, savedScrollY);
                    target.requestFocus();
                });
            } else {
                target.requestFocus();
            }
        }
    }

    private LinearLayout createBaseCard(int iconRes, String title, String subtitle, int leftBackId, Runnable onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackgroundResource(R.drawable.setting_card_bg);
        card.setPadding(dp(18), dp(15), dp(18), dp(15));
        card.setNextFocusLeftId(leftBackId);
        card.setOnClickListener(v -> onClick.run());

        // Leading icon container
        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackgroundResource(R.drawable.icon_box_bg);
        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(19), dp(19), Gravity.CENTER);
        iconBox.addView(iv, ivLp);
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(dp(38), dp(38));
        boxLp.setMarginEnd(dp(15));
        card.addView(iconBox, boxLp);

        // Title + subtitle
        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textCol.addView(t);

        TextView s = new TextView(this);
        s.setText(subtitle);
        s.setTextColor(Color.parseColor("#80FFFFFF"));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(2);
        textCol.addView(s, sLp);

        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginEnd(dp(16));
        card.addView(textCol, textLp);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(11);
        rowsContainer.addView(card, cardLp);
        return card;
    }

    private interface PillClick {
        void onClick(TextView pill);
    }

    private interface BooleanSupplier {
        boolean toggle();
    }

    private interface SliderChange {
        String onChange(int newStep);
    }

    private void addPillRow(
            int iconRes,
            String title,
            String subtitle,
            String value,
            boolean isGreenActive,
            int leftBackId,
            final PillClick onClick) {
        final TextView pill = new TextView(this);
        LinearLayout card = createBaseCard(iconRes, title, subtitle, leftBackId, () -> onClick.onClick(pill));

        pill.setText(value);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pill.setPadding(dp(13), dp(6), dp(13), dp(6));
        if (isGreenActive) {
            pill.setBackgroundResource(R.drawable.pill_active_bg);
            pill.setTextColor(Color.parseColor("#4ADE80"));
        } else {
            pill.setBackgroundResource(R.drawable.pill_value_bg);
            pill.setTextColor(Color.parseColor("#E2E8F0"));
        }
        card.addView(pill);
    }

    private void addToggleRow(
            int iconRes,
            String title,
            String subtitle,
            boolean initialChecked,
            int leftBackId,
            final BooleanSupplier onToggle) {
        final FrameLayout track = new FrameLayout(this);
        final GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(dp(99));
        trackBg.setColor(initialChecked ? Color.parseColor("#3B82F6") : Color.parseColor("#2EFFFFFF"));
        track.setBackground(trackBg);

        final View thumb = new View(this);
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setShape(GradientDrawable.OVAL);
        thumbBg.setColor(Color.WHITE);
        thumb.setBackground(thumbBg);

        final FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(
                dp(18), dp(18), Gravity.CENTER_VERTICAL | (initialChecked ? Gravity.END : Gravity.START));
        thumbLp.setMarginStart(dp(3));
        thumbLp.setMarginEnd(dp(3));
        track.addView(thumb, thumbLp);

        LinearLayout card = createBaseCard(iconRes, title, subtitle, leftBackId, () -> {
            boolean nowChecked = onToggle.toggle();
            trackBg.setColor(nowChecked ? Color.parseColor("#3B82F6") : Color.parseColor("#2EFFFFFF"));
            thumbLp.gravity = Gravity.CENTER_VERTICAL | (nowChecked ? Gravity.END : Gravity.START);
            thumb.setLayoutParams(thumbLp);
        });

        card.addView(track, new LinearLayout.LayoutParams(dp(44), dp(24)));
    }

    private void addSliderRow(
            int iconRes,
            String title,
            String subtitle,
            final int initialStep,
            final int maxStep,
            String initialLabel,
            int leftBackId,
            final SliderChange onChange) {
        final int[] stepHolder = { initialStep };

        LinearLayout sliderCol = new LinearLayout(this);
        sliderCol.setOrientation(LinearLayout.VERTICAL);
        sliderCol.setGravity(Gravity.END);

        final TextView lbl = new TextView(this);
        lbl.setText(initialLabel);
        lbl.setTextColor(Color.parseColor("#E2E8F0"));
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.bottomMargin = dp(7);
        sliderCol.addView(lbl, lblLp);

        final int trackWidth = dp(136);
        final int thumbSize = dp(14);
        final int barHeight = dp(5);

        FrameLayout sliderBox = new FrameLayout(this);

        View bgBar = new View(this);
        GradientDrawable bgDraw = new GradientDrawable();
        bgDraw.setCornerRadius(dp(99));
        bgDraw.setColor(Color.parseColor("#2BFFFFFF"));
        bgBar.setBackground(bgDraw);
        sliderBox.addView(bgBar, new FrameLayout.LayoutParams(trackWidth, barHeight, Gravity.CENTER_VERTICAL));

        float initFrac = maxStep > 0 ? ((float) initialStep / (float) maxStep) : 0f;
        int initFillW = Math.max(dp(6), Math.round(initFrac * (trackWidth - thumbSize)) + (thumbSize / 2));
        final View fillBar = new View(this);
        GradientDrawable fillDraw = new GradientDrawable();
        fillDraw.setCornerRadius(dp(99));
        fillDraw.setColor(Color.parseColor("#3B82F6"));
        fillBar.setBackground(fillDraw);
        final FrameLayout.LayoutParams fillLp = new FrameLayout.LayoutParams(
                initFillW, barHeight, Gravity.CENTER_VERTICAL | Gravity.START);
        sliderBox.addView(fillBar, fillLp);

        final View thumb = new View(this);
        GradientDrawable thumbDraw = new GradientDrawable();
        thumbDraw.setShape(GradientDrawable.OVAL);
        thumbDraw.setColor(Color.WHITE);
        thumb.setBackground(thumbDraw);
        final FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(
                thumbSize, thumbSize, Gravity.CENTER_VERTICAL | Gravity.START);
        thumbLp.setMarginStart(Math.round(initFrac * (trackWidth - thumbSize)));
        sliderBox.addView(thumb, thumbLp);

        sliderCol.addView(sliderBox, new LinearLayout.LayoutParams(trackWidth, dp(18)));

        final SliderChange applyStep = next -> {
            stepHolder[0] = next;
            String newLabel = onChange.onChange(next);
            lbl.setText(newLabel);
            float frac = maxStep > 0 ? ((float) next / (float) maxStep) : 0f;
            fillLp.width = Math.max(dp(6), Math.round(frac * (trackWidth - thumbSize)) + (thumbSize / 2));
            fillBar.setLayoutParams(fillLp);
            thumbLp.setMarginStart(Math.round(frac * (trackWidth - thumbSize)));
            thumb.setLayoutParams(thumbLp);
            return newLabel;
        };

        LinearLayout card = createBaseCard(iconRes, title, subtitle, leftBackId, () -> {
            int next = (stepHolder[0] + 1) % (maxStep + 1);
            applyStep.onChange(next);
        });

        card.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (stepHolder[0] < maxStep) {
                    applyStep.onChange(stepHolder[0] + 1);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (stepHolder[0] > 0) {
                    applyStep.onChange(stepHolder[0] - 1);
                    return true;
                }
                return false;
            }
            return false;
        });

        card.addView(sliderCol);
    }

    private void openSavedItem(TrailerItem item) {
        if (!item.id.isEmpty()) {
            Uri uri = Uri.parse("nuvio://detail/" + item.type + "/" + item.id);
            String[] pkgs = { "com.nuvio.tv.core", "com.nuvio.tv.launcher", "com.nuvio.tv", null };
            for (String pkg : pkgs) {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (pkg != null) intent.setPackage(pkg);
                    startActivity(intent);
                    return;
                } catch (Exception ignored) {
                }
            }
        }
        if (!item.youtubeId.isEmpty()) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=" + item.youtubeId));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (Exception ignored) {
            }
        }
    }

    private void updateSidebarStatus() {
        boolean nativeActive = isDefaultSystemDream();

        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);

        if (nativeActive) {
            dot.setColor(Color.parseColor("#4ADE80"));
            statusLabel.setText("Active Default");
            statusLabel.setTextColor(Color.parseColor("#4ADE80"));
        } else {
            dot.setColor(Color.parseColor("#FBBF24"));
            statusLabel.setText("Not Set Yet");
            statusLabel.setTextColor(Color.parseColor("#FBBF24"));
        }
        statusDot.setBackground(dot);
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

        showGoogleTvGuide();
    }

    private void showGoogleTvGuide() {
        new AlertDialog.Builder(this)
                .setTitle("Set Default on Google TV / Onn 4K")
                .setMessage("Google TV hides third-party screensavers from its Settings menu.\n\n"
                        + "Run these 2 lines once using atvTools (phone app) or ADB:\n\n"
                        + "settings put secure screensaver_enabled 1\n\n"
                        + "settings put secure screensaver_components " + DREAM_COMPONENT + "\n\n"
                        + "After running this once, Nuvio Ambient stays your default screensaver across restarts.")
                .setPositiveButton("Got it", null)
                .show();
    }

    private String getWeatherLocationSummary() {
        if ("custom".equals(config.weatherLocationMode)
                && config.weatherLocationName != null
                && !config.weatherLocationName.trim().isEmpty()) {
            return config.weatherLocationName.trim();
        }
        String cachedCity = WeatherClient.getCachedAutoCity(this);
        return (cachedCity != null && !cachedCity.isEmpty())
                ? ("Auto (" + cachedCity + ")")
                : "Auto-Detect";
    }

    private void applySelectedWeatherLocation(WeatherClient.LocationOption loc, TextView locationPill) {
        if (loc == null) return;
        config.weatherLocationMode = "custom";
        config.weatherLocationName = loc.name;
        config.weatherLat = (float) loc.lat;
        config.weatherLon = (float) loc.lon;
        config.save(this);
        WeatherClient.invalidateWeatherCache(this);
        if (locationPill != null) {
            locationPill.setText(getWeatherLocationSummary());
        }
        Toast.makeText(this, "Weather location: " + loc.name, Toast.LENGTH_SHORT).show();
    }

    private void showWeatherLocationDialog(final TextView locationPill) {
        final List<WeatherLocations.CityGroup> directory = WeatherLocations.getDirectory();
        final String[] items = new String[2 + directory.size()];
        String autoCity = WeatherClient.getCachedAutoCity(this);
        items[0] = (autoCity != null && !autoCity.isEmpty())
                ? "Auto-Detect by IP (" + autoCity + ")"
                : "Auto-Detect by IP";
        items[1] = "Search Any City or Sub-City...";
        for (int i = 0; i < directory.size(); i++) {
            WeatherLocations.CityGroup group = directory.get(i);
            items[2 + i] = group.cityName + "  (" + group.subCities.size() + " areas)";
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Weather Location")
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        config.weatherLocationMode = "auto";
                        config.weatherLocationName = "";
                        config.weatherLat = Float.NaN;
                        config.weatherLon = Float.NaN;
                        config.save(this);
                        WeatherClient.invalidateWeatherCache(this);
                        if (locationPill != null) {
                            locationPill.setText(getWeatherLocationSummary());
                        }
                        Toast.makeText(this, "Weather location: Auto-Detect", Toast.LENGTH_SHORT).show();
                    } else if (which == 1) {
                        showWeatherSearchDialog(locationPill);
                    } else {
                        int groupIdx = which - 2;
                        if (groupIdx >= 0 && groupIdx < directory.size()) {
                            showSubCitiesDialog(directory.get(groupIdx), locationPill);
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showSubCitiesDialog(final WeatherLocations.CityGroup group, final TextView locationPill) {
        final List<WeatherClient.LocationOption> subs = group.subCities;
        final String[] labels = new String[subs.size()];
        for (int i = 0; i < subs.size(); i++) {
            WeatherClient.LocationOption loc = subs.get(i);
            labels[i] = (loc.subtitle != null && !loc.subtitle.isEmpty())
                    ? (loc.name + "  —  " + loc.subtitle)
                    : loc.name;
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(group.cityName)
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < subs.size()) {
                        applySelectedWeatherLocation(subs.get(which), locationPill);
                    }
                })
                .setNeutralButton("Back", (d, w) -> showWeatherLocationDialog(locationPill))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showWeatherSearchDialog(final TextView locationPill) {
        final FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(22), dp(12), dp(22), dp(4));

        final EditText input = new EditText(this);
        input.setHint("City or sub-city (e.g. Wellawatte, Brooklyn, Shinjuku)");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Search City or Sub-City")
                .setView(wrap)
                .setPositiveButton("Search", (d, w) -> {
                    String query = input.getText().toString().trim();
                    if (!query.isEmpty()) {
                        runWeatherLocationSearch(query, locationPill);
                    }
                })
                .setNeutralButton("Back", (d, w) -> showWeatherLocationDialog(locationPill))
                .setNegativeButton("Cancel", null)
                .create();

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN)) {
                String query = input.getText().toString().trim();
                dialog.dismiss();
                if (!query.isEmpty()) {
                    runWeatherLocationSearch(query, locationPill);
                }
                return true;
            }
            return false;
        });

        dialog.show();
        input.requestFocus();
    }

    private void runWeatherLocationSearch(final String query, final TextView locationPill) {
        Toast.makeText(this, "Searching \"" + query + "\"...", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final List<WeatherClient.LocationOption> results = WeatherClient.searchLocations(query);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (results == null || results.isEmpty()) {
                    new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                            .setTitle("No Locations Found")
                            .setMessage("No cities or sub-cities matched \"" + query + "\". Try another spelling or browse cities.")
                            .setPositiveButton("Try Again", (d, w) -> showWeatherSearchDialog(locationPill))
                            .setNegativeButton("Cancel", null)
                            .show();
                    return;
                }
                final String[] labels = new String[results.size()];
                for (int i = 0; i < results.size(); i++) {
                    WeatherClient.LocationOption loc = results.get(i);
                    labels[i] = (loc.subtitle != null && !loc.subtitle.isEmpty())
                            ? (loc.name + "  —  " + loc.subtitle)
                            : loc.name;
                }
                new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Select Location (" + query + ")")
                        .setItems(labels, (d, which) -> {
                            if (which >= 0 && which < results.size()) {
                                applySelectedWeatherLocation(results.get(which), locationPill);
                            }
                        })
                        .setNeutralButton("Search Again", (d, w) -> showWeatherSearchDialog(locationPill))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }).start();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
