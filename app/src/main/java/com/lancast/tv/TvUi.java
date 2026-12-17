package com.lancast.tv;

import android.app.Activity;
import android.text.TextPaint;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.TextView;

/**
 * 电视端待机面板的运行时自适应布局（纯 framework，零第三方依赖，API 21 可用）。
 *
 * 为什么不用固定 dp/sp：Android TV 布局规范以 MDPI 960×540 为设计基准（1px=1dp），
 * 但部分盒子的 density 与分辨率不自洽（例如 3840×320dpi），此时 dp/sp 会整体失控，
 * 大字折行、标签被挤出卡片——1.1 真机截图就是这个问题。
 *
 * 借鉴来源（见 THIRD_PARTY.md）：
 * - Android Developers「布局 / 构建 TV 布局」：5% 过扫安全区（左右 48dp、上下 27dp）
 * - GitHub「Android TV 上 1080p / 4K 的 UI 缩放调研报告」：1080p 逻辑基准 + 5% 安全边距
 * - GitHub jellyfin/androidtv #423：文字落进 overscan 边距被裁的真实案例
 * - Android Developers「自动调整 TextView 的大小」+ Stack Overflow AutoResizeTextView：
 *   用 TextPaint.measureText 二分搜索把文本压进可用宽度（这里不用 AppCompat）
 *
 * 做法：把屏幕像素等比映射到 960×540 逻辑基准得到 scale，所有字号按
 * 「XML tag 里的逻辑 px × scale」设置，再用二分测量保证单行放得下；
 * 最后按可用高度整体收缩一次。彻底不读 density，避免密度假象。
 */
public final class TvUi {
    private static final float BASE_W = 960f;
    private static final float BASE_H = 540f;
    private static final float SAFE_X = 48f;   // 960 的 5%
    private static final float SAFE_Y = 27f;   // 540 的 5%
    private static final float MIN_TEXT_PX = 9f;

    private TvUi() {}

    /** 当前屏幕相对 960×540 逻辑基准的倍率，供列表项等运行时文本复用。 */
    public static float scaleOf(Activity a) {
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getMetrics(dm);
        return Math.min(dm.widthPixels / BASE_W, dm.heightPixels / BASE_H);
    }

    public static int toPx(float logical, float scale) { return px(logical, scale); }

    /** 在布局完成后调用（如 card.post(...) / onWindowFocusChanged）。 */
    public static void fit(Activity a, View card, View leftCol, View rightCol, ListView recent) {
        float scale = scaleOf(a);
        if (scale <= 0 || card.getWidth() <= 0) return;
        DisplayMetrics dm = new DisplayMetrics();
        a.getWindowManager().getDefaultDisplay().getMetrics(dm);

        int offX = Math.round((dm.widthPixels - BASE_W * scale) / 2f);
        int offY = Math.round((dm.heightPixels - BASE_H * scale) / 2f);
        int padX = px(SAFE_X, scale) + offX;
        int padY = px(SAFE_Y, scale) + offY;
        // 背景铺满全屏，但内容落在过扫安全区；非 16:9 时额外居中留白
        card.setPadding(padX, padY, padX, padY);
        rightCol.setPadding(px(28, scale), px(16, scale), px(28, scale), px(16, scale));
        leftCol.setPadding(0, 0, px(20, scale), 0);

        // 第一遍：按逻辑字号 × scale 设上限，再按可用宽度二分收缩
        fitWidth(card, leftCol, scale);
        fitWidth(card, rightCol, scale);

        // 第二遍：按列可用高度整体收缩，保证标签不被挤到错位/压扁
        fitHeight(card, leftCol, scale);
        fitHeight(card, rightCol, scale);

        // 诊断/最近投屏列表同样按逻辑基准缩放，别让固定 420dp 在密度不自洽的盒子上失控
        if (recent != null) {
            ViewGroup.LayoutParams lp = recent.getLayoutParams();
            if (lp instanceof FrameLayout.LayoutParams) {
                FrameLayout.LayoutParams fl = (FrameLayout.LayoutParams) lp;
                fl.width = px(420, scale);
                int m = px(16, scale);
                fl.setMargins(m, m, m, m);
                recent.setLayoutParams(fl);
            }
            int p = px(12, scale);
            recent.setPadding(p, p, p, p);
            recent.setDividerHeight(Math.max(1, px(1, scale)));
        }
    }

    private static void fitWidth(View card, View col, float scale) {
        int a = col.getWidth() - col.getPaddingLeft() - col.getPaddingRight();
        final int avail = a > 0 ? a : (card.getWidth() - card.getPaddingLeft()
                - card.getPaddingRight()) / 2;
        walk(col, tv -> fitOne(tv, scale, avail));
    }

    private static void fitOne(TextView tv, float scale, int avail) {
        float logical = parseTag(tv);
        if (logical <= 0) return;
        float hi = logical * scale, lo = Math.max(MIN_TEXT_PX, hi * 0.35f);
        String s = tv.getText() == null ? "" : tv.getText().toString();
        if (s.isEmpty()) s = "000000";   // 配对码/网络文本尚未填充时按最坏情况预留
        TextPaint p = new TextPaint(tv.getPaint());
        for (int i = 0; i < 14; i++) {
            float mid = (hi + lo) / 2f;
            p.setTextSize(mid);
            if (p.measureText(s) <= avail) lo = mid; else hi = mid;
        }
        tv.setMaxLines(1);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, lo);
    }

    /** 列内所有子视图按行高 + 上下 margin 估总高，超出可用高度则统一等比缩小字号。 */
    private static void fitHeight(View card, View col, float scale) {
        int avail = col.getHeight() - col.getPaddingTop() - col.getPaddingBottom();
        if (avail <= 0) return;
        float need = 0;
        for (int i = 0; i < ((ViewGroup) col).getChildCount(); i++) {
            View v = ((ViewGroup) col).getChildAt(i);
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            int mt = 0, mb = 0;
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                mt = ((ViewGroup.MarginLayoutParams) lp).topMargin;
                mb = ((ViewGroup.MarginLayoutParams) lp).bottomMargin;
            }
            if (v instanceof TextView) need += ((TextView) v).getTextSize() * 1.35f + mt + mb;
            else need += Math.max(v.getHeight(), px(2, scale)) + mt + mb;
        }
        if (need <= avail) return;
        float ratio = Math.max(0.55f, avail / need);
        walk(col, tv -> tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, tv.getTextSize() * ratio));
    }

    private static void walk(View root, Fn fn) {
        if (root instanceof TextView && parseTag((TextView) root) > 0) fn.on((TextView) root);
        if (!(root instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) root;
        for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), fn);
    }

    private static float parseTag(TextView tv) {
        Object t = tv.getTag();
        if (t == null) return 0;
        try { return Float.parseFloat(t.toString()); } catch (NumberFormatException e) { return 0; }
    }

    private static int px(float logical, float scale) {
        return Math.round(logical * scale);
    }

    private interface Fn { void on(TextView tv); }
}
