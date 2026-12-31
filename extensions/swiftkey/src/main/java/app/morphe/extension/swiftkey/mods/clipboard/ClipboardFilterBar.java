package app.morphe.extension.swiftkey.mods.clipboard;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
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
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;
import app.morphe.extension.swiftkey.mods.tts.TtsBridge;

/**
 * Enhances SwiftKey's native clipboard panel with:
 * - Filter chips: All / Text / Photos / Links / Pinned + Date cycle + Reset (X)
 * - Live inline grid column switcher (Auto / 1 / 2 / 3)
 * - Inline "Clear unpinned" action with 1-tap in-IME confirmation strip
 * - Clean empty-state card with "Reset filters" button
 * - Compact card density tuning in 2-3 column grid mode
 */
@SuppressWarnings("unused")
public final class ClipboardFilterBar {
    private static final String TAG = "ClipboardFilterBar";
    private static final String BAR_TAG = "morphe_clipboard_filter_bar";
    private static final int TAG_HOLDER = 0x7F0F4321;
    private static final int TAG_RV_HOOKED = 0x7F0F4322;

    public static final int TYPE_ALL = 0;
    public static final int TYPE_TEXT = 1;
    public static final int TYPE_PHOTO = 2;
    public static final int TYPE_LINKS = 3;
    public static final int TYPE_PINNED = 4;

    public static final int DATE_ALL = 0;
    public static final int DATE_TODAY = 1;
    public static final int DATE_7D = 2;
    public static final int DATE_30D = 3;

    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)(https?://|www\\.|t\\.me/|youtu\\.be/|github\\.com/|\\b[a-z0-9-]+\\.(com|ru|org|net|io|dev|me|gg|kg|uz|kz|ua)/)");

    private static volatile int activeType = TYPE_ALL;
    private static volatile int activeDate = DATE_ALL;

    private ClipboardFilterBar() {
    }

    /** Replaced with {@code return true} by ClipboardGridPatch when Clipboard grid layout patch is included. */
    public static boolean isPatchEnabled() {
        return false;
    }

    public static boolean isFilterActive() {
        return activeType != TYPE_ALL || activeDate != DATE_ALL;
    }

    /**
     * Customizes SwiftKey's clipboard item context menu according to ModSettings:
     * toggles Paste / Pin / Delete visibility, switches Web Search to Google / Yandex / DDG / Bing,
     * and injects native-styled Share and Read Aloud (TTS) actions.
     */
    public static void bindShareAction(Object controller, Object item) {
        if (controller == null || item == null) return;
        try {
            Object binding = getFieldObj(controller, "t");
            if (binding == null) return;
            Object rawSearchBtn = getFieldObj(binding, "a");
            Object rawModal = getFieldObj(binding, "d");
            if (!(rawSearchBtn instanceof TextView)) return;
            TextView searchBtn = (TextView) rawSearchBtn;
            View modalDialog = rawModal instanceof View ? (View) rawModal : null;
            Context ctx = searchBtn.getContext();
            float d = ctx.getResources().getDisplayMetrics().density;

            String text = getFieldObj(item, "a") instanceof String ? (String) getFieldObj(item, "a") : null;
            boolean hasText = text != null && !text.isEmpty();
            Object imgData = getFieldObj(item, "c");
            Uri imageUri = extractImageUri(imgData);
            boolean canShare = hasText || imageUri != null;

            // 1. Toggle native Paste / Pin / Delete buttons
            if (modalDialog != null) {
                setViewVisibleByName(modalDialog, ctx, "clipboard_action_paste", ModSettings.clipboardMenuPaste());
                setViewVisibleByName(modalDialog, ctx, "clipboard_action_pin", ModSettings.clipboardMenuPin());
                setViewVisibleByName(modalDialog, ctx, "clipboard_action_delete", ModSettings.clipboardMenuDelete());
            }

            // 2. Configure Web Search button (Google / Yandex / DuckDuckGo / Bing)
            if (ModSettings.clipboardMenuSearch() && hasText) {
                String engine = ModSettings.clipboardSearchEngine();
                String searchLabel;
                if ("yandex".equals(engine)) {
                    searchLabel = I18n.tr("Яндекс", "Yandex", "Yandex");
                } else if ("duckduckgo".equals(engine)) {
                    searchLabel = "DuckDuckGo";
                } else if ("bing".equals(engine)) {
                    searchLabel = "Bing";
                } else {
                    searchLabel = "Google";
                }
                searchBtn.setText(searchLabel);
                searchBtn.setMaxLines(1);
                searchBtn.setEllipsize(android.text.TextUtils.TruncateAt.END);
                setButtonIconSafe(searchBtn, new SearchIconDrawable(searchBtn.getCurrentTextColor(), d));
                searchBtn.setVisibility(View.VISIBLE);
                final String queryText = text;
                searchBtn.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (modalDialog != null) modalDialog.setVisibility(View.GONE);
                    launchWebSearch(v.getContext(), engine, queryText);
                });
            } else {
                searchBtn.setVisibility(View.GONE);
            }

            // 3. Inject custom Share & TTS rows into the menu LinearLayoutCompat
            ViewParent menuParent = searchBtn.getParent();
            if (menuParent instanceof ViewGroup) {
                ViewGroup menuContainer = (ViewGroup) menuParent;
                int searchIdx = menuContainer.indexOfChild(searchBtn);

                TextView shareRow = ensureMenuRow(menuContainer, searchBtn, "morphe_clip_menu_share", searchIdx);
                if (ModSettings.clipboardMenuShare() && canShare) {
                    shareRow.setText(I18n.tr("Поделиться", "Share", "Compartir"));
                    setCompoundStartIcon(shareRow, new ShareIconDrawable(shareRow.getCurrentTextColor(), d), d);
                    shareRow.setVisibility(View.VISIBLE);
                    shareRow.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        if (modalDialog != null) modalDialog.setVisibility(View.GONE);
                        launchShareSheet(v.getContext(), text, imageUri);
                    });
                } else {
                    shareRow.setVisibility(View.GONE);
                }

                int ttsInsertIdx = menuContainer.indexOfChild(shareRow) + 1;
                TextView ttsRow = ensureMenuRow(menuContainer, searchBtn, "morphe_clip_menu_tts", ttsInsertIdx);
                if (TtsBridge.isPatchEnabled() && ModSettings.clipboardMenuTts() && hasText) {
                    ttsRow.setText(I18n.tr("Озвучить", "Speak", "Leer"));
                    setCompoundStartIcon(ttsRow, new SpeakerIconDrawable(ttsRow.getCurrentTextColor(), d), d);
                    ttsRow.setVisibility(View.VISIBLE);
                    final String speakPayload = text;
                    ttsRow.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        if (modalDialog != null) modalDialog.setVisibility(View.GONE);
                        try {
                            TtsBridge.speakText(v.getContext(), speakPayload);
                        } catch (Throwable t) {
                            Log.w(TAG, "TTS speakText failed", t);
                        }
                    });
                } else {
                    ttsRow.setVisibility(View.GONE);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "bindShareAction failed", t);
        }
    }

    private static void setViewVisibleByName(View root, Context ctx, String resName, boolean visible) {
        try {
            int id = ctx.getResources().getIdentifier(resName, "id", ctx.getPackageName());
            if (id == 0) {
                id = ctx.getResources().getIdentifier(resName, "id", "com.touchtype.swiftkey.beta");
            }
            if (id != 0) {
                View v = root.findViewById(id);
                if (v != null && !visible) {
                    v.setVisibility(View.GONE);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void setButtonIconSafe(TextView btn, Drawable icon) {
        try {
            Method setIcon = btn.getClass().getMethod("setIcon", Drawable.class);
            setIcon.invoke(btn, icon);
        } catch (Throwable ignored) {
        }
    }

    private static TextView ensureMenuRow(ViewGroup container, TextView templateBtn, String tag, int insertIdx) {
        View existing = container.findViewWithTag(tag);
        if (existing instanceof TextView) {
            TextView tv = (TextView) existing;
            tv.setTextColor(templateBtn.getCurrentTextColor());
            return tv;
        }
        Context ctx = templateBtn.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        TextView tv = new TextView(ctx);
        tv.setTag(tag);
        tv.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        tv.setMaxLines(2);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        tv.setTextColor(templateBtn.getCurrentTextColor());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, templateBtn.getTextSize());
        tv.setTypeface(templateBtn.getTypeface());
        int padStart = templateBtn.getPaddingStart() > 0 ? templateBtn.getPaddingStart() : dp(d, 16);
        int padEnd = templateBtn.getPaddingEnd() > 0 ? templateBtn.getPaddingEnd() : dp(d, 16);
        tv.setPaddingRelative(padStart, dp(d, 9), padEnd, dp(d, 9));
        tv.setMinHeight(dp(d, 40));
        TypedValue ripple = new TypedValue();
        if (ctx.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            tv.setBackgroundResource(ripple.resourceId);
        }
        tv.setClickable(true);
        tv.setFocusable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        int safeIdx = Math.max(0, Math.min(insertIdx, container.getChildCount()));
        container.addView(tv, safeIdx, lp);
        return tv;
    }

    private static void setCompoundStartIcon(TextView tv, Drawable icon, float d) {
        int sz = dp(d, 20);
        icon.setBounds(0, 0, sz, sz);
        tv.setCompoundDrawablesRelative(icon, null, null, null);
        tv.setCompoundDrawablePadding(dp(d, 12));
    }

    private static void launchWebSearch(Context ctx, String engine, String query) {
        if (ctx == null || query == null || query.isEmpty()) return;
        try {
            String trimmed = query.length() > 500 ? query.substring(0, 500) : query;
            String encoded = Uri.encode(trimmed);
            String url;
            if ("yandex".equals(engine)) {
                url = "https://ya.ru/search/?text=" + encoded;
            } else if ("duckduckgo".equals(engine)) {
                url = "https://duckduckgo.com/?q=" + encoded;
            } else if ("bing".equals(engine)) {
                url = "https://www.bing.com/search?q=" + encoded;
            } else {
                url = "https://www.google.com/search?q=" + encoded;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "launchWebSearch failed", t);
        }
    }

    private static final class SearchIconDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int sizePx;

        SearchIconDrawable(int color, float d) {
            this.sizePx = dp(d, 20);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1.5f, 1.8f * d));
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width() > 0 ? getBounds().width() : sizePx;
            float h = getBounds().height() > 0 ? getBounds().height() : sizePx;
            float x0 = getBounds().left;
            float y0 = getBounds().top;
            float cx = x0 + w * 0.43f, cy = y0 + h * 0.43f, r = w * 0.27f;
            c.drawCircle(cx, cy, r, paint);
            c.drawLine(cx + r * 0.72f, cy + r * 0.72f, x0 + w * 0.84f, y0 + h * 0.84f, paint);
        }

        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class SpeakerIconDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int sizePx;

        SpeakerIconDrawable(int color, float d) {
            this.sizePx = dp(d, 20);
            paint.setColor(color);
            paint.setStrokeWidth(Math.max(1.5f, 1.7f * d));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width() > 0 ? getBounds().width() : sizePx;
            float h = getBounds().height() > 0 ? getBounds().height() : sizePx;
            float x0 = getBounds().left;
            float y0 = getBounds().top;
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(x0 + w * 0.16f, y0 + h * 0.38f);
            p.lineTo(x0 + w * 0.34f, y0 + h * 0.38f);
            p.lineTo(x0 + w * 0.56f, y0 + h * 0.20f);
            p.lineTo(x0 + w * 0.56f, y0 + h * 0.80f);
            p.lineTo(x0 + w * 0.34f, y0 + h * 0.62f);
            p.lineTo(x0 + w * 0.16f, y0 + h * 0.62f);
            p.close();
            paint.setStyle(Paint.Style.FILL);
            c.drawPath(p, paint);
            paint.setStyle(Paint.Style.STROKE);
            android.graphics.RectF arc1 = new android.graphics.RectF(
                    x0 + w * 0.50f, y0 + h * 0.34f, x0 + w * 0.72f, y0 + h * 0.66f);
            c.drawArc(arc1, -55f, 110f, false, paint);
            android.graphics.RectF arc2 = new android.graphics.RectF(
                    x0 + w * 0.56f, y0 + h * 0.22f, x0 + w * 0.86f, y0 + h * 0.78f);
            c.drawArc(arc2, -55f, 110f, false, paint);
        }

        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static Uri extractImageUri(Object imgData) {
        if (imgData == null) return null;
        try {
            for (Field f : imgData.getClass().getDeclaredFields()) {
                f.setAccessible(true);
                Object val = f.get(imgData);
                if (val instanceof Uri) return (Uri) val;
                if (val instanceof String) {
                    String s = (String) val;
                    if (s.startsWith("content://") || s.startsWith("file://")) {
                        return Uri.parse(s);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void launchShareSheet(Context ctx, String text, Uri imageUri) {
        if (ctx == null) return;
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            if (imageUri != null) {
                send.setType("image/*");
                send.putExtra(Intent.EXTRA_STREAM, imageUri);
                send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                if (text != null && !text.isEmpty()) {
                    send.putExtra(Intent.EXTRA_TEXT, text);
                }
            } else {
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_TEXT, text);
            }
            Intent chooser = Intent.createChooser(send, I18n.tr("Поделиться", "Share", "Compartir"));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (imageUri != null) {
                chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
            ctx.startActivity(chooser);
        } catch (Throwable t) {
            Log.w(TAG, "launchShareSheet failed", t);
        }
    }

    private static final class ShareIconDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int sizePx;

        ShareIconDrawable(int color, float d) {
            this.sizePx = dp(d, 20);
            paint.setColor(color);
            paint.setStrokeWidth(Math.max(1.5f, 1.7f * d));
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width() > 0 ? getBounds().width() : sizePx;
            float h = getBounds().height() > 0 ? getBounds().height() : sizePx;
            float x0 = getBounds().left;
            float y0 = getBounds().top;
            float r = w * 0.13f;
            float lx = x0 + w * 0.24f, ly = y0 + h * 0.50f;
            float rx = x0 + w * 0.74f, ty = y0 + h * 0.22f, by = y0 + h * 0.78f;
            paint.setStyle(Paint.Style.STROKE);
            c.drawLine(lx, ly, rx, ty, paint);
            c.drawLine(lx, ly, rx, by, paint);
            paint.setStyle(Paint.Style.FILL);
            c.drawCircle(lx, ly, r, paint);
            c.drawCircle(rx, ty, r, paint);
            c.drawCircle(rx, by, r, paint);
        }

        @Override
        public int getIntrinsicWidth() {
            return sizePx;
        }

        @Override
        public int getIntrinsicHeight() {
            return sizePx;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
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
                if (existing != null && existing.getTag(TAG_HOLDER) instanceof BarHolder) {
                    BarHolder h = (BarHolder) existing.getTag(TAG_HOLDER);
                    h.hideConfirm();
                    h.updateEmptyState(false);
                }
                if (isFilterActive()) {
                    activeType = TYPE_ALL;
                    activeDate = DATE_ALL;
                    applyFilter(adapter, null);
                }
                installRvHooks(rv, null);
                return;
            }

            boolean justWrapped = false;
            BarHolder holder;
            if (existing != null && existing.getTag(TAG_HOLDER) instanceof BarHolder) {
                holder = (BarHolder) existing.getTag(TAG_HOLDER);
                holder.controller = controller;
                holder.adapter = adapter;
                holder.rv = rv;
                existing.setVisibility(View.VISIBLE);
            } else {
                holder = buildAndInsertBar(container, rv, controller, adapter);
                if (holder == null) return;
                justWrapped = true;
            }

            syncAdapterLayoutState(rv, adapter);
            installRvHooks(rv, holder);
            logImageDiagnostics(rv.getContext(), adapter);
            if (isFilterActive()) {
                int matched = applyFilter(adapter, holder);
                holder.refreshAll(matched);
            } else {
                List<?> source = extractSourceList(adapter);
                holder.lastFingerprint = computeSourceFingerprint(source);
                holder.updateEmptyState(false);
                holder.refreshAll(source != null ? source.size() : 0);
                // After wrapping RecyclerView or changing grid columns, rebind once attached so
                // Fresco SwiftKeyDraweeViews re-submit cleanly with fresh aspect-ratio heights.
                if (justWrapped) {
                    final Object ad = adapter;
                    rv.post(() -> notifyAdapterChanged(ad));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "attachToController failed", t);
        }
    }

    private static BarHolder buildAndInsertBar(ViewGroup container, View rv, Object controller, Object adapter) {
        Context ctx = rv.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setTag(BAR_TAG);
        hsv.setId(View.generateViewId());
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hsv.setClipToPadding(false);
        hsv.setPadding(dp(d, 10), dp(d, 4), dp(d, 10), dp(d, 6));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        hsv.addView(row, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Inline confirmation strip for "Clear unpinned" (safe inside IME window)
        LinearLayout confirmBar = new LinearLayout(ctx);
        confirmBar.setOrientation(LinearLayout.HORIZONTAL);
        confirmBar.setGravity(Gravity.CENTER_VERTICAL);
        confirmBar.setPadding(dp(d, 12), dp(d, 6), dp(d, 12), dp(d, 6));
        confirmBar.setVisibility(View.GONE);

        // Empty-state view when active filter yields 0 items
        LinearLayout emptyView = new LinearLayout(ctx);
        emptyView.setOrientation(LinearLayout.VERTICAL);
        emptyView.setGravity(Gravity.CENTER_HORIZONTAL);
        emptyView.setPadding(dp(d, 16), dp(d, 24), dp(d, 16), dp(d, 20));
        emptyView.setVisibility(View.GONE);

        BarHolder holder = new BarHolder(ctx, d, hsv, row, confirmBar, emptyView, rv, controller, adapter);
        hsv.setTag(TAG_HOLDER, holder);

        // Wrap RecyclerView in a vertical LinearLayout that inherits rv's exact ConstraintLayout.LayoutParams
        // (R8-proof: avoids reflecting obfuscated ConstraintLayout.LayoutParams fields and guarantees
        // the filter bar always sits cleanly below the "Syncing ON" header without overlapping it).
        int idx = container.indexOfChild(rv);
        ViewGroup.LayoutParams origLp = rv.getLayoutParams();
        LinearLayout wrapper = new LinearLayout(ctx);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        container.removeView(rv);
        wrapper.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrapper.addView(confirmBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrapper.addView(emptyView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        wrapper.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        if (origLp != null) {
            container.addView(wrapper, Math.max(0, idx), origLp);
        } else {
            container.addView(wrapper, Math.max(0, idx));
        }
        return holder;
    }

    private static void installRvHooks(View rv, BarHolder holder) {
        if (rv instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) rv;
            // Re-tune currently attached children right away when columns change
            float d = rv.getContext().getResources().getDisplayMetrics().density;
            boolean compactGrid = isCompactGridActive(rv);
            for (int i = 0; i < vg.getChildCount(); i++) {
                tuneCardDensity(vg.getChildAt(i), compactGrid, d);
            }
            if (!Boolean.TRUE.equals(rv.getTag(TAG_RV_HOOKED))) {
                rv.setTag(TAG_RV_HOOKED, Boolean.TRUE);
                vg.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(View parent, View child) {
                        try {
                            tuneCardDensity(child, isCompactGridActive(parent),
                                    parent.getContext().getResources().getDisplayMetrics().density);
                        } catch (Throwable ignored) {
                        }
                    }

                    @Override
                    public void onChildViewRemoved(View parent, View child) {
                    }
                });
                rv.setOnTouchListener((v, ev) -> {
                    if (isFilterActive() && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        v.postDelayed(() -> {
                            try {
                                if (!isFilterActive()) return;
                                ViewParent p = v.getParent();
                                if (!(p instanceof ViewGroup)) return;
                                View bar = ((ViewGroup) p).findViewWithTag(BAR_TAG);
                                if (bar == null || !(bar.getTag(TAG_HOLDER) instanceof BarHolder)) return;
                                BarHolder h = (BarHolder) bar.getTag(TAG_HOLDER);
                                List<?> source = extractSourceList(h.adapter);
                                long fp = computeSourceFingerprint(source);
                                if (fp != h.lastFingerprint) {
                                    int matched = applyFilter(h.adapter, h);
                                    h.refreshAll(matched);
                                }
                            } catch (Throwable ignored) {
                            }
                        }, 180L);
                    }
                    return false;
                });
            }
        }
    }

    private static boolean isCompactGridActive(View rv) {
        int prefCols = ModSettings.clipboardGridColumns();
        if (prefCols >= 2) return true;
        if (prefCols == 1) return false;
        try {
            Method m = rv.getClass().getMethod("getSpanCount");
            Object res = m.invoke(rv);
            if (res instanceof Integer) return ((Integer) res) >= 2;
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Tightens outer padding and overflow ImageButton footprint in 2-3 column grid so text has more horizontal room. */
    private static void tuneCardDensity(View cardRoot, boolean compact, float d) {
        if (cardRoot == null) return;
        int outerPad = compact ? dp(d, 3) : dp(d, 6);
        cardRoot.setPadding(outerPad, outerPad, outerPad, outerPad);
        if (cardRoot instanceof ViewGroup) {
            tuneCardChildren((ViewGroup) cardRoot, compact, d, 0);
        }
    }

    private static void tuneCardChildren(ViewGroup vg, boolean compact, float d, int depth) {
        if (depth > 5) return;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child instanceof ImageButton) {
                ViewGroup.LayoutParams lp = child.getLayoutParams();
                if (lp != null) {
                    int target = compact ? dp(d, 28) : ViewGroup.LayoutParams.WRAP_CONTENT;
                    if (lp.width != target || lp.height != target) {
                        lp.width = target;
                        lp.height = target;
                        child.setLayoutParams(lp);
                    }
                }
                int p = compact ? dp(d, 4) : dp(d, 8);
                child.setPadding(p, p, p, p);
            } else if (child instanceof TextView) {
                TextView tv = (TextView) child;
                if (compact) {
                    tv.setMaxLines(4);
                }
            } else if (child instanceof ViewGroup) {
                tuneCardChildren((ViewGroup) child, compact, d, depth + 1);
            }
        }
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
                if (holder != null) holder.updateEmptyState(false);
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
            if (holder != null) holder.updateEmptyState(filtered.isEmpty());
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

    static boolean isLinkText(String text) {
        return text != null && !text.isEmpty() && URL_PATTERN.matcher(text).find();
    }

    private static boolean matchesFilter(Object item, int typeMode, long cutoffMs) {
        boolean hasImage = getFieldObj(item, "c") != null;
        String text = (String) getFieldObj(item, "a");
        boolean isPinned = getFieldBool(item, "h");
        long timeMs = getFieldLong(item, "g");

        if (!hasImage && (text == null || text.isEmpty())) {
            return false;
        }
        if (typeMode == TYPE_TEXT && hasImage) return false;
        if (typeMode == TYPE_PHOTO && !hasImage) return false;
        if (typeMode == TYPE_LINKS && (hasImage || !isLinkText(text))) return false;
        if (typeMode == TYPE_PINNED && !isPinned) return false;
        if (cutoffMs > 0L && timeMs > 0L && timeMs < cutoffMs) return false;
        return true;
    }

    private static int countUnpinned(Object adapter) {
        List<?> source = extractSourceList(adapter);
        if (source == null) return 0;
        int n = 0;
        for (Object item : source) {
            if (item == null) continue;
            boolean hasContent = getFieldObj(item, "c") != null
                    || (getFieldObj(item, "a") instanceof String && !((String) getFieldObj(item, "a")).isEmpty());
            if (hasContent && !getFieldBool(item, "h")) n++;
        }
        return n;
    }

    private static int deleteAllUnpinned(Object adapter) {
        if (adapter == null) return 0;
        try {
            Object model = getFieldObj(adapter, "f"); // Lx90/o;
            Object sourceEnum = getFieldObj(adapter, "g"); // Lsz/p0;
            List<?> source = extractSourceList(adapter);
            if (model == null || sourceEnum == null || source == null) return 0;

            ArrayList<Long> idsToDelete = new ArrayList<>();
            for (Object item : source) {
                if (item == null) continue;
                boolean hasContent = getFieldObj(item, "c") != null
                        || (getFieldObj(item, "a") instanceof String && !((String) getFieldObj(item, "a")).isEmpty());
                if (hasContent && !getFieldBool(item, "h")) {
                    idsToDelete.add(getFieldLong(item, "i"));
                }
            }
            if (idsToDelete.isEmpty()) return 0;

            Method delMethod = model.getClass().getMethod("h", long.class, sourceEnum.getClass());
            for (long id : idsToDelete) {
                delMethod.invoke(model, id, sourceEnum);
            }
            return idsToDelete.size();
        } catch (Throwable t) {
            Log.w(TAG, "deleteAllUnpinned failed", t);
            return 0;
        }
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

    private static List<?> extractSourceList(Object adapter) {
        try {
            Object model = getFieldObj(adapter, "f");
            if (model == null) return null;
            Object loader = getFieldObj(model, "e");
            if (loader == null) return null;
            Object store = getFieldObj(loader, "c");
            if (store == null) return null;
            Object list = getFieldObj(store, "a");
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

    /** Keeps adapter's cached LayoutManager field (s) in sync and clears stale imageHeights (r) on column change. */
    private static void syncAdapterLayoutState(View rv, Object adapter) {
        if (rv == null || adapter == null) return;
        try {
            Method getLm = rv.getClass().getMethod("getLayoutManager");
            Object lm = getLm.invoke(rv);
            if (lm != null) {
                Field sField = adapter.getClass().getDeclaredField("s");
                sField.setAccessible(true);
                Object prevLm = sField.get(adapter);
                if (prevLm != lm) {
                    sField.set(adapter, lm);
                    clearCachedImageHeights(adapter);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void clearCachedImageHeights(Object adapter) {
        try {
            Field rField = adapter.getClass().getDeclaredField("r");
            rField.setAccessible(true);
            Object map = rField.get(adapter);
            if (map instanceof java.util.Map) {
                ((java.util.Map<?, ?>) map).clear();
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isImageClipReadable(Context ctx, Object item) {
        if (ctx == null || item == null) return true;
        Object img = getFieldObj(item, "c");
        if (img == null) return true;
        Uri uri = extractImageUri(img);
        if (uri == null) return false;
        if ("file".equals(uri.getScheme())) {
            String path = uri.getPath();
            if (path == null) return false;
            java.io.File f = new java.io.File(path);
            return f.isFile() && f.length() > 0;
        }
        try (java.io.InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            return is != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int countBrokenImages(Context ctx, Object adapter) {
        List<?> source = extractSourceList(adapter);
        if (source == null || ctx == null) return 0;
        int broken = 0;
        for (Object item : source) {
            if (item == null) continue;
            if (getFieldObj(item, "c") == null) continue;
            if (!isImageClipReadable(ctx, item)) broken++;
        }
        return broken;
    }

    private static int deleteBrokenImages(Context ctx, Object adapter) {
        if (ctx == null || adapter == null) return 0;
        try {
            Object model = getFieldObj(adapter, "f");
            Object sourceEnum = getFieldObj(adapter, "g");
            List<?> source = extractSourceList(adapter);
            if (model == null || sourceEnum == null || source == null) return 0;

            ArrayList<Long> idsToDelete = new ArrayList<>();
            for (Object item : source) {
                if (item == null) continue;
                if (getFieldObj(item, "c") == null) continue;
                if (!isImageClipReadable(ctx, item)) {
                    idsToDelete.add(getFieldLong(item, "i"));
                }
            }
            if (idsToDelete.isEmpty()) return 0;

            Method delMethod = model.getClass().getMethod("h", long.class, sourceEnum.getClass());
            for (long id : idsToDelete) {
                delMethod.invoke(model, id, sourceEnum);
            }
            clearCachedImageHeights(adapter);
            Log.i(TAG, "Cleaned up " + idsToDelete.size() + " broken clipboard image entries");
            return idsToDelete.size();
        } catch (Throwable t) {
            Log.w(TAG, "deleteBrokenImages failed", t);
            return 0;
        }
    }

    private static void logImageDiagnostics(Context ctx, Object adapter) {
        try {
            List<?> source = extractSourceList(adapter);
            if (source == null || ctx == null) return;
            int totalImg = 0, readable = 0, missing = 0;
            String sampleMissing = null;
            for (Object item : source) {
                if (item == null) continue;
                Object img = getFieldObj(item, "c");
                if (img == null) continue;
                totalImg++;
                if (isImageClipReadable(ctx, item)) {
                    readable++;
                } else {
                    missing++;
                    Uri uri = extractImageUri(img);
                    if (sampleMissing == null && uri != null) sampleMissing = uri.toString();
                }
            }
            if (totalImg > 0) {
                Log.i(TAG, "Clipboard images: total=" + totalImg + " readable=" + readable
                        + " missing=" + missing + (sampleMissing != null ? " sampleMissing=" + sampleMissing : ""));
            }
        } catch (Throwable ignored) {
        }
    }

    private static void invokeControllerLayoutRefresh(Object controller) {
        if (controller == null) return;
        try {
            Object adapter = findAdapter(controller);
            if (adapter != null) {
                clearCachedImageHeights(adapter);
            }
            Method m = controller.getClass().getMethod("n");
            m.invoke(controller);
            if (adapter != null) {
                notifyAdapterChanged(adapter);
            }
        } catch (Throwable t) {
            Log.w(TAG, "invokeControllerLayoutRefresh failed", t);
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
        final LinearLayout confirmBar;
        final LinearLayout emptyView;
        final TextView[] typeChips = new TextView[5];
        final TextView dateChip;
        final TextView resetChip;
        final TextView gridChip;
        final TextView clearChip;
        final TextView brokenChip;
        final TextView confirmLabel;
        final TextView confirmYesBtn;
        final TextView confirmCancelBtn;
        final TextView emptyTitle;
        final TextView emptyResetBtn;
        View rv;
        Object controller;
        Object adapter;
        long lastFingerprint = -1L;
        boolean confirmModeBroken = false;

        BarHolder(
                Context ctx,
                float d,
                HorizontalScrollView bar,
                LinearLayout row,
                LinearLayout confirmBar,
                LinearLayout emptyView,
                View rv,
                Object controller,
                Object adapter) {
            this.ctx = ctx;
            this.d = d;
            this.bar = bar;
            this.confirmBar = confirmBar;
            this.emptyView = emptyView;
            this.rv = rv;
            this.controller = controller;
            this.adapter = adapter;

            final int[] types = {TYPE_ALL, TYPE_TEXT, TYPE_PHOTO, TYPE_LINKS, TYPE_PINNED};
            for (int i = 0; i < types.length; i++) {
                final int tVal = types[i];
                TextView chip = makeChip(ctx, d);
                chip.setOnClickListener(v -> {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    hideConfirm();
                    activeType = tVal;
                    int matched = applyFilter(this.adapter, this);
                    refreshAll(matched);
                });
                typeChips[i] = chip;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30));
                if (i > 0) lp.leftMargin = dp(d, 6);
                row.addView(chip, lp);
            }

            row.addView(makeDivider(ctx, d));

            dateChip = makeChip(ctx, d);
            dateChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                hideConfirm();
                activeDate = (activeDate + 1) % 4;
                int matched = applyFilter(this.adapter, this);
                refreshAll(matched);
            });
            row.addView(dateChip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30)));

            resetChip = makeChip(ctx, d);
            resetChip.setText("✕");
            resetChip.setPadding(dp(d, 9), 0, dp(d, 9), 0);
            resetChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                resetFilters();
            });
            LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30));
            resetLp.leftMargin = dp(d, 6);
            row.addView(resetChip, resetLp);

            row.addView(makeDivider(ctx, d));

            // Inline 1/2/3/Auto grid switcher
            gridChip = makeChip(ctx, d);
            gridChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                hideConfirm();
                int cur = ModSettings.clipboardGridColumns();
                int next = (cur + 1) % 4;
                ModSettings.preferences(ctx).edit()
                        .putInt(ModSettings.CLIPBOARD_GRID_COLUMNS, next)
                        .apply();
                invokeControllerLayoutRefresh(this.controller);
            });
            row.addView(gridChip, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30)));

            // Clear unpinned button (listener wired below after confirmBar views are initialized)
            clearChip = makeChip(ctx, d);
            clearChip.setText("🗑");
            clearChip.setPadding(dp(d, 9), 0, dp(d, 9), 0);
            LinearLayout.LayoutParams clrLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30));
            clrLp.leftMargin = dp(d, 6);
            row.addView(clearChip, clrLp);

            // Cleanup broken/missing image entries chip (only visible when missing files exist on disk)
            brokenChip = makeChip(ctx, d);
            brokenChip.setVisibility(View.GONE);
            LinearLayout.LayoutParams brkLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30));
            brkLp.leftMargin = dp(d, 6);
            row.addView(brokenChip, brkLp);

            // Build inline confirmation strip
            confirmLabel = new TextView(ctx);
            confirmLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            confirmLabel.setTypeface(Typeface.DEFAULT_BOLD);
            confirmLabel.setSingleLine(true);
            confirmBar.addView(confirmLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            confirmYesBtn = makeChip(ctx, d);
            confirmYesBtn.setText(I18n.tr("Удалить", "Clear", "Borrar"));
            confirmYesBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                boolean cleanBroken = confirmModeBroken;
                hideConfirm();
                if (cleanBroken) {
                    deleteBrokenImages(ctx, this.adapter);
                } else {
                    deleteAllUnpinned(this.adapter);
                }
                int matched = applyFilter(this.adapter, this);
                refreshAll(matched);
            });
            LinearLayout.LayoutParams yesLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 28));
            yesLp.leftMargin = dp(d, 8);
            confirmBar.addView(confirmYesBtn, yesLp);

            confirmCancelBtn = makeChip(ctx, d);
            confirmCancelBtn.setText(I18n.tr("Отмена", "Cancel", "Cancelar"));
            confirmCancelBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                hideConfirm();
            });
            LinearLayout.LayoutParams canLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 28));
            canLp.leftMargin = dp(d, 6);
            confirmBar.addView(confirmCancelBtn, canLp);

            clearChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                confirmModeBroken = false;
                int unpinned = countUnpinned(this.adapter);
                if (unpinned <= 0) {
                    confirmLabel.setText(I18n.tr(
                            "Нет незакреплённых записей",
                            "No unpinned clips",
                            "No hay elementos sin fijar"));
                    confirmYesBtn.setVisibility(View.GONE);
                    confirmBar.setVisibility(View.VISIBLE);
                    confirmBar.postDelayed(this::hideConfirm, 1600L);
                } else {
                    confirmLabel.setText(I18n.tr(
                            "Очистить незакреплённые (" + unpinned + ")?",
                            "Clear unpinned (" + unpinned + ")?",
                            "¿Borrar sin fijar (" + unpinned + ")?"));
                    confirmYesBtn.setVisibility(View.VISIBLE);
                    confirmBar.setVisibility(View.VISIBLE);
                }
            });

            brokenChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                confirmModeBroken = true;
                int broken = countBrokenImages(ctx, this.adapter);
                if (broken <= 0) {
                    brokenChip.setVisibility(View.GONE);
                    hideConfirm();
                } else {
                    confirmLabel.setText(I18n.tr(
                            "Удалить битые фото (" + broken + ")?",
                            "Remove broken photos (" + broken + ")?",
                            "¿Eliminar fotos rotas (" + broken + ")?"));
                    confirmYesBtn.setVisibility(View.VISIBLE);
                    confirmBar.setVisibility(View.VISIBLE);
                }
            });

            // Build empty-state view
            emptyTitle = new TextView(ctx);
            emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            emptyTitle.setTypeface(Typeface.DEFAULT_BOLD);
            emptyTitle.setGravity(Gravity.CENTER);
            emptyView.addView(emptyTitle, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            emptyResetBtn = makeChip(ctx, d);
            emptyResetBtn.setText(I18n.tr("Сбросить фильтры", "Reset filters", "Restablecer filtros"));
            emptyResetBtn.setPadding(dp(d, 14), 0, dp(d, 14), 0);
            emptyResetBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                resetFilters();
            });
            LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 34));
            erLp.topMargin = dp(d, 10);
            emptyView.addView(emptyResetBtn, erLp);
        }

        private void resetFilters() {
            hideConfirm();
            activeType = TYPE_ALL;
            activeDate = DATE_ALL;
            int matched = applyFilter(this.adapter, this);
            refreshAll(matched);
        }

        void hideConfirm() {
            confirmBar.setVisibility(View.GONE);
        }

        void updateEmptyState(boolean isEmpty) {
            emptyView.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
            if (rv != null) {
                rv.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            }
            if (isEmpty) {
                emptyTitle.setText(I18n.tr(
                        "Нет записей по выбранному фильтру",
                        "No clips match this filter",
                        "No hay elementos para este filtro"));
            }
            // Hide SwiftKey's native "No saved clips" empty overlay (id/clipboard_panel_empty_layout)
            // while our filtered empty-state is shown, using scale=0 + alpha=0 + GONE.
            Runnable syncNativeEmpty = () -> {
                try {
                    View nativeEmpty = null;
                    ViewParent wp = bar.getParent();
                    ViewParent gp = wp != null ? wp.getParent() : null;
                    if (gp instanceof ViewGroup) {
                        ViewGroup root = (ViewGroup) gp;
                        int emptyId = ctx.getResources().getIdentifier(
                                "clipboard_panel_empty_layout", "id", ctx.getPackageName());
                        if (emptyId == 0) {
                            emptyId = ctx.getResources().getIdentifier(
                                    "clipboard_panel_empty_layout", "id", "com.touchtype.swiftkey.beta");
                        }
                        if (emptyId != 0) {
                            nativeEmpty = root.findViewById(emptyId);
                        }
                    }
                    if (nativeEmpty == null && rv != null) {
                        // Fallback: inspect AccessibilityEmptyRecyclerView superclass for the empty View field
                        Class<?> sup = rv.getClass().getSuperclass();
                        if (sup != null) {
                            for (Field f : sup.getDeclaredFields()) {
                                if (View.class.isAssignableFrom(f.getType())) {
                                    f.setAccessible(true);
                                    Object val = f.get(rv);
                                    if (val instanceof View && val != rv) {
                                        nativeEmpty = (View) val;
                                        break;
                                    }
                                }
                            }
                        }
                    }
                    if (nativeEmpty != null) {
                        nativeEmpty.setScaleX(isEmpty ? 0f : 1f);
                        nativeEmpty.setScaleY(isEmpty ? 0f : 1f);
                        nativeEmpty.setAlpha(isEmpty ? 0f : 1f);
                        if (isEmpty) nativeEmpty.setVisibility(View.GONE);
                    }
                } catch (Throwable ignored) {
                }
            };
            syncNativeEmpty.run();
            emptyView.post(syncNativeEmpty);
        }

        private static View makeDivider(Context ctx, float d) {
            View div = new View(ctx);
            div.setBackgroundColor(ModUiStyle.isDark(ctx) ? 0x33FFFFFF : 0x22000000);
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(dp(d, 1), dp(d, 16));
            divLp.leftMargin = dp(d, 7);
            divLp.rightMargin = dp(d, 7);
            div.setLayoutParams(divLp);
            return div;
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

        void refreshAll(int matchedCount) {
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
                    I18n.tr("Ссылки", "Links", "Enlaces"),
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

            resetChip.setVisibility(isFilterActive() ? View.VISIBLE : View.GONE);
            resetChip.setTextColor(idleFg);
            resetChip.setBackground(pillBg(idleBg, idleStroke, d));

            int cols = ModSettings.clipboardGridColumns();
            String gridLabel = cols == 0
                    ? I18n.tr("▦ Авто", "▦ Auto", "▦ Auto")
                    : ("▦ " + cols);
            gridChip.setText(gridLabel);
            gridChip.setTextColor(cols >= 2 ? activeFg : idleFg);
            gridChip.setBackground(pillBg(cols >= 2 ? accent : idleBg, cols >= 2 ? accent : idleStroke, d));

            clearChip.setTextColor(idleFg);
            clearChip.setBackground(pillBg(idleBg, idleStroke, d));

            int brokenCount = countBrokenImages(ctx, this.adapter);
            if (brokenCount > 0) {
                brokenChip.setVisibility(View.VISIBLE);
                brokenChip.setText(I18n.tr(
                        "⚠ Битые · " + brokenCount,
                        "⚠ Broken · " + brokenCount,
                        "⚠ Rotas · " + brokenCount));
                int warnBg = dark ? 0xFF3B2418 : 0xFFFEF3C7;
                int warnStroke = dark ? 0x66F59E0B : 0x66D97706;
                int warnFg = dark ? 0xFFFBBF24 : 0xFF92400E;
                brokenChip.setTextColor(warnFg);
                brokenChip.setBackground(pillBg(warnBg, warnStroke, d));
            } else {
                brokenChip.setVisibility(View.GONE);
            }

            confirmBar.setBackgroundColor(dark ? 0xFF1A2233 : 0xFFEAF0F9);
            confirmLabel.setTextColor(dark ? 0xFFF2F5FA : 0xFF141820);
            confirmYesBtn.setTextColor(Color.WHITE);
            confirmYesBtn.setBackground(pillBg(0xFFDC2626, 0xFFDC2626, d));
            confirmCancelBtn.setTextColor(idleFg);
            confirmCancelBtn.setBackground(pillBg(idleBg, idleStroke, d));

            emptyTitle.setTextColor(dark ? 0xFF9AA7B8 : 0xFF5A6678);
            emptyResetBtn.setTextColor(activeFg);
            emptyResetBtn.setBackground(pillBg(accent, accent, d));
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
