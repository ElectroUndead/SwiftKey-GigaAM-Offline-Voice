package hooman.morphe.extension.swiftkey.gigaam;

import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.InputConnection;

import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;

public final class GigaAmVoiceHook {
    private static final String TAG = "SwiftKeyGigaAM";
    private static volatile WeakReference<InputMethodService> activeIms;
    private static volatile int hookedWindowHash = 0;
    private static volatile boolean holdActive = false;
    private static volatile long holdDownMs = 0L;

    private GigaAmVoiceHook() {}

    public static void setInputMethodService(InputMethodService ims) {
        if (ims != null) {
            activeIms = new WeakReference<>(ims);
            GigaAmVoiceConfig.init(ims);
            installHoldToTalkHook(ims);
        }
    }

    private static void installHoldToTalkHook(InputMethodService ims) {
        try {
            Dialog dlg = ims.getWindow();
            if (dlg == null) return;
            Window win = dlg.getWindow();
            if (win == null) return;
            int hash = System.identityHashCode(win);
            if (hash == hookedWindowHash) return;
            Window.Callback orig = win.getCallback();
            if (orig == null) return;
            Window.Callback proxy = (Window.Callback) Proxy.newProxyInstance(
                    Window.Callback.class.getClassLoader(),
                    new Class<?>[]{Window.Callback.class},
                    (p, method, args) -> {
                        if ("dispatchTouchEvent".equals(method.getName()) && args != null && args.length == 1 && args[0] instanceof MotionEvent) {
                            MotionEvent ev = (MotionEvent) args[0];
                            if (GigaAmVoiceConfig.isHoldToTalk(ims)) {
                                int action = ev.getActionMasked();
                                if (action == MotionEvent.ACTION_DOWN) {
                                    View mic = findMicViewAt(win.getDecorView(), ev.getRawX(), ev.getRawY());
                                    if (mic != null) {
                                        holdActive = true;
                                        holdDownMs = System.currentTimeMillis();
                                        Log.i(TAG, "Hold-to-talk DOWN on mic view");
                                        mic.performClick();
                                        return true;
                                    }
                                } else if (holdActive && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                                    holdActive = false;
                                    long held = System.currentTimeMillis() - holdDownMs;
                                    if (held >= 400L) {
                                        GigaAmRecognitionService.requestHoldStop();
                                    }
                                    return true;
                                } else if (holdActive && action == MotionEvent.ACTION_MOVE) {
                                    return true;
                                }
                            }
                        }
                        return method.invoke(orig, args);
                    });
            win.setCallback(proxy);
            hookedWindowHash = hash;
        } catch (Throwable t) {
            Log.w(TAG, "installHoldToTalkHook failed", t);
        }
    }

    private static View findMicViewAt(View root, float rawX, float rawY) {
        if (root == null || root.getVisibility() != View.VISIBLE) return null;
        int[] loc = new int[2];
        root.getLocationOnScreen(loc);
        if (rawX < loc[0] || rawX > loc[0] + root.getWidth() || rawY < loc[1] || rawY > loc[1] + root.getHeight()) {
            return null;
        }
        if (root instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) root;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                View found = findMicViewAt(vg.getChildAt(i), rawX, rawY);
                if (found != null) return found;
            }
        }
        CharSequence desc = root.getContentDescription();
        if (desc != null) {
            String s = desc.toString().toLowerCase();
            if (s.contains("микрофон") || s.contains("голос") || s.contains("voice") || s.contains("mic")) {
                return root;
            }
        }
        return null;
    }

    public static boolean commitTextDirect(String text) {
        if (text == null || text.isEmpty()) return false;
        WeakReference<InputMethodService> ref = activeIms;
        InputMethodService ims = ref != null ? ref.get() : null;
        if (ims == null) {
            Log.w(TAG, "commitTextDirect: no active InputMethodService");
            return false;
        }
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                InputConnection ic = ims.getCurrentInputConnection();
                if (ic != null) {
                    // Solidify any composing word first (e.g. an open two-thumb swipe word):
                    // commitText would replace the composing region and lose it.
                    try { ic.finishComposingText(); } catch (Throwable ignored) { }
                    ic.commitText(text + " ", 1);
                    Log.i(TAG, "commitTextDirect: committed " + text.length() + " chars");
                } else {
                    Log.w(TAG, "commitTextDirect: InputConnection is null");
                }
            } catch (Throwable t) {
                Log.e(TAG, "commitTextDirect failed", t);
            }
        });
        return true;
    }

    public static ComponentName resolveRecognitionService(PackageManager pm) {
        Context ctx = GigaAmVoiceConfig.getAppContext();
        if (ctx != null && GigaAmVoiceConfig.isCustomEngineSelected(ctx) && GigaAmVoiceConfig.isSelectedModelReady(ctx)) {
            return new ComponentName(ctx.getPackageName(), GigaAmRecognitionService.class.getName());
        }
        return null;
    }
}