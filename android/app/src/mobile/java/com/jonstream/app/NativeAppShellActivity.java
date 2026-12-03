package com.jonstream.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.media3.common.Player;
import androidx.media3.session.MediaController;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Native JON Stream home experience for the isolated Mobile Preview migration.
 * The legacy mainv WebView remains the immutable visual/behavior reference.
 * No Firebase, Firestore, Production API, or remote data request is made here.
 */
public final class NativeAppShellActivity extends Activity {
    private static final int BG_DARK = Color.rgb(7, 17, 31);
    private static final int CARD_DARK = Color.rgb(17, 29, 46);
    private static final int CARD2_DARK = Color.rgb(13, 23, 39);
    private static final int BORDER_DARK = Color.rgb(38, 55, 80);
    private static final int TEXT_DARK = Color.WHITE;
    private static final int MUTED_DARK = Color.rgb(135, 151, 170);
    private static final int RED = Color.rgb(227, 27, 35);

    private static final int BG_LIGHT = Color.rgb(241, 244, 248);
    private static final int CARD_LIGHT = Color.WHITE;
    private static final int CARD2_LIGHT = Color.rgb(238, 242, 247);
    private static final int BORDER_LIGHT = Color.rgb(214, 222, 233);
    private static final int TEXT_LIGHT = Color.rgb(16, 24, 32);
    private static final int MUTED_LIGHT = Color.rgb(102, 117, 138);

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Handler timerHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockTick = new Runnable() {
        @Override public void run() {
            updateClocks();
            handler.postDelayed(this, 1000);
        }
    };

    private LinearLayout root;
    private LinearLayout page;
    private LinearLayout radioSection;
    private LinearLayout tvSection;
    private LinearLayout featuredSection;
    private LinearLayout radioMore;
    private TextView clock;
    private TextView ethiopiaTime;
    private TextView ethiopiaDate;
    private TextView utcTime;
    private TextView utcDate;
    private TextView themeButton;
    private TextView radioModeButton;
    private TextView tvModeButton;
    private TextView radioNowPlaying;
    private TextView radioStatus;
    private TextView timerDisplay;
    private Button radioPlayButton;
    private SeekBar volumeBar;
    private NativePlaybackConnection playbackConnection;
    private MediaController controller;
    private boolean lightTheme;
    private String mode = "radio";
    private Runnable sleepTimer;
    private long sleepTimerEndsAt;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences prefs = getSharedPreferences("jon_native_home", MODE_PRIVATE);
        lightTheme = prefs.getBoolean("light_theme", false);
        mode = prefs.getString("mode", "radio");
        if (!"tv".equals(mode)) mode = "radio";

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN);
        buildHome();
        playbackConnection = new NativePlaybackConnection();
        playbackConnection.connect(this, new NativePlaybackConnection.Callback() {
            @Override public void onConnected(MediaController connected) {
                controller = connected;
                controller.addListener(new Player.Listener() {
                    @Override public void onIsPlayingChanged(boolean isPlaying) { updatePlaybackUi(); }
                    @Override public void onPlaybackStateChanged(int state) { updatePlaybackUi(); }
                    @Override public void onMediaItemTransition(androidx.media3.common.MediaItem item, int reason) {
                        if (item != null && item.mediaMetadata.title != null && radioNowPlaying != null) {
                            radioNowPlaying.setText(item.mediaMetadata.title);
                        }
                        updatePlaybackUi();
                    }
                });
                updatePlaybackUi();
            }
            @Override public void onError(String message) {
                if (radioStatus != null) radioStatus.setText("⚪ Player not connected");
            }
        });
        handler.post(clockTick);
    }

    private void buildHome() {
        int bg = bg();
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(16), dp(10), dp(16), dp(12));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        buildTopbar();
        buildTimePanel();
        buildModeSwitch();
        buildBrand();
        buildFeatured();
        buildSections();
        buildSocialAndFooter();

        setContentView(root);
        applyMode();
        updatePlaybackUi();
    }

    private void buildTopbar() {
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, dp(10));
        clock = text("🕐 --:--:--", 12, muted(), true);
        top.addView(clock, new LinearLayout.LayoutParams(0, dp(42), 1f));
        themeButton = text(lightTheme ? "☀️" : "🌙", 18, textColor(), true);
        themeButton.setGravity(Gravity.CENTER);
        themeButton.setBackground(round(card(), 13, border()));
        themeButton.setOnClickListener(v -> {
            lightTheme = !lightTheme;
            getSharedPreferences("jon_native_home", MODE_PRIVATE).edit().putBoolean("light_theme", lightTheme).apply();
            buildHome();
        });
        top.addView(themeButton, new LinearLayout.LayoutParams(dp(45), dp(42)));
        page.addView(top);
    }

    private void buildTimePanel() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, dp(18));
        LinearLayout et = timeCard("🇪🇹 ETHIOPIA • AFRICA/ADDIS_ABABA");
        LinearLayout utc = timeCard("🌍 INTERNATIONAL • UTC");
        row.addView(et, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams utcParams = new LinearLayout.LayoutParams(0, -2, 1f);
        utcParams.leftMargin = dp(10);
        row.addView(utc, utcParams);
        page.addView(row);
    }

    private LinearLayout timeCard(String label) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        card.setPadding(dp(8), dp(12), dp(8), dp(12));
        card.setBackground(round(card(), 17, border()));
        TextView l = text(label, 9, muted(), true);
        l.setGravity(Gravity.CENTER);
        card.addView(l);
        TextView time = text("--:--:--", 18, textColor(), true);
        time.setGravity(Gravity.CENTER);
        time.setPadding(0, dp(5), 0, 0);
        card.addView(time);
        TextView date = text("--", 10, muted(), false);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, dp(3), 0, 0);
        card.addView(date);
        if (label.startsWith("🇪🇹")) { ethiopiaTime = time; ethiopiaDate = date; }
        else { utcTime = time; utcDate = date; }
        return card;
    }

    private void buildModeSwitch() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, dp(18));
        radioModeButton = modeButton("📻 RADIO", true);
        tvModeButton = modeButton("📺 TV", false);
        row.addView(radioModeButton, new LinearLayout.LayoutParams(0, dp(54), 1f));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(54), 1f);
        p.leftMargin = dp(10);
        row.addView(tvModeButton, p);
        radioModeButton.setOnClickListener(v -> setMode("radio"));
        tvModeButton.setOnClickListener(v -> setMode("tv"));
        page.addView(row);
    }

    private TextView modeButton(String label, boolean radio) {
        TextView button = text(label, 16, textColor(), true);
        button.setGravity(Gravity.CENTER);
        button.setBackground(round("radio".equals(mode) == radio ? RED : card(), 13,
                "radio".equals(mode) == radio ? RED : border()));
        return button;
    }

    private void buildBrand() {
        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER);
        brand.setPadding(0, dp(8), 0, dp(20));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.jon_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription("JON FM ETHIOPIA");
        brand.addView(logo, new LinearLayout.LayoutParams(dp(135), dp(135)));
        TextView title = text("JON FM ETHIOPIA", 27, textColor(), true);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(12), 0, dp(5));
        brand.addView(title);
        TextView sub = text("🇪🇹 Ethiopian Digital Radio & TV", 13, muted(), false);
        sub.setGravity(Gravity.CENTER);
        brand.addView(sub);
        page.addView(brand);
    }

    private void buildFeatured() {
        featuredSection = new LinearLayout(this);
        LinearLayout featured = featuredSection;
        featured.setOrientation(LinearLayout.VERTICAL);
        featured.setPadding(dp(20), dp(18), dp(20), dp(18));
        featured.setBackground(gradient(new int[]{RED, Color.rgb(125, 12, 18)}, 22));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.jon_logo);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        top.addView(logo, new LinearLayout.LayoutParams(dp(65), dp(65)));
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(14), 0, 0, 0);
        copy.addView(text("⭐ FEATURED", 12, Color.WHITE, true));
        copy.addView(text("JON FM ETHIOPIA", 21, Color.WHITE, true));
        top.addView(copy);
        featured.addView(top);
        TextView description = text("🔴 Live Ethiopian Digital Radio", 13, Color.WHITE, false);
        description.setPadding(0, dp(12), 0, dp(12));
        featured.addView(description);
        Button listen = button("▶ LISTEN LIVE", Color.WHITE, Color.rgb(17, 17, 17));
        listen.setOnClickListener(v -> openCatalog(NativeChannelCatalogActivity.KIND_RADIO));
        featured.addView(listen, new LinearLayout.LayoutParams(-1, dp(46)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(18);
        page.addView(featured, params);
    }

    private void buildSections() {
        radioSection = new LinearLayout(this);
        radioSection.setOrientation(LinearLayout.VERTICAL);
        tvSection = new LinearLayout(this);
        tvSection.setOrientation(LinearLayout.VERTICAL);

        addHero(radioSection, "📻 RADIO");
        addSectionHeading(radioSection, "📻 RADIO");
        buildRadioPlayer(radioSection);
        addSearchCard(radioSection, "🔎 Search radio station...", () -> openCatalog(NativeChannelCatalogActivity.KIND_RADIO));
        addActionCard(radioSection, "⭐ Favorite Radio", "Open saved radio stations", () -> openCatalog(NativeChannelCatalogActivity.KIND_RADIO, null, true));
        addActionCard(radioSection, "Browse Radio Stations", "Search and play the station catalogue", () -> openCatalog(NativeChannelCatalogActivity.KIND_RADIO));
        addSleepTimer(radioSection);

        addHero(tvSection, "📺 TV");
        addSectionHeading(tvSection, "📺 TV");
        addSearchCard(tvSection, "🔎 Search TV channel...", () -> openCatalog(NativeChannelCatalogActivity.KIND_TV));
        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        Button allFilter = button("🌍 ALL", RED, Color.WHITE);
        allFilter.setOnClickListener(v -> openCatalog(NativeChannelCatalogActivity.KIND_TV));
        filters.addView(allFilter, new LinearLayout.LayoutParams(0, dp(42), 1f));
        LinearLayout.LayoutParams eth = new LinearLayout.LayoutParams(0, dp(42), 1f);
        eth.leftMargin = dp(8);
        Button ethiopiaFilter = button("🇪🇹 ETHIOPIA", card(), textColor());
        ethiopiaFilter.setOnClickListener(v -> openCatalog(NativeChannelCatalogActivity.KIND_TV, "Ethiopia", false));
        filters.addView(ethiopiaFilter, eth);
        LinearLayout.LayoutParams filterParams = new LinearLayout.LayoutParams(-1, -2);
        filterParams.bottomMargin = dp(10);
        tvSection.addView(filters, filterParams);
        addActionCard(tvSection, "❤️ Favorites", "Open saved TV channels", () -> openCatalog(NativeChannelCatalogActivity.KIND_TV, null, true));
        addActionCard(tvSection, "🌍 All Countries", "Choose a country in the TV catalogue", () -> openCatalog(NativeChannelCatalogActivity.KIND_TV));
        addActionCard(tvSection, "TV Channel Catalogue", "Browse, filter and play channels", () -> openCatalog(NativeChannelCatalogActivity.KIND_TV));

        page.addView(radioSection);
        page.addView(tvSection);
    }

    private void addHero(LinearLayout parent, String badge) {
        LinearLayout hero = new LinearLayout(this);
        hero.setGravity(Gravity.BOTTOM | Gravity.LEFT);
        hero.setPadding(dp(16), dp(16), dp(16), dp(14));
        hero.setMinimumHeight(dp(175));
        hero.setBackground(gradient(new int[]{Color.rgb(20, 28, 42), Color.rgb(8, 12, 20)}, 20));
        TextView pill = text(badge, 12, Color.WHITE, true);
        pill.setGravity(Gravity.CENTER);
        pill.setPadding(dp(12), dp(8), dp(12), dp(8));
        pill.setBackground(round(Color.argb(150, 0, 0, 0), 40, Color.argb(70, 255, 255, 255)));
        hero.addView(pill, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(175));
        params.bottomMargin = dp(16);
        parent.addView(hero, params);
    }

    private void addSectionHeading(LinearLayout parent, String title) {
        TextView heading = text(title, 19, textColor(), true);
        heading.setPadding(0, 0, 0, dp(12));
        parent.addView(heading);
    }

    private void buildRadioPlayer(LinearLayout parent) {
        LinearLayout player = new LinearLayout(this);
        player.setOrientation(LinearLayout.VERTICAL);
        player.setPadding(dp(16), dp(15), dp(16), dp(15));
        player.setBackground(round(card(), 17, border()));
        TextView live = text("🔴 LIVE RADIO", 12, RED, true);
        player.addView(live);
        radioNowPlaying = text("Select a radio station", 16, textColor(), true);
        radioNowPlaying.setPadding(0, dp(8), 0, dp(12));
        player.addView(radioNowPlaying);
        radioStatus = text("⚪ Ready", 12, muted(), false);
        player.addView(radioStatus);
        LinearLayout controls = new LinearLayout(this);
        controls.setPadding(0, dp(12), 0, dp(8));
        radioPlayButton = button("▶ PLAY", RED, Color.WHITE);
        radioPlayButton.setOnClickListener(v -> {
            if (controller != null && controller.getMediaItemCount() > 0) controller.play();
            else openCatalog(NativeChannelCatalogActivity.KIND_RADIO);
        });
        controls.addView(radioPlayButton, new LinearLayout.LayoutParams(0, dp(44), 1f));
        Button pause = button("⏸ PAUSE", card2(), textColor());
        pause.setOnClickListener(v -> { if (controller != null) controller.pause(); updatePlaybackUi(); });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(44), 1f); p.leftMargin = dp(7);
        controls.addView(pause, p);
        Button stop = button("⏹ STOP", card2(), textColor());
        stop.setOnClickListener(v -> { if (controller != null) { controller.stop(); controller.clearMediaItems(); } updatePlaybackUi(); });
        LinearLayout.LayoutParams s = new LinearLayout.LayoutParams(0, dp(44), 1f); s.leftMargin = dp(7);
        controls.addView(stop, s);
        player.addView(controls);

        LinearLayout volume = new LinearLayout(this);
        volume.setGravity(Gravity.CENTER_VERTICAL);
        volume.addView(text("🔊", 16, textColor(), true));
        volumeBar = new SeekBar(this);
        volumeBar.setMax(100);
        volumeBar.setProgress(100);
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser && controller != null) controller.setVolume(progress / 100f);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });
        volume.addView(volumeBar, new LinearLayout.LayoutParams(0, dp(36), 1f));
        player.addView(volume);

        Button more = button("⋯ MORE", card2(), textColor());
        more.setOnClickListener(v -> radioMore.setVisibility(radioMore.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE));
        LinearLayout.LayoutParams moreParams = new LinearLayout.LayoutParams(-1, dp(42));
        moreParams.topMargin = dp(8);
        player.addView(more, moreParams);
        radioMore = new LinearLayout(this);
        radioMore.setOrientation(LinearLayout.VERTICAL);
        radioMore.setVisibility(View.GONE);
        radioMore.setPadding(0, dp(8), 0, 0);
        addActionCard(radioMore, "⚙️ Radio More Controls", "Balanced / Low-Latency / Low-Data and diagnostics", () -> Toast.makeText(this, "Advanced radio diagnostics are not yet wired to the native session.", Toast.LENGTH_SHORT).show());
        player.addView(radioMore);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        parent.addView(player, params);
    }

    private void addSleepTimer(LinearLayout parent) {
        LinearLayout timer = new LinearLayout(this);
        timer.setOrientation(LinearLayout.VERTICAL);
        timer.setPadding(dp(15), dp(14), dp(15), dp(14));
        timer.setBackground(round(card(), 17, border()));
        timer.addView(text("⏱️ Sleep Timer", 15, textColor(), true));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(10), 0, dp(8));
        int[] mins = {15, 30, 45, 60, 90, 120};
        for (int i = 0; i < mins.length; i++) {
            final int value = mins[i];
            Button b = button(value + "m", card2(), textColor());
            b.setTextSize(10);
            b.setOnClickListener(v -> startSleepTimer(value));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(38), 1f);
            if (i > 0) p.leftMargin = dp(4);
            row.addView(b, p);
        }
        timer.addView(row);
        Button cancel = button("CANCEL", RED, Color.WHITE);
        cancel.setOnClickListener(v -> cancelSleepTimer());
        timer.addView(cancel, new LinearLayout.LayoutParams(-1, dp(38)));
        timerDisplay = text("Timer OFF", 12, muted(), false);
        timerDisplay.setGravity(Gravity.CENTER);
        timerDisplay.setPadding(0, dp(8), 0, 0);
        timer.addView(timerDisplay);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(18);
        parent.addView(timer, params);
    }

    private void addSearchCard(LinearLayout parent, String hint, Runnable action) {
        EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(14);
        search.setTextColor(textColor());
        search.setHintTextColor(muted());
        search.setHint(hint);
        search.setPadding(dp(14), dp(8), dp(14), dp(8));
        search.setBackground(round(card(), 13, border()));
        search.setFocusable(false);
        search.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(48));
        p.bottomMargin = dp(10);
        parent.addView(search, p);
    }

    private void addActionCard(LinearLayout parent, String title, String subtitle, Runnable action) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(round(card(), 15, border()));
        TextView t = text(title, 13, textColor(), true);
        TextView s = text(subtitle, 11, muted(), false);
        s.setPadding(0, dp(4), 0, 0);
        card.addView(t); card.addView(s);
        card.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(8);
        parent.addView(card, p);
    }

    private void buildSocialAndFooter() {
        LinearLayout social = new LinearLayout(this);
        social.setOrientation(LinearLayout.VERTICAL);
        social.setPadding(dp(15), dp(14), dp(15), dp(14));
        social.setBackground(round(card(), 17, border()));
        social.addView(text("📱 JON SOCIAL MEDIA", 14, textColor(), true));
        LinearLayout grid = new LinearLayout(this);
        grid.setPadding(0, dp(10), 0, 0);
        String[] labels = {"📸 Instagram", "📘 Facebook", "💼 LinkedIn", "✈️ Telegram"};
        String[] urls = {
                "https://www.instagram.com/jon_social_media_management?igsh=aHB0bmRpNGJlNGx1",
                "https://www.facebook.com/share/1BprEbcqjP/",
                "https://www.linkedin.com/in/jon-social-media-service-0865073b8?utm_source=share_via&utm_content=profile&utm_medium=member_android",
                "https://t.me/jon_social_media_management"
        };
        for (int i = 0; i < labels.length; i++) {
            final String url = urls[i];
            Button b = button(labels[i], card2(), textColor());
            b.setTextSize(9);
            b.setOnClickListener(v -> openExternal(url));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1f);
            if (i > 0) p.leftMargin = dp(5);
            grid.addView(b, p);
        }
        social.addView(grid);
        LinearLayout.LayoutParams socialParams = new LinearLayout.LayoutParams(-1, -2);
        socialParams.topMargin = dp(6);
        socialParams.bottomMargin = dp(14);
        page.addView(social, socialParams);

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setGravity(Gravity.CENTER);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.jon_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        footer.addView(logo, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView caption = text("🇪🇹 Ethiopian Radio & TV\nJON FM ETHIOPIA", 12, muted(), true);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(0, dp(6), 0, dp(12));
        footer.addView(caption);
        page.addView(footer);
    }

    private void setMode(String next) {
        mode = "tv".equals(next) ? "tv" : "radio";
        getSharedPreferences("jon_native_home", MODE_PRIVATE).edit().putString("mode", mode).apply();
        applyMode();
    }

    private void applyMode() {
        if (radioSection == null || tvSection == null) return;
        radioSection.setVisibility("radio".equals(mode) ? View.VISIBLE : View.GONE);
        if (featuredSection != null) featuredSection.setVisibility("radio".equals(mode) ? View.VISIBLE : View.GONE);
        tvSection.setVisibility("tv".equals(mode) ? View.VISIBLE : View.GONE);
        radioModeButton.setBackground(round("radio".equals(mode) ? RED : card(), 13, "radio".equals(mode) ? RED : border()));
        tvModeButton.setBackground(round("tv".equals(mode) ? RED : card(), 13, "tv".equals(mode) ? RED : border()));
        radioModeButton.setTextColor("radio".equals(mode) ? Color.WHITE : textColor());
        tvModeButton.setTextColor("tv".equals(mode) ? Color.WHITE : textColor());
    }

    private void updateClocks() {
        Date now = new Date();
        SimpleDateFormat time = new SimpleDateFormat("hh:mm:ss a", Locale.US);
        SimpleDateFormat date = new SimpleDateFormat("EEE, dd MMM yyyy", Locale.US);
        time.setTimeZone(TimeZone.getTimeZone("Africa/Addis_Ababa"));
        date.setTimeZone(TimeZone.getTimeZone("Africa/Addis_Ababa"));
        if (ethiopiaTime != null) ethiopiaTime.setText(time.format(now));
        if (ethiopiaDate != null) ethiopiaDate.setText(date.format(now));
        time.setTimeZone(TimeZone.getTimeZone("UTC"));
        date.setTimeZone(TimeZone.getTimeZone("UTC"));
        if (utcTime != null) utcTime.setText(time.format(now));
        if (utcDate != null) utcDate.setText(date.format(now));
        if (clock != null) {
            SimpleDateFormat localClock = new SimpleDateFormat("hh:mm:ss a", Locale.US);
            localClock.setTimeZone(TimeZone.getTimeZone("Africa/Addis_Ababa"));
            clock.setText("🕐 " + localClock.format(now));
        }
        if (sleepTimerEndsAt > 0 && timerDisplay != null) {
            long left = Math.max(0, sleepTimerEndsAt - System.currentTimeMillis());
            timerDisplay.setText(left == 0 ? "Timer OFF" : "Timer: " + (left / 60000) + "m " + ((left / 1000) % 60) + "s");
        }
    }

    private void startSleepTimer(int minutes) {
        cancelSleepTimer();
        sleepTimerEndsAt = System.currentTimeMillis() + minutes * 60_000L;
        sleepTimer = () -> {
            if (controller != null) { controller.pause(); controller.stop(); controller.clearMediaItems(); }
            sleepTimerEndsAt = 0;
            if (timerDisplay != null) timerDisplay.setText("Timer OFF");
            updatePlaybackUi();
        };
        timerHandler.postDelayed(sleepTimer, minutes * 60_000L);
        updateClocks();
    }

    private void cancelSleepTimer() {
        if (sleepTimer != null) timerHandler.removeCallbacks(sleepTimer);
        sleepTimer = null;
        sleepTimerEndsAt = 0;
        if (timerDisplay != null) timerDisplay.setText("Timer OFF");
    }

    private void updatePlaybackUi() {
        if (controller == null) return;
        boolean playing = controller.isPlaying();
        if (radioPlayButton != null) radioPlayButton.setText(playing ? "⏸ PLAYING" : "▶ PLAY");
        if (radioStatus != null) {
            int state = controller.getPlaybackState();
            if (playing) radioStatus.setText("🔴 Playing");
            else if (state == Player.STATE_BUFFERING) radioStatus.setText("🟡 Buffering");
            else if (state == Player.STATE_READY) radioStatus.setText("⚪ Paused");
            else radioStatus.setText("⚪ Ready");
        }
        if (controller.getCurrentMediaItem() != null && radioNowPlaying != null
                && controller.getCurrentMediaItem().mediaMetadata.title != null) {
            radioNowPlaying.setText(controller.getCurrentMediaItem().mediaMetadata.title);
        }
    }

    private void openCatalog(String kind) {
        openCatalog(kind, null, false);
    }

    private void openCatalog(String kind, String country, boolean favoritesOnly) {
        Intent intent = new Intent(this, NativeChannelCatalogActivity.class);
        intent.putExtra(NativeChannelCatalogActivity.EXTRA_KIND, kind);
        if (country != null) intent.putExtra(NativeChannelCatalogActivity.EXTRA_COUNTRY, country);
        intent.putExtra(NativeChannelCatalogActivity.EXTRA_FAVORITES_ONLY, favoritesOnly);
        startActivity(intent);
    }

    private void openExternal(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception ignored) { Toast.makeText(this, "Could not open this link.", Toast.LENGTH_SHORT).show(); }
    }

    private Button button(String label, int background, int foreground) {
        Button b = new Button(this);
        b.setText(label); b.setTextSize(12); b.setAllCaps(false);
        b.setTextColor(foreground); b.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        b.setBackground(round(background, 13, background == RED ? RED : border()));
        b.setPadding(dp(7), 0, dp(7), 0);
        return b;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(value); v.setTextSize(size); v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return v;
    }

    private GradientDrawable round(int color, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color); d.setCornerRadius(dp(radius));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private GradientDrawable gradient(int[] colors, int radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, colors);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private int bg() { return lightTheme ? BG_LIGHT : BG_DARK; }
    private int card() { return lightTheme ? CARD_LIGHT : CARD_DARK; }
    private int card2() { return lightTheme ? CARD2_LIGHT : CARD2_DARK; }
    private int border() { return lightTheme ? BORDER_LIGHT : BORDER_DARK; }
    private int textColor() { return lightTheme ? TEXT_LIGHT : TEXT_DARK; }
    private int muted() { return lightTheme ? MUTED_LIGHT : MUTED_DARK; }
    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        timerHandler.removeCallbacksAndMessages(null);
        if (playbackConnection != null) playbackConnection.release();
        super.onDestroy();
    }
}
