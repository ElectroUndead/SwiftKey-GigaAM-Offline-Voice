package app.morphe.extension.swiftkey.mods.input;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.FrameLayout;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SpacebarSwipeGuardTest {

    private SharedPreferences prefs;

    @Before
    public void setUp() {
        prefs = ModSettings.preferences(RuntimeEnvironment.getApplication());
        SpacebarSwipeGuard.resetForTest();
        prefs.edit()
                .putBoolean(ModSettings.SPACE_SWIPE_ANGLE_LOCK, true)
                .putInt(ModSettings.SPACE_SWIPE_THRESHOLD, ModSettings.SPACE_SWIPE_THRESHOLD_DEFAULT)
                .apply();
    }

    @After
    public void tearDown() {
        SpacebarSwipeGuard.resetForTest();
        prefs.edit()
                .putBoolean(ModSettings.SPACE_SWIPE_ANGLE_LOCK, ModSettings.SPACE_SWIPE_ANGLE_LOCK_DEFAULT)
                .putInt(ModSettings.SPACE_SWIPE_THRESHOLD, ModSettings.SPACE_SWIPE_THRESHOLD_DEFAULT)
                .apply();
    }

    @Test
    public void hitboxNeverReachesZxcvRowOnFiveRowKeyboard() {
        // 5-row keyboard (with number row): width=1080, keyFrame height=780 (each row ~156px), density=3.0
        int w = 1080;
        float kbdBottom = 780f;
        float d = 3.0f;

        // Bottom letter row (ZXCV / ЯЧСМИТ) spans y=[468..624]: must NEVER trigger SpacebarSwipeGuard
        assertFalse("Top of ZXCV row must not match spacebar",
                SpacebarSwipeGuard.isPointInSpacebar(520f, 500f, w, kbdBottom, d, true));
        assertFalse("Center of ZXCV row must not match spacebar",
                SpacebarSwipeGuard.isPointInSpacebar(520f, 560f, w, kbdBottom, d, true));
        assertFalse("Bottom edge of ZXCV row must not match spacebar",
                SpacebarSwipeGuard.isPointInSpacebar(520f, 615f, w, kbdBottom, d, true));

        // Actual spacebar row spans y=[624..780], center x=520: MUST match
        assertTrue("Center of spacebar must match",
                SpacebarSwipeGuard.isPointInSpacebar(520f, 710f, w, kbdBottom, d, true));

        // Side keys on spacebar row (123 / Enter) must NOT match
        assertFalse("Left 123 key must not match spacebar",
                SpacebarSwipeGuard.isPointInSpacebar(100f, 710f, w, kbdBottom, d, true));
        assertFalse("Right Enter key must not match spacebar",
                SpacebarSwipeGuard.isPointInSpacebar(980f, 710f, w, kbdBottom, d, true));
    }

    @Test
    public void upwardSwipeFromLetterRowPassesThroughWhileSpacebarUpwardDragDispatchesCancel() {
        Activity activity = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        Window win = activity.getWindow();
        final List<Integer> receivedActions = new ArrayList<>();

        FrameLayout inputArea = new FrameLayout(activity);
        inputArea.setId(android.R.id.inputArea);
        inputArea.setOnTouchListener((v, ev) -> {
            receivedActions.add(ev.getActionMasked());
            return true;
        });
        activity.setContentView(inputArea, new FrameLayout.LayoutParams(1080, 960));
        View decor = win.getDecorView();
        decor.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 1080, 960);
        inputArea.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(960, View.MeasureSpec.EXACTLY));
        inputArea.layout(0, 0, 1080, 960);

        // 1. Flow swipe starting on ZXCV row (~y=720 out of 960) moving UP must NEVER be filtered
        long t = 1000L;
        assertFalse(SpacebarSwipeGuard.shouldFilterTouch(null, win,
                MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 520f, 720f, 0)));
        assertFalse("Flow upward drag from ZXCV row must NOT be swallowed",
                SpacebarSwipeGuard.shouldFilterTouch(null, win,
                        MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 530f, 640f, 0)));
        assertFalse(SpacebarSwipeGuard.shouldFilterTouch(null, win,
                MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 530f, 640f, 0)));

        // 2. Diagonal upward drag starting on the real spacebar (y=900 out of 960) locks out,
        // dispatches synthetic ACTION_CANCEL so SwiftKey's long-press never fires, and swallows MOVE+UP.
        receivedActions.clear();
        t = 2000L;
        MotionEvent downSpace = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 520f, 900f, 0);
        assertFalse(SpacebarSwipeGuard.shouldFilterTouch(null, win, downSpace));
        win.superDispatchTouchEvent(downSpace);
        assertTrue("Upward drag on spacebar must be filtered when angle-lock is ON",
                SpacebarSwipeGuard.shouldFilterTouch(null, win,
                        MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 540f, 840f, 0)));
        assertTrue("Synthetic ACTION_CANCEL must be sent to prevent phantom long-press",
                receivedActions.contains(MotionEvent.ACTION_CANCEL));
        assertTrue("Dangling ACTION_UP after cancel must be swallowed",
                SpacebarSwipeGuard.shouldFilterTouch(null, win,
                        MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 540f, 840f, 0)));

        // 3. Horizontal drag on the real spacebar passes straight through for language switching
        t = 3000L;
        assertFalse(SpacebarSwipeGuard.shouldFilterTouch(null, win,
                MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 520f, 900f, 0)));
        assertFalse("Horizontal drag along spacebar must pass through",
                SpacebarSwipeGuard.shouldFilterTouch(null, win,
                        MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 640f, 895f, 0)));
        assertFalse(SpacebarSwipeGuard.shouldFilterTouch(null, win,
                MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, 640f, 895f, 0)));

        // 4. Downward drag on spacebar yields cleanly (never fights TextEditOverlay swipe-down)
        receivedActions.clear();
        t = 4000L;
        assertFalse(SpacebarSwipeGuard.shouldFilterTouch(null, win,
                MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, 520f, 900f, 0)));
        assertFalse("Downward drag on spacebar must not be blocked by upward angle-lock",
                SpacebarSwipeGuard.shouldFilterTouch(null, win,
                        MotionEvent.obtain(t, t + 20, MotionEvent.ACTION_MOVE, 525f, 955f, 0)));
        assertFalse(receivedActions.contains(MotionEvent.ACTION_CANCEL));
    }
}
