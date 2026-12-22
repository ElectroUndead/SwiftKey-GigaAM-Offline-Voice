package app.morphe.extension.swiftkey.mods.editor;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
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

import java.lang.ref.WeakReference;

/**
 * Native 5x6 text editing overlay inspired by My Keyboard:
 * 3x3 cursor/selection D-pad on the right (with <···> select toggle in the center),
 * wide spacebar on the bottom-left, Undo/Redo, Doc Start/End, Tab, Backspace,
 * Cut/Copy/Paste/Select All, word delete (a← / →b), line select, case toggle, word select.
 * Triggered by a downward swipe on the spacebar zone.
 */
public final class TextEditOverlay {
    private static final String TAG = "SwiftKeyTextEdit";
    private static final String OVERLAY_TAG = "swiftkey_studio_text_edit_overlay";

    private static volatile boolean visible = false;
    private static volatile boolean selectMode = false;
    private static WeakReference<View> overlayRef = new WeakReference<>(null);
    private static WeakReference<TextView> selectBtnRef = new WeakReference<>(null);

    // Spacebar swipe-down gesture tracking
    private static boolean trackingSwipe = false;
    private static float downX = 0f;
    private static float downY = 0f;

    private static final Handler HANDLER = new Handler(Looper.getMainLooper());

    private TextEditOverlay() {}

    public static boolean isVisible() {
        View v = overlayRef.get();
        return visible && v != null && v.getParent() != null && v.getVisibility() == View.VISIBLE;
    }

    public static boolean handleWindowTouch(InputMethodService ims, Window win, MotionEvent ev) {
        if (ims == null || win == null || ev == null) return false;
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

        // Row 1: Undo, Redo, Doc Start, Doc End, Select Line, Paste
        LinearLayout r1 = makeRow(ctx);
        r1.addView(makeKey(ctx, "↶", 1f, false, false, () -> performUndo(ims)));
        r1.addView(makeKey(ctx, "↷", 1f, false, false, () -> performRedo(ims)));
        r1.addView(makeKey(ctx, "⤒", 1f, false, false, () -> moveToDocStart(ims)));
        r1.addView(makeKey(ctx, "⤓", 1f, false, false, () -> moveToDocEnd(ims)));
        r1.addView(makeKey(ctx, "≡", 1f, false, false, () -> selectCurrentLine(ims)));
        r1.addView(makeKey(ctx, "📋", 1f, false, false, () -> performContextMenu(ims, android.R.id.paste)));
        root.addView(r1, rowLp(ctx));

        // Row 2: Tab, Backspace, Cut, Paste, Select All, Copy
        LinearLayout r2 = makeRow(ctx);
        r2.addView(makeKey(ctx, "»", 1f, false, false, () -> {
            InputConnection c = ic(ims);
            if (c != null) c.commitText("\t", 1);
        }));
        r2.addView(makeKey(ctx, "⌫", 1f, true, false, () -> sendKey(ims, KeyEvent.KEYCODE_DEL, 0)));
        r2.addView(makeKey(ctx, "✂", 1f, false, false, () -> performCut(ims)));
        r2.addView(makeKey(ctx, "⎘", 1f, false, false, () -> performPaste(ims)));
        r2.addView(makeKey(ctx, "⛶", 1f, false, false, () -> performSelectAll(ims)));
        r2.addView(makeKey(ctx, "❐", 1f, false, false, () -> performCopy(ims)));
        root.addView(r2, rowLp(ctx));

        // Row 3: Enter, Del Word Left, Del Word Right | Home, Up, End
        LinearLayout r3 = makeRow(ctx);
        r3.addView(makeKey(ctx, "↵", 1f, false, false, () -> sendKey(ims, KeyEvent.KEYCODE_ENTER, 0)));
        r3.addView(makeKey(ctx, "a←", 1f, true, false, () -> deleteWordLeft(ims)));
        r3.addView(makeKey(ctx, "→b", 1f, true, false, () -> deleteWordRight(ims)));
        r3.addView(makeKey(ctx, "|←", 1f, false, false, () -> sendKey(ims, KeyEvent.KEYCODE_MOVE_HOME, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        r3.addView(makeKey(ctx, "∧", 1f, true, false, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_UP, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        r3.addView(makeKey(ctx, "→|", 1f, false, false, () -> sendKey(ims, KeyEvent.KEYCODE_MOVE_END, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        root.addView(r3, rowLp(ctx));

        // Row 4: ABC, Case Toggle (Aa), Select Word (✎) | Left, Select Toggle (<···>), Right
        LinearLayout r4 = makeRow(ctx);
        r4.addView(makeKey(ctx, "АБВ", 1f, false, false, () -> hide(ims)));
        r4.addView(makeKey(ctx, "Aa", 1f, false, false, () -> toggleCase(ims)));
        r4.addView(makeKey(ctx, "✎", 1f, false, false, () -> selectCurrentWord(ims)));
        r4.addView(makeKey(ctx, "‹", 1f, true, false, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_LEFT, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        TextView selBtn = makeKey(ctx, "<···>", 1f, false, false, () -> {
            selectMode = !selectMode;
            updateSelectButtonStyle();
        });
        selectBtnRef = new WeakReference<>(selBtn);
        r4.addView(selBtn);
        r4.addView(makeKey(ctx, "›", 1f, true, false, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_RIGHT, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        root.addView(r4, rowLp(ctx));

        // Row 5: Wide Spacebar (weight 3) | Word Left, Down, Word Right
        LinearLayout r5 = makeRow(ctx);
        r5.addView(makeKey(ctx, "␣", 3f, false, true, () -> {
            InputConnection c = ic(ims);
            if (c != null) c.commitText(" ", 1);
        }));
        r5.addView(makeKey(ctx, "←", 1f, true, false, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_CTRL_ON | (selectMode ? KeyEvent.META_SHIFT_ON : 0))));
        r5.addView(makeKey(ctx, "∨", 1f, true, false, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_DOWN, selectMode ? KeyEvent.META_SHIFT_ON : 0)));
        r5.addView(makeKey(ctx, "→", 1f, true, false, () -> sendKey(ims, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_CTRL_ON | (selectMode ? KeyEvent.META_SHIFT_ON : 0))));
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

    private static TextView makeKey(Context ctx, String label, float weight, boolean repeatable, boolean bordered, Runnable action) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(Color.parseColor("#E5E7EB"));
        float sp = label.length() >= 3 ? 15f : 20f;
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTypeface(Typeface.DEFAULT);
        if (bordered) {
            tv.setBackground(makeBorderBg(ctx, "#111318", "#4B5563"));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        int m = dp(ctx, 2);
        lp.setMargins(m, m, m, m);
        tv.setLayoutParams(lp);

        if (repeatable) {
            final Runnable[] repeatTask = new Runnable[1];
            repeatTask[0] = () -> {
                action.run();
                HANDLER.postDelayed(repeatTask[0], 70L);
            };
            tv.setOnTouchListener((v, ev) -> {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    v.setAlpha(0.45f);
                    action.run();
                    HANDLER.postDelayed(repeatTask[0], 320L);
                    return true;
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setAlpha(1f);
                    HANDLER.removeCallbacks(repeatTask[0]);
                    return true;
                }
                return false;
            });
        } else {
            tv.setOnTouchListener((v, ev) -> {
                int a = ev.getActionMasked();
                if (a == MotionEvent.ACTION_DOWN) {
                    v.setAlpha(0.45f);
                } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                    v.setAlpha(1f);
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

    private static void sendKey(InputMethodService ims, int keyCode, int meta) {
        InputConnection c = ic(ims);
        if (c == null) return;
        long now = SystemClock.uptimeMillis();
        c.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta));
        c.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta));
    }

    private static void performContextMenu(InputMethodService ims, int id) {
        InputConnection c = ic(ims);
        if (c == null) return;
        c.performContextMenuAction(id);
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
                android.content.ClipboardManager cm = (android.content.ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("text", sel));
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
                android.content.ClipboardManager cm = (android.content.ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("text", sel));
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
            android.content.ClipboardManager cm = (android.content.ClipboardManager) ims.getSystemService(Context.CLIPBOARD_SERVICE);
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
            sendKey(ims, KeyEvent.KEYCODE_MOVE_HOME, KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON);
        } else {
            c.setSelection(0, 0);
        }
    }

    private static void moveToDocEnd(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        if (selectMode) {
            sendKey(ims, KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON);
        } else {
            ExtractedText et = c.getExtractedText(new ExtractedTextRequest(), 0);
            if (et != null && et.text != null) {
                int len = et.text.length();
                c.setSelection(len, len);
            } else {
                sendKey(ims, KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_CTRL_ON);
            }
        }
    }

    private static void selectCurrentLine(InputMethodService ims) {
        sendKey(ims, KeyEvent.KEYCODE_MOVE_HOME, 0);
        sendKey(ims, KeyEvent.KEYCODE_MOVE_END, KeyEvent.META_SHIFT_ON);
    }

    private static void selectCurrentWord(InputMethodService ims) {
        InputConnection c = ic(ims);
        if (c == null) return;
        ExtractedText et = c.getExtractedText(new ExtractedTextRequest(), 0);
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
}
