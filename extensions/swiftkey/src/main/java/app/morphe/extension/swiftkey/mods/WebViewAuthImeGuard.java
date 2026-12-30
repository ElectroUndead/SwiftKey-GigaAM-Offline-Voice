package app.morphe.extension.swiftkey.mods;

import android.app.Activity;
import android.app.Application;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.SurroundingText;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Eliminates the 4-second main-thread IME deadlock when Microsoft MSAL's in-app WebView
 * ({@code AuthorizationActivity}) runs in the same process as {@link InputMethodService}.
 *
 * <p>When SwiftKey's active IME and MSAL's embedded Chromium WebView share one UI thread,
 * synchronous {@code RemoteInputConnection} reads ({@code getExtractedText},
 * {@code getTextBeforeCursor}, etc.) block the main thread waiting 2000ms each for the WebView
 * on that very same main thread to reply (causing 4–12s freezes and ANRs on every tap/key).
 * While {@code AuthorizationActivity} is resumed in-process and focused, this wrapper short-circuits
 * those blocking read queries while letting all async write/typing calls ({@code commitText},
 * {@code deleteSurroundingText}, {@code sendKeyEvent}, {@code performEditorAction}) pass straight
 * through at full speed.
 */
@SuppressWarnings("unused")
public final class WebViewAuthImeGuard {
    private static final String TAG = "SwiftKeyAuthImeGuard";
    private static final String MSAL_AUTH_ACTIVITY_SUFFIX = ".AuthorizationActivity";

    private static final AtomicBoolean CALLBACKS_REGISTERED = new AtomicBoolean(false);
    private static final Set<Integer> ACTIVE_AUTH_IDS = new HashSet<>();
    private static volatile boolean authActivityResumed = false;

    private static WeakReference<InputConnection> lastRawRef = new WeakReference<>(null);
    private static WeakReference<InputConnection> lastWrappedRef = new WeakReference<>(null);

    private WebViewAuthImeGuard() {
    }

    /** Hooked at entry of MSAL AuthorizationActivity.onCreate(Bundle). */
    public static void onAuthActivityCreated(Activity activity) {
        if (activity == null) return;
        Application app = activity.getApplication();
        if (app != null && CALLBACKS_REGISTERED.compareAndSet(false, true)) {
            app.registerActivityLifecycleCallbacks(new AuthLifecycleTracker());
        }
        markResumed(activity);
    }

    static boolean isAuthActivity(Activity activity) {
        if (activity == null) return false;
        String name = activity.getClass().getName();
        return name.endsWith(MSAL_AUTH_ACTIVITY_SUFFIX);
    }

    static void markResumed(Activity activity) {
        if (activity == null) return;
        synchronized (ACTIVE_AUTH_IDS) {
            ACTIVE_AUTH_IDS.add(System.identityHashCode(activity));
            authActivityResumed = true;
        }
    }

    static void markInactive(Activity activity) {
        if (activity == null) return;
        synchronized (ACTIVE_AUTH_IDS) {
            ACTIVE_AUTH_IDS.remove(System.identityHashCode(activity));
            authActivityResumed = !ACTIVE_AUTH_IDS.isEmpty();
            if (!authActivityResumed) {
                lastRawRef = new WeakReference<>(null);
                lastWrappedRef = new WeakReference<>(null);
            }
        }
    }

    static void resetForTests() {
        synchronized (ACTIVE_AUTH_IDS) {
            ACTIVE_AUTH_IDS.clear();
            authActivityResumed = false;
        }
        CALLBACKS_REGISTERED.set(false);
        lastRawRef = new WeakReference<>(null);
        lastWrappedRef = new WeakReference<>(null);
    }

    static boolean isAuthActivityResumed() {
        return authActivityResumed;
    }

    /** Hooked from KeyboardService.getCurrentInputConnection(). */
    public static InputConnection wrapIfNeeded(InputMethodService ims, InputConnection ic) {
        if (ic == null || !authActivityResumed || ims == null) return ic;
        if (ic instanceof NonBlockingReadInputConnection) return ic;
        EditorInfo ei = ims.getCurrentInputEditorInfo();
        String selfPkg = ims.getPackageName();
        if (ei == null || selfPkg == null || !selfPkg.equals(ei.packageName)) {
            return ic;
        }
        InputConnection cachedRaw = lastRawRef.get();
        InputConnection cachedWrapped = lastWrappedRef.get();
        if (cachedRaw == ic && cachedWrapped != null) {
            return cachedWrapped;
        }
        NonBlockingReadInputConnection wrapped = new NonBlockingReadInputConnection(ic);
        lastRawRef = new WeakReference<>(ic);
        lastWrappedRef = new WeakReference<>(wrapped);
        Log.d(TAG, "Guarding in-process MSAL WebView InputConnection for " + selfPkg);
        return wrapped;
    }

    private static final class AuthLifecycleTracker implements Application.ActivityLifecycleCallbacks {
        @Override public void onActivityCreated(Activity a, Bundle b) {
            if (isAuthActivity(a)) markResumed(a);
        }
        @Override public void onActivityStarted(Activity a) {
            if (isAuthActivity(a)) markResumed(a);
        }
        @Override public void onActivityResumed(Activity a) {
            if (isAuthActivity(a)) markResumed(a);
        }
        @Override public void onActivityPaused(Activity a) {
            if (isAuthActivity(a)) markInactive(a);
        }
        @Override public void onActivityStopped(Activity a) {
            if (isAuthActivity(a)) markInactive(a);
        }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle outState) {}
        @Override public void onActivityDestroyed(Activity a) {
            if (isAuthActivity(a)) markInactive(a);
        }
    }

    static final class NonBlockingReadInputConnection extends InputConnectionWrapper {
        NonBlockingReadInputConnection(InputConnection target) {
            super(target, false);
        }

        @Override
        public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
            return null;
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
            return "";
        }

        @Override
        public CharSequence getTextAfterCursor(int n, int flags) {
            return "";
        }

        @Override
        public CharSequence getSelectedText(int flags) {
            return null;
        }

        @Override
        public SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
            if (Build.VERSION.SDK_INT >= 31) {
                return null;
            }
            return null;
        }

        @Override
        public int getCursorCapsMode(int reqModes) {
            return 0;
        }
    }
}
