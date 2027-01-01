package app.morphe.extension.swiftkey.mods.tts;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiIcons;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.util.ArrayList;
import java.util.List;

/**
 * Material 3 TTS controls cards (live tester, symmetric 2-line engine selector across all
 * installed Android TTS engines, filterable voice picker with uniform row heights and instant
 * audition, and optional MyTTS helpers) embedded into {@code ModsSettingsScreen.buildTts()}.
 */
public final class TtsSettingsScreen {

    private static final int FILTER_ALL = 0;
    private static final int FILTER_RU = 1;
    private static final int FILTER_EN = 2;
    private static final int FILTER_OFFLINE = 3;

    private TtsSettingsScreen() {}

    /**
     * Populates the top Material 3 cards (live tester, engine selector, voice selector, optional
     * MyTTS card) with strictly uniform 46dp button heights, 50/50 split rows, and single-line
     * non-wrapping labels.
     */
    public static Runnable buildCards(Activity activity, LinearLayout list, SharedPreferences prefs) {
        int primaryText = ModUiStyle.primaryTextColor(activity);
        int secondaryText = ModUiStyle.secondaryTextColor(activity);
        int accent = ModUiStyle.accentColor(activity);
        int stroke = ModUiStyle.strokeColor(activity);
        int btnH = dp(activity, 46);

        // 1. Live phrase tester card
        LinearLayout testCard = ModUiStyle.card(activity);
        TextView testTitle = new TextView(activity);
        testTitle.setText(I18n.tr("Проверка озвучки", "Voice test", "Prueba de voz"));
        testTitle.setTextColor(accent);
        testTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        testTitle.setTypeface(Typeface.DEFAULT_BOLD);
        testCard.addView(testTitle);

        EditText sampleInput = new EditText(activity);
        sampleInput.setText(I18n.tr(
                "Привет! Это встроенная озвучка текста в SwiftKey Reborn.",
                "Hello! This is built-in text-to-speech in SwiftKey Reborn.",
                "Hola! Esta es la lectura de texto integrada en SwiftKey Reborn."));
        sampleInput.setTextColor(primaryText);
        sampleInput.setHintTextColor(secondaryText);
        sampleInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        sampleInput.setMaxLines(3);
        sampleInput.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        sampleInput.setBackground(ModUiStyle.roundedRect(
                ModUiStyle.pageBgColor(activity), dp(activity, 12), dp(activity, 1), stroke));
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inLp.topMargin = dp(activity, 8);
        inLp.bottomMargin = dp(activity, 10);
        testCard.addView(sampleInput, inLp);

        LinearLayout testBtns = new LinearLayout(activity);
        testBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button speakBtn = new Button(activity);
        speakBtn.setText(I18n.tr("Озвучить", "Speak", "Leer"));
        configureBtn(speakBtn, 13.5f);
        ModUiStyle.stylePrimaryButton(speakBtn, activity, 12, ModUiIcons.Icon.SPEAKER);
        speakBtn.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        speakBtn.setOnClickListener(v -> {
            String text = sampleInput.getText() != null ? sampleInput.getText().toString() : "";
            TtsBridge.speakText(activity, text);
        });

        Button stopBtn = new Button(activity);
        stopBtn.setText(I18n.tr("Стоп", "Stop", "Parar"));
        configureBtn(stopBtn, 13.5f);
        ModUiStyle.styleSecondaryButton(stopBtn, activity, 12);
        stopBtn.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        stopBtn.setOnClickListener(v -> TtsBridge.stop());

        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, btnH, 1f);
        sbLp.setMarginEnd(dp(activity, 8));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, btnH, 1f);
        testBtns.addView(speakBtn, sbLp);
        testBtns.addView(stopBtn, stLp);
        testCard.addView(testBtns);

        Button shareAudioBtn = new Button(activity);
        shareAudioBtn.setText(I18n.tr(
                "Отправить как аудио (.m4a)",
                "Share as audio (.m4a)",
                "Compartir como audio (.m4a)"));
        configureBtn(shareAudioBtn, 13.5f);
        ModUiStyle.styleSecondaryButton(shareAudioBtn, activity, 12, ModUiIcons.Icon.EXPORT);
        shareAudioBtn.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        shareAudioBtn.setOnClickListener(v -> {
            String text = sampleInput.getText() != null ? sampleInput.getText().toString() : "";
            TtsBridge.exportAndShareAudio(activity, text);
        });
        LinearLayout.LayoutParams saLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
        saLp.topMargin = dp(activity, 8);
        testCard.addView(shareAudioBtn, saLp);
        list.addView(testCard, cardMarginLp(activity));

        // 1b. Smart options card (Smart Clean + Mini-Player switches)
        LinearLayout optsCard = ModUiStyle.card(activity);
        TextView optsTitle = new TextView(activity);
        optsTitle.setText(I18n.tr("Умные функции", "Smart features", "Funciones inteligentes"));
        optsTitle.setTextColor(accent);
        optsTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        optsTitle.setTypeface(Typeface.DEFAULT_BOLD);
        optsCard.addView(optsTitle);

        addSwitchRow(activity, optsCard,
                I18n.tr("Умная очистка текста", "Smart text cleanup", "Limpieza inteligente"),
                I18n.tr("Пропускать ссылки (https://), Markdown и эмодзи при озвучке.",
                        "Strip URLs, Markdown syntax, and emojis before speaking.",
                        "Omitir enlaces, Markdown y emojis antes de leer."),
                prefs.getBoolean(ModSettings.TTS_SMART_CLEAN, ModSettings.TTS_SMART_CLEAN_DEFAULT),
                checked -> prefs.edit().putBoolean(ModSettings.TTS_SMART_CLEAN, checked).apply());

        addSwitchRow(activity, optsCard,
                I18n.tr("Мини-плеер поверх клавиатуры", "Floating mini-player", "Mini reproductor"),
                I18n.tr("Компактная полоска со скоростью (1.0×..2.0×) и «Стоп» во время чтения.",
                        "Compact bar with live speed toggle (1.0×..2.0×) and Stop while reading.",
                        "Barra compacta con velocidad (1.0×..2.0×) y Parar al leer."),
                prefs.getBoolean(ModSettings.TTS_MINI_PLAYER, ModSettings.TTS_MINI_PLAYER_DEFAULT),
                checked -> prefs.edit().putBoolean(ModSettings.TTS_MINI_PLAYER, checked).apply());

        TextView sysHint = new TextView(activity);
        sysHint.setText(I18n.tr(
                "Без клавиатуры (сайты и приложения): выделите текст → «Озвучить (SwiftKey)» или «Поделиться», либо добавьте плитку «Озвучить буфер» в шторку быстрых настроек.",
                "Without keyboard (websites & apps): select text → «Read aloud (SwiftKey)» or Share, or add the «Read clipboard» Quick Settings tile.",
                "Sin teclado (webs y apps): selecciona texto → «Leer en voz alta (SwiftKey)» o Compartir, o añade el mosaico «Leer portapapeles»."));
        sysHint.setTextColor(secondaryText);
        sysHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = dp(activity, 10);
        optsCard.addView(sysHint, shLp);

        Button addTileBtn = new Button(activity);
        addTileBtn.setText(I18n.tr(
                "Добавить плитку «Озвучить буфер» в шторку",
                "Add «Read clipboard» tile to Quick Settings",
                "Añadir mosaico «Leer portapapeles»"));
        configureBtn(addTileBtn, 12.5f);
        ModUiStyle.styleSecondaryButton(addTileBtn, activity, 12);
        addTileBtn.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
        addTileBtn.setOnClickListener(v -> TtsQuickTileService.requestAddTile(activity));
        LinearLayout.LayoutParams atLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
        atLp.topMargin = dp(activity, 8);
        optsCard.addView(addTileBtn, atLp);

        if (android.os.Build.VERSION.SDK_INT >= 33 && !TtsNotificationHelper.canPostNotifications(activity)) {
            Button permBtn = new Button(activity);
            permBtn.setText(I18n.tr(
                    "Разрешить уведомление плеера (Стоп в шторке)",
                    "Allow playback notification (Stop in shade)",
                    "Permitir notificación del reproductor"));
            configureBtn(permBtn, 12.5f);
            ModUiStyle.styleSecondaryButton(permBtn, activity, 12);
            permBtn.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
            permBtn.setOnClickListener(v -> {
                try {
                    activity.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 49109);
                } catch (Throwable ignored) {
                }
            });
            LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH);
            pbLp.topMargin = dp(activity, 8);
            optsCard.addView(permBtn, pbLp);
        }
        list.addView(optsCard, cardMarginLp(activity));

        // 1c. Screen reader & selection expansion card (read whole line/paragraph/screen from 1-2 selected words)
        LinearLayout screenCard = ModUiStyle.card(activity);
        TextView screenTitle = new TextView(activity);
        screenTitle.setText(I18n.tr(
                "Дочитывание с экрана (сайты и приложения)",
                "Screen reading & selection expansion",
                "Lectura de pantalla y expansión"));
        screenTitle.setTextColor(accent);
        screenTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        screenTitle.setTypeface(Typeface.DEFAULT_BOLD);
        screenCard.addView(screenTitle);

        TextView screenStatusTv = new TextView(activity);
        screenStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        screenStatusTv.setTypeface(Typeface.DEFAULT_BOLD);
        screenStatusTv.setPadding(0, dp(activity, 2), 0, dp(activity, 2));
        screenStatusTv.setOnClickListener(v -> TtsScreenReaderService.openAccessibilitySettings(activity));
        LinearLayout.LayoutParams ssLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ssLp.topMargin = dp(activity, 6);
        screenCard.addView(screenStatusTv, ssLp);

        TextView screenDesc = new TextView(activity);
        screenDesc.setText(I18n.tr(
                "Выделите начало строки (1–2 слова) в браузере или Telegram → «🔊 Озвучить» — текст дочитается сам. Для Android 13+: если служба серая, нажмите «Инфо о приложении» → ⋮ → Разрешить ограниченные настройки.",
                "Select the start of a line (1–2 words) in any browser or app → «🔊 Read aloud» to read the rest automatically. On Android 13+: if grayed out, open App Info → ⋮ → Allow restricted settings.",
                "Selecciona 1–2 palabras al inicio de una línea → «🔊 Leer» para leer el resto automáticamente. En Android 13+: Info de la app → ⋮ → Permitir ajustes restringidos."));
        screenDesc.setTextColor(secondaryText);
        screenDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sdLp.topMargin = dp(activity, 4);
        sdLp.bottomMargin = dp(activity, 8);
        screenCard.addView(screenDesc, sdLp);

        // 3-way segmented mode row: Exact | Paragraph | Screen
        LinearLayout expandRow = new LinearLayout(activity);
        expandRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] expandValues = {
                ModSettings.TTS_EXPAND_EXACT,
                ModSettings.TTS_EXPAND_PARAGRAPH,
                ModSettings.TTS_EXPAND_SCREEN
        };
        String[] expandLabels = {
                I18n.tr("Только выд.", "Exact only", "Solo sel."),
                I18n.tr("До абзаца", "To paragraph", "Al párrafo"),
                I18n.tr("Весь экран", "Full screen", "Pantalla")
        };
        final TextView[] expandChips = new TextView[3];
        final Runnable refreshScreenCard = () -> {
            boolean enabled = TtsScreenReaderService.isEnabled(activity);
            screenStatusTv.setText(enabled
                    ? I18n.tr("● Спец. возможности: Включено ›",
                            "● Accessibility service: Active ›",
                            "● Accesibilidad: Activo ›")
                    : I18n.tr("○ Спец. возможности: Выключено — нажмите, чтобы включить ›",
                            "○ Accessibility service: Off — tap to enable ›",
                            "○ Accesibilidad: Inactivo — pulsa para activar ›"));
            screenStatusTv.setTextColor(enabled ? accent : secondaryText);

            String curExpand = prefs.getString(
                    ModSettings.TTS_SELECTION_EXPAND, ModSettings.TTS_SELECTION_EXPAND_DEFAULT);
            for (int i = 0; i < expandChips.length; i++) {
                TextView chip = expandChips[i];
                if (chip == null) continue;
                boolean active = expandValues[i].equals(curExpand);
                int bg = active ? accent : ModUiStyle.pageBgColor(activity);
                int fg = active ? ModUiStyle.onColor(accent) : primaryText;
                chip.setTextColor(fg);
                chip.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                chip.setBackground(ModUiStyle.roundedRect(bg, dp(activity, 10), dp(activity, 1), active ? accent : stroke));
            }
        };
        for (int i = 0; i < expandValues.length; i++) {
            final String val = expandValues[i];
            TextView chip = new TextView(activity);
            chip.setText(expandLabels[i]);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setEllipsize(TextUtils.TruncateAt.END);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.setPadding(dp(activity, 6), 0, dp(activity, 6), 0);
            chip.setOnClickListener(v -> {
                prefs.edit().putString(ModSettings.TTS_SELECTION_EXPAND, val).apply();
                refreshScreenCard.run();
            });
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(activity, 38), 1f);
            if (i < expandValues.length - 1) cLp.setMarginEnd(dp(activity, 6));
            expandRow.addView(chip, cLp);
            expandChips[i] = chip;
        }
        LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        erLp.bottomMargin = dp(activity, 8);
        screenCard.addView(expandRow, erLp);

        LinearLayout accBtns = new LinearLayout(activity);
        accBtns.setOrientation(LinearLayout.HORIZONTAL);
        Button openAccBtn = new Button(activity);
        openAccBtn.setText(I18n.tr("Спец. возможности", "Accessibility", "Accesibilidad"));
        configureBtn(openAccBtn, 12.5f);
        ModUiStyle.stylePrimaryButton(openAccBtn, activity, 12);
        openAccBtn.setPadding(dp(activity, 8), 0, dp(activity, 8), 0);
        openAccBtn.setOnClickListener(v -> TtsScreenReaderService.openAccessibilitySettings(activity));

        Button appInfoBtn = new Button(activity);
        appInfoBtn.setText(I18n.tr("Инфо о приложении", "App Info", "Info de app"));
        configureBtn(appInfoBtn, 12.5f);
        ModUiStyle.styleSecondaryButton(appInfoBtn, activity, 12);
        appInfoBtn.setPadding(dp(activity, 8), 0, dp(activity, 8), 0);
        appInfoBtn.setOnClickListener(v -> TtsScreenReaderService.openAppDetailsSettings(activity));

        LinearLayout.LayoutParams oaLp = new LinearLayout.LayoutParams(0, btnH, 1f);
        oaLp.setMarginEnd(dp(activity, 8));
        accBtns.addView(openAccBtn, oaLp);
        accBtns.addView(appInfoBtn, new LinearLayout.LayoutParams(0, btnH, 1f));
        screenCard.addView(accBtns);

        screenCard.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus -> {
            if (hasFocus) refreshScreenCard.run();
        });
        list.addView(screenCard, cardMarginLp(activity));

        // 2. Engine selector card (symmetric 2-line rows for every engine)
        LinearLayout engineCard = ModUiStyle.card(activity);
        TextView engTitle = new TextView(activity);
        engTitle.setText(I18n.tr("Движок синтеза речи", "Speech engine", "Motor de síntesis"));
        engTitle.setTextColor(accent);
        engTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        engTitle.setTypeface(Typeface.DEFAULT_BOLD);
        engineCard.addView(engTitle);

        TextView engSub = new TextView(activity);
        engSub.setText(I18n.tr(
                "Работает с любым установленным TTS-движком системы.",
                "Works with any installed Android TTS engine.",
                "Funciona con cualquier motor TTS instalado."));
        engSub.setTextColor(secondaryText);
        engSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        esLp.topMargin = dp(activity, 3);
        esLp.bottomMargin = dp(activity, 6);
        engineCard.addView(engSub, esLp);

        LinearLayout engineListBox = new LinearLayout(activity);
        engineListBox.setOrientation(LinearLayout.VERTICAL);
        engineCard.addView(engineListBox);
        list.addView(engineCard, cardMarginLp(activity));

        // 2a. Built-in RuVoice / Silero v5 (48 kHz, 5 Russian voices, runs on bundled ONNX Runtime)
        LinearLayout sileroCard = ModUiStyle.card(activity);
        LinearLayout sileroHeader = new LinearLayout(activity);
        sileroHeader.setOrientation(LinearLayout.HORIZONTAL);
        sileroHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView sileroTitle = new TextView(activity);
        sileroTitle.setText(I18n.tr(
                "RuVoice · Silero v5 (48 кГц)",
                "RuVoice · Silero v5 (48 kHz)",
                "RuVoice · Silero v5 (48 kHz)"));
        sileroTitle.setTextColor(accent);
        sileroTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        sileroTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sileroHeader.addView(sileroTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView sileroBadge = new TextView(activity);
        sileroBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        sileroBadge.setTypeface(Typeface.DEFAULT_BOLD);
        sileroBadge.setPadding(dp(activity, 9), dp(activity, 3), dp(activity, 9), dp(activity, 3));
        sileroHeader.addView(sileroBadge);
        sileroCard.addView(sileroHeader);

        TextView sileroSub = new TextView(activity);
        sileroSub.setText(I18n.tr(
                "Те самые 5 студийных голосов RuVoice (Xenia, Baya, Kseniya, Aidar, Eugene) прямо внутри SwiftKey с авто-ударениями и «ё». Одна загрузка (~96 МБ) открывает все 5 голосов.",
                "All 5 studio Russian voices from RuVoice (Xenia, Baya, Kseniya, Aidar, Eugene, 48 kHz) built right into SwiftKey with neural stress & ё restoration. One ~96 MB download unlocks all 5 voices.",
                "Las 5 voces rusas de estudio de RuVoice (48 kHz) integradas en SwiftKey. Una sola descarga (~96 MB) desbloquea las 5 voces."));
        sileroSub.setTextColor(secondaryText);
        sileroSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams sileroSubLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sileroSubLp.topMargin = dp(activity, 4);
        sileroSubLp.bottomMargin = dp(activity, 8);
        sileroCard.addView(sileroSub, sileroSubLp);

        LinearLayout sileroDlRow = new LinearLayout(activity);
        sileroDlRow.setOrientation(LinearLayout.HORIZONTAL);
        sileroDlRow.setGravity(Gravity.CENTER_VERTICAL);
        sileroDlRow.setVisibility(View.GONE);
        sileroDlRow.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8));
        sileroDlRow.setBackground(ModUiStyle.roundedRect(
                ModUiStyle.pageBgColor(activity), dp(activity, 10), dp(activity, 1), accent));
        TextView sileroDlStatus = new TextView(activity);
        sileroDlStatus.setTextColor(primaryText);
        sileroDlStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sileroDlRow.addView(sileroDlStatus, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView sileroDlCancel = new TextView(activity);
        sileroDlCancel.setText(I18n.tr("Отмена", "Cancel", "Cancelar"));
        sileroDlCancel.setTextColor(accent);
        sileroDlCancel.setTypeface(Typeface.DEFAULT_BOLD);
        sileroDlCancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sileroDlCancel.setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        sileroDlCancel.setOnClickListener(v -> SileroTtsEngine.cancelDownload());
        sileroDlRow.addView(sileroDlCancel);
        LinearLayout.LayoutParams sdrLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sdrLp.bottomMargin = dp(activity, 8);
        sileroCard.addView(sileroDlRow, sdrLp);

        LinearLayout sileroContentBox = new LinearLayout(activity);
        sileroContentBox.setOrientation(LinearLayout.VERTICAL);
        sileroCard.addView(sileroContentBox);
        list.addView(sileroCard, cardMarginLp(activity));

        // 2b. Built-in Sherpa-ONNX offline voices catalog (download/select/audition/delete, +0 MB APK size)
        LinearLayout builtinCard = ModUiStyle.card(activity);
        TextView biTitle = new TextView(activity);
        biTitle.setText(I18n.tr(
                "Встроенные офлайн-голоса (Sherpa-ONNX)",
                "Built-in offline voices (Sherpa-ONNX)",
                "Voces sin conexión integradas (Sherpa-ONNX)"));
        biTitle.setTextColor(accent);
        biTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        biTitle.setTypeface(Typeface.DEFAULT_BOLD);
        builtinCard.addView(biTitle);

        TextView biSub = new TextView(activity);
        biSub.setText(I18n.tr(
                "Работают без MyTTS и без интернета на встроенном движке Sherpa-ONNX + eSpeak-NG. Компактные INT8-модели (~20 МБ) скачиваются с официального GitHub k2-fsa/sherpa-onnx.",
                "Runs completely offline inside SwiftKey via Sherpa-ONNX + eSpeak-NG with zero extra apps. Compact INT8 models (~20 MB) download from official k2-fsa/sherpa-onnx GitHub Releases.",
                "Funciona sin conexión dentro de SwiftKey vía Sherpa-ONNX + eSpeak-NG. Modelos INT8 (~20 MB) desde GitHub oficial k2-fsa/sherpa-onnx."));
        biSub.setTextColor(secondaryText);
        biSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams bisLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bisLp.topMargin = dp(activity, 3);
        bisLp.bottomMargin = dp(activity, 8);
        builtinCard.addView(biSub, bisLp);

        LinearLayout dlProgressRow = new LinearLayout(activity);
        dlProgressRow.setOrientation(LinearLayout.HORIZONTAL);
        dlProgressRow.setGravity(Gravity.CENTER_VERTICAL);
        dlProgressRow.setVisibility(View.GONE);
        dlProgressRow.setPadding(dp(activity, 10), dp(activity, 8), dp(activity, 10), dp(activity, 8));
        dlProgressRow.setBackground(ModUiStyle.roundedRect(
                ModUiStyle.pageBgColor(activity), dp(activity, 10), dp(activity, 1), accent));
        TextView dlStatusTv = new TextView(activity);
        dlStatusTv.setTextColor(primaryText);
        dlStatusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        dlProgressRow.addView(dlStatusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView dlCancelTv = new TextView(activity);
        dlCancelTv.setText(I18n.tr("Отмена", "Cancel", "Cancelar"));
        dlCancelTv.setTextColor(accent);
        dlCancelTv.setTypeface(Typeface.DEFAULT_BOLD);
        dlCancelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        dlCancelTv.setPadding(dp(activity, 8), dp(activity, 4), dp(activity, 4), dp(activity, 4));
        dlCancelTv.setOnClickListener(v -> SherpaTtsEngine.cancelDownload());
        dlProgressRow.addView(dlCancelTv);
        LinearLayout.LayoutParams dprLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dprLp.bottomMargin = dp(activity, 8);
        builtinCard.addView(dlProgressRow, dprLp);

        LinearLayout builtinVoicesBox = new LinearLayout(activity);
        builtinVoicesBox.setOrientation(LinearLayout.VERTICAL);
        builtinCard.addView(builtinVoicesBox);
        list.addView(builtinCard, cardMarginLp(activity));

        // 3. Voice selector card
        LinearLayout voiceCard = ModUiStyle.card(activity);
        TextView voiceTitle = new TextView(activity);
        voiceTitle.setText(I18n.tr("Голос", "Voice", "Voz"));
        voiceTitle.setTextColor(accent);
        voiceTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        voiceTitle.setTypeface(Typeface.DEFAULT_BOLD);
        voiceCard.addView(voiceTitle);

        TextView currentVoiceView = new TextView(activity);
        currentVoiceView.setTextColor(primaryText);
        currentVoiceView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        currentVoiceView.setTypeface(Typeface.DEFAULT_BOLD);
        currentVoiceView.setSingleLine(true);
        currentVoiceView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams cvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cvLp.topMargin = dp(activity, 6);
        cvLp.bottomMargin = dp(activity, 3);
        voiceCard.addView(currentVoiceView, cvLp);

        TextView voiceCountView = new TextView(activity);
        voiceCountView.setTextColor(secondaryText);
        voiceCountView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        voiceCountView.setSingleLine(true);
        voiceCountView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vcLp.bottomMargin = dp(activity, 10);
        voiceCard.addView(voiceCountView, vcLp);

        Button pickVoiceBtn = new Button(activity);
        pickVoiceBtn.setText(I18n.tr("Выбрать голос из списка", "Choose voice", "Elegir voz"));
        configureBtn(pickVoiceBtn, 13.5f);
        ModUiStyle.styleSecondaryButton(pickVoiceBtn, activity, 12, ModUiIcons.Icon.SPEAKER);
        pickVoiceBtn.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        voiceCard.addView(pickVoiceBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH));
        list.addView(voiceCard, cardMarginLp(activity));

        // 4. Optional MyTTS companion card if installed
        if (TtsBridge.isMyTtsInstalled(activity)) {
            LinearLayout myTtsCard = ModUiStyle.card(activity);
            TextView mtTitle = new TextView(activity);
            mtTitle.setText("MyTTS");
            mtTitle.setTextColor(accent);
            mtTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            mtTitle.setTypeface(Typeface.DEFAULT_BOLD);
            myTtsCard.addView(mtTitle);

            TextView mtSub = new TextView(activity);
            mtSub.setText(I18n.tr(
                    "Загрузка нейросетевых моделей и словарь ударений MyTTS.",
                    "Download neural models and edit the MyTTS stress dictionary.",
                    "Descarga modelos neuronales y edita acentos en MyTTS."));
            mtSub.setTextColor(secondaryText);
            mtSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            LinearLayout.LayoutParams msLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            msLp.topMargin = dp(activity, 3);
            msLp.bottomMargin = dp(activity, 10);
            myTtsCard.addView(mtSub, msLp);

            LinearLayout mtBtns = new LinearLayout(activity);
            mtBtns.setOrientation(LinearLayout.HORIZONTAL);
            Button openMyTts = new Button(activity);
            openMyTts.setText(I18n.tr("Модели MyTTS", "MyTTS models", "Modelos MyTTS"));
            configureBtn(openMyTts, 13f);
            ModUiStyle.styleSecondaryButton(openMyTts, activity, 12);
            openMyTts.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
            openMyTts.setOnClickListener(v -> TtsBridge.openMyTtsApp(activity));

            Button stressBtn = new Button(activity);
            stressBtn.setText(I18n.tr("Ударения", "Stresses", "Acentos"));
            configureBtn(stressBtn, 13f);
            ModUiStyle.styleSecondaryButton(stressBtn, activity, 12);
            stressBtn.setPadding(dp(activity, 10), 0, dp(activity, 10), 0);
            stressBtn.setOnClickListener(v -> showAddStressWordDialog(activity));

            LinearLayout.LayoutParams m1 = new LinearLayout.LayoutParams(0, btnH, 1f);
            m1.setMarginEnd(dp(activity, 8));
            LinearLayout.LayoutParams m2 = new LinearLayout.LayoutParams(0, btnH, 1f);
            mtBtns.addView(openMyTts, m1);
            mtBtns.addView(stressBtn, m2);
            myTtsCard.addView(mtBtns);
            list.addView(myTtsCard, cardMarginLp(activity));
        }

        final List<TtsBridge.VoiceEntry> cachedVoices = new ArrayList<>();
        final Runnable[] refreshUi = new Runnable[1];

        Runnable reloadVoices = () -> {
            if (TtsBridge.shouldUseBuiltinSilero(activity)) {
                cachedVoices.clear();
                SileroTtsEngine.Speaker spk = SileroTtsEngine.resolveActiveSpeaker();
                boolean installed = SileroTtsEngine.isInstalled(activity);
                currentVoiceView.setText(installed
                        ? "RuVoice · " + spk.displayName()
                        : I18n.tr("Пакет RuVoice (Silero v5) не скачан",
                                "RuVoice (Silero v5) pack not downloaded",
                                "Paquete RuVoice (Silero v5) no descargado"));
                voiceCountView.setText(installed
                        ? I18n.tr("5 голосов Silero v5 (48 кГц) · выбор выше",
                                "5 Silero v5 voices (48 kHz) · select above",
                                "5 voces Silero v5 (48 kHz) · elige arriba")
                        : I18n.tr("Нажмите «Скачать RuVoice» в карточке выше (~96 МБ)",
                                "Tap Download RuVoice in the card above (~96 MB)",
                                "Pulsa Descargar RuVoice arriba (~96 MB)"));
                pickVoiceBtn.setVisibility(View.GONE);
                return;
            }
            if (TtsBridge.shouldUseBuiltinSherpa(activity)) {
                cachedVoices.clear();
                SherpaTtsEngine.VoiceModel activeVm = SherpaTtsEngine.resolveActiveVoice(activity);
                currentVoiceView.setText(activeVm != null
                        ? activeVm.displayName()
                        : I18n.tr("Встроенный голос не скачан", "No built-in voice downloaded", "Sin voz integrada"));
                int count = SherpaTtsEngine.listInstalledModels(activity).size();
                voiceCountView.setText(count > 0
                        ? I18n.tr("Установлено встроенных голосов: " + count + " (выбор выше)",
                                "Installed built-in voices: " + count + " (select above)",
                                "Voces integradas instaladas: " + count)
                        : I18n.tr("Нажмите «Скачать» в списке голосов выше (~20 МБ)",
                                "Tap Download on any voice above (~20 MB)",
                                "Pulsa Descargar en cualquier voz arriba (~20 MB)"));
                pickVoiceBtn.setVisibility(View.GONE);
                return;
            }
            pickVoiceBtn.setVisibility(View.VISIBLE);
            if (TtsBridge.isMyTtsActiveEngine(activity)) {
                cachedVoices.clear();
                currentVoiceView.setText(I18n.tr(
                        "Активный режим MyTTS",
                        "Active MyTTS mode",
                        "Modo activo de MyTTS"));
                voiceCountView.setText(I18n.tr(
                        "PocketTTS, Kokoro, Matcha, Silero, MOSS",
                        "PocketTTS, Kokoro, Matcha, Silero, MOSS",
                        "PocketTTS, Kokoro, Matcha, Silero, MOSS"));
                pickVoiceBtn.setText(I18n.tr(
                        "Выбрать голос / режим MyTTS",
                        "Pick MyTTS voice / mode",
                        "Elegir voz / modo MyTTS"));
                return;
            }
            pickVoiceBtn.setText(I18n.tr("Выбрать голос из списка", "Choose voice", "Elegir voz"));
            voiceCountView.setText(I18n.tr("Загрузка голосов движка…", "Loading engine voices…", "Cargando voces…"));
            TtsBridge.loadAvailableVoices(activity, voices -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                cachedVoices.clear();
                cachedVoices.addAll(voices);
                String selected = prefs.getString(ModSettings.TTS_VOICE_NAME, ModSettings.TTS_VOICE_NAME_DEFAULT);
                String resolvedLabel = I18n.tr("По умолчанию движка", "Engine default", "Predeterminada del motor");
                if (selected != null && !selected.isEmpty()) {
                    resolvedLabel = selected;
                    for (TtsBridge.VoiceEntry v : cachedVoices) {
                        if (selected.equals(v.name)) {
                            resolvedLabel = v.displayName;
                            break;
                        }
                    }
                }
                currentVoiceView.setText(resolvedLabel);
                if (cachedVoices.isEmpty()) {
                    voiceCountView.setText(I18n.tr(
                            "Движок использует свой голос по умолчанию",
                            "Engine uses its built-in default voice",
                            "El motor usa su voz predeterminada"));
                } else {
                    int offlineCount = 0;
                    for (TtsBridge.VoiceEntry v : cachedVoices) {
                        if (v.offline) offlineCount++;
                    }
                    voiceCountView.setText(I18n.tr(
                            "Доступно голосов: " + cachedVoices.size() + " (офлайн: " + offlineCount + ")",
                            "Available voices: " + cachedVoices.size() + " (offline: " + offlineCount + ")",
                            "Voces disponibles: " + cachedVoices.size() + " (sin red: " + offlineCount + ")"));
                }
            });
        };

        List<TtsBridge.EngineEntry> installedEngines = TtsBridge.listInstalledEngines(activity);
        final Runnable[] refreshSileroCard = new Runnable[1];
        refreshSileroCard[0] = () -> {
            sileroContentBox.removeAllViews();
            boolean installed = SileroTtsEngine.isInstalled(activity);
            boolean busyDl = SileroTtsEngine.isDownloading();
            boolean sileroActive = TtsBridge.shouldUseBuiltinSilero(activity);
            boolean dark = ModUiStyle.isDark(activity);

            if (installed) {
                sileroBadge.setText(I18n.tr("Установлено", "Installed", "Instalado"));
                sileroBadge.setTextColor(dark ? Color.parseColor("#A7F3D0") : Color.parseColor("#065F46"));
                sileroBadge.setBackground(ModUiStyle.roundedRect(
                        dark ? Color.parseColor("#133829") : Color.parseColor("#D1FAE5"), dp(activity, 99), 0, 0));

                String selectedSpeaker = prefs.getString(
                        ModSettings.TTS_SILERO_SPEAKER_ID, ModSettings.TTS_SILERO_SPEAKER_ID_DEFAULT);
                for (SileroTtsEngine.Speaker spk : SileroTtsEngine.SPEAKERS) {
                    boolean active = sileroActive && spk.id.equals(selectedSpeaker);
                    int rowBg = active ? accent : (dark ? Color.parseColor("#232836") : Color.parseColor("#F3F6FC"));
                    int rowStroke = active ? accent : stroke;
                    int rowFg = active ? ModUiStyle.onColor(accent) : primaryText;

                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 10), dp(activity, 8));
                    row.setBackground(ModUiStyle.roundedRect(rowBg, dp(activity, 12), dp(activity, 1), rowStroke));

                    TextView nameTv = new TextView(activity);
                    nameTv.setText((active ? "✓  " : "") + spk.displayName());
                    nameTv.setTextColor(rowFg);
                    nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                    nameTv.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                    nameTv.setSingleLine(true);
                    nameTv.setEllipsize(TextUtils.TruncateAt.END);
                    row.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    row.setOnClickListener(v -> {
                        prefs.edit()
                                .putString(ModSettings.TTS_SILERO_SPEAKER_ID, spk.id)
                                .putString(ModSettings.TTS_ENGINE, TtsBridge.ENGINE_BUILTIN_SILERO)
                                .apply();
                        refreshUi[0].run();
                    });

                    TextView playBtn = new TextView(activity);
                    playBtn.setText("▶");
                    playBtn.setGravity(Gravity.CENTER);
                    playBtn.setTextColor(rowFg);
                    playBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    playBtn.setBackground(ModUiStyle.roundedRect(
                            active ? 0x26000000 : (dark ? 0xFF282F40 : 0xFFE8EEF8),
                            dp(activity, 10), 0, 0));
                    playBtn.setOnClickListener(v -> {
                        prefs.edit()
                                .putString(ModSettings.TTS_SILERO_SPEAKER_ID, spk.id)
                                .putString(ModSettings.TTS_ENGINE, TtsBridge.ENGINE_BUILTIN_SILERO)
                                .apply();
                        refreshUi[0].run();
                        String sample = (sampleInput.getText() != null && sampleInput.getText().length() > 0)
                                ? sampleInput.getText().toString()
                                : "Привет! Это встроенный голос RuVoice на базе Silero v5.";
                        TtsBridge.speakText(activity, sample);
                    });
                    LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36));
                    pLp.setMarginStart(dp(activity, 6));
                    row.addView(playBtn, pLp);

                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 48));
                    rLp.topMargin = dp(activity, 6);
                    sileroContentBox.addView(row, rLp);
                }

                Button delPackBtn = new Button(activity);
                delPackBtn.setText(I18n.tr("Удалить пакет RuVoice (~96 МБ)", "Delete RuVoice pack (~96 MB)", "Eliminar paquete RuVoice"));
                configureBtn(delPackBtn, 12.5f);
                ModUiStyle.styleSecondaryButton(delPackBtn, activity, 12);
                delPackBtn.setOnClickListener(v -> {
                    SileroTtsEngine.deletePack(activity);
                    Toast.makeText(activity, I18n.tr("Пакет RuVoice удалён", "RuVoice pack deleted", "Paquete eliminado"), Toast.LENGTH_SHORT).show();
                    refreshUi[0].run();
                });
                LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 42));
                delLp.topMargin = dp(activity, 8);
                sileroContentBox.addView(delPackBtn, delLp);
            } else {
                sileroBadge.setText(I18n.tr("Не скачан", "Not installed", "No instalado"));
                sileroBadge.setTextColor(secondaryText);
                sileroBadge.setBackground(ModUiStyle.roundedRect(
                        dark ? Color.parseColor("#2A2F3D") : Color.parseColor("#E5E7EB"), dp(activity, 99), 0, 0));

                Button dlPackBtn = new Button(activity);
                dlPackBtn.setText(busyDl
                        ? I18n.tr("Загрузка RuVoice (Silero v5)…", "Downloading RuVoice (Silero v5)…", "Descargando…")
                        : I18n.tr("Скачать RuVoice · Silero v5 (~96 МБ)", "Download RuVoice · Silero v5 (~96 MB)", "Descargar RuVoice (~96 MB)"));
                configureBtn(dlPackBtn, 13.5f);
                ModUiStyle.stylePrimaryButton(dlPackBtn, activity, 12, ModUiIcons.Icon.SPEAKER);
                dlPackBtn.setEnabled(!busyDl);
                dlPackBtn.setAlpha(busyDl ? 0.6f : 1f);
                dlPackBtn.setOnClickListener(v -> {
                    if (SileroTtsEngine.isDownloading()) return;
                    sileroDlRow.setVisibility(View.VISIBLE);
                    sileroDlStatus.setText(I18n.tr("Подготовка загрузки RuVoice…", "Preparing RuVoice download…", "Preparando…"));
                    SileroTtsEngine.downloadPack(activity, new SherpaTtsEngine.DownloadListener() {
                        @Override
                        public void onProgress(String statusText) {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            sileroDlRow.setVisibility(View.VISIBLE);
                            sileroDlStatus.setText(statusText);
                        }

                        @Override
                        public void onFinished(boolean success, String message) {
                            if (activity.isFinishing() || activity.isDestroyed()) return;
                            sileroDlRow.setVisibility(View.GONE);
                            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
                            refreshUi[0].run();
                        }
                    });
                    refreshSileroCard[0].run();
                });
                sileroContentBox.addView(dlPackBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH));
            }
        };

        final Runnable[] refreshBuiltinVoices = new Runnable[1];
        refreshBuiltinVoices[0] = () -> {
            builtinVoicesBox.removeAllViews();
            String selectedId = prefs.getString(
                    ModSettings.TTS_BUILTIN_VOICE_ID, ModSettings.TTS_BUILTIN_VOICE_ID_DEFAULT);
            boolean builtinActive = TtsBridge.shouldUseBuiltinSherpa(activity);
            boolean busyDl = SherpaTtsEngine.isDownloading();

            for (SherpaTtsEngine.VoiceModel vm : SherpaTtsEngine.CATALOG) {
                boolean installed = SherpaTtsEngine.isVoiceInstalled(activity, vm.id);
                boolean active = builtinActive && installed && vm.id.equals(selectedId);
                boolean dark = ModUiStyle.isDark(activity);
                int rowBg = active ? accent : (dark ? Color.parseColor("#232836") : Color.parseColor("#F3F6FC"));
                int rowStroke = active ? accent : stroke;
                int rowFg = active ? ModUiStyle.onColor(accent) : primaryText;
                int rowSubFg = active
                        ? ((ModUiStyle.onColor(accent) & 0x00FFFFFF) | 0xCC000000)
                        : secondaryText;

                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(activity, 12), dp(activity, 8), dp(activity, 10), dp(activity, 8));
                row.setBackground(ModUiStyle.roundedRect(rowBg, dp(activity, 12), dp(activity, 1), rowStroke));

                LinearLayout col = new LinearLayout(activity);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView t = new TextView(activity);
                t.setText((active ? "✓  " : "") + vm.displayName());
                t.setTextColor(rowFg);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                t.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                t.setSingleLine(true);
                t.setEllipsize(TextUtils.TruncateAt.END);
                col.addView(t);

                TextView sub = new TextView(activity);
                sub.setText(installed
                        ? I18n.tr("Установлен · офлайн (Piper VITS FP16)",
                                "Installed · offline (Piper VITS FP16)",
                                "Instalada · sin conexión (Piper VITS FP16)")
                        : I18n.tr("Не скачан · ~" + vm.approxMb + " МБ (GitHub sherpa-onnx)",
                                "Not downloaded · ~" + vm.approxMb + " MB (GitHub sherpa-onnx)",
                                "No descargada · ~" + vm.approxMb + " MB"));
                sub.setTextColor(rowSubFg);
                sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                sub.setSingleLine(true);
                sub.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                sLp.topMargin = dp(activity, 2);
                col.addView(sub, sLp);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                if (installed) {
                    row.setOnClickListener(v -> {
                        prefs.edit()
                                .putString(ModSettings.TTS_BUILTIN_VOICE_ID, vm.id)
                                .putString(ModSettings.TTS_ENGINE, TtsBridge.ENGINE_BUILTIN_SHERPA)
                                .apply();
                        refreshUi[0].run();
                    });

                    TextView playBtn = new TextView(activity);
                    playBtn.setText("▶");
                    playBtn.setGravity(Gravity.CENTER);
                    playBtn.setTextColor(rowFg);
                    playBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                    playBtn.setBackground(ModUiStyle.roundedRect(
                            active ? 0x26000000 : (dark ? 0xFF282F40 : 0xFFE8EEF8),
                            dp(activity, 10), 0, 0));
                    playBtn.setOnClickListener(v -> {
                        prefs.edit()
                                .putString(ModSettings.TTS_BUILTIN_VOICE_ID, vm.id)
                                .putString(ModSettings.TTS_ENGINE, TtsBridge.ENGINE_BUILTIN_SHERPA)
                                .apply();
                        refreshUi[0].run();
                        String sample = "en".equals(vm.lang)
                                ? "Hello! This is an offline neural voice inside SwiftKey Reborn."
                                : ("uk".equals(vm.lang)
                                        ? "Привіт! Це вбудований офлайн голос у SwiftKey Reborn."
                                        : (sampleInput.getText() != null && sampleInput.getText().length() > 0
                                                ? sampleInput.getText().toString()
                                                : "Привет! Это встроенный офлайн голос в SwiftKey Reborn."));
                        TtsBridge.speakText(activity, sample);
                    });
                    LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36));
                    pLp.setMarginStart(dp(activity, 6));
                    row.addView(playBtn, pLp);

                    TextView delBtn = new TextView(activity);
                    delBtn.setText("✕");
                    delBtn.setGravity(Gravity.CENTER);
                    delBtn.setTextColor(rowFg);
                    delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                    delBtn.setBackground(ModUiStyle.roundedRect(
                            active ? 0x26000000 : (dark ? 0xFF33262B : 0xFFFCE8EC),
                            dp(activity, 10), 0, 0));
                    delBtn.setOnClickListener(v -> {
                        SherpaTtsEngine.deleteVoice(activity, vm.id);
                        Toast.makeText(activity, I18n.tr(
                                "Голос удалён: " + vm.displayName(),
                                "Voice deleted: " + vm.displayName(),
                                "Voz eliminada: " + vm.displayName()), Toast.LENGTH_SHORT).show();
                        refreshUi[0].run();
                    });
                    LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dp(activity, 36), dp(activity, 36));
                    dLp.setMarginStart(dp(activity, 6));
                    row.addView(delBtn, dLp);
                } else {
                    TextView dlBtn = new TextView(activity);
                    boolean isThisDl = busyDl && vm.id.equals(SherpaTtsEngine.activeDownloadVoiceId());
                    dlBtn.setText(isThisDl
                            ? I18n.tr("Загрузка…", "Loading…", "Cargando…")
                            : I18n.tr("Скачать", "Download", "Descargar"));
                    dlBtn.setGravity(Gravity.CENTER);
                    dlBtn.setTextColor(ModUiStyle.onColor(accent));
                    dlBtn.setTypeface(Typeface.DEFAULT_BOLD);
                    dlBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                    dlBtn.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
                    dlBtn.setBackground(ModUiStyle.roundedRect(accent, dp(activity, 10), 0, 0));
                    dlBtn.setAlpha(busyDl && !isThisDl ? 0.5f : 1f);
                    dlBtn.setOnClickListener(v -> {
                        if (SherpaTtsEngine.isDownloading()) return;
                        dlProgressRow.setVisibility(View.VISIBLE);
                        dlStatusTv.setText(I18n.tr("Подготовка загрузки…", "Preparing download…", "Preparando…"));
                        SherpaTtsEngine.downloadVoice(activity, vm, new SherpaTtsEngine.DownloadListener() {
                            @Override
                            public void onProgress(String statusText) {
                                if (activity.isFinishing() || activity.isDestroyed()) return;
                                dlProgressRow.setVisibility(View.VISIBLE);
                                dlStatusTv.setText(statusText);
                            }

                            @Override
                            public void onFinished(boolean success, String message) {
                                if (activity.isFinishing() || activity.isDestroyed()) return;
                                dlProgressRow.setVisibility(View.GONE);
                                Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
                                refreshUi[0].run();
                            }
                        });
                        refreshBuiltinVoices[0].run();
                    });
                    LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 36));
                    dlLp.setMarginStart(dp(activity, 8));
                    row.addView(dlBtn, dlLp);
                }

                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 58));
                rLp.topMargin = dp(activity, 6);
                builtinVoicesBox.addView(row, rLp);
            }

            // Bulk delete button for all installed offline TTS packs (Silero RuVoice + Sherpa-ONNX voices)
            List<SherpaTtsEngine.VoiceModel> installedSherpa = SherpaTtsEngine.listInstalledModels(activity);
            boolean hasSilero = SileroTtsEngine.isInstalled(activity);
            int totalTtsPacks = installedSherpa.size() + (hasSilero ? 1 : 0);
            if (totalTtsPacks > 0) {
                long totalBytes = hasSilero ? SileroTtsEngine.installedSizeBytes(activity) : 0L;
                for (SherpaTtsEngine.VoiceModel m : installedSherpa) {
                    totalBytes += SherpaTtsEngine.installedVoiceSizeBytes(activity, m.id);
                }
                long totalMb = Math.max(1L, Math.round(totalBytes / 1048576.0));
                Button bulkDelBtn = new Button(activity);
                bulkDelBtn.setText(I18n.tr(
                        "Массовое удаление пакетов (" + totalTtsPacks + " · ~" + totalMb + " МБ)",
                        "Bulk delete voice packs (" + totalTtsPacks + " · ~" + totalMb + " MB)",
                        "Eliminar paquetes (" + totalTtsPacks + " · ~" + totalMb + " MB)"));
                configureBtn(bulkDelBtn, 12.5f);
                ModUiStyle.styleSecondaryButton(bulkDelBtn, activity, 12, ModUiIcons.Icon.TRASH);
                bulkDelBtn.setEnabled(!busyDl && !SileroTtsEngine.isDownloading());
                bulkDelBtn.setOnClickListener(v -> showBulkDeleteTtsPacksDialog(activity, prefs, refreshUi[0]));
                LinearLayout.LayoutParams bdLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 44));
                bdLp.topMargin = dp(activity, 10);
                builtinVoicesBox.addView(bulkDelBtn, bdLp);
            }
        };

        refreshUi[0] = () -> {
            engineListBox.removeAllViews();
            String currentMode = TtsBridge.normalizeEngineMode(
                    prefs.getString(ModSettings.TTS_ENGINE, ModSettings.TTS_ENGINE_DEFAULT));
            int installedBuiltinCount = SherpaTtsEngine.listInstalledModels(activity).size();
            SherpaTtsEngine.VoiceModel activeVm = SherpaTtsEngine.resolveActiveVoice(activity);
            boolean sileroInstalled = SileroTtsEngine.isInstalled(activity);
            SileroTtsEngine.Speaker activeSpk = SileroTtsEngine.resolveActiveSpeaker();

            addEngineOptionRow(activity, engineListBox,
                    I18n.tr("Встроенный RuVoice (Silero v5 · 48 кГц)",
                            "Built-in RuVoice (Silero v5 · 48 kHz)",
                            "RuVoice integrado (Silero v5 · 48 kHz)"),
                    sileroInstalled
                            ? I18n.tr("5 голосов офлайн · голос: " + activeSpk.displayName(),
                                    "5 offline voices · voice: " + activeSpk.displayName(),
                                    "5 voces · voz: " + activeSpk.displayName())
                            : I18n.tr("Скачайте пакет ниже (~96 МБ) — 5 студийных голосов",
                                    "Download pack below (~96 MB) — 5 studio Russian voices",
                                    "Descarga abajo (~96 MB) — 5 voces rusas"),
                    TtsBridge.ENGINE_BUILTIN_SILERO.equals(currentMode),
                    () -> selectEngine(prefs, TtsBridge.ENGINE_BUILTIN_SILERO, refreshUi[0]));

            addEngineOptionRow(activity, engineListBox,
                    I18n.tr("Встроенный офлайн-TTS (Sherpa-ONNX)",
                            "Built-in offline TTS (Sherpa-ONNX)",
                            "TTS sin conexión integrado (Sherpa-ONNX)"),
                    installedBuiltinCount > 0 && activeVm != null
                            ? I18n.tr("Без MyTTS · голос: " + activeVm.displayName(),
                                    "Zero external apps · voice: " + activeVm.displayName(),
                                    "Sin apps externas · voz: " + activeVm.displayName())
                            : I18n.tr("Скачайте голос ниже (~20 МБ) — работает без MyTTS",
                                    "Download a voice below (~20 MB) — no MyTTS needed",
                                    "Descarga una voz abajo (~20 MB)"),
                    TtsBridge.ENGINE_BUILTIN_SHERPA.equals(currentMode),
                    () -> selectEngine(prefs, TtsBridge.ENGINE_BUILTIN_SHERPA, refreshUi[0]));

            addEngineOptionRow(activity, engineListBox,
                    I18n.tr("Автовыбор", "Auto", "Auto"),
                    I18n.tr("RuVoice → Sherpa → MyTTS → системный",
                            "RuVoice → Sherpa → MyTTS → system TTS",
                            "RuVoice → Sherpa → MyTTS → sistema"),
                    TtsBridge.ENGINE_AUTO.equals(currentMode),
                    () -> selectEngine(prefs, TtsBridge.ENGINE_AUTO, refreshUi[0]));
            addEngineOptionRow(activity, engineListBox,
                    I18n.tr("Системный TTS", "System TTS", "TTS del sistema"),
                    I18n.tr("Движок Android по умолчанию", "Default Android speech engine", "Motor predeterminado de Android"),
                    TtsBridge.ENGINE_SYSTEM.equals(currentMode),
                    () -> selectEngine(prefs, TtsBridge.ENGINE_SYSTEM, refreshUi[0]));

            for (TtsBridge.EngineEntry eng : installedEngines) {
                boolean active = eng.packageName.equals(currentMode)
                        || (eng.isMyTts && TtsBridge.ENGINE_MYTTS.equals(currentMode));
                addEngineOptionRow(activity, engineListBox,
                        shortEngineTitle(eng),
                        eng.packageName,
                        active,
                        () -> selectEngine(prefs, eng.packageName, refreshUi[0]));
            }
            refreshSileroCard[0].run();
            refreshBuiltinVoices[0].run();
            reloadVoices.run();
            refreshScreenCard.run();
        };

        pickVoiceBtn.setOnClickListener(v -> {
            if (TtsBridge.isMyTtsActiveEngine(activity)) {
                TtsBridge.openMyTtsPickVoiceDialog(activity);
                return;
            }
            showM3VoicePickerDialog(
                    activity, prefs, cachedVoices,
                    sampleInput.getText() != null ? sampleInput.getText().toString() : "",
                    reloadVoices);
        });

        refreshUi[0].run();
        return refreshUi[0];
    }

    private static void showAddStressWordDialog(Activity activity) {
        int pageBg = ModUiStyle.pageBgColor(activity);
        int cardBg = ModUiStyle.cardBgColor(activity);
        int primaryText = ModUiStyle.primaryTextColor(activity);
        int secondaryText = ModUiStyle.secondaryTextColor(activity);
        int stroke = ModUiStyle.strokeColor(activity);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(pageBg);
        box.setPadding(dp(activity, 16), dp(activity, 14), dp(activity, 16), dp(activity, 12));

        TextView hint = new TextView(activity);
        hint.setText(I18n.tr(
                "Введите одно слово — MyTTS откроет диалог расстановки ударения («+» перед ударной гласной).",
                "Enter a single word — MyTTS will open its stress dialog («+» before the stressed vowel).",
                "Introduce una palabra y MyTTS abrirá su diálogo de acentuación."));
        hint.setTextColor(secondaryText);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        box.addView(hint);

        EditText wordInput = new EditText(activity);
        wordInput.setSingleLine(true);
        wordInput.setTextColor(primaryText);
        wordInput.setHintTextColor(secondaryText);
        wordInput.setHint(I18n.tr("Например: замок", "E.g.: zamok", "Ej.: zamok"));
        wordInput.setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10));
        wordInput.setBackground(ModUiStyle.roundedRect(cardBg, dp(activity, 12), dp(activity, 1), stroke));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(activity, 10);
        box.addView(wordInput, lp);

        new AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Добавить ударение (MyTTS)", "Add word stress (MyTTS)", "Añadir acento (MyTTS)"))
                .setView(box)
                .setPositiveButton(I18n.tr("Открыть MyTTS", "Open MyTTS", "Abrir MyTTS"), (d, w) -> {
                    String word = wordInput.getText() != null ? wordInput.getText().toString().trim() : "";
                    TtsBridge.openAddStress(activity, word);
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private static String shortEngineTitle(TtsBridge.EngineEntry eng) {
        if ("com.google.android.tts".equals(eng.packageName)) return "Google TTS";
        if (eng.isMyTts) return "MyTTS";
        return eng.label;
    }

    private static void showBulkDeleteTtsPacksDialog(Activity activity, SharedPreferences prefs, Runnable onChanged) {
        final List<String> ids = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        final List<Long> sizes = new ArrayList<>();
        final List<Boolean> actives = new ArrayList<>();

        String curEngine = TtsBridge.normalizeEngineMode(
                prefs.getString(ModSettings.TTS_ENGINE, ModSettings.TTS_ENGINE_DEFAULT));
        String curSherpaId = prefs.getString(
                ModSettings.TTS_BUILTIN_VOICE_ID, ModSettings.TTS_BUILTIN_VOICE_ID_DEFAULT);

        if (SileroTtsEngine.isInstalled(activity)) {
            ids.add("__silero__");
            names.add("RuVoice (Silero v5)");
            sizes.add(SileroTtsEngine.installedSizeBytes(activity));
            actives.add(TtsBridge.ENGINE_BUILTIN_SILERO.equals(curEngine));
        }
        for (SherpaTtsEngine.VoiceModel vm : SherpaTtsEngine.listInstalledModels(activity)) {
            ids.add(vm.id);
            names.add(vm.displayName());
            sizes.add(SherpaTtsEngine.installedVoiceSizeBytes(activity, vm.id));
            actives.add(TtsBridge.ENGINE_BUILTIN_SHERPA.equals(curEngine) && vm.id.equals(curSherpaId));
        }
        final int n = ids.size();
        if (n == 0) return;

        boolean hasInactive = false;
        for (boolean a : actives) {
            if (!a) {
                hasInactive = true;
                break;
            }
        }
        final boolean finalHasInactive = hasInactive;
        final CharSequence[] labels = new CharSequence[n];
        final boolean[] checked = new boolean[n];
        for (int i = 0; i < n; i++) {
            long mb = Math.max(1L, Math.round(sizes.get(i) / 1048576.0));
            String tag = actives.get(i) ? I18n.tr(" · активный", " · active", " · activo") : "";
            labels[i] = names.get(i) + " (~" + mb + " " + I18n.tr("МБ", "MB", "MB") + tag + ")";
            checked[i] = hasInactive && !actives.get(i);
        }

        final android.app.AlertDialog[] dialogRef = new android.app.AlertDialog[1];
        Runnable updateButtons = () -> {
            android.app.AlertDialog dlg = dialogRef[0];
            if (dlg == null) return;
            int selCount = 0;
            long selBytes = 0L;
            for (int i = 0; i < n; i++) {
                if (checked[i]) {
                    selCount++;
                    selBytes += sizes.get(i);
                }
            }
            Button pos = dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE);
            if (pos != null) {
                pos.setEnabled(selCount > 0);
                long mb = Math.max(1L, Math.round(selBytes / 1048576.0));
                pos.setText(selCount > 0
                        ? I18n.tr("Удалить (" + selCount + " · ~" + mb + " МБ)",
                                "Delete (" + selCount + " · ~" + mb + " MB)",
                                "Eliminar (" + selCount + " · ~" + mb + " MB)")
                        : I18n.tr("Удалить", "Delete", "Eliminar"));
            }
            Button neu = dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
            if (neu != null) {
                if (selCount == n) {
                    neu.setText(finalHasInactive
                            ? I18n.tr("Только лишние", "Unused only", "Solo sobrantes")
                            : I18n.tr("Снять все", "Unselect all", "Quitar todos"));
                } else {
                    neu.setText(I18n.tr("Выбрать все", "Select all", "Seleccionar todos"));
                }
            }
        };

        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(activity)
                .setTitle(I18n.tr("Массовое удаление голосов", "Bulk delete voice packs", "Eliminar paquetes de voz"))
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> {
                    checked[which] = isChecked;
                    updateButtons.run();
                })
                .setPositiveButton(I18n.tr("Удалить", "Delete", "Eliminar"), (d, w) -> {
                    int deletedCount = 0;
                    long freedBytes = 0L;
                    for (int i = 0; i < n; i++) {
                        if (!checked[i]) continue;
                        String id = ids.get(i);
                        boolean ok = "__silero__".equals(id)
                                ? SileroTtsEngine.deletePack(activity)
                                : SherpaTtsEngine.deleteVoice(activity, id);
                        if (ok) {
                            deletedCount++;
                            freedBytes += sizes.get(i);
                        }
                    }
                    long freedMb = Math.max(1L, Math.round(freedBytes / 1048576.0));
                    Toast.makeText(activity,
                            deletedCount > 0
                                    ? I18n.tr("Удалено пакетов: " + deletedCount + " (~" + freedMb + " МБ)",
                                            "Deleted packs: " + deletedCount + " (~" + freedMb + " MB)",
                                            "Paquetes eliminados: " + deletedCount + " (~" + freedMb + " MB)")
                                    : I18n.tr("Не удалось удалить выбранные пакеты",
                                            "Failed to delete selected packs",
                                            "No se pudieron eliminar"),
                            Toast.LENGTH_SHORT).show();
                    if (onChanged != null) onChanged.run();
                })
                .setNeutralButton(I18n.tr("Выбрать все", "Select all", "Seleccionar todos"), null)
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .create();
        dialogRef[0] = dialog;
        dialog.setOnShowListener(d -> {
            updateButtons.run();
            Button neu = dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL);
            if (neu != null) {
                neu.setOnClickListener(v -> {
                    int selCount = 0;
                    for (boolean c : checked) if (c) selCount++;
                    boolean selectAll = selCount < n;
                    android.widget.ListView lv = dialog.getListView();
                    for (int i = 0; i < n; i++) {
                        boolean next = selectAll ? true : (finalHasInactive && !actives.get(i));
                        checked[i] = next;
                        if (lv != null) lv.setItemChecked(i, next);
                    }
                    updateButtons.run();
                });
            }
        });
        dialog.show();
    }

    private static void selectEngine(SharedPreferences prefs, String engineValue, Runnable refreshUi) {
        prefs.edit()
                .putString(ModSettings.TTS_ENGINE, engineValue)
                .putString(ModSettings.TTS_VOICE_NAME, "")
                .apply();
        TtsBridge.shutdownAsync();
        refreshUi.run();
    }

    /** Uniform 2-line Material 3 engine option row (identical 56dp height for every row). */
    private static void addEngineOptionRow(Context ctx, LinearLayout parent, String title,
                                           String subtitle, boolean active, Runnable onClick) {
        int accent = ModUiStyle.accentColor(ctx);
        boolean dark = ModUiStyle.isDark(ctx);
        int bg = active ? accent : (dark ? Color.parseColor("#232836") : Color.parseColor("#F3F6FC"));
        int stroke = active ? accent : ModUiStyle.strokeColor(ctx);
        int fg = active ? ModUiStyle.onColor(accent) : ModUiStyle.primaryTextColor(ctx);
        int subFg = active
                ? ((ModUiStyle.onColor(accent) & 0x00FFFFFF) | 0xCC000000)
                : ModUiStyle.secondaryTextColor(ctx);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 14), dp(ctx, 9), dp(ctx, 14), dp(ctx, 9));
        row.setBackground(ModUiStyle.roundedRect(bg, dp(ctx, 12), dp(ctx, 1), stroke));
        row.setOnClickListener(v -> onClick.run());

        TextView t = new TextView(ctx);
        t.setText((active ? "✓  " : "") + title);
        t.setTextColor(fg);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        t.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t);

        TextView s = new TextView(ctx);
        s.setText(subtitle);
        s.setTextColor(subFg);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = dp(ctx, 2);
        row.addView(s, sLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 56));
        lp.topMargin = dp(ctx, 6);
        parent.addView(row, lp);
    }

    private static void showM3VoicePickerDialog(Activity activity, SharedPreferences prefs,
                                                List<TtsBridge.VoiceEntry> allVoices,
                                                String samplePhrase,
                                                Runnable onPicked) {
        if (allVoices.isEmpty()) {
            if (TtsBridge.isMyTtsInstalled(activity)) {
                TtsBridge.openMyTtsPickVoiceDialog(activity);
            } else {
                Toast.makeText(activity, I18n.tr(
                        "Этот движок не возвращает список голосов — используется голос по умолчанию.",
                        "This engine does not expose individual voices — using engine default.",
                        "Este motor no expone voces individuales."), Toast.LENGTH_SHORT).show();
            }
            return;
        }

        int pageBg = ModUiStyle.pageBgColor(activity);
        int primaryText = ModUiStyle.primaryTextColor(activity);
        int secondaryText = ModUiStyle.secondaryTextColor(activity);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pageBg);
        root.setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 14));

        TextView title = new TextView(activity);
        title.setText(I18n.tr("Выбор голоса", "Choose voice", "Elegir voz"));
        title.setTextColor(primaryText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        // Symmetric 4-chip filter bar: Все | RU | EN | Офлайн
        LinearLayout filterRow = new LinearLayout(activity);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        frLp.topMargin = dp(activity, 10);
        frLp.bottomMargin = dp(activity, 10);

        final int[] activeFilter = {FILTER_ALL};
        Button fAll = new Button(activity);
        Button fRu = new Button(activity);
        Button fEn = new Button(activity);
        Button fOff = new Button(activity);
        fAll.setText(I18n.tr("Все", "All", "Todas"));
        fRu.setText("RU");
        fEn.setText("EN");
        fOff.setText(I18n.tr("Офлайн", "Offline", "Offline"));
        Button[] chips = {fAll, fRu, fEn, fOff};
        int chipH = dp(activity, 38);
        for (int i = 0; i < chips.length; i++) {
            configureBtn(chips[i], 12f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, chipH, 1f);
            if (i < chips.length - 1) lp.setMarginEnd(dp(activity, 6));
            filterRow.addView(chips[i], lp);
        }
        root.addView(filterRow, frLp);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout listBox = new LinearLayout(activity);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        LinearLayout.LayoutParams scLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 350));
        scLp.bottomMargin = dp(activity, 12);
        root.addView(scroll, scLp);

        Button closeBtn = new Button(activity);
        closeBtn.setText(I18n.tr("Закрыть", "Close", "Cerrar"));
        configureBtn(closeBtn, 13.5f);
        ModUiStyle.styleSecondaryButton(closeBtn, activity, 12);
        closeBtn.setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
        root.addView(closeBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 46)));

        final AlertDialog[] dlgRef = new AlertDialog[1];
        final Runnable[] renderList = new Runnable[1];
        renderList[0] = () -> {
            for (int i = 0; i < chips.length; i++) {
                if (activeFilter[0] == i) ModUiStyle.stylePrimaryButton(chips[i], activity, 10);
                else ModUiStyle.styleSecondaryButton(chips[i], activity, 10);
                chips[i].setPadding(dp(activity, 4), 0, dp(activity, 4), 0);
            }

            listBox.removeAllViews();
            String currentVoice = prefs.getString(ModSettings.TTS_VOICE_NAME, ModSettings.TTS_VOICE_NAME_DEFAULT);

            addVoiceRow(activity, listBox,
                    I18n.tr("По умолчанию движка", "Engine default", "Predeterminada del motor"),
                    I18n.tr("Стандартный голос системы", "System / engine default voice", "Voz predeterminada"),
                    currentVoice == null || currentVoice.isEmpty(),
                    () -> {
                        prefs.edit().putString(ModSettings.TTS_VOICE_NAME, "").apply();
                        onPicked.run();
                        if (dlgRef[0] != null) dlgRef[0].dismiss();
                    },
                    () -> {
                        prefs.edit().putString(ModSettings.TTS_VOICE_NAME, "").apply();
                        TtsBridge.speakText(activity, samplePhrase.isEmpty() ? "Привет!" : samplePhrase);
                    });

            int shown = 0;
            for (TtsBridge.VoiceEntry v : allVoices) {
                if (activeFilter[0] == FILTER_RU && !"ru".equals(v.languageCode)) continue;
                if (activeFilter[0] == FILTER_EN && !"en".equals(v.languageCode)) continue;
                if (activeFilter[0] == FILTER_OFFLINE && !v.offline) continue;
                shown++;
                boolean active = v.name.equals(currentVoice);
                String meta = (v.offline ? I18n.tr("Офлайн", "Offline", "Sin red") : I18n.tr("Онлайн", "Online", "En línea"))
                        + (v.localeTag.isEmpty() ? "" : " · " + v.localeTag);
                addVoiceRow(activity, listBox, v.displayName, meta, active,
                        () -> {
                            prefs.edit().putString(ModSettings.TTS_VOICE_NAME, v.name).apply();
                            onPicked.run();
                            if (dlgRef[0] != null) dlgRef[0].dismiss();
                        },
                        () -> {
                            prefs.edit().putString(ModSettings.TTS_VOICE_NAME, v.name).apply();
                            onPicked.run();
                            TtsBridge.speakText(activity, samplePhrase.isEmpty() ? "Привет!" : samplePhrase);
                            renderList[0].run();
                        });
                if (shown >= 80) break;
            }
            if (shown == 0) {
                TextView empty = new TextView(activity);
                empty.setText(I18n.tr("Нет голосов по выбранному фильтру", "No voices match filter", "No hay voces con este filtro"));
                empty.setTextColor(secondaryText);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(dp(activity, 8), dp(activity, 18), dp(activity, 8), dp(activity, 18));
                listBox.addView(empty);
            }
        };

        fAll.setOnClickListener(v -> { activeFilter[0] = FILTER_ALL; renderList[0].run(); });
        fRu.setOnClickListener(v -> { activeFilter[0] = FILTER_RU; renderList[0].run(); });
        fEn.setOnClickListener(v -> { activeFilter[0] = FILTER_EN; renderList[0].run(); });
        fOff.setOnClickListener(v -> { activeFilter[0] = FILTER_OFFLINE; renderList[0].run(); });
        renderList[0].run();

        AlertDialog dlg = new AlertDialog.Builder(activity)
                .setView(root)
                .create();
        dlgRef[0] = dlg;
        closeBtn.setOnClickListener(v -> dlg.dismiss());
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    /** Uniform 2-line Material 3 voice row (identical 58dp height for default and named voices). */
    private static void addVoiceRow(Context ctx, LinearLayout parent, String title, String meta,
                                    boolean active, Runnable onSelect, Runnable onPreview) {
        int accent = ModUiStyle.accentColor(ctx);
        int bg = active ? accent : ModUiStyle.cardBgColor(ctx);
        int stroke = active ? accent : ModUiStyle.strokeColor(ctx);
        int fg = active ? ModUiStyle.onColor(accent) : ModUiStyle.primaryTextColor(ctx);
        int subFg = active
                ? ((ModUiStyle.onColor(accent) & 0x00FFFFFF) | 0xCC000000)
                : ModUiStyle.secondaryTextColor(ctx);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 13), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8));
        row.setBackground(ModUiStyle.roundedRect(bg, dp(ctx, 12), dp(ctx, 1), stroke));
        row.setOnClickListener(v -> onSelect.run());

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText((active ? "✓  " : "") + title);
        t.setTextColor(fg);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        t.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(t);

        TextView m = new TextView(ctx);
        m.setText(meta != null ? meta : "");
        m.setTextColor(subFg);
        m.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        m.setSingleLine(true);
        m.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(ctx, 2);
        textCol.addView(m, mLp);

        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView playBtn = new TextView(ctx);
        playBtn.setText("▶");
        playBtn.setGravity(Gravity.CENTER);
        playBtn.setTextColor(fg);
        playBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        playBtn.setBackground(ModUiStyle.roundedRect(
                active ? 0x26000000 : (ModUiStyle.isDark(ctx) ? 0xFF282F40 : 0xFFE8EEF8),
                dp(ctx, 10), 0, 0));
        playBtn.setOnClickListener(v -> onPreview.run());
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 38));
        pLp.setMarginStart(dp(ctx, 8));
        row.addView(playBtn, pLp);

        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 58));
        rLp.topMargin = dp(ctx, 6);
        parent.addView(row, rLp);
    }

    private interface BoolConsumer {
        void accept(boolean value);
    }

    private static void addSwitchRow(Context ctx, LinearLayout parent, String title, String subtitle,
                                     boolean initial, BoolConsumer onChanged) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(ModUiStyle.primaryTextColor(ctx));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        textCol.addView(t);

        TextView s = new TextView(ctx);
        s.setText(subtitle);
        s.setTextColor(ModUiStyle.secondaryTextColor(ctx));
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        textCol.addView(s);

        Switch sw = new Switch(ctx);
        sw.setChecked(initial);
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> onChanged.accept(isChecked));

        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        swLp.setMarginStart(dp(ctx, 8));
        row.addView(sw, swLp);

        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = dp(ctx, 10);
        parent.addView(row, rLp);
    }

    private static void configureBtn(Button b, float textSizeSp) {
        b.setSingleLine(true);
        b.setMaxLines(1);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp);
    }

    private static LinearLayout.LayoutParams cardMarginLp(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6));
        return lp;
    }

    private static int dp(Context ctx, int value) {
        return ModUiStyle.dp(ctx, value);
    }
}
