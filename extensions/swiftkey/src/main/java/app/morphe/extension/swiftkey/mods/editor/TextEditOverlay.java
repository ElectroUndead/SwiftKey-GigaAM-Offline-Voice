package app.morphe.extension.swiftkey.mods.editor;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.NinePatchDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModJournal;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;
import app.morphe.extension.swiftkey.mods.settings.ModsSettingsScreen;
import app.morphe.extension.swiftkey.mods.theme.ThemeStudioRuntime;
import app.morphe.extension.swiftkey.mods.tts.TtsBridge;

import java.lang.ref.WeakReference;
import java.util.List;

/**
 * Native 5x6 text editing overlay inspired by My Keyboard:
 * - Haptic feedback (KEYBOARD_TAP) + visible press highlight on every key
 * - Monochrome vector clipboard icon (no colored emoji)
 * - Direct InputConnection.setSelection(anchor, cursor) for <···> selection mode and line select
 *   so selection works reliably across Google Keep, Word, WPS Office, and all EditText fields.
 */
public final class TextEditOverlay {
    private static final String TAG = "SwiftKeyTextEdit";
    private static final String OVERLAY_TAG = "swiftkey_studio_text_edit_overlay";
    private static final String CELL_MENU_TAG = "swiftkey_studio_text_edit_cell_menu";
    private static final Object TOUCH_TOKEN = new Object();

    private static volatile boolean visible = false;
    private static volatile boolean selectMode = false;
    private static int selAnchor = -1;
    private static WeakReference<View> overlayRef = new WeakReference<>(null);
    private static WeakReference<View> selectBtnRef = new WeakReference<>(null);
    private static int swapSourceRow = -1;
    private static int swapSourceCol = -1;
    private static int lastPanelH = 0;
    private static int lastBottomInset = 0;

    // Spacebar swipe-down gesture tracking
    private static boolean trackingSwipe = false;
    private static float downX = 0f;
    private static float downY = 0f;
    private static final int[] TOUCH_LOC_BUF = new int[2];
    private static int[] cachedFrameIds;

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private TextEditOverlay() {}

    /**
     * Patched to return true by TextEditingPanelPatch when the Morphe patch is enabled.
     */
    public static boolean isPatchEnabled() {
        return false;
    }

    public static boolean isVisible() {
        View v = overlayRef.get();
        return visible && v != null && v.getParent() != null && v.getVisibility() == View.VISIBLE;
    }

    public static boolean handleWindowTouch(InputMethodService ims, Window win, MotionEvent ev) {
        if (ims == null || win == null || ev == null) return false;
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE && !trackingSwipe) {
            return false;
        }
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) && !trackingSwipe) {
            return false;
        }
        if (!isPatchEnabled() || !ModSettings.textEditPanel()) {
            trackingSwipe = false;
            return false;
        }
        if (isVisible()) {
            trackingSwipe = false;
            return false;
        }
        float density = ims.getResources().getDisplayMetrics().density;

        if (action == MotionEvent.ACTION_DOWN) {
            View inputArea = win.getDecorView().findViewById(android.R.id.inputArea);
            if (inputArea == null || inputArea.getWidth() <= 0 || inputArea.getHeight() <= 0) {
                trackingSwipe = false;
                return false;
            }
            View keyFrame = findKeyboardFrame(ims, inputArea);
            if (keyFrame != null && keyFrame.getWidth() > 0 && keyFrame.getHeight() > 0) {
                keyFrame.getLocationOnScreen(TOUCH_LOC_BUF);
                float rx = ev.getRawX() - TOUCH_LOC_BUF[0];
                float ry = ev.getRawY() - TOUCH_LOC_BUF[1];
                int w = keyFrame.getWidth();
                int h = keyFrame.getHeight();
                // keyFrame already sits above the 3-button / gesture nav bar on Android 15+;
                // subtracting navigationBars().bottom here shifts the spacebar hit zone up onto the ZXCV row.
                int bottomInset = keyFrame.getPaddingBottom();
                float kbdBottom = Math.max(0f, h - bottomInset);
                float spaceRowHeight = Math.max(44f * density, Math.min(116f * density, kbdBottom * 0.25f));
                float spaceTop = Math.max(kbdBottom - spaceRowHeight, kbdBottom * 0.75f);
                boolean inSpaceX = rx >= w * 0.34f && rx <= w * 0.66f;
                boolean inSpaceY = ry >= spaceTop && ry <= kbdBottom;
                if (inSpaceX && inSpaceY) {
                    trackingSwipe = true;
                    downX = ev.getRawX();
                    downY = ev.getRawY();
                } else {
                    trackingSwipe = false;
                }
                return false;
            }
            inputArea.getLocationOnScreen(TOUCH_LOC_BUF);
            float rx = ev.getRawX() - TOUCH_LOC_BUF[0];
            float ry = ev.getRawY() - TOUCH_LOC_BUF[1];
            int w = inputArea.getWidth();
            int h = inputArea.getHeight();
            int bottomInset = resolveBottomInset(inputArea);
            float kbdBottom = Math.max(0f, h - bottomInset);
            float spaceRowHeight = 56f * density;
            float spaceTop = Math.max(kbdBottom - spaceRowHeight, kbdBottom * 0.80f);
            boolean inSpaceX = rx >= w * 0.34f && rx <= w * 0.66f;
            boolean inSpaceY = ry >= spaceTop && ry <= kbdBottom;
            if (inSpaceX && inSpaceY) {
                trackingSwipe = true;
                downX = ev.getRawX();
                downY = ev.getRawY();
            } else {
                trackingSwipe = false;
            }
            return false;
        }

        if (trackingSwipe && action == MotionEvent.ACTION_MOVE) {
            float dx = ev.getRawX() - downX;
            float dy = ev.getRawY() - downY;
            float minDy = 26f * density;
            if (dy >= minDy && Math.abs(dy) > Math.abs(dx) * 1.6f) {
                trackingSwipe = false;
                MotionEvent cancel = MotionEvent.obtain(ev);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                try {
                    win.superDispatchTouchEvent(cancel);
                } catch (Throwable ignored) {
                } finally {
                    cancel.recycle();
                }
                show(ims);
                return true;
            }
            // Cancel quickly on upward or sideways gestures so Flow/cursor sliding never triggers panel
            if (dy < -16f * density || (Math.abs(dx) > 28f * density && Math.abs(dx) > Math.abs(dy) * 1.2f)) {
                trackingSwipe = false;
            }
            return false;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            trackingSwipe = false;
        }
        return false;
    }

    private static int resolveBottomInset(View view) {
        int inset = view.getPaddingBottom();
        try {
            WindowInsets wi = view.getRootWindowInsets();
            if (wi != null) {
                int navBottom = Build.VERSION.SDK_INT >= 30
                        ? wi.getInsets(WindowInsets.Type.navigationBars()).bottom
                        : wi.getSystemWindowInsetBottom();
                if (navBottom > inset) {
                    View rootView = view.getRootView();
                    if (rootView != null && rootView.getHeight() > 0 && view.getHeight() > 0) {
                        int[] rootLoc = new int[2];
                        int[] viewLoc = new int[2];
                        rootView.getLocationInWindow(rootLoc);
                        view.getLocationInWindow(viewLoc);
                        int viewBottomInRoot = (viewLoc[1] - rootLoc[1]) + view.getHeight();
                        int navTopInRoot = rootView.getHeight() - navBottom;
                        int actualOverlap = Math.max(0, viewBottomInRoot - navTopInRoot);
                        if (actualOverlap > inset) inset = actualOverlap;
                    } else {
                        inset = navBottom;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return Math.max(0, inset);
    }

    public static void show(InputMethodService ims) {
        if (ims == null) return;
        HANDLER.post(() -> {
            try {
                Dialog dlg = ims.getWindow();
                if (dlg == null || dlg.getWindow() == null) return;
                ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                if (inputArea == null) return;

                View existing = inputArea.findViewWithTag(OVERLAY_TAG);
                if (existing != null) {
                    inputArea.removeView(existing);
                }

                selectMode = false;
                selAnchor = -1;
                swapSourceRow = -1;
                swapSourceCol = -1;
                int panelH = computeKeyboardBodyHeight(ims, inputArea);
                int bottomInset = resolveBottomInset(inputArea);
                lastPanelH = panelH;
                lastBottomInset = bottomInset;
                dismissCellMenu(inputArea);
                EditorPalette pal = resolveEditorPaletteLive(ims, inputArea);
                View panel = buildPanel(ims, pal, panelH, bottomInset);
                panel.setTag(OVERLAY_TAG);
                panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {}
                    @Override public void onViewDetachedFromWindow(View v) {
                        HANDLER.removeCallbacksAndMessages(TOUCH_TOKEN);
                    }
                });

                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, panelH);
                lp.gravity = Gravity.BOTTOM;
                inputArea.addView(panel, lp);
                overlayRef = new WeakReference<>(panel);
                visible = true;
                Log.i(TAG, "TextEditOverlay shown (customizable 5x6, panelH=" + panelH
                        + ", inputH=" + inputArea.getHeight()
                        + ", bottomInset=" + bottomInset + ")");
            } catch (Throwable t) {
                Log.e(TAG, "Failed to show TextEditOverlay", t);
            }
        });
    }

    private static void rebuildPanelLive(InputMethodService ims) {
        if (ims == null) return;
        HANDLER.post(() -> {
            try {
                Dialog dlg = ims.getWindow();
                if (dlg == null || dlg.getWindow() == null) return;
                ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                if (inputArea == null) return;
                dismissCellMenu(inputArea);
                View existing = inputArea.findViewWithTag(OVERLAY_TAG);
                if (existing != null) inputArea.removeView(existing);
                int panelH = lastPanelH > 0 ? lastPanelH : computeKeyboardBodyHeight(ims, inputArea);
                int bottomInset = lastBottomInset >= 0 ? lastBottomInset : resolveBottomInset(inputArea);
                EditorPalette pal = resolveEditorPalette(ims, false);
                View panel = buildPanel(ims, pal, panelH, bottomInset);
                panel.setTag(OVERLAY_TAG);
                panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                    @Override public void onViewAttachedToWindow(View v) {}
                    @Override public void onViewDetachedFromWindow(View v) {
                        HANDLER.removeCallbacksAndMessages(TOUCH_TOKEN);
                    }
                });
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, panelH);
                lp.gravity = Gravity.BOTTOM;
                inputArea.addView(panel, lp);
                overlayRef = new WeakReference<>(panel);
                visible = true;
            } catch (Throwable t) {
                Log.e(TAG, "Failed to rebuild TextEditOverlay", t);
            }
        });
    }

    public static void hide(InputMethodService ims) {
        HANDLER.removeCallbacksAndMessages(TOUCH_TOKEN);
        HANDLER.post(() -> {
            visible = false;
            selectMode = false;
            selAnchor = -1;
            swapSourceRow = -1;
            swapSourceCol = -1;
            View v = overlayRef.get();
            if (v != null && v.getParent() instanceof ViewGroup) {
                ((ViewGroup) v.getParent()).removeView(v);
            }
            overlayRef = new WeakReference<>(null);
            selectBtnRef = new WeakReference<>(null);
            if (ims != null) {
                try {
                    Dialog dlg = ims.getWindow();
                    if (dlg != null && dlg.getWindow() != null) {
                        ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                        if (inputArea != null) {
                            View existing = inputArea.findViewWithTag(OVERLAY_TAG);
                            if (existing != null) inputArea.removeView(existing);
                            dismissCellMenu(inputArea);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    private static void dismissCellMenu(ViewGroup inputArea) {
        if (inputArea == null) return;
        View menu = inputArea.findViewWithTag(CELL_MENU_TAG);
        if (menu != null) inputArea.removeView(menu);
    }

    private static View findKeyboardFrame(InputMethodService ims, View inputArea) {
        if (ims == null || inputArea == null) return null;
        int[] ids = cachedFrameIds;
        if (ids == null) {
            String pkg = ims.getPackageName();
            String[] candidates = {"keyboard_frame", "keyboard_frame_keyboard_view", "keyboard_frame_flow_view"};
            ids = new int[candidates.length];
            for (int i = 0; i < candidates.length; i++) {
                try {
                    ids[i] = ims.getResources().getIdentifier(candidates[i], "id", pkg);
                } catch (Throwable ignored) {
                }
            }
            cachedFrameIds = ids;
        }
        for (int id : ids) {
            if (id != 0) {
                View v = inputArea.findViewById(id);
                if (v != null && v.getVisibility() == View.VISIBLE && v.getHeight() > 0 && v.getWidth() > 0) {
                    return v;
                }
            }
        }
        return null;
    }

    private static int computeKeyboardBodyHeight(InputMethodService ims, ViewGroup inputArea) {
        int fallback = dp(ims, 282);
        if (inputArea == null) return fallback;
        int inputH = inputArea.getHeight();
        if (inputH <= 0) return fallback;

        View keyFrame = findKeyboardFrame(ims, inputArea);
        if (keyFrame != null) {
            int[] rootLoc = new int[2];
            int[] kfLoc = new int[2];
            inputArea.getLocationOnScreen(rootLoc);
            keyFrame.getLocationOnScreen(kfLoc);
            int inputBottom = rootLoc[1] + inputH;
            int exactH = inputBottom - kfLoc[1];
            if (exactH >= dp(ims, 120) && exactH <= inputH) {
                Log.i(TAG, "computeKeyboardBodyHeight keyboard_frame=" + exactH
                        + " (kfH=" + keyFrame.getHeight() + ", inputH=" + inputH + ")");
                return exactH;
            }
        }
        return Math.min(fallback, inputH);
    }

    private static int currentIconSizePx = 0;
    private static int currentIconTopPadPx = 0;
    private static float currentLabelScale = 1f;
    private static final int SAMPLE_W = 96;
    private static final int SAMPLE_H = 48;
    private static volatile EditorPalette cachedPalette;
    private static volatile long cachedPaletteAtMs = 0L;

    /** Result of sampling colors directly from the rendered keyboard bitmap. */
    static final class SampledColors {
        final int surface;
        final int keyFill;
        final int navFill;
        final Integer accentCandidate;

        SampledColors(int surface, int keyFill, int navFill, Integer accentCandidate) {
            this.surface = surface;
            this.keyFill = keyFill;
            this.navFill = navFill;
            this.accentCandidate = accentCandidate;
        }
    }

    /** Resolved colors and real theme drawables for {@link TextEditOverlay}. */
    static final class EditorPalette {
        final String source;
        final boolean dark;
        final boolean seamless;
        final ThemeStudioRuntime.ThemePreviewAssets themeAssets;
        final int surface;
        final int keyFill;
        final int keyStroke;
        final int navFill;
        final int navStroke;
        final int spaceFill;
        final int spaceStroke;
        final int textColor;
        final int navTextColor;
        final int spaceTextColor;
        final int accentKeyTextColor;
        final int hintColor;
        final int navHintColor;
        final int spaceHintColor;
        final int accentKeyHintColor;
        final int accent;
        final int emptyStroke;
        final int emptyFg;

        EditorPalette(String source, boolean dark, boolean seamless,
                      ThemeStudioRuntime.ThemePreviewAssets themeAssets,
                      int surface, int keyFill, int keyStroke,
                      int navFill, int navStroke, int spaceFill, int spaceStroke,
                      int textColor, int navTextColor, int spaceTextColor, int accentKeyTextColor,
                      int hintColor, int navHintColor, int spaceHintColor, int accentKeyHintColor,
                      int accent, int emptyStroke, int emptyFg) {
            this.source = source != null ? source : "default";
            this.dark = dark;
            this.seamless = seamless;
            this.themeAssets = themeAssets;
            this.surface = surface;
            this.keyFill = keyFill;
            this.keyStroke = keyStroke;
            this.navFill = navFill;
            this.navStroke = navStroke;
            this.spaceFill = spaceFill;
            this.spaceStroke = spaceStroke;
            this.textColor = textColor;
            this.navTextColor = navTextColor;
            this.spaceTextColor = spaceTextColor;
            this.accentKeyTextColor = accentKeyTextColor;
            this.hintColor = hintColor;
            this.navHintColor = navHintColor;
            this.spaceHintColor = spaceHintColor;
            this.accentKeyHintColor = accentKeyHintColor;
            this.accent = accent;
            this.emptyStroke = emptyStroke;
            this.emptyFg = emptyFg;
        }

        boolean hasThemeSkin() {
            return themeAssets != null;
        }

        String summary() {
            return source
                    + " skin=" + (hasThemeSkin() ? "yes" : "no")
                    + " dark=" + dark
                    + " bg=" + hexRgb(surface)
                    + " key=" + hexRgb(keyFill)
                    + " nav=" + hexRgb(navFill)
                    + " text=" + hexRgb(textColor)
                    + " navText=" + hexRgb(navTextColor)
                    + " goText=" + hexRgb(accentKeyTextColor)
                    + " accent=" + hexRgb(accent);
        }
    }

    private static final int HIGH_CONTRAST_LIGHT_FG = 0xFFF1F5F9;
    private static final int HIGH_CONTRAST_DARK_FG = 0xFF141821;

    private static String hexRgb(int color) {
        return String.format(java.util.Locale.US, "#%06X", color & 0xFFFFFF);
    }

    private static boolean isDarkRgb(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return lum < 0.5;
    }

    private static double srgbToLinear(int channel) {
        double c = channel / 255.0;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    static double wcagRelativeLuminance(int rgb) {
        return 0.2126 * srgbToLinear(Color.red(rgb))
                + 0.7152 * srgbToLinear(Color.green(rgb))
                + 0.0722 * srgbToLinear(Color.blue(rgb));
    }

    static double wcagContrastRatio(int fgRgb, int bgRgb) {
        double l1 = wcagRelativeLuminance(fgRgb);
        double l2 = wcagRelativeLuminance(bgRgb);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    /**
     * Guarantees WCAG contrast {@code >= minRatio} for a key foreground color against its ACTUAL
     * rendered background RGB. Preserves authentic theme colors whenever contrast is already sufficient;
     * for chromatic colors (e.g. cyan/blue/red/purple) that fall below {@code minRatio}, shifts lightness
     * toward white or near-black just enough to meet {@code minRatio} while keeping the theme's hue.
     */
    static int ensureKeyForegroundContrast(Integer preferredFg, int actualKeyBgRgb, double minRatio) {
        int bg = actualKeyBgRgb | 0xFF000000;
        boolean preferLight = wcagContrastRatio(HIGH_CONTRAST_LIGHT_FG, bg)
                >= wcagContrastRatio(HIGH_CONTRAST_DARK_FG, bg);
        int fallback = preferLight ? HIGH_CONTRAST_LIGHT_FG : HIGH_CONTRAST_DARK_FG;
        if (preferredFg == null) {
            return fallback;
        }
        int cand = preferredFg | 0xFF000000;
        if (wcagContrastRatio(cand, bg) >= minRatio) {
            return cand;
        }
        float[] hsv = new float[3];
        Color.colorToHSV(cand, hsv);
        if (hsv[1] >= 0.16f) {
            int target = preferLight ? Color.WHITE : 0xFF0B0E14;
            for (int step = 1; step <= 14; step++) {
                float t = step / 15f;
                int r = Math.round(Color.red(cand) * (1f - t) + Color.red(target) * t);
                int g = Math.round(Color.green(cand) * (1f - t) + Color.green(target) * t);
                int b = Math.round(Color.blue(cand) * (1f - t) + Color.blue(target) * t);
                int shifted = Color.rgb(r, g, b);
                if (wcagContrastRatio(shifted, bg) >= minRatio) {
                    return shifted;
                }
            }
        }
        return fallback;
    }

    /**
     * Composites the real panel background and keycap drawable into a 96x64 sample bitmap (large enough
     * that xxxhdpi NinePatchDrawable bezels/shadows/glows never crush the stretchable center patch) and
     * computes the trimmed-mean RGB of the inner center 50% (where the icon/text sits).
     */
    public static Integer sampleDrawableCenterRgb(Drawable panelBg, Drawable keyBg, int fallbackBg) {
        if (panelBg == null && keyBg == null) return null;
        final int w = 96;
        final int h = 64;
        Bitmap bmp = null;
        try {
            bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.drawColor(fallbackBg | 0xFF000000);
            if (panelBg != null) {
                android.graphics.Rect saved = panelBg.copyBounds();
                panelBg.setBounds(0, 0, w, h);
                panelBg.draw(canvas);
                panelBg.setBounds(saved);
            }
            if (keyBg != null) {
                android.graphics.Rect saved = keyBg.copyBounds();
                keyBg.setBounds(0, 0, w, h);
                keyBg.draw(canvas);
                keyBg.setBounds(saved);
            }
            int x0 = w / 4, x1 = w - w / 4;
            int y0 = h / 4, y1 = h - h / 4;
            int cw = x1 - x0;
            int ch = y1 - y0;
            int[] raw = new int[cw * ch];
            bmp.getPixels(raw, 0, cw, x0, y0, cw, ch);
            // Subsample every 2nd pixel (24x16 = 384 samples) and take middle 50% trimmed mean by luminance.
            int sw = cw / 2;
            int sh = ch / 2;
            int n = sw * sh;
            Integer[] boxed = new Integer[n];
            int idx = 0;
            for (int y = 0; y < sh; y++) {
                int row = (y * 2) * cw;
                for (int x = 0; x < sw; x++) {
                    boxed[idx++] = raw[row + x * 2];
                }
            }
            java.util.Arrays.sort(boxed, (a, b) -> {
                int la = Color.red(a) * 299 + Color.green(a) * 587 + Color.blue(a) * 114;
                int lb = Color.red(b) * 299 + Color.green(b) * 587 + Color.blue(b) * 114;
                return Integer.compare(la, lb);
            });
            int lo = n / 4;
            int hi = n - n / 4;
            long sr = 0, sg = 0, sb = 0;
            int cnt = 0;
            for (int i = lo; i < hi; i++) {
                int c = boxed[i];
                sr += Color.red(c);
                sg += Color.green(c);
                sb += Color.blue(c);
                cnt++;
            }
            if (cnt <= 0) return null;
            return Color.rgb((int) (sr / cnt), (int) (sg / cnt), (int) (sb / cnt));
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    private static boolean isUsableAccent(int color, int surface) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        if (hsv[1] < 0.22f) return false;
        double diff = Math.abs(
                (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color))
                - (0.299 * Color.red(surface) + 0.587 * Color.green(surface) + 0.114 * Color.blue(surface)));
        return diff > 36.0;
    }

    private static int colorDistance(int a, int b) {
        return Math.abs(Color.red(a) - Color.red(b))
                + Math.abs(Color.green(a) - Color.green(b))
                + Math.abs(Color.blue(a) - Color.blue(b));
    }

    /**
     * Quantized 4-bit-per-channel color mode accumulator (4096 buckets).
     * Returns the exact mean RGB of the most populated color bucket in the region,
     * ignoring transparent pixels, so keycap glyphs and thin borders do not skew the fill color.
     */
    private static Integer dominantRegionColor(int[] pixels, int w, int h,
                                               int x0, int y0, int x1, int y1,
                                               boolean borderOnly) {
        int[] counts = new int[4096];
        long[] sumR = new long[4096];
        long[] sumG = new long[4096];
        long[] sumB = new long[4096];
        int totalOpaque = 0;

        int sx0 = Math.max(0, x0);
        int sy0 = Math.max(0, y0);
        int sx1 = Math.min(w, x1);
        int sy1 = Math.min(h, y1);
        int borderW = Math.max(2, w / 32);
        int borderH = Math.max(2, h / 16);
        int maxBorderY = (int) (h * 0.82f);

        for (int y = sy0; y < sy1; y++) {
            int rowOff = y * w;
            boolean yEdge = (y < borderH);
            if (borderOnly && y >= maxBorderY) continue;
            for (int x = sx0; x < sx1; x++) {
                if (borderOnly && !yEdge && x >= borderW && x < w - borderW) {
                    continue;
                }
                int px = pixels[rowOff + x];
                if (((px >>> 24) & 0xFF) < 128) continue;
                int r = (px >>> 16) & 0xFF;
                int g = (px >>> 8) & 0xFF;
                int b = px & 0xFF;
                int bucket = ((r >>> 4) << 8) | ((g >>> 4) << 4) | (b >>> 4);
                counts[bucket]++;
                sumR[bucket] += r;
                sumG[bucket] += g;
                sumB[bucket] += b;
                totalOpaque++;
            }
        }
        if (totalOpaque < 8) return null;

        int bestIdx = -1;
        int bestCount = 0;
        for (int i = 0; i < 4096; i++) {
            if (counts[i] > bestCount) {
                bestCount = counts[i];
                bestIdx = i;
            }
        }
        if (bestIdx < 0 || bestCount == 0) return null;
        int r = (int) (sumR[bestIdx] / bestCount);
        int g = (int) (sumG[bestIdx] / bestCount);
        int b = (int) (sumB[bestIdx] / bestCount);
        return Color.rgb(r, g, b);
    }

    /**
     * Finds the dominant chromatic (saturated) accent color across a pixel buffer — e.g. purple/blue
     * toolbar icons, candidate text, function-key labels, or a colored Enter/Go button.
     */
    static Integer dominantChromaticAccent(int[] pixels, int w, int h, int surface) {
        if (pixels == null || w <= 0 || h <= 0 || pixels.length < w * h) return null;
        int[] counts = new int[4096];
        long[] sumR = new long[4096];
        long[] sumG = new long[4096];
        long[] sumB = new long[4096];
        float[] hsv = new float[3];

        int total = w * h;
        for (int i = 0; i < total; i++) {
            int px = pixels[i];
            if (((px >>> 24) & 0xFF) < 128) continue;
            int r = (px >>> 16) & 0xFF;
            int g = (px >>> 8) & 0xFF;
            int b = px & 0xFF;
            Color.RGBToHSV(r, g, b, hsv);
            if (hsv[1] < 0.24f || hsv[2] < 0.28f) continue;
            int rgb = Color.rgb(r, g, b);
            if (colorDistance(rgb, surface) < 36) continue;
            int bucket = ((r >>> 4) << 8) | ((g >>> 4) << 4) | (b >>> 4);
            counts[bucket]++;
            sumR[bucket] += r;
            sumG[bucket] += g;
            sumB[bucket] += b;
        }

        int bestIdx = -1;
        int bestCount = 0;
        for (int i = 0; i < 4096; i++) {
            if (counts[i] > bestCount) {
                bestCount = counts[i];
                bestIdx = i;
            }
        }
        // Require at least a small cluster of chromatic pixels so anti-aliasing noise never triggers.
        if (bestIdx < 0 || bestCount < 8) return null;
        return Color.rgb(
                (int) (sumR[bestIdx] / bestCount),
                (int) (sumG[bestIdx] / bestCount),
                (int) (sumB[bestIdx] / bestCount));
    }

    /**
     * Pure pixel-array sampler (unit-testable without Android Views).
     * Extracts:
     * 1) panel surface from outer border strips of the keyboard,
     * 2) primary keycap fill from the central letter-key grid,
     * 3) function/nav keycap fill from the left function-key column (Shift / 123),
     * 4) optional accent candidate from the bottom-right Enter/Go key or the dominant chromatic cluster.
     */
    static SampledColors samplePaletteFromPixels(int[] pixels, int w, int h) {
        return samplePaletteFromPixels(pixels, w, h, null, 0, 0);
    }

    static SampledColors samplePaletteFromPixels(int[] pixels, int w, int h,
                                                 int[] chromePixels, int cw, int ch) {
        if (pixels == null || w < 12 || h < 8 || pixels.length < w * h) return null;

        Integer surface = dominantRegionColor(pixels, w, h, 0, 0, w, h, true);
        Integer keyFill = dominantRegionColor(pixels, w, h,
                (int) (w * 0.18f), (int) (h * 0.22f),
                (int) (w * 0.82f), (int) (h * 0.68f), false);
        Integer navFill = dominantRegionColor(pixels, w, h,
                (int) (w * 0.02f), (int) (h * 0.56f),
                (int) (w * 0.15f), (int) (h * 0.94f), false);

        if (surface == null && keyFill == null) return null;
        int resolvedSurface = surface != null ? surface : keyFill;
        int resolvedKey = keyFill != null ? keyFill : resolvedSurface;
        int resolvedNav = navFill != null ? navFill : resolvedKey;

        // 1) Check bottom-right Enter/Go key for an explicit colored Go button.
        Integer accentCandidate = null;
        Integer enterColor = dominantRegionColor(pixels, w, h,
                (int) (w * 0.86f), (int) (h * 0.76f),
                (int) (w * 0.98f), (int) (h * 0.96f), false);
        if (enterColor != null
                && isUsableAccent(enterColor, resolvedSurface)
                && colorDistance(enterColor, resolvedKey) > 40) {
            accentCandidate = enterColor;
        }
        // 2) Otherwise look for dominant chromatic accent in toolbar/candidate strip (e.g. purple/blue icons & text).
        if (accentCandidate == null && chromePixels != null && cw > 0 && ch > 0) {
            accentCandidate = dominantChromaticAccent(chromePixels, cw, ch, resolvedSurface);
        }
        // 3) Otherwise look for dominant chromatic accent in the keyboard pixels themselves (e.g. colored 123/Enter icons).
        if (accentCandidate == null) {
            accentCandidate = dominantChromaticAccent(pixels, w, h, resolvedSurface);
        }
        return new SampledColors(resolvedSurface, resolvedKey, resolvedNav, accentCandidate);
    }

    /**
     * Captures a tiny downscaled bitmap of the live keyboard frame (and top toolbar/candidate strip)
     * right before the editor overlay is added, so glossy / bitmap / 9-patch / textured themes
     * and their icon/text accent colors are matched accurately.
     */
    private static SampledColors captureLiveKeyboardColors(InputMethodService ims, ViewGroup inputArea) {
        if (ims == null || inputArea == null) return null;
        View keyFrame = findKeyboardFrame(ims, inputArea);
        View target = (keyFrame != null && keyFrame.getWidth() > 0 && keyFrame.getHeight() > 0)
                ? keyFrame : inputArea;
        int tw = target.getWidth();
        int th = target.getHeight();
        if (tw <= 0 || th <= 0) return null;

        Bitmap bmp = null;
        Bitmap chromeBmp = null;
        try {
            bmp = Bitmap.createBitmap(SAMPLE_W, SAMPLE_H, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            float sx = SAMPLE_W / (float) tw;
            float sy = SAMPLE_H / (float) th;
            canvas.scale(sx, sy);

            int chromeH = 0;
            if (target == keyFrame && inputArea.getWidth() > 0 && inputArea.getHeight() > 0) {
                int[] rootLoc = new int[2];
                int[] kfLoc = new int[2];
                inputArea.getLocationInWindow(rootLoc);
                keyFrame.getLocationInWindow(kfLoc);
                int ox = kfLoc[0] - rootLoc[0];
                int oy = kfLoc[1] - rootLoc[1];
                chromeH = oy;
                canvas.translate(-ox, -oy);
                inputArea.draw(canvas);
            } else {
                target.draw(canvas);
            }

            int[] pixels = new int[SAMPLE_W * SAMPLE_H];
            bmp.getPixels(pixels, 0, SAMPLE_W, 0, 0, SAMPLE_W, SAMPLE_H);

            int[] chromePixels = null;
            int cw = 0, ch = 0;
            if (chromeH > 12 && inputArea.getWidth() > 0) {
                // Crop only the real toolbar + candidate strip directly above keyboard_frame (<= 96dp),
                // instead of squishing 1400px of transparent empty inputArea above the keyboard.
                int stripH = Math.min(chromeH, dp(ims, 96));
                int stripTop = Math.max(0, chromeH - stripH);
                cw = SAMPLE_W;
                ch = 24;
                chromeBmp = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
                Canvas cc = new Canvas(chromeBmp);
                cc.scale(cw / (float) inputArea.getWidth(), ch / (float) stripH);
                cc.translate(0, -stripTop);
                inputArea.draw(cc);
                chromePixels = new int[cw * ch];
                chromeBmp.getPixels(chromePixels, 0, cw, 0, 0, cw, ch);
            }

            return samplePaletteFromPixels(pixels, SAMPLE_W, SAMPLE_H, chromePixels, cw, ch);
        } catch (Throwable t) {
            Log.w(TAG, "Live keyboard color sampling failed", t);
            return null;
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
            if (chromeBmp != null && !chromeBmp.isRecycled()) {
                chromeBmp.recycle();
            }
        }
    }

    private static EditorPalette defaultEditorPalette(Context ctx) {
        boolean dark = ModUiStyle.isDark(ctx);
        int accent = ModUiStyle.accentColor(ctx);
        int surface = dark ? Color.parseColor("#11131A") : Color.parseColor("#EEF1F7");
        int keyFill = dark ? Color.parseColor("#1B1F2A") : Color.parseColor("#FFFFFF");
        int navFill = dark ? Color.parseColor("#222838") : Color.parseColor("#E3EAF6");
        int spaceFill = dark ? Color.parseColor("#202533") : Color.parseColor("#FFFFFF");
        int goFill = blendOver(withAlpha(accent, dark ? 0x33 : 0x24), surface);
        int fg = ensureKeyForegroundContrast(dark ? 0xFFE8ECF5 : 0xFF1B1F2A, keyFill, 4.5);
        int navFg = ensureKeyForegroundContrast(dark ? 0xFFE8ECF5 : 0xFF1B1F2A, navFill, 4.5);
        int spaceFg = ensureKeyForegroundContrast(dark ? 0xFFE8ECF5 : 0xFF1B1F2A, spaceFill, 4.5);
        int goFg = ensureKeyForegroundContrast(accent, goFill, 4.5);
        int hint = ensureKeyForegroundContrast(dark ? blendOver(withAlpha(Color.WHITE, 0x70), accent) : accent, keyFill, 3.0);
        int navHint = ensureKeyForegroundContrast(hint, navFill, 3.0);
        int spaceHint = ensureKeyForegroundContrast(hint, spaceFill, 3.0);
        int goHint = ensureKeyForegroundContrast(goFg, goFill, 3.0);
        return new EditorPalette(
                "default",
                dark,
                false,
                null,
                surface,
                keyFill,
                dark ? Color.parseColor("#282E3E") : Color.parseColor("#DCE3F0"),
                navFill,
                dark ? Color.parseColor("#30384E") : Color.parseColor("#CFD9EC"),
                spaceFill,
                dark ? Color.parseColor("#353E54") : Color.parseColor("#CBD5E6"),
                fg, navFg, spaceFg, goFg,
                hint, navHint, spaceHint, goHint,
                accent,
                dark ? Color.parseColor("#232836") : Color.parseColor("#D5DCEB"),
                dark ? Color.parseColor("#4B5563") : Color.parseColor("#9CA3AF")
        );
    }

    static EditorPalette buildPalette(Context ctx, String source,
                                      ThemeStudioRuntime.ThemePreviewAssets themeAssets,
                                      int surface, int keyFill, int navFill,
                                      Integer preferredText, Integer preferredHint,
                                      Integer preferredAccent,
                                      boolean seamless, Integer seamlessBorderColor) {
        Drawable panelBgDrawable = null;
        if (themeAssets != null) {
            try {
                Drawable bg = themeAssets.backgroundDrawable(null);
                if (isUsableThemeKeyDrawable(bg)) {
                    panelBgDrawable = bg;
                    Integer sampledSurface = sampleDrawableCenterRgb(bg, null, surface);
                    if (sampledSurface != null) {
                        surface = sampledSurface;
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        boolean dark = isDarkRgb(surface);
        if (colorDistance(keyFill, surface) < 16) {
            keyFill = blendOver(withAlpha(dark ? Color.WHITE : Color.BLACK, dark ? 0x16 : 0x0E), surface);
        }
        if (colorDistance(navFill, surface) < 16) {
            navFill = blendOver(withAlpha(dark ? Color.WHITE : Color.BLACK, dark ? 0x22 : 0x16), surface);
        }
        int spaceFill = blendOver(withAlpha(keyFill, 0xCC), navFill);

        Integer styleThemeAccent = (themeAssets != null) ? themeAssets.themeAccentColor() : null;
        int accent;
        if (styleThemeAccent != null) {
            accent = styleThemeAccent | 0xFF000000;
        } else if (preferredAccent != null && isUsableAccent(preferredAccent | 0xFF000000, surface)) {
            accent = preferredAccent | 0xFF000000;
        } else {
            accent = ctx != null ? ModUiStyle.accentColor(ctx) : 0xFF3B82F6;
        }
        int goFallbackFill = blendOver(withAlpha(accent, dark ? 0x33 : 0x24), surface);

        // Measure the ACTUAL composited center RGB of each keycap slot when a real theme skin is active.
        int actualBaseBg = keyFill;
        int actualNavBg = navFill;
        int actualSpaceBg = spaceFill;
        int actualGoBg = goFallbackFill;

        Integer baseTextPref = preferredText;
        Integer navTextPref = preferredText;
        Integer spaceTextPref = preferredText;
        Integer goTextPref = accent;
        Integer baseHintPref = preferredHint;
        Integer navHintPref = preferredHint;

        if (themeAssets != null) {
            Drawable baseKeyD = resolveThemeKeyDrawable(themeAssets, "base", seamless);
            Drawable navKeyD = resolveThemeKeyDrawable(themeAssets, "function", seamless);
            Drawable spaceKeyD = resolveThemeKeyDrawable(themeAssets, "space", seamless);
            Drawable goKeyD = resolveThemeKeyDrawable(themeAssets, "go", seamless);

            Integer sb = sampleDrawableCenterRgb(panelBgDrawable, baseKeyD, surface);
            if (sb != null) actualBaseBg = sb;
            Integer sn = sampleDrawableCenterRgb(panelBgDrawable, navKeyD, surface);
            if (sn != null) actualNavBg = sn;
            Integer ss = sampleDrawableCenterRgb(panelBgDrawable, spaceKeyD, surface);
            if (ss != null) actualSpaceBg = ss;
            Integer sg = sampleDrawableCenterRgb(panelBgDrawable, goKeyD, surface);
            if (sg != null) actualGoBg = sg;

            Integer tBase = themeAssets.keyTextColor("base");
            if (tBase != null) baseTextPref = tBase;
            Integer tFunc = themeAssets.keyTextColor("function");
            if (tFunc == null) tFunc = themeAssets.keyIconColor("function");
            navTextPref = tFunc != null ? tFunc : baseTextPref;
            Integer tSpace = themeAssets.keyTextColor("spacebar");
            if (tSpace == null) tSpace = themeAssets.keyTextColor("space");
            spaceTextPref = tSpace != null ? tSpace : baseTextPref;

            Integer tGoIcon = themeAssets.keyIconColor("go");
            Integer tGoText = themeAssets.keyTextColor("go");
            if (styleThemeAccent != null) {
                goTextPref = styleThemeAccent | 0xFF000000;
            } else if (tGoIcon != null) {
                goTextPref = tGoIcon;
            } else if (preferredAccent != null && isUsableAccent(preferredAccent | 0xFF000000, actualGoBg)) {
                goTextPref = preferredAccent | 0xFF000000;
            } else if (tGoText != null) {
                goTextPref = tGoText;
            }

            Integer hBase = themeAssets.keyHintColor("base");
            if (hBase != null) baseHintPref = hBase;
            Integer hFunc = themeAssets.keyHintColor("function");
            navHintPref = hFunc != null ? hFunc : baseHintPref;

            keyFill = actualBaseBg;
            navFill = actualNavBg;
            spaceFill = actualSpaceBg;
        }

        // Enforce WCAG 2.1 contrast on EVERY slot independently against its actual rendered keycap RGB.
        int textColor = ensureKeyForegroundContrast(baseTextPref, actualBaseBg, 4.5);
        int navTextColor = ensureKeyForegroundContrast(navTextPref, actualNavBg, 4.5);
        int spaceTextColor = ensureKeyForegroundContrast(spaceTextPref, actualSpaceBg, 4.5);
        int accentKeyTextColor = ensureKeyForegroundContrast(goTextPref, actualGoBg, 4.5);

        int hintColor = ensureKeyForegroundContrast(baseHintPref != null ? baseHintPref : accent, actualBaseBg, 3.0);
        int navHintColor = ensureKeyForegroundContrast(navHintPref != null ? navHintPref : navTextColor, actualNavBg, 3.0);
        int spaceHintColor = ensureKeyForegroundContrast(baseHintPref != null ? baseHintPref : spaceTextColor, actualSpaceBg, 3.0);
        int accentKeyHintColor = ensureKeyForegroundContrast(accentKeyTextColor, actualGoBg, 3.0);

        int borderBase = (seamless && seamlessBorderColor != null)
                ? (seamlessBorderColor | 0xFF000000)
                : textColor;
        int keyStroke = blendOver(withAlpha(borderBase, dark ? 0x26 : 0x20), surface);
        int navStroke = blendOver(withAlpha(borderBase, dark ? 0x32 : 0x2A), surface);
        int spaceStroke = blendOver(withAlpha(borderBase, dark ? 0x38 : 0x2E), surface);

        int emptyStroke = blendOver(withAlpha(textColor, 0x1E), surface);
        int emptyFg = blendOver(withAlpha(textColor, 0x55), surface);

        return new EditorPalette(
                source, dark, seamless, themeAssets, surface, keyFill, keyStroke, navFill, navStroke,
                spaceFill, spaceStroke,
                textColor, navTextColor, spaceTextColor, accentKeyTextColor,
                hintColor, navHintColor, spaceHintColor, accentKeyHintColor,
                accent, emptyStroke, emptyFg);
    }

    private static Drawable resolveThemeKeyDrawable(ThemeStudioRuntime.ThemePreviewAssets themeAssets,
                                                    String keyType, boolean seamless) {
        if (themeAssets == null) return null;
        try {
            Drawable d = themeAssets.keyDrawable(keyType, seamless, null);
            if (!isUsableThemeKeyDrawable(d) && !"base".equals(keyType)) {
                d = themeAssets.keyDrawable("base", seamless, null);
            }
            return isUsableThemeKeyDrawable(d) ? d : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static ThemeStudioRuntime.ThemePreviewAssets loadThemeAssetsSafe(Context ctx) {
        try {
            return ThemeStudioRuntime.resolvePreviewAssets(ctx, ModUiStyle.isDark(ctx));
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static EditorPalette resolveEditorPaletteLive(InputMethodService ims, ViewGroup inputArea) {
        long now = SystemClock.uptimeMillis();
        SampledColors sampled = captureLiveKeyboardColors(ims, inputArea);
        ThemeStudioRuntime.PreviewPalette tp = null;
        try {
            tp = ThemeStudioRuntime.resolvePreviewPalette(ims, ModUiStyle.isDark(ims));
        } catch (Throwable ignored) {
        }
        ThemeStudioRuntime.ThemePreviewAssets themeAssets = loadThemeAssetsSafe(ims);

        EditorPalette result;
        if (sampled != null) {
            Integer accent = sampled.accentCandidate != null
                    ? sampled.accentCandidate
                    : (tp != null ? tp.accentColor : null);
            result = buildPalette(
                    ims,
                    "live",
                    themeAssets,
                    sampled.surface,
                    sampled.keyFill,
                    sampled.navFill,
                    tp != null ? tp.textColor : null,
                    tp != null ? tp.hintColor : null,
                    accent,
                    tp != null && tp.seamless,
                    tp != null ? tp.seamlessBorderColor : null);
        } else {
            result = resolveFromStyleOrDefault(ims, tp, themeAssets);
        }

        cachedPalette = result;
        cachedPaletteAtMs = now;
        String summary = result.summary();
        Log.i(TAG, "Resolved editor palette: " + summary);
        ModJournal.record(ModJournal.Event.EDITOR_THEME, summary);
        return result;
    }

    private static EditorPalette resolveFromStyleOrDefault(Context ctx, ThemeStudioRuntime.PreviewPalette tp,
                                                           ThemeStudioRuntime.ThemePreviewAssets themeAssets) {
        if (tp != null && tp.backgroundColor != null) {
            int surface = tp.backgroundColor | 0xFF000000;
            boolean dark = isDarkRgb(surface);
            int keyFill = (tp.keyBgColor != null)
                    ? (tp.keyBgColor | 0xFF000000)
                    : blendOver(withAlpha(dark ? Color.WHITE : Color.BLACK, dark ? 0x16 : 0x0A), surface);
            int navFill = (tp.funcKeyBgColor != null)
                    ? (tp.funcKeyBgColor | 0xFF000000)
                    : blendOver(withAlpha(dark ? Color.WHITE : Color.BLACK, dark ? 0x20 : 0x14), surface);
            return buildPalette(
                    ctx, "style", themeAssets, surface, keyFill, navFill,
                    tp.textColor, tp.hintColor, tp.accentColor,
                    tp.seamless, tp.seamlessBorderColor);
        }
        return defaultEditorPalette(ctx);
    }

    static EditorPalette resolveEditorPalette(Context ctx, boolean forceRefresh) {
        long now = SystemClock.uptimeMillis();
        EditorPalette cached = cachedPalette;
        if (!forceRefresh && cached != null && (now - cachedPaletteAtMs) < 1500L) {
            return cached;
        }
        ThemeStudioRuntime.PreviewPalette tp = null;
        try {
            tp = ThemeStudioRuntime.resolvePreviewPalette(ctx, ModUiStyle.isDark(ctx));
        } catch (Throwable ignored) {
        }
        EditorPalette result = resolveFromStyleOrDefault(ctx, tp, loadThemeAssetsSafe(ctx));
        cachedPalette = result;
        cachedPaletteAtMs = now;
        return result;
    }

    /** Surface color synced with the active SwiftKey theme (shared by live {@link TextEditOverlay} and {@link TextEditCustomizerScreen}). */
    static int panelSurfaceColor(Context ctx) {
        return resolveEditorPalette(ctx, false).surface;
    }

    private static boolean isNavClusterAction(String actionId) {
        if (actionId == null) return false;
        switch (actionId) {
            case TextEditLayout.ACT_UP:
            case TextEditLayout.ACT_DOWN:
            case TextEditLayout.ACT_LEFT:
            case TextEditLayout.ACT_RIGHT:
            case TextEditLayout.ACT_WORD_LEFT:
            case TextEditLayout.ACT_WORD_RIGHT:
            case TextEditLayout.ACT_LINE_START:
            case TextEditLayout.ACT_LINE_END:
            case TextEditLayout.ACT_DOC_START:
            case TextEditLayout.ACT_DOC_END:
            case TextEditLayout.ACT_SELECT_MODE:
                return true;
            default:
                return false;
        }
    }

    private static boolean isAccentTonalAction(String actionId) {
        if (actionId == null) return false;
        switch (actionId) {
            case TextEditLayout.ACT_CLOSE_ABC:
            case TextEditLayout.ACT_TTS_SPEAK:
            case TextEditLayout.ACT_TTS_CLIPBOARD:
            case TextEditLayout.ACT_TTS_SHARE_AUDIO:
            case TextEditLayout.ACT_TTS_PICK_VOICE:
            case TextEditLayout.ACT_TTS_ADD_STRESS:
            case TextEditLayout.ACT_TTS_OPEN_APP:
                return true;
            default:
                return false;
        }
    }

    private static int blendOver(int fgArgb, int bgRgb) {
        float a = Color.alpha(fgArgb) / 255f;
        int r = Math.round(Color.red(fgArgb) * a + Color.red(bgRgb) * (1f - a));
        int g = Math.round(Color.green(fgArgb) * a + Color.green(bgRgb) * (1f - a));
        int b = Math.round(Color.blue(fgArgb) * a + Color.blue(bgRgb) * (1f - a));
        return Color.rgb(r, g, b);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    private static boolean isUsableThemeKeyDrawable(Drawable d) {
        if (d == null) return false;
        if (d instanceof ColorDrawable) {
            int c = ((ColorDrawable) d).getColor();
            return ((c >>> 24) & 0xFF) >= 32;
        }
        return true;
    }

    private static Drawable themeKeyBgOrFallback(EditorPalette pal, String keyType, boolean pressed, Drawable fallback) {
        if (pal == null || pal.themeAssets == null) return fallback;
        try {
            Drawable d = pressed
                    ? pal.themeAssets.keyPressedDrawable(keyType, pal.seamless, null)
                    : pal.themeAssets.keyDrawable(keyType, pal.seamless, null);
            if (!isUsableThemeKeyDrawable(d) && !"base".equals(keyType)) {
                d = pressed
                        ? pal.themeAssets.keyPressedDrawable("base", pal.seamless, null)
                        : pal.themeAssets.keyDrawable("base", pal.seamless, null);
            }
            if (isUsableThemeKeyDrawable(d)) return d;
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static Drawable keyCapNormalBg(Context ctx, EditorPalette pal, TextEditLayout.Cell cell,
                                           boolean isSwapSelected, boolean isSelectActive, boolean isPreview) {
        boolean dark = pal.dark;
        int accent = pal.accent;
        int surface = pal.surface;
        float radius = dp(ctx, 12);
        int stroke1 = dp(ctx, 1);

        if (isSwapSelected) {
            return ModUiStyle.roundedRect(accent, radius, dp(ctx, 2), Color.WHITE);
        }
        if (isSelectActive && TextEditLayout.ACT_SELECT_MODE.equals(cell.action)) {
            return ModUiStyle.roundedRect(accent, radius, stroke1, accent);
        }
        if (TextEditLayout.ACT_EMPTY.equals(cell.action)) {
            if (!isPreview) return null;
            return ModUiStyle.roundedRect(Color.TRANSPARENT, radius, stroke1, pal.emptyStroke);
        }
        if (isAccentTonalAction(cell.action)) {
            int fill = blendOver(withAlpha(accent, dark ? 0x33 : 0x24), surface);
            int stroke = blendOver(withAlpha(accent, dark ? 0x66 : 0x4C), surface);
            Drawable fallback = ModUiStyle.roundedRect(fill, radius, stroke1, stroke);
            // Keep accent tint on ABC / TTS keys, or use the theme's Go keycap when it has a real skin.
            return themeKeyBgOrFallback(pal, "go", false, fallback);
        }
        if (TextEditLayout.ACT_SPACE.equals(cell.action)) {
            Drawable fallback = ModUiStyle.roundedRect(pal.spaceFill, radius, stroke1, pal.spaceStroke);
            return themeKeyBgOrFallback(pal, "space", false, fallback);
        }
        if (isNavClusterAction(cell.action)) {
            Drawable fallback = ModUiStyle.roundedRect(pal.navFill, radius, stroke1, pal.navStroke);
            return themeKeyBgOrFallback(pal, "function", false, fallback);
        }
        Drawable fallback = ModUiStyle.roundedRect(pal.keyFill, radius, stroke1, pal.keyStroke);
        return themeKeyBgOrFallback(pal, "base", false, fallback);
    }

    private static Drawable keyCapPressedBg(Context ctx, EditorPalette pal, TextEditLayout.Cell cell) {
        int fill = blendOver(withAlpha(pal.accent, pal.dark ? 0x52 : 0x3A), pal.surface);
        Drawable fallback = ModUiStyle.roundedRect(fill, dp(ctx, 12), dp(ctx, 1), pal.accent);
        if (cell != null && pal.hasThemeSkin()) {
            String type = isAccentTonalAction(cell.action) ? "go"
                    : (TextEditLayout.ACT_SPACE.equals(cell.action) ? "space"
                    : (isNavClusterAction(cell.action) ? "function" : "base"));
            return themeKeyBgOrFallback(pal, type, true, fallback);
        }
        return fallback;
    }

    private static int keyCapFgColor(EditorPalette pal, TextEditLayout.Cell cell,
                                     boolean isSwapSelected, boolean isSelectActive) {
        int accent = pal.accent;
        if (isSwapSelected || (isSelectActive && TextEditLayout.ACT_SELECT_MODE.equals(cell.action))) {
            return ensureKeyForegroundContrast(ModUiStyle.onColor(accent), accent, 4.5);
        }
        if (TextEditLayout.ACT_EMPTY.equals(cell.action)) {
            return pal.emptyFg;
        }
        if (isAccentTonalAction(cell.action)) {
            return pal.accentKeyTextColor;
        }
        if (TextEditLayout.ACT_SPACE.equals(cell.action)) {
            return pal.spaceTextColor;
        }
        if (isNavClusterAction(cell.action)) {
            return pal.navTextColor;
        }
        return pal.textColor;
    }

    private static int keyCapHintColor(EditorPalette pal, TextEditLayout.Cell cell,
                                       boolean isSwapSelected, boolean isSelectActive) {
        int accent = pal.accent;
        if (isSwapSelected || (isSelectActive && TextEditLayout.ACT_SELECT_MODE.equals(cell.action))) {
            return withAlpha(ensureKeyForegroundContrast(ModUiStyle.onColor(accent), accent, 4.5), 0xCC);
        }
        if (isAccentTonalAction(cell.action)) {
            return pal.accentKeyHintColor;
        }
        if (TextEditLayout.ACT_SPACE.equals(cell.action)) {
            return pal.spaceHintColor;
        }
        if (isNavClusterAction(cell.action)) {
            return pal.navHintColor;
        }
        return pal.hintColor;
    }

    /**
     * Single shared keycap builder used by BOTH the live {@link TextEditOverlay}
     * and the {@link TextEditCustomizerScreen} preview so they match 1-to-1 pixel-for-pixel.
     */
    static FrameLayout createKeyCapView(Context ctx, TextEditLayout.Cell cell,
                                        boolean isSwapSelected, boolean isSelectActive,
                                        boolean isPreview, int iconPx, float labelScale) {
        return createKeyCapView(ctx, resolveEditorPalette(ctx, false), cell,
                isSwapSelected, isSelectActive, isPreview, iconPx, labelScale);
    }

    static FrameLayout createKeyCapView(Context ctx, EditorPalette pal, TextEditLayout.Cell cell,
                                        boolean isSwapSelected, boolean isSelectActive,
                                        boolean isPreview, int iconPx, float labelScale) {
        int accent = pal.accent;
        String actionId = cell.action;
        String longActionId = cell.longAction;
        boolean hasLongAction = !TextEditLayout.ACT_NONE.equals(longActionId);

        FrameLayout container = new FrameLayout(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, cell.weight);
        Drawable bg = keyCapNormalBg(ctx, pal, cell, isSwapSelected, isSelectActive, isPreview);
        int mh = pal.seamless ? 0 : (bg instanceof NinePatchDrawable ? dp(ctx, 1) : dp(ctx, 3));
        int mv = pal.seamless ? 0 : (bg instanceof NinePatchDrawable ? dp(ctx, 1) : dp(ctx, 2));
        lp.setMargins(mh, mv, mh, mv);
        container.setLayoutParams(lp);
        container.setBackground(bg);
        container.setPadding(0, 0, 0, 0);

        int fgColor = keyCapFgColor(pal, cell, isSwapSelected, isSelectActive);
        Drawable iconDrawable = iconForAction(ctx, actionId, fgColor);

        if (iconDrawable != null) {
            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.FIT_XY);
            iv.setImageDrawable(iconDrawable);
            FrameLayout.LayoutParams iLp = new FrameLayout.LayoutParams(iconPx, iconPx, Gravity.CENTER);
            if (hasLongAction) iLp.topMargin = dp(ctx, 3);
            container.addView(iv, iLp);
        } else {
            String label = TextEditLayout.ACT_EMPTY.equals(actionId)
                    ? (isPreview ? "·" : "")
                    : labelForAction(actionId);
            TextView tv = new TextView(ctx);
            tv.setText(label);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setTextColor(fgColor);
            tv.setTypeface(TextEditLayout.ACT_CLOSE_ABC.equals(actionId) ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            float baseSp = label.length() >= 4 ? 13f : (label.length() == 3 ? 15f : 18f);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * labelScale);
            if (hasLongAction) tv.setPadding(0, dp(ctx, 4), 0, 0);
            container.addView(tv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }

        // Top-right corner hint showing the actual symbol or mini vector icon of the long-press action
        if (hasLongAction) {
            int hintColor = keyCapHintColor(pal, cell, isSwapSelected, isSelectActive);
            Drawable longIcon = iconForAction(ctx, longActionId, hintColor);
            if (longIcon != null) {
                int miniPx = Math.max(dp(ctx, 9), Math.round(iconPx * 0.48f));
                ImageView hintIv = new ImageView(ctx);
                hintIv.setScaleType(ImageView.ScaleType.FIT_XY);
                hintIv.setImageDrawable(longIcon);
                FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(miniPx, miniPx, Gravity.TOP | Gravity.END);
                hLp.setMargins(0, dp(ctx, 3), dp(ctx, 4), 0);
                container.addView(hintIv, hLp);
            } else {
                String hintText = TextEditLayout.isTextAction(longActionId)
                        ? TextEditLayout.shortLabel(longActionId)
                        : labelForAction(longActionId);
                TextView hintTv = new TextView(ctx);
                hintTv.setText(hintText);
                hintTv.setSingleLine(true);
                hintTv.setIncludeFontPadding(false);
                hintTv.setTextColor(hintColor);
                hintTv.setTypeface(Typeface.DEFAULT_BOLD);
                hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, hintText.length() >= 3 ? 8.5f : 9.5f);
                FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END);
                hLp.setMargins(0, dp(ctx, 2), dp(ctx, 5), 0);
                container.addView(hintTv, hLp);
            }
        }
        return container;
    }

    private static View buildPanel(InputMethodService ims, EditorPalette pal, int panelH, int bottomInset) {
        Context ctx = ims;
        boolean dark = pal.dark;
        int accent = pal.accent;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        Drawable panelBg = null;
        if (pal.themeAssets != null) {
            panelBg = pal.themeAssets.backgroundDrawable(null);
        }
        if (isUsableThemeKeyDrawable(panelBg)) {
            root.setBackground(panelBg);
        } else {
            root.setBackgroundColor(pal.surface);
        }
        int pad = dp(ctx, 6);
        int bottomPad = Math.max(dp(ctx, 8), bottomInset + dp(ctx, 8));
        int topPad = panelH < dp(ctx, 190) ? dp(ctx, 4) : dp(ctx, 6);
        root.setPadding(pad, topPad, pad, bottomPad);
        root.setClickable(true);
        root.setFocusable(true);

        boolean swapping = swapSourceRow >= 0 && swapSourceCol >= 0;
        int bannerReserve = swapping ? dp(ctx, 30) : 0;
        if (swapping) {
            TextView swapBanner = new TextView(ctx);
            swapBanner.setText(I18n.tr(
                    "Нажмите на другую ячейку для обмена • Отмена",
                    "Tap another cell to swap • Cancel",
                    "Toca otra celda para intercambiar • Cancelar"));
            swapBanner.setTextColor(dark ? Color.parseColor("#DBEAFE") : accent);
            swapBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            swapBanner.setTypeface(Typeface.DEFAULT_BOLD);
            swapBanner.setGravity(Gravity.CENTER);
            swapBanner.setBackground(ModUiStyle.roundedRect(
                    blendOver(withAlpha(accent, dark ? 0x38 : 0x22), pal.surface),
                    dp(ctx, 10), dp(ctx, 1), accent));
            swapBanner.setPadding(dp(ctx, 10), dp(ctx, 4), dp(ctx, 10), dp(ctx, 4));
            swapBanner.setOnClickListener(v -> {
                swapSourceRow = -1;
                swapSourceCol = -1;
                rebuildPanelLive(ims);
            });
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 26));
            bLp.bottomMargin = dp(ctx, 4);
            root.addView(swapBanner, bLp);
        }

        List<List<TextEditLayout.Cell>> rows = TextEditLayout.load(ctx);
        int availH = Math.max(dp(ctx, 120), panelH - topPad - bottomPad - bannerReserve - dp(ctx, 14));
        int rowH = availH / Math.max(1, rows.size());
        currentIconSizePx = Math.max(dp(ctx, 16), Math.min(dp(ctx, 23), Math.round(rowH * 0.56f)));
        currentIconTopPadPx = Math.max(0, (rowH - currentIconSizePx) / 2);
        currentLabelScale = Math.max(0.78f, Math.min(1f, rowH / (float) dp(ctx, 46)));
        selectBtnRef = new WeakReference<>(null);

        for (int r = 0; r < rows.size(); r++) {
            List<TextEditLayout.Cell> rowCells = rows.get(r);
            LinearLayout rowView = makeRow(ctx);
            for (int c = 0; c < rowCells.size(); c++) {
                TextEditLayout.Cell cell = rowCells.get(c);
                View keyView = makeCellView(ims, pal, cell, r, c);
                if (TextEditLayout.ACT_SELECT_MODE.equals(cell.action)) {
                    selectBtnRef = new WeakReference<>(keyView);
                }
                rowView.addView(keyView);
            }
            root.addView(rowView, rowLp(ctx));
        }

        return root;
    }

    private static void updateSelectButtonStyle() {
        View btn = selectBtnRef.get();
        if (btn == null) return;
        Context ctx = btn.getContext();
        EditorPalette pal = resolveEditorPalette(ctx, false);
        TextEditLayout.Cell tagCell = (btn.getTag() instanceof TextEditLayout.Cell)
                ? (TextEditLayout.Cell) btn.getTag()
                : new TextEditLayout.Cell(TextEditLayout.ACT_SELECT_MODE, TextEditLayout.ACT_NONE, 1);
        btn.setBackground(keyCapNormalBg(ctx, pal, tagCell, false, selectMode, false));
        int fg = keyCapFgColor(pal, tagCell, false, selectMode);
        if (btn instanceof ViewGroup && ((ViewGroup) btn).getChildCount() > 0) {
            View first = ((ViewGroup) btn).getChildAt(0);
            if (first instanceof ImageView) {
                Drawable d = iconForAction(ctx, TextEditLayout.ACT_SELECT_MODE, fg);
                if (d != null) ((ImageView) first).setImageDrawable(d);
            }
        }
    }

    private static LinearLayout makeRow(Context ctx) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        return row;
    }

    private static LinearLayout.LayoutParams rowLp(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = dp(ctx, 2);
        return lp;
    }

    private static View makeCellView(InputMethodService ims, EditorPalette pal, TextEditLayout.Cell cell, int rowIdx, int colIdx) {
        Context ctx = ims;
        String actionId = cell.action;
        String longActionId = cell.longAction;
        boolean hasLongAction = !TextEditLayout.ACT_NONE.equals(longActionId);
        boolean repeatable = !hasLongAction && TextEditLayout.isRepeatableByDefault(actionId);
        boolean isSwapSource = swapSourceRow == rowIdx && swapSourceCol == colIdx;

        int iconPx = currentIconSizePx > 0 ? currentIconSizePx : dp(ctx, 22);
        FrameLayout container = createKeyCapView(ctx, pal, cell, isSwapSource, selectMode, false, iconPx, currentLabelScale);
        container.setTag(cell);

        Drawable normalBg = container.getBackground();
        Drawable pressedBg = keyCapPressedBg(ctx, pal, cell);

        if (swapSourceRow >= 0 && swapSourceCol >= 0) {
            container.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (swapSourceRow == rowIdx && swapSourceCol == colIdx) {
                    swapSourceRow = -1;
                    swapSourceCol = -1;
                } else {
                    List<List<TextEditLayout.Cell>> updated = TextEditLayout.load(ims);
                    TextEditLayout.swapCells(updated, swapSourceRow, swapSourceCol, rowIdx, colIdx);
                    TextEditLayout.save(ims, updated);
                    swapSourceRow = -1;
                    swapSourceCol = -1;
                }
                rebuildPanelLive(ims);
            });
            return container;
        }

        if (repeatable) {
            final Runnable[] repeatTask = new Runnable[1];
            repeatTask[0] = () -> {
                container.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                executeAction(ims, actionId);
                HANDLER.postAtTime(repeatTask[0], TOUCH_TOKEN, SystemClock.uptimeMillis() + 70L);
            };
            container.setOnTouchListener((v, ev) -> {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    v.setBackground(pressedBg);
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    executeAction(ims, actionId);
                    HANDLER.postAtTime(repeatTask[0], TOUCH_TOKEN, SystemClock.uptimeMillis() + 320L);
                    return true;
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setBackground(normalBg);
                    HANDLER.removeCallbacks(repeatTask[0]);
                    return true;
                }
                return false;
            });
        } else {
            final boolean[] longFired = {false};
            final boolean[] cancelled = {false};
            final Runnable longTask = () -> {
                if (cancelled[0]) return;
                longFired[0] = true;
                container.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                restoreCellBg(container, normalBg);
                if (hasLongAction) {
                    executeAction(ims, longActionId);
                } else if (ModSettings.textEditLongPressConfig()) {
                    showInlineCellMenu(ims, rowIdx, colIdx);
                }
            };
            container.setOnTouchListener((v, ev) -> {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    longFired[0] = false;
                    cancelled[0] = false;
                    v.setBackground(pressedBg);
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    if (hasLongAction || ModSettings.textEditLongPressConfig()) {
                        HANDLER.postAtTime(longTask, TOUCH_TOKEN,
                                SystemClock.uptimeMillis() + (hasLongAction ? 420L : 480L));
                    }
                    return true;
                } else if (a == MotionEvent.ACTION_MOVE) {
                    if (ev.getX() < -dp(ctx, 8) || ev.getX() > v.getWidth() + dp(ctx, 8)
                            || ev.getY() < -dp(ctx, 8) || ev.getY() > v.getHeight() + dp(ctx, 8)) {
                        cancelled[0] = true;
                        HANDLER.removeCallbacks(longTask);
                        restoreCellBg(v, normalBg);
                    }
                    return true;
                } else if (a == MotionEvent.ACTION_UP) {
                    HANDLER.removeCallbacks(longTask);
                    restoreCellBg(v, normalBg);
                    if (!longFired[0] && !cancelled[0]) {
                        executeAction(ims, actionId);
                    }
                    return true;
                } else if (a == MotionEvent.ACTION_CANCEL) {
                    cancelled[0] = true;
                    HANDLER.removeCallbacks(longTask);
                    restoreCellBg(v, normalBg);
                    return true;
                }
                return false;
            });
        }
        return container;
    }

    private static void restoreCellBg(View v, Drawable normalBg) {
        if (v == selectBtnRef.get() && selectMode) {
            updateSelectButtonStyle();
        } else {
            v.setBackground(normalBg);
        }
    }

    private static void executeAction(InputMethodService ims, String actionId) {
        if (ims == null || actionId == null) return;
        if (TextEditLayout.isTextAction(actionId)) {
            InputConnection c = ic(ims);
            if (c != null) {
                String payload = TextEditLayout.textPayload(actionId);
                if (isPairSymbol(payload)) {
                    CharSequence sel = c.getSelectedText(0);
                    if (sel != null && sel.length() > 0) {
                        c.commitText(payload.charAt(0) + sel.toString() + payload.charAt(1), 1);
                    } else {
                        c.commitText(payload, 1);
                        sendKey(ims, KeyEvent.KEYCODE_DPAD_LEFT, 0);
                    }
                } else {
                    c.commitText(payload, 1);
                }
            }
            return;
        }
        switch (actionId) {
            case TextEditLayout.ACT_NONE:
            case TextEditLayout.ACT_EMPTY:
                return;
            case TextEditLayout.ACT_UNDO:
                performUndo(ims);
                break;
            case TextEditLayout.ACT_REDO:
                performRedo(ims);
                break;
            case TextEditLayout.ACT_DOC_START:
                moveToDocStart(ims);
                break;
            case TextEditLayout.ACT_DOC_END:
                moveToDocEnd(ims);
                break;
            case TextEditLayout.ACT_SELECT_LINE:
                selectCurrentLine(ims);
                break;
            case TextEditLayout.ACT_CLIPBOARD:
                openClipboard(ims);
                break;
            case TextEditLayout.ACT_TAB: {
                InputConnection c = ic(ims);
                if (c != null) c.commitText("\t", 1);
                break;
            }
            case TextEditLayout.ACT_BACKSPACE:
                sendKey(ims, KeyEvent.KEYCODE_DEL, 0);
                break;
            case TextEditLayout.ACT_CUT:
                performCut(ims);
                break;
            case TextEditLayout.ACT_PASTE:
                performPaste(ims);
                break;
            case TextEditLayout.ACT_SELECT_ALL:
                performSelectAll(ims);
                break;
            case TextEditLayout.ACT_COPY:
                performCopy(ims);
                break;
            case TextEditLayout.ACT_ENTER:
                sendKey(ims, KeyEvent.KEYCODE_ENTER, 0);
                break;
            case TextEditLayout.ACT_DEL_WORD_LEFT:
                deleteWordLeft(ims);
                break;
            case TextEditLayout.ACT_DEL_WORD_RIGHT:
                deleteWordRight(ims);
                break;
            case TextEditLayout.ACT_LINE_START:
                moveLineEdge(ims, true);
                break;
            case TextEditLayout.ACT_UP:
                sendKey(ims, KeyEvent.KEYCODE_DPAD_UP, selectMode ? KeyEvent.META_SHIFT_ON : 0);
                break;
            case TextEditLayout.ACT_LINE_END:
                moveLineEdge(ims, false);
                break;
            case TextEditLayout.ACT_CLOSE_ABC:
                hide(ims);
                break;
            case TextEditLayout.ACT_TOGGLE_CASE:
                toggleCase(ims);
                break;
            case TextEditLayout.ACT_SELECT_WORD:
                selectCurrentWord(ims);
                break;
            case TextEditLayout.ACT_LEFT:
                moveHorizontal(ims, -1, false);
                break;
            case TextEditLayout.ACT_SELECT_MODE:
                selectMode = !selectMode;
                if (selectMode) {
                    ExtractedText et = getExtracted(ims);
                    selAnchor = (et != null) ? Math.max(0, et.selectionStart) : -1;
                } else {
                    selAnchor = -1;
                }
                updateSelectButtonStyle();
                break;
            case TextEditLayout.ACT_RIGHT:
                moveHorizontal(ims, 1, false);
                break;
            case TextEditLayout.ACT_SPACE: {
                InputConnection c = ic(ims);
                if (c != null) c.commitText(" ", 1);
                break;
            }
            case TextEditLayout.ACT_WORD_LEFT:
                moveHorizontal(ims, -1, true);
                break;
            case TextEditLayout.ACT_DOWN:
                sendKey(ims, KeyEvent.KEYCODE_DPAD_DOWN, selectMode ? KeyEvent.META_SHIFT_ON : 0);
                break;
            case TextEditLayout.ACT_WORD_RIGHT:
                moveHorizontal(ims, 1, true);
                break;
            case TextEditLayout.ACT_TTS_SPEAK:
                TtsBridge.speakOrStop(ims);
                break;
            case TextEditLayout.ACT_TTS_CLIPBOARD:
                TtsBridge.speakClipboard(ims);
                break;
            case TextEditLayout.ACT_TTS_SHARE_AUDIO:
                TtsBridge.exportAndShareFromIms(ims);
                break;
            case TextEditLayout.ACT_TTS_PICK_VOICE:
                TtsBridge.openPickVoice(ims);
                break;
            case TextEditLayout.ACT_TTS_ADD_STRESS:
                TtsBridge.openAddStress(ims);
                break;
            case TextEditLayout.ACT_TTS_OPEN_APP:
                TtsBridge.openMyTtsApp(ims);
                break;
            case TextEditLayout.ACT_HIDE_KEYBOARD:
                hide(ims);
                ims.requestHideSelf(0);
                break;
            case TextEditLayout.ACT_OPEN_SETTINGS:
                hide(ims);
                try {
                    Intent i = ModsSettingsScreen.typingIntent(ims);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ims.startActivity(i);
                } catch (Throwable ignored) {
                }
                break;
        }
    }

    /**
     * Inline cell quick-config overlay displayed inside {@code inputArea} on long-press of an
     * unassigned non-repeatable cell.
     */
    private static void showInlineCellMenu(InputMethodService ims, int rowIdx, int colIdx) {
        HANDLER.post(() -> {
            try {
                Dialog dlg = ims.getWindow();
                if (dlg == null || dlg.getWindow() == null) return;
                ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                if (inputArea == null) return;

                List<List<TextEditLayout.Cell>> rows = TextEditLayout.load(ims);
                if (rowIdx < 0 || rowIdx >= rows.size()) return;
                List<TextEditLayout.Cell> row = rows.get(rowIdx);
                if (colIdx < 0 || colIdx >= row.size()) return;
                TextEditLayout.Cell cell = row.get(colIdx);

                dismissCellMenu(inputArea);

                boolean dark = ModUiStyle.isDark(ims);
                int accent = ModUiStyle.accentColor(ims);
                int sheetBg = dark ? Color.parseColor("#181C24") : Color.parseColor("#F5F7FC");
                int sheetStroke = dark ? Color.parseColor("#2B3140") : Color.parseColor("#D5DCEB");

                FrameLayout scrim = new FrameLayout(ims);
                scrim.setTag(CELL_MENU_TAG);
                scrim.setBackgroundColor(dark ? 0xA6000000 : 0x73000000);
                scrim.setClickable(true);
                scrim.setOnClickListener(v -> dismissCellMenu(inputArea));

                LinearLayout card = new LinearLayout(ims);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(ims, 14), dp(ims, 12), dp(ims, 14), dp(ims, 12));
                card.setBackground(ModUiStyle.roundedRect(sheetBg, dp(ims, 20), dp(ims, 1), sheetStroke));
                card.setClickable(true);

                TextView title = new TextView(ims);
                title.setText(I18n.tr("Ячейка: ", "Cell: ", "Celda: ") + TextEditLayout.fullLabel(cell.action));
                title.setTextColor(accent);
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                title.setTypeface(Typeface.DEFAULT_BOLD);
                title.setPadding(dp(ims, 4), 0, dp(ims, 4), dp(ims, 8));
                card.addView(title);

                addInlineMenuButton(ims, card,
                        I18n.tr("Изменить основное действие", "Change primary action", "Cambiar acción principal"),
                        () -> showInlineActionPicker(ims, inputArea, rowIdx, colIdx, false));
                addInlineMenuButton(ims, card,
                        I18n.tr("Назначить действие / символ на удержание", "Assign long-press action / symbol", "Asignar pulsación larga / símbolo"),
                        () -> showInlineActionPicker(ims, inputArea, rowIdx, colIdx, true));
                addInlineMenuButton(ims, card,
                        I18n.tr("Поменять местами с другой ячейкой", "Swap with another cell", "Intercambiar con otra celda"),
                        () -> {
                            dismissCellMenu(inputArea);
                            swapSourceRow = rowIdx;
                            swapSourceCol = colIdx;
                            rebuildPanelLive(ims);
                        });
                addInlineMenuButton(ims, card,
                        I18n.tr("Открыть редактор всей панели", "Open full panel editor", "Abrir editor completo"),
                        () -> {
                            dismissCellMenu(inputArea);
                            executeAction(ims, TextEditLayout.ACT_OPEN_SETTINGS);
                        });

                FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
                int margin = dp(ims, 14);
                cLp.setMargins(margin, dp(ims, 6), margin, dp(ims, 6));
                scrim.addView(card, cLp);

                inputArea.addView(scrim, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            } catch (Throwable t) {
                Log.e(TAG, "Failed to show inline cell menu", t);
            }
        });
    }

    private static void showInlineActionPicker(InputMethodService ims, ViewGroup inputArea,
                                               int rowIdx, int colIdx, boolean forLongPress) {
        dismissCellMenu(inputArea);
        boolean dark = ModUiStyle.isDark(ims);
        int accent = ModUiStyle.accentColor(ims);
        int sheetBg = dark ? Color.parseColor("#181C24") : Color.parseColor("#F5F7FC");
        int sheetStroke = dark ? Color.parseColor("#2B3140") : Color.parseColor("#D5DCEB");

        FrameLayout scrim = new FrameLayout(ims);
        scrim.setTag(CELL_MENU_TAG);
        scrim.setBackgroundColor(dark ? 0xBD000000 : 0x80000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> dismissCellMenu(inputArea));

        LinearLayout card = new LinearLayout(ims);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(ims, 14), dp(ims, 12), dp(ims, 14), dp(ims, 12));
        card.setBackground(ModUiStyle.roundedRect(sheetBg, dp(ims, 20), dp(ims, 1), sheetStroke));
        card.setClickable(true);

        TextView title = new TextView(ims);
        title.setText(forLongPress
                ? I18n.tr("Долгое нажатие", "Long-press action", "Pulsación larga")
                : I18n.tr("Основное действие", "Primary action", "Acción principal"));
        title.setTextColor(accent);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(ims, 4), 0, dp(ims, 4), dp(ims, 8));
        card.addView(title);

        ScrollView scroll = new ScrollView(ims);
        LinearLayout list = new LinearLayout(ims);
        list.setOrientation(LinearLayout.VERTICAL);

        String[] actions = forLongPress ? TextEditLayout.ALL_LONG_ACTIONS : TextEditLayout.ALL_PRIMARY_ACTIONS;
        for (String actionId : actions) {
            addInlineMenuButton(ims, list, TextEditLayout.fullLabel(actionId), () -> {
                if (TextEditLayout.ACT_CUSTOM_SYMBOL.equals(actionId)) {
                    showInlineSymbolPicker(ims, inputArea, rowIdx, colIdx, forLongPress);
                    return;
                }
                applyInlineCellAction(ims, inputArea, rowIdx, colIdx, forLongPress, actionId);
            });
        }
        scroll.addView(list);
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ims, 200)));

        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        int margin = dp(ims, 14);
        cLp.setMargins(margin, dp(ims, 6), margin, dp(ims, 6));
        scrim.addView(card, cLp);
        inputArea.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static void showInlineSymbolPicker(InputMethodService ims, ViewGroup inputArea,
                                               int rowIdx, int colIdx, boolean forLongPress) {
        dismissCellMenu(inputArea);
        boolean dark = ModUiStyle.isDark(ims);
        int accent = ModUiStyle.accentColor(ims);
        int sheetBg = dark ? Color.parseColor("#181C24") : Color.parseColor("#F5F7FC");
        int sheetStroke = dark ? Color.parseColor("#2B3140") : Color.parseColor("#D5DCEB");
        int chipBg = dark ? Color.parseColor("#23293A") : Color.parseColor("#FFFFFF");
        int chipStroke = dark ? Color.parseColor("#323B50") : Color.parseColor("#D5DCEB");
        int textPrimary = ModUiStyle.primaryTextColor(ims);

        FrameLayout scrim = new FrameLayout(ims);
        scrim.setTag(CELL_MENU_TAG);
        scrim.setBackgroundColor(dark ? 0xBD000000 : 0x80000000);
        scrim.setClickable(true);
        scrim.setOnClickListener(v -> dismissCellMenu(inputArea));

        LinearLayout card = new LinearLayout(ims);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(ims, 14), dp(ims, 12), dp(ims, 14), dp(ims, 12));
        card.setBackground(ModUiStyle.roundedRect(sheetBg, dp(ims, 20), dp(ims, 1), sheetStroke));
        card.setClickable(true);

        TextView title = new TextView(ims);
        title.setText(I18n.tr("Выберите символ (свой текст — в редакторе настроек)",
                "Pick a symbol (custom text in panel settings)",
                "Elige un símbolo (texto propio en ajustes)"));
        title.setTextColor(accent);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(ims, 2), 0, dp(ims, 2), dp(ims, 8));
        card.addView(title);

        String[] symbols = TextEditLayout.QUICK_SYMBOLS;
        int cols = 6;
        for (int i = 0; i < symbols.length; i += cols) {
            LinearLayout symRow = new LinearLayout(ims);
            symRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                if (idx < symbols.length) {
                    String sym = symbols[idx];
                    TextView chip = new TextView(ims);
                    chip.setText(sym);
                    chip.setGravity(Gravity.CENTER);
                    chip.setTextColor(textPrimary);
                    chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
                    chip.setBackground(ModUiStyle.roundedRect(chipBg, dp(ims, 10), dp(ims, 1), chipStroke));
                    chip.setOnClickListener(v -> applyInlineCellAction(
                            ims, inputArea, rowIdx, colIdx, forLongPress, TextEditLayout.makeTextAction(sym)));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(ims, 40), 1f);
                    int m = dp(ims, 3);
                    clp.setMargins(m, m, m, m);
                    symRow.addView(chip, clp);
                } else {
                    symRow.addView(new View(ims), new LinearLayout.LayoutParams(0, dp(ims, 40), 1f));
                }
            }
            card.addView(symRow);
        }

        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        int margin = dp(ims, 14);
        cLp.setMargins(margin, dp(ims, 6), margin, dp(ims, 6));
        scrim.addView(card, cLp);
        inputArea.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private static void applyInlineCellAction(InputMethodService ims, ViewGroup inputArea,
                                              int rowIdx, int colIdx, boolean forLongPress, String actionId) {
        List<List<TextEditLayout.Cell>> updated = TextEditLayout.load(ims);
        if (rowIdx >= 0 && rowIdx < updated.size()) {
            List<TextEditLayout.Cell> r = updated.get(rowIdx);
            if (colIdx >= 0 && colIdx < r.size()) {
                if (forLongPress) {
                    r.get(colIdx).longAction = TextEditLayout.normalizeLong(actionId);
                } else {
                    r.get(colIdx).action = TextEditLayout.normalizePrimary(actionId);
                }
                TextEditLayout.save(ims, updated);
            }
        }
        dismissCellMenu(inputArea);
        rebuildPanelLive(ims);
    }

    private static void addInlineMenuButton(Context ctx, LinearLayout parent, String text, Runnable action) {
        boolean dark = ModUiStyle.isDark(ctx);
        int fill = dark ? Color.parseColor("#232836") : Color.parseColor("#FFFFFF");
        int stroke = dark ? Color.parseColor("#32394A") : Color.parseColor("#DCE3F0");
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setTextColor(ModUiStyle.primaryTextColor(ctx));
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        btn.setPadding(dp(ctx, 13), dp(ctx, 10), dp(ctx, 13), dp(ctx, 10));
        btn.setBackground(ModUiStyle.roundedRect(fill, dp(ctx, 12), dp(ctx, 1), stroke));
        btn.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 6);
        parent.addView(btn, lp);
    }

    private static boolean isPairSymbol(String s) {
        return "«»".equals(s) || "()".equals(s) || "[]".equals(s)
                || "{}".equals(s) || "\"\"".equals(s) || "''".equals(s);
    }

    static Drawable iconForAction(Context ctx, String actionId) {
        return iconForAction(ctx, actionId, Color.parseColor("#E5E7EB"));
    }

    static Drawable iconForAction(Context ctx, String actionId, int color) {
        if (actionId == null || TextEditLayout.isTextAction(actionId)) return null;
        switch (actionId) {
            case TextEditLayout.ACT_UNDO: return icon(ctx, IconType.UNDO, color);
            case TextEditLayout.ACT_REDO: return icon(ctx, IconType.REDO, color);
            case TextEditLayout.ACT_DOC_START: return icon(ctx, IconType.DOC_START, color);
            case TextEditLayout.ACT_DOC_END: return icon(ctx, IconType.DOC_END, color);
            case TextEditLayout.ACT_SELECT_LINE: return icon(ctx, IconType.SELECT_LINE, color);
            case TextEditLayout.ACT_CLIPBOARD: return icon(ctx, IconType.CLIPBOARD, color);
            case TextEditLayout.ACT_TAB: return icon(ctx, IconType.TAB, color);
            case TextEditLayout.ACT_BACKSPACE: return icon(ctx, IconType.BACKSPACE, color);
            case TextEditLayout.ACT_CUT: return icon(ctx, IconType.CUT, color);
            case TextEditLayout.ACT_PASTE: return icon(ctx, IconType.PASTE, color);
            case TextEditLayout.ACT_SELECT_ALL: return icon(ctx, IconType.SELECT_ALL, color);
            case TextEditLayout.ACT_COPY: return icon(ctx, IconType.COPY, color);
            case TextEditLayout.ACT_ENTER: return icon(ctx, IconType.ENTER, color);
            case TextEditLayout.ACT_LINE_START: return icon(ctx, IconType.LINE_START, color);
            case TextEditLayout.ACT_UP: return icon(ctx, IconType.UP, color);
            case TextEditLayout.ACT_LINE_END: return icon(ctx, IconType.LINE_END, color);
            case TextEditLayout.ACT_SELECT_WORD: return icon(ctx, IconType.SELECT_WORD, color);
            case TextEditLayout.ACT_LEFT: return icon(ctx, IconType.LEFT, color);
            case TextEditLayout.ACT_SELECT_MODE: return icon(ctx, IconType.SELECT_MODE, color);
            case TextEditLayout.ACT_RIGHT: return icon(ctx, IconType.RIGHT, color);
            case TextEditLayout.ACT_SPACE: return icon(ctx, IconType.SPACE, color);
            case TextEditLayout.ACT_WORD_LEFT: return icon(ctx, IconType.WORD_LEFT, color);
            case TextEditLayout.ACT_DOWN: return icon(ctx, IconType.DOWN, color);
            case TextEditLayout.ACT_WORD_RIGHT: return icon(ctx, IconType.WORD_RIGHT, color);
            case TextEditLayout.ACT_TTS_SPEAK: return icon(ctx, IconType.TTS_SPEAK, color);
            case TextEditLayout.ACT_TTS_CLIPBOARD: return icon(ctx, IconType.TTS_CLIPBOARD, color);
            case TextEditLayout.ACT_TTS_SHARE_AUDIO: return icon(ctx, IconType.TTS_SHARE_AUDIO, color);
            case TextEditLayout.ACT_TTS_PICK_VOICE: return icon(ctx, IconType.TTS_PICK_VOICE, color);
            case TextEditLayout.ACT_TTS_OPEN_APP: return icon(ctx, IconType.TTS_OPEN_APP, color);
            case TextEditLayout.ACT_HIDE_KEYBOARD: return icon(ctx, IconType.HIDE_KEYBOARD, color);
            case TextEditLayout.ACT_OPEN_SETTINGS: return icon(ctx, IconType.OPEN_SETTINGS, color);
            default: return null;
        }
    }

    static String labelForAction(String actionId) {
        if (actionId == null) return "";
        switch (actionId) {
            case TextEditLayout.ACT_DEL_WORD_LEFT: return "a←";
            case TextEditLayout.ACT_DEL_WORD_RIGHT: return "→b";
            case TextEditLayout.ACT_CLOSE_ABC: return I18n.tr("АБВ", "ABC", "ABC");
            case TextEditLayout.ACT_TOGGLE_CASE: return "Aa";
            case TextEditLayout.ACT_TTS_ADD_STRESS: return "а́";
            case TextEditLayout.ACT_EMPTY: return "";
            default: return TextEditLayout.shortLabel(actionId);
        }
    }

    private static GradientDrawable makeBorderBg(Context ctx, String fillHex, String strokeHex) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.parseColor(fillHex));
        d.setCornerRadius(dp(ctx, 8));
        d.setStroke(dp(ctx, 1), Color.parseColor(strokeHex));
        return d;
    }

    private static InputConnection ic(InputMethodService ims) {
        return ims == null ? null : ims.getCurrentInputConnection();
    }

    private static ExtractedText getExtracted(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return null;
        return c.getExtractedText(new ExtractedTextRequest(), 0);
    }

    private static void sendKey(InputMethodService ims, int keyCode, int meta) {
        InputConnection c = ic(ims);
        if (c == null) return;
        long now = SystemClock.uptimeMillis();
        c.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta));
        c.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta));
    }

    private static void moveHorizontal(InputMethodService ims, int dir, boolean byWord) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!selectMode) {
            int key = dir < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
            sendKey(ims, key, byWord ? KeyEvent.META_CTRL_ON : 0);
            return;
        }
        ExtractedText et = getExtracted(ims);
        if (et == null || et.text == null) {
            int key = dir < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
            sendKey(ims, key, KeyEvent.META_SHIFT_ON | (byWord ? KeyEvent.META_CTRL_ON : 0));
            return;
        }
        String s = et.text.toString();
        int len = s.length();
        int start = Math.max(0, Math.min(et.selectionStart, len));
        int end = Math.max(0, Math.min(et.selectionEnd, len));
        if (selAnchor < 0 || selAnchor > len) selAnchor = start;
        int cursor = (selAnchor == start) ? end : start;
        int next = cursor;
        if (!byWord) {
            next = Math.max(0, Math.min(len, cursor + dir));
        } else if (dir < 0) {
            while (next > 0 && Character.isWhitespace(s.charAt(next - 1))) next--;
            while (next > 0 && !Character.isWhitespace(s.charAt(next - 1))) next--;
        } else {
            while (next < len && Character.isWhitespace(s.charAt(next))) next++;
            while (next < len && !Character.isWhitespace(s.charAt(next))) next++;
        }
        c.setSelection(selAnchor, next);
    }

    private static void moveLineEdge(InputMethodService ims, boolean toStart) {
        InputConnection c = ic(ims);
        if (c == null) return;
        ExtractedText et = getExtracted(ims);
        if (et == null || et.text == null) {
            sendKey(ims, toStart ? KeyEvent.KEYCODE_MOVE_HOME : KeyEvent.KEYCODE_MOVE_END,
                    selectMode ? KeyEvent.META_SHIFT_ON : 0);
            return;
        }
        String s = et.text.toString();
        int len = s.length();
        int start = Math.max(0, Math.min(et.selectionStart, len));
        int end = Math.max(0, Math.min(et.selectionEnd, len));
        int cursor = (selectMode && selAnchor == start) ? end : start;
        int target;
        if (toStart) {
            int nl = s.lastIndexOf('\n', Math.max(0, cursor - 1));
            target = (nl < 0) ? 0 : nl + 1;
        } else {
            int nl = s.indexOf('\n', cursor);
            target = (nl < 0) ? len : nl;
        }
        if (selectMode) {
            if (selAnchor < 0 || selAnchor > len) selAnchor = start;
            c.setSelection(selAnchor, target);
        } else {
            c.setSelection(target, target);
        }
    }

    public static void performSelectAll(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.selectAll)) {
            sendKey(ims, KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON);
        }
    }

    public static void performCopy(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.copy)) {
            CharSequence sel = c.getSelectedText(0);
            if (sel != null && sel.length() > 0) {
                ClipboardManager cm = (ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", sel));
            } else {
                sendKey(ims, KeyEvent.KEYCODE_C, KeyEvent.META_CTRL_ON);
            }
        }
    }

    public static void performCut(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.cut)) {
            CharSequence sel = c.getSelectedText(0);
            if (sel != null && sel.length() > 0) {
                ClipboardManager cm = (ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("text", sel));
                c.commitText("", 1);
            } else {
                sendKey(ims, KeyEvent.KEYCODE_X, KeyEvent.META_CTRL_ON);
            }
        }
    }

    public static void performPaste(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.paste)) {
            ClipboardManager cm = (ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence txt = cm.getPrimaryClip().getItemAt(0).coerceToText(ims);
                if (txt != null) c.commitText(txt, 1);
            } else {
                sendKey(ims, KeyEvent.KEYCODE_V, KeyEvent.META_CTRL_ON);
            }
        }
    }

    public static void openClipboard(InputMethodService ims) {
        if (ims == null) return;
        try {
            Dialog dlg = ims.getWindow();
            View decor = (dlg != null && dlg.getWindow() != null) ? dlg.getWindow().getDecorView() : null;
            if (decor != null) {
                String localized = null;
                try {
                    int resId = ims.getResources().getIdentifier("clipboard", "string", ims.getPackageName());
                    if (resId != 0) localized = ims.getString(resId);
                } catch (Throwable ignored) {}

                View target = findClipboardToolbarButton(decor, localized);
                if (target != null) {
                    hide(ims);
                    final View btn = target;
                    // Post on the toolbar button's own handler (and keep TOUCH_TOKEN scoped on HANDLER)
                    // so hide()'s onViewDetachedFromWindow cleanup never cancels the clipboard click.
                    btn.postDelayed(() -> {
                        try {
                            if (!btn.performClick()) {
                                btn.callOnClick();
                            }
                            Log.i(TAG, "Opened SwiftKey clipboard via toolbar button");
                        } catch (Throwable t) {
                            Log.e(TAG, "Failed clicking clipboard toolbar button", t);
                        }
                    }, 40L);
                    return;
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "openClipboard lookup failed", t);
        }
        Log.w(TAG, "Clipboard toolbar button not found, falling back to paste");
        performPaste(ims);
    }

    private static View findClipboardToolbarButton(View root, String localizedLabel) {
        if (root == null) return null;
        if (OVERLAY_TAG.equals(root.getTag())) return null;
        if (root.getVisibility() != View.VISIBLE) return null;

        CharSequence cd = root.getContentDescription();
        if (cd != null && cd.length() > 0) {
            String s = cd.toString().trim();
            String lower = s.toLowerCase();
            boolean match = (localizedLabel != null && !localizedLabel.isEmpty()
                    && s.equalsIgnoreCase(localizedLabel.trim()))
                    || lower.contains("clipboard")
                    || lower.contains("буфер");
            if (match) {
                View clickable = root;
                while (clickable != null && !clickable.isClickable() && clickable.getParent() instanceof View) {
                    clickable = (View) clickable.getParent();
                }
                if (clickable != null && clickable.isClickable() && !OVERLAY_TAG.equals(clickable.getTag())) {
                    return clickable;
                }
                return root;
            }
        }

        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View found = findClipboardToolbarButton(vg.getChildAt(i), localizedLabel);
                if (found != null) return found;
            }
        }
        return null;
    }

    public static void performUndo(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.undo)) {
            sendKey(ims, KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON);
        }
    }

    public static void performRedo(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.redo)) {
            sendKey(ims, KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON);
        }
    }

    private static void moveToDocStart(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (selectMode) {
            ExtractedText et = getExtracted(ims);
            int anchor = (selAnchor >= 0) ? selAnchor : (et != null ? Math.max(0, et.selectionStart) : 0);
            c.setSelection(anchor, 0);
        } else {
            c.setSelection(0, 0);
        }
    }

    private static void moveToDocEnd(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        ExtractedText et = getExtracted(ims);
        if (et != null && et.text != null) {
            int len = et.text.length();
            if (selectMode) {
                int anchor = (selAnchor >= 0) ? selAnchor : Math.max(0, et.selectionStart);
                c.setSelection(anchor, len);
            } else {
                c.setSelection(len, len);
            }
        } else {
            sendKey(ims, KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON | (selectMode ? KeyEvent.META_SHIFT_ON : 0));
        }
    }

    private static void selectCurrentLine(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        ExtractedText et = getExtracted(ims);
        if (et != null && et.text != null) {
            String s = et.text.toString();
            int len = s.length();
            int pos = Math.max(0, Math.min(et.selectionStart, len));
            int nlStart = s.lastIndexOf('\n', Math.max(0, pos - 1));
            int start = (nlStart < 0) ? 0 : nlStart + 1;
            int nlEnd = s.indexOf('\n', pos);
            int end = (nlEnd < 0) ? len : nlEnd;
            c.setSelection(start, end);
            return;
        }
        sendKey(ims, KeyEvent.KEYCODE_MOVE_HOME, 0);
        sendKey(ims, KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_SHIFT_ON);
    }

    private static void selectCurrentWord(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        ExtractedText et = getExtracted(ims);
        if (et == null || et.text == null) return;
        String s = et.text.toString();
        int pos = Math.max(0, Math.min(et.selectionStart, s.length()));
        int start = pos;
        while (start > 0 && !Character.isWhitespace(s.charAt(start - 1))) start--;
        int end = pos;
        while (end < s.length() && !Character.isWhitespace(s.charAt(end))) end++;
        if (end > start) {
            c.setSelection(start, end);
        }
    }

    private static void toggleCase(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        CharSequence sel = c.getSelectedText(0);
        if (sel == null || sel.length() == 0) {
            selectCurrentWord(ims);
            sel = c.getSelectedText(0);
        }
        if (sel == null || sel.length() == 0) return;
        String s = sel.toString();
        String next;
        if (s.equals(s.toLowerCase())) {
            next = Character.toUpperCase(s.charAt(0)) + s.substring(1).toLowerCase();
        } else if (s.equals(s.toUpperCase())) {
            next = s.toLowerCase();
        } else {
            next = s.toUpperCase();
        }
        c.commitText(next, 1);
    }

    private static void deleteWordLeft(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        CharSequence before = c.getTextBeforeCursor(64, 0);
        if (before == null || before.length() == 0) return;
        int i = before.length();
        while (i > 0 && Character.isWhitespace(before.charAt(i - 1))) i--;
        while (i > 0 && !Character.isWhitespace(before.charAt(i - 1))) i--;
        int count = before.length() - i;
        if (count > 0) c.deleteSurroundingText(count, 0);
    }

    private static void deleteWordRight(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        CharSequence after = c.getTextAfterCursor(64, 0);
        if (after == null || after.length() == 0) return;
        int i = 0;
        while (i < after.length() && Character.isWhitespace(after.charAt(i))) i++;
        while (i < after.length() && !Character.isWhitespace(after.charAt(i))) i++;
        if (i > 0) c.deleteSurroundingText(0, i);
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    private enum IconType {
        UNDO, REDO, DOC_START, DOC_END, SELECT_LINE, CLIPBOARD,
        TAB, BACKSPACE, CUT, PASTE, SELECT_ALL, COPY,
        ENTER, LINE_START, UP, LINE_END,
        SELECT_WORD, LEFT, SELECT_MODE, RIGHT,
        SPACE, WORD_LEFT, DOWN, WORD_RIGHT,
        TTS_SPEAK, TTS_CLIPBOARD, TTS_SHARE_AUDIO, TTS_PICK_VOICE, TTS_OPEN_APP, HIDE_KEYBOARD, OPEN_SETTINGS
    }

    private static Drawable icon(Context ctx, IconType type, int color) {
        return new KeyIconDrawable(ctx, type, color);
    }

    /** Uniform 24x24 vector line-art icons scaling stroke proportionally for main and corner hints. */
    private static final class KeyIconDrawable extends Drawable {
        private final Paint paint;
        private final Paint fillPaint;
        private final IconType type;

        KeyIconDrawable(Context ctx, IconType type, int color) {
            this.type = type;
            float d = ctx.getResources().getDisplayMetrics().density;
            paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(color);
            paint.setStrokeWidth(Math.max(2f, d * 1.8f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()) / 24f;
            paint.setStrokeWidth(Math.max(1.4f, s * 2.0f));
            float ox = b.left + (b.width() - 24f * s) * 0.5f;
            float oy = b.top + (b.height() - 24f * s) * 0.5f;
            c.save();
            c.translate(ox, oy);

            Path p = new Path();
            switch (type) {
                case UNDO:
                    p.moveTo(9 * s, 7 * s); p.lineTo(4 * s, 11 * s); p.lineTo(9 * s, 15 * s);
                    c.drawPath(p, paint);
                    p.reset();
                    p.moveTo(5 * s, 11 * s); p.lineTo(14.5f * s, 11 * s);
                    p.cubicTo(19 * s, 11 * s, 19 * s, 18 * s, 14.5f * s, 18 * s);
                    p.lineTo(11 * s, 18 * s);
                    c.drawPath(p, paint);
                    break;
                case REDO:
                    p.moveTo(15 * s, 7 * s); p.lineTo(20 * s, 11 * s); p.lineTo(15 * s, 15 * s);
                    c.drawPath(p, paint);
                    p.reset();
                    p.moveTo(19 * s, 11 * s); p.lineTo(9.5f * s, 11 * s);
                    p.cubicTo(5 * s, 11 * s, 5 * s, 18 * s, 9.5f * s, 18 * s);
                    p.lineTo(13 * s, 18 * s);
                    c.drawPath(p, paint);
                    break;
                case DOC_START:
                    c.drawLine(5 * s, 5 * s, 19 * s, 5 * s, paint);
                    c.drawLine(12 * s, 8 * s, 12 * s, 20 * s, paint);
                    p.moveTo(7 * s, 13 * s); p.lineTo(12 * s, 8 * s); p.lineTo(17 * s, 13 * s);
                    c.drawPath(p, paint);
                    break;
                case DOC_END:
                    c.drawLine(5 * s, 19 * s, 19 * s, 19 * s, paint);
                    c.drawLine(12 * s, 4 * s, 12 * s, 16 * s, paint);
                    p.moveTo(7 * s, 11 * s); p.lineTo(12 * s, 16 * s); p.lineTo(17 * s, 11 * s);
                    c.drawPath(p, paint);
                    break;
                case SELECT_LINE:
                    c.drawLine(4 * s, 7 * s, 20 * s, 7 * s, paint);
                    c.drawLine(4 * s, 12 * s, 20 * s, 12 * s, paint);
                    c.drawLine(4 * s, 17 * s, 15 * s, 17 * s, paint);
                    break;
                case CLIPBOARD:
                    c.drawRoundRect(new RectF(5 * s, 5 * s, 19 * s, 21 * s), 2 * s, 2 * s, paint);
                    c.drawRoundRect(new RectF(9 * s, 3 * s, 15 * s, 6.5f * s), 1.2f * s, 1.2f * s, paint);
                    c.drawLine(8.5f * s, 11 * s, 15.5f * s, 11 * s, paint);
                    c.drawLine(8.5f * s, 14.5f * s, 15.5f * s, 14.5f * s, paint);
                    c.drawLine(8.5f * s, 18 * s, 13 * s, 18 * s, paint);
                    break;
                case TAB:
                    p.moveTo(6 * s, 6 * s); p.lineTo(12 * s, 12 * s); p.lineTo(6 * s, 18 * s);
                    p.moveTo(12 * s, 6 * s); p.lineTo(18 * s, 12 * s); p.lineTo(12 * s, 18 * s);
                    c.drawPath(p, paint);
                    break;
                case BACKSPACE:
                    p.moveTo(9 * s, 6 * s); p.lineTo(20 * s, 6 * s); p.lineTo(20 * s, 18 * s);
                    p.lineTo(9 * s, 18 * s); p.lineTo(3.5f * s, 12 * s); p.close();
                    c.drawPath(p, paint);
                    c.drawLine(11.5f * s, 9.5f * s, 16.5f * s, 14.5f * s, paint);
                    c.drawLine(16.5f * s, 9.5f * s, 11.5f * s, 14.5f * s, paint);
                    break;
                case CUT:
                    c.drawCircle(7.5f * s, 17 * s, 2.6f * s, paint);
                    c.drawCircle(16.5f * s, 17 * s, 2.6f * s, paint);
                    c.drawLine(9 * s, 14.8f * s, 17 * s, 5 * s, paint);
                    c.drawLine(15 * s, 14.8f * s, 7 * s, 5 * s, paint);
                    break;
                case PASTE:
                    c.drawRoundRect(new RectF(5 * s, 5 * s, 19 * s, 21 * s), 2 * s, 2 * s, paint);
                    c.drawRoundRect(new RectF(9 * s, 3 * s, 15 * s, 6.5f * s), 1.2f * s, 1.2f * s, paint);
                    c.drawLine(12 * s, 9.5f * s, 12 * s, 17.5f * s, paint);
                    p.moveTo(9 * s, 14.5f * s); p.lineTo(12 * s, 17.5f * s); p.lineTo(15 * s, 14.5f * s);
                    c.drawPath(p, paint);
                    break;
                case SELECT_ALL:
                    // Corner brackets
                    p.moveTo(4 * s, 8 * s); p.lineTo(4 * s, 4 * s); p.lineTo(8 * s, 4 * s);
                    p.moveTo(16 * s, 4 * s); p.lineTo(20 * s, 4 * s); p.lineTo(20 * s, 8 * s);
                    p.moveTo(20 * s, 16 * s); p.lineTo(20 * s, 20 * s); p.lineTo(16 * s, 20 * s);
                    p.moveTo(8 * s, 20 * s); p.lineTo(4 * s, 20 * s); p.lineTo(4 * s, 16 * s);
                    c.drawPath(p, paint);
                    c.drawLine(8 * s, 9 * s, 16 * s, 9 * s, paint);
                    c.drawLine(8 * s, 12 * s, 16 * s, 12 * s, paint);
                    c.drawLine(8 * s, 15 * s, 13 * s, 15 * s, paint);
                    break;
                case COPY:
                    c.drawRoundRect(new RectF(8 * s, 8 * s, 19 * s, 20 * s), 1.8f * s, 1.8f * s, paint);
                    p.moveTo(16 * s, 8 * s); p.lineTo(16 * s, 5 * s); p.lineTo(5 * s, 5 * s);
                    p.lineTo(5 * s, 16 * s); p.lineTo(8 * s, 16 * s);
                    c.drawPath(p, paint);
                    break;
                case ENTER:
                    p.moveTo(19 * s, 6 * s); p.lineTo(19 * s, 14 * s); p.lineTo(6 * s, 14 * s);
                    c.drawPath(p, paint);
                    p.reset();
                    p.moveTo(10 * s, 10 * s); p.lineTo(6 * s, 14 * s); p.lineTo(10 * s, 18 * s);
                    c.drawPath(p, paint);
                    break;
                case LINE_START:
                    c.drawLine(5 * s, 6 * s, 5 * s, 18 * s, paint);
                    c.drawLine(9 * s, 12 * s, 20 * s, 12 * s, paint);
                    p.moveTo(14 * s, 7 * s); p.lineTo(9 * s, 12 * s); p.lineTo(14 * s, 17 * s);
                    c.drawPath(p, paint);
                    break;
                case LINE_END:
                    c.drawLine(19 * s, 6 * s, 19 * s, 18 * s, paint);
                    c.drawLine(4 * s, 12 * s, 15 * s, 12 * s, paint);
                    p.moveTo(10 * s, 7 * s); p.lineTo(15 * s, 12 * s); p.lineTo(10 * s, 17 * s);
                    c.drawPath(p, paint);
                    break;
                case UP:
                    p.moveTo(5 * s, 15 * s); p.lineTo(12 * s, 8 * s); p.lineTo(19 * s, 15 * s);
                    c.drawPath(p, paint);
                    break;
                case DOWN:
                    p.moveTo(5 * s, 9 * s); p.lineTo(12 * s, 16 * s); p.lineTo(19 * s, 9 * s);
                    c.drawPath(p, paint);
                    break;
                case LEFT:
                    p.moveTo(15 * s, 5 * s); p.lineTo(8 * s, 12 * s); p.lineTo(15 * s, 19 * s);
                    c.drawPath(p, paint);
                    break;
                case RIGHT:
                    p.moveTo(9 * s, 5 * s); p.lineTo(16 * s, 12 * s); p.lineTo(9 * s, 19 * s);
                    c.drawPath(p, paint);
                    break;
                case SELECT_MODE:
                    p.moveTo(7 * s, 7 * s); p.lineTo(2.5f * s, 12 * s); p.lineTo(7 * s, 17 * s);
                    p.moveTo(17 * s, 7 * s); p.lineTo(21.5f * s, 12 * s); p.lineTo(17 * s, 17 * s);
                    c.drawPath(p, paint);
                    c.drawCircle(8.5f * s, 12 * s, 1.3f * s, fillPaint);
                    c.drawCircle(12f * s, 12 * s, 1.3f * s, fillPaint);
                    c.drawCircle(15.5f * s, 12 * s, 1.3f * s, fillPaint);
                    break;
                case SELECT_WORD:
                    p.moveTo(5 * s, 19 * s); p.lineTo(7 * s, 13 * s); p.lineTo(16 * s, 4 * s);
                    p.lineTo(20 * s, 8 * s); p.lineTo(11 * s, 17 * s); p.close();
                    c.drawPath(p, paint);
                    c.drawLine(14 * s, 19 * s, 20 * s, 19 * s, paint);
                    break;
                case SPACE:
                    p.moveTo(4 * s, 11 * s); p.lineTo(4 * s, 15 * s); p.lineTo(20 * s, 15 * s); p.lineTo(20 * s, 11 * s);
                    c.drawPath(p, paint);
                    break;
                case WORD_LEFT:
                    c.drawLine(5 * s, 12 * s, 19 * s, 12 * s, paint);
                    p.moveTo(11 * s, 6 * s); p.lineTo(5 * s, 12 * s); p.lineTo(11 * s, 18 * s);
                    c.drawPath(p, paint);
                    break;
                case WORD_RIGHT:
                    c.drawLine(5 * s, 12 * s, 19 * s, 12 * s, paint);
                    p.moveTo(13 * s, 6 * s); p.lineTo(19 * s, 12 * s); p.lineTo(13 * s, 18 * s);
                    c.drawPath(p, paint);
                    break;
                case TTS_SPEAK:
                    p.moveTo(4 * s, 9.5f * s); p.lineTo(7.5f * s, 9.5f * s); p.lineTo(12 * s, 5.5f * s);
                    p.lineTo(12 * s, 18.5f * s); p.lineTo(7.5f * s, 14.5f * s); p.lineTo(4 * s, 14.5f * s); p.close();
                    c.drawPath(p, paint);
                    c.drawArc(new RectF(13.2f * s, 8.2f * s, 17.4f * s, 15.8f * s), -55, 110, false, paint);
                    c.drawArc(new RectF(14.5f * s, 5.2f * s, 20.6f * s, 18.8f * s), -55, 110, false, paint);
                    break;
                case TTS_CLIPBOARD:
                    c.drawRoundRect(new RectF(4 * s, 5 * s, 15.5f * s, 20 * s), 2 * s, 2 * s, paint);
                    c.drawRoundRect(new RectF(7.2f * s, 3 * s, 12.3f * s, 6 * s), 1 * s, 1 * s, paint);
                    c.drawArc(new RectF(14.2f * s, 9.5f * s, 18.4f * s, 16.5f * s), -55, 110, false, paint);
                    c.drawArc(new RectF(15.5f * s, 7f * s, 21f * s, 19f * s), -55, 110, false, paint);
                    break;
                case TTS_SHARE_AUDIO:
                    c.drawLine(5 * s, 11 * s, 5 * s, 16 * s, paint);
                    c.drawLine(9 * s, 8 * s, 9 * s, 19 * s, paint);
                    c.drawLine(13 * s, 10 * s, 13 * s, 17 * s, paint);
                    p.moveTo(15.5f * s, 8 * s); p.lineTo(19 * s, 4.5f * s); p.lineTo(21.5f * s, 7 * s);
                    c.drawPath(p, paint);
                    c.drawLine(19 * s, 4.5f * s, 19 * s, 14 * s, paint);
                    break;
                case TTS_PICK_VOICE:
                    c.drawCircle(9.5f * s, 8.5f * s, 3.2f * s, paint);
                    c.drawArc(new RectF(4 * s, 13.5f * s, 15 * s, 21.5f * s), 180, 180, false, paint);
                    c.drawArc(new RectF(14.5f * s, 6.5f * s, 19.5f * s, 13.5f * s), -55, 110, false, paint);
                    c.drawArc(new RectF(16f * s, 4.5f * s, 21.8f * s, 15.5f * s), -55, 110, false, paint);
                    break;
                case TTS_OPEN_APP:
                    c.drawRoundRect(new RectF(4 * s, 5 * s, 20 * s, 19 * s), 2.5f * s, 2.5f * s, paint);
                    c.drawLine(8 * s, 10 * s, 8 * s, 14 * s, paint);
                    c.drawLine(12 * s, 8 * s, 12 * s, 16 * s, paint);
                    c.drawLine(16 * s, 10 * s, 16 * s, 14 * s, paint);
                    break;
                case HIDE_KEYBOARD:
                    c.drawRoundRect(new RectF(3.5f * s, 4.5f * s, 20.5f * s, 13.5f * s), 2 * s, 2 * s, paint);
                    c.drawLine(8 * s, 9 * s, 16 * s, 9 * s, paint);
                    p.moveTo(8.5f * s, 17 * s); p.lineTo(12 * s, 20.2f * s); p.lineTo(15.5f * s, 17 * s);
                    c.drawPath(p, paint);
                    break;
                case OPEN_SETTINGS:
                    c.drawCircle(12 * s, 12 * s, 3.2f * s, paint);
                    c.drawCircle(12 * s, 12 * s, 7.2f * s, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4.0;
                        float x1 = (float) (12 + Math.cos(a) * 7.2) * s;
                        float y1 = (float) (12 + Math.sin(a) * 7.2) * s;
                        float x2 = (float) (12 + Math.cos(a) * 9.5) * s;
                        float y2 = (float) (12 + Math.sin(a) * 9.5) * s;
                        c.drawLine(x1, y1, x2, y2, paint);
                    }
                    break;
            }
            c.restore();
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); fillPaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); fillPaint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
