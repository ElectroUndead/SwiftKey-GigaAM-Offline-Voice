package app.morphe.extension.swiftkey.mods.layout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.graphics.Rect;
import android.inputmethodservice.InputMethodService;
import android.view.View;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class OneHandedLandscapeHookTest {

    private static final int ID_KB_FLIP = 1001;
    private static final int ID_OV_FLIP = 1002;
    private static final int ID_LEFT_FLIP = 1003;
    private static final int ID_LEFT_EXPAND = 1004;
    private static final int ID_RIGHT_FLIP = 1005;
    private static final int ID_RIGHT_EXPAND = 1006;
    private static final int ID_KB_VIEW = 1007;

    private static void layoutView(View v, int l, int t, int r, int b) {
        v.measure(
                View.MeasureSpec.makeMeasureSpec(r - l, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(b - t, View.MeasureSpec.EXACTLY));
        v.layout(l, t, r, b);
    }

    @Test
    public void landscapeDockedRightHugsKeyboardAndClipsDeadLeftZone() {
        Activity act = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        FrameLayout inputArea = new FrameLayout(act);
        act.setContentView(inputArea);

        // Landscape 1000x300 (density 1.0): keyboard sits at [650..1000], flip frame spans [0..1000]
        FrameLayout flipFrame = new FrameLayout(act);
        flipFrame.setId(ID_KB_FLIP);
        View leftFlip = new View(act);
        leftFlip.setId(ID_LEFT_FLIP);
        View leftExpand = new View(act);
        leftExpand.setId(ID_LEFT_EXPAND);
        View rightFlip = new View(act);
        rightFlip.setId(ID_RIGHT_FLIP);
        rightFlip.setVisibility(View.GONE);
        View rightExpand = new View(act);
        rightExpand.setId(ID_RIGHT_EXPAND);
        rightExpand.setVisibility(View.GONE);
        flipFrame.addView(leftFlip);
        flipFrame.addView(leftExpand);
        flipFrame.addView(rightFlip);
        flipFrame.addView(rightExpand);

        View kbView = new View(act);
        kbView.setId(ID_KB_VIEW);

        inputArea.addView(flipFrame);
        inputArea.addView(kbView);

        layoutView(inputArea, 0, 0, 1000, 300);
        layoutView(flipFrame, 0, 0, 1000, 300);
        layoutView(leftFlip, 0, 128, 44, 172);
        layoutView(leftExpand, 0, 256, 44, 300);
        layoutView(kbView, 650, 40, 1000, 300);

        InputMethodService.Insets insets = new InputMethodService.Insets();
        insets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
        insets.touchableRegion.set(0, 100, 1000, 400);

        boolean applied = OneHandedLandscapeHook.applyToViews(
                inputArea, 400, insets, true, true, false, 1f,
                ID_KB_FLIP, ID_OV_FLIP, ID_LEFT_FLIP, ID_LEFT_EXPAND, ID_RIGHT_FLIP, ID_RIGHT_EXPAND,
                new int[]{ID_KB_VIEW});
        assertTrue(applied);

        // targetLeft = kbLeft(650) - width(44) - gap(4) = 602
        assertEquals(602f, leftFlip.getTranslationX(), 0.5f);
        assertEquals(602f, leftExpand.getTranslationX(), 0.5f);
        assertEquals(0f, rightFlip.getTranslationX(), 0.5f);

        // Clip bounds start at kbLeft(650) - 44 - 4 - 6 = 596 .. 1000
        Rect clip = inputArea.getClipBounds();
        assertNotNull(clip);
        assertEquals(596, clip.left);
        assertEquals(1000, clip.right);

        // Touchable rect intersection trims [0..1000] to [596..1000]
        Rect trimmed = OneHandedLandscapeHook.computeTrimmedTouchableRect(
                new Rect(0, 100, 1000, 400), clip.left, clip.right, 400);
        assertNotNull(trimmed);
        assertEquals(596, trimmed.left);
        assertEquals(1000, trimmed.right);
        assertEquals(100, trimmed.top);
        assertEquals(400, trimmed.bottom);

        // Turning off setting restores translationX=0 and clears clipBounds
        boolean disabled = OneHandedLandscapeHook.applyToViews(
                inputArea, 400, insets, false, true, false, 1f,
                ID_KB_FLIP, ID_OV_FLIP, ID_LEFT_FLIP, ID_LEFT_EXPAND, ID_RIGHT_FLIP, ID_RIGHT_EXPAND,
                new int[]{ID_KB_VIEW});
        assertFalse(disabled);
        assertEquals(0f, leftFlip.getTranslationX(), 0.01f);
        assertEquals(0f, leftExpand.getTranslationX(), 0.01f);
        assertNull(inputArea.getClipBounds());
    }

    @Test
    public void landscapeDockedLeftHugsKeyboardRightEdgeAndSkipsPortrait() {
        Activity act = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        FrameLayout inputArea = new FrameLayout(act);
        act.setContentView(inputArea);

        FrameLayout flipFrame = new FrameLayout(act);
        flipFrame.setId(ID_KB_FLIP);
        View leftFlip = new View(act);
        leftFlip.setId(ID_LEFT_FLIP);
        leftFlip.setVisibility(View.GONE);
        View leftExpand = new View(act);
        leftExpand.setId(ID_LEFT_EXPAND);
        leftExpand.setVisibility(View.GONE);
        View rightFlip = new View(act);
        rightFlip.setId(ID_RIGHT_FLIP);
        View rightExpand = new View(act);
        rightExpand.setId(ID_RIGHT_EXPAND);
        flipFrame.addView(leftFlip);
        flipFrame.addView(leftExpand);
        flipFrame.addView(rightFlip);
        flipFrame.addView(rightExpand);

        View kbView = new View(act);
        kbView.setId(ID_KB_VIEW);
        inputArea.addView(flipFrame);
        inputArea.addView(kbView);

        layoutView(inputArea, 0, 0, 1000, 300);
        layoutView(flipFrame, 0, 0, 1000, 300);
        layoutView(rightFlip, 956, 128, 1000, 172);
        layoutView(rightExpand, 956, 256, 1000, 300);
        layoutView(kbView, 0, 40, 350, 300);

        InputMethodService.Insets insets = new InputMethodService.Insets();
        insets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
        insets.touchableRegion.set(0, 100, 1000, 400);

        boolean applied = OneHandedLandscapeHook.applyToViews(
                inputArea, 400, insets, true, true, false, 1f,
                ID_KB_FLIP, ID_OV_FLIP, ID_LEFT_FLIP, ID_LEFT_EXPAND, ID_RIGHT_FLIP, ID_RIGHT_EXPAND,
                new int[]{ID_KB_VIEW});
        assertTrue(applied);

        // targetRight = kbRight(350) + width(44) + gap(4) = 398 -> dx = 398 - 1000 = -602
        assertEquals(-602f, rightFlip.getTranslationX(), 0.5f);
        assertEquals(-602f, rightExpand.getTranslationX(), 0.5f);

        Rect clip = inputArea.getClipBounds();
        assertNotNull(clip);
        assertEquals(0, clip.left);
        assertEquals(404, clip.right);

        // Portrait resets everything
        boolean portrait = OneHandedLandscapeHook.applyToViews(
                inputArea, 800, insets, true, false, false, 1f,
                ID_KB_FLIP, ID_OV_FLIP, ID_LEFT_FLIP, ID_LEFT_EXPAND, ID_RIGHT_FLIP, ID_RIGHT_EXPAND,
                new int[]{ID_KB_VIEW});
        assertFalse(portrait);
        assertEquals(0f, rightFlip.getTranslationX(), 0.01f);
        assertNull(inputArea.getClipBounds());
    }

    @Test
    public void fullscreenExtractModeMovesButtonsWithoutClipping() {
        Activity act = Robolectric.buildActivity(Activity.class).create().start().resume().visible().get();
        FrameLayout inputArea = new FrameLayout(act);
        act.setContentView(inputArea);

        FrameLayout flipFrame = new FrameLayout(act);
        flipFrame.setId(ID_KB_FLIP);
        View leftFlip = new View(act);
        leftFlip.setId(ID_LEFT_FLIP);
        flipFrame.addView(leftFlip);
        View kbView = new View(act);
        kbView.setId(ID_KB_VIEW);
        inputArea.addView(flipFrame);
        inputArea.addView(kbView);

        layoutView(inputArea, 0, 0, 1000, 300);
        layoutView(flipFrame, 0, 0, 1000, 300);
        layoutView(leftFlip, 0, 128, 44, 172);
        layoutView(kbView, 650, 40, 1000, 300);

        InputMethodService.Insets insets = new InputMethodService.Insets();
        insets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
        insets.touchableRegion.set(0, 100, 1000, 400);

        boolean applied = OneHandedLandscapeHook.applyToViews(
                inputArea, 400, insets, true, true, true, 1f,
                ID_KB_FLIP, ID_OV_FLIP, ID_LEFT_FLIP, ID_LEFT_EXPAND, ID_RIGHT_FLIP, ID_RIGHT_EXPAND,
                new int[]{ID_KB_VIEW});
        assertTrue(applied);
        assertEquals(602f, leftFlip.getTranslationX(), 0.5f);
        assertNull(inputArea.getClipBounds());
        assertEquals(0, insets.touchableRegion.getBounds().left);
    }
}
