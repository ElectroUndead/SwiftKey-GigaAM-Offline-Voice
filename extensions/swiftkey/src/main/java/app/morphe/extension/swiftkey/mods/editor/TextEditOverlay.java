package app.morphe.extension.swiftkey.mods.editor;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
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
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.lang.ref.WeakReference;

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

    private static volatile boolean visible = false;
    private static volatile boolean selectMode = false;
    private static int selAnchor = -1;
    private static WeakReference<View> overlayRef = new WeakReference<>(null);
    private static WeakReference<TextView> selectBtnRef = new WeakReference<>(null);

    // Spacebar swipe-down gesture tracking
    private static boolean trackingSwipe = false;
    private static float downX = 0f;
    private static float downY = 0f;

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
        if (!isPatchEnabled() || !ModSettings.textEditPanel()) {
            trackingSwipe = false;
            return false;
        }
        if (isVisible()) {
            trackingSwipe = false;
            return false;
        }
        int action = ev.getActionMasked();
        float density = ims.getResources().getDisplayMetrics().density;

        if (action == MotionEvent.ACTION_DOWN) {
            View inputArea = win.getDecorView().findViewById(android.R.id.inputArea);
            if (inputArea == null || inputArea.getWidth() <= 0 || inputArea.getHeight() <= 0) {
                trackingSwipe = false;
                return false;
            }
            int[] loc = new int[2];
            inputArea.getLocationOnScreen(loc);
            float rx = ev.getRawX() - loc[0];
            float ry = ev.getRawY() - loc[1];
            int w = inputArea.getWidth();
            int h = inputArea.getHeight();
            boolean inSpaceX = rx >= w * 0.22f && rx <= w * 0.78f;
            boolean inSpaceY = ry >= h * 0.72f && ry <= h;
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
            float minDy = 36f * density;
            if (dy >= minDy && Math.abs(dy) > Math.abs(dx) * 1.5f) {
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
            if (Math.abs(dx) > 40f * density && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                trackingSwipe = false;
            }
            return false;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            trackingSwipe = false;
        }
        return false;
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
                View panel = buildPanel(ims);
                panel.setTag(OVERLAY_TAG);

                int kbH = 0;
                if (inputArea.getChildCount() > 0) {
                    View first = inputArea.getChildAt(0);
                    if (first != null) kbH = first.getHeight();
                }
                int minH = dp(ims, 250);
                int maxH = dp(ims, 390);
                int panelH = (kbH >= minH && kbH <= maxH) ? kbH : dp(ims, 300);

                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, panelH);
                lp.gravity = Gravity.BOTTOM;
                inputArea.addView(panel, lp);
                overlayRef = new WeakReference<>(panel);
                visible = true;
                Log.i(TAG, "TextEditOverlay shown (5x6)");
            } catch (Throwable t) {
                Log.e(TAG, "Failed to show TextEditOverlay", t);
            }
        });
    }

    public static void hide(InputMethodService ims) {
        HANDLER.post(() -> {
            visible = false;
            selectMode = false;
            selAnchor = -1;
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
                        }
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    private static View buildPanel(InputMethodService ims) {
        Context ctx = ims;
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0C0F"));
        int pad = dp(ctx, 6);
        root.setPadding(pad, dp(ctx, 4), pad, dp(ctx, 46));
        root.setClickable(true);
        root.setFocusable(true);

        // Row 1: Undo, Redo, Doc Start, Doc End, Select Line, Paste (monochrome vector icon)
        LinearLayout r1 = makeRow(ctx);
        r1.addView(makeKey(ctx, "↶", 1f, false, false, null, () -> performUndo(ims)));
        r1.addView(makeKey(ctx, "↷", 1f, false, false, null, () -> performRedo(ims)));
        r1.addView(makeKey(ctx, "⤒", 1f, false, false, null, () -> moveToDocStart(ims)));
        r1.addView(makeKey(ctx, "⤓", 1f, false, false, null, () -> moveToDocEnd(ims)));
        r1.addView(makeKey(ctx, "≡", 1f, false, false, null, () -> selectCurrentLine(ims)));
        r1.addView(makeKey(ctx, "", 1f, false, false, new ClipboardVectorDrawable(ctx), () -> performPaste(ims)));
        root.addView(r1, rowLp(ctx));

        // Row 2: Tab, Backspace, Cut, Paste, Select All, Copy
        LinearLayout r2 = makeRow(ctx);
        r2.addView(makeKey(ctx, "»", 1f, false, false, null, () -> {
            InputConnection c = ic(ims);
            if (c != null) c.commitText("\t", 1);
        }));
        r2.addView(makeKey(ctx, "⌫", 1f, true, false, null, () -> sendKey(ims, KeyEvent.KEYCODE_DEL, 0)));
        r2.addView(makeKey(ctx, "✂", 1f, false, false, null, () -> performCut(ims)));
        r2.addView(makeKey(ctx, "⎘", 1f, false, false, null, () -> performPaste(ims)));
        r2.addView(makeKey(ctx, "⛶", 1f, false, false, null, () -> performSelectAll(ims)));
        r2.addView(makeKey(ctx, "❐", 1f, false, false, null, () -> performCopy(ims)));
        root.addView(r2, rowLp(ctx));

        // Row 3: Enter, Del Word Left, Del Word Right | Home, Up, End
        LinearLayout r3 = makeRow(ctx);
        r3.addView(makeKey(ctx, "↵", 1f, false, false, null, () -> sendKey(ims, KeyEvent.KEYCODE_ENTER, 0)));
        r3.addView(makeKey(ctx, "a←", 1f, true, false, null, () -> deleteWordLeft(ims)));
        r3.addView(makeKey(ctx, "→b", 1f, true, false, null, () -> deleteWordRight(ims)));
        r3.addView(makeKey(ctx, "|←", 1f, false, false, null, () -> moveLineEdge(ims, true)));
        r3.addView(makeKey(ctx, "∧", 1f, true, false, null, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_UP, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        r3.addView(makeKey(ctx, "→|", 1f, false, false, null, () -> moveLineEdge(ims, false)));
        root.addView(r3, rowLp(ctx));

        // Row 4: ABC, Case Toggle (Aa), Select Word (✎) | Left, Select Toggle (<···>), Right
        LinearLayout r4 = makeRow(ctx);
        r4.addView(makeKey(ctx, "АБВ", 1f, false, false, null, () -> hide(ims)));
        r4.addView(makeKey(ctx, "Aa", 1f, false, false, null, () -> toggleCase(ims)));
        r4.addView(makeKey(ctx, "✎", 1f, false, false, null, () -> selectCurrentWord(ims)));
        r4.addView(makeKey(ctx, "‹", 1f, true, false, null, () -> moveHorizontal(ims, -1, false)));
        TextView selBtn = makeKey(ctx, "<···>", 1f, false, false, null, () -> {
            selectMode = !selectMode;
            if (selectMode) {
                ExtractedText et = getExtracted(ims);
                selAnchor = (et != null) ? Math.max(0, et.selectionStart) : -1;
            } else {
                selAnchor = -1;
            }
            updateSelectButtonStyle();
        });
        selectBtnRef = new WeakReference<>(selBtn);
        r4.addView(selBtn);
        r4.addView(makeKey(ctx, "›", 1f, true, false, null, () -> moveHorizontal(ims, 1, false)));
        root.addView(r4, rowLp(ctx));

        // Row 5: Wide Spacebar (weight 3) | Word Left, Down, Word Right
        LinearLayout r5 = makeRow(ctx);
        r5.addView(makeKey(ctx, "␣", 3f, false, true, null, () -> {
            InputConnection c = ic(ims);
            if (c != null) c.commitText(" ", 1);
        }));
        r5.addView(makeKey(ctx, "←", 1f, true, false, null, () -> moveHorizontal(ims, -1, true)));
        r5.addView(makeKey(ctx, "∨", 1f, true, false, null, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_DOWN, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        r5.addView(makeKey(ctx, "→", 1f, true, false, null, () -> moveHorizontal(ims, 1, true)));
        root.addView(r5, rowLp(ctx));

        return root;
    }

    private static void updateSelectButtonStyle() {
        TextView btn = selectBtnRef.get();
        if (btn == null) return;
        Context ctx = btn.getContext();
        if (selectMode) {
            btn.setBackground(makeBorderBg(ctx, "#1E293B", "#60A5FA"));
            btn.setTextColor(Color.parseColor("#93C5FD"));
        } else {
            btn.setBackground(null);
            btn.setTextColor(Color.parseColor("#E5E7EB"));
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

    private static TextView makeKey(Context ctx, String label, float weight, boolean repeatable,
                                    boolean bordered, Drawable icon, Runnable action) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(Color.parseColor("#E5E7EB"));
        float sp = label.length() >= 3 ? 15f : 20f;
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(Typeface.DEFAULT);
        if (icon != null) {
            int sz = dp(ctx, 22);
            icon.setBounds(0, 0, sz, sz);
            tv.setCompoundDrawables(null, icon, null, null);
            tv.setPadding(0, dp(ctx, 14), 0, 0);
        }
        Drawable normalBg = bordered ? makeBorderBg(ctx, "#111318", "#4B5563") : null;
        Drawable pressedBg = makeBorderBg(ctx, "#2A3242", "#60A5FA");
        tv.setBackground(normalBg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        int m = dp(ctx, 2);
        lp.setMargins(m, m, m, m);
        tv.setLayoutParams(lp);

        if (repeatable) {
            final Runnable[] repeatTask = new Runnable[1];
            repeatTask[0] = () -> {
                tv.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                action.run();
                HANDLER.postDelayed(repeatTask[0], 70L);
            };
            tv.setOnTouchListener((v, ev) -> {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    v.setBackground(pressedBg);
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                    action.run();
                    HANDLER.postDelayed(repeatTask[0], 320L);
                    return true;
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setBackground(normalBg);
                    HANDLER.removeCallbacks(repeatTask[0]);
                    return true;
                }
                return false;
            });
        } else {
            tv.setOnTouchListener((v, ev) -> {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    v.setBackground(pressedBg);
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    if (v == selectBtnRef.get() && selectMode) {
                        updateSelectButtonStyle();
                    } else {
                        v.setBackground(normalBg);
                    }
                }
                return false;
            });
            tv.setOnClickListener(v -> action.run());
        }
        return tv;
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

    private static void performSelectAll(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.selectAll)) {
            sendKey(ims, KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON);
        }
    }

    private static void performCopy(InputMethodService ims) {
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

    private static void performCut(InputMethodService ims) {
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

    private static void performPaste(InputMethodService ims) {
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

    private static void performUndo(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (!c.performContextMenuAction(android.R.id.undo)) {
            sendKey(ims, KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON);
        }
    }

    private static void performRedo(InputMethodService ims) {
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

    /** Monochrome outline clipboard icon drawn via Canvas (matches other line-art keys). */
    private static final class ClipboardVectorDrawable extends Drawable {
        private final Paint paint;
        private final float stroke;

        ClipboardVectorDrawable(Context ctx) {
            paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(Color.parseColor("#E5E7EB"));
            stroke = Math.max(2f, ctx.getResources().getDisplayMetrics().density * 1.6f);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width();
            float h = b.height();
            float l = b.left + w * 0.16f;
            float r = b.right - w * 0.16f;
            float t = b.top + h * 0.16f;
            float bot = b.bottom - h * 0.08f;
            float rad = w * 0.10f;
            // Board body
            canvas.drawRoundRect(new RectF(l, t, r, bot), rad, rad, paint);
            // Top clip
            float cl = b.left + w * 0.34f;
            float cr = b.right - w * 0.34f;
            canvas.drawRoundRect(new RectF(cl, b.top + h * 0.06f, cr, t + h * 0.10f), rad * 0.6f, rad * 0.6f, paint);
            // 3 subtle lines inside
            float il = l + w * 0.14f;
            float ir = r - w * 0.14f;
            canvas.drawLine(il, b.top + h * 0.44f, ir, b.top + h * 0.44f, paint);
            canvas.drawLine(il, b.top + h * 0.60f, ir, b.top + h * 0.60f, paint);
            canvas.drawLine(il, b.top + h * 0.76f, il + (ir - il) * 0.65f, b.top + h * 0.76f, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
