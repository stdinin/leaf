package studio.leaf.reader;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.*;
import org.json.*;

/** Full-screen Mandu-style list picker ("选择列表") with live counts, card/list toggle, and category/tag management. */
final class ListPicker {
    static final String PREF_LIST_VIEW = "pickerListView";
    static final String PREF_MORE_OPEN = "pickerMoreOpen";
    static final String PREF_CAT_OPEN = "pickerCatOpen";
    static final String PREF_TAG_OPEN = "pickerTagOpen";
    static final String PREF_CUSTOM_CATS = "pickerCustomCats";
    static final String PREF_CUSTOM_TAGS = "pickerCustomTags";
    static final String PREF_CAT_COLORS = "pickerCatColors";

    static final int[] PALETTE = {
        0xffe4c364, // warm mustard (课业)
        0xff6d5122, // olive brown (生活)
        0xff5d523e, // warm taupe (比赛)
        0xff64657d, // slate indigo (计划)
        0xff9b4400, // burnt sienna (效率)
        0xffa7b6b3, // sage gray (人际)
        0xff9c8644, // olive gold (保研)
        0xff5c7862, // forest sage
        0xff7c5868, // muted plum
        0xff4d6d7a  // slate teal
    };

    static final class Snapshot {
        int all, trash, unread, read, starred, unorgStar, pendingLinks, unstarred, annotated, recent, problem;
        final LinkedHashMap<String, Integer> cats = new LinkedHashMap<>();
        final LinkedHashMap<String, Integer> tags = new LinkedHashMap<>();
        final Map<String, Integer> catColors = new HashMap<>();
    }

    static List<String> splitTerms(String raw) {
        ArrayList<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String part : raw.split("[，,]")) {
            String t = part.trim();
            if (!t.isEmpty() && seen.add(t)) out.add(t);
        }
        return out;
    }

    static String joinTerms(Collection<String> terms) {
        StringBuilder sb = new StringBuilder();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String item : terms) {
            if (item == null) continue;
            String t = item.trim();
            if (t.isEmpty() || !seen.add(t)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(t);
        }
        return sb.toString();
    }

    static String renameTerm(String raw, String oldName, String newName) {
        List<String> parts = splitTerms(raw);
        if (parts.isEmpty()) return "";
        String replacement = newName == null ? "" : newName.trim();
        ArrayList<String> updated = new ArrayList<>(parts.size());
        for (String p : parts) {
            if (p.equals(oldName)) {
                if (!replacement.isEmpty()) updated.add(replacement);
            } else {
                updated.add(p);
            }
        }
        return joinTerms(updated);
    }

    static List<String> parseList(String json) {
        ArrayList<String> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONArray a = new JSONArray(json);
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (int i = 0; i < a.length(); i++) {
                String v = a.optString(i).trim();
                if (!v.isEmpty() && seen.add(v)) out.add(v);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String encodeList(Collection<String> list) {
        JSONArray a = new JSONArray();
        LinkedHashSet<String> seen = new LinkedHashSet<>();
        for (String item : list) {
            if (item == null) continue;
            String t = item.trim();
            if (!t.isEmpty() && seen.add(t)) a.put(t);
        }
        return a.toString();
    }

    static Map<String, Integer> parseColors(String json) {
        HashMap<String, Integer> out = new HashMap<>();
        if (json == null || json.isEmpty()) return out;
        try {
            JSONObject o = new JSONObject(json);
            Iterator<String> keys = o.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                int idx = o.optInt(k, -1);
                if (idx >= 0 && idx < PALETTE.length) out.put(k, idx);
            }
        } catch (Exception ignored) {}
        return out;
    }

    static String encodeColors(Map<String, Integer> colors) {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, Integer> e : colors.entrySet()) {
            try { o.put(e.getKey(), e.getValue()); } catch (JSONException ignored) {}
        }
        return o.toString();
    }

    static LinkedHashMap<String, Integer> mergeCounts(Map<String, Integer> articleCounts, List<String> custom) {
        LinkedHashMap<String, Integer> merged = new LinkedHashMap<>();
        if (custom != null) {
            for (String c : custom) {
                if (c != null && !c.trim().isEmpty()) {
                    String name = c.trim();
                    merged.put(name, articleCounts.getOrDefault(name, 0));
                }
            }
        }
        ArrayList<String> extra = new ArrayList<>();
        for (String k : articleCounts.keySet()) {
            if (!merged.containsKey(k)) extra.add(k);
        }
        extra.sort((a, b) -> {
            int cmp = Integer.compare(articleCounts.getOrDefault(b, 0), articleCounts.getOrDefault(a, 0));
            return cmp != 0 ? cmp : a.compareToIgnoreCase(b);
        });
        for (String k : extra) merged.put(k, articleCounts.getOrDefault(k, 0));
        return merged;
    }

    static boolean matchesQuery(String name, String query) {
        if (query == null || query.trim().isEmpty()) return true;
        return name != null && name.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }

    static int colorFor(String name, Map<String, Integer> overrides, int position) {
        if (overrides != null && overrides.containsKey(name)) {
            int idx = overrides.get(name);
            if (idx >= 0 && idx < PALETTE.length) return PALETTE[idx];
        }
        int idx = Math.floorMod(position, PALETTE.length);
        return PALETTE[idx];
    }

    static boolean hasActiveMarks(String raw) {
        if (raw == null || raw.isEmpty() || raw.equals("[]")) return false;
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject n = a.optJSONObject(i);
                if (n != null && !n.optBoolean("deleted")) return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    static List<String> customValues(SharedPreferences prefs, String key) {
        return parseList(prefs.getString(key, ""));
    }

    private final Main app;
    private Dialog dlg;
    private LinearLayout content;
    private EditText filterInput;
    private ImageView clearBtn, toggleBtn;
    private Snapshot snap = new Snapshot();
    private boolean listView;
    private boolean moreOpen, catOpen, tagOpen;
    private String filterText = "";
    private boolean loaded;

    private ListPicker(Main app) {
        this.app = app;
        this.listView = app.prefs.getBoolean(PREF_LIST_VIEW, false);
        this.moreOpen = app.prefs.getBoolean(PREF_MORE_OPEN, true);
        this.catOpen = app.prefs.getBoolean(PREF_CAT_OPEN, true);
        this.tagOpen = app.prefs.getBoolean(PREF_TAG_OPEN, true);
    }

    static void show(Main app) {
        new ListPicker(app).open();
    }

    private void open() {
        dlg = new Dialog(app, app.dark
            ? android.R.style.Theme_Material_NoActionBar
            : android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = app.stack(false);
        root.setBackgroundColor(app.PAPER);
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);
        root.requestFocus();

        // Top bar: down-chevron close on left, centered bold title
        FrameLayout header = new FrameLayout(app);
        header.setBackgroundColor(app.PAPER);
        ImageView close = app.icon("down", "关闭", 48, app.INK, () -> dlg.dismiss());
        app.pad(close, 13, 13);
        header.addView(close, new FrameLayout.LayoutParams(app.dp(48), app.dp(48), Gravity.START | Gravity.CENTER_VERTICAL));
        TextView title = app.label("选择列表", 17, app.INK, true);
        title.setGravity(Gravity.CENTER);
        header.addView(title, new FrameLayout.LayoutParams(Main.WRAP, Main.WRAP, Gravity.CENTER));
        root.addView(header, Main.MATCH, app.dp(50));
        root.addView(app.rule(), Main.MATCH, 1);

        // Filter & view-mode bar
        LinearLayout searchBar = app.stack(true);
        searchBar.setBackgroundColor(app.PAPER);
        searchBar.setPadding(app.dp(16), 0, app.dp(4), 0);
        ImageView filterIc = app.icon("filter", "过滤", 18, app.MUTED, null);
        searchBar.addView(filterIc);
        filterInput = new EditText(app);
        filterInput.setBackground(null);
        filterInput.setSingleLine(true);
        filterInput.setIncludeFontPadding(false);
        filterInput.setGravity(Gravity.CENTER_VERTICAL);
        filterInput.setHint("点此过滤分类 & 标签");
        filterInput.setHintTextColor(app.MUTED);
        filterInput.setTextColor(app.INK);
        filterInput.setTextSize(14);
        filterInput.setTypeface(app.prefs.getBoolean("system", false) ? Typeface.DEFAULT : app.regular);
        filterInput.setPadding(app.dp(12), 0, app.dp(8), 0);
        searchBar.addView(filterInput, new LinearLayout.LayoutParams(0, Main.MATCH, 1f));

        clearBtn = app.icon("close", "清除过滤", 36, app.MUTED, () -> filterInput.setText(""));
        app.pad(clearBtn, 9, 9);
        clearBtn.setVisibility(View.GONE);
        searchBar.addView(clearBtn);

        toggleBtn = app.icon(listView ? "grid" : "list", "切换视图", 44, app.INK, () -> {
            listView = !listView;
            app.prefs.edit().putBoolean(PREF_LIST_VIEW, listView).apply();
            updateToggleIcon();
            render();
        });
        app.pad(toggleBtn, 11, 11);
        searchBar.addView(toggleBtn);
        root.addView(searchBar, Main.MATCH, app.dp(48));
        root.addView(app.rule(), Main.MATCH, 1);

        filterInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void afterTextChanged(Editable s) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterText = s == null ? "" : s.toString().trim();
                clearBtn.setVisibility(filterText.isEmpty() ? View.GONE : View.VISIBLE);
                render();
            }
        });

        ScrollView scroll = new ScrollView(app);
        scroll.setBackgroundColor(app.PAPER);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        content = app.stack(false);
        content.setPadding(0, 0, 0, app.dp(32));
        scroll.addView(content, Main.MATCH, Main.WRAP);
        app.stretch(root, scroll);

        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left = 0, top = 0, right = 0, bottom = 0;
            if (android.os.Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                DisplayCutout cutout = insets.getDisplayCutout();
                left = cutout.getSafeInsetLeft();
                top = cutout.getSafeInsetTop();
                right = cutout.getSafeInsetRight();
                bottom = cutout.getSafeInsetBottom();
            }
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                top = Math.max(top, insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top);
                bottom = Math.max(bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
            } else {
                top = Math.max(top, insets.getSystemWindowInsetTop());
                if (insets.getSystemWindowInsetBottom() > app.dp(88)) {
                    bottom = Math.max(bottom, insets.getSystemWindowInsetBottom());
                }
            }
            view.setPadding(left, top, right, bottom);
            return insets;
        });

        dlg.setContentView(root);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(app.shape(app.PAPER, 0));
            w.setLayout(Main.MATCH, Main.MATCH);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        dlg.show();
        if (w != null) {
            app.immersive(w);
            w.setLayout(Main.MATCH, Main.MATCH);
        }
        root.requestApplyInsets();
        render();
        reloadCounts();
    }

    private void updateToggleIcon() {
        int res = app.getResources().getIdentifier(listView ? "ic_grid" : "ic_list", "drawable", app.getPackageName());
        toggleBtn.setImageResource(res);
        toggleBtn.setColorFilter(app.INK);
    }

    private void reloadCounts() {
        app.worker.execute(() -> {
            Snapshot s = new Snapshot();
            File[] all = app.items();
            File[] trashed = app.shelf.listFiles(x -> x.getName().matches("trash-[0-9]+"));
            s.trash = trashed == null ? 0 : trashed.length;
            s.pendingLinks = app.links().size();
            HashMap<String, Integer> catMap = new HashMap<>();
            HashMap<String, Integer> tagMap = new HashMap<>();
            for (File d : all) {
                try {
                    String id = d.getName();
                    s.all++;
                    boolean done = app.flag("done", id);
                    boolean star = app.flag("star", id);
                    String catRaw = app.field("cat", id);
                    String tagRaw = app.field("tag", id);
                    String marksRaw = app.field("marks", id);
                    JSONObject meta = app.metaCache.get(d).meta();
                    if (done) s.read++; else s.unread++;
                    if (star) {
                        s.starred++;
                        if (catRaw.trim().isEmpty()) s.unorgStar++;
                    } else {
                        s.unstarred++;
                    }
                    if (app.prefs.contains("seen" + id)) s.recent++;
                    if (hasActiveMarks(marksRaw)) s.annotated++;
                    if (meta.optInt("missing") > 0 || meta.optBoolean(ManduMarks.EXCERPTS) || meta.optBoolean("syncVariant")) {
                        s.problem++;
                    }
                    for (String c : splitTerms(catRaw)) catMap.put(c, catMap.getOrDefault(c, 0) + 1);
                    for (String t : splitTerms(tagRaw)) tagMap.put(t, tagMap.getOrDefault(t, 0) + 1);
                } catch (Exception ignored) {}
            }
            List<String> customCats = customValues(app.prefs, PREF_CUSTOM_CATS);
            List<String> customTags = customValues(app.prefs, PREF_CUSTOM_TAGS);
            s.cats.putAll(mergeCounts(catMap, customCats));
            s.tags.putAll(mergeCounts(tagMap, customTags));
            s.catColors.putAll(parseColors(app.prefs.getString(PREF_CAT_COLORS, "")));
            app.runOnUiThread(() -> {
                if (dlg == null || !dlg.isShowing() || app.isDestroyed()) return;
                snap = s;
                loaded = true;
                render();
            });
        });
    }

    private boolean isModeActive(int m) {
        return !app.marked && !app.hub && app.category.isEmpty() && app.tag.isEmpty() && app.mode == m;
    }

    private void render() {
        content.removeAllViews();
        boolean filtering = !filterText.isEmpty();

        if (!filtering) {
            // Hero pair: 全部 | 回收站
            if (listView) {
                LinearLayout hero = app.stack(false);
                hero.setPadding(0, app.dp(6), 0, app.dp(6));
                hero.addView(buildBuiltInRow("全部", snap.all, "inbox", isModeActive(0), () -> selectMode(0)));
                hero.addView(buildBuiltInRow("回收站", snap.trash, "trash", false, this::openTrash));
                content.addView(hero);
            } else {
                LinearLayout hero = app.stack(true);
                hero.setPadding(app.dp(20), app.dp(16), app.dp(20), app.dp(18));
                addGridCard(hero, buildBuiltInCard("全部", snap.all, "inbox", isModeActive(0), () -> selectMode(0)));
                hero.addView(new View(app), app.dp(16), 1);
                addGridCard(hero, buildBuiltInCard("回收站", snap.trash, "trash", false, this::openTrash));
                content.addView(hero, Main.MATCH, Main.WRAP);
            }
            content.addView(app.rule(), Main.MATCH, 1);

            // Section: 更多列表
            content.addView(sectionHeader("more_lists", "更多列表", moreOpen, null, () -> {
                moreOpen = !moreOpen;
                app.prefs.edit().putBoolean(PREF_MORE_OPEN, moreOpen).apply();
                render();
            }));
            if (moreOpen) {
                List<BuiltInItem> more = new ArrayList<>();
                more.add(new BuiltInItem("待读", snap.unread, "file", isModeActive(1), () -> selectMode(1)));
                more.add(new BuiltInItem("已读", snap.read, "read", isModeActive(2), () -> selectMode(2)));
                more.add(new BuiltInItem("所有收藏", snap.starred, "bookmark", isModeActive(3), () -> selectMode(3)));
                more.add(new BuiltInItem("未整理收藏", snap.unorgStar, "folder", isModeActive(6), () -> selectMode(6)));
                more.add(new BuiltInItem("待读链接", snap.pendingLinks, "clip", false, this::openPending));
                more.add(new BuiltInItem("未收藏", snap.unstarred, "book", isModeActive(7), () -> selectMode(7)));
                more.add(new BuiltInItem("包含标注", snap.annotated, "mark", isModeActive(8), () -> selectMode(8)));
                more.add(new BuiltInItem("最近阅读", snap.recent, "time", isModeActive(4), () -> selectMode(4)));
                if (snap.problem > 0 || app.mode == 5) {
                    more.add(new BuiltInItem("问题文章", snap.problem, "offline", isModeActive(5), () -> selectMode(5)));
                }
                if (listView) {
                    LinearLayout col = app.stack(false);
                    col.setPadding(0, 0, 0, app.dp(8));
                    for (BuiltInItem item : more) {
                        col.addView(buildBuiltInRow(item.title, item.count, item.icon, item.active, item.action));
                    }
                    content.addView(col);
                } else {
                    LinearLayout grid = app.stack(false);
                    grid.setPadding(app.dp(20), app.dp(4), app.dp(20), app.dp(20));
                    for (int i = 0; i < more.size(); i += 2) {
                        LinearLayout row = app.stack(true);
                        BuiltInItem left = more.get(i);
                        addGridCard(row, buildBuiltInCard(left.title, left.count, left.icon, left.active, left.action));
                        row.addView(new View(app), app.dp(16), 1);
                        if (i + 1 < more.size()) {
                            BuiltInItem right = more.get(i + 1);
                            addGridCard(row, buildBuiltInCard(right.title, right.count, right.icon, right.active, right.action));
                        } else {
                            addGridCard(row, new View(app));
                        }
                        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Main.MATCH, Main.WRAP);
                        if (i > 0) rp.topMargin = app.dp(14);
                        grid.addView(row, rp);
                    }
                    content.addView(grid);
                }
            }
            content.addView(app.rule(), Main.MATCH, 1);
        }

        // Section: 分类(N)
        List<Map.Entry<String, Integer>> visibleCats = new ArrayList<>();
        int catIdx = 0;
        Map<String, Integer> catPos = new HashMap<>();
        for (Map.Entry<String, Integer> e : snap.cats.entrySet()) {
            catPos.put(e.getKey(), catIdx++);
            if (matchesQuery(e.getKey(), filterText)) visibleCats.add(e);
        }
        String catTitle = "分类(" + visibleCats.size() + ")";
        content.addView(sectionHeader("categories", catTitle, filtering || catOpen, this::promptAddCategory, () -> {
            catOpen = !catOpen;
            app.prefs.edit().putBoolean(PREF_CAT_OPEN, catOpen).apply();
            render();
        }));
        if (filtering || catOpen) {
            if (visibleCats.isEmpty()) {
                TextView empty = app.label(filtering ? "没有匹配的分类" : (loaded ? "暂无分类，点右上角 ＋ 新建" : "加载中…"), 13, app.MUTED, false);
                empty.setPadding(app.dp(20), app.dp(4), app.dp(20), app.dp(18));
                content.addView(empty);
            } else if (listView) {
                LinearLayout col = app.stack(false);
                col.setPadding(0, 0, 0, app.dp(8));
                for (Map.Entry<String, Integer> e : visibleCats) {
                    String name = e.getKey();
                    int color = colorFor(name, snap.catColors, catPos.getOrDefault(name, 0));
                    boolean active = !app.marked && !app.hub && name.equals(app.category);
                    col.addView(buildCategoryRow(name, e.getValue(), color, active));
                }
                content.addView(col);
            } else {
                LinearLayout grid = app.stack(false);
                grid.setPadding(app.dp(20), app.dp(4), app.dp(20), app.dp(20));
                for (int i = 0; i < visibleCats.size(); i += 2) {
                    LinearLayout row = app.stack(true);
                    Map.Entry<String, Integer> left = visibleCats.get(i);
                    int lc = colorFor(left.getKey(), snap.catColors, catPos.getOrDefault(left.getKey(), 0));
                    addGridCard(row, buildCategoryCard(left.getKey(), left.getValue(), lc, !app.marked && !app.hub && left.getKey().equals(app.category)));
                    row.addView(new View(app), app.dp(16), 1);
                    if (i + 1 < visibleCats.size()) {
                        Map.Entry<String, Integer> right = visibleCats.get(i + 1);
                        int rc = colorFor(right.getKey(), snap.catColors, catPos.getOrDefault(right.getKey(), 0));
                        addGridCard(row, buildCategoryCard(right.getKey(), right.getValue(), rc, !app.marked && !app.hub && right.getKey().equals(app.category)));
                    } else {
                        addGridCard(row, new View(app));
                    }
                    LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(Main.MATCH, Main.WRAP);
                    if (i > 0) rp.topMargin = app.dp(14);
                    grid.addView(row, rp);
                }
                content.addView(grid);
            }
        }
        content.addView(app.rule(), Main.MATCH, 1);

        // Section: 标签(N)
        List<Map.Entry<String, Integer>> visibleTags = new ArrayList<>();
        for (Map.Entry<String, Integer> e : snap.tags.entrySet()) {
            if (matchesQuery(e.getKey(), filterText)) visibleTags.add(e);
        }
        String tagTitle = "标签(" + visibleTags.size() + ")";
        content.addView(sectionHeader("hash", tagTitle, filtering || tagOpen, this::promptAddTag, () -> {
            tagOpen = !tagOpen;
            app.prefs.edit().putBoolean(PREF_TAG_OPEN, tagOpen).apply();
            render();
        }));
        if (filtering || tagOpen) {
            if (visibleTags.isEmpty()) {
                TextView empty = app.label(filtering ? "没有匹配的标签" : (loaded ? "暂无标签，点右上角 ＋ 新建" : "加载中…"), 13, app.MUTED, false);
                empty.setPadding(app.dp(20), app.dp(4), app.dp(20), app.dp(18));
                content.addView(empty);
            } else {
                FlowLayout flow = new FlowLayout(app, app.dp(10), app.dp(10));
                flow.setPadding(app.dp(16), app.dp(6), app.dp(16), app.dp(18));
                for (Map.Entry<String, Integer> e : visibleTags) {
                    flow.addView(buildTagPill(e.getKey(), e.getValue(), !app.marked && !app.hub && e.getKey().equals(app.tag)));
                }
                content.addView(flow, Main.MATCH, Main.WRAP);
            }
        }
    }

    private void addGridCard(LinearLayout row, View card) {
        row.addView(card, new LinearLayout.LayoutParams(0, app.dp(82), 1f));
    }

    private View sectionHeader(String iconName, String titleText, boolean expanded, Runnable onAdd, Runnable onToggle) {
        LinearLayout row = app.stack(true);
        row.setPadding(app.dp(18), app.dp(6), app.dp(6), app.dp(6));
        row.setMinimumHeight(app.dp(54));
        row.addView(app.icon(iconName, titleText, 20, app.INK, null));
        TextView t = app.label(titleText, 16, app.INK, true);
        t.setPadding(app.dp(12), 0, app.dp(8), 0);
        app.stretch(row, t);
        if (onAdd != null) {
            ImageView add = app.icon("add", "新建", 44, app.INK, onAdd);
            app.pad(add, 12, 12);
            row.addView(add);
        }
        ImageView arrow = app.icon("down", expanded ? "收起" : "展开", 44, app.INK, onToggle);
        app.pad(arrow, 12, 12);
        arrow.setRotation(expanded ? 180f : 0f);
        row.addView(arrow);
        row.setOnClickListener(v -> onToggle.run());
        return row;
    }

    private View buildBuiltInCard(String title, int count, String iconName, boolean active, Runnable click) {
        int bgColor = active ? (app.dark ? 0xffe0e0e0 : 0xff2b2b2b) : (app.dark ? 0xff242424 : 0xffececec);
        int textColor = active ? (app.dark ? 0xff141414 : 0xffffffff) : app.INK;
        int wmColor = active ? (app.dark ? 0xff989898 : 0xff7c7c7c) : (app.dark ? 0xff404040 : 0xffc4c4c4);

        FrameLayout card = new FrameLayout(app);
        card.setBackground(app.shape(bgColor, 16));
        card.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        card.setClipToOutline(true);
        card.setForeground(new RippleDrawable(
            ColorStateList.valueOf(active ? 0x26ffffff : 0x18000000), null, app.shape(Color.WHITE, 16)));

        ImageView wm = app.icon(iconName, title, 46, wmColor, null);
        wm.setTranslationY(app.dp(7));
        FrameLayout.LayoutParams wp = new FrameLayout.LayoutParams(app.dp(46), app.dp(46), Gravity.START | Gravity.BOTTOM);
        wp.leftMargin = app.dp(14);
        card.addView(wm, wp);

        TextView label = app.label(title, 15, textColor, true);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Main.MATCH, Main.WRAP, Gravity.START | Gravity.TOP);
        lp.leftMargin = app.dp(14);
        lp.topMargin = app.dp(12);
        lp.rightMargin = app.dp(12);
        card.addView(label, lp);

        TextView num = app.label(loaded ? String.valueOf(count) : "·", 18, textColor, true);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(Main.WRAP, Main.WRAP, Gravity.END | Gravity.BOTTOM);
        np.rightMargin = app.dp(14);
        np.bottomMargin = app.dp(12);
        card.addView(num, np);

        card.setOnClickListener(v -> click.run());
        return card;
    }

    private View buildBuiltInRow(String title, int count, String iconName, boolean active, Runnable click) {
        LinearLayout row = app.stack(true);
        row.setPadding(app.dp(20), 0, app.dp(20), 0);
        row.setMinimumHeight(app.dp(48));
        if (active) row.setBackgroundColor(app.SURFACE);
        row.setForeground(new RippleDrawable(ColorStateList.valueOf(0x14000000), null, app.shape(Color.WHITE, 0)));
        row.addView(app.icon(iconName, title, 20, active ? app.INK : app.MUTED, null));
        TextView t = app.label(title, 15, app.INK, active);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(app.dp(16), 0, app.dp(12), 0);
        app.stretch(row, t);
        TextView n = app.label(loaded ? String.valueOf(count) : "·", 15, active ? app.INK : app.MUTED, active);
        row.addView(n);
        row.setOnClickListener(v -> click.run());
        return row;
    }

    private View buildCategoryCard(String name, int count, int baseColor, boolean active) {
        FrameLayout card = new FrameLayout(app);
        card.setBackground(new CategoryCardBg(baseColor, app.dp(16), active, app.dark ? 0xffffffff : 0xff111111, app.dp(2)));
        card.setForeground(new RippleDrawable(ColorStateList.valueOf(0x28ffffff), null, app.shape(Color.WHITE, 16)));

        TextView label = app.label(name, 15, Color.WHITE, true);
        label.setSingleLine();
        label.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Main.MATCH, Main.WRAP, Gravity.START | Gravity.TOP);
        lp.leftMargin = app.dp(14);
        lp.topMargin = app.dp(12);
        lp.rightMargin = app.dp(14);
        card.addView(label, lp);

        TextView num = app.label(String.valueOf(count), 18, Color.WHITE, true);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(Main.WRAP, Main.WRAP, Gravity.END | Gravity.BOTTOM);
        np.rightMargin = app.dp(14);
        np.bottomMargin = app.dp(12);
        card.addView(num, np);

        card.setOnClickListener(v -> { dlg.dismiss(); app.chooseCategory(name); });
        card.setOnLongClickListener(v -> { manageCategory(name); return true; });
        return card;
    }

    private View buildCategoryRow(String name, int count, int baseColor, boolean active) {
        LinearLayout row = app.stack(true);
        row.setPadding(app.dp(20), 0, app.dp(20), 0);
        row.setMinimumHeight(app.dp(48));
        if (active) row.setBackgroundColor(app.SURFACE);
        row.setForeground(new RippleDrawable(ColorStateList.valueOf(0x14000000), null, app.shape(Color.WHITE, 0)));
        View dot = new View(app);
        dot.setBackground(app.shape(baseColor, 10));
        row.addView(dot, app.dp(20), app.dp(20));
        TextView t = app.label(name, 15, app.INK, active);
        t.setSingleLine();
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(app.dp(16), 0, app.dp(12), 0);
        app.stretch(row, t);
        row.addView(app.label(String.valueOf(count), 15, active ? app.INK : app.MUTED, active));
        row.setOnClickListener(v -> { dlg.dismiss(); app.chooseCategory(name); });
        row.setOnLongClickListener(v -> { manageCategory(name); return true; });
        return row;
    }

    private View buildTagPill(String name, int count, boolean active) {
        int bg = active ? (app.dark ? 0xffe0e0e0 : 0xff2b2b2b) : (app.dark ? 0xff262626 : 0xffececec);
        int fg = active ? (app.dark ? 0xff141414 : 0xffffffff) : app.INK;
        int countFg = active ? (app.dark ? 0xff555555 : 0xffcccccc) : app.MUTED;
        TextView chip = app.label("", 13, fg, active);
        if (count > 0) {
            SpannableString ss = new SpannableString(name + "  " + count);
            ss.setSpan(new ForegroundColorSpan(countFg), name.length(), ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new RelativeSizeSpan(0.88f), name.length(), ss.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            chip.setText(ss);
        } else {
            chip.setText(name);
        }
        chip.setSingleLine();
        chip.setBackground(app.shape(bg, 18));
        chip.setForeground(new RippleDrawable(ColorStateList.valueOf(0x18000000), null, app.shape(Color.WHITE, 18)));
        chip.setPadding(app.dp(14), app.dp(7), app.dp(14), app.dp(7));
        chip.setOnClickListener(v -> { dlg.dismiss(); app.chooseTag(name); });
        chip.setOnLongClickListener(v -> { manageTag(name); return true; });
        return chip;
    }

    private void selectMode(int m) {
        dlg.dismiss();
        app.choose(m);
    }

    private void openTrash() {
        dlg.dismiss();
        app.trashMenu();
    }

    private void openPending() {
        dlg.dismiss();
        app.pending();
    }

    private void promptAddCategory() {
        EditText input = new EditText(app);
        input.setSingleLine(true);
        input.setHint("输入分类名称");
        input.setTextSize(16);
        input.setTypeface(app.prefs.getBoolean("system", false) ? Typeface.DEFAULT : app.regular);

        final int[] chosenColor = { Math.floorMod(snap.cats.size(), PALETTE.length) };
        LinearLayout box = app.stack(false);
        app.pad(box, 18, 10);
        box.addView(input);
        box.addView(buildColorPaletteRow(chosenColor));

        AlertDialog d = app.dialogBuilder().setTitle("新建分类").setView(box)
            .setPositiveButton("创建", (a, k) -> {
                String name = input.getText().toString().trim().replace(",", "").replace("，", "");
                if (name.isEmpty()) return;
                List<String> list = customValues(app.prefs, PREF_CUSTOM_CATS);
                if (!list.contains(name)) list.add(name);
                Map<String, Integer> colors = parseColors(app.prefs.getString(PREF_CAT_COLORS, ""));
                colors.put(name, chosenColor[0]);
                app.prefs.edit()
                    .putString(PREF_CUSTOM_CATS, encodeList(list))
                    .putString(PREF_CAT_COLORS, encodeColors(colors))
                    .apply();
                reloadCounts();
            }).setNegativeButton("取消", null).create();
        if (d.getWindow() != null) d.getWindow().setSoftInputMode(5);
        d.show();
        input.requestFocus();
    }

    private HorizontalScrollView buildColorPaletteRow(int[] chosenColor) {
        HorizontalScrollView hsv = new HorizontalScrollView(app);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = app.stack(true);
        row.setPadding(0, app.dp(14), 0, app.dp(4));
        View[] dots = new View[PALETTE.length];
        Runnable sync = () -> {
            for (int i = 0; i < PALETTE.length; i++) {
                GradientDrawable g = app.shape(PALETTE[i], 16);
                if (i == chosenColor[0]) g.setStroke(app.dp(3), app.INK);
                dots[i].setBackground(g);
            }
        };
        for (int i = 0; i < PALETTE.length; i++) {
            final int idx = i;
            View dot = new View(app);
            dots[i] = dot;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(app.dp(30), app.dp(30));
            if (i > 0) lp.leftMargin = app.dp(10);
            dot.setOnClickListener(v -> { chosenColor[0] = idx; sync.run(); });
            row.addView(dot, lp);
        }
        sync.run();
        hsv.addView(row);
        return hsv;
    }

    private void promptAddTag() {
        app.edit("新建标签", "", "输入标签名称", true, raw -> {
            String name = raw.replace(",", "").replace("，", "").trim();
            if (name.isEmpty()) return;
            List<String> list = customValues(app.prefs, PREF_CUSTOM_TAGS);
            if (!list.contains(name)) {
                list.add(name);
                app.prefs.edit().putString(PREF_CUSTOM_TAGS, encodeList(list)).apply();
            }
            reloadCounts();
        });
    }

    private void manageCategory(String name) {
        app.menu(name, new String[]{"修改颜色", "重命名分类", "删除分类"}, idx -> {
            if (idx == 0) {
                Map<String, Integer> colors = parseColors(app.prefs.getString(PREF_CAT_COLORS, ""));
                final int[] chosen = { colors.getOrDefault(name, 0) };
                LinearLayout box = app.stack(false);
                app.pad(box, 18, 6);
                box.addView(buildColorPaletteRow(chosen));
                app.dialogBuilder().setTitle("选择颜色 · " + name).setView(box)
                    .setPositiveButton("确定", (a, k) -> {
                        colors.put(name, chosen[0]);
                        app.prefs.edit().putString(PREF_CAT_COLORS, encodeColors(colors)).apply();
                        reloadCounts();
                    }).setNegativeButton("取消", null).show();
            } else if (idx == 1) {
                app.edit("重命名分类", name, "新分类名称", true, raw -> {
                    String next = raw.replace(",", "").replace("，", "").trim();
                    if (next.isEmpty() || next.equals(name)) return;
                    mutateTerm("cat", PREF_CUSTOM_CATS, name, next);
                });
            } else {
                int cnt = snap.cats.getOrDefault(name, 0);
                String msg = cnt > 0
                    ? "将从 " + cnt + " 篇文章中移除分类「" + name + "」，不会删除文章本身。"
                    : "删除分类「" + name + "」？";
                app.dialogBuilder().setTitle("删除分类").setMessage(msg)
                    .setPositiveButton("删除", (a, k) -> mutateTerm("cat", PREF_CUSTOM_CATS, name, ""))
                    .setNegativeButton("取消", null).show();
            }
        });
    }

    private void manageTag(String name) {
        app.menu("#" + name, new String[]{"重命名标签", "删除标签"}, idx -> {
            if (idx == 0) {
                app.edit("重命名标签", name, "新标签名称", true, raw -> {
                    String next = raw.replace(",", "").replace("，", "").trim();
                    if (next.isEmpty() || next.equals(name)) return;
                    mutateTerm("tag", PREF_CUSTOM_TAGS, name, next);
                });
            } else {
                int cnt = snap.tags.getOrDefault(name, 0);
                String msg = cnt > 0
                    ? "将从 " + cnt + " 篇文章中移除标签「" + name + "」，不会删除文章本身。"
                    : "删除标签「" + name + "」？";
                app.dialogBuilder().setTitle("删除标签").setMessage(msg)
                    .setPositiveButton("删除", (a, k) -> mutateTerm("tag", PREF_CUSTOM_TAGS, name, ""))
                    .setNegativeButton("取消", null).show();
            }
        });
    }

    private void mutateTerm(String fieldKey, String customPrefKey, String oldName, String newName) {
        app.worker.execute(() -> {
            SharedPreferences.Editor e = app.prefs.edit();
            for (File d : app.items()) {
                String id = d.getName();
                String cur = app.field(fieldKey, id);
                if (!cur.isEmpty() && splitTerms(cur).contains(oldName)) {
                    e.putString(fieldKey + id, renameTerm(cur, oldName, newName));
                }
            }
            List<String> custom = customValues(app.prefs, customPrefKey);
            ArrayList<String> nextCustom = new ArrayList<>();
            for (String item : custom) {
                if (item.equals(oldName)) {
                    if (!newName.isEmpty() && !nextCustom.contains(newName)) nextCustom.add(newName);
                } else if (!nextCustom.contains(item)) {
                    nextCustom.add(item);
                }
            }
            e.putString(customPrefKey, encodeList(nextCustom));
            if (oldName.equals(app.field("launch.", fieldKey))) e.putString("launch." + fieldKey, newName);
            if ("cat".equals(fieldKey)) {
                Map<String, Integer> colors = parseColors(app.prefs.getString(PREF_CAT_COLORS, ""));
                Integer prevColor = colors.remove(oldName);
                if (prevColor != null && !newName.isEmpty()) colors.put(newName, prevColor);
                e.putString(PREF_CAT_COLORS, encodeColors(colors));
            }
            e.apply();
            app.runOnUiThread(() -> {
                if ("cat".equals(fieldKey) && oldName.equals(app.category)) {
                    app.category = newName;
                    app.home();
                } else if ("tag".equals(fieldKey) && oldName.equals(app.tag)) {
                    app.tag = newName;
                    app.home();
                }
                reloadCounts();
            });
        });
    }

    private static final class BuiltInItem {
        final String title, icon;
        final int count;
        final boolean active;
        final Runnable action;
        BuiltInItem(String title, int count, String icon, boolean active, Runnable action) {
            this.title = title; this.count = count; this.icon = icon; this.active = active; this.action = action;
        }
    }

    /** Draws a solid rounded category card with Mandu's signature translucent curved bottom-left arc. */
    private static final class CategoryCardBg extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float radius;
        private final boolean active;
        private final float strokeWidth;
        private final Path clip = new Path();
        private final RectF rect = new RectF();
        private final RectF oval = new RectF();

        CategoryCardBg(int color, float radius, boolean active, int strokeColor, float strokeWidth) {
            this.radius = radius;
            this.active = active;
            this.strokeWidth = strokeWidth;
            fill.setColor(color);
            arc.setColor(0x30ffffff);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setColor(strokeColor);
            stroke.setStrokeWidth(strokeWidth);
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            rect.set(b.left, b.top, b.right, b.bottom);
            clip.reset();
            clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawRoundRect(rect, radius, radius, fill);
            float w = rect.width(), h = rect.height();
            oval.set(rect.left - w * 0.20f, rect.top + h * 0.42f, rect.left + w * 0.72f, rect.bottom + h * 0.88f);
            canvas.drawOval(oval, arc);
            canvas.restore();
            if (active) {
                float half = strokeWidth * 0.5f;
                rect.inset(half, half);
                canvas.drawRoundRect(rect, Math.max(0, radius - half), Math.max(0, radius - half), stroke);
            }
        }

        @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { fill.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Lightweight wrapping row layout for tag pills. */
    private static final class FlowLayout extends ViewGroup {
        private final int hGap, vGap;
        FlowLayout(Context ctx, int hGap, int vGap) { super(ctx); this.hGap = hGap; this.vGap = vGap; }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int maxW = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                ? Integer.MAX_VALUE : MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
            int x = 0, y = 0, rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                measureChild(c, widthSpec, heightSpec);
                int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                if (x > 0 && x + cw > maxW) {
                    x = 0;
                    y += rowH + vGap;
                    rowH = 0;
                }
                x += cw + hGap;
                rowH = Math.max(rowH, ch);
            }
            int totalH = y + rowH + getPaddingTop() + getPaddingBottom();
            setMeasuredDimension(resolveSize(MeasureSpec.getSize(widthSpec), widthSpec), resolveSize(totalH, heightSpec));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int maxW = r - l - getPaddingLeft() - getPaddingRight();
            int x = getPaddingLeft(), y = getPaddingTop(), rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View c = getChildAt(i);
                if (c.getVisibility() == GONE) continue;
                int cw = c.getMeasuredWidth(), ch = c.getMeasuredHeight();
                if (x > getPaddingLeft() && x - getPaddingLeft() + cw > maxW) {
                    x = getPaddingLeft();
                    y += rowH + vGap;
                    rowH = 0;
                }
                c.layout(x, y, x + cw, y + ch);
                x += cw + hGap;
                rowH = Math.max(rowH, ch);
            }
        }
    }
}
