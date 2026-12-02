package com.jonstream.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.animation.AlphaAnimation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.ScaleAnimation;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Isolated native UI foundation for the Mobile full-native migration.
 *
 * This Activity is intentionally not the launcher. It does not replace the
 * existing WebView app until Firebase, channel catalog, Premium, Inbox and
 * playback parity have been implemented and verified on Preview.
 */
public final class NativeAppShellActivity extends Activity {
    private static final int NAV_HOME = 0;
    private static final int NAV_TV = 1;
    private static final int NAV_RADIO = 2;
    private static final int NAV_INBOX = 3;
    private static final int NAV_ACCOUNT = 4;

    private static final int BG = Color.rgb(7, 15, 28);
    private static final int PANEL = Color.rgb(15, 29, 48);
    private static final int PANEL_ALT = Color.rgb(20, 38, 60);
    private static final int TEXT = Color.rgb(242, 247, 255);
    private static final int MUTED = Color.rgb(151, 171, 195);
    private static final int CYAN = Color.rgb(47, 196, 255);
    private static final int RED = Color.rgb(231, 45, 58);

    private LinearLayout root;
    private LinearLayout content;
    private LinearLayout navigation;
    private int selected = NAV_HOME;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        showWelcome();
    }

    /**
     * Lightweight, native-only welcome transition. It runs only when this
     * isolated Preview shell is opened; the existing launcher is untouched.
     * The short delay is asynchronous and does not block the UI thread.
     */
    private void showWelcome() {
        FrameLayout splash = new FrameLayout(this);
        splash.setBackgroundColor(BG);

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER);
        brand.setPadding(dp(28), dp(24), dp(28), dp(24));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.jon_logo);
        logo.setAdjustViewBounds(true);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setContentDescription("Official JON MEDIA SERVICE logo");
        brand.addView(logo, new LinearLayout.LayoutParams(dp(230), dp(210)));

        TextView title = text("JON STREAM", 25, Color.WHITE, true);
        title.setGravity(Gravity.CENTER);
        title.setLetterSpacing(0.16f);
        title.setPadding(0, dp(12), 0, dp(5));
        brand.addView(title);

        TextView motto = text("FOR ADVANCED GROWTH", 10, CYAN, true);
        motto.setGravity(Gravity.CENTER);
        motto.setLetterSpacing(0.18f);
        brand.addView(motto);

        FrameLayout.LayoutParams brandParams = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
        splash.addView(brand, brandParams);
        setContentView(splash);

        AnimationSet entrance = new AnimationSet(true);
        entrance.setInterpolator(new DecelerateInterpolator());
        entrance.addAnimation(new AlphaAnimation(0f, 1f));
        entrance.addAnimation(new ScaleAnimation(
                0.94f, 1f, 0.94f, 1f,
                ScaleAnimation.RELATIVE_TO_SELF, 0.5f,
                ScaleAnimation.RELATIVE_TO_SELF, 0.5f));
        entrance.setDuration(650);
        brand.startAnimation(entrance);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (isFinishing() || isDestroyed()) return;
            buildShell();
            showScreen(selected);
        }, 2000);
    }

    private void buildShell() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(18), dp(12), dp(18), dp(8));

        root.addView(buildHeader(), new LinearLayout.LayoutParams(-1, dp(76)));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(14), 0, dp(18));
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        navigation = new LinearLayout(this);
        navigation.setOrientation(LinearLayout.HORIZONTAL);
        navigation.setGravity(Gravity.CENTER);
        navigation.setPadding(dp(4), dp(8), dp(4), dp(4));
        navigation.setBackground(round(PANEL, 20));
        root.addView(navigation, new LinearLayout.LayoutParams(-1, dp(66)));

        setContentView(root);
        buildNavigation();
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(8), dp(14), dp(8));
        header.setBackground(round(PANEL, 18));

        LinearLayout brand = new LinearLayout(this);
        brand.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("JON STREAM", 19, Color.WHITE, true);
        title.setLetterSpacing(0.12f);
        TextView subtitle = text("FOR ADVANCED GROWTH", 9, MUTED, true);
        subtitle.setLetterSpacing(0.15f);
        brand.addView(title);
        brand.addView(subtitle);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView live = text("●  LIVE", 10, CYAN, true);
        live.setPadding(dp(10), dp(7), dp(10), dp(7));
        live.setBackground(round(PANEL_ALT, 30));
        header.addView(live);
        return header;
    }

    private void buildNavigation() {
        navigation.removeAllViews();
        String[] labels = {"Home", "TV", "Radio", "Inbox", "Account"};
        for (int i = 0; i < labels.length; i++) {
            final int destination = i;
            TextView item = text(labels[i], 10, selected == i ? CYAN : MUTED, selected == i);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(2), dp(8), dp(2), dp(8));
            item.setBackground(selected == i ? round(PANEL_ALT, 14) : transparent());
            item.setOnClickListener(v -> {
                selected = destination;
                buildNavigation();
                if (destination == NAV_TV || destination == NAV_RADIO) {
                    Intent intent = new Intent(NativeAppShellActivity.this, NativeChannelCatalogActivity.class);
                    intent.putExtra(NativeChannelCatalogActivity.EXTRA_KIND,
                            destination == NAV_TV ? NativeChannelCatalogActivity.KIND_TV : NativeChannelCatalogActivity.KIND_RADIO);
                    startActivity(intent);
                    return;
                }
                showScreen(destination);
            });
            navigation.addView(item, new LinearLayout.LayoutParams(0, -1, 1f));
        }
    }

    private void showScreen(int screen) {
        content.removeAllViews();
        switch (screen) {
            case NAV_TV:
                addHeading("TV Channels", "Live television, organized for quick access.");
                addStatusCard("CHANNEL CATALOG", "Native channel data connection is the next migration step.", CYAN);
                break;
            case NAV_RADIO:
                addHeading("JON Radio", "Listen while you browse other parts of the app.");
                addStatusCard("RADIO PLAYER", "The existing Media3 radio service will be migrated into the shared native playback layer.", CYAN);
                break;
            case NAV_INBOX:
                addHeading("JON Inbox", "Private messaging for eligible JON Stream members.");
                addStatusCard("SECURE SIGN-IN REQUIRED", "Inbox access will be connected after native Firebase authentication is verified.", RED);
                break;
            case NAV_ACCOUNT:
                addHeading("Your Account", "Sign in, manage Premium and personalize your app.");
                addStatusCard("ACCOUNT & PREMIUM", "Email verification, Google sign-in and entitlement checks must pass before this screen is activated.", CYAN);
                break;
            default:
                addHeading("Welcome to JON Stream", "Entertainment, radio and community in one place.");
                addHeroCard();
                addSectionTitle("Your JON Stream");
                addStatusCard("TV", "A native channel experience with responsive controls and fast navigation.", CYAN);
                addStatusCard("RADIO", "A dedicated Media3 audio experience with background playback.", CYAN);
                addStatusCard("PREMIUM", "Verified subscription access with the existing ETB pricing and trial rules.", RED);
        }
    }

    private void addHeading(String title, String subtitle) {
        TextView heading = text(title, 25, TEXT, true);
        heading.setPadding(dp(2), dp(4), dp(2), dp(4));
        content.addView(heading);
        TextView description = text(subtitle, 13, MUTED, false);
        description.setPadding(dp(2), 0, dp(2), dp(12));
        content.addView(description);
    }

    private void addHeroCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(18), dp(20), dp(22));
        card.setBackground(gradient());

        // Reuse the official JON MEDIA SERVICE artwork bundled from the Mobile 7.4 asset.
        ImageView officialLogo = new ImageView(this);
        officialLogo.setImageResource(R.drawable.jon_logo);
        officialLogo.setAdjustViewBounds(true);
        officialLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        officialLogo.setContentDescription("Official JON MEDIA SERVICE logo");
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(210), dp(192));
        logoParams.gravity = Gravity.CENTER_HORIZONTAL;
        logoParams.bottomMargin = dp(8);
        card.addView(officialLogo, logoParams);

        TextView eyebrow = text("JON MEDIA SERVICE", 10, Color.WHITE, true);
        eyebrow.setLetterSpacing(0.16f);
        TextView title = text("Your world.\nYour stream.", 29, Color.WHITE, true);
        title.setPadding(0, dp(9), 0, dp(8));
        TextView copy = text("Watch, listen and connect with a premium native experience.", 13, Color.rgb(222, 237, 250), false);
        card.addView(eyebrow);
        card.addView(title);
        card.addView(copy);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(22);
        content.addView(card, params);
    }

    private void addSectionTitle(String title) {
        TextView label = text(title, 16, TEXT, true);
        label.setPadding(dp(2), dp(2), dp(2), dp(10));
        content.addView(label);
    }

    private void addStatusCard(String title, String description, int accent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(15), dp(16), dp(15));
        card.setBackground(round(PANEL, 16));

        TextView heading = text(title, 11, accent, true);
        heading.setLetterSpacing(0.09f);
        TextView body = text(description, 13, TEXT, false);
        body.setPadding(0, dp(7), 0, 0);
        card.addView(heading);
        card.addView(body);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(10);
        content.addView(card, params);
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        view.setIncludeFontPadding(true);
        return view;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radiusDp));
        return shape;
    }

    private GradientDrawable transparent() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.TRANSPARENT);
        shape.setCornerRadius(dp(14));
        return shape;
    }

    private GradientDrawable gradient() {
        GradientDrawable shape = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{Color.rgb(13, 55, 86), Color.rgb(15, 30, 55), Color.rgb(63, 20, 37)}
        );
        shape.setCornerRadius(dp(20));
        shape.setStroke(dp(1), Color.rgb(37, 91, 125));
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
