package hooman.morphe.extension.swiftkey.gigaam;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.DisplayCutout;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModsSettingsScreen;
import app.morphe.extension.swiftkey.mods.theme.ThemeStudioScreen;

public final class GigaAmSettingsActivity extends Activity {
    private static final String ONNX_BASE_URL =
            "https://huggingface.co/Dmitriy-yiu/sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28/resolve/c31066d47cb52bca492b1f770c087fe95cdbe913/";
    private static final String[] ONNX_FILES = {
            "encoder.int8.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"
    };
    private static final String GGUF_URL =
            "https://huggingface.co/alesha-pro/GigaAM-Dev-GGUF/resolve/main/GigaAM-Dev-Q8_0.gguf";
    private static final String GGUF_FILE_NAME = "GigaAM-Dev-Q8_0.gguf";
    private static final String UK_BASE_URL =
            "https://huggingface.co/ElectroUndead/sherpa-onnx-gigaam-ukrainian-ctc-int8/resolve/main/";
    private static final String[] UK_FILES = {
            "model.int8.onnx", "tokens.txt"
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean downloading = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    private TextView statusView;
    private TextView ukStatusView;
    private CheckBox ukUseCheck;
    private CheckBox cbSharedFolder;
    private TextView sharedFolderHintView;
    private TextView cloudStatusView;
    private LinearLayout conflictBannerHost;
    private TextView progressText;
    private ProgressBar progressBar;
    private Button btnCloudKeys;
    private Button btnDeleteOnnx;
    private Button btnDeleteGguf;
    private Button btnDeleteUk;
    private Button btnMigratePrivate;
    private Button btnCloudLang;
    private Button btnDownloadOnnx;
    private Button btnDownloadGguf;
    private Button btnDownloadUk;
    private Button btnCancel;

    private static final String[][] CLOUD_LANGUAGES = {
            {"auto", "Автоопределение (Auto)", "Auto-detect (Auto)", "Detección automática (Auto)"},
            {"en", "English (en)", "English (en)", "English (en)"},
            {"ru", "Русский (ru)", "Russian (ru)", "Ruso (ru)"},
            {"es", "Español (es)", "Spanish (es)", "Español (es)"},
            {"de", "Deutsch (de)", "German (de)", "Alemán (de)"},
            {"fr", "Français (fr)", "French (fr)", "Francés (fr)"},
            {"uk", "Українська (uk)", "Ukrainian (uk)", "Ucraniano (uk)"},
            {"pl", "Polski (pl)", "Polish (pl)", "Polaco (pl)"},
            {"pt", "Português (pt)", "Portuguese (pt)", "Portugués (pt)"},
            {"it", "Italiano (it)", "Italian (it)", "Italiano (it)"},
            {"tr", "Türkçe (tr)", "Turkish (tr)", "Turco (tr)"}
    };

    private boolean maybeRouteModScreen() {
        Intent incoming = getIntent();
        String route = incoming != null ? incoming.getStringExtra("mod_screen") : null;
        if (route == null || route.isEmpty()) return false;
        Intent target = null;
        if ("mods".equals(route)) {
            target = ModsSettingsScreen.intent(this);
        } else if ("appearance".equals(route)) {
            target = ModsSettingsScreen.appearanceIntent(this);
        } else if ("typing".equals(route)) {
            target = ModsSettingsScreen.typingIntent(this);
        } else if ("backup".equals(route)) {
            target = ModsSettingsScreen.backupIntent(this);
        } else if ("theme_studio".equals(route)) {
            target = ThemeStudioScreen.intent(this);
        }
        if (target == null) return false;
        startActivity(target);
        finish();
        return true;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        setTheme(Build.VERSION.SDK_INT >= 29
                ? android.R.style.Theme_DeviceDefault_DayNight
                : android.R.style.Theme_DeviceDefault_Light);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(savedInstanceState);
        if (maybeRouteModScreen()) return;
        GigaAmVoiceConfig.init(this);
        String title = I18n.tr("Голосовой ввод GigaAM", "GigaAM voice input", "Dictado por voz GigaAM");
        setTitle(title);

        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density);
        int gap = (int) (10 * density);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, dp(8), pad, dp(24));
        scroll.addView(root);

        Toolbar toolbar = new Toolbar(this);
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.addView(toolbar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        outer.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        outer.setOnApplyWindowInsetsListener((view, insets) -> {
            int left = insets.getSystemWindowInsetLeft();
            int top = insets.getSystemWindowInsetTop();
            int right = insets.getSystemWindowInsetRight();
            int bottom = insets.getSystemWindowInsetBottom();
            if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                DisplayCutout cutout = insets.getDisplayCutout();
                left = Math.max(left, cutout.getSafeInsetLeft());
                top = Math.max(top, cutout.getSafeInsetTop());
                right = Math.max(right, cutout.getSafeInsetRight());
                bottom = Math.max(bottom, cutout.getSafeInsetBottom());
            }
            view.setPadding(left, top, right, 0);
            scroll.setPadding(0, 0, 0, bottom);
            return insets;
        });

        TextView header = new TextView(this);
        header.setText(I18n.tr("Движок голосового ввода в SwiftKey", "Voice input engine in SwiftKey", "Motor de dictado por voz de SwiftKey"));
        header.setTextSize(18f);
        root.addView(header);

        conflictBannerHost = new LinearLayout(this);
        conflictBannerHost.setOrientation(LinearLayout.VERTICAL);
        conflictBannerHost.setVisibility(View.GONE);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbLp.topMargin = dp(8);
        cbLp.bottomMargin = dp(4);
        root.addView(conflictBannerHost, cbLp);

        RadioGroup group = new RadioGroup(this);
        RadioButton rbGiga = new RadioButton(this);
        rbGiga.setId(1);
        rbGiga.setText("GigaAM v4 (ONNX, sherpa-onnx)");

        RadioButton rbGguf = new RadioButton(this);
        rbGguf.setId(2);
        rbGguf.setText("GigaAM-Dev (GGUF, transcribe.cpp)");

        RadioButton rbUk = new RadioButton(this);
        rbUk.setId(4);
        rbUk.setText(I18n.tr("GigaAM Ukrainian (ONNX CTC, только украинский)", "GigaAM Ukrainian (ONNX CTC, Ukrainian only)", "GigaAM Ukrainian (ONNX CTC, solo ucraniano)"));

        RadioButton rbDeepgram = new RadioButton(this);
        rbDeepgram.setId(5);
        rbDeepgram.setText("Deepgram Nova-3 (Cloud API)");

        RadioButton rbGroq = new RadioButton(this);
        rbGroq.setId(6);
        rbGroq.setText("Groq Whisper v3 Turbo (Cloud API)");

        RadioButton rbEleven = new RadioButton(this);
        rbEleven.setId(7);
        rbEleven.setText("ElevenLabs Scribe v2 (Cloud API)");

        RadioButton rbSys = new RadioButton(this);
        rbSys.setId(3);
        rbSys.setText(I18n.tr("Встроенный SwiftKey (Google / системный)", "SwiftKey built-in (Google / system)", "El de SwiftKey (Google / del sistema)"));

        group.addView(rbGiga);
        group.addView(rbGguf);
        group.addView(rbDeepgram);
        group.addView(rbGroq);
        group.addView(rbEleven);
        group.addView(rbSys);
        String cur = GigaAmVoiceConfig.getEngine(this);
        int checkedId = 1;
        if (GigaAmVoiceConfig.ENGINE_GGUF.equals(cur)) checkedId = 2;
        else if (GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(cur)) checkedId = -1;
        else if (GigaAmVoiceConfig.ENGINE_DEEPGRAM.equals(cur)) checkedId = 5;
        else if (GigaAmVoiceConfig.ENGINE_GROQ.equals(cur)) checkedId = 6;
        else if (GigaAmVoiceConfig.ENGINE_ELEVENLABS.equals(cur)) checkedId = 7;
        else if (GigaAmVoiceConfig.ENGINE_SYSTEM.equals(cur)) checkedId = 3;
        if (checkedId != -1) group.check(checkedId);
        TextView punctuation = new TextView(this);
        punctuation.setText(punctuationStatus(checkedId == -1 ? 4 : group.getCheckedRadioButtonId()));
        group.setOnCheckedChangeListener((g, id) -> {
                if (id == -1) return;
                punctuation.setText(punctuationStatus(id));
                String nextEngine;
                if (id == 2) nextEngine = GigaAmVoiceConfig.ENGINE_GGUF;
                else if (id == 5) nextEngine = GigaAmVoiceConfig.ENGINE_DEEPGRAM;
                else if (id == 6) nextEngine = GigaAmVoiceConfig.ENGINE_GROQ;
                else if (id == 7) nextEngine = GigaAmVoiceConfig.ENGINE_ELEVENLABS;
                else if (id == 3) nextEngine = GigaAmVoiceConfig.ENGINE_SYSTEM;
                else nextEngine = GigaAmVoiceConfig.ENGINE_GIGAAM;
                GigaAmVoiceConfig.setEngine(this, nextEngine);
                if (ukUseCheck != null && ukUseCheck.isChecked()) {
                    ukUseCheck.setChecked(false);
                }
                refreshStatus();
        });
        root.addView(group);
        root.addView(punctuation);

        TextView cloudHeader = new TextView(this);
        cloudHeader.setText(I18n.tr("Облачные провайдеры (API)", "Cloud providers (API)", "Proveedores en la nube (API)"));
        cloudHeader.setTextSize(16f);
        cloudHeader.setPadding(0, pad, 0, gap / 2);
        root.addView(cloudHeader);

        cloudStatusView = new TextView(this);
        cloudStatusView.setPadding(0, 0, 0, gap / 2);
        root.addView(cloudStatusView);

        LinearLayout.LayoutParams cloudBtnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 44));
        cloudBtnLp.topMargin = ModUiStyle.dp(this, 6);

        btnCloudKeys = new Button(this);
        btnCloudKeys.setText(I18n.tr(
                "API-ключи (Deepgram, Groq, ElevenLabs)",
                "API keys (Deepgram, Groq, ElevenLabs)",
                "Claves API (Deepgram, Groq, ElevenLabs)"));
        ModUiStyle.stylePrimaryButton(btnCloudKeys, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.SETTINGS);
        btnCloudKeys.setOnClickListener(v -> showCloudKeysDialog());
        root.addView(btnCloudKeys, cloudBtnLp);

        LinearLayout.LayoutParams cloudLangLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 44));
        cloudLangLp.topMargin = ModUiStyle.dp(this, 8);

        btnCloudLang = new Button(this);
        ModUiStyle.styleSecondaryButton(btnCloudLang, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.GLOBE);
        btnCloudLang.setOnClickListener(v -> showCloudLanguageDialog());
        root.addView(btnCloudLang, cloudLangLp);

        TextView modeHeader = new TextView(this);
        modeHeader.setText(I18n.tr("Режим диктовки", "Dictation mode", "Modo de dictado"));
        modeHeader.setTextSize(16f);
        modeHeader.setPadding(0, pad, 0, gap / 2);
        root.addView(modeHeader);

        RadioGroup modeGroup = new RadioGroup(this);
        RadioButton rbStream = new RadioButton(this);
        rbStream.setId(10);
        rbStream.setText(I18n.tr("Стриминг (по словам во время речи)", "Streaming (word by word as you speak)", "En directo (palabra a palabra mientras hablas)"));

        RadioButton rbOnStop = new RadioButton(this);
        rbOnStop.setId(11);
        rbOnStop.setText(I18n.tr("После остановки (нажал -> сказал -> нажал -> текст)", "After stopping (tap -> speak -> tap -> text)", "Al parar (pulsa -> habla -> pulsa -> texto)"));

        modeGroup.addView(rbStream);
        modeGroup.addView(rbOnStop);
        modeGroup.check(GigaAmVoiceConfig.isStreamingMode(this) ? 10 : 11);
        modeGroup.setOnCheckedChangeListener((g, id) ->
                GigaAmVoiceConfig.setDictationMode(
                        this,
                        id == 11 ? GigaAmVoiceConfig.MODE_ON_STOP : GigaAmVoiceConfig.MODE_STREAMING));
        root.addView(modeGroup);

        TextView silenceHeader = new TextView(this);
        silenceHeader.setText(I18n.tr("Когда выключать микрофон (в стриминге)", "When to turn the microphone off (streaming)", "Cuándo apagar el micrófono (en directo)"));
        silenceHeader.setTextSize(16f);
        silenceHeader.setPadding(0, pad, 0, gap / 2);
        root.addView(silenceHeader);

        RadioGroup silenceGroup = new RadioGroup(this);
        RadioButton rbNever = new RadioButton(this);
        rbNever.setId(20);
        rbNever.setText(I18n.tr("Только по нажатию (долгая диктовка)", "Only when tapped (long dictation)", "Solo al pulsar (dictado largo)"));

        RadioButton rb3s = new RadioButton(this);
        rb3s.setId(21);
        rb3s.setText(I18n.tr("Через 3 сек молчания", "After 3 s of silence", "Tras 3 s de silencio"));

        RadioButton rb5s = new RadioButton(this);
        rb5s.setId(22);
        rb5s.setText(I18n.tr("Через 5 сек молчания", "After 5 s of silence", "Tras 5 s de silencio"));

        silenceGroup.addView(rbNever);
        silenceGroup.addView(rb3s);
        silenceGroup.addView(rb5s);
        long curTimeout = GigaAmVoiceConfig.getSilenceTimeoutMs(this);
        silenceGroup.check(curTimeout == 3000L ? 21 : (curTimeout == 5000L ? 22 : 20));
        silenceGroup.setOnCheckedChangeListener((g, id) ->
                GigaAmVoiceConfig.setSilenceTimeoutMs(
                        this,
                        id == 21 ? 3000L : (id == 22 ? 5000L : 0L)));
        root.addView(silenceGroup);

        CheckBox cbHold = new CheckBox(this);
        cbHold.setText(I18n.tr("Диктовка по зажатию (держи микрофон -> говори -> отпусти)", "Hold to dictate (hold the mic -> speak -> release)", "Mantener para dictar (mantén el micrófono -> habla -> suelta)"));
        cbHold.setPadding(0, gap, 0, gap);
        cbHold.setChecked(GigaAmVoiceConfig.isHoldToTalk(this));
        cbHold.setOnCheckedChangeListener((btn, checked) ->
                GigaAmVoiceConfig.setHoldToTalk(this, checked));
        root.addView(cbHold);

        CheckBox cbOverlay = new CheckBox(this);
        cbOverlay.setText(I18n.tr("Встроенная модалка диктовки (стабильная, без двойных вставок)", "Built-in dictation modal (stable, no duplicate text)", "Panel integrado de dictado (estable, sin duplicados)"));
        cbOverlay.setPadding(0, 0, 0, gap);
        cbOverlay.setChecked(GigaAmVoiceConfig.isVoiceOverlayEnabled(this));
        cbOverlay.setOnCheckedChangeListener((btn, checked) ->
                GigaAmVoiceConfig.setVoiceOverlayEnabled(this, checked));
        root.addView(cbOverlay);

        CheckBox cbSpaceRight = new CheckBox(this);
        cbSpaceRight.setText(I18n.tr("Диктовка по правой части пробела (удержание)", "Dictate by holding right side of spacebar", "Dictar manteniendo el lado derecho de la barra espaciadora"));
        cbSpaceRight.setPadding(0, 0, 0, gap);
        cbSpaceRight.setChecked(GigaAmVoiceConfig.isSpacebarRightVoiceEnabled(this));
        cbSpaceRight.setOnCheckedChangeListener((btn, checked) ->
                GigaAmVoiceConfig.setSpacebarRightVoiceEnabled(this, checked));
        root.addView(cbSpaceRight);

        CheckBox cbFilterHallucinations = new CheckBox(this);
        cbFilterHallucinations.setText(I18n.tr(
                "Фильтр фантомных слов (убирать Mm-hmm, Ohhh, Hmm)",
                "Hallucination text filter (drop Mm-hmm, Ohhh, Hmm)",
                "Filtro de palabras fantasma (quitar Mm-hmm, Ohhh, Hmm)"));
        cbFilterHallucinations.setPadding(0, 0, 0, gap);
        cbFilterHallucinations.setChecked(GigaAmVoiceConfig.isSilenceHallucinationFilterEnabled(this));
        cbFilterHallucinations.setOnCheckedChangeListener((btn, checked) ->
                GigaAmVoiceConfig.setSilenceHallucinationFilterEnabled(this, checked));
        root.addView(cbFilterHallucinations);

        int curVad = GigaAmVoiceConfig.getVadNoiseGateLevel(this);
        TextView vadLabel = new TextView(this);
        vadLabel.setText(formatVadLabel(curVad));
        vadLabel.setTextSize(14f);
        vadLabel.setPadding(0, gap / 2, 0, gap / 4);
        root.addView(vadLabel);

        android.widget.SeekBar vadSeek = new android.widget.SeekBar(this);
        vadSeek.setMax(10);
        vadSeek.setProgress(curVad);
        vadSeek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                vadLabel.setText(formatVadLabel(progress));
                if (fromUser) GigaAmVoiceConfig.setVadNoiseGateLevel(GigaAmSettingsActivity.this, progress);
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar seekBar) {}
        });
        root.addView(vadSeek);

        CheckBox cbAutoUk = new CheckBox(this);
        cbAutoUk.setText(I18n.tr("Автопереключение на украинский по раскладке клавиатуры", "Switch to Ukrainian automatically by keyboard layout", "Cambiar a ucraniano automáticamente según la distribución del teclado"));
        cbAutoUk.setPadding(0, 0, 0, gap);
        cbAutoUk.setChecked(GigaAmVoiceConfig.isAutoUkByLayout(this));
        cbAutoUk.setOnCheckedChangeListener((btn, checked) ->
                GigaAmVoiceConfig.setAutoUkByLayout(this, checked));

        cbSharedFolder = new CheckBox(this);
        cbSharedFolder.setText(I18n.tr(
                "Общая папка моделей (Download/GigaAM) — для Основной + Беты",
                "Shared model folder (Download/GigaAM) — share across Stable + Beta",
                "Carpeta compartida (Download/GigaAM) — para Stable + Beta"));
        cbSharedFolder.setPadding(0, pad, 0, gap / 4);
        cbSharedFolder.setChecked(GigaAmVoiceConfig.isUseSharedFolder(this));
        cbSharedFolder.setOnCheckedChangeListener((btn, checked) -> {
            GigaAmVoiceConfig.setUseSharedFolder(this, checked);
            if (checked && !GigaAmVoiceConfig.hasAllFilesAccess()) {
                requestAllFilesAccess();
            }
            refreshStatus();
        });
        root.addView(cbSharedFolder);

        sharedFolderHintView = new TextView(this);
        sharedFolderHintView.setTextSize(12f);
        sharedFolderHintView.setPadding(0, 0, 0, gap / 2);
        sharedFolderHintView.setOnClickListener(v -> {
            if (GigaAmVoiceConfig.isUseSharedFolder(this) && !GigaAmVoiceConfig.hasAllFilesAccess()) {
                requestAllFilesAccess();
            }
        });
        root.addView(sharedFolderHintView);

        LinearLayout.LayoutParams migLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 42));
        migLp.topMargin = ModUiStyle.dp(this, 4);
        migLp.bottomMargin = ModUiStyle.dp(this, 4);
        btnMigratePrivate = new Button(this);
        btnMigratePrivate.setVisibility(View.GONE);
        btnMigratePrivate.setOnClickListener(v -> startPrivateMigration());
        root.addView(btnMigratePrivate, migLp);

        statusView = new TextView(this);
        statusView.setPadding(0, gap / 2, 0, gap);
        root.addView(statusView);

        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 44));
        dlLp.topMargin = ModUiStyle.dp(this, 8);

        btnDownloadOnnx = new Button(this);
        btnDownloadOnnx.setText(I18n.tr("Скачать GigaAM v4 (ONNX, ~247 МБ)", "Download GigaAM v4 (ONNX, ~247 MB)", "Descargar GigaAM v4 (ONNX, ~247 MB)"));
        ModUiStyle.stylePrimaryButton(btnDownloadOnnx, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.IMPORT);
        btnDownloadOnnx.setOnClickListener(v -> startOnnxDownload());
        root.addView(btnDownloadOnnx, dlLp);

        LinearLayout.LayoutParams delOnnxLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 40));
        delOnnxLp.topMargin = ModUiStyle.dp(this, 6);
        btnDeleteOnnx = new Button(this);
        btnDeleteOnnx.setText(I18n.tr("Удалить GigaAM v4 (ONNX)", "Delete GigaAM v4 (ONNX)", "Eliminar GigaAM v4 (ONNX)"));
        ModUiStyle.styleDangerButton(btnDeleteOnnx, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.DELETE);
        btnDeleteOnnx.setOnClickListener(v -> confirmDeleteModel(
                "GigaAM v4 (ONNX)",
                GigaAmVoiceConfig.findModelDirectory(this),
                () -> GigaAmVoiceConfig.deleteOnnxModel(this)));
        root.addView(btnDeleteOnnx, delOnnxLp);

        LinearLayout.LayoutParams dlLp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 44));
        dlLp2.topMargin = ModUiStyle.dp(this, 10);

        btnDownloadGguf = new Button(this);
        btnDownloadGguf.setText(I18n.tr("Скачать GigaAM-Dev (GGUF, ~250 МБ)", "Download GigaAM-Dev (GGUF, ~250 MB)", "Descargar GigaAM-Dev (GGUF, ~250 MB)"));
        ModUiStyle.styleSecondaryButton(btnDownloadGguf, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.IMPORT);
        btnDownloadGguf.setOnClickListener(v -> startGgufDownload());
        root.addView(btnDownloadGguf, dlLp2);

        LinearLayout.LayoutParams delGgufLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 40));
        delGgufLp.topMargin = ModUiStyle.dp(this, 6);
        btnDeleteGguf = new Button(this);
        btnDeleteGguf.setText(I18n.tr("Удалить GigaAM-Dev (GGUF)", "Delete GigaAM-Dev (GGUF)", "Eliminar GigaAM-Dev (GGUF)"));
        ModUiStyle.styleDangerButton(btnDeleteGguf, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.DELETE);
        btnDeleteGguf.setOnClickListener(v -> confirmDeleteModel(
                "GigaAM-Dev (GGUF)",
                GigaAmVoiceConfig.findGgufModelFile(this),
                () -> GigaAmVoiceConfig.deleteGgufModel(this)));
        root.addView(btnDeleteGguf, delGgufLp);

        btnDownloadUk = new Button(this);
        btnDownloadUk.setText(I18n.tr("Скачать GigaAM Ukrainian (ONNX, ~225 МБ)", "Download GigaAM Ukrainian (ONNX, ~225 MB)", "Descargar GigaAM Ukrainian (ONNX, ~225 MB)"));
        ModUiStyle.styleSecondaryButton(btnDownloadUk, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.IMPORT);
        btnDownloadUk.setOnClickListener(v -> startUkrainianDownload());

        btnDeleteUk = new Button(this);
        btnDeleteUk.setText(I18n.tr("Удалить GigaAM Ukrainian", "Delete GigaAM Ukrainian", "Eliminar GigaAM Ukrainian"));
        ModUiStyle.styleDangerButton(btnDeleteUk, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.DELETE);
        btnDeleteUk.setOnClickListener(v -> confirmDeleteModel(
                "GigaAM Ukrainian (ONNX)",
                GigaAmVoiceConfig.findUkrainianModelDirectory(this),
                () -> GigaAmVoiceConfig.deleteUkrainianModel(this)));

        if (GigaAmVoiceConfig.hasUkrainian()) {
            boolean startExpanded = GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(cur);
            Button ukSpoilerToggle = new Button(this);
            ModUiStyle.styleSecondaryButton(ukSpoilerToggle, this, 12);
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 42));
            spLp.topMargin = ModUiStyle.dp(this, 14);

            LinearLayout ukSpoilerBody = new LinearLayout(this);
            ukSpoilerBody.setOrientation(LinearLayout.VERTICAL);
            ukSpoilerBody.setPadding(ModUiStyle.dp(this, 8), ModUiStyle.dp(this, 6), ModUiStyle.dp(this, 8), ModUiStyle.dp(this, 6));
            ukSpoilerBody.setVisibility(startExpanded ? View.VISIBLE : View.GONE);

            ukSpoilerToggle.setText((startExpanded ? "▾ " : "▸ ") + I18n.tr(
                    "GigaAM Ukrainian (украинская модель)",
                    "GigaAM Ukrainian (Ukrainian model)",
                    "GigaAM Ukrainian (modelo ucraniano)"));
            ukSpoilerToggle.setOnClickListener(v -> {
                boolean nowOpen = ukSpoilerBody.getVisibility() != View.VISIBLE;
                ukSpoilerBody.setVisibility(nowOpen ? View.VISIBLE : View.GONE);
                ukSpoilerToggle.setText((nowOpen ? "▾ " : "▸ ") + I18n.tr(
                        "GigaAM Ukrainian (украинская модель)",
                        "GigaAM Ukrainian (Ukrainian model)",
                        "GigaAM Ukrainian (modelo ucraniano)"));
            });

            ukUseCheck = new CheckBox(this);
            ukUseCheck.setText(I18n.tr(
                    "Использовать GigaAM Ukrainian как основной движок",
                    "Use GigaAM Ukrainian as primary engine",
                    "Usar GigaAM Ukrainian como motor principal"));
            ukUseCheck.setPadding(0, 0, 0, gap);
            ukUseCheck.setChecked(GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(cur));
            ukUseCheck.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) {
                    group.clearCheck();
                    GigaAmVoiceConfig.setEngine(this, GigaAmVoiceConfig.ENGINE_UKRAINIAN);
                    punctuation.setText(punctuationStatus(4));
                } else if (GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(GigaAmVoiceConfig.getEngine(this))) {
                    group.check(1);
                    GigaAmVoiceConfig.setEngine(this, GigaAmVoiceConfig.ENGINE_GIGAAM);
                    punctuation.setText(punctuationStatus(1));
                }
            });
            ukSpoilerBody.addView(ukUseCheck);
            ukSpoilerBody.addView(cbAutoUk);

            ukStatusView = new TextView(this);
            ukStatusView.setPadding(0, gap / 2, 0, gap / 2);
            ukSpoilerBody.addView(ukStatusView);

            LinearLayout.LayoutParams dlLp3 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 44));
            dlLp3.topMargin = ModUiStyle.dp(this, 4);
            ukSpoilerBody.addView(btnDownloadUk, dlLp3);

            LinearLayout.LayoutParams delUkLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 40));
            delUkLp.topMargin = ModUiStyle.dp(this, 6);
            ukSpoilerBody.addView(btnDeleteUk, delUkLp);

            root.addView(ukSpoilerToggle, spLp);
            root.addView(ukSpoilerBody);
        }

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar);

        progressText = new TextView(this);
        progressText.setPadding(0, gap / 2, 0, gap / 2);
        progressText.setVisibility(View.GONE);
        root.addView(progressText);

        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ModUiStyle.dp(this, 44));
        cancelLp.topMargin = ModUiStyle.dp(this, 8);

        btnCancel = new Button(this);
        btnCancel.setText(I18n.tr("Отменить загрузку", "Cancel download", "Cancelar descarga"));
        ModUiStyle.styleDangerButton(btnCancel, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.RESET);
        btnCancel.setVisibility(View.GONE);
        btnCancel.setOnClickListener(v -> cancelled.set(true));
        root.addView(btnCancel, cancelLp);

        refreshStatus();
        setContentView(outer);
        setActionBar(toolbar);
        ActionBar bar = getActionBar();
        if (bar != null) {
            bar.setTitle(title);
            bar.setDisplayHomeAsUpEnabled(true);
        }
        toolbar.setNavigationOnClickListener(v -> finish());
        outer.requestApplyInsets();
    }

    private String formatVadLabel(int level) {
        String hint;
        if (level == 0) hint = I18n.tr("выкл · макс. чувствительность", "off · max sensitivity", "apagado · máx. sensibilidad");
        else if (level <= 3) hint = I18n.tr("мягкий", "gentle", "suave");
        else if (level <= 6) hint = I18n.tr("средний", "medium", "medio");
        else hint = I18n.tr("сильное шумоподавление", "strong noise gate", "fuerte");
        return I18n.tr("Порог шума микрофона (VAD): ", "Mic noise gate (VAD): ", "Umbral de ruido (VAD): ")
                + level + "/10 (" + hint + ")";
    }

    private int dp(int value) {
        return ModUiStyle.dp(this, value);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (statusView != null) {
            refreshStatus();
        }
    }

    @Override
    protected void onDestroy() {
        cancelled.set(true);
        super.onDestroy();
    }

    private void requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Throwable ignored) {
                Toast.makeText(this,
                        I18n.tr("Выдайте доступ ко всем файлам в настройках приложения",
                                "Grant All Files Access in app settings",
                                "Concede acceso a todos los archivos en ajustes"),
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void confirmDeleteModel(String modelName, File location, java.util.concurrent.Callable<Boolean> action) {
        if (location == null || downloading.get()) return;
        String where = GigaAmVoiceConfig.isInPrivateAppDir(this, location)
                ? I18n.tr("папка приложения", "app folder", "carpeta de la app")
                : location.getAbsolutePath();
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Удалить модель?", "Delete model?", "¿Eliminar modelo?"))
                .setMessage(modelName + "\n(" + where + ")")
                .setPositiveButton(I18n.tr("Удалить", "Delete", "Eliminar"), (d, w) -> {
                    boolean ok = false;
                    try {
                        ok = Boolean.TRUE.equals(action.call());
                    } catch (Throwable ignored) {}
                    Toast.makeText(this,
                            ok ? I18n.tr("Модель удалена", "Model deleted", "Modelo eliminado")
                               : I18n.tr("Не удалось удалить файлы модели", "Failed to delete model files", "No se pudieron eliminar los archivos"),
                            Toast.LENGTH_SHORT).show();
                    refreshStatus();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private String formatModelStatus(File location) {
        if (location == null) {
            return I18n.tr("не скачана", "not downloaded", "no descargado");
        }
        String scope = GigaAmVoiceConfig.isInPrivateAppDir(this, location)
                ? I18n.tr("папка приложения", "app folder", "app")
                : I18n.tr("общая: Download/GigaAM", "shared: Download/GigaAM", "compartida: Download/GigaAM");
        return I18n.tr("установлена", "installed", "instalado") + " (" + scope + ")";
    }

    static String punctuationStatus(int id) {
        switch (id) {
            case 4: return I18n.tr("Пунктуация: недоступна в украинской модели CTC", "Punctuation: unavailable in Ukrainian CTC", "Puntuación: no disponible en CTC ucraniano");
            case 2: return I18n.tr("Пунктуация: зависит от модели GGUF", "Punctuation: depends on the GGUF model", "Puntuación: depende del modelo GGUF");
            case 5: return I18n.tr("Облако Deepgram Nova-3: 30+ языков, автопунктуация (нужен API-ключ)", "Cloud Deepgram Nova-3: 30+ languages, auto-punctuation (API key required)", "Nube Deepgram Nova-3: 30+ idiomas, puntuación automática (requiere clave API)");
            case 6: return I18n.tr("Облако Groq Whisper v3 Turbo: 90+ языков, очень быстрый (нужен API-ключ)", "Cloud Groq Whisper v3 Turbo: 90+ languages, ultra-fast (API key required)", "Nube Groq Whisper v3 Turbo: 90+ idiomas, muy rápido (requiere clave API)");
            case 7: return I18n.tr("Облако ElevenLabs Scribe v2: 90+ языков, высокая точность (нужен API-ключ)", "Cloud ElevenLabs Scribe v2: 90+ languages, high accuracy (API key required)", "Nube ElevenLabs Scribe v2: 90+ idiomas, alta precisión (requiere clave API)");
            case 3: return I18n.tr("Пунктуация: зависит от системного движка", "Punctuation: depends on the system engine", "Puntuación: depende del motor del sistema");
            default: return I18n.tr("Пунктуация: автоматическая в GigaAM v4 (RU/EN)", "Punctuation: automatic in GigaAM v4 (RU/EN)", "Puntuación: automática en GigaAM v4 (RU/EN)");
        }
    }

    private void showCloudKeysDialog() {
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(12), dp(20), dp(4));
        sv.addView(box);

        EditText dgKey = makeKeyInput("Deepgram API Key", GigaAmVoiceConfig.getDeepgramApiKey(this));
        EditText gqKey = makeKeyInput("Groq API Key", GigaAmVoiceConfig.getGroqApiKey(this));
        EditText elKey = makeKeyInput("ElevenLabs API Key", GigaAmVoiceConfig.getElevenLabsApiKey(this));

        addCloudKeyRow(box, "Deepgram (Nova-3)", GigaAmVoiceConfig.ENGINE_DEEPGRAM, dgKey);
        addCloudKeyRow(box, "Groq (Whisper Large v3 Turbo)", GigaAmVoiceConfig.ENGINE_GROQ, gqKey);
        addCloudKeyRow(box, "ElevenLabs (Scribe v2)", GigaAmVoiceConfig.ENGINE_ELEVENLABS, elKey);

        CheckBox showKeys = new CheckBox(this);
        showKeys.setText(I18n.tr("Показать ключи", "Show keys", "Mostrar claves"));
        showKeys.setOnCheckedChangeListener((b, visible) -> {
            int type = InputType.TYPE_CLASS_TEXT
                    | (visible ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : InputType.TYPE_TEXT_VARIATION_PASSWORD);
            dgKey.setInputType(type);
            gqKey.setInputType(type);
            elKey.setInputType(type);
            dgKey.setSelection(dgKey.getText().length());
            gqKey.setSelection(gqKey.getText().length());
            elKey.setSelection(elKey.getText().length());
        });
        box.addView(showKeys);

        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Облачные API-ключи", "Cloud API keys", "Claves API en la nube"))
                .setView(sv)
                .setPositiveButton(I18n.tr("Сохранить", "Save", "Guardar"), (d, w) -> {
                    GigaAmVoiceConfig.setDeepgramApiKey(this, dgKey.getText().toString().trim());
                    GigaAmVoiceConfig.setGroqApiKey(this, gqKey.getText().toString().trim());
                    GigaAmVoiceConfig.setElevenLabsApiKey(this, elKey.getText().toString().trim());
                    refreshStatus();
                    Toast.makeText(this, I18n.tr("API-ключи сохранены", "API keys saved", "Claves API guardadas"), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void showCloudLanguageDialog() {
        String current = GigaAmVoiceConfig.getCloudLanguage(this);
        String[] labels = new String[CLOUD_LANGUAGES.length];
        int checked = 0;
        for (int i = 0; i < CLOUD_LANGUAGES.length; i++) {
            labels[i] = I18n.tr(CLOUD_LANGUAGES[i][1], CLOUD_LANGUAGES[i][2], CLOUD_LANGUAGES[i][3]);
            if (CLOUD_LANGUAGES[i][0].equals(current)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Язык облачной диктовки", "Cloud dictation language", "Idioma del dictado en la nube"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    GigaAmVoiceConfig.setCloudLanguage(this, CLOUD_LANGUAGES[which][0]);
                    refreshStatus();
                    d.dismiss();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void addCloudKeyRow(LinearLayout parent, String label, String engine, EditText keyInput) {
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        headerLp.topMargin = dp(8);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(13f);
        header.addView(tv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button pingBtn = new Button(this);
        pingBtn.setText(I18n.tr("Пинг", "Ping", "Ping"));
        pingBtn.setAllCaps(false);
        pingBtn.setTextSize(12f);
        pingBtn.setMinWidth(0);
        pingBtn.setMinimumWidth(0);
        pingBtn.setMinHeight(dp(30));
        pingBtn.setMinimumHeight(dp(30));
        pingBtn.setPadding(dp(12), dp(2), dp(12), dp(2));
        ModUiStyle.styleSecondaryButton(pingBtn, this, 8, app.morphe.extension.swiftkey.ModUiIcons.Icon.SEARCH);
        header.addView(pingBtn);

        TextView pingStatus = new TextView(this);
        pingStatus.setTextSize(12f);
        pingStatus.setPadding(dp(2), 0, dp(2), dp(4));
        pingStatus.setVisibility(View.GONE);

        pingBtn.setOnClickListener(v -> {
            String key = keyInput.getText().toString().trim();
            pingBtn.setEnabled(false);
            pingStatus.setVisibility(View.VISIBLE);
            pingStatus.setTextColor(0xFF9E9E9E);
            pingStatus.setText(I18n.tr("Проверка...", "Pinging...", "Probando..."));
            new Thread(() -> {
                CloudAsrClient.PingResult res = CloudAsrClient.ping(engine, key);
                mainHandler.post(() -> {
                    pingBtn.setEnabled(true);
                    pingStatus.setTextColor(res.ok ? 0xFF4CAF50 : 0xFFEF5350);
                    pingStatus.setText((res.ok ? "✓ " : "✗ ") + res.message);
                });
            }, "cloud-ping-" + engine).start();
        });

        parent.addView(header, headerLp);
        parent.addView(keyInput);
        parent.addView(pingStatus);
    }

    private TextView makeFieldLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(13f);
        tv.setPadding(0, dp(8), 0, dp(2));
        return tv;
    }

    private EditText makeKeyInput(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setSingleLine(true);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        et.setText(value == null ? "" : value);
        return et;
    }

    private String cloudLanguageLabel(String code) {
        for (String[] row : CLOUD_LANGUAGES) {
            if (row[0].equals(code)) {
                return I18n.tr(row[1], row[2], row[3]);
            }
        }
        return code;
    }

    private void refreshStatus() {
        if (conflictBannerHost != null) {
            conflictBannerHost.removeAllViews();
            java.util.List<String> warnings =
                    app.morphe.extension.swiftkey.mods.settings.SwiftKeyConflictDetector.forGigaAmVoice(this);
            if (warnings.isEmpty()) {
                conflictBannerHost.setVisibility(View.GONE);
            } else {
                conflictBannerHost.addView(ModUiStyle.warningBanner(this, warnings));
                conflictBannerHost.setVisibility(View.VISIBLE);
            }
        }
        String setLabel = I18n.tr("задан", "set", "configurada");
        String unsetLabel = I18n.tr("не задан", "not set", "sin configurar");
        boolean hasDg = !GigaAmVoiceConfig.getDeepgramApiKey(this).isEmpty();
        boolean hasGq = !GigaAmVoiceConfig.getGroqApiKey(this).isEmpty();
        boolean hasEl = !GigaAmVoiceConfig.getElevenLabsApiKey(this).isEmpty();
        if (cloudStatusView != null) {
            cloudStatusView.setText(
                    "Deepgram: " + (hasDg ? setLabel : unsetLabel)
                            + "  |  Groq: " + (hasGq ? setLabel : unsetLabel)
                            + "\nElevenLabs: " + (hasEl ? setLabel : unsetLabel)
            );
        }
        if (btnCloudLang != null) {
            String lang = GigaAmVoiceConfig.getCloudLanguage(this);
            btnCloudLang.setText(I18n.tr("Язык облака: ", "Cloud language: ", "Idioma nube: ") + cloudLanguageLabel(lang));
        }
        boolean sharedOn = GigaAmVoiceConfig.isUseSharedFolder(this);
        boolean hasAccess = GigaAmVoiceConfig.hasAllFilesAccess();
        if (sharedFolderHintView != null) {
            if (!sharedOn) {
                sharedFolderHintView.setText(I18n.tr(
                        "Выкл: модель хранится в приватной папке этой сборки.",
                        "Off: model is stored in this build's private folder.",
                        "Desactivado: el modelo se guarda en la carpeta privada."));
            } else if (hasAccess) {
                sharedFolderHintView.setText(I18n.tr(
                        "Доступ есть: загрузки и поиск идут через Download/GigaAM (одна копия на все сборки).",
                        "Access granted: downloads and lookup use Download/GigaAM (one copy across all builds).",
                        "Acceso concedido: descargas y búsqueda usan Download/GigaAM."));
            } else {
                sharedFolderHintView.setText(I18n.tr(
                        "Нужен доступ ко всем файлам — нажмите здесь, чтобы выдать разрешение.",
                        "All Files Access required — tap here to grant permission.",
                        "Se requiere acceso a todos los archivos — pulsa aquí para concederlo."));
            }
        }
        File onnxDir = GigaAmVoiceConfig.findModelDirectory(this);
        File ggufFile = GigaAmVoiceConfig.findGgufModelFile(this);
        File ukDir = GigaAmVoiceConfig.findUkrainianModelDirectory(this);
        statusView.setText(
                "ONNX GigaAM v4: " + formatModelStatus(onnxDir)
                        + "\nGGUF GigaAM-Dev: " + formatModelStatus(ggufFile)
        );
        if (ukStatusView != null) {
            ukStatusView.setText("ONNX GigaAM Ukrainian: " + formatModelStatus(ukDir));
        }
        btnDownloadOnnx.setText(onnxDir != null
                ? I18n.tr("Переустановить GigaAM v4 (ONNX, ~247 МБ)", "Reinstall GigaAM v4 (ONNX, ~247 MB)", "Reinstalar GigaAM v4 (ONNX, ~247 MB)")
                : I18n.tr("Скачать GigaAM v4 (ONNX, ~247 МБ)", "Download GigaAM v4 (ONNX, ~247 MB)", "Descargar GigaAM v4 (ONNX, ~247 MB)"));
        btnDownloadGguf.setText(ggufFile != null
                ? I18n.tr("Переустановить GigaAM-Dev (GGUF, ~250 МБ)", "Reinstall GigaAM-Dev (GGUF, ~250 MB)", "Reinstalar GigaAM-Dev (GGUF, ~250 MB)")
                : I18n.tr("Скачать GigaAM-Dev (GGUF, ~250 МБ)", "Download GigaAM-Dev (GGUF, ~250 MB)", "Descargar GigaAM-Dev (GGUF, ~250 MB)"));
        btnDownloadUk.setText(ukDir != null
                ? I18n.tr("Переустановить GigaAM Ukrainian (ONNX, ~225 МБ)", "Reinstall GigaAM Ukrainian (ONNX, ~225 MB)", "Reinstalar GigaAM Ukrainian (ONNX, ~225 MB)")
                : I18n.tr("Скачать GigaAM Ukrainian (ONNX, ~225 МБ)", "Download GigaAM Ukrainian (ONNX, ~225 MB)", "Descargar GigaAM Ukrainian (ONNX, ~225 MB)"));
        boolean busy = downloading.get();
        btnDownloadOnnx.setEnabled(!busy);
        btnDownloadGguf.setEnabled(!busy);
        btnDownloadUk.setEnabled(!busy);
        if (btnMigratePrivate != null) {
            boolean showMigrate = sharedOn && hasAccess && GigaAmVoiceConfig.hasPrivateModels(this);
            btnMigratePrivate.setVisibility(showMigrate ? View.VISIBLE : View.GONE);
            if (showMigrate) {
                long mb = Math.max(1L, Math.round(GigaAmVoiceConfig.privateModelsBytes(this) / 1048576.0));
                boolean dupOnly = GigaAmVoiceConfig.allPrivateModelsExistInShared(this);
                if (dupOnly) {
                    btnMigratePrivate.setText(I18n.tr(
                            "Очистить дубль в папке приложения (~" + mb + " МБ)",
                            "Clean duplicate in app folder (~" + mb + " MB)",
                            "Limpiar duplicado en la app (~" + mb + " MB)"));
                    ModUiStyle.styleDangerButton(btnMigratePrivate, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.DELETE);
                } else {
                    btnMigratePrivate.setText(I18n.tr(
                            "Перенести в Download/GigaAM (~" + mb + " МБ)",
                            "Move to Download/GigaAM (~" + mb + " MB)",
                            "Mover a Download/GigaAM (~" + mb + " MB)"));
                    ModUiStyle.styleSecondaryButton(btnMigratePrivate, this, 12, app.morphe.extension.swiftkey.ModUiIcons.Icon.ARCHIVE);
                }
                btnMigratePrivate.setEnabled(!busy);
            }
        }
        if (btnDeleteOnnx != null) {
            btnDeleteOnnx.setVisibility(onnxDir != null ? View.VISIBLE : View.GONE);
            btnDeleteOnnx.setEnabled(!busy);
        }
        if (btnDeleteGguf != null) {
            btnDeleteGguf.setVisibility(ggufFile != null ? View.VISIBLE : View.GONE);
            btnDeleteGguf.setEnabled(!busy);
        }
        if (btnDeleteUk != null) {
            btnDeleteUk.setVisibility(ukDir != null ? View.VISIBLE : View.GONE);
            btnDeleteUk.setEnabled(!busy);
        }
        btnCancel.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void startPrivateMigration() {
        if (!downloading.compareAndSet(false, true)) return;
        final boolean dupOnly = GigaAmVoiceConfig.allPrivateModelsExistInShared(this);
        setProgressUi(false, 0, dupOnly
                ? I18n.tr("Очистка дубля...", "Cleaning duplicate...", "Limpiando duplicado...")
                : I18n.tr("Перенос модели в Download/GigaAM...", "Moving model to Download/GigaAM...", "Moviendo modelo a Download/GigaAM..."));
        refreshStatus();
        new Thread(() -> {
            try {
                int count = GigaAmVoiceConfig.migrateOrCleanPrivateModelsToShared(GigaAmSettingsActivity.this);
                mainHandler.post(() -> {
                    downloading.set(false);
                    String msg = dupOnly
                            ? I18n.tr("Дубль в папке приложения удалён", "Duplicate in app folder removed", "Duplicado eliminado")
                            : I18n.tr("Перенесено в Download/GigaAM (моделей: " + count + ")",
                                    "Moved to Download/GigaAM (models: " + count + ")",
                                    "Movido a Download/GigaAM (modelos: " + count + ")");
                    setProgressUi(false, 100, msg);
                    Toast.makeText(GigaAmSettingsActivity.this, msg, Toast.LENGTH_SHORT).show();
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка переноса: ", "Move failed: ", "Error al mover: ") + t.getMessage());
                    refreshStatus();
                });
            }
        }, "gigaam-migrate").start();
    }

    private void startOnnxDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        setProgressUi(true, 0, I18n.tr("Загрузка GigaAM v4 (ONNX)...", "Downloading GigaAM v4 (ONNX)...", "Descargando GigaAM v4 (ONNX)..."));
        new Thread(() -> {
            File targetDir = GigaAmVoiceConfig.getTargetOnnxDir(GigaAmSettingsActivity.this);
            if (!targetDir.exists()) targetDir.mkdirs();
            try {
                for (int i = 0; i < ONNX_FILES.length; i++) {
                    if (cancelled.get()) throw new RuntimeException(I18n.tr("Отменено пользователем", "Cancelled by the user", "Cancelado por el usuario"));
                    String name = ONNX_FILES[i];
                    File outFile = new File(targetDir, name);
                    final int idx = i + 1;
                    downloadUrlToFile(ONNX_BASE_URL + name, outFile, (done, total) -> {
                        int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                        String mb = String.format(I18n.tr("%.1f / %.1f МБ", "%.1f / %.1f MB", "%.1f / %.1f MB"), done / 1048576f, Math.max(total, 1) / 1048576f);
                        setProgressUi(true, pct, "ONNX [" + idx + "/" + ONNX_FILES.length + "] " + name + " (" + mb + ")");
                    });
                }
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("GigaAM v4 (ONNX) успешно скачана!", "GigaAM v4 (ONNX) downloaded!", "¡GigaAM v4 (ONNX) descargado!"));
                    progressText.setVisibility(View.VISIBLE);
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки ONNX: ", "ONNX download failed: ", "Error al descargar ONNX: ") + t.getMessage());
                    progressText.setVisibility(View.VISIBLE);
                    refreshStatus();
                });
            }
        }, "gigaam-onnx-dl").start();
    }

    private void startGgufDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        setProgressUi(true, 0, I18n.tr("Загрузка GigaAM-Dev (GGUF)...", "Downloading GigaAM-Dev (GGUF)...", "Descargando GigaAM-Dev (GGUF)..."));
        new Thread(() -> {
            File targetDir = GigaAmVoiceConfig.getTargetGgufDir(GigaAmSettingsActivity.this);
            if (!targetDir.exists()) targetDir.mkdirs();
            File outFile = new File(targetDir, GGUF_FILE_NAME);
            try {
                downloadUrlToFile(GGUF_URL, outFile, (done, total) -> {
                    int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                    String mb = String.format(I18n.tr("%.1f / %.1f МБ", "%.1f / %.1f MB", "%.1f / %.1f MB"), done / 1048576f, Math.max(total, 1) / 1048576f);
                    setProgressUi(true, pct, "GGUF: " + GGUF_FILE_NAME + " (" + mb + ")");
                });
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("GigaAM-Dev (GGUF) успешно скачана!", "GigaAM-Dev (GGUF) downloaded!", "¡GigaAM-Dev (GGUF) descargado!"));
                    progressText.setVisibility(View.VISIBLE);
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки GGUF: ", "GGUF download failed: ", "Error al descargar GGUF: ") + t.getMessage());
                    progressText.setVisibility(View.VISIBLE);
                    refreshStatus();
                });
            }
        }, "gigaam-gguf-dl").start();
    }

    private void startUkrainianDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        setProgressUi(true, 0, I18n.tr("Загрузка GigaAM Ukrainian (ONNX)...", "Downloading GigaAM Ukrainian (ONNX)...", "Descargando GigaAM Ukrainian (ONNX)..."));
        new Thread(() -> {
            File targetDir = GigaAmVoiceConfig.getTargetUkrainianDir(GigaAmSettingsActivity.this);
            if (!targetDir.exists()) targetDir.mkdirs();
            try {
                for (int i = 0; i < UK_FILES.length; i++) {
                    if (cancelled.get()) throw new RuntimeException(I18n.tr("Отменено пользователем", "Cancelled by the user", "Cancelado por el usuario"));
                    String name = UK_FILES[i];
                    File outFile = new File(targetDir, name);
                    final int idx = i + 1;
                    downloadUrlToFile(UK_BASE_URL + name, outFile, (done, total) -> {
                        int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                        String mb = String.format(I18n.tr("%.1f / %.1f МБ", "%.1f / %.1f MB", "%.1f / %.1f MB"), done / 1048576f, Math.max(total, 1) / 1048576f);
                        setProgressUi(true, pct, "Ukrainian [" + idx + "/" + UK_FILES.length + "] " + name + " (" + mb + ")");
                    });
                }
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("GigaAM Ukrainian (ONNX) успешно скачана!", "GigaAM Ukrainian (ONNX) downloaded!", "¡GigaAM Ukrainian (ONNX) descargado!"));
                    progressText.setVisibility(View.VISIBLE);
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки Ukrainian ONNX: ", "Ukrainian ONNX download failed: ", "Error al descargar Ukrainian ONNX: ") + t.getMessage());
                    progressText.setVisibility(View.VISIBLE);
                    refreshStatus();
                });
            }
        }, "gigaam-uk-dl").start();
    }

    private void setProgressUi(boolean visible, int pct, String text) {
        mainHandler.post(() -> {
            progressBar.setVisibility(visible ? View.VISIBLE : View.GONE);
            progressBar.setProgress(Math.max(0, Math.min(100, pct)));
            progressText.setVisibility(View.VISIBLE);
            progressText.setText(text);
            btnDownloadOnnx.setEnabled(!downloading.get());
            btnDownloadGguf.setEnabled(!downloading.get());
            btnDownloadUk.setEnabled(!downloading.get());
            btnCancel.setVisibility(downloading.get() ? View.VISIBLE : View.GONE);
        });
    }

    private interface ProgressCb {
        void onProgress(long downloaded, long total);
    }

    private void downloadUrlToFile(String urlStr, File dest, ProgressCb cb) throws Exception {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        HttpURLConnection conn = openWithRedirects(urlStr, 0);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new RuntimeException("HTTP " + code);
            }
            long total = conn.getContentLengthLong();
            long downloaded = 0;
            long lastUi = 0;
            try (InputStream in = new BufferedInputStream(conn.getInputStream(), 65536);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (cancelled.get()) {
                        tmp.delete();
                        throw new RuntimeException(I18n.tr("Отменено", "Cancelled", "Cancelado"));
                    }
                    out.write(buf, 0, n);
                    downloaded += n;
                    long now = System.currentTimeMillis();
                    if (now - lastUi >= 200) {
                        lastUi = now;
                        cb.onProgress(downloaded, total);
                    }
                }
                out.flush();
            }
            cb.onProgress(downloaded, total);
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) {
                throw new RuntimeException(I18n.tr("Не удалось сохранить ", "Could not save ", "No se pudo guardar ") + dest.getName());
            }
        } finally {
            conn.disconnect();
        }
    }

    private static HttpURLConnection openWithRedirects(String urlStr, int depth) throws Exception {
        if (depth > 8) throw new RuntimeException(I18n.tr("Слишком много редиректов", "Too many redirects", "Demasiadas redirecciones"));
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "SwiftKey-GigaAM/1.0");
        int code = conn.getResponseCode();
        if (code == HttpURLConnection.HTTP_MOVED_PERM
                || code == HttpURLConnection.HTTP_MOVED_TEMP
                || code == HttpURLConnection.HTTP_SEE_OTHER
                || code == 307 || code == 308) {
            String loc = conn.getHeaderField("Location");
            conn.disconnect();
            if (loc == null || loc.isEmpty()) throw new RuntimeException(I18n.tr("Пустой редирект", "Empty redirect", "Redirección vacía"));
            URL next = new URL(new URL(urlStr), loc);
            return openWithRedirects(next.toString(), depth + 1);
        }
        return conn;
    }
}
