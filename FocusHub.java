package studio.leaf.reader;

import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** Dedicated "收藏" tab hosting all online focus-mode collection portals and account/sync shortcuts. */
final class FocusHub {
    private static final class Portal {
        final String badge, title, desc;
        final int lightBg, darkBg;
        final Runnable action;
        Portal(String badge, String title, String desc, int lightBg, int darkBg, Runnable action) {
            this.badge = badge; this.title = title; this.desc = desc;
            this.lightBg = lightBg; this.darkBg = darkBg; this.action = action;
        }
    }

    static ScrollView build(Main app) {
        ScrollView sc = new ScrollView(app);
        sc.setBackgroundColor(app.PAPER);
        sc.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        LinearLayout col = app.stack(false);
        col.setPadding(app.dp(18), app.dp(16), app.dp(18), app.dp(28));

        TextView head1 = app.label("在线专注收藏", 13, app.MUTED, true);
        head1.setPadding(app.dp(4), 0, 0, app.dp(10));
        col.addView(head1);

        Portal[] portals = {
            new Portal("知", "知乎原网页", "收藏夹与完整评论 · 支持一键保存", 0xff1772f6, 0xff2b7fff, app::openZhFocus),
            new Portal("红", "小红书收藏", "仅看收藏笔记与评论 · 支持一键保存", 0xffe63946, 0xffe04854, app::openXhsFocus),
            new Portal("B", "B站稍后再看", "双列列表与全宽评论 · 防跳转防沉迷", 0xffec6b8f, 0xffe0678a, app::openBiliFocus),
            new Portal("X", "推特点赞", "喜欢与书签 · 保留评论 · 支持保存", 0xff1d1d1f, 0xff3b3b40, app::openXFocus),
            new Portal("抖", "抖音收藏", "收藏夹双列网格与底部评论抽屉", 0xff232633, 0xff35394a, app::openDyFocus)
        };

        int cardBg = app.dark ? 0xff212121 : 0xfff3f3f3;
        int ripple = app.dark ? 0x22ffffff : 0x16000000;

        for (int i = 0; i < portals.length; i++) {
            Portal p = portals[i];
            LinearLayout card = app.stack(true);
            card.setBackground(app.shape(cardBg, 16));
            card.setForeground(new RippleDrawable(ColorStateList.valueOf(ripple), null, app.shape(Color.WHITE, 16)));
            card.setPadding(app.dp(14), app.dp(13), app.dp(14), app.dp(13));
            card.setOnClickListener(v -> p.action.run());

            TextView badge = app.label(p.badge, 17, Color.WHITE, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(app.shape(app.dark ? p.darkBg : p.lightBg, 12));
            card.addView(badge, app.dp(42), app.dp(42));

            LinearLayout txt = app.stack(false);
            txt.setPadding(app.dp(14), 0, app.dp(8), 0);
            TextView t = app.label(p.title, 16, app.INK, true);
            t.setSingleLine();
            t.setEllipsize(TextUtils.TruncateAt.END);
            TextView d = app.label(p.desc, 12, app.MUTED, false);
            d.setSingleLine();
            d.setEllipsize(TextUtils.TruncateAt.END);
            d.setPadding(0, app.dp(4), 0, 0);
            txt.addView(t);
            txt.addView(d);
            app.stretch(card, txt);

            TextView arrow = app.label("›", 20, app.MUTED, false);
            card.addView(arrow);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Main.MATCH, Main.WRAP);
            if (i > 0) lp.topMargin = app.dp(11);
            col.addView(card, lp);
        }

        TextView head2 = app.label("同步与账号", 13, app.MUTED, true);
        head2.setPadding(app.dp(4), app.dp(22), 0, app.dp(10));
        col.addView(head2);

        LinearLayout group = app.stack(false);
        group.setBackground(app.shape(cardBg, 16));
        group.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        group.setClipToOutline(true);

        String zhSub = app.sync != null
            ? (app.stateLabel.isEmpty() ? "正在同步知乎收藏…" : app.stateLabel)
            : (app.flag("zhAuto", "") ? "自动导入已开启 · 点此查看状态或立即同步" : "将知乎收藏离线导入到「文章」书架");
        group.addView(utilRow(app, "bookmark", "知乎离线收藏", zhSub, ripple, app::zhMenu));
        group.addView(app.rule(), Main.MATCH, 1);
        group.addView(utilRow(app, "globe", "网站登录与会话", "管理各平台网页登录状态与 Cookie", ripple, app::settings));
        col.addView(group, Main.MATCH, Main.WRAP);

        sc.addView(col, Main.MATCH, Main.WRAP);
        return sc;
    }

    private static View utilRow(Main app, String iconName, String title, String sub, int ripple, Runnable click) {
        LinearLayout row = app.stack(true);
        row.setPadding(app.dp(16), app.dp(14), app.dp(14), app.dp(14));
        row.setForeground(new RippleDrawable(ColorStateList.valueOf(ripple), null, app.shape(Color.WHITE, 0)));
        row.addView(app.icon(iconName, title, 20, app.INK, null));

        LinearLayout txt = app.stack(false);
        txt.setPadding(app.dp(14), 0, app.dp(8), 0);
        TextView t = app.label(title, 15, app.INK, true);
        t.setSingleLine();
        TextView d = app.label(sub, 12, app.MUTED, false);
        d.setSingleLine();
        d.setEllipsize(TextUtils.TruncateAt.END);
        d.setPadding(0, app.dp(3), 0, 0);
        txt.addView(t);
        txt.addView(d);
        app.stretch(row, txt);

        row.addView(app.label("›", 20, app.MUTED, false));
        row.setOnClickListener(v -> click.run());
        return row;
    }
}
