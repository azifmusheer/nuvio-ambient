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
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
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

    private static final int[] TAB_IDS = { 1001, 1002, 1003, 1004 };
    private static final int FIRST_ROW_ID = 2001;

    private AppConfig config;
    private int activeTab = TAB_GENERAL;

    private final List<LinearLayout> tabViews = new ArrayList<>();
    private View statusDot;
    private TextView statusLabel;
    private TextView sectionTitle;
    private TextView sectionSubtitle;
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

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        rowsContainer = new LinearLayout(this);
        rowsContainer.setOrientation(LinearLayout.VERTICAL);
        rowsContainer.setPadding(dp(2), dp(2), dp(2), dp(12));
        scroll.addView(rowsContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightPane.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        updateSidebarStatus();
        selectTab(TAB_GENERAL);
        tabViews.get(TAB_GENERAL).requestFocus();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateSidebarStatus();
        renderActiveTab(false);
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
                        this::activateOrOpenDreamSettings);

                addPillRow(
                        R.drawable.ic_nav_tv,
                        "Google TV / Onn 4K Setup",
                        "View quick 2-line atvTools / ADB command for Google TV",
                        "Guide",
                        false,
                        leftBackId,
                        this::showGoogleTvGuide);

                addPillRow(
                        R.drawable.ic_opt_remote,
                        "OK Button Opens",
                        "App launched when pressing OK during a trailer",
                        config.getOkActionLabel(),
                        false,
                        leftBackId,
                        () -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.OK_ACTIONS.length; i++) {
                                if (AppConfig.OK_ACTIONS[i].equals(config.okAction)) { idx = i; break; }
                            }
                            config.okAction = AppConfig.OK_ACTIONS[(idx + 1) % AppConfig.OK_ACTIONS.length];
                            config.openInNuvioOnOk = AppConfig.OK_ACTION_NUVIO.equals(config.okAction);
                            config.save(this);
                            renderActiveTab(true);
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
                        () -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.FEEDS.length; i++) {
                                if (AppConfig.FEEDS[i].equals(config.feed)) { idx = i; break; }
                            }
                            config.feed = AppConfig.FEEDS[(idx + 1) % AppConfig.FEEDS.length];
                            config.save(this);
                            renderActiveTab(true);
                        });

                addPillRow(
                        R.drawable.ic_opt_tag,
                        "Genre Filter",
                        "Limit trailers to a specific genre",
                        config.genre,
                        false,
                        leftBackId,
                        () -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.GENRES.length; i++) {
                                if (AppConfig.GENRES[i].equalsIgnoreCase(config.genre)) { idx = i; break; }
                            }
                            config.genre = AppConfig.GENRES[(idx + 1) % AppConfig.GENRES.length];
                            config.save(this);
                            renderActiveTab(true);
                        });

                addPillRow(
                        R.drawable.ic_opt_clock,
                        "Clip Length",
                        "How long each trailer plays before switching",
                        config.getClipDurationLabel(),
                        false,
                        leftBackId,
                        () -> {
                            int idx = 0;
                            for (int i = 0; i < AppConfig.CLIP_DURATIONS.length; i++) {
                                if (AppConfig.CLIP_DURATIONS[i] == config.clipDurationSec) { idx = i; break; }
                            }
                            config.clipDurationSec = AppConfig.CLIP_DURATIONS[(idx + 1) % AppConfig.CLIP_DURATIONS.length];
                            config.save(this);
                            renderActiveTab(true);
                        });

                int seen = WatchedHistory.getSeenCount(this);
                addPillRow(
                        R.drawable.ic_opt_repeat,
                        "No-Repeat Memory",
                        "Remembers watched trailers across restarts — press OK to reset",
                        seen + " seen  •  Reset",
                        false,
                        leftBackId,
                        () -> {
                            WatchedHistory.clear(this);
                            Toast.makeText(this, "Watched trailer history reset", Toast.LENGTH_SHORT).show();
                            renderActiveTab(true);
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
                            renderActiveTab(true);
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
                            renderActiveTab(true);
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
                            renderActiveTab(true);
                        });

                addPillRow(
                        R.drawable.ic_opt_cloud,
                        "Temperature Unit",
                        "Choose Celsius or Fahrenheit",
                        config.useFahrenheit ? "Fahrenheit (°F)" : "Celsius (°C)",
                        false,
                        leftBackId,
                        () -> {
                            config.useFahrenheit = !config.useFahrenheit;
                            config.save(this);
                            renderActiveTab(true);
                        });

                addPillRow(
                        R.drawable.ic_opt_clock,
                        "Clock Format",
                        "Bottom-right corner clock display",
                        config.use24Hour ? "24-hour" : "12-hour",
                        false,
                        leftBackId,
                        () -> {
                            config.use24Hour = !config.use24Hour;
                            config.save(this);
                            renderActiveTab(true);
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
                            renderActiveTab(true);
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
                            renderActiveTab(true);
                        });
                break;

            case TAB_AUDIO:
                sectionTitle.setText("Audio");
                sectionSubtitle.setText("Control sound during ambient trailer playback");

                addToggleRow(
                        R.drawable.ic_nav_sound,
                        "Mute Trailers",
                        "Keep ambient mode silent while idle (recommended)",
                        config.muted,
                        leftBackId,
                        () -> {
                            config.muted = !config.muted;
                            config.save(this);
                            renderActiveTab(true);
                        });
                break;
        }

        if (rowsContainer.getChildCount() > 0) {
            rowsContainer.getChildAt(0).setId(FIRST_ROW_ID);
        }
        if (restoreFocusIndex && focusedIdx >= 0 && focusedIdx < rowsContainer.getChildCount()) {
            rowsContainer.getChildAt(focusedIdx).requestFocus();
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

    private void addPillRow(
            int iconRes,
            String title,
            String subtitle,
            String value,
            boolean isGreenActive,
            int leftBackId,
            Runnable onClick) {
        LinearLayout card = createBaseCard(iconRes, title, subtitle, leftBackId, onClick);

        TextView pill = new TextView(this);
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
            boolean checked,
            int leftBackId,
            Runnable onClick) {
        LinearLayout card = createBaseCard(iconRes, title, subtitle, leftBackId, onClick);

        FrameLayout track = new FrameLayout(this);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(dp(99));
        trackBg.setColor(checked ? Color.parseColor("#3B82F6") : Color.parseColor("#2EFFFFFF"));
        track.setBackground(trackBg);

        View thumb = new View(this);
        GradientDrawable thumbBg = new GradientDrawable();
        thumbBg.setShape(GradientDrawable.OVAL);
        thumbBg.setColor(Color.WHITE);
        thumb.setBackground(thumbBg);

        FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(
                dp(18), dp(18), Gravity.CENTER_VERTICAL | (checked ? Gravity.END : Gravity.START));
        thumbLp.setMarginStart(dp(3));
        thumbLp.setMarginEnd(dp(3));
        track.addView(thumb, thumbLp);

        card.addView(track, new LinearLayout.LayoutParams(dp(44), dp(24)));
    }

    private interface IntConsumer {
        void accept(int value);
    }

    private void addSliderRow(
            int iconRes,
            String title,
            String subtitle,
            final int currentStep,
            final int maxStep,
            String valueLabel,
            int leftBackId,
            final IntConsumer onChange) {
        LinearLayout card = createBaseCard(iconRes, title, subtitle, leftBackId, () -> {
            int next = (currentStep + 1) % (maxStep + 1);
            onChange.accept(next);
        });

        card.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (currentStep < maxStep) {
                    onChange.accept(currentStep + 1);
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (currentStep > 0) {
                    onChange.accept(currentStep - 1);
                    return true;
                }
                // At minimum step, allow Left D-pad to return smoothly to the sidebar
                return false;
            }
            return false;
        });

        LinearLayout sliderCol = new LinearLayout(this);
        sliderCol.setOrientation(LinearLayout.VERTICAL);
        sliderCol.setGravity(Gravity.END);

        TextView lbl = new TextView(this);
        lbl.setText(valueLabel);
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

        // Background track
        View bgBar = new View(this);
        GradientDrawable bgDraw = new GradientDrawable();
        bgDraw.setCornerRadius(dp(99));
        bgDraw.setColor(Color.parseColor("#2BFFFFFF"));
        bgBar.setBackground(bgDraw);
        FrameLayout.LayoutParams bgLp = new FrameLayout.LayoutParams(trackWidth, barHeight, Gravity.CENTER_VERTICAL);
        sliderBox.addView(bgBar, bgLp);

        // Filled active track
        float frac = maxStep > 0 ? ((float) currentStep / (float) maxStep) : 0f;
        int fillW = Math.max(dp(6), Math.round(frac * (trackWidth - thumbSize)) + (thumbSize / 2));
        View fillBar = new View(this);
        GradientDrawable fillDraw = new GradientDrawable();
        fillDraw.setCornerRadius(dp(99));
        fillDraw.setColor(Color.parseColor("#3B82F6"));
        fillBar.setBackground(fillDraw);
        FrameLayout.LayoutParams fillLp = new FrameLayout.LayoutParams(fillW, barHeight, Gravity.CENTER_VERTICAL | Gravity.START);
        sliderBox.addView(fillBar, fillLp);

        // Crisp white circular thumb
        View thumb = new View(this);
        GradientDrawable thumbDraw = new GradientDrawable();
        thumbDraw.setShape(GradientDrawable.OVAL);
        thumbDraw.setColor(Color.WHITE);
        thumb.setBackground(thumbDraw);
        FrameLayout.LayoutParams thumbLp = new FrameLayout.LayoutParams(thumbSize, thumbSize, Gravity.CENTER_VERTICAL | Gravity.START);
        thumbLp.setMarginStart(Math.round(frac * (trackWidth - thumbSize)));
        sliderBox.addView(thumb, thumbLp);

        sliderCol.addView(sliderBox, new LinearLayout.LayoutParams(trackWidth, dp(18)));
        card.addView(sliderCol);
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
