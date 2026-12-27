package app.morphe.extension.swiftkey.mods.visual;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
public class KeyDrawHookClampTest {

    @Test
    public void clampOffsetAxis_normalBounds_allowsFreeShiftAndClampsEdges() {
        // item [30, 75] inside [2, 98]: minDelta = -28, maxDelta = +23
        assertEquals(0f, KeyDrawHook.clampOffsetAxis(0f, 30f, 75f, 2f, 98f), 0.001f);
        assertEquals(-10f, KeyDrawHook.clampOffsetAxis(-10f, 30f, 75f, 2f, 98f), 0.001f);
        assertEquals(12f, KeyDrawHook.clampOffsetAxis(12f, 30f, 75f, 2f, 98f), 0.001f);
        assertEquals(-28f, KeyDrawHook.clampOffsetAxis(-40f, 30f, 75f, 2f, 98f), 0.001f);
        assertEquals(23f, KeyDrawHook.clampOffsetAxis(40f, 30f, 75f, 2f, 98f), 0.001f);
    }

    @Test
    public void clampOffsetAxis_oversizedItem_allowsShiftInsteadOfFreezing() {
        // item [-5, 105] larger than [2, 98]: minDelta = +7, maxDelta = -7
        assertEquals(0f, KeyDrawHook.clampOffsetAxis(0f, -5f, 105f, 2f, 98f), 0.001f);
        assertEquals(-5f, KeyDrawHook.clampOffsetAxis(-5f, -5f, 105f, 2f, 98f), 0.001f);
        assertEquals(5f, KeyDrawHook.clampOffsetAxis(5f, -5f, 105f, 2f, 98f), 0.001f);
        assertEquals(-7f, KeyDrawHook.clampOffsetAxis(-20f, -5f, 105f, 2f, 98f), 0.001f);
        assertEquals(7f, KeyDrawHook.clampOffsetAxis(20f, -5f, 105f, 2f, 98f), 0.001f);
    }
}
