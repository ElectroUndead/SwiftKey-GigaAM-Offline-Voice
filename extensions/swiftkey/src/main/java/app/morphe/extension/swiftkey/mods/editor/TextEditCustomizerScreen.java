package app.morphe.extension.swiftkey.mods.editor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiIcons;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.util.List;

/**
 * Material 3 visual 5-row grid customizer for {@link TextEditOverlay}.
 * Renders each keycap via {@link TextEditOverlay#createKeyCapView} so the preview matches
 * the live editing panel 1-to-1 pixel-for-pixel (including top-right long-press symbols/icons).
 */
@SuppressWarnings({"unused", "deprecation"})
public final class TextEditCustomizerScreen {

    private TextEditCustomizerScreen() {}

    public static void open(Activity activity) {
        if (activity == null || activity.isFinishing()) return;

        final boolean dark = ModUiStyle.isDark(activity);
        final int bgColor = ModUiStyle.pageBgColor(activity);
        final int cardBg = ModUiStyle.cardBgColor(activity);
        final int primaryText = ModUiStyle.primaryTextColor(activity);
        final int secondaryText = ModUiStyle.secondaryTextColor(activity);
        final int strokeColor = ModUiStyle.strokeColor(activity);
        final int accentColor = ModUiStyle.accentColor(activity);

        final List<List<TextEditLayout.Cell>> workingRows = TextEditLayout.deepCopy(TextEditLayout.load(activity));
        final boolean[] swapMode = {false};
        final int[] swapRow = {-1};
        final int[] swapCol = {-1};

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(bgColor);

        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setBackgroundColor(bgColor);
        content.setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 18));

        // Header
        TextView title = new TextView(activity);
        title.setText(I18n.tr(
                "Редактор панели текста",
                "Text editing panel editor",
                "Editor del panel de texto"));
        title.setTextColor(primaryText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        content.addView(title);

        TextView subtitle = new TextView(activity);
        subtitle.setText(I18n.tr(
                "Точное превью 1-в-1. Нажмите на кнопку, чтобы задать основное действие, символ/действие на долгое нажатие или ширину.",
                "Exact 1-to-1 preview. Tap any key to set its primary action, long-press symbol/action, or width.",
                "Vista previa 1-a-1 exacta. Toca una tecla para elegir su acción, símbolo de pulsación larga o ancho."));
        subtitle.setTextColor(secondaryText);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(activity, 4);
        subLp.bottomMargin = dp(activity, 10);
        content.addView(subtitle, subLp);

        // Long-press quick config switch card (M3)
        LinearLayout switchRow = new LinearLayout(activity);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchRow.setPadding(dp(activity, 14), dp(activity, 10), dp(activity, 14), dp(activity, 10));
        switchRow.setBackground(ModUiStyle.roundedRect(cardBg, dp(activity, 16), dp(activity, 1), strokeColor));

        LinearLayout swTextCol = new LinearLayout(activity);
        swTextCol.setOrientation(LinearLayout.VERTICAL);
        TextView swTitle = new TextView(activity);
        swTitle.setText(I18n.tr(
                "Настройка по долгому нажатию в панели",
                "Long-press quick config in panel",
                "Configuración rápida al mantener en el panel"));
        swTitle.setTextColor(primaryText);
        swTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        swTextCol.addView(swTitle);

        TextView swSub = new TextView(activity);
        swSub.setText(I18n.tr(
                "Долгий тап по кнопке без доп. действия открывает быструю правку ячейки.",
                "Long-pressing a non-repeatable key with no hold action opens quick cell editing.",
                "Mantener una tecla sin acción larga abre su edición rápida."));
        swSub.setTextColor(secondaryText);
        swSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        swTextCol.addView(swSub);

        Switch quickConfigSwitch = new Switch(activity);
        quickConfigSwitch.setChecked(ModSettings.textEditLongPressConfig());
        switchRow.addView(swTextCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        switchRow.addView(quickConfigSwitch);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.bottomMargin = dp(activity, 10);
        content.addView(switchRow, swLp);

        // Status banner for swap mode
        TextView statusBanner = new TextView(activity);
        statusBanner.setTextColor(dark ? Color.parseColor("#DBEAFE") : accentColor);
        statusBanner.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        statusBanner.setTypeface(Typeface.DEFAULT_BOLD);
        statusBanner.setGravity(Gravity.CENTER);
        statusBanner.setPadding(dp(activity, 10), dp(activity, 7), dp(activity, 10), dp(activity, 7));
        statusBanner.setBackground(ModUiStyle.roundedRect(
                dark ? Color.parseColor("#1E293B") : Color.parseColor("#E3EDFF"),
                dp(activity, 12), dp(activity, 1), accentColor));
        statusBanner.setVisibility(View.GONE);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.bottomMargin = dp(activity, 8);
        content.addView(statusBanner, sbLp);

        // 1-to-1 live Material 3 panel preview container matching TextEditOverlay exactly
        LinearLayout gridBox = new LinearLayout(activity);
        gridBox.setOrientation(LinearLayout.VERTICAL);
        gridBox.setPadding(dp(activity, 6), dp(activity, 6), dp(activity, 6), dp(activity, 6));
        gridBox.setBackground(ModUiStyle.roundedRect(
                TextEditOverlay.panelSurfaceColor(activity),
                dp(activity, 18), dp(activity, 1), strokeColor));
        LinearLayout.LayoutParams gridLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gridLp.bottomMargin = dp(activity, 12);
        content.addView(gridBox, gridLp);

        // Clean 2-button toolbar row 1: Swap mode | + MyTTS
        LinearLayout toolsRow1 = new LinearLayout(activity);
        toolsRow1.setOrientation(LinearLayout.HORIZONTAL);
        Button swapBtn = new Button(activity);
        Button addMyTtsBtn = new Button(activity);
        configureSingleLineButton(swapBtn, 12.5f);
        configureSingleLineButton(addMyTtsBtn, 12.5f);

        // Clean toolbar row 2: Reset to defaults
        Button resetBtn = new Button(activity);
        configureSingleLineButton(resetBtn, 12.5f);

        final Runnable[] renderRef = new Runnable[1];
        renderRef[0] = () -> {
            gridBox.removeAllViews();
            if (swapMode[0]) {
                statusBanner.setVisibility(View.VISIBLE);
                statusBanner.setText(swapRow[0] < 0
                        ? I18n.tr("Режим обмена: выберите первую кнопку", "Swap mode: tap the first key", "Intercambio: toca la primera tecla")
                        : I18n.tr("Выберите вторую кнопку для обмена местами", "Tap the second key to swap", "Toca la segunda tecla para intercambiar"));
                ModUiStyle.stylePrimaryButton(swapBtn, activity, 12);
                swapBtn.setText(I18n.tr("Готово", "Done", "Listo"));
            } else {
                statusBanner.setVisibility(View.GONE);
                ModUiStyle.styleSecondaryButton(swapBtn, activity, 12);
                swapBtn.setText(I18n.tr("Поменять местами", "Swap keys", "Intercambiar"));
            }
            swapBtn.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);

            int iconPx = dp(activity, 21);
            for (int r = 0; r < workingRows.size(); r++) {
                final int rowIdx = r;
                List<TextEditLayout.Cell> rowCells = workingRows.get(r);
                LinearLayout rowView = new LinearLayout(activity);
                rowView.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
                if (r > 0) rLp.topMargin = dp(activity, 2);

                for (int c = 0; c < rowCells.size(); c++) {
                    final int colIdx = c;
                    TextEditLayout.Cell cell = rowCells.get(c);
                    boolean isSwapSelected = swapMode[0] && swapRow[0] == rowIdx && swapCol[0] == colIdx;

                    // Shared 1-to-1 Material 3 keycap builder
                    FrameLayout cellView = TextEditOverlay.createKeyCapView(
                            activity, cell, isSwapSelected, false, true, iconPx, 0.92f);

                    cellView.setOnClickListener(v -> {
                        if (swapMode[0]) {
                            if (swapRow[0] < 0) {
                                swapRow[0] = rowIdx;
                                swapCol[0] = colIdx;
                                renderRef[0].run();
                            } else {
                                TextEditLayout.swapCells(workingRows, swapRow[0], swapCol[0], rowIdx, colIdx);
                                swapRow[0] = -1;
                                swapCol[0] = -1;
                                renderRef[0].run();
                            }
                        } else {
                            openCellEditorDialog(activity, workingRows, rowIdx, colIdx, renderRef[0]);
                        }
                    });
                    rowView.addView(cellView);
                }
                gridBox.addView(rowView, rLp);
            }
        };

        swapBtn.setOnClickListener(v -> {
            swapMode[0] = !swapMode[0];
            swapRow[0] = -1;
            swapCol[0] = -1;
            renderRef[0].run();
        });

        addMyTtsBtn.setText(I18n.tr("+ Кнопка MyTTS", "+ MyTTS key", "+ Tecla MyTTS"));
        ModUiStyle.styleSecondaryButton(addMyTtsBtn, activity, 12, ModUiIcons.Icon.SPEAKER);
        addMyTtsBtn.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
        addMyTtsBtn.setOnClickListener(v -> {
            boolean added = TextEditLayout.addMyTtsButton(workingRows);
            if (added) {
                renderRef[0].run();
                Toast.makeText(activity, I18n.tr(
                        "Добавлена кнопка TTS (удержание: выбор голоса MyTTS)",
                        "Added TTS button (long-press: MyTTS voice picker)",
                        "Botón TTS añadido (mantener: elegir voz MyTTS)"), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(activity, I18n.tr(
                        "Кнопка TTS уже есть в панели или нет свободных слотов",
                        "TTS button is already in the panel or all rows are full",
                        "El botón TTS ya existe o todas las filas están llenas"), Toast.LENGTH_SHORT).show();
            }
        });

        int btnH = dp(activity, 44);
        LinearLayout.LayoutParams tLp1 = new LinearLayout.LayoutParams(0, btnH, 1f);
        tLp1.setMarginEnd(dp(activity, 8));
        LinearLayout.LayoutParams tLp2 = new LinearLayout.LayoutParams(0, btnH, 1f);
        toolsRow1.addView(swapBtn, tLp1);
        toolsRow1.addView(addMyTtsBtn, tLp2);
        LinearLayout.LayoutParams tr1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tr1Lp.bottomMargin = dp(activity, 8);
        content.addView(toolsRow1, tr1Lp);

        resetBtn.setText(I18n.tr("Сбросить к стандартной сетке", "Reset to default grid", "Restablecer cuadrícula"));
        ModUiStyle.styleSecondaryButton(resetBtn, activity, 12, ModUiIcons.Icon.RESET);
        resetBtn.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        resetBtn.setOnClickListener(v -> {
            workingRows.clear();
            workingRows.addAll(TextEditLayout.defaultRows());
            swapMode[0] = false;
            swapRow[0] = -1;
            swapCol[0] = -1;
            renderRef[0].run();
        });
        LinearLayout.LayoutParams rstLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
        rstLp.bottomMargin = dp(activity, 12);
        content.addView(resetBtn, rstLp);

        // Save / Cancel row
        LinearLayout footerRow = new LinearLayout(activity);
        footerRow.setOrientation(LinearLayout.HORIZONTAL);
        Button cancelBtn = new Button(activity);
        configureSingleLineButton(cancelBtn, 13.5f);
        cancelBtn.setText(I18n.tr("Отмена", "Cancel", "Cancelar"));
        ModUiStyle.styleSecondaryButton(cancelBtn, activity, 14);
        cancelBtn.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);

        Button saveBtn = new Button(activity);
        configureSingleLineButton(saveBtn, 13.5f);
        saveBtn.setText(I18n.tr("Сохранить", "Save", "Guardar"));
        ModUiStyle.stylePrimaryButton(saveBtn, activity, 14, ModUiIcons.Icon.SAVE);
        saveBtn.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);

        int footerH = dp(activity, 46);
        LinearLayout.LayoutParams fLp1 = new LinearLayout.LayoutParams(0, footerH, 1f);
        fLp1.setMarginEnd(dp(activity, 8));
        LinearLayout.LayoutParams fLp2 = new LinearLayout.LayoutParams(0, footerH, 1f);
        footerRow.addView(cancelBtn, fLp1);
        footerRow.addView(saveBtn, fLp2);
        content.addView(footerRow);

        scroll.addView(content);
        renderRef[0].run();

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setView(scroll)
                .create();
        cancelBtn.setOnClickListener(v -> dialog.dismiss());
        saveBtn.setOnClickListener(v -> {
            ModSettings.preferences(activity).edit()
                    .putBoolean(ModSettings.TEXT_EDIT_LONG_PRESS_CONFIG, quickConfigSwitch.isChecked())
                    .apply();
            TextEditLayout.save(activity, workingRows);
            Toast.makeText(activity, I18n.tr(
                    "Раскладка панели сохранена",
                    "Panel layout saved",
                    "Diseño del panel guardado"), Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });

        dialog.show();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private static void configureSingleLineButton(Button b, float textSizeSp) {
        b.setSingleLine(true);
        b.setMaxLines(1);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
    }

    private static void openCellEditorDialog(Activity activity,
                                             List<List<TextEditLayout.Cell>> rows,
                                             int rowIdx, int colIdx,
                                             Runnable onChanged) {
        List<TextEditLayout.Cell> row = rows.get(rowIdx);
        TextEditLayout.Cell cell = row.get(colIdx);

        String[] items = new String[]{
                I18n.tr("Основное действие: ", "Primary action: ", "Acción principal: ")
                        + TextEditLayout.fullLabel(cell.action),
                I18n.tr("Долгое нажатие / символ: ", "Long-press action / symbol: ", "Pulsación larga / símbolo: ")
                        + TextEditLayout.fullLabel(cell.longAction),
                I18n.tr("Назначить символ на долгое нажатие…", "Set long-press symbol…", "Asignar símbolo al mantener…"),
                I18n.tr("Ширина ячейки: ", "Cell width: ", "Ancho de celda: ") + cell.weight + "×",
                I18n.tr("Добавить ячейку в этот ряд", "Add cell to this row", "Añadir celda a esta fila"),
                I18n.tr("Удалить эту ячейку из ряда", "Remove this cell from row", "Eliminar celda de la fila")
        };

        new AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Ячейка (", "Cell (", "Celda (") + (rowIdx + 1) + ", " + (colIdx + 1) + ")")
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0:
                            pickAction(activity, false, cell.action, picked -> {
                                cell.action = TextEditLayout.normalizePrimary(picked);
                                onChanged.run();
                            });
                            break;
                        case 1:
                            pickAction(activity, true, cell.longAction, picked -> {
                                cell.longAction = TextEditLayout.normalizeLong(picked);
                                onChanged.run();
                            });
                            break;
                        case 2:
                            openCustomSymbolDialog(activity, cell.longAction, picked -> {
                                cell.longAction = TextEditLayout.normalizeLong(picked);
                                onChanged.run();
                            });
                            break;
                        case 3:
                            pickWeight(activity, cell.weight, w -> {
                                cell.weight = w;
                                onChanged.run();
                            });
                            break;
                        case 4:
                            if (row.size() >= TextEditLayout.MAX_CELLS_PER_ROW) {
                                Toast.makeText(activity, I18n.tr(
                                        "В ряду максимум 6 ячеек",
                                        "Maximum 6 cells per row",
                                        "Máximo 6 celdas por fila"), Toast.LENGTH_SHORT).show();
                            } else {
                                if (cell.weight >= 2) cell.weight -= 1;
                                row.add(colIdx + 1, new TextEditLayout.Cell(
                                        TextEditLayout.ACT_TTS_SPEAK, TextEditLayout.ACT_TTS_PICK_VOICE, 1));
                                onChanged.run();
                            }
                            break;
                        case 5:
                            if (row.size() <= 1) {
                                Toast.makeText(activity, I18n.tr(
                                        "В ряду должна остаться хотя бы 1 ячейка",
                                        "At least 1 cell must remain in the row",
                                        "Debe quedar al menos 1 celda en la fila"), Toast.LENGTH_SHORT).show();
                            } else {
                                row.remove(colIdx);
                                onChanged.run();
                            }
                            break;
                    }
                })
                .setNegativeButton(I18n.tr("Закрыть", "Close", "Cerrar"), null)
                .show();
    }

    private interface StringConsumer {
        void accept(String value);
    }

    private interface IntConsumer {
        void accept(int value);
    }

    private static void pickAction(Activity activity, boolean forLongPress, String current, StringConsumer onPicked) {
        String[] actions = forLongPress ? TextEditLayout.ALL_LONG_ACTIONS : TextEditLayout.ALL_PRIMARY_ACTIONS;
        String[] labels = new String[actions.length];
        int checked = -1;
        for (int i = 0; i < actions.length; i++) {
            labels[i] = TextEditLayout.fullLabel(actions[i]);
            if (actions[i].equals(current)) checked = i;
        }
        new AlertDialog.Builder(activity)
                .setTitle(forLongPress
                        ? I18n.tr("Действие по долгому нажатию", "Long-press action", "Acción de pulsación larga")
                        : I18n.tr("Основное действие", "Primary action", "Acción principal"))
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    String selected = actions[which];
                    dialog.dismiss();
                    if (TextEditLayout.ACT_CUSTOM_SYMBOL.equals(selected)) {
                        openCustomSymbolDialog(activity, current, onPicked);
                    } else {
                        onPicked.accept(selected);
                    }
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private static void openCustomSymbolDialog(Activity activity, String currentAction, StringConsumer onPicked) {
        boolean dark = ModUiStyle.isDark(activity);
        int bgColor = ModUiStyle.pageBgColor(activity);
        int chipBg = ModUiStyle.cardBgColor(activity);
        int strokeColor = ModUiStyle.strokeColor(activity);
        int primaryText = ModUiStyle.primaryTextColor(activity);
        int secondaryText = ModUiStyle.secondaryTextColor(activity);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(bgColor);
        box.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 12));

        TextView hint = new TextView(activity);
        hint.setText(I18n.tr(
                "Введите любой символ или текст (до 32 симв.) либо нажмите готовый символ ниже. Парные символы («», (), []) оборачивают выделенный текст.",
                "Type any symbol or snippet (up to 32 chars), or tap a quick symbol below. Pairs («», (), []) wrap selected text.",
                "Escribe un símbolo o texto (máx. 32) o toca un símbolo rápido. Los pares («», (), []) envuelven la selección."));
        hint.setTextColor(secondaryText);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        box.addView(hint);

        EditText input = new EditText(activity);
        input.setSingleLine(true);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        input.setTextColor(primaryText);
        input.setHintTextColor(secondaryText);
        input.setHint(I18n.tr("Например: — , «» , ₽ , …", "E.g.: — , «» , € , …", "Ej.: — , «» , € , …"));
        input.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        input.setBackground(ModUiStyle.roundedRect(chipBg, dp(activity, 12), dp(activity, 1), strokeColor));
        if (TextEditLayout.isTextAction(currentAction)) {
            input.setText(TextEditLayout.textPayload(currentAction));
            input.setSelection(input.getText().length());
        }
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.topMargin = dp(activity, 10);
        inLp.bottomMargin = dp(activity, 10);
        box.addView(input, inLp);

        final AlertDialog[] dlgRef = new AlertDialog[1];

        String[] symbols = TextEditLayout.QUICK_SYMBOLS;
        int cols = 6;
        for (int i = 0; i < symbols.length; i += cols) {
            LinearLayout symRow = new LinearLayout(activity);
            symRow.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < cols; c++) {
                int idx = i + c;
                if (idx < symbols.length) {
                    String sym = symbols[idx];
                    TextView chip = new TextView(activity);
                    chip.setText(sym);
                    chip.setGravity(Gravity.CENTER);
                    chip.setTextColor(primaryText);
                    chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
                    chip.setBackground(ModUiStyle.roundedRect(chipBg, dp(activity, 10), dp(activity, 1), strokeColor));
                    chip.setOnClickListener(v -> {
                        onPicked.accept(TextEditLayout.makeTextAction(sym));
                        if (dlgRef[0] != null) dlgRef[0].dismiss();
                    });
                    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(activity, 40), 1f);
                    int m = dp(activity, 3);
                    clp.setMargins(m, m, m, m);
                    symRow.addView(chip, clp);
                } else {
                    symRow.addView(new View(activity), new LinearLayout.LayoutParams(0, dp(activity, 40), 1f));
                }
            }
            box.addView(symRow);
        }

        AlertDialog dlg = new AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Свой символ / текст", "Custom symbol / text", "Símbolo / texto propio"))
                .setView(box)
                .setPositiveButton(I18n.tr("Применить", "Apply", "Aplicar"), (d, w) -> {
                    String val = input.getText() != null ? input.getText().toString() : "";
                    if (!val.isEmpty()) {
                        onPicked.accept(TextEditLayout.makeTextAction(val));
                    }
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .create();
        dlgRef[0] = dlg;
        dlg.show();
    }

    private static void pickWeight(Activity activity, int current, IntConsumer onPicked) {
        String[] labels = {"1×", "2×", "3×"};
        int checked = Math.max(0, Math.min(2, current - 1));
        new AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Ширина ячейки", "Cell width", "Ancho de celda"))
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    onPicked.accept(which + 1);
                    dialog.dismiss();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private static int dp(Context ctx, int value) {
        return ModUiStyle.dp(ctx, value);
    }
}
