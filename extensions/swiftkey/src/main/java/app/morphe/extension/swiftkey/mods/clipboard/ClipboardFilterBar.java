package app.morphe.extension.swiftkey.mods.clipboard;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.PathInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;
import app.morphe.extension.swiftkey.ModUiStyle;

/**
 * Injects a compact filter chip bar (All / Text / Photos / Pinned + Date filter) above SwiftKey's
 * native clipboard RecyclerView and drives the adapter's built-in filtered-list mode (u/t).
 */
@SuppressWarnings("unused")
public final class ClipboardFilterBar {
    private static final String TAG = "ClipboardFilterBar";
    private static final String BAR_TAG = "morphe_clipboard_filter_bar";
    private static final int TAG_SYNC_INSTALLED = 0x7F0F4321;

    public static final int TYPE_ALL = 0;
    public static final int TYPE_TEXT = 1;
    public static final int TYPE_PHOTO = 2;
    public static final int TYPE_PINNED = 3;

    public static final int DATE_ALL = 0;
    public static final int DATE_TODAY = 1;
    public static final int DATE_7D = 2;
    public static final int DATE_30D = 3;

    private static volatile int activeType = TYPE_ALL;
    private static volatile int activeDate = DATE_ALL;

    private ClipboardFilterBar() {
    }

    public static boolean isFilterActive() {
        return activeType != TYPE_ALL || activeDate != DATE_ALL;
    }

    /** Called from SwiftKey's clipboard panel controller setup (be0/v1.n()). */
    public static void attachToController(Object controller) {
        if (controller == null) return;
        try {
            View rv = findRecyclerView(controller);
            Object adapter = findAdapter(controller);
            if (rv == null || adapter == null) return;

            ViewParent parent = rv.getParent();
            if (!(parent instanceof ViewGroup)) return;
            ViewGroup container = (ViewGroup) parent;

            boolean enabled = ModSettings.clipboardFilterBar();
            View existing = container.findViewWithTag(BAR_TAG);
            if (!enabled) {
                if (existing != null) existing.setVisibility(View.GONE);
                if (isFilterActive()) {
                    activeType = TYPE_ALL;
                    activeDate = DATE_ALL;
                    applyFilter(adapter, null);
                }
                return;
            }

            BarHolder holder;
            if (existing != null && existing.getTag(TAG_SYNC_INSTALLED) instanceof BarHolder) {
                holder = (BarHolder) existing.getTag(TAG_SYNC_INSTALLED);
                holder.adapter = adapter;
                holder.rv = rv;
                existing.setVisibility(View.VISIBLE);
            } else {
                holder = buildAndInsertBar(container, rv, adapter);
                if (holder == null) return;
            }

            installLiveSyncOnRecyclerView(rv, holder);
            int matched = applyFilter(adapter, holder);
            holder.refreshChips(matched);
        } catch (Throwable t) {
            Log.w(TAG, "attachToController failed", t);
        }
    }

    private static BarHolder buildAndInsertBar(ViewGroup container, View rv, Object adapter) {
        Context ctx = rv.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setTag(BAR_TAG);
        hsv.setId(View.generateViewId());
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setClipToPadding(false);
        hsv.setPadding(dp(d, 10), dp(d, 6), dp(d, 10), dp(d, 4));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        hsv.addView(row, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        BarHolder holder = new BarHolder(ctx, d, hsv, row, rv, adapter);
        hsv.setTag(TAG_SYNC_INSTALLED, holder);

        ViewGroup.LayoutParams rvLp = rv.getLayoutParams();
        if (rvLp != null && rvLp.getClass().getName().contains("ConstraintLayout")) {
            ViewGroup.LayoutParams barLp = cloneConstraintHeaderLp(rvLp);
            if (barLp != null) {
                container.addView(hsv, barLp);
                reanchorRvBelowBar(rvLp, hsv.getId());
                rv.setLayoutParams(rvLp);
                return holder;
            }
        }
        // Fallback for non-ConstraintLayout parents
        int idx = container.indexOfChild(rv);
        container.addView(hsv, Math.max(0, idx), new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return holder;
    }

    private static ViewGroup.LayoutParams cloneConstraintHeaderLp(ViewGroup.LayoutParams rvLp) {
        try {
            Class<?> lpCls = rvLp.getClass();
            ViewGroup.LayoutParams barLp = (ViewGroup.LayoutParams) lpCls
                    .getConstructor(int.class, int.class)
                    .newInstance(0, ViewGroup.LayoutParams.WRAP_CONTENT);
            copyIntField(lpCls, rvLp, barLp, "topToTop");
            copyIntField(lpCls, rvLp, barLp, "topToBottom");
            copyIntField(lpCls, rvLp, barLp, "startToStart");
            copyIntField(lpCls, rvLp, barLp, "endToEnd");
            copyIntField(lpCls, rvLp, barLp, "leftToLeft");
            copyIntField(lpCls, rvLp, barLp, "rightToRight");
            return barLp;
        } catch (Throwable t) {
            Log.w(TAG, "ConstraintLayout LP clone failed", t);
            return null;
        }
    }

    private static void reanchorRvBelowBar(ViewGroup.LayoutParams rvLp, int barId) {
        try {
            Class<?> lpCls = rvLp.getClass();
            setIntField(lpCls, rvLp, "topToTop", -1);
            setIntField(lpCls, rvLp, "topToBottom", barId);
        } catch (Throwable t) {
            Log.w(TAG, "reanchorRvBelowBar failed", t);
        }
    }

    private static void copyIntField(Class<?> cls, Object src, Object dst, String name) {
        try {
            Field f = cls.getField(name);
            f.setInt(dst, f.getInt(src));
        } catch (Throwable ignored) {
        }
    }

    private static void setIntField(Class<?> cls, Object dst, String name, int val) {
        try {
            Field f = cls.getField(name);
            f.setInt(dst, val);
        } catch (Throwable ignored) {
        }
    }

    private static void installLiveSyncOnRecyclerView(View rv, BarHolder holder) {
        if (Boolean.TRUE.equals(rv.getTag(TAG_SYNC_INSTALLED))) return;
        rv.setTag(TAG_SYNC_INSTALLED, Boolean.TRUE);
        rv.setOnTouchListener((v, ev) -> {
            if (isFilterActive() && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                v.postDelayed(() -> {
                    try {
                        if (!isFilterActive()) return;
                        List<?> source = extractSourceList(holder.adapter);
                        long fp = computeSourceFingerprint(source);
                        if (fp != holder.lastFingerprint) {
                            int matched = applyFilter(holder.adapter, holder);
                            holder.refreshChips(matched);
                        }
                    } catch (Throwable ignored) {
                    }
                }, 180L);
            }
            return false;
        });
    }

    private static int applyFilter(Object adapter, BarHolder holder) {
        if (adapter == null) return -1;
        try {
            List<?> source = extractSourceList(adapter);
            if (holder != null) {
                holder.lastFingerprint = computeSourceFingerprint(source);
            }
            if (!isFilterActive()) {
                setAdapterFilteredState(adapter, false, null);
                notifyAdapterChanged(adapter);
                return source != null ? source.size() : 0;
            }
            ArrayList<Object> filtered = new ArrayList<>();
            if (source != null) {
                long cutoffMs = computeDateCutoffMs(activeDate);
                for (Object item : source) {
                    if (item == null) continue;
                    if (matchesFilter(item, activeType, cutoffMs)) {
                        filtered.add(item);
                    }
                }
            }
            setAdapterFilteredState(adapter, true, filtered);
            notifyAdapterChanged(adapter);
            return filtered.size();
        } catch (Throwable t) {
            Log.w(TAG, "applyFilter failed", t);
            return -1;
        }
    }

    static long computeDateCutoffMs(int dateMode) {
        if (dateMode == DATE_ALL) return 0L;
        long now = System.currentTimeMillis();
        if (dateMode == DATE_TODAY) {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(now);
            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            return cal.getTimeInMillis();
        }
        if (dateMode == DATE_7D) return now - 7L * 24L * 60L * 60L * 1000L;
        if (dateMode == DATE_30D) return now - 30L * 24L * 60L * 60L * 1000L;
        return 0L;
    }

    private static boolean matchesFilter(Object item, int typeMode, long cutoffMs) {
        boolean hasImage = getFieldObj(item, "c") != null;
        String text = (String) getFieldObj(item, "a");
        boolean isPinned = getFieldBool(item, "h");
        long timeMs = getFieldLong(item, "g");

        // Skip non-content placeholder/tip entries when filtering
        if (!hasImage && (text == null || text.isEmpty())) {
            return false;
        }
        if (typeMode == TYPE_TEXT && hasImage) return false;
        if (typeMode == TYPE_PHOTO && !hasImage) return false;
        if (typeMode == TYPE_PINNED && !isPinned) return false;
        if (cutoffMs > 0L && timeMs > 0L && timeMs < cutoffMs) return false;
        return true;
    }

    private static long computeSourceFingerprint(List<?> source) {
        if (source == null) return 0L;
        long h = 17L * source.size();
        for (int i = 0; i < source.size(); i++) {
            Object item = source.get(i);
            if (item == null) continue;
            long id = getFieldLong(item, "i");
            boolean pinned = getFieldBool(item, "h");
            h = h * 31L + id + (pinned ? 1L : 0L);
        }
        return h;
    }

    private static View findRecyclerView(Object controller) {
        // controller.t (binding Lra0/e;) -> field of type AutoItemWidthGridRecyclerView
        Object binding = getFieldObj(controller, "t");
        if (binding != null) {
            Object rv = getFieldObj(binding, "i");
            if (rv instanceof View) return (View) rv;
            for (Field f : binding.getClass().getDeclaredFields()) {
                if (f.getType().getName().contains("RecyclerView")) {
                    f.setAccessible(true);
                    try {
                        Object v = f.get(binding);
                        if (v instanceof View) return (View) v;
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return null;
    }

    private static Object findAdapter(Object controller) {
        Object direct = getFieldObj(controller, "A");
        if (direct != null && hasFilteredFields(direct)) return direct;
        for (Field f : controller.getClass().getDeclaredFields()) {
            f.setAccessible(true);
            try {
                Object val = f.get(controller);
                if (val != null && hasFilteredFields(val)) return val;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static boolean hasFilteredFields(Object obj) {
        try {
            Field t = obj.getClass().getDeclaredField("t");
            Field u = obj.getClass().getDeclaredField("u");
            return ArrayList.class.isAssignableFrom(t.getType()) && u.getType() == boolean.class;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<?> extractSourceList(Object adapter) {
        try {
            Object model = getFieldObj(adapter, "f"); // Lx90/o;
            if (model == null) return null;
            Object loader = getFieldObj(model, "e"); // Ljp/u;
            if (loader == null) return null;
            Object store = getFieldObj(loader, "c"); // Lx90/y;
            if (store == null) return null;
            Object list = getFieldObj(store, "a"); // ArrayList<Lx90/v;>
            if (list instanceof List) return (List<?>) list;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void setAdapterFilteredState(Object adapter, boolean filtered, ArrayList<Object> list) throws Exception {
        Field t = adapter.getClass().getDeclaredField("t");
        t.setAccessible(true);
        t.set(adapter, list);

        Field u = adapter.getClass().getDeclaredField("u");
        u.setAccessible(true);
        u.setBoolean(adapter, filtered);
    }

    private static void notifyAdapterChanged(Object adapter) {
        try {
            Method m = adapter.getClass().getMethod("n");
            m.invoke(adapter);
        } catch (Throwable t) {
            try {
                Method m = adapter.getClass().getSuperclass().getDeclaredMethod("n");
                m.setAccessible(true);
                m.invoke(adapter);
            } catch (Throwable ignored) {
            }
        }
    }

    private static Object getFieldObj(Object obj, String name) {
        if (obj == null) return null;
        try {
            Field f = obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(obj);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean getFieldBool(Object obj, String name) {
        if (obj == null) return false;
        try {
            Field f = obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getBoolean(obj);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static long getFieldLong(Object obj, String name) {
        if (obj == null) return 0L;
        try {
            Field f = obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getLong(obj);
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static int dp(float d, float v) {
        return Math.round(v * d);
    }

    private static void attachTactilePress(View v) {
        v.setOnTouchListener((view, ev) -> {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                view.animate().cancel();
                view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90L)
                        .setInterpolator(new PathInterpolator(0.25f, 1f, 0.5f, 1f)).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().cancel();
                view.animate().scaleX(1f).scaleY(1f).setDuration(120L)
                        .setInterpolator(new PathInterpolator(0.25f, 1f, 0.5f, 1f)).start();
            }
            return false;
        });
    }

    private static final class BarHolder {
        final Context ctx;
        final float d;
        final HorizontalScrollView bar;
        final TextView[] typeChips = new TextView[4];
        final TextView dateChip;
        View rv;
        Object adapter;
        long lastFingerprint = -1L;

        BarHolder(Context ctx, float d, HorizontalScrollView bar, LinearLayout row, View rv, Object adapter) {
            this.ctx = ctx;
            this.d = d;
            this.bar = bar;
            this.rv = rv;
            this.adapter = adapter;

            final int[] types = {TYPE_ALL, TYPE_TEXT, TYPE_PHOTO, TYPE_PINNED};
            for (int i = 0; i < types.length; i++) {
                final int tVal = types[i];
                TextView chip = makeChip(ctx, d);
                chip.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    activeType = tVal;
                    int matched = applyFilter(this.adapter, this);
                    refreshChips(matched);
                });
                typeChips[i] = chip;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30));
                if (i > 0) lp.leftMargin = dp(d, 6);
                row.addView(chip, lp);
            }

            View div = new View(ctx);
            div.setBackgroundColor(ModUiStyle.isDark(ctx) ? 0x33FFFFFF : 0x22000000);
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(d, 1), dp(d, 16));
            divLp.leftMargin = dp(d, 8);
            divLp.rightMargin = dp(d, 8);
            row.addView(div, divLp);

            dateChip = makeChip(ctx, d);
            dateChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                activeDate = (activeDate + 1) % 4;
                int matched = applyFilter(this.adapter, this);
                refreshChips(matched);
            });
            row.addView(dateChip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30)));
        }

        private static TextView makeChip(Context ctx, float d) {
            TextView tv = new TextView(ctx);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setPadding(dp(d, 11), 0, dp(d, 11), 0);
            tv.setFontFeatureSettings("tnum");
            attachTactilePress(tv);
            return tv;
        }

        void refreshChips(int matchedCount) {
            boolean dark = ModUiStyle.isDark(ctx);
            int accent = ModUiStyle.accentColor(ctx);
            int idleBg = dark ? 0xFF222A3D : 0xFFE9EEF5;
            int idleStroke = dark ? 0x38FFFFFF : 0x240F172A;
            int idleFg = dark ? 0xFFDCE3F0 : 0xFF1F2937;
            int activeFg = Color.WHITE;

            String[] baseLabels = {
                    I18n.tr("Все", "All", "Todo"),
                    I18n.tr("Текст", "Text", "Texto"),
                    I18n.tr("Фото", "Photos", "Fotos"),
                    I18n.tr("Закреп.", "Pinned", "Fijados")
            };
            for (int i = 0; i < typeChips.length; i++) {
                boolean active = (activeType == i);
                String label = baseLabels[i];
                if (active && isFilterActive() && matchedCount >= 0) {
                    label = label + " · " + matchedCount;
                }
                TextView tv = typeChips[i];
                tv.setText(label);
                tv.setTextColor(active ? activeFg : idleFg);
                tv.setBackground(pillBg(active ? accent : idleBg, active ? accent : idleStroke, d));
            }

            String dateLabel;
            if (activeDate == DATE_TODAY) {
                dateLabel = I18n.tr("Сегодня", "Today", "Hoy");
            } else if (activeDate == DATE_7D) {
                dateLabel = I18n.tr("7 дн.", "7d", "7d");
            } else if (activeDate == DATE_30D) {
                dateLabel = I18n.tr("30 дн.", "30d", "30d");
            } else {
                dateLabel = I18n.tr("Дата ▾", "Date ▾", "Fecha ▾");
            }
            boolean dateActive = activeDate != DATE_ALL;
            dateChip.setText(dateLabel);
            dateChip.setTextColor(dateActive ? activeFg : idleFg);
            dateChip.setBackground(pillBg(dateActive ? accent : idleBg, dateActive ? accent : idleStroke, d));
        }

        private static GradientDrawable pillBg(int fill, int stroke, float d) {
            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setCornerRadius(dp(d, 999));
            gd.setColor(fill);
            gd.setStroke(dp(d, 1), stroke);
            return gd;
        }
    }
}
