package app.morphe.extension.swiftkey.mods.layout;

import android.app.Dialog;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.Region;
import android.inputmethodservice.InputMethodService;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

/**
 * Improves SwiftKey's docked One-Handed mode in landscape orientation (Gboard-style):
 * <ol>
 *   <li>Translates the side-flip ({@code <}/{@code >}) and expand ({@code ↗↙}) buttons
 *       ({@code left_flip_tab}/{@code left_full_mode_switch} or right counterparts) so they hug
 *       the inner edge of the narrowed keyboard near the center of the screen instead of sitting
 *       stranded at the far opposite screen edge.</li>
 *   <li>In non-fullscreen landscape apps, clips the unused dark side area outside the keyboard +
 *       control rail and trims {@link InputMethodService.Insets#touchableRegion} so taps on the
 *       empty side pass straight through to the app behind it.</li>
 * </ol>
 */
@SuppressWarnings("unused")
public final class OneHandedLandscapeHook {
    private static final String TAG = "SwiftKeyOneHandLand";

    private static final int RAIL_GAP_DP = 4;
    private static final int CLIP_PAD_DP = 6;
    private static final int MIN_EXTRA_GAP_DP = 24;
    private static final int MIN_KB_WIDTH_DP = 160;
    private static final int MIN_KB_HEIGHT_DP = 80;

    private static volatile boolean idsResolved;
    private static int idKeyboardFlipFrame;
    private static int idOverlayFlipFrame;
    private static int idLeftFlipTab;
    private static int idLeftExpand;
    private static int idRightFlipTab;
    private static int idRightExpand;
    private static int[] idKeyboardCandidates;

    private static final String[] OVERLAY_TAGS = {
            "swiftkey_gigaam_voice_overlay",
            "swiftkey_text_edit_overlay",
    };

    private OneHandedLandscapeHook() {}

    /**
     * Hooked right before {@code return-void} of {@code KeyboardService.onComputeInsets(Insets)}.
     */
    public static void onComputeInsets(InputMethodService ims, InputMethodService.Insets outInsets) {
        if (ims == null || outInsets == null) return;
        try {
            Dialog dlg = ims.getWindow();
            if (dlg == null) return;
            Window win = dlg.getWindow();
            if (win == null) return;
            View decor = win.getDecorView();
            if (decor == null) return;
            View inputArea = decor.findViewById(android.R.id.inputArea);
            if (!(inputArea instanceof ViewGroup)) return;

            resolveIds(ims);
            boolean enabled = ModSettings.compactOneHandedLandscape();
            Resources res = ims.getResources();
            boolean isLandscape = res != null
                    && res.getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            float density = res != null ? res.getDisplayMetrics().density : 1f;
            boolean fullscreen = false;
            try {
                fullscreen = ims.isFullscreenMode();
            } catch (Throwable ignored) {}

            applyToViews(
                    (ViewGroup) inputArea,
                    decor.getHeight(),
                    outInsets,
                    enabled,
                    isLandscape,
                    fullscreen,
                    density,
                    idKeyboardFlipFrame,
                    idOverlayFlipFrame,
                    idLeftFlipTab,
                    idLeftExpand,
                    idRightFlipTab,
                    idRightExpand,
                    idKeyboardCandidates);
        } catch (Throwable t) {
            Log.w(TAG, "onComputeInsets hook failed", t);
        }
    }

    private static void resolveIds(InputMethodService ims) {
        if (idsResolved) return;
        Resources res = ims.getResources();
        String pkg = ims.getPackageName();
        idKeyboardFlipFrame = res.getIdentifier("keyboard_flip_frame", "id", pkg);
        idOverlayFlipFrame = res.getIdentifier("overlay_flip_frame", "id", pkg);
        idLeftFlipTab = res.getIdentifier("left_flip_tab", "id", pkg);
        idLeftExpand = res.getIdentifier("left_full_mode_switch", "id", pkg);
        idRightFlipTab = res.getIdentifier("right_flip_tab", "id", pkg);
        idRightExpand = res.getIdentifier("right_full_mode_switch", "id", pkg);
        String[] kbNames = {"keyboard_frame_keyboard_view", "keyboard_frame_flow_view", "keyboard_frame"};
        int[] kbIds = new int[kbNames.length];
        for (int i = 0; i < kbNames.length; i++) {
            kbIds[i] = res.getIdentifier(kbNames[i], "id", pkg);
        }
        idKeyboardCandidates = kbIds;
        idsResolved = true;
    }

    /**
     * Core logic extracted for deterministic Robolectric unit testing.
     */
    static boolean applyToViews(
            ViewGroup inputArea,
            int decorHeight,
            InputMethodService.Insets outInsets,
            boolean enabled,
            boolean isLandscape,
            boolean isFullscreenMode,
            float density,
            int kbFlipFrameId,
            int ovFlipFrameId,
            int leftFlipId,
            int leftExpandId,
            int rightFlipId,
            int rightExpandId,
            int[] kbCandidateIds) {
        if (inputArea == null) return false;
        View kbFlip = kbFlipFrameId != 0 ? inputArea.findViewById(kbFlipFrameId) : null;
        View ovFlip = ovFlipFrameId != 0 ? inputArea.findViewById(ovFlipFrameId) : null;

        int areaW = inputArea.getWidth();
        int areaH = inputArea.getHeight();
        if (!enabled || !isLandscape || areaW <= 0 || areaH <= 0) {
            resetState(inputArea, kbFlip, ovFlip, leftFlipId, leftExpandId, rightFlipId, rightExpandId);
            return false;
        }

        // Determine active flip frame(s) and whether One-Handed mode is active on the right or left.
        FlipSide side = detectFlipSide(kbFlip, ovFlip, leftFlipId, leftExpandId, rightFlipId, rightExpandId);
        if (side == FlipSide.NONE) {
            resetState(inputArea, kbFlip, ovFlip, leftFlipId, leftExpandId, rightFlipId, rightExpandId);
            return false;
        }

        int railGap = dp(density, RAIL_GAP_DP);
        int clipPad = dp(density, CLIP_PAD_DP);
        int minExtraGap = dp(density, MIN_EXTRA_GAP_DP);
        int minKbW = dp(density, MIN_KB_WIDTH_DP);
        int minKbH = dp(density, MIN_KB_HEIGHT_DP);

        // Locate narrowed keyboard horizontal bounds [kbLeft, kbRight] in inputArea coordinates.
        int[] kbBounds = findNarrowedContentHorizontalBounds(
                inputArea, areaW, minKbW, minKbH, minExtraGap, kbCandidateIds, kbFlip, ovFlip);
        if (kbBounds == null) {
            resetState(inputArea, kbFlip, ovFlip, leftFlipId, leftExpandId, rightFlipId, rightExpandId);
            return false;
        }
        int kbLeft = kbBounds[0];
        int kbRight = kbBounds[1];

        int maxTabW = measureMaxTabWidth(kbFlip, ovFlip, side, leftFlipId, leftExpandId, rightFlipId, rightExpandId, density);
        if (side == FlipSide.DOCKED_RIGHT) {
            if (kbLeft < maxTabW + railGap + minExtraGap) {
                resetState(inputArea, kbFlip, ovFlip, leftFlipId, leftExpandId, rightFlipId, rightExpandId);
                return false;
            }
            applyRailTranslation(inputArea, kbFlip, true, kbLeft, kbRight, railGap,
                    leftFlipId, leftExpandId, rightFlipId, rightExpandId);
            applyRailTranslation(inputArea, ovFlip, true, kbLeft, kbRight, railGap,
                    leftFlipId, leftExpandId, rightFlipId, rightExpandId);
        } else {
            if (areaW - kbRight < maxTabW + railGap + minExtraGap) {
                resetState(inputArea, kbFlip, ovFlip, leftFlipId, leftExpandId, rightFlipId, rightExpandId);
                return false;
            }
            applyRailTranslation(inputArea, kbFlip, false, kbLeft, kbRight, railGap,
                    leftFlipId, leftExpandId, rightFlipId, rightExpandId);
            applyRailTranslation(inputArea, ovFlip, false, kbLeft, kbRight, railGap,
                    leftFlipId, leftExpandId, rightFlipId, rightExpandId);
        }

        // In fullscreen ExtractView mode, keep the rail hugged to the keyboard but do not alter
        // clipBounds / touchableRegion since Android's fullscreen chrome owns the window backdrop.
        if (isFullscreenMode) {
            clearClipBoundsIfNeeded(inputArea);
            return true;
        }

        int activeLeft;
        int activeRight;
        if (side == FlipSide.DOCKED_RIGHT) {
            activeLeft = Math.max(0, kbLeft - maxTabW - railGap - clipPad);
            activeRight = areaW;
        } else {
            activeLeft = 0;
            activeRight = Math.min(areaW, kbRight + maxTabW + railGap + clipPad);
        }

        // Expand active horizontal span to include any mounted mod overlay (Voice / TextEdit).
        int[] expanded = expandForActiveOverlays(inputArea, activeLeft, activeRight, areaW);
        activeLeft = expanded[0];
        activeRight = expanded[1];

        if (activeLeft <= dp(density, 12) && activeRight >= areaW - dp(density, 12)) {
            clearClipBoundsIfNeeded(inputArea);
            return true;
        }

        setClipBoundsIfChanged(inputArea, activeLeft, 0, activeRight, areaH);

        if (outInsets != null) {
            int[] areaLoc = new int[2];
            inputArea.getLocationInWindow(areaLoc);
            int winLeft = areaLoc[0] + activeLeft;
            int winRight = areaLoc[0] + activeRight;
            int maxH = Math.max(decorHeight, areaLoc[1] + areaH);
            trimTouchableRegion(outInsets, winLeft, winRight, maxH);
        }
        return true;
    }

    private enum FlipSide {
        NONE,
        DOCKED_RIGHT, // left_flip_tab / left_full_mode_switch visible
        DOCKED_LEFT,  // right_flip_tab / right_full_mode_switch visible
    }

    private static FlipSide detectFlipSide(
            View kbFlip, View ovFlip,
            int leftFlipId, int leftExpandId, int rightFlipId, int rightExpandId) {
        boolean leftVis = isAnyVisible(kbFlip, leftFlipId, leftExpandId)
                || isAnyVisible(ovFlip, leftFlipId, leftExpandId);
        boolean rightVis = isAnyVisible(kbFlip, rightFlipId, rightExpandId)
                || isAnyVisible(ovFlip, rightFlipId, rightExpandId);
        if (leftVis && !rightVis) return FlipSide.DOCKED_RIGHT;
        if (rightVis && !leftVis) return FlipSide.DOCKED_LEFT;
        return FlipSide.NONE;
    }

    private static boolean isAnyVisible(View container, int id1, int id2) {
        if (container == null || container.getVisibility() != View.VISIBLE) return false;
        View v1 = id1 != 0 ? container.findViewById(id1) : null;
        if (v1 != null && v1.getVisibility() == View.VISIBLE) return true;
        View v2 = id2 != 0 ? container.findViewById(id2) : null;
        return v2 != null && v2.getVisibility() == View.VISIBLE;
    }

    private static int measureMaxTabWidth(
            View kbFlip, View ovFlip, FlipSide side,
            int leftFlipId, int leftExpandId, int rightFlipId, int rightExpandId, float density) {
        int id1 = side == FlipSide.DOCKED_RIGHT ? leftFlipId : rightFlipId;
        int id2 = side == FlipSide.DOCKED_RIGHT ? leftExpandId : rightExpandId;
        int maxW = 0;
        for (View frame : new View[]{kbFlip, ovFlip}) {
            if (frame == null || frame.getVisibility() != View.VISIBLE) continue;
            for (int id : new int[]{id1, id2}) {
                if (id == 0) continue;
                View v = frame.findViewById(id);
                if (v != null && v.getVisibility() == View.VISIBLE && v.getWidth() > maxW) {
                    maxW = v.getWidth();
                }
            }
        }
        return maxW > 0 ? maxW : dp(density, 44);
    }

    private static void applyRailTranslation(
            ViewGroup inputArea,
            View flipFrame,
            boolean dockedRight,
            int kbLeftInArea,
            int kbRightInArea,
            int railGap,
            int leftFlipId,
            int leftExpandId,
            int rightFlipId,
            int rightExpandId) {
        if (flipFrame == null) return;
        int flipLeftInArea = leftRelativeToAncestor(flipFrame, inputArea);
        View lf = leftFlipId != 0 ? flipFrame.findViewById(leftFlipId) : null;
        View le = leftExpandId != 0 ? flipFrame.findViewById(leftExpandId) : null;
        View rf = rightFlipId != 0 ? flipFrame.findViewById(rightFlipId) : null;
        View re = rightExpandId != 0 ? flipFrame.findViewById(rightExpandId) : null;

        if (dockedRight) {
            setTranslationXIfChanged(rf, 0f);
            setTranslationXIfChanged(re, 0f);
            for (View btn : new View[]{lf, le}) {
                if (btn == null || btn.getVisibility() != View.VISIBLE) {
                    setTranslationXIfChanged(btn, 0f);
                    continue;
                }
                int baseLeft = flipLeftInArea + btn.getLeft();
                int targetLeft = kbLeftInArea - btn.getWidth() - railGap;
                float dx = Math.max(0f, targetLeft - baseLeft);
                setTranslationXIfChanged(btn, dx);
            }
        } else {
            setTranslationXIfChanged(lf, 0f);
            setTranslationXIfChanged(le, 0f);
            for (View btn : new View[]{rf, re}) {
                if (btn == null || btn.getVisibility() != View.VISIBLE) {
                    setTranslationXIfChanged(btn, 0f);
                    continue;
                }
                int baseRight = flipLeftInArea + btn.getRight();
                int targetRight = kbRightInArea + btn.getWidth() + railGap;
                float dx = Math.min(0f, targetRight - baseRight);
                setTranslationXIfChanged(btn, dx);
            }
        }
    }

    private static int[] findNarrowedContentHorizontalBounds(
            ViewGroup inputArea,
            int areaW,
            int minKbW,
            int minKbH,
            int minMargin,
            int[] kbCandidateIds,
            View kbFlip,
            View ovFlip) {
        if (kbCandidateIds != null) {
            for (int id : kbCandidateIds) {
                if (id == 0) continue;
                View v = inputArea.findViewById(id);
                if (v == null || v.getVisibility() != View.VISIBLE || v.getWidth() <= 0 || v.getHeight() <= 0) {
                    continue;
                }
                if (v.getWidth() >= minKbW && v.getWidth() <= areaW - minMargin && v.getHeight() >= minKbH) {
                    int left = leftRelativeToAncestor(v, inputArea);
                    return new int[]{left, left + v.getWidth()};
                }
                View narrowed = findNarrowedChild(v, areaW, minKbW, minKbH, minMargin, kbFlip, ovFlip, 0);
                if (narrowed != null) {
                    int left = leftRelativeToAncestor(narrowed, inputArea);
                    return new int[]{left, left + narrowed.getWidth()};
                }
            }
        }
        // Fallback when an overlay panel (Modes / Clipboard / Emoji) replaces keyboard_frame_keyboard_view.
        View narrowed = findNarrowedChild(inputArea, areaW, minKbW, minKbH, minMargin, kbFlip, ovFlip, 0);
        if (narrowed != null) {
            int left = leftRelativeToAncestor(narrowed, inputArea);
            return new int[]{left, left + narrowed.getWidth()};
        }
        return null;
    }

    private static View findNarrowedChild(
            View parent,
            int areaW,
            int minKbW,
            int minKbH,
            int minMargin,
            View kbFlip,
            View ovFlip,
            int depth) {
        if (!(parent instanceof ViewGroup) || depth >= 4) return null;
        ViewGroup vg = (ViewGroup) parent;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            if (child == kbFlip || child == ovFlip) continue;
            int cw = child.getWidth();
            int ch = child.getHeight();
            if (cw >= minKbW && cw <= areaW - minMargin && ch >= minKbH) {
                return child;
            }
            View deeper = findNarrowedChild(child, areaW, minKbW, minKbH, minMargin, kbFlip, ovFlip, depth + 1);
            if (deeper != null) return deeper;
        }
        return null;
    }

    private static int[] expandForActiveOverlays(ViewGroup inputArea, int activeLeft, int activeRight, int areaW) {
        int left = activeLeft;
        int right = activeRight;
        for (String tag : OVERLAY_TAGS) {
            View ov = inputArea.findViewWithTag(tag);
            if (ov != null && ov.getVisibility() == View.VISIBLE && ov.getWidth() > 0) {
                int ovLeft = leftRelativeToAncestor(ov, inputArea);
                int ovRight = ovLeft + ov.getWidth();
                if (ovLeft < left) left = Math.max(0, ovLeft);
                if (ovRight > right) right = Math.min(areaW, ovRight);
            }
        }
        return new int[]{left, right};
    }

    static Rect computeTrimmedTouchableRect(Rect currentBounds, int winLeft, int winRight, int maxH) {
        if (currentBounds == null || winRight <= winLeft || maxH <= 0) return null;
        Rect r = new Rect(currentBounds);
        return r.intersect(winLeft, 0, winRight, maxH) ? r : null;
    }

    private static void trimTouchableRegion(
            InputMethodService.Insets outInsets, int winLeft, int winRight, int maxH) {
        if (winRight <= winLeft || maxH <= 0) return;
        if (outInsets.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_REGION
                && outInsets.touchableRegion != null
                && !outInsets.touchableRegion.isEmpty()) {
            if (outInsets.touchableRegion.isRect()) {
                Rect trimmed = computeTrimmedTouchableRect(
                        outInsets.touchableRegion.getBounds(), winLeft, winRight, maxH);
                if (trimmed != null) {
                    outInsets.touchableRegion.set(trimmed);
                }
            } else {
                outInsets.touchableRegion.op(winLeft, 0, winRight, maxH, Region.Op.INTERSECT);
            }
        } else if (outInsets.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_CONTENT
                || outInsets.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE) {
            int top = outInsets.touchableInsets == InputMethodService.Insets.TOUCHABLE_INSETS_VISIBLE
                    ? outInsets.visibleTopInsets : outInsets.contentTopInsets;
            outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION;
            outInsets.touchableRegion.set(winLeft, Math.max(0, top), winRight, maxH);
        }
    }

    private static void resetState(
            ViewGroup inputArea,
            View kbFlip,
            View ovFlip,
            int leftFlipId,
            int leftExpandId,
            int rightFlipId,
            int rightExpandId) {
        clearClipBoundsIfNeeded(inputArea);
        for (View frame : new View[]{kbFlip, ovFlip}) {
            if (frame == null) continue;
            for (int id : new int[]{leftFlipId, leftExpandId, rightFlipId, rightExpandId}) {
                if (id != 0) {
                    setTranslationXIfChanged(frame.findViewById(id), 0f);
                }
            }
        }
    }

    private static int leftRelativeToAncestor(View v, View ancestor) {
        int left = 0;
        View cur = v;
        while (cur != null && cur != ancestor) {
            left += cur.getLeft();
            android.view.ViewParent p = cur.getParent();
            if (!(p instanceof View)) break;
            cur = (View) p;
        }
        return left;
    }

    private static void setTranslationXIfChanged(View v, float tx) {
        if (v == null) return;
        if (Math.abs(v.getTranslationX() - tx) > 0.5f) {
            v.setTranslationX(tx);
        }
    }

    private static void setClipBoundsIfChanged(View v, int l, int t, int r, int b) {
        Rect cur = v.getClipBounds();
        if (cur == null || cur.left != l || cur.top != t || cur.right != r || cur.bottom != b) {
            v.setClipBounds(new Rect(l, t, r, b));
        }
    }

    private static void clearClipBoundsIfNeeded(View v) {
        if (v != null && v.getClipBounds() != null) {
            v.setClipBounds(null);
        }
    }

    private static int dp(float density, int dp) {
        return Math.round(dp * density);
    }
}
