package com.jonstream.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Native-only local TV/Radio catalogue. Does not call Firebase or the network. */
public final class NativeChannelCatalogActivity extends Activity {
    public static final String EXTRA_KIND = "com.jonstream.app.catalog.KIND";
    public static final String KIND_TV = "tv";
    public static final String KIND_RADIO = "radio";\n    public static final String EXTRA_COUNTRY = "com.jonstream.app.catalog.COUNTRY";\n    public static final String EXTRA_FAVORITES_ONLY = "com.jonstream.app.catalog.FAVORITES_ONLY";

    private static final int BG = Color.rgb(7, 17, 31);
    private static final int PANEL = Color.rgb(17, 29, 46);
    private static final int TEXT = Color.WHITE;
    private static final int MUTED = Color.rgb(135, 151, 170);
    private static final int CYAN = Color.rgb(47, 196, 255);
    private static final int RED = Color.rgb(227, 27, 35);
    private static final int BORDER = Color.rgb(38, 55, 80);

    private String kind = KIND_TV;
    private JSONArray sourceRows;
    private final List<JSONObject> rows = new ArrayList<>();
    private LinearLayout list;
    private EditText search;
    private Spinner countryFilter;
    private Button favoritesButton;
    private boolean favoritesOnly;
    private Set<String> favorites = new LinkedHashSet<>();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        kind = KIND_RADIO.equals(getIntent().getStringExtra(EXTRA_KIND)) ? KIND_RADIO : KIND_TV;
        SharedPreferences prefs = getSharedPreferences("jon_native_catalog_favorites", MODE_PRIVATE);
        favorites = new LinkedHashSet<>(prefs.getStringSet(kind, Collections.emptySet()));\n        favoritesOnly = getIntent().getBooleanExtra(EXTRA_FAVORITES_ONLY, false);

        try {
            JSONObject bundled = NativeCatalogRepository.loadBundledCatalog(this);
            sourceRows = bundled.optJSONArray(kind);
            if (sourceRows != null) {
                for (int i = 0; i < sourceRows.length(); i++) {
                    JSONObject item = sourceRows.optJSONObject(i);
                    if (item != null) rows.add(item);
                }
            }
        } catch (Exception ignored) {
            sourceRows = new JSONArray();
        }

        buildScreen();
        renderRows();
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(12), dp(16), dp(10));
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(8), dp(12), dp(8));
        header.setBackground(round(PANEL, 16));

        TextView back = text("‹", 30, CYAN, true);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(40), dp(46)));

        LinearLayout heading = new LinearLayout(this);
        heading.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(KIND_TV.equals(kind) ? "TV Channels" : "JON Radio", 18, TEXT, true);
        TextView subtitle = text(KIND_TV.equals(kind) ? "Browse the built-in live TV list" : "Browse live radio stations", 10, MUTED, false);
        heading.addView(title);
        heading.addView(subtitle);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1f));
        root.addView(header);

        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextColor(TEXT);
        search.setHintTextColor(MUTED);
        search.setHint(KIND_TV.equals(kind) ? "Search channels…" : "Search radio stations…");
        search.setTextSize(14);
        search.setPadding(dp(14), dp(9), dp(14), dp(9));
        search.setBackground(round(PANEL, 14));
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(-1, dp(48));
        searchParams.topMargin = dp(12);
        root.addView(search, searchParams);

        LinearLayout filters = new LinearLayout(this);
        filters.setGravity(Gravity.CENTER_VERTICAL);
        filters.setPadding(0, dp(9), 0, dp(9));
        if (KIND_TV.equals(kind)) {
            countryFilter = new Spinner(this);
            List<String> countries = buildCountries();
            countryFilter.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, countries));
            String requestedCountry = getIntent().getStringExtra(EXTRA_COUNTRY);
            if (requestedCountry != null) {
                for (int i = 0; i < countries.size(); i++) {
                    if (countries.get(i).equalsIgnoreCase(requestedCountry)) {
                        countryFilter.setSelection(i);
                        break;
                    }
                }
            }
            filters.addView(countryFilter, new LinearLayout.LayoutParams(0, dp(42), 1f));
            countryFilter.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) { renderRows(); }
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
            });
        }
        favoritesButton = new Button(this);
        favoritesButton.setText(favoritesOnly ? "★ Favorites ON" : "☆ Favorites");
        favoritesButton.setTextSize(10);
        favoritesButton.setAllCaps(false);
        favoritesButton.setTextColor(TEXT);
        favoritesButton.setBackground(round(PANEL, 12));
        favoritesButton.setOnClickListener(v -> {
            favoritesOnly = !favoritesOnly;
            favoritesButton.setText(favoritesOnly ? "★ Favorites ON" : "☆ Favorites");
            renderRows();
        });
        LinearLayout.LayoutParams favoriteParams = new LinearLayout.LayoutParams(KIND_TV.equals(kind) ? dp(118) : -1, dp(42));
        favoriteParams.leftMargin = KIND_TV.equals(kind) ? dp(8) : 0;
        filters.addView(favoritesButton, favoriteParams);
        root.addView(filters);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(false);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        TextView footer = text("Built-in catalogue • Online admin sync is not enabled in this Preview", 9, MUTED, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(8), 0, dp(2));
        root.addView(footer);
        setContentView(root);

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderRows(); }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private List<String> buildCountries() {
        TreeSet<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (JSONObject item : rows) {
            String country = item.optString("country", "");
            for (String part : country.split("[;,|/]")) {
                String value = part.trim();
                if (!value.isEmpty()) values.add(value);
            }
        }
        List<String> result = new ArrayList<>();
        result.add("All countries");
        result.addAll(values);
        return result;
    }

    private List<JSONObject> getVisibleRows() {
        List<JSONObject> visible = new ArrayList<>();
        String query = search == null ? "" : search.getText().toString().trim().toLowerCase();
        String country = countryFilter == null || countryFilter.getSelectedItem() == null
                ? "All countries" : String.valueOf(countryFilter.getSelectedItem());

        for (JSONObject item : rows) {
            String name = item.optString("name", "").trim();
            String url = item.optString("url", "").trim();
            if (name.isEmpty() || url.isEmpty()) continue;
            String key = favoriteKey(item);
            if (favoritesOnly && !favorites.contains(key)) continue;
            String meta = KIND_TV.equals(kind)
                    ? item.optString("country", "") + " • " + item.optString("group", "TV Channel")
                    : "Live Radio";
            if (!query.isEmpty() && !(name + " " + meta).toLowerCase().contains(query)) continue;
            if (KIND_TV.equals(kind) && !"All countries".equals(country)
                    && !item.optString("country", "").toLowerCase().contains(country.toLowerCase())) continue;
            visible.add(item);
        }
        return visible;
    }

    private void renderRows() {
        if (list == null) return;
        list.removeAllViews();
        List<JSONObject> visible = getVisibleRows();
        for (JSONObject item : visible) {
            String meta = KIND_TV.equals(kind)
                    ? item.optString("country", "") + " • " + item.optString("group", "TV Channel")
                    : "Live Radio";
            list.addView(buildRow(item, favoriteKey(item), meta));
        }

        if (visible.isEmpty()) {
            TextView empty = text(favoritesOnly ? "No saved favorites yet." : "No matching items found.", 13, MUTED, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(36), dp(16), dp(36));
            list.addView(empty);
        }
    }

    private View buildRow(JSONObject item, String key, String meta) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(12), dp(10), dp(10), dp(10));
        card.setBackground(round(PANEL, 15));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(item.optString("name", "Channel"), 14, TEXT, true);
        TextView details = text(meta, 10, MUTED, false);
        info.addView(name);
        info.addView(details);
        card.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

        Button favorite = new Button(this);
        favorite.setText(favorites.contains(key) ? "★" : "☆");
        favorite.setTextColor(favorites.contains(key) ? CYAN : MUTED);
        favorite.setTextSize(16);
        favorite.setPadding(0, 0, 0, 0);
        favorite.setMinWidth(0);
        favorite.setMinimumWidth(dp(38));
        favorite.setBackground(transparent());
        favorite.setOnClickListener(v -> {
            if (favorites.contains(key)) favorites.remove(key); else favorites.add(key);
            getSharedPreferences("jon_native_catalog_favorites", MODE_PRIVATE)
                    .edit().putStringSet(kind, new LinkedHashSet<>(favorites)).apply();
            renderRows();
        });
        card.addView(favorite, new LinearLayout.LayoutParams(dp(40), dp(42)));

        Button play = new Button(this);
        play.setText("PLAY");
        play.setTextSize(10);
        play.setTextColor(Color.WHITE);
        play.setBackground(round(RED, 10));
        play.setOnClickListener(v -> openPlayer(item));
        card.addView(play, new LinearLayout.LayoutParams(dp(64), dp(42)));

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(8);
        card.setLayoutParams(params);
        return card;
    }

    private void openPlayer(JSONObject item) {
        // Fail closed until native Firebase auth + Premium entitlement checks are wired.
        if ("premium".equalsIgnoreCase(item.optString("accessTier", "free"))) {
            android.widget.Toast.makeText(this,
                    "Premium sign-in and entitlement checks are not connected in this Preview.",
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        try {
            JSONArray queue = new JSONArray();
            int selectedIndex = -1;
            String selectedKey = favoriteKey(item);
            boolean[] cleartextSkipped = new boolean[]{false};

            // One logical channel/station is one queue item. Backup URLs stay
            // attached to that item and are never exposed as Previous/Next entries.
            for (JSONObject row : getVisibleRows()) {
                if (row == null || "premium".equalsIgnoreCase(row.optString("accessTier", "free"))) continue;
                String name = row.optString("name", "").trim();
                if (name.isEmpty()) continue;

                JSONArray sources = new JSONArray();
                addSource(sources, row.optString("url", ""), cleartextSkipped);
                if (KIND_TV.equals(kind)) {
                    JSONArray backups = row.optJSONArray("backupUrls");
                    if (backups == null) backups = row.optJSONArray("backupStreams");
                    if (backups != null) {
                        addSources(sources, backups, cleartextSkipped);
                    } else {
                        addSource(sources, row.optString("backupUrl", ""), cleartextSkipped);
                    }
                }

                if (sources.length() == 0) continue;
                JSONObject queueItem = new JSONObject();
                queueItem.put("name", name);
                queueItem.put("logo", row.optString("logo", ""));
                queueItem.put("url", sources.getJSONObject(0).optString("url", ""));
                JSONArray backups = new JSONArray();
                for (int i = 1; i < sources.length(); i++) {
                    backups.put(sources.getJSONObject(i).optString("url", ""));
                }
                queueItem.put("backups", backups);

                if (favoriteKey(row).equals(selectedKey)) selectedIndex = queue.length();
                queue.put(queueItem);
            }

            if (selectedIndex < 0) {
                android.widget.Toast.makeText(this,
                        cleartextSkipped[0]
                                ? "This channel has no HTTPS source available in Native Preview."
                                : "No valid stream source is available.",
                        android.widget.Toast.LENGTH_LONG).show();
                return;
            }

            if (cleartextSkipped[0]) {
                android.widget.Toast.makeText(this,
                        "Some HTTP sources are unavailable under Android's network security policy.",
                        android.widget.Toast.LENGTH_LONG).show();
            }

            Intent intent = new Intent(this, NativeMediaPlayerActivity.class);
            intent.putExtra(NativeMediaPlayerActivity.EXTRA_KIND, kind);
            intent.putExtra(NativeMediaPlayerActivity.EXTRA_QUEUE, queue.toString());
            intent.putExtra(NativeMediaPlayerActivity.EXTRA_QUEUE_INDEX, selectedIndex);
            startActivity(intent);
        } catch (Exception ignored) {
            android.widget.Toast.makeText(this, "Could not prepare the channel queue.", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    private void addSources(JSONArray target, JSONArray values, boolean[] cleartextSkipped) {
        if (values == null) return;
        for (int i = 0; i < values.length(); i++) {
            addSource(target, values.optString(i, ""), cleartextSkipped);
        }
    }

    private void addSource(JSONArray target, String raw, boolean[] cleartextSkipped) {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty()) return;
        if (url.regionMatches(true, 0, "http://", 0, 7)) {
            cleartextSkipped[0] = true;
            return;
        }
        // Do not weaken the app-wide Android cleartext policy.
        if (!url.regionMatches(true, 0, "https://", 0, 8)) return;
        try {
            for (int i = 0; i < target.length(); i++) {
                if (url.equals(target.getJSONObject(i).optString("url", ""))) return;
            }
            JSONObject source = new JSONObject();
            source.put("url", url);
            target.put(source);
        } catch (Exception ignored) {
        }
    }

    private String favoriteKey(JSONObject item) {
        String id = item.optString("id", "").trim();
        return id.isEmpty() ? item.optString("name", "") + "|" + item.optString("url", "") : "id:" + id;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        shape.setStroke(dp(1), BORDER);
        return shape;
    }

    private GradientDrawable transparent() {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(Color.TRANSPARENT);
        shape.setCornerRadius(dp(10));
        return shape;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
