package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.List;

import app.morphe.extension.swiftkey.I18n;

/**
 * In-place 3-tab live layout editor rendered directly inside the voice overlay container.
 * Uses pure programmatic Views (no AlertDialog) to stay 100% safe inside InputMethodService.
 */
final class VoiceOverlayEditor {

    interface Callbacks {
        void onSave(VoiceOverlayLayout layout);
        void onCancel();
        void onPreviewRequested(VoiceOverlayLayout working, Runnable returnToEditor);
        void onLiveChromeChanged(VoiceOverlayLayout working);
    }

    private VoiceOverlayEditor() {}

    static View build(Context ctx, VoiceOverlayLayout initial, int bottomInset, Callbacks callbacks) {
        return build(ctx, initial, bottomInset, 0, callbacks);
    }

    static View build(Context ctx, VoiceOverlayLayout initial, int bottomInset, int initialTab, Callbacks callbacks) {
        return build(ctx, initial, bottomInset, initialTab, false, callbacks);
    }

    static View build(
            Context ctx,
            VoiceOverlayLayout initial,
            int bottomInset,
            int initialTab,
            boolean compactHeight,
            Callbacks callbacks) {
        return build(ctx, initial, bottomInset, initialTab, compactHeight, false, callbacks);
    }

    static View build(
            Context ctx,
            VoiceOverlayLayout initial,
            int bottomInset,
            int initialTab,
            boolean compactHeight,
            boolean isFloating,
            Callbacks callbacks) {
        final VoiceOverlayLayout working = initial != null
                ? initial.copy()
                : VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD);
        final boolean dark = (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        final float d = ctx.getResources().getDisplayMetrics().density;
        final int hdrBtnDp = compactHeight ? 24 : 26;
        final int tabHdp = compactHeight ? 25 : 28;
        final int footerBtnDp = compactHeight ? 28 : 32;

        final int clampedTab = (initialTab >= 0 && initialTab <= 3) ? initialTab : 0;
        final int[] activeTab = {clampedTab}; // 0=Buttons, 1=Blocks, 2=Style, 3=Gestures
        final int[] savedScrollY = {0, 0, 0, 0};
        final boolean[] suppressScrollCapture = {false};
        final boolean[] selIsTools = {true};
        final int[] selIdx = {-1};
        // pickerMode: 0 = hidden, 1 = add to toolsRow, 2 = add to bottomRow, 3 = replace selected
        final int[] pickerMode = {0};
        // expandedGestureSlot: -1 = none, 0..5 = expanded gesture slot inline picker
        final int[] expandedGestureSlot = {-1};

        final FrameLayout wrapper = new FrameLayout(ctx);
        wrapper.setClickable(true);
        wrapper.setFocusable(true);

        final LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClickable(true);
        root.setFocusable(true);
        wrapper.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final Palette initPal = Palette.of(dark, working);
        applySurface(wrapper, root, initPal, working, d, bottomInset, true, isFloating, 0);

        final Runnable[] refreshBodyAndChrome = new Runnable[1];
        final Runnable[] animateTabRefresh = new Runnable[1];

        // 1. Persistent Header: title | Preview | Close (stays mounted across all option edits)
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        final TextView title = new TextView(ctx);
        title.setText(I18n.tr("Редактор панели", "Panel editor", "Editor del panel"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clampedTextDp(ctx, compactHeight ? 12.5f : 13.5f, 1.12f));
        title.setIncludeFontPadding(false);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(initPal.fg);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView previewBtn = makeChip(ctx, I18n.tr("Просмотр", "Preview", "Vista previa"),
                initPal.card, initPal.accent, initPal.accent, initPal.ripple, d, 11, 12, 0, 12);
        previewBtn.setGravity(Gravity.CENTER);
        previewBtn.setSingleLine(true);
        previewBtn.setMaxLines(1);
        previewBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clampedTextDp(ctx, 11f, 1.12f));
        previewBtn.setIncludeFontPadding(false);
        previewBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (callbacks != null) {
                callbacks.onPreviewRequested(working.copy(), () -> refreshBodyAndChrome[0].run());
            }
        });
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, hdrBtnDp));
        prevLp.rightMargin = dp(d, 6);
        header.addView(previewBtn, prevLp);

        final FrameLayout closeBtn = VoiceOverlayIcons.makeIconButton(ctx,
                VoiceOverlayIcons.ICON_CLOSE, 13, 13,
                Color.TRANSPARENT, Color.TRANSPARENT, initPal.sub, initPal.ripple, d, 13, 0);
        closeBtn.setContentDescription(I18n.tr("Закрыть", "Close", "Cerrar"));
        closeBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (callbacks != null) callbacks.onCancel();
        });
        header.addView(closeBtn, new LinearLayout.LayoutParams(dp(d, hdrBtnDp), dp(d, hdrBtnDp)));

        LinearLayout.LayoutParams hdrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hdrLp.bottomMargin = dp(d, 3);
        root.addView(header, hdrLp);

        // 2. Persistent Tab bar: Buttons | Blocks | Style | Gestures
        LinearLayout tabs = new LinearLayout(ctx);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        String[] tabLabels = {
                I18n.tr("Кнопки", "Buttons", "Botones"),
                I18n.tr("Блоки", "Blocks", "Bloques"),
                I18n.tr("Стиль", "Style", "Estilo"),
                I18n.tr("Жесты", "Gestures", "Gestos")
        };
        float[] tabWeights = {1f, 1f, 1f, 1f};
        final TextView[] tabViews = new TextView[tabLabels.length];
        for (int i = 0; i < tabLabels.length; i++) {
            final int idx = i;
            boolean active = activeTab[0] == idx;
            TextView tab = makeChip(ctx, tabLabels[i],
                    active ? initPal.accent : initPal.card,
                    active ? initPal.accent : initPal.stroke,
                    active ? initPal.accentFg : initPal.fg,
                    initPal.ripple, d, 11, 4, 0, 9);
            tab.setGravity(Gravity.CENTER);
            tab.setSingleLine(true);
            tab.setMaxLines(1);
            tab.setEllipsize(TextUtils.TruncateAt.END);
            applyChipAutoSize(tab, 7, 11);
            tabViews[i] = tab;
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(d, tabHdp), tabWeights[i]);
            if (i < tabLabels.length - 1) tlp.rightMargin = dp(d, 5);
            tabs.addView(tab, tlp);
        }
        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tabsLp.bottomMargin = dp(d, 4);
        root.addView(tabs, tabsLp);

        // 3. Persistent ScrollView + body wrapped with a soft bottom fade (never torn down on option toggle)
        final FrameLayout scrollHost = new FrameLayout(ctx);
        final ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(d, 12));
        scroll.setClipToPadding(true);
        scroll.setPadding(0, 0, 0, dp(d, 2));
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.setFillViewport(true);
        final LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.setClipToPadding(false);
        body.setPadding(0, 0, 0, dp(d, 8));
        scroll.addView(body, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scrollHost.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final View topFade = new View(ctx);
        topFade.setTag("editor_top_fade");
        topFade.setClickable(false);
        topFade.setFocusable(false);
        topFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        topFade.setVisibility(View.INVISIBLE);
        FrameLayout.LayoutParams topFadeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 10));
        topFadeLp.gravity = Gravity.TOP;
        scrollHost.addView(topFade, topFadeLp);

        final View bottomFade = new View(ctx);
        bottomFade.setClickable(false);
        bottomFade.setFocusable(false);
        bottomFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams fadeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 12));
        fadeLp.gravity = Gravity.BOTTOM;
        scrollHost.addView(bottomFade, fadeLp);

        scroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
            if (!suppressScrollCapture[0]) {
                int sy = scroll.getScrollY();
                savedScrollY[activeTab[0]] = sy;
                topFade.setVisibility(sy > 0 ? View.VISIBLE : View.INVISIBLE);
            }
        });

        root.addView(scrollHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 4. Persistent divider + pinned bottom bar: Reset | Cancel | Save
        final View footerDivider = new View(ctx);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(d, 1)));
        divLp.topMargin = dp(d, 1);
        divLp.bottomMargin = dp(d, 3);
        root.addView(footerDivider, divLp);

        LinearLayout footer = new LinearLayout(ctx);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams footLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        final TextView resetBtn = makeChip(ctx, I18n.tr("Сброс", "Reset", "Reset"),
                initPal.card, initPal.stroke, initPal.sub, initPal.ripple, d, 12, 6, 0, 9);
        resetBtn.setGravity(Gravity.CENTER);
        resetBtn.setSingleLine(true);
        resetBtn.setMaxLines(1);
        applyChipAutoSize(resetBtn, 8, 12);
        resetBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            copyInto(working, VoiceOverlayLayout.forPreset(VoiceOverlayLayout.PRESET_STANDARD));
            savedScrollY[0] = 0;
            savedScrollY[1] = 0;
            savedScrollY[2] = 0;
            savedScrollY[3] = 0;
            selIdx[0] = -1;
            pickerMode[0] = 0;
            expandedGestureSlot[0] = -1;
            scroll.scrollTo(0, 0);
            topFade.setVisibility(View.INVISIBLE);
            if (callbacks != null) callbacks.onLiveChromeChanged(working.copy());
            refreshBodyAndChrome[0].run();
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, dp(d, footerBtnDp), 0.85f);
        rlp.rightMargin = dp(d, 6);
        footer.addView(resetBtn, rlp);

        final TextView cancelBtn = makeChip(ctx, I18n.tr("Отмена", "Cancel", "Cancelar"),
                initPal.card, initPal.stroke, initPal.fg, initPal.ripple, d, 12, 6, 0, 9);
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setSingleLine(true);
        cancelBtn.setMaxLines(1);
        applyChipAutoSize(cancelBtn, 8, 12);
        cancelBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (callbacks != null) callbacks.onCancel();
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(d, footerBtnDp), 0.95f);
        clp.rightMargin = dp(d, 6);
        footer.addView(cancelBtn, clp);

        final TextView saveBtn = makeChip(ctx, I18n.tr("Сохранить", "Save", "Guardar"),
                initPal.done, initPal.done, initPal.doneFg, initPal.ripple, d, 12, 6, 0, 9);
        saveBtn.setGravity(Gravity.CENTER);
        saveBtn.setSingleLine(true);
        saveBtn.setMaxLines(1);
        applyChipAutoSize(saveBtn, 8, 12);
        saveBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            if (callbacks != null) callbacks.onSave(working.copy());
        });
        footer.addView(saveBtn, new LinearLayout.LayoutParams(0, dp(d, footerBtnDp), 1.2f));
        root.addView(footer, footLp);

        final Runnable updateChrome = () -> {
            Palette pal = Palette.of(dark, working);
            applySurface(wrapper, root, pal, working, d, bottomInset, true, isFloating, 0);

            title.setTextColor(pal.fg);
            previewBtn.setTextColor(pal.accent);
            previewBtn.setBackground(makePressBg(pal.card, pal.accent, pal.ripple, dp(d, 12), dp(d, 1)));
            closeBtn.setBackground(makePressBg(Color.TRANSPARENT, Color.TRANSPARENT, pal.ripple, dp(d, 13), 0));

            for (int i = 0; i < tabViews.length; i++) {
                TextView tab = tabViews[i];
                if (tab == null) continue;
                boolean active = activeTab[0] == i;
                tab.setTextColor(active ? pal.accentFg : pal.fg);
                tab.setBackground(makePressBg(
                        active ? pal.accent : pal.card,
                        active ? pal.accent : pal.stroke,
                        pal.ripple, dp(d, 9), dp(d, 1)));
            }

            int fadeTopBase = pal.glass ? pal.bgTop : pal.bg;
            int fadeTopTransparent = fadeTopBase & 0x00FFFFFF;
            topFade.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM, new int[]{fadeTopBase, fadeTopTransparent}));
            topFade.setVisibility(scroll.getScrollY() > 0 ? View.VISIBLE : View.INVISIBLE);

            int fadeBase = pal.glass ? pal.bgBottom : pal.bg;
            int fadeTransparent = fadeBase & 0x00FFFFFF;
            bottomFade.setBackground(new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM, new int[]{fadeTransparent, fadeBase}));
            footerDivider.setBackgroundColor(VoiceOverlayIndicator.withAlpha(pal.stroke, pal.dark ? 160 : 190));

            resetBtn.setTextColor(pal.sub);
            resetBtn.setBackground(makePressBg(pal.card, pal.stroke, pal.ripple, dp(d, 9), dp(d, 1)));
            cancelBtn.setTextColor(pal.fg);
            cancelBtn.setBackground(makePressBg(pal.card, pal.stroke, pal.ripple, dp(d, 9), dp(d, 1)));
            saveBtn.setTextColor(pal.doneFg);
            saveBtn.setBackground(makePressBg(pal.done, pal.done, pal.ripple, dp(d, 9), dp(d, 1)));
        };

        final Runnable populateActiveTabBody = () -> {
            Palette pal = Palette.of(dark, working);
            body.removeAllViews();
            if (activeTab[0] == 0) {
                buildButtonsTab(ctx, body, working, pal, d, selIsTools, selIdx, pickerMode, refreshBodyAndChrome[0]);
            } else if (activeTab[0] == 1) {
                buildBlocksTab(ctx, body, working, pal, d,
                        () -> {
                            if (callbacks != null) callbacks.onLiveChromeChanged(working.copy());
                            refreshBodyAndChrome[0].run();
                        },
                        () -> {
                            if (callbacks != null) callbacks.onLiveChromeChanged(working.copy());
                        });
            } else if (activeTab[0] == 2) {
                buildStyleTab(ctx, body, working, pal, d, () -> {
                    if (callbacks != null) callbacks.onLiveChromeChanged(working.copy());
                    refreshBodyAndChrome[0].run();
                });
            } else {
                buildGesturesTab(ctx, body, working, pal, d, expandedGestureSlot, callbacks, refreshBodyAndChrome[0]);
            }
        };

        refreshBodyAndChrome[0] = () -> {
            final int curTab = activeTab[0];
            final int curScrollY = scroll.getScrollY();
            savedScrollY[curTab] = curScrollY;
            suppressScrollCapture[0] = true;
            updateChrome.run();
            try {
                if (body.isLaidOut()) {
                    ChangeBounds cb = new ChangeBounds();
                    cb.setDuration(140L);
                    cb.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));
                    TransitionManager.endTransitions(body);
                    TransitionManager.beginDelayedTransition(body, cb);
                }
            } catch (Throwable ignored) {}
            populateActiveTabBody.run();
            scroll.scrollTo(0, curScrollY);
            topFade.setVisibility(curScrollY > 0 ? View.VISIBLE : View.INVISIBLE);
            scroll.post(() -> {
                if (activeTab[0] == curTab) {
                    scroll.scrollTo(0, curScrollY);
                    int actualY = scroll.getScrollY();
                    savedScrollY[curTab] = actualY;
                    topFade.setVisibility(actualY > 0 ? View.VISIBLE : View.INVISIBLE);
                }
                suppressScrollCapture[0] = false;
            });
        };

        animateTabRefresh[0] = () -> {
            final int targetTab = activeTab[0];
            final int targetScrollY = savedScrollY[targetTab];
            suppressScrollCapture[0] = true;
            updateChrome.run();
            try {
                if (scrollHost.isLaidOut()) {
                    TransitionSet set = new TransitionSet();
                    set.setOrdering(TransitionSet.ORDERING_TOGETHER);
                    PathInterpolator interp = new PathInterpolator(0.2f, 0f, 0f, 1f);
                    ChangeBounds cb = new ChangeBounds();
                    cb.setDuration(150L);
                    cb.setInterpolator(interp);
                    Fade fadeOut = new Fade(Fade.OUT);
                    fadeOut.setDuration(80L);
                    fadeOut.setInterpolator(interp);
                    Fade fadeIn = new Fade(Fade.IN);
                    fadeIn.setDuration(140L);
                    fadeIn.setInterpolator(interp);
                    set.addTransition(cb);
                    set.addTransition(fadeOut);
                    set.addTransition(fadeIn);
                    TransitionManager.endTransitions(scrollHost);
                    TransitionManager.beginDelayedTransition(scrollHost, set);
                }
            } catch (Throwable ignored) {}
            populateActiveTabBody.run();
            scroll.scrollTo(0, targetScrollY);
            topFade.setVisibility(targetScrollY > 0 ? View.VISIBLE : View.INVISIBLE);
            scroll.post(() -> {
                if (activeTab[0] == targetTab) {
                    scroll.scrollTo(0, targetScrollY);
                    int actualY = scroll.getScrollY();
                    savedScrollY[targetTab] = actualY;
                    topFade.setVisibility(actualY > 0 ? View.VISIBLE : View.INVISIBLE);
                }
                suppressScrollCapture[0] = false;
            });
        };

        for (int i = 0; i < tabViews.length; i++) {
            final int idx = i;
            tabViews[i].setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (activeTab[0] == idx) return;
                savedScrollY[activeTab[0]] = scroll.getScrollY();
                activeTab[0] = idx;
                pickerMode[0] = 0;
                expandedGestureSlot[0] = -1;
                animateTabRefresh[0].run();
            });
        }

        updateChrome.run();
        populateActiveTabBody.run();
        return wrapper;
    }

    private static void buildButtonsTab(
            Context ctx,
            LinearLayout body,
            VoiceOverlayLayout working,
            Palette pal,
            float d,
            boolean[] selIsTools,
            int[] selIdx,
            int[] pickerMode,
            Runnable refresh) {
        // Clamp selection if list shrunk
        List<String> curRow = selIsTools[0] ? working.toolsRow : working.bottomRow;
        if (selIdx[0] >= curRow.size()) selIdx[0] = -1;

        addEditableRowSection(ctx, body,
                I18n.tr("Ряд 1 · Инструменты", "Row 1 · Tools", "Fila 1 · Herramientas"),
                true, working.showToolsRow, working.toolsRow, VoiceOverlayLayout.MAX_TOOLS_ROW,
                pal, d, selIsTools, selIdx, pickerMode,
                () -> {
                    working.showToolsRow = !working.showToolsRow;
                    working.markCustom();
                    refresh.run();
                },
                refresh);

        addEditableRowSection(ctx, body,
                I18n.tr("Ряд 2 · Нижний ряд", "Row 2 · Bottom bar", "Fila 2 · Barra inferior"),
                false, working.showBottomRow, working.bottomRow, VoiceOverlayLayout.MAX_BOTTOM_ROW,
                pal, d, selIsTools, selIdx, pickerMode,
                () -> {
                    working.showBottomRow = !working.showBottomRow;
                    working.markCustom();
                    refresh.run();
                },
                refresh);

        // Selected button action strip
        if (selIdx[0] >= 0) {
            List<String> row = selIsTools[0] ? working.toolsRow : working.bottomRow;
            String actId = row.get(selIdx[0]);

            LinearLayout bar = new LinearLayout(ctx);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setPadding(dp(d, 8), dp(d, 6), dp(d, 8), dp(d, 6));
            bar.setBackground(pill(pal.card, pal.accent, dp(d, 10), dp(d, 1)));

            TextView name = new TextView(ctx);
            name.setText(VoiceOverlayLayout.getActionLabel(actId));
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setTextColor(pal.fg);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            bar.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            boolean canLeft = selIdx[0] > 0;
            FrameLayout leftBtn = VoiceOverlayIcons.makeIconButton(ctx,
                    VoiceOverlayIcons.ICON_CHEVRON_LEFT, 15, 15,
                    pal.bg, pal.stroke, canLeft ? pal.fg : pal.sub, pal.ripple, d, 8, 1);
            leftBtn.setEnabled(canLeft);
            leftBtn.setAlpha(canLeft ? 1f : 0.4f);
            leftBtn.setContentDescription(I18n.tr("Сдвинуть влево", "Move left", "Mover izq."));
            leftBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (working.moveAction(selIsTools[0], selIdx[0], -1)) {
                    selIdx[0]--;
                    refresh.run();
                }
            });
            bar.addView(leftBtn, miniSquareLp(d));

            boolean canRight = selIdx[0] < row.size() - 1;
            FrameLayout rightBtn = VoiceOverlayIcons.makeIconButton(ctx,
                    VoiceOverlayIcons.ICON_CHEVRON_RIGHT, 15, 15,
                    pal.bg, pal.stroke, canRight ? pal.fg : pal.sub, pal.ripple, d, 8, 1);
            rightBtn.setEnabled(canRight);
            rightBtn.setAlpha(canRight ? 1f : 0.4f);
            rightBtn.setContentDescription(I18n.tr("Сдвинуть вправо", "Move right", "Mover der."));
            rightBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (working.moveAction(selIsTools[0], selIdx[0], 1)) {
                    selIdx[0]++;
                    refresh.run();
                }
            });
            bar.addView(rightBtn, miniSquareLp(d));

            TextView swapBtn = makeMiniBtn(ctx, I18n.tr("Заменить", "Swap", "Cambiar"), pal, d, true);
            swapBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                pickerMode[0] = (pickerMode[0] == 3) ? 0 : 3;
                refresh.run();
            });
            bar.addView(swapBtn, miniLp(d));

            FrameLayout delBtn = VoiceOverlayIcons.makeIconButton(ctx,
                    VoiceOverlayIcons.ICON_TRASH, 15, 15,
                    pal.bg, pal.stroke, 0xFFEF4444, pal.ripple, d, 8, 1);
            delBtn.setContentDescription(I18n.tr("Удалить", "Remove", "Quitar"));
            delBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                working.removeAction(selIsTools[0], selIdx[0]);
                selIdx[0] = -1;
                pickerMode[0] = 0;
                refresh.run();
            });
            bar.addView(delBtn, new LinearLayout.LayoutParams(dp(d, 32), dp(d, 30)));

            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            barLp.topMargin = dp(d, 4);
            barLp.bottomMargin = dp(d, 4);
            body.addView(bar, barLp);
        } else if (pickerMode[0] == 0) {
            TextView hint = new TextView(ctx);
            hint.setText(I18n.tr(
                    "Нажми на кнопку выше, чтобы сдвинуть, заменить или убрать её, либо «+» для добавления.",
                    "Tap any button above to move, swap, or remove it, or tap «+» to add an action.",
                    "Pulsa un botón para moverlo, cambiarlo o quitarlo, o «+» para añadir."));
            hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            hint.setTextColor(pal.sub);
            hint.setPadding(dp(d, 2), dp(d, 2), dp(d, 2), dp(d, 4));
            body.addView(hint);
        }

        // Inline action picker grid (no dialogs!)
        if (pickerMode[0] != 0) {
            LinearLayout pickerBox = new LinearLayout(ctx);
            pickerBox.setOrientation(LinearLayout.VERTICAL);
            pickerBox.setPadding(dp(d, 8), dp(d, 6), dp(d, 8), dp(d, 6));
            pickerBox.setBackground(pill(pal.card, pal.stroke, dp(d, 10), dp(d, 1)));

            LinearLayout pHdr = new LinearLayout(ctx);
            pHdr.setOrientation(LinearLayout.HORIZONTAL);
            pHdr.setGravity(Gravity.CENTER_VERTICAL);
            TextView pTitle = new TextView(ctx);
            pTitle.setText(pickerMode[0] == 3
                    ? I18n.tr("Выбери новое действие", "Choose replacement action", "Elige acción")
                    : I18n.tr("Добавить кнопку в ряд", "Add button to row", "Añadir botón"));
            pTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            pTitle.setTypeface(Typeface.DEFAULT_BOLD);
            pTitle.setTextColor(pal.accent);
            pHdr.addView(pTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView pClose = makeChip(ctx, I18n.tr("Скрыть", "Hide", "Cerrar"),
                    Color.TRANSPARENT, pal.stroke, pal.sub, pal.ripple, d, 10, 8, 3, 8);
            pClose.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                pickerMode[0] = 0;
                refresh.run();
            });
            pHdr.addView(pClose);
            LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            phLp.bottomMargin = dp(d, 6);
            pickerBox.addView(pHdr, phLp);

            int cols = 3;
            List<String> all = VoiceOverlayLayout.ALL_ACTIONS;
            for (int i = 0; i < all.size(); i += cols) {
                LinearLayout gridRow = new LinearLayout(ctx);
                gridRow.setOrientation(LinearLayout.HORIZONTAL);
                for (int c = 0; c < cols; c++) {
                    int idx = i + c;
                    if (idx < all.size()) {
                        final String actionId = all.get(idx);
                        TextView item = makeChip(ctx, VoiceOverlayLayout.getActionLabel(actionId),
                                pal.bg, pal.stroke, pal.fg, pal.ripple, d, 10, 5, 0, 8);
                        item.setGravity(Gravity.CENTER);
                        item.setSingleLine(true);
                        item.setMaxLines(1);
                        item.setEllipsize(TextUtils.TruncateAt.END);
                        applyChipAutoSize(item, 7, 10);
                        int ic = VoiceOverlayIcons.iconForAction(actionId);
                        if (ic != VoiceOverlayIcons.ICON_NONE) {
                            VoiceOverlayIcons.setStartIcon(item, ic, 13, pal.fg, 5);
                        }
                        item.setOnClickListener(v -> {
                            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                            if (pickerMode[0] == 1) {
                                working.addAction(true, actionId);
                                selIsTools[0] = true;
                                selIdx[0] = working.toolsRow.size() - 1;
                            } else if (pickerMode[0] == 2) {
                                working.addAction(false, actionId);
                                selIsTools[0] = false;
                                selIdx[0] = working.bottomRow.size() - 1;
                            } else if (pickerMode[0] == 3 && selIdx[0] >= 0) {
                                working.replaceAction(selIsTools[0], selIdx[0], actionId);
                            }
                            pickerMode[0] = 0;
                            refresh.run();
                        });
                        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, dp(d, 32), 1f);
                        if (c < cols - 1) ilp.rightMargin = dp(d, 5);
                        gridRow.addView(item, ilp);
                    } else {
                        gridRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
                    }
                }
                LinearLayout.LayoutParams grLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                grLp.bottomMargin = dp(d, 5);
                pickerBox.addView(gridRow, grLp);
            }

            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pbLp.topMargin = dp(d, 4);
            body.addView(pickerBox, pbLp);
        }
    }

    private static void addEditableRowSection(
            Context ctx,
            LinearLayout parent,
            String label,
            boolean isTools,
            boolean visible,
            List<String> row,
            int maxItems,
            Palette pal,
            float d,
            boolean[] selIsTools,
            int[] selIdx,
            int[] pickerMode,
            Runnable onToggleVisibility,
            Runnable refresh) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(ctx);
        lbl.setText(label + " (" + row.size() + "/" + maxItems + ")");
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clampedTextDp(ctx, 11f, 1.12f));
        lbl.setIncludeFontPadding(false);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        lbl.setTextColor(pal.sub);
        hdr.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView visChip = makeChip(ctx,
                visible ? I18n.tr("Показан", "Shown", "Visible") : I18n.tr("Скрыт", "Hidden", "Oculto"),
                visible ? pal.card : Color.TRANSPARENT,
                visible ? pal.accent : pal.stroke,
                visible ? pal.accent : pal.sub,
                pal.ripple, d, 10, 8, 3, 8);
        visChip.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            onToggleVisibility.run();
        });
        hdr.addView(visChip);

        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(d, 4);
        parent.addView(hdr, hlp);

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout chipRow = new LinearLayout(ctx);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setGravity(Gravity.CENTER_VERTICAL);
        hsv.addView(chipRow);

        for (int i = 0; i < row.size(); i++) {
            final int idx = i;
            String actId = row.get(i);
            boolean selected = selIdx[0] == idx && selIsTools[0] == isTools;
            int fill = selected ? pal.accent : pal.card;
            int stroke = selected ? pal.accent : pal.stroke;
            int fg = selected ? pal.accentFg : pal.fg;
            View btn;
            LinearLayout.LayoutParams blp;
            if (VoiceOverlayIcons.isIconOnlyAction(actId)) {
                int ic = VoiceOverlayIcons.iconForAction(actId);
                int iw = (ic == VoiceOverlayIcons.ICON_BACKSPACE || ic == VoiceOverlayIcons.ICON_ENTER) ? 20 : 16;
                int ih = (ic == VoiceOverlayIcons.ICON_BACKSPACE || ic == VoiceOverlayIcons.ICON_ENTER) ? 14 : 16;
                btn = VoiceOverlayIcons.makeIconButton(ctx, ic, iw, ih, fill, stroke, fg, pal.ripple, d, 9, 1);
                btn.setContentDescription(VoiceOverlayLayout.getActionLabel(actId));
                blp = new LinearLayout.LayoutParams(dp(d, 40), dp(d, 34));
            } else {
                TextView tv = makeChip(ctx, VoiceOverlayLayout.getActionShortLabel(actId),
                        fill, stroke, fg, pal.ripple, d, 11, 10, 7, 9);
                tv.setGravity(Gravity.CENTER);
                int ic = VoiceOverlayIcons.iconForAction(actId);
                if (ic != VoiceOverlayIcons.ICON_NONE) {
                    VoiceOverlayIcons.setStartIcon(tv, ic, 13, fg, 4);
                }
                btn = tv;
                blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 34));
            }
            btn.setAlpha(visible ? 1f : 0.45f);
            btn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (selected) {
                    selIdx[0] = -1;
                    pickerMode[0] = 0;
                } else {
                    selIsTools[0] = isTools;
                    selIdx[0] = idx;
                    if (pickerMode[0] != 3) pickerMode[0] = 0;
                }
                refresh.run();
            });
            blp.rightMargin = dp(d, 6);
            chipRow.addView(btn, blp);
        }

        if (row.size() < maxItems) {
            boolean addingHere = pickerMode[0] == (isTools ? 1 : 2);
            FrameLayout addBtn = VoiceOverlayIcons.makeIconButton(ctx,
                    VoiceOverlayIcons.ICON_PLUS, 15, 15,
                    addingHere ? pal.accent : pal.card,
                    pal.accent,
                    addingHere ? pal.accentFg : pal.accent,
                    pal.ripple, d, 9, 1);
            addBtn.setContentDescription(I18n.tr("Добавить кнопку", "Add button", "Añadir botón"));
            addBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                pickerMode[0] = addingHere ? 0 : (isTools ? 1 : 2);
                selIdx[0] = -1;
                refresh.run();
            });
            chipRow.addView(addBtn, new LinearLayout.LayoutParams(dp(d, 38), dp(d, 34)));
        }

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(d, 8);
        parent.addView(hsv, slp);
    }

    private static void buildBlocksTab(
            Context ctx,
            LinearLayout body,
            VoiceOverlayLayout working,
            Palette pal,
            float d,
            Runnable onChanged,
            Runnable onLivePreviewOnly) {
        // Panel width & side (one-handed anchoring)
        addSectionTitle(ctx, body, I18n.tr("Режим одной руки", "One-hand mode", "Una mano"), pal, d);
        String[] sides = {
                VoiceOverlayLayout.SIDE_FULL,
                VoiceOverlayLayout.SIDE_LEFT,
                VoiceOverlayLayout.SIDE_RIGHT
        };
        addSegmentedRow(ctx, body, sides,
                new String[]{
                        VoiceOverlayLayout.getSideLabel(sides[0]),
                        VoiceOverlayLayout.getSideLabel(sides[1]),
                        VoiceOverlayLayout.getSideLabel(sides[2])
                },
                working.panelSide, pal, d, val -> {
                    working.setPanelSideWithWidth(val);
                    onChanged.run();
                });

        // Continuous width slider (68..100%)
        addSliderRow(ctx, body,
                I18n.tr("Ширина панели", "Panel width", "Ancho del panel"),
                working.widthPercent,
                VoiceOverlayLayout.MIN_WIDTH_PERCENT,
                VoiceOverlayLayout.MAX_WIDTH_PERCENT,
                2,
                "%",
                pal, d,
                val -> {
                    working.setWidthPercentClamped(val);
                    if (onLivePreviewOnly != null) onLivePreviewOnly.run();
                },
                onChanged);

        // Continuous height slider (75..135%) + quick presets
        addSliderRow(ctx, body,
                I18n.tr("Высота панели", "Panel height", "Altura del panel"),
                working.heightPercent,
                VoiceOverlayLayout.MIN_HEIGHT_PERCENT,
                VoiceOverlayLayout.MAX_HEIGHT_PERCENT,
                5,
                "%",
                pal, d,
                val -> {
                    working.setHeightPercentClamped(val);
                    if (onLivePreviewOnly != null) onLivePreviewOnly.run();
                },
                onChanged);

        String[] heights = {
                VoiceOverlayLayout.HEIGHT_COMPACT,
                VoiceOverlayLayout.HEIGHT_STANDARD,
                VoiceOverlayLayout.HEIGHT_TALL
        };
        addSegmentedRow(ctx, body, heights,
                new String[]{
                        VoiceOverlayLayout.getHeightLabel(heights[0]),
                        VoiceOverlayLayout.getHeightLabel(heights[1]),
                        VoiceOverlayLayout.getHeightLabel(heights[2])
                },
                working.heightMode, pal, d, val -> {
                    working.setHeightModePreset(val);
                    onChanged.run();
                });

        // Visual break before secondary controls so "Bottom offset" starts cleanly below the fold
        // rather than peeking half-sliced above the footer bar.
        View belowFoldSpacer = new View(ctx);
        body.addView(belowFoldSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 14)));

        // Bottom margin / lift (0..48 dp)
        addSliderRow(ctx, body,
                I18n.tr("Отступ снизу", "Bottom offset", "Margen inferior"),
                working.bottomMarginDp,
                VoiceOverlayLayout.MIN_BOTTOM_MARGIN_DP,
                VoiceOverlayLayout.MAX_BOTTOM_MARGIN_DP,
                4,
                " dp",
                pal, d,
                val -> {
                    working.setBottomMarginClamped(val);
                    if (onLivePreviewOnly != null) onLivePreviewOnly.run();
                },
                onChanged);

        // Recording indicator style (Capsule Glow, shadcn Minimal, Aurora Edge, Classic Button)
        addSectionTitle(ctx, body, I18n.tr("Индикатор записи", "Recording indicator", "Indicador"), pal, d);
        String[] inds = VoiceOverlayLayout.ALL_INDICATORS;
        addSegmentedRow(ctx, body, inds,
                new String[]{
                        VoiceOverlayLayout.getIndicatorLabel(inds[0]),
                        VoiceOverlayLayout.getIndicatorLabel(inds[1]),
                        VoiceOverlayLayout.getIndicatorLabel(inds[2]),
                        VoiceOverlayLayout.getIndicatorLabel(inds[3])
                },
                working.indicatorStyle, pal, d, val -> {
                    working.indicatorStyle = val;
                    working.markCustom();
                    onChanged.run();
                });

        // Indicator / pause button size — always available for every indicator style
        addSectionTitle(ctx, body,
                VoiceOverlayLayout.IND_BUTTON.equals(working.indicatorStyle)
                        ? I18n.tr("Размер кнопки паузы", "Pause button size", "Tamaño de pausa")
                        : I18n.tr("Размер индикатора", "Indicator size", "Tamaño indicador"),
                pal, d);
        String[] sizes = {VoiceOverlayLayout.PAUSE_S, VoiceOverlayLayout.PAUSE_M, VoiceOverlayLayout.PAUSE_L};
        String[] sizeLabels = VoiceOverlayLayout.IND_BUTTON.equals(working.indicatorStyle)
                ? new String[]{"S (38dp)", "M (46dp)", "L (54dp)"}
                : new String[]{
                        I18n.tr("S · Компакт", "S · Compact", "S"),
                        I18n.tr("M · Средний", "M · Medium", "M"),
                        I18n.tr("L · Крупный", "L · Large", "L")
                };
        addSegmentedRow(ctx, body, sizes, sizeLabels,
                working.pauseSize, pal, d, val -> {
                    working.pauseSize = val;
                    working.markCustom();
                    onChanged.run();
                });

        // Pause alignment (classic circular Play/Pause button)
        if (VoiceOverlayLayout.IND_BUTTON.equals(working.indicatorStyle)) {
            addSectionTitle(ctx, body, I18n.tr("Позиция кнопки паузы", "Pause button position", "Posición de pausa"), pal, d);
            String[] aligns = {
                    VoiceOverlayLayout.ALIGN_LEFT,
                    VoiceOverlayLayout.ALIGN_CENTER,
                    VoiceOverlayLayout.ALIGN_RIGHT
            };
            addSegmentedRow(ctx, body, aligns,
                    new String[]{
                            VoiceOverlayLayout.getAlignLabel(aligns[0]),
                            VoiceOverlayLayout.getAlignLabel(aligns[1]),
                            VoiceOverlayLayout.getAlignLabel(aligns[2])
                    },
                    working.pauseAlign, pal, d, val -> {
                        working.pauseAlign = val;
                        working.markCustom();
                        onChanged.run();
                    });
        }

        // Block toggles (2-column grid)
        addSectionTitle(ctx, body, I18n.tr("Показывать блоки", "Visible blocks", "Bloques visibles"), pal, d);
        Object[][] toggles = {
                {I18n.tr("Верхняя строка", "Top bar", "Barra sup."), working.showTopBar, (Runnable) () -> working.showTopBar = !working.showTopBar},
                {I18n.tr("Режим (Стрим)", "Mode pill", "Modo"), working.showModePill, (Runnable) () -> working.showModePill = !working.showModePill},
                {I18n.tr("Таймер", "Timer", "Tiempo"), working.showTimer, (Runnable) () -> working.showTimer = !working.showTimer},
                {I18n.tr("Строка статуса", "Status line", "Estado"), working.showStatus, (Runnable) () -> working.showStatus = !working.showStatus},
                {I18n.tr("Волна звука", "Waveform", "Onda"), working.showWaveform, (Runnable) () -> working.showWaveform = !working.showWaveform},
                {I18n.tr("Ряд инструментов", "Tools row", "Herramientas"), working.showToolsRow, (Runnable) () -> working.showToolsRow = !working.showToolsRow},
                {I18n.tr("Нижний ряд", "Bottom bar", "Barra inf."), working.showBottomRow, (Runnable) () -> working.showBottomRow = !working.showBottomRow},
                {I18n.tr("По высоте клав.", "Match keyboard", "Altura teclado"), working.matchKeyboardHeight, (Runnable) () -> working.matchKeyboardHeight = !working.matchKeyboardHeight}
        };
        for (int i = 0; i < toggles.length; i += 2) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2; c++) {
                int idx = i + c;
                if (idx < toggles.length) {
                    final String text = (String) toggles[idx][0];
                    final boolean checked = (Boolean) toggles[idx][1];
                    final Runnable toggleFn = (Runnable) toggles[idx][2];
                    TextView pill = makeChip(ctx, text,
                            checked ? pal.accent : pal.card,
                            checked ? pal.accent : pal.stroke,
                            checked ? pal.accentFg : pal.fg,
                            pal.ripple, d, 11, 8, 0, 9);
                    VoiceOverlayIcons.setStartIcon(pill,
                            checked ? VoiceOverlayIcons.ICON_CHECK : VoiceOverlayIcons.ICON_CIRCLE,
                            12, checked ? pal.accentFg : pal.sub, 5);
                    pill.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                    pill.setSingleLine(true);
                    pill.setMaxLines(1);
                    pill.setEllipsize(TextUtils.TruncateAt.END);
                    applyChipAutoSize(pill, 7, 11);
                    pill.setOnClickListener(v -> {
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        toggleFn.run();
                        working.markCustom();
                        onChanged.run();
                    });
                    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, dp(d, 32), 1f);
                    if (c == 0) plp.rightMargin = dp(d, 6);
                    row.addView(pill, plp);
                } else {
                    row.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(d, 5);
            body.addView(row, rlp);
        }

        TextView dragHint = new TextView(ctx);
        dragHint.setText(I18n.tr(
                "Совет: панель можно тянуть за верхнюю ручку вверх/вниз или за внутренний край в режиме одной руки.",
                "Tip: drag the top handle up/down or the inner edge in one-hand mode to resize live.",
                "Consejo: arrastra el borde superior o lateral en modo una mano para redimensionar."));
        dragHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        dragHint.setTextColor(pal.sub);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(d, 2);
        hintLp.bottomMargin = dp(d, 2);
        body.addView(dragHint, hintLp);
    }

    private static void buildStyleTab(
            Context ctx,
            LinearLayout body,
            VoiceOverlayLayout working,
            Palette pal,
            float d,
            Runnable onChanged) {
        // Presets single horizontal strip (auto-fills width on standard phones, scrolls cleanly on large font scale)
        addSectionTitle(ctx, body, I18n.tr("Готовые пресеты", "Quick presets", "Preajustes"), pal, d);
        HorizontalScrollView presetHsv = new HorizontalScrollView(ctx);
        presetHsv.setHorizontalScrollBarEnabled(false);
        presetHsv.setFillViewport(true);
        presetHsv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        LinearLayout presetRow = new LinearLayout(ctx);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] presets = VoiceOverlayLayout.ALL_PRESETS;
        for (int i = 0; i < presets.length; i++) {
            final String pid = presets[i];
            boolean active = pid.equals(working.presetId);
            TextView chip = makeChip(ctx, VoiceOverlayLayout.getPresetLabel(pid),
                    active ? pal.accent : pal.card,
                    active ? pal.accent : pal.stroke,
                    active ? pal.accentFg : pal.fg,
                    pal.ripple, d, 11, 8, 0, 9);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                VoiceOverlayLayout presetLayout = VoiceOverlayLayout.forPreset(pid);
                // Preserve user's custom gesture bindings when switching visual presets
                presetLayout.gesturesEnabled = working.gesturesEnabled;
                presetLayout.gestureAreaMode = working.gestureAreaMode;
                presetLayout.gestureRectShowBorder = working.gestureRectShowBorder;
                presetLayout.gestureRectLeft = working.gestureRectLeft;
                presetLayout.gestureRectTop = working.gestureRectTop;
                presetLayout.gestureRectRight = working.gestureRectRight;
                presetLayout.gestureRectBottom = working.gestureRectBottom;
                presetLayout.gestureSwipeLeft = working.gestureSwipeLeft;
                presetLayout.gestureSwipeRight = working.gestureSwipeRight;
                presetLayout.gestureSwipeUp = working.gestureSwipeUp;
                presetLayout.gestureSwipeDown = working.gestureSwipeDown;
                presetLayout.gestureTap = working.gestureTap;
                presetLayout.gestureLongPress = working.gestureLongPress;
                copyInto(working, presetLayout);
                onChanged.run();
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 28), 1f);
            if (i < presets.length - 1) plp.rightMargin = dp(d, 5);
            presetRow.addView(chip, plp);
        }
        presetHsv.addView(presetRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.bottomMargin = dp(d, 6);
        body.addView(presetHsv, prLp);

        // Surface style
        addSectionTitle(ctx, body, I18n.tr("Стиль поверхности", "Surface style", "Estilo de superficie"), pal, d);
        String[] styles = {
                VoiceOverlayLayout.STYLE_CARD,
                VoiceOverlayLayout.STYLE_GLASS,
                VoiceOverlayLayout.STYLE_CAPSULE
        };
        addSegmentedRow(ctx, body, styles,
                new String[]{
                        VoiceOverlayLayout.getStyleLabel(styles[0]),
                        VoiceOverlayLayout.getStyleLabel(styles[1]),
                        VoiceOverlayLayout.getStyleLabel(styles[2])
                },
                working.surfaceStyle, pal, d, val -> {
                    working.surfaceStyle = val;
                    working.markCustom();
                    onChanged.run();
                });

        // Action button label style (Auto / Text / Icons)
        addSectionTitle(ctx, body, I18n.tr("Вид кнопок", "Button style", "Estilo de botones"), pal, d);
        String[] btnStyles = VoiceOverlayLayout.ALL_BUTTON_STYLES;
        addSegmentedRow(ctx, body, btnStyles,
                new String[]{
                        VoiceOverlayLayout.getButtonStyleLabel(btnStyles[0]),
                        VoiceOverlayLayout.getButtonStyleLabel(btnStyles[1]),
                        VoiceOverlayLayout.getButtonStyleLabel(btnStyles[2])
                },
                working.buttonLabelStyle, pal, d, val -> {
                    working.buttonLabelStyle = val;
                    working.markCustom();
                    onChanged.run();
                });

        // Accent color swatches
        addSectionTitle(ctx, body, I18n.tr("Акцентный цвет", "Accent color", "Color de acento"), pal, d);
        LinearLayout swatchRow = new LinearLayout(ctx);
        swatchRow.setOrientation(LinearLayout.HORIZONTAL);
        swatchRow.setGravity(Gravity.CENTER_VERTICAL);
        swatchRow.setClipChildren(false);
        swatchRow.setClipToPadding(false);
        for (final String acc : VoiceOverlayLayout.ALL_ACCENTS) {
            boolean selected = acc.equals(working.accentColor);
            VoiceOverlayLayout tmp = new VoiceOverlayLayout();
            tmp.accentColor = acc;
            int col = tmp.resolveAccentColor(pal.dark);
            ColorSwatchView sw = new ColorSwatchView(ctx, col, selected, pal.dark);
            sw.setContentDescription(acc);
            sw.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                working.accentColor = acc;
                working.markCustom();
                onChanged.run();
            });
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(d, 34), dp(d, 34));
            slp.rightMargin = dp(d, 9);
            swatchRow.addView(sw, slp);
        }
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.bottomMargin = dp(d, 2);
        body.addView(swatchRow, srLp);
    }

    private interface StringConsumer {
        void accept(String value);
    }

    private interface IntConsumer {
        void accept(int value);
    }

    private static void addSliderRow(
            Context ctx,
            LinearLayout parent,
            String label,
            int currentValue,
            int minValue,
            int maxValue,
            int step,
            String suffix,
            Palette pal,
            float d,
            IntConsumer onProgress,
            Runnable onStop) {
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);

        TextView lbl = new TextView(ctx);
        lbl.setText(label);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clampedTextDp(ctx, 11f, 1.12f));
        lbl.setIncludeFontPadding(false);
        lbl.setTypeface(Typeface.DEFAULT_BOLD);
        lbl.setTextColor(pal.sub);
        hdr.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView valTv = new TextView(ctx);
        valTv.setText(currentValue + suffix);
        valTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clampedTextDp(ctx, 11f, 1.12f));
        valTv.setIncludeFontPadding(false);
        valTv.setTypeface(Typeface.DEFAULT_BOLD);
        valTv.setTextColor(pal.accent);
        hdr.addView(valTv);

        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(d, 1);
        parent.addView(hdr, hlp);

        SeekBar sb = new SeekBar(ctx);
        int maxProgress = Math.max(1, (maxValue - minValue) / Math.max(1, step));
        int initProgress = Math.max(0, Math.min(maxProgress,
                Math.round((float) (currentValue - minValue) / Math.max(1, step))));
        sb.setMax(maxProgress);
        sb.setProgress(initProgress);
        sb.setPadding(dp(d, 10), dp(d, 2), dp(d, 10), dp(d, 2));
        sb.setSplitTrack(false);
        try {
            int trackH = Math.max(dp(d, 4), Math.round(4f * d));
            GradientDrawable bgTrack = new GradientDrawable();
            bgTrack.setShape(GradientDrawable.RECTANGLE);
            bgTrack.setCornerRadius(trackH / 2f);
            bgTrack.setColor(pal.stroke);
            bgTrack.setSize(-1, trackH);

            GradientDrawable fgTrack = new GradientDrawable();
            fgTrack.setShape(GradientDrawable.RECTANGLE);
            fgTrack.setCornerRadius(trackH / 2f);
            fgTrack.setColor(pal.accent);
            fgTrack.setSize(-1, trackH);

            ClipDrawable progressClip = new ClipDrawable(fgTrack, Gravity.START, ClipDrawable.HORIZONTAL);
            LayerDrawable layers = new LayerDrawable(new Drawable[]{bgTrack, progressClip});
            layers.setId(0, android.R.id.background);
            layers.setId(1, android.R.id.progress);
            layers.setLayerHeight(0, trackH);
            layers.setLayerGravity(0, Gravity.CENTER_VERTICAL);
            layers.setLayerHeight(1, trackH);
            layers.setLayerGravity(1, Gravity.CENTER_VERTICAL);
            sb.setProgressDrawable(layers);

            int thumbSz = dp(d, 15);
            GradientDrawable thumb = new GradientDrawable();
            thumb.setShape(GradientDrawable.OVAL);
            thumb.setSize(thumbSz, thumbSz);
            thumb.setColor(pal.accent);
            thumb.setStroke(dp(d, 2), pal.dark ? 0xFFF8FAFC : 0xFFFFFFFF);
            sb.setThumb(thumb);
            sb.setThumbOffset(dp(d, 7));
        } catch (Throwable ignored) {}
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = minValue + progress * Math.max(1, step);
                if (v > maxValue) v = maxValue;
                valTv.setText(v + suffix);
                if (fromUser && onProgress != null) {
                    onProgress.accept(v);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (onStop != null) onStop.run();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 26));
        slp.bottomMargin = dp(d, 3);
        parent.addView(sb, slp);
    }

    private static void addSegmentedRow(
            Context ctx,
            LinearLayout parent,
            String[] values,
            String[] labels,
            String current,
            Palette pal,
            float d,
            StringConsumer onPick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < values.length; i++) {
            final String v = values[i];
            boolean active = v.equals(current);
            TextView chip = makeChip(ctx, labels[i],
                    active ? pal.accent : pal.card,
                    active ? pal.accent : pal.stroke,
                    active ? pal.accentFg : pal.fg,
                    pal.ripple, d, 11, 5, 0, 9);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setMaxLines(1);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            applyChipAutoSize(chip, 7, 11);
            chip.setOnClickListener(view -> {
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                onPick.accept(v);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(d, 28), 1f);
            if (i < values.length - 1) lp.rightMargin = dp(d, 6);
            row.addView(chip, lp);
        }
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(d, 6);
        parent.addView(row, rlp);
    }

    private static void addSectionTitle(Context ctx, LinearLayout parent, String text, Palette pal, float d) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clampedTextDp(ctx, 11f, 1.12f));
        tv.setIncludeFontPadding(false);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(pal.sub);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(d, 3);
        parent.addView(tv, lp);
    }

    private static TextView makeMiniBtn(Context ctx, String text, Palette pal, float d, boolean enabled) {
        TextView tv = makeChip(ctx, text, pal.bg, pal.stroke,
                enabled ? pal.fg : pal.sub, pal.ripple, d, 11, 8, 4, 8);
        tv.setGravity(Gravity.CENTER);
        tv.setEnabled(enabled);
        tv.setAlpha(enabled ? 1f : 0.4f);
        return tv;
    }

    private static LinearLayout.LayoutParams miniLp(float d) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(d, 30));
        lp.rightMargin = dp(d, 5);
        return lp;
    }

    private static LinearLayout.LayoutParams miniSquareLp(float d) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(d, 32), dp(d, 30));
        lp.rightMargin = dp(d, 5);
        return lp;
    }

    private static void buildGesturesTab(
            Context ctx,
            LinearLayout body,
            VoiceOverlayLayout working,
            Palette pal,
            float d,
            int[] expandedSlot,
            Callbacks callbacks,
            Runnable refresh) {
        // Master toggle row
        LinearLayout masterRow = new LinearLayout(ctx);
        masterRow.setOrientation(LinearLayout.HORIZONTAL);
        masterRow.setGravity(Gravity.CENTER_VERTICAL);
        masterRow.setPadding(dp(d, 10), dp(d, 7), dp(d, 10), dp(d, 7));
        masterRow.setBackground(makePressBg(
                working.gesturesEnabled ? pal.accent : pal.card,
                working.gesturesEnabled ? pal.accent : pal.stroke,
                pal.ripple, dp(d, 10), dp(d, 1)));
        TextView masterTv = new TextView(ctx);
        masterTv.setText(working.gesturesEnabled
                ? I18n.tr("Жесты на панели: Вкл", "Panel gestures: On", "Gestos en panel: Sí")
                : I18n.tr("Жесты на панели: Выкл", "Panel gestures: Off", "Gestos en panel: No"));
        masterTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        masterTv.setTypeface(Typeface.DEFAULT_BOLD);
        masterTv.setTextColor(working.gesturesEnabled ? pal.accentFg : pal.fg);
        VoiceOverlayIcons.setStartIcon(masterTv,
                working.gesturesEnabled ? VoiceOverlayIcons.ICON_CHECK : VoiceOverlayIcons.ICON_CIRCLE,
                13, working.gesturesEnabled ? pal.accentFg : pal.sub, 6);
        masterRow.addView(masterTv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        masterRow.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            working.gesturesEnabled = !working.gesturesEnabled;
            expandedSlot[0] = -1;
            refresh.run();
        });
        LinearLayout.LayoutParams mrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 34));
        mrLp.bottomMargin = dp(d, 6);
        body.addView(masterRow, mrLp);

        if (!working.gesturesEnabled) return;

        // Area mode selector: Center + from Done button | Custom rectangle
        addSectionTitle(ctx, body, I18n.tr("Область жестов", "Gesture area", "Área de gestos"), pal, d);
        String[] areaValues = {
                VoiceOverlayLayout.GEST_AREA_CENTER,
                VoiceOverlayLayout.GEST_AREA_RECT
        };
        String[] areaLabels = {
                I18n.tr("Центр + от Готово", "Center + Done", "Centro + Listo"),
                I18n.tr("Свой прямоугольник", "Custom zone", "Zona propia")
        };
        addSegmentedRow(ctx, body, areaValues, areaLabels, working.gestureAreaMode, pal, d, val -> {
            working.gestureAreaMode = val;
            expandedSlot[0] = -1;
            refresh.run();
        });

        if (VoiceOverlayLayout.GEST_AREA_RECT.equals(working.gestureAreaMode)) {
            LinearLayout rectTools = new LinearLayout(ctx);
            rectTools.setOrientation(LinearLayout.HORIZONTAL);
            rectTools.setGravity(Gravity.CENTER_VERTICAL);

            TextView borderChip = makeChip(ctx,
                    working.gestureRectShowBorder
                            ? I18n.tr("Зона: Видимая", "Zone: Visible", "Zona: Visible")
                            : I18n.tr("Зона: Невидимая", "Zone: Invisible", "Zona: Invisible"),
                    working.gestureRectShowBorder ? pal.accent : pal.card,
                    working.gestureRectShowBorder ? pal.accent : pal.stroke,
                    working.gestureRectShowBorder ? pal.accentFg : pal.fg,
                    pal.ripple, d, 11, 8, 0, 9);
            borderChip.setGravity(Gravity.CENTER);
            borderChip.setSingleLine(true);
            applyChipAutoSize(borderChip, 8, 11);
            borderChip.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                working.gestureRectShowBorder = !working.gestureRectShowBorder;
                refresh.run();
            });
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(0, dp(d, 31), 0.9f);
            bLp.rightMargin = dp(d, 6);
            rectTools.addView(borderChip, bLp);

            TextView editRectBtn = makeChip(ctx,
                    I18n.tr("Настроить зону в Просмотре", "Place zone in Preview", "Ajustar zona"),
                    pal.card, pal.accent, pal.accent, pal.ripple, d, 11, 8, 0, 9);
            editRectBtn.setGravity(Gravity.CENTER);
            editRectBtn.setSingleLine(true);
            applyChipAutoSize(editRectBtn, 8, 11);
            editRectBtn.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (callbacks != null) callbacks.onPreviewRequested(working, null);
            });
            rectTools.addView(editRectBtn, new LinearLayout.LayoutParams(0, dp(d, 31), 1.3f));

            LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rtLp.bottomMargin = dp(d, 5);
            body.addView(rectTools, rtLp);
        }

        TextView hint = new TextView(ctx);
        hint.setText(VoiceOverlayLayout.GEST_AREA_RECT.equals(working.gestureAreaMode)
                ? I18n.tr(
                        "В «Просмотре» перетащите зону и потяните угол для размера. Во время диктовки она может быть невидимой. Если «Тап» выключен, кнопки под зоной нажимаются свободно, а свайпы работают поверх них.",
                        "In Preview, drag the zone and pull the bottom-right corner to resize. It can stay invisible during dictation; when Tap is Off, taps pass through to buttons underneath while swipes trigger gestures.",
                        "En Vista previa, arrastra la zona y ajusta su esquina. Puede ser invisible al dictar; con Toque desactivado, los botones debajo funcionan y los deslizamientos activan gestos.")
                : I18n.tr(
                        "Проведите по центру панели (по волне) или влево прямо от кнопки «Готово». Верните палец назад — отмена. Можно проверить в «Просмотре».",
                        "Swipe across the center waveform or left directly from the Done button. Drag back to cancel. Try it live in Preview.",
                        "Desliza por el centro o a la izquierda desde Listo. Arrastra de vuelta para cancelar."));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        hint.setTextColor(pal.sub);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = dp(d, 7);
        body.addView(hint, hLp);

        final String[] slotTitles = {
                I18n.tr("←  Свайп влево", "←  Swipe left", "←  Deslizar izq."),
                I18n.tr("→  Свайп вправо", "→  Swipe right", "→  Deslizar der."),
                I18n.tr("↑  Свайп вверх", "↑  Swipe up", "↑  Deslizar arriba"),
                I18n.tr("↓  Свайп вниз", "↓  Swipe down", "↓  Deslizar abajo"),
                VoiceOverlayLayout.GEST_AREA_RECT.equals(working.gestureAreaMode)
                        ? I18n.tr("●  Тап в зоне", "●  Tap in zone", "●  Toque en zona")
                        : I18n.tr("●  Тап по центру", "●  Tap center", "●  Toque centro"),
                I18n.tr("◉  Долгий тап", "◉  Long press", "◉  Pulsación larga")
        };
        final String[] slotValues = {
                working.gestureSwipeLeft,
                working.gestureSwipeRight,
                working.gestureSwipeUp,
                working.gestureSwipeDown,
                working.gestureTap,
                working.gestureLongPress
        };

        for (int s = 0; s < slotTitles.length; s++) {
            final int slotIndex = s;
            final String curAction = slotValues[s];
            final boolean isOpen = expandedSlot[0] == s;
            final boolean active = VoiceOverlayLayout.isActiveGestureAction(curAction);

            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(d, 10), dp(d, 6), dp(d, 10), dp(d, 6));
            row.setBackground(makePressBg(
                    pal.card, isOpen ? pal.accent : pal.stroke, pal.ripple, dp(d, 10), dp(d, 1)));

            TextView titleTv = new TextView(ctx);
            titleTv.setText(slotTitles[s]);
            titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            titleTv.setTypeface(Typeface.DEFAULT_BOLD);
            titleTv.setTextColor(pal.fg);
            titleTv.setSingleLine(true);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView valBadge = new TextView(ctx);
            valBadge.setText(VoiceOverlayLayout.getGestureActionLabel(curAction));
            valBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            valBadge.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            valBadge.setTextColor(active ? pal.accent : pal.sub);
            valBadge.setSingleLine(true);
            valBadge.setEllipsize(TextUtils.TruncateAt.END);
            valBadge.setPadding(dp(d, 6), 0, 0, 0);
            VoiceOverlayIcons.setEndIcon(valBadge,
                    isOpen ? VoiceOverlayIcons.ICON_CHEVRON_UP : VoiceOverlayIcons.ICON_CHEVRON_DOWN,
                    11, active ? pal.accent : pal.sub, 3);
            row.addView(valBadge, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                expandedSlot[0] = (expandedSlot[0] == slotIndex) ? -1 : slotIndex;
                refresh.run();
            });

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 34));
            rLp.bottomMargin = dp(d, isOpen ? 4 : 5);
            body.addView(row, rLp);

            if (isOpen) {
                LinearLayout pickerBox = new LinearLayout(ctx);
                pickerBox.setOrientation(LinearLayout.VERTICAL);
                pickerBox.setPadding(dp(d, 6), dp(d, 6), dp(d, 6), dp(d, 2));
                pickerBox.setBackground(pill(pal.bg, pal.stroke, dp(d, 10), dp(d, 1)));

                List<String> actions = VoiceOverlayLayout.ALL_GESTURE_ACTIONS;
                for (int i = 0; i < actions.size(); i += 2) {
                    LinearLayout gridRow = new LinearLayout(ctx);
                    gridRow.setOrientation(LinearLayout.HORIZONTAL);
                    for (int c = 0; c < 2; c++) {
                        int idx = i + c;
                        if (idx < actions.size()) {
                            final String actId = actions.get(idx);
                            boolean sel = actId.equals(curAction);
                            TextView opt = makeChip(ctx,
                                    VoiceOverlayLayout.getGestureActionLabel(actId),
                                    sel ? pal.accent : pal.card,
                                    sel ? pal.accent : pal.stroke,
                                    sel ? pal.accentFg : pal.fg,
                                    pal.ripple, d, 11, 8, 0, 8);
                            opt.setGravity(Gravity.CENTER);
                            opt.setSingleLine(true);
                            opt.setMaxLines(1);
                            opt.setEllipsize(TextUtils.TruncateAt.END);
                            applyChipAutoSize(opt, 7, 10);
                            opt.setOnClickListener(v -> {
                                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                setGestureSlot(working, slotIndex, actId);
                                expandedSlot[0] = -1;
                                refresh.run();
                            });
                            LinearLayout.LayoutParams oLp = new LinearLayout.LayoutParams(0, dp(d, 30), 1f);
                            if (c == 0) oLp.rightMargin = dp(d, 5);
                            gridRow.addView(opt, oLp);
                        } else {
                            gridRow.addView(new View(ctx), new LinearLayout.LayoutParams(0, 1, 1f));
                        }
                    }
                    LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    gLp.bottomMargin = dp(d, 4);
                    pickerBox.addView(gridRow, gLp);
                }

                LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                pLp.bottomMargin = dp(d, 6);
                body.addView(pickerBox, pLp);
            }
        }

        TextView resetGestBtn = makeChip(ctx,
                I18n.tr("Сбросить жесты по умолчанию", "Reset gestures to defaults", "Restablecer gestos"),
                pal.card, pal.stroke, pal.sub, pal.ripple, d, 11, 10, 0, 9);
        resetGestBtn.setGravity(Gravity.CENTER);
        resetGestBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            working.resetGesturesToDefault();
            expandedSlot[0] = -1;
            refresh.run();
        });
        LinearLayout.LayoutParams rgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(d, 32));
        rgLp.topMargin = dp(d, 3);
        body.addView(resetGestBtn, rgLp);
    }

    private static void setGestureSlot(VoiceOverlayLayout layout, int slotIndex, String actId) {
        String safe = VoiceOverlayLayout.sanitizeGestureAction(actId, VoiceOverlayLayout.GEST_NONE);
        switch (slotIndex) {
            case 0: layout.gestureSwipeLeft = safe; break;
            case 1: layout.gestureSwipeRight = safe; break;
            case 2: layout.gestureSwipeUp = safe; break;
            case 3: layout.gestureSwipeDown = safe; break;
            case 4: layout.gestureTap = safe; break;
            case 5: layout.gestureLongPress = safe; break;
            default: break;
        }
    }

    private static void copyInto(VoiceOverlayLayout dst, VoiceOverlayLayout src) {
        dst.presetId = src.presetId;
        dst.heightMode = src.heightMode;
        dst.heightPercent = src.heightPercent;
        dst.surfaceStyle = src.surfaceStyle;
        dst.accentColor = src.accentColor;
        dst.pauseAlign = src.pauseAlign;
        dst.pauseSize = src.pauseSize;
        dst.panelSide = src.panelSide;
        dst.widthPercent = src.widthPercent;
        dst.bottomMarginDp = src.bottomMarginDp;
        dst.indicatorStyle = src.indicatorStyle;
        dst.buttonLabelStyle = src.buttonLabelStyle;
        dst.matchKeyboardHeight = src.matchKeyboardHeight;
        dst.showTopBar = src.showTopBar;
        dst.showModePill = src.showModePill;
        dst.showTimer = src.showTimer;
        dst.showStatus = src.showStatus;
        dst.showWaveform = src.showWaveform;
        dst.showToolsRow = src.showToolsRow;
        dst.showBottomRow = src.showBottomRow;
        dst.toolsRow.clear();
        dst.toolsRow.addAll(src.toolsRow);
        dst.bottomRow.clear();
        dst.bottomRow.addAll(src.bottomRow);
        dst.gesturesEnabled = src.gesturesEnabled;
        dst.gestureAreaMode = src.gestureAreaMode;
        dst.gestureRectShowBorder = src.gestureRectShowBorder;
        dst.gestureRectLeft = src.gestureRectLeft;
        dst.gestureRectTop = src.gestureRectTop;
        dst.gestureRectRight = src.gestureRectRight;
        dst.gestureRectBottom = src.gestureRectBottom;
        dst.gestureSwipeLeft = src.gestureSwipeLeft;
        dst.gestureSwipeRight = src.gestureSwipeRight;
        dst.gestureSwipeUp = src.gestureSwipeUp;
        dst.gestureSwipeDown = src.gestureSwipeDown;
        dst.gestureTap = src.gestureTap;
        dst.gestureLongPress = src.gestureLongPress;
    }

    static final class Palette {
        final boolean dark;
        final boolean glass;
        final boolean hasBlur;
        final int bg;
        final int bgTop;
        final int bgBottom;
        final int card;
        final int stroke;
        final int rimTop;
        final int fg;
        final int sub;
        final int accent;
        final int accentFg;
        final int done;
        final int doneFg;
        final int ripple;
        final int scrim;

        private Palette(boolean dark, VoiceOverlayLayout layout) {
            this.dark = dark;
            this.glass = VoiceOverlayLayout.STYLE_GLASS.equals(layout.surfaceStyle);
            this.hasBlur = Build.VERSION.SDK_INT >= 31;
            if (glass) {
                if (hasBlur) {
                    // Option A: Frosted Blur over RenderEffect-blurred keyboard view (Android 12+)
                    this.bgTop = dark ? 0x9E161E2E : 0xB8F4F8FF;
                    this.bgBottom = dark ? 0xBF101622 : 0xD4ECF2FC;
                    this.bg = dark ? 0xB8141B29 : 0xCCEAF1FB;
                    this.card = dark ? 0xC8242C3E : 0xE6FFFFFF;
                    this.stroke = dark ? 0x42FFFFFF : 0x240F172A;
                    this.rimTop = dark ? 0x62FFFFFF : 0xFFFFFFFF;
                } else {
                    // Clean matte frosted fallback on Android <12 without RenderEffect
                    this.bgTop = dark ? 0xF0182030 : 0xF4F2F6FE;
                    this.bgBottom = dark ? 0xF8111622 : 0xFAEAEEF8;
                    this.bg = dark ? 0xF4141A28 : 0xF7EEF3FC;
                    this.card = dark ? 0xEE242C3E : 0xFAFFFFFF;
                    this.stroke = dark ? 0x40FFFFFF : 0x260F172A;
                    this.rimTop = dark ? 0x52FFFFFF : 0xFFFFFFFF;
                }
            } else {
                // Fully opaque surface (0xFF) so underlying keyboard keys never ghost through
                this.bg = dark ? 0xFF16181F : 0xFFF4F6FA;
                this.bgTop = this.bg;
                this.bgBottom = this.bg;
                this.card = dark ? 0xFF232631 : 0xFFFFFFFF;
                this.stroke = dark ? 0xFF313545 : 0xFFD6DCE6;
                this.rimTop = this.stroke;
            }
            this.fg = dark ? 0xFFF8FAFC : 0xFF111827;
            this.sub = dark ? 0xFF9CA3AF : 0xFF4B5563;
            this.accent = layout.resolveAccentColor(dark);
            this.accentFg = layout.resolveAccentForeground(dark);
            this.done = layout.resolveDoneColor(dark);
            this.doneFg = layout.resolveDoneForeground(dark);
            this.ripple = dark ? 0x33FFFFFF : 0x22000000;
            this.scrim = dark ? 0x66000000 : 0x33000000;
        }

        static Palette of(boolean dark, VoiceOverlayLayout layout) {
            return new Palette(dark, layout);
        }
    }

    static void applySurface(
            FrameLayout wrapper,
            LinearLayout card,
            Palette pal,
            VoiceOverlayLayout layout,
            float d,
            int bottomInset,
            boolean isEditor) {
        applySurface(wrapper, card, pal, layout, d, bottomInset, isEditor, false,
                isEditor ? 0 : layout.bottomMarginDp);
    }

    static void applySurface(
            FrameLayout wrapper,
            LinearLayout card,
            Palette pal,
            VoiceOverlayLayout layout,
            float d,
            int bottomInset,
            boolean isEditor,
            boolean isFloating,
            int effectiveBottomMarginDp) {
        boolean capsule = VoiceOverlayLayout.STYLE_CAPSULE.equals(layout.surfaceStyle);
        boolean glass = VoiceOverlayLayout.STYLE_GLASS.equals(layout.surfaceStyle);
        boolean oneHand = !isEditor && layout.isOneHandActive();
        int extraBottom = isEditor ? 0 : dp(d, Math.max(0, effectiveBottomMarginDp));
        boolean liftedCard = isFloating || (!isEditor && extraBottom > 0);
        int effectiveInset = isFloating ? 0 : bottomInset;

        boolean sheetBackdropToBottom = !isEditor && !isFloating && extraBottom == 0
                && (oneHand || layout.widthPercent < 99);
        if (sheetBackdropToBottom) {
            GradientDrawable sheetBg = new GradientDrawable();
            sheetBg.setColor(pal.dark ? 0xD9090B10 : 0xE6DDE4F0);
            float sr = dp(d, capsule ? 22 : 16);
            sheetBg.setCornerRadii(new float[]{sr, sr, sr, sr, 0, 0, 0, 0});
            wrapper.setBackground(sheetBg);
        } else {
            // Never draw a dimmed scrim band above or beside full-width, lifted, or floating cards
            wrapper.setBackgroundColor(Color.TRANSPARENT);
        }

        GradientDrawable bg;
        if (glass) {
            bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{pal.bgTop, pal.bgBottom});
        } else {
            bg = new GradientDrawable();
            bg.setColor(pal.bg);
        }
        float r = dp(d, capsule ? 22 : 16);
        if (capsule || liftedCard || oneHand) {
            bg.setCornerRadius(r);
        } else {
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        }
        bg.setStroke(dp(d, 1), glass ? pal.rimTop : pal.stroke);
        card.setBackground(bg);

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) card.getLayoutParams();
        if (lp == null) {
            lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        if (capsule) {
            int hm = dp(d, oneHand ? 6 : 8);
            lp.leftMargin = hm;
            lp.rightMargin = hm;
            lp.topMargin = dp(d, isEditor ? 2 : 3);
            lp.bottomMargin = dp(d, isEditor ? 5 : 6) + effectiveInset + extraBottom;
            card.setPadding(dp(d, oneHand ? 10 : 12), dp(d, isEditor ? 5 : 7), dp(d, oneHand ? 10 : 12), dp(d, isEditor ? 5 : 7));
        } else if (liftedCard) {
            int hm = isFloating ? 0 : dp(d, 4);
            lp.leftMargin = hm;
            lp.rightMargin = hm;
            lp.topMargin = 0;
            lp.bottomMargin = effectiveInset + extraBottom;
            card.setPadding(dp(d, oneHand ? 10 : 14), dp(d, isEditor ? 5 : 8), dp(d, oneHand ? 10 : 14), dp(d, isEditor ? 5 : 8));
        } else {
            int sideInset = oneHand ? dp(d, 6) : 0;
            boolean leftAnchored = VoiceOverlayLayout.SIDE_LEFT.equals(layout.panelSide);
            lp.leftMargin = (oneHand && leftAnchored) ? sideInset : 0;
            lp.rightMargin = (oneHand && !leftAnchored) ? sideInset : 0;
            lp.topMargin = oneHand ? dp(d, 4) : 0;
            lp.bottomMargin = oneHand ? (dp(d, 6) + effectiveInset) : 0;
            card.setPadding(dp(d, oneHand ? 10 : 14), dp(d, isEditor ? 5 : 8),
                    dp(d, oneHand ? 10 : 14), dp(d, isEditor ? 5 : 8) + (oneHand ? 0 : effectiveInset));
        }
        card.setLayoutParams(lp);
    }

    static float clampedTextDp(Context ctx, float baseSp, float maxScale) {
        float fs = 1f;
        try {
            if (ctx != null && ctx.getResources() != null && ctx.getResources().getConfiguration() != null) {
                fs = ctx.getResources().getConfiguration().fontScale;
            }
        } catch (Throwable ignored) {}
        float clamped = Math.max(0.88f, Math.min(maxScale, fs > 0f ? fs : 1f));
        return baseSp * clamped;
    }

    static void applyChipAutoSize(TextView tv, int minDp, int maxDp) {
        if (tv == null) return;
        tv.setIncludeFontPadding(false);
        // setSingleLine(true) sets horizontallyScrolling=true which silently disables autoSizeText
        tv.setSingleLine(false);
        tv.setMaxLines(1);
        tv.setHorizontallyScrolling(false);
        int maxInt = Math.max(7, maxDp);
        int minInt = Math.min(maxInt, Math.max(6, minDp));
        if (Build.VERSION.SDK_INT >= 26 && maxInt > minInt) {
            tv.setAutoSizeTextTypeUniformWithConfiguration(
                    minInt, maxInt, 1, TypedValue.COMPLEX_UNIT_DIP);
        } else {
            tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, maxInt);
        }
    }

    static TextView makeChip(
            Context ctx,
            String text,
            int fill,
            int stroke,
            int fg,
            int ripple,
            float d,
            int textSp,
            int padH,
            int padV,
            int radiusDp) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, clampedTextDp(ctx, textSp, 1.12f));
        tv.setIncludeFontPadding(false);
        tv.setTextColor(fg);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(d, padH), dp(d, padV), dp(d, padH), dp(d, padV));
        tv.setBackground(makePressBg(fill, stroke, ripple, dp(d, radiusDp), dp(d, 1)));
        return tv;
    }

    static Drawable makePressBg(int fill, int stroke, int rippleCol, int radiusPx, int strokeW) {
        GradientDrawable content = pill(fill, stroke, radiusPx, strokeW);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(radiusPx);
        return new RippleDrawable(ColorStateList.valueOf(rippleCol), content, mask);
    }

    static Drawable makeOvalPressBg(int fill, int rippleCol) {
        GradientDrawable content = new GradientDrawable();
        content.setShape(GradientDrawable.OVAL);
        content.setColor(fill);
        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(rippleCol), content, mask);
    }

    static GradientDrawable pill(int fill, int stroke, int radius, int strokeW) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radius);
        if (strokeW > 0 && stroke != Color.TRANSPARENT) g.setStroke(strokeW, stroke);
        return g;
    }

    private static int dp(float density, int v) {
        return Math.round(v * density);
    }

    /** Circular accent color swatch with crisp selection ring. */
    static final class ColorSwatchView extends View {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint checkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean selected;
        private final float d;

        ColorSwatchView(Context ctx, int color, boolean selected, boolean dark) {
            super(ctx);
            this.selected = selected;
            this.d = ctx.getResources().getDisplayMetrics().density;
            fillPaint.setColor(color);
            fillPaint.setStyle(Paint.Style.FILL);
            ringPaint.setColor(dark ? Color.WHITE : 0xFF111827);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(2.0f * d);
            checkPaint.setColor((color == 0xFFE2E8F0 || color == 0xFFF59E0B) ? 0xFF111827 : Color.WHITE);
            checkPaint.setStyle(Paint.Style.STROKE);
            checkPaint.setStrokeWidth(2.1f * d);
            checkPaint.setStrokeCap(Paint.Cap.ROUND);
            checkPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.max(2f * d, Math.min(cx, cy) - 4.5f * d);
            canvas.drawCircle(cx, cy, r, fillPaint);
            if (selected) {
                canvas.drawCircle(cx, cy, r + 2.3f * d, ringPaint);
                canvas.drawLine(cx - 3.8f * d, cy + 0.2f * d, cx - 1.0f * d, cy + 3.0f * d, checkPaint);
                canvas.drawLine(cx - 1.0f * d, cy + 3.0f * d, cx + 4.2f * d, cy - 2.8f * d, checkPaint);
            }
        }
    }
}
