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
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiIcons;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Material 3 TTS controls cards (live tester, engine selector across all installed Android
 * TTS engines, searchable/filterable voice picker with instant audition, and optional MyTTS
 * helpers) embedded into {@code ModsSettingsScreen.buildTts()}.
 */
public final class TtsSettingsScreen {

    private static final int FILTER_ALL = 0;
    private static final int FILTER_RU = 1;
    private static final int FILTER_EN = 2;
    private static final int FILTER_OFFLINE = 3;

    private TtsSettingsScreen() {}

    /**
     * Populates the top cards (live tester, engine selector, voice selector) inside the M3 TTS screen.
     * Rate & pitch sliders are appended by {@code ModsSettingsScreen} right below so they reuse the
     * unified slider widget.
     */
    public static Runnable buildCards(Activity activity, LinearLayout list, SharedPreferences prefs) {
        int primaryText = ModUiStyle.primaryTextColor(activity);
        int secondaryText = ModUiStyle.secondaryTextColor(activity);
        int accent = ModUiStyle.accentColor(activity);
        int stroke = ModUiStyle.strokeColor(activity);
        int cardBg = ModUiStyle.cardBgColor(activity);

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
        configureBtn(speakBtn);
        ModUiStyle.stylePrimaryButton(speakBtn, activity, 12, ModUiIcons.Icon.SPEAKER);
        speakBtn.setOnClickListener(v -> {
            String text = sampleInput.getText() != null ? sampleInput.getText().toString() : "";
            TtsBridge.speakText(activity, text);
        });

        Button stopBtn = new Button(activity);
        stopBtn.setText(I18n.tr("Стоп", "Stop", "Parar"));
        configureBtn(stopBtn);
        ModUiStyle.styleSecondaryButton(stopBtn, activity, 12);
        stopBtn.setOnClickListener(v -> TtsBridge.stop());

        int btnH = dp(activity, 44);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(0, btnH, 1.4f);
        sbLp.setMarginEnd(dp(activity, 8));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(0, btnH, 0.9f);
        testBtns.addView(speakBtn, sbLp);
        testBtns.addView(stopBtn, stLp);
        testCard.addView(testBtns);
        list.addView(testCard, cardMarginLp(activity));

        // 2. Engine selector card (discovers ALL installed Android TTS engines dynamically)
        LinearLayout engineCard = ModUiStyle.card(activity);
        TextView engTitle = new TextView(activity);
        engTitle.setText(I18n.tr("Движок синтеза речи", "Speech engine", "Motor de síntesis"));
        engTitle.setTextColor(accent);
        engTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        engTitle.setTypeface(Typeface.DEFAULT_BOLD);
        engineCard.addView(engTitle);

        TextView engSub = new TextView(activity);
        engSub.setText(I18n.tr(
                "Работает с любым установленным TTS-движком системы — без привязки к стороннему приложению.",
                "Works with any installed system TTS engine — no external app required.",
                "Funciona con cualquier motor TTS instalado en el sistema."));
        engSub.setTextColor(secondaryText);
        engSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        esLp.topMargin = dp(activity, 3);
        esLp.bottomMargin = dp(activity, 10);
        engineCard.addView(engSub, esLp);

        LinearLayout engineListBox = new LinearLayout(activity);
        engineListBox.setOrientation(LinearLayout.VERTICAL);
        engineCard.addView(engineListBox);
        list.addView(engineCard, cardMarginLp(activity));

        // 3. Voice selector card (uses Android TextToSpeech.getVoices() inside M3 UI)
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
        LinearLayout.LayoutParams cvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cvLp.topMargin = dp(activity, 6);
        cvLp.bottomMargin = dp(activity, 4);
        voiceCard.addView(currentVoiceView, cvLp);

        TextView voiceCountView = new TextView(activity);
        voiceCountView.setTextColor(secondaryText);
        voiceCountView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        LinearLayout.LayoutParams vcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vcLp.bottomMargin = dp(activity, 10);
        voiceCard.addView(voiceCountView, vcLp);

        Button pickVoiceBtn = new Button(activity);
        pickVoiceBtn.setText(I18n.tr("Выбрать голос из списка", "Choose voice", "Elegir voz"));
        configureBtn(pickVoiceBtn);
        ModUiStyle.styleSecondaryButton(pickVoiceBtn, activity, 12, ModUiIcons.Icon.SPEAKER);
        voiceCard.addView(pickVoiceBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, btnH));
        list.addView(voiceCard, cardMarginLp(activity));

        // Optional MyTTS companion card if installed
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
                    "MyTTS установлен. Загрузка нейросетевых моделей и словарь ударений доступны ниже.",
                    "MyTTS is installed. Download neural models or edit its stress dictionary below.",
                    "MyTTS está instalado. Descarga modelos neuronales o edita acentos abajo."));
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
            configureBtn(openMyTts);
            ModUiStyle.styleSecondaryButton(openMyTts, activity, 12);
            openMyTts.setOnClickListener(v -> TtsBridge.openMyTtsApp(activity));

            Button stressBtn = new Button(activity);
            stressBtn.setText(I18n.tr("Ударения", "Stresses", "Acentos"));
            configureBtn(stressBtn);
            ModUiStyle.styleSecondaryButton(stressBtn, activity, 12);
            stressBtn.setOnClickListener(v -> TtsBridge.openAddStress(activity, ""));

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
            voiceCountView.setText(I18n.tr("Загрузка голосов движка…", "Loading engine voices…", "Cargando voces…"));
            TtsBridge.loadAvailableVoices(activity, voices -> {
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
                            "Движок использует свой голос по умолчанию.",
                            "Engine uses its built-in default voice.",
                            "El motor usa su voz predeterminada."));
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
        refreshUi[0] = () -> {
            engineListBox.removeAllViews();
            String currentMode = TtsBridge.normalizeEngineMode(
                    prefs.getString(ModSettings.TTS_ENGINE, ModSettings.TTS_ENGINE_DEFAULT));

            addEngineOptionRow(activity, engineListBox,
                    I18n.tr("Авто (MyTTS → Системный)", "Auto (MyTTS → System)", "Auto (MyTTS → Sistema)"),
                    TtsBridge.ENGINE_AUTO.equals(currentMode),
                    () -> selectEngine(prefs, TtsBridge.ENGINE_AUTO, refreshUi[0], reloadVoices));
            addEngineOptionRow(activity, engineListBox,
                    I18n.tr("Системный TTS по умолчанию", "System default TTS", "TTS predeterminado del sistema"),
                    TtsBridge.ENGINE_SYSTEM.equals(currentMode),
                    () -> selectEngine(prefs, TtsBridge.ENGINE_SYSTEM, refreshUi[0], reloadVoices));

            for (TtsBridge.EngineEntry eng : installedEngines) {
                boolean active = eng.packageName.equals(currentMode)
                        || (eng.isMyTts && TtsBridge.ENGINE_MYTTS.equals(currentMode));
                addEngineOptionRow(activity, engineListBox,
                        eng.label + " · " + eng.packageName,
                        active,
                        () -> selectEngine(prefs, eng.packageName, refreshUi[0], reloadVoices));
            }
            reloadVoices.run();
        };

        pickVoiceBtn.setOnClickListener(v -> showM3VoicePickerDialog(
                activity, prefs, cachedVoices,
                sampleInput.getText() != null ? sampleInput.getText().toString() : "",
                reloadVoices));

        refreshUi[0].run();
        return refreshUi[0];
    }

    private static void selectEngine(SharedPreferences prefs, String engineValue,
                                     Runnable refreshUi, Runnable reloadVoices) {
        prefs.edit()
                .putString(ModSettings.TTS_ENGINE, engineValue)
                .putString(ModSettings.TTS_VOICE_NAME, "")
                .apply();
        TtsBridge.shutdown();
        refreshUi.run();
    }

    private static void addEngineOptionRow(Context ctx, LinearLayout parent, String label,
                                           boolean active, Runnable onClick) {
        int accent = ModUiStyle.accentColor(ctx);
        boolean dark = ModUiStyle.isDark(ctx);
        int bg = active ? accent : (dark ? Color.parseColor("#232836") : Color.parseColor("#F3F6FC"));
        int stroke = active ? accent : ModUiStyle.strokeColor(ctx);
        int fg = active ? ModUiStyle.onColor(accent) : ModUiStyle.primaryTextColor(ctx);

        TextView row = new TextView(ctx);
        row.setText((active ? "✓  " : "") + label);
        row.setTextColor(fg);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        row.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        row.setSingleLine(true);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setPadding(dp(ctx, 13), dp(ctx, 10), dp(ctx, 13), dp(ctx, 10));
        row.setBackground(ModUiStyle.roundedRect(bg, dp(ctx, 12), dp(ctx, 1), stroke));
        row.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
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
        int cardBg = ModUiStyle.cardBgColor(activity);
        int primaryText = ModUiStyle.primaryTextColor(activity);
        int secondaryText = ModUiStyle.secondaryTextColor(activity);
        int accent = ModUiStyle.accentColor(activity);
        int stroke = ModUiStyle.strokeColor(activity);

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(pageBg);
        root.setPadding(dp(activity, 14), dp(activity, 14), dp(activity, 14), dp(activity, 12));

        TextView title = new TextView(activity);
        title.setText(I18n.tr("Выбор голоса", "Choose voice", "Elegir voz"));
        title.setTextColor(primaryText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        // Filter chips: All | RU | EN | Offline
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
        for (Button b : new Button[]{fAll, fRu, fEn, fOff}) {
            configureBtn(b);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        }
        int chipH = dp(activity, 36);
        for (int i = 0; i < 4; i++) {
            Button b = new Button[]{fAll, fRu, fEn, fOff}[i];
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, chipH, 1f);
            if (i < 3) lp.setMarginEnd(dp(activity, 6));
            filterRow.addView(b, lp);
        }
        root.addView(filterRow, frLp);

        ScrollView scroll = new ScrollView(activity);
        LinearLayout listBox = new LinearLayout(activity);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 340)));

        final AlertDialog[] dlgRef = new AlertDialog[1];
        final Runnable[] renderList = new Runnable[1];
        renderList[0] = () -> {
            Button[] chips = {fAll, fRu, fEn, fOff};
            for (int i = 0; i < chips.length; i++) {
                if (activeFilter[0] == i) ModUiStyle.stylePrimaryButton(chips[i], activity, 10);
                else ModUiStyle.styleSecondaryButton(chips[i], activity, 10);
                chips[i].setPadding(dp(activity, 4), 0, dp(activity, 4), 0);
            }

            listBox.removeAllViews();
            String currentVoice = prefs.getString(ModSettings.TTS_VOICE_NAME, ModSettings.TTS_VOICE_NAME_DEFAULT);

            addVoiceRow(activity, listBox,
                    I18n.tr("По умолчанию движка", "Engine default", "Predeterminada del motor"),
                    "", currentVoice == null || currentVoice.isEmpty(),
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
                .setNegativeButton(I18n.tr("Закрыть", "Close", "Cerrar"), null)
                .create();
        dlgRef[0] = dlg;
        dlg.show();
    }

    private static void addVoiceRow(Context ctx, LinearLayout parent, String title, String meta,
                                    boolean active, Runnable onSelect, Runnable onPreview) {
        int accent = ModUiStyle.accentColor(ctx);
        int bg = active ? accent : ModUiStyle.cardBgColor(ctx);
        int stroke = active ? accent : ModUiStyle.strokeColor(ctx);
        int fg = active ? ModUiStyle.onColor(accent) : ModUiStyle.primaryTextColor(ctx);
        int subFg = active ? ((ModUiStyle.onColor(accent) & 0x00FFFFFF) | 0xCC000000) : ModUiStyle.secondaryTextColor(ctx);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 12), dp(ctx, 9), dp(ctx, 8), dp(ctx, 9));
        row.setBackground(ModUiStyle.roundedRect(bg, dp(ctx, 12), dp(ctx, 1), stroke));
        row.setOnClickListener(v -> onSelect.run());

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText((active ? "✓ " : "") + title);
        t.setTextColor(fg);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        t.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(t);

        if (meta != null && !meta.isEmpty()) {
            TextView m = new TextView(ctx);
            m.setText(meta);
            m.setTextColor(subFg);
            m.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            m.setSingleLine(true);
            textCol.addView(m);
        }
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
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(dp(ctx, 36), dp(ctx, 36));
        pLp.setMarginStart(dp(ctx, 8));
        row.addView(playBtn, pLp);

        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.topMargin = dp(ctx, 6);
        parent.addView(row, rLp);
    }

    private static void configureBtn(Button b) {
        b.setSingleLine(true);
        b.setMaxLines(1);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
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
