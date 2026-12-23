package app.morphe.extension.swiftkey.mods.layout;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import app.morphe.extension.swiftkey.CustomLayoutsRuntime;
import app.morphe.extension.swiftkey.I18n;

import java.util.List;
import java.util.Locale;

/**
 * Built-in visual keyboard layout editor ("Layout Studio") hosted inside the existing
 * {@code com.touchtype.installer.none.NoInstaller} activity alongside {@code ModsSettingsScreen}.
 * <p>
 * Edits SwiftKey's zlib-compressed binary layout files losslessly via {@link SwiftKeyLayoutCodec}
 * and saves overrides directly via {@link CustomLayoutsRuntime#saveOverride}.
 */
@SuppressWarnings({"unused", "deprecation"})
public final class LayoutStudioScreen {
    private static final String HOST_ACTIVITY = "com.touchtype.installer.none.NoInstaller";
    public static final String EXTRA_LAYOUT_STUDIO = "app.morphe.swiftkey.LAYOUT_STUDIO";
    public static final String EXTRA_ENTRY_NAME = "app.morphe.swiftkey.LAYOUT_ENTRY_NAME";

    private final Activity activity;
    private String currentEntryName;
    private SwiftKeyLayoutCodec.Layout currentLayout;
    private int selectedRowIndex = 1;
    private boolean dirty = false;
    private boolean darkMode = false;

    private Toolbar toolbar;
    private TextView slotTitleView;
    private TextView slotSubtitleView;
    private LinearLayout rowTabsContainer;
    private LinearLayout previewContainer;
    private TextView rowInfoView;
    private Button saveButton;
    private Button resetButton;

    private LayoutStudioScreen(Activity activity, String entryName) {
        this.activity = activity;
        this.currentEntryName = entryName;
    }

    public static Intent intent(Context context, String entryName) {
        Intent i = new Intent().setClassName(context, HOST_ACTIVITY)
                .putExtra(EXTRA_LAYOUT_STUDIO, true);
        if (entryName != null && !entryName.isEmpty()) {
            i.putExtra(EXTRA_ENTRY_NAME, entryName);
        }
        return i;
    }

    public static boolean isLayoutStudioIntent(Activity activity) {
        Intent intent = activity.getIntent();
        return intent != null && intent.getBooleanExtra(EXTRA_LAYOUT_STUDIO, false);
    }

    public static void beforeCreate(Activity activity) {
        activity.setTheme(Build.VERSION.SDK_INT >= 29
                ? android.R.style.Theme_DeviceDefault_DayNight
                : android.R.style.Theme_DeviceDefault_Light);
        activity.requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    public static boolean onCreate(Activity activity) {
        if (!isLayoutStudioIntent(activity)) return false;
        String entryName = activity.getIntent().getStringExtra(EXTRA_ENTRY_NAME);
        if (entryName == null || entryName.isEmpty()) {
            List<CustomLayoutsRuntime.LayoutSlot> slots = CustomLayoutsRuntime.getLayoutSlots();
            entryName = slots.isEmpty() ? "keyboard_layout_custom_ru_kirhe_arr" : slots.get(0).entryName;
        }
        LayoutStudioScreen screen = new LayoutStudioScreen(activity, entryName);
        screen.build();
        return true;
    }

    private void build() {
        int night = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        darkMode = (night == Configuration.UI_MODE_NIGHT_YES);

        toolbar = new Toolbar(activity);
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new ScrollView(activity);
        scroll.setClipToPadding(false);

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(8), dp(12), dp(16));

        // 1. Slot selector card
        LinearLayout slotCard = new LinearLayout(activity);
        slotCard.setOrientation(LinearLayout.HORIZONTAL);
        slotCard.setGravity(Gravity.CENTER_VERTICAL);
        slotCard.setPadding(dp(14), dp(10), dp(10), dp(10));
        slotCard.setBackground(roundedRect(cardColor(), strokeColor(), dp(12), dp(1)));

        LinearLayout slotTextCol = new LinearLayout(activity);
        slotTextCol.setOrientation(LinearLayout.VERTICAL);
        slotTitleView = makeText("", 16, primaryTextColor(), true);
        slotSubtitleView = makeText("", 12, secondaryTextColor(), false);
        slotTextCol.addView(slotTitleView);
        slotTextCol.addView(slotSubtitleView);
        slotCard.addView(slotTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button pickSlotBtn = new Button(activity);
        pickSlotBtn.setText(I18n.tr("Выбрать", "Choose", "Elegir"));
        pickSlotBtn.setAllCaps(false);
        pickSlotBtn.setOnClickListener(v -> showSlotPicker());
        slotCard.addView(pickSlotBtn);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.bottomMargin = dp(10);
        content.addView(slotCard, cardLp);

        // 2. Hint text
        TextView hintView = makeText(
                I18n.tr("Нажмите на любую клавишу на схеме, чтобы изменить символ, допсимволы, подсказку, ширину или порядок.",
                        "Tap any key in the preview to edit its label, long-press popups, corner hint, width, or order.",
                        "Toca cualquier tecla en la vista previa para editar su símbolo, extras, marca, ancho u orden."),
                12, secondaryTextColor(), false);
        hintView.setPadding(dp(2), 0, dp(2), dp(8));
        content.addView(hintView);

        // 3. Interactive keyboard preview frame
        previewContainer = new LinearLayout(activity);
        previewContainer.setOrientation(LinearLayout.VERTICAL);
        previewContainer.setPadding(dp(4), dp(8), dp(4), dp(8));
        previewContainer.setBackground(roundedRect(keyboardBgColor(), strokeColor(), dp(12), dp(1)));
        LinearLayout.LayoutParams previewLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        previewLp.bottomMargin = dp(10);
        content.addView(previewContainer, previewLp);

        // 4. Row selector strip
        TextView rowsLabel = makeText(
                I18n.tr("Ряды раскладки", "Layout rows", "Filas de la distribución"),
                13, accentColor(), true);
        rowsLabel.setPadding(dp(2), dp(2), dp(2), dp(6));
        content.addView(rowsLabel);

        HorizontalScrollView rowScroll = new HorizontalScrollView(activity);
        rowScroll.setHorizontalScrollBarEnabled(false);
        rowTabsContainer = new LinearLayout(activity);
        rowTabsContainer.setOrientation(LinearLayout.HORIZONTAL);
        rowTabsContainer.setPadding(0, 0, 0, dp(4));
        rowScroll.addView(rowTabsContainer);
        content.addView(rowScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 5. Selected row info + quick actions
        rowInfoView = makeText("", 13, secondaryTextColor(), false);
        rowInfoView.setPadding(dp(2), dp(8), dp(2), dp(6));
        content.addView(rowInfoView);

        LinearLayout rowActions = new LinearLayout(activity);
        rowActions.setOrientation(LinearLayout.HORIZONTAL);

        Button addKeyBtn = new Button(activity);
        addKeyBtn.setText(I18n.tr("+ Клавиша", "+ Key", "+ Tecla"));
        addKeyBtn.setAllCaps(false);
        addKeyBtn.setSingleLine(true);
        addKeyBtn.setOnClickListener(v -> addKeyToSelectedRow());
        rowActions.addView(addKeyBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));

        Button rowHeightBtn = new Button(activity);
        rowHeightBtn.setText(I18n.tr("Высота ряда", "Row height", "Altura fila"));
        rowHeightBtn.setAllCaps(false);
        rowHeightBtn.setSingleLine(true);
        rowHeightBtn.setOnClickListener(v -> showRowHeightDialog());
        rowActions.addView(rowHeightBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));

        Button normalizeBtn = new Button(activity);
        normalizeBtn.setText(I18n.tr("Выровнять", "Normalize", "Normalizar"));
        normalizeBtn.setAllCaps(false);
        normalizeBtn.setSingleLine(true);
        normalizeBtn.setOnClickListener(v -> normalizeSelectedRow());
        rowActions.addView(normalizeBtn, new LinearLayout.LayoutParams(0, dp(44), 1f));

        content.addView(rowActions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // 6. Sticky bottom Save / Reset bar
        LinearLayout bottomBar = new LinearLayout(activity);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setPadding(dp(12), dp(8), dp(12), dp(10));
        bottomBar.setBackgroundColor(cardColor());

        resetButton = new Button(activity);
        resetButton.setText(I18n.tr("Сбросить", "Reset", "Restablecer"));
        resetButton.setAllCaps(false);
        resetButton.setOnClickListener(v -> confirmReset());
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        resetLp.rightMargin = dp(8);
        bottomBar.addView(resetButton, resetLp);

        saveButton = new Button(activity);
        saveButton.setText(I18n.tr("Применить сейчас", "Apply now", "Aplicar ahora"));
        saveButton.setAllCaps(false);
        saveButton.setTextColor(Color.WHITE);
        saveButton.setBackground(roundedRect(accentColor(), accentColor(), dp(8), 0));
        saveButton.setOnClickListener(v -> saveLayout());
        bottomBar.addView(saveButton, new LinearLayout.LayoutParams(0, dp(42), 1.6f));

        root.addView(bottomBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int left = insets.getSystemWindowInsetLeft(), top = insets.getSystemWindowInsetTop();
            int right = insets.getSystemWindowInsetRight(), bottom = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                DisplayCutout cutout = insets.getDisplayCutout();
                left = Math.max(left, cutout.getSafeInsetLeft());
                top = Math.max(top, cutout.getSafeInsetTop());
                right = Math.max(right, cutout.getSafeInsetRight());
                bottom = Math.max(bottom, cutout.getSafeInsetBottom());
            }
            view.setPadding(left, top, right, 0);
            bottomBar.setPadding(dp(12), dp(8), dp(12), dp(10) + bottom);
            return insets;
        });

        activity.setContentView(root);
        activity.setActionBar(toolbar);
        ActionBar bar = activity.getActionBar();
        if (bar != null) {
            bar.setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> handleClose());
        root.requestApplyInsets();

        loadLayout(currentEntryName);
    }

    private void loadLayout(String entryName) {
        currentEntryName = entryName;
        dirty = false;
        updateTitle();

        byte[] bytes = CustomLayoutsRuntime.readLayoutBytes(activity, entryName);
        if (bytes == null || bytes.length == 0) {
            Toast.makeText(activity,
                    I18n.tr("Не удалось прочитать раскладку: ", "Failed to read layout: ", "No se pudo leer la distribución: ") + entryName,
                    Toast.LENGTH_LONG).show();
            currentLayout = null;
            renderAll();
            return;
        }
        try {
            currentLayout = SwiftKeyLayoutCodec.parseZlib(bytes);
            if (selectedRowIndex >= currentLayout.rows.size()) {
                selectedRowIndex = Math.max(0, currentLayout.rows.size() - 1);
            }
        } catch (Throwable t) {
            currentLayout = null;
            Toast.makeText(activity,
                    I18n.tr("Ошибка разбора раскладки: ", "Failed to parse layout: ", "Error al analizar la distribución: ") + t.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
        renderAll();
    }

    private void renderAll() {
        String title = CustomLayoutsRuntime.displayNameForEntry(currentEntryName);
        boolean overridden = CustomLayoutsRuntime.hasOverride(activity, currentEntryName);
        String modifiedBadge = overridden ? I18n.tr(" · изменена", " · modified", " · modificada") : "";
        slotTitleView.setText(title + modifiedBadge);
        slotSubtitleView.setText(currentEntryName + ".json");
        resetButton.setEnabled(overridden || dirty);
        resetButton.setAlpha((overridden || dirty) ? 1f : 0.45f);
        saveButton.setEnabled(currentLayout != null);
        saveButton.setAlpha(currentLayout != null ? 1f : 0.45f);

        renderRowTabs();
        renderKeyboardPreview();
        renderRowInfo();
    }

    private void renderRowTabs() {
        rowTabsContainer.removeAllViews();
        if (currentLayout == null) return;
        boolean ru = isRussian();
        for (int i = 0; i < currentLayout.rows.size(); i++) {
            final int rowIdx = i;
            SwiftKeyLayoutCodec.Row row = currentLayout.rows.get(i);
            TextView chip = new TextView(activity);
            chip.setText(SwiftKeyLayoutCodec.rowSummary(row, i, ru));
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            boolean active = (i == selectedRowIndex);
            chip.setTextColor(active ? Color.WHITE : primaryTextColor());
            chip.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackground(roundedRect(active ? accentColor() : cardColor(), active ? accentColor() : strokeColor(), dp(16), dp(1)));
            chip.setOnClickListener(v -> {
                selectedRowIndex = rowIdx;
                renderAll();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            rowTabsContainer.addView(chip, lp);
        }
    }

    private void renderKeyboardPreview() {
        previewContainer.removeAllViews();
        if (currentLayout == null || currentLayout.rows.isEmpty()) {
            TextView empty = makeText(
                    I18n.tr("Раскладка не загружена", "No layout loaded", "Sin distribución cargada"),
                    14, secondaryTextColor(), false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(16), dp(24), dp(16), dp(24));
            previewContainer.addView(empty);
            return;
        }

        // Show primary block (rows 0..3) plus either row 4 (if selected is <=4) or the selected row.
        int maxMain = Math.min(4, currentLayout.rows.size());
        for (int r = 0; r < maxMain; r++) {
            previewContainer.addView(buildPreviewRow(r, currentLayout.rows.get(r)));
        }
        if (selectedRowIndex >= maxMain && selectedRowIndex < currentLayout.rows.size()) {
            previewContainer.addView(buildPreviewRow(selectedRowIndex, currentLayout.rows.get(selectedRowIndex)));
        } else if (currentLayout.rows.size() > maxMain) {
            previewContainer.addView(buildPreviewRow(maxMain, currentLayout.rows.get(maxMain)));
        }
    }

    private View buildPreviewRow(final int rowIdx, SwiftKeyLayoutCodec.Row row) {
        LinearLayout rowView = new LinearLayout(activity);
        rowView.setOrientation(LinearLayout.HORIZONTAL);
        rowView.setGravity(Gravity.CENTER_VERTICAL);
        boolean isSelectedRow = (rowIdx == selectedRowIndex);

        int heightPx = Math.max(dp(34), Math.min(dp(72), Math.round(dp(46) * (float) Math.max(0.5, row.height))));
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
        rowLp.topMargin = dp(2);
        rowLp.bottomMargin = dp(2);
        rowView.setLayoutParams(rowLp);

        if (isSelectedRow) {
            rowView.setBackground(roundedRect(selectedRowBgColor(), accentColor(), dp(8), dp(1)));
            rowView.setPadding(dp(2), dp(2), dp(2), dp(2));
        } else {
            rowView.setPadding(dp(2), 0, dp(2), 0);
        }

        for (int k = 0; k < row.keys.size(); k++) {
            final int keyIdx = k;
            final SwiftKeyLayoutCodec.Key key = row.keys.get(k);
            float weight = (float) Math.max(2.0, key.width);

            FrameLayout tile = new FrameLayout(activity);
            tile.setBackground(roundedRect(
                    isSelectedRow ? keyBgSelectedColor() : keyBgColor(),
                    isSelectedRow ? accentSoftStrokeColor() : strokeColor(),
                    dp(6), dp(1)));

            // Corner hint preview (top-right)
            String hint = SwiftKeyLayoutCodec.hintPreviewText(key);
            if (!hint.isEmpty()) {
                TextView hintTv = new TextView(activity);
                hintTv.setText(hint);
                hintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7);
                hintTv.setTextColor(secondaryTextColor());
                hintTv.setSingleLine(true);
                hintTv.setEllipsize(TextUtils.TruncateAt.END);
                FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.END);
                hlp.topMargin = dp(2);
                hlp.rightMargin = dp(3);
                tile.addView(hintTv, hlp);
            }

            // Main label (center)
            TextView mainTv = new TextView(activity);
            String display = SwiftKeyLayoutCodec.keyDisplayText(key);
            mainTv.setText(display);
            mainTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, display.length() > 2 ? 10 : 14);
            mainTv.setTextColor(primaryTextColor());
            mainTv.setSingleLine(true);
            mainTv.setGravity(Gravity.CENTER);
            mainTv.setTypeface(null, Typeface.NORMAL);
            FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER);
            tile.addView(mainTv, mlp);

            // Subtle dot indicator if long-press popups exist
            if (key.longPress != null && !key.longPress.isEmpty()) {
                View dot = new View(activity);
                dot.setBackground(roundedRect(accentColor(), accentColor(), dp(2), 0));
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(4), dp(4),
                        Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                dlp.bottomMargin = dp(3);
                tile.addView(dot, dlp);
            }

            tile.setOnClickListener(v -> {
                selectedRowIndex = rowIdx;
                showKeyEditor(rowIdx, keyIdx);
            });

            LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
            tileLp.leftMargin = dp(1);
            tileLp.rightMargin = dp(1);
            tileLp.topMargin = dp(1);
            tileLp.bottomMargin = dp(1);
            rowView.addView(tile, tileLp);
        }
        return rowView;
    }

    private void renderRowInfo() {
        if (currentLayout == null || selectedRowIndex < 0 || selectedRowIndex >= currentLayout.rows.size()) {
            rowInfoView.setText("");
            return;
        }
        SwiftKeyLayoutCodec.Row row = currentLayout.rows.get(selectedRowIndex);
        rowInfoView.setText(String.format(Locale.US,
                I18n.tr("Ряд %d · %d кл. · сумма ширины: %.1f%% · высота: %.2f×",
                        "Row %d · %d keys · width sum: %.1f%% · height: %.2f×",
                        "Fila %d · %d teclas · ancho: %.1f%% · altura: %.2f×"),
                selectedRowIndex + 1, row.keys.size(), row.totalWidth(), row.height));
    }

    private void showKeyEditor(final int rowIdx, final int keyIdx) {
        if (currentLayout == null) return;
        final SwiftKeyLayoutCodec.Row row = currentLayout.rows.get(rowIdx);
        final SwiftKeyLayoutCodec.Key key = row.keys.get(keyIdx);

        ScrollView scroller = new ScrollView(activity);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(8));

        // Real-time interactive key preview panel at the top of the editor dialog
        LinearLayout previewBox = new LinearLayout(activity);
        previewBox.setOrientation(LinearLayout.VERTICAL);
        previewBox.setGravity(Gravity.CENTER_HORIZONTAL);
        previewBox.setPadding(dp(12), dp(12), dp(12), dp(10));
        previewBox.setBackground(roundedRect(keyboardBgColor(), strokeColor(), dp(12), dp(1)));

        final FrameLayout liveTile = new FrameLayout(activity);
        liveTile.setBackground(roundedRect(keyBgSelectedColor(), accentColor(), dp(10), dp(2)));
        final TextView liveHintTv = new TextView(activity);
        liveHintTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        liveHintTv.setTextColor(secondaryTextColor());
        liveHintTv.setSingleLine(true);
        liveHintTv.setEllipsize(TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams liveHintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.END);
        liveHintLp.topMargin = dp(4);
        liveHintLp.rightMargin = dp(6);
        liveTile.addView(liveHintTv, liveHintLp);

        final TextView liveMainTv = new TextView(activity);
        liveMainTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        liveMainTv.setTextColor(primaryTextColor());
        liveMainTv.setSingleLine(true);
        liveMainTv.setGravity(Gravity.CENTER);
        liveTile.addView(liveMainTv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));

        final View liveDot = new View(activity);
        liveDot.setBackground(roundedRect(accentColor(), accentColor(), dp(3), 0));
        FrameLayout.LayoutParams liveDotLp = new FrameLayout.LayoutParams(dp(6), dp(6),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        liveDotLp.bottomMargin = dp(5);
        liveTile.addView(liveDot, liveDotLp);

        final LinearLayout.LayoutParams liveTileLp = new LinearLayout.LayoutParams(dp(64), dp(60));
        previewBox.addView(liveTile, liveTileLp);

        final TextView liveMetaTv = makeText("", 11, secondaryTextColor(), false);
        liveMetaTv.setGravity(Gravity.CENTER_HORIZONTAL);
        liveMetaTv.setPadding(0, dp(6), 0, dp(2));
        previewBox.addView(liveMetaTv);

        final LinearLayout popupRow = new LinearLayout(activity);
        popupRow.setOrientation(LinearLayout.HORIZONTAL);
        popupRow.setGravity(Gravity.CENTER);
        previewBox.addView(popupRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams previewBoxLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        previewBoxLp.bottomMargin = dp(8);
        form.addView(previewBox, previewBoxLp);

        final EditText labelEt = addField(form,
                I18n.tr("Основной символ", "Main label", "Símbolo principal"),
                key.label, InputType.TYPE_CLASS_TEXT);
        final EditText longPressEt = addField(form,
                I18n.tr("Допсимволы (долгое нажатие, через пробел)", "Long-press popups (space-separated)", "Extras (pulsación larga, por espacios)"),
                key.longPress, InputType.TYPE_CLASS_TEXT);
        final EditText hintEt = addField(form,
                I18n.tr("Подсказка в углу (пусто = скрыть)", "Corner hint (empty = none)", "Marca en la esquina (vacío = ocultar)"),
                key.hint != null ? key.hint : "", InputType.TYPE_CLASS_TEXT);
        final EditText altEt = addField(form,
                I18n.tr("Альтернативный символ (необяз.)", "Alternate label (optional)", "Símbolo alternativo (opcional)"),
                key.altLabel, InputType.TYPE_CLASS_TEXT);
        final EditText widthEt = addField(form,
                I18n.tr("Ширина клавиши (%)", "Key width (%)", "Ancho de tecla (%)"),
                String.format(Locale.US, "%.2f", key.width),
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);

        final Runnable updatePreview = () -> {
            SwiftKeyLayoutCodec.Key temp = key.copy();
            temp.label = labelEt.getText().toString();
            temp.longPress = longPressEt.getText().toString();
            String hText = hintEt.getText().toString();
            temp.hint = hText.isEmpty() ? null : hText;
            temp.altLabel = altEt.getText().toString();
            double wVal = key.width;
            try {
                double parsedW = Double.parseDouble(widthEt.getText().toString().trim().replace(',', '.'));
                if (parsedW >= 1.0 && parsedW <= 100.0) wVal = parsedW;
            } catch (NumberFormatException ignored) {
            }
            temp.width = wVal;

            String disp = SwiftKeyLayoutCodec.keyDisplayText(temp);
            liveMainTv.setText(disp);
            liveMainTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, disp.length() > 2 ? 15 : 22);
            String hintPrev = SwiftKeyLayoutCodec.hintPreviewText(temp);
            liveHintTv.setText(hintPrev);
            liveHintTv.setVisibility(hintPrev.isEmpty() ? View.GONE : View.VISIBLE);

            boolean hasPopups = temp.longPress != null && !temp.longPress.trim().isEmpty();
            liveDot.setVisibility(hasPopups ? View.VISIBLE : View.GONE);

            // Scale live key tile width proportionally (clamped for comfort inside dialog)
            int wDp = (int) Math.max(46, Math.min(180, Math.round(wVal * 6.8)));
            liveTileLp.width = dp(wDp);
            liveTile.setLayoutParams(liveTileLp);

            liveMetaTv.setText(String.format(Locale.US,
                    I18n.tr("Предпросмотр · ширина %.2f%%", "Live preview · width %.2f%%", "Vista previa · ancho %.2f%%"),
                    wVal));

            popupRow.removeAllViews();
            if (hasPopups) {
                String[] parts = temp.longPress.trim().split("\\s+");
                int maxShow = Math.min(8, parts.length);
                for (int i = 0; i < maxShow; i++) {
                    TextView chip = new TextView(activity);
                    chip.setText(parts[i]);
                    chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    chip.setTextColor(primaryTextColor());
                    chip.setPadding(dp(7), dp(2), dp(7), dp(2));
                    chip.setBackground(roundedRect(cardColor(), strokeColor(), dp(6), dp(1)));
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    clp.leftMargin = dp(2);
                    clp.rightMargin = dp(2);
                    popupRow.addView(chip, clp);
                }
            }
        };
        updatePreview.run();

        TextWatcher watcher = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                updatePreview.run();
            }
        };
        labelEt.addTextChangedListener(watcher);
        longPressEt.addTextChangedListener(watcher);
        hintEt.addTextChangedListener(watcher);
        altEt.addTextChangedListener(watcher);
        widthEt.addTextChangedListener(watcher);

        // Quick reorder / duplicate / delete bar
        LinearLayout tools = new LinearLayout(activity);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams toolsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        toolsLp.topMargin = dp(10);

        final AlertDialog[] holder = new AlertDialog[1];

        Button leftBtn = new Button(activity);
        leftBtn.setText("←");
        leftBtn.setEnabled(keyIdx > 0);
        leftBtn.setOnClickListener(v -> {
            if (keyIdx > 0) {
                SwiftKeyLayoutCodec.Key tmp = row.keys.get(keyIdx - 1);
                row.keys.set(keyIdx - 1, key);
                row.keys.set(keyIdx, tmp);
                markDirty();
                if (holder[0] != null) holder[0].dismiss();
                renderAll();
            }
        });
        tools.addView(leftBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button rightBtn = new Button(activity);
        rightBtn.setText("→");
        rightBtn.setEnabled(keyIdx < row.keys.size() - 1);
        rightBtn.setOnClickListener(v -> {
            if (keyIdx < row.keys.size() - 1) {
                SwiftKeyLayoutCodec.Key tmp = row.keys.get(keyIdx + 1);
                row.keys.set(keyIdx + 1, key);
                row.keys.set(keyIdx, tmp);
                markDirty();
                if (holder[0] != null) holder[0].dismiss();
                renderAll();
            }
        });
        tools.addView(rightBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button dupBtn = new Button(activity);
        dupBtn.setText(I18n.tr("Дубль", "Clone", "Clonar"));
        dupBtn.setAllCaps(false);
        dupBtn.setOnClickListener(v -> {
            row.keys.add(keyIdx + 1, key.copy());
            markDirty();
            if (holder[0] != null) holder[0].dismiss();
            renderAll();
        });
        tools.addView(dupBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));

        Button delBtn = new Button(activity);
        delBtn.setText(I18n.tr("Удалить", "Delete", "Borrar"));
        delBtn.setAllCaps(false);
        delBtn.setEnabled(row.keys.size() > 1);
        delBtn.setOnClickListener(v -> {
            if (row.keys.size() > 1) {
                row.keys.remove(keyIdx);
                markDirty();
                if (holder[0] != null) holder[0].dismiss();
                renderAll();
            }
        });
        tools.addView(delBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f));

        form.addView(tools, toolsLp);
        scroller.addView(form);

        String dlgTitle = I18n.tr("Клавиша: ", "Key: ", "Tecla: ") + SwiftKeyLayoutCodec.keyDisplayText(key)
                + " (" + (rowIdx + 1) + ":" + (keyIdx + 1) + ")";

        AlertDialog dlg = new AlertDialog.Builder(activity)
                .setTitle(dlgTitle)
                .setView(scroller)
                .setPositiveButton(I18n.tr("OK", "OK", "OK"), (d, which) -> {
                    key.label = labelEt.getText().toString();
                    key.longPress = longPressEt.getText().toString();
                    String h = hintEt.getText().toString();
                    key.hint = h.isEmpty() ? null : h;
                    key.altLabel = altEt.getText().toString();
                    try {
                        double parsedW = Double.parseDouble(widthEt.getText().toString().trim().replace(',', '.'));
                        if (parsedW >= 1.0 && parsedW <= 100.0) {
                            key.width = parsedW;
                        }
                    } catch (NumberFormatException ignored) {
                    }
                    markDirty();
                    renderAll();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .create();
        holder[0] = dlg;
        dlg.show();
    }

    private EditText addField(LinearLayout parent, String caption, String initial, int inputType) {
        TextView tv = makeText(caption, 12, secondaryTextColor(), false);
        tv.setPadding(0, dp(8), 0, dp(2));
        parent.addView(tv);
        EditText et = new EditText(activity);
        et.setText(initial != null ? initial : "");
        et.setInputType(inputType);
        et.setSingleLine(true);
        parent.addView(et);
        return et;
    }

    private void addKeyToSelectedRow() {
        if (currentLayout == null || selectedRowIndex < 0 || selectedRowIndex >= currentLayout.rows.size()) return;
        SwiftKeyLayoutCodec.Row row = currentLayout.rows.get(selectedRowIndex);
        SwiftKeyLayoutCodec.Key template = null;
        for (SwiftKeyLayoutCodec.Key k : row.keys) {
            if (k.keyType() == 0) {
                template = k;
                break;
            }
        }
        if (template == null && !row.keys.isEmpty()) {
            template = row.keys.get(0);
        }
        SwiftKeyLayoutCodec.Key created = template != null ? template.copy()
                : new SwiftKeyLayoutCodec.Key(null, "", null, "", "?", "", 9.0, (byte) 1, null, null);
        created.action = "";
        created.altLabel = "";
        created.label = "?";
        created.longPress = "";
        created.hint = null;
        row.keys.add(created);
        markDirty();
        renderAll();
        showKeyEditor(selectedRowIndex, row.keys.size() - 1);
    }

    private void showRowHeightDialog() {
        if (currentLayout == null || selectedRowIndex < 0 || selectedRowIndex >= currentLayout.rows.size()) return;
        final SwiftKeyLayoutCodec.Row row = currentLayout.rows.get(selectedRowIndex);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(16), dp(22), dp(8));

        final TextView valueLabel = makeText(String.format(Locale.US, "%.2f×", row.height), 16, primaryTextColor(), true);
        valueLabel.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(valueLabel);

        final SeekBar bar = new SeekBar(activity);
        // Range: 0.50 .. 1.60 in steps of 0.05 (22 steps)
        bar.setMax(22);
        int cur = (int) Math.round((row.height - 0.50) / 0.05);
        bar.setProgress(Math.max(0, Math.min(22, cur)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                double h = 0.50 + progress * 0.05;
                valueLabel.setText(String.format(Locale.US, "%.2f×", h));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        box.addView(bar);

        new AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Высота ряда " + (selectedRowIndex + 1),
                        "Row " + (selectedRowIndex + 1) + " height",
                        "Altura de fila " + (selectedRowIndex + 1)))
                .setView(box)
                .setPositiveButton(I18n.tr("OK", "OK", "OK"), (d, which) -> {
                    row.height = 0.50 + bar.getProgress() * 0.05;
                    markDirty();
                    renderAll();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void normalizeSelectedRow() {
        if (currentLayout == null || selectedRowIndex < 0 || selectedRowIndex >= currentLayout.rows.size()) return;
        currentLayout.rows.get(selectedRowIndex).normalizeWidths();
        markDirty();
        renderAll();
        Toast.makeText(activity,
                I18n.tr("Ширина клавиш выровнена до 100%", "Key widths normalized to 100%", "Anchos normalizados al 100%"),
                Toast.LENGTH_SHORT).show();
    }

    private void showSlotPicker() {
        final List<CustomLayoutsRuntime.LayoutSlot> slots = CustomLayoutsRuntime.getLayoutSlots();
        CharSequence[] labels = new CharSequence[slots.size()];
        String modifiedTag = I18n.tr(" (изменена)", " (modified)", " (modificada)");
        for (int i = 0; i < slots.size(); i++) {
            CustomLayoutsRuntime.LayoutSlot s = slots.get(i);
            labels[i] = CustomLayoutsRuntime.hasOverride(activity, s.entryName)
                    ? s.displayName + modifiedTag : s.displayName;
        }
        new AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Выбор раскладки", "Choose layout", "Elegir distribución"))
                .setItems(labels, (d, which) -> {
                    String next = slots.get(which).entryName;
                    if (dirty) {
                        new AlertDialog.Builder(activity)
                                .setMessage(I18n.tr("Несохранённые изменения будут потеряны. Продолжить?",
                                        "Unsaved changes will be lost. Continue?",
                                        "Los cambios no guardados se perderán. ¿Continuar?"))
                                .setPositiveButton(I18n.tr("Да", "Yes", "Sí"), (d2, w2) -> loadLayout(next))
                                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                                .show();
                    } else {
                        loadLayout(next);
                    }
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void saveLayout() {
        if (currentLayout == null) return;
        try {
            byte[] encoded = SwiftKeyLayoutCodec.serializeZlib(currentLayout);
            boolean ok = CustomLayoutsRuntime.saveOverride(activity, currentEntryName, encoded);
            if (ok) {
                dirty = false;
                updateTitle();
                renderAll();
                Toast.makeText(activity,
                        I18n.tr("Сохранено и применено! Переоткройте клавиатуру.",
                                "Saved and applied! Reopen the keyboard to see changes.",
                                "¡Guardado y aplicado! Vuelve a abrir el teclado."),
                        Toast.LENGTH_LONG).show();
            } else {
                Toast.makeText(activity,
                        I18n.tr("Не удалось сохранить раскладку", "Failed to save layout", "No se pudo guardar la distribución"),
                        Toast.LENGTH_LONG).show();
            }
        } catch (Throwable t) {
            Toast.makeText(activity,
                    I18n.tr("Ошибка сохранения: ", "Save error: ", "Error al guardar: ") + t.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void confirmReset() {
        new AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Сбросить раскладку?", "Reset layout?", "¿Restablecer distribución?"))
                .setMessage(I18n.tr("Вернётся встроенная версия из APK.",
                        "This restores the built-in layout from the APK.",
                        "Se restaurará la distribución integrada del APK."))
                .setPositiveButton(I18n.tr("Сбросить", "Reset", "Restablecer"), (d, which) -> {
                    CustomLayoutsRuntime.deleteOverride(activity, currentEntryName);
                    loadLayout(currentEntryName);
                    Toast.makeText(activity,
                            I18n.tr("Сброшено на встроенную версию", "Reset to built-in layout", "Restablecida a la integrada"),
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void handleClose() {
        if (!dirty) {
            activity.finish();
            return;
        }
        new AlertDialog.Builder(activity)
                .setMessage(I18n.tr("Сохранить изменения перед выходом?",
                        "Save changes before closing?",
                        "¿Guardar cambios antes de salir?"))
                .setPositiveButton(I18n.tr("Сохранить", "Save", "Guardar"), (d, w) -> {
                    saveLayout();
                    if (!dirty) activity.finish();
                })
                .setNeutralButton(I18n.tr("Выйти", "Discard", "Descartar"), (d, w) -> activity.finish())
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void markDirty() {
        dirty = true;
        updateTitle();
        resetButton.setEnabled(true);
        resetButton.setAlpha(1f);
    }

    private void updateTitle() {
        String t = "Layout Studio" + (dirty ? " *" : "");
        activity.setTitle(t);
        ActionBar bar = activity.getActionBar();
        if (bar != null) bar.setTitle(t);
    }

    private boolean isRussian() {
        String lang = Locale.getDefault().getLanguage();
        return "ru".equalsIgnoreCase(lang);
    }

    private int accentColor() {
        TypedValue tv = new TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.colorAccent, tv, true);
        return tv.resourceId != 0
                ? activity.getResources().getColor(tv.resourceId, activity.getTheme())
                : (tv.data != 0 ? tv.data : Color.parseColor("#2563EB"));
    }

    private int primaryTextColor() {
        return darkMode ? Color.parseColor("#F1F5F9") : Color.parseColor("#0F172A");
    }

    private int secondaryTextColor() {
        return darkMode ? Color.parseColor("#94A3B8") : Color.parseColor("#475569");
    }

    private int cardColor() {
        return darkMode ? Color.parseColor("#1E293B") : Color.parseColor("#F8FAFC");
    }

    private int keyboardBgColor() {
        return darkMode ? Color.parseColor("#0F172A") : Color.parseColor("#E2E8F0");
    }

    private int keyBgColor() {
        return darkMode ? Color.parseColor("#334155") : Color.parseColor("#FFFFFF");
    }

    private int keyBgSelectedColor() {
        return darkMode ? Color.parseColor("#3B4D6B") : Color.parseColor("#FFFFFF");
    }

    private int selectedRowBgColor() {
        return darkMode ? Color.parseColor("#1E3A5F") : Color.parseColor("#DBEAFE");
    }

    private int strokeColor() {
        return darkMode ? Color.parseColor("#475569") : Color.parseColor("#CBD5E1");
    }

    private int accentSoftStrokeColor() {
        int c = accentColor();
        return Color.argb(140, Color.red(c), Color.green(c), Color.blue(c));
    }

    private GradientDrawable roundedRect(int fill, int stroke, int radiusPx, int strokeWidthPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(radiusPx);
        d.setColor(fill);
        if (strokeWidthPx > 0) d.setStroke(strokeWidthPx, stroke);
        return d;
    }

    private TextView makeText(String text, int sp, int color, boolean bold) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(null, Typeface.BOLD);
        return tv;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
