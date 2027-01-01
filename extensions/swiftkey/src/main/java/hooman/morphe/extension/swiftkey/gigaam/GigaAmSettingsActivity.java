package hooman.morphe.extension.swiftkey.gigaam;

import android.app.ActionBar;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.GZIPInputStream;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiIcons;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModsSettingsScreen;
import app.morphe.extension.swiftkey.mods.settings.SwiftKeyConflictDetector;
import app.morphe.extension.swiftkey.mods.theme.ThemeStudioScreen;

/**
 * Compact, grouped voice-input settings screen for SwiftKey Reborn.
 * Organizes speech engines into Offline / Cloud / System tabs with inline expandable
 * model cards (status, purpose, pack/format/language, download/delete all in one place),
 * plus clearly scoped cards for dictation behavior, overlay panel, and mic cleanup.
 */
public final class GigaAmSettingsActivity extends Activity {
    private static final String ONNX_BASE_URL =
            "https://huggingface.co/Dmitriy-yiu/sherpa-onnx-nemo-transducer-punct-giga-am-v4-ru-en-2026-11-28/resolve/c31066d47cb52bca492b1f770c087fe95cdbe913/";
    private static final String MULTILINGUAL_BASE_URL =
            "https://huggingface.co/Gramjr/GigaAM-Multilingual-v2-sherpa-onnx/resolve/main/";
    private static final String MULTILINGUAL_GGUF_BASE_URL =
            "https://huggingface.co/ai-babai/gigaam-multilingual-v2-gguf/resolve/main/";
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
    private static final String TINYASR_BASE_URL =
            "https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models/";
    private static final String[][] TINYASR_PACKS = {
            {"en-ru-uk", "EN / RU / UK (~32 МБ)", "ru"},
            {"uz", "UZ · Узбекский (~33 МБ)", "uz"},
            {"kk-ky", "KK / KY · Казахский / Киргизский (~36 МБ)", "kk"},
            {"tr-az", "TR / AZ (~30 МБ)", "tr"},
            {"be", "BE · Белорусский (~35 МБ)", "be"},
            {"ka-hy", "KA / HY · Грузинский / Армянский (~35 МБ)", "ka"},
            {"tg", "TG · Таджикский (~35 МБ)", "tg"},
            {"tk", "TK · Туркменский (~35 МБ)", "tk"},
            {"tt-ba", "TT / BA · Татарский / Башкирский (~36 МБ)", "tt"},
            {"en-es-it-pt", "EN / ES / IT / PT (~31 МБ)", "en"},
            {"fr-de", "FR / DE (~31 МБ)", "de"},
            {"pl-cs-sk", "PL / CS / SK (~30 МБ)", "pl"},
            {"bg-sr-hr-bs-sl-mk", "BG / SR / HR / BS / SL / MK (~35 МБ)", "bg"},
            {"ar", "AR (~30 МБ)", "ar"},
            {"he", "HE (~36 МБ)", "he"},
            {"zh", "ZH (~36 МБ)", "zh"},
            {"ja", "JA (~37 МБ)", "ja"},
            {"ko", "KO (~36 МБ)", "ko"}
    };
    private static final String[][] TINYASR_AUTHOR_PACKS = {
            {GigaAmVoiceConfig.TINYASR_PACK_RU_UZ, "RU + UZ · авторская дистиллированная модель (~36 МБ, ElectroUndead)", "ru"},
            {GigaAmVoiceConfig.TINYASR_PACK_RU_KY, "RU + KY · авторская дистиллированная модель (~36 МБ, ElectroUndead)", "ru"},
            {GigaAmVoiceConfig.TINYASR_PACK_RUIT, "RU + IT v2 · разговорный русский, IT-термины, числа (~32 МБ, alesha-pro)", "ru"}
    };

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

    static final int TAB_OFFLINE = 0;
    static final int TAB_CLOUD = 1;
    static final int TAB_SYSTEM = 2;

    static final int M3_CARD_RADIUS_DP = 18;
    static final int M3_BTN_HEIGHT_DP = 44;
    static final int M3_BTN_RADIUS_DP = 22;
    static final int M3_SEG_HEIGHT_DP = 44;
    static final int M3_SEG_RADIUS_DP = 22;
    static final int M3_BADGE_HEIGHT_DP = 24;
    static final int M3_BADGE_RADIUS_DP = 12;

    private static final int BTN_TONE_PRIMARY = 0;
    private static final int BTN_TONE_SECONDARY = 1;
    private static final int BTN_TONE_DANGER = 2;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean downloading = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    private int activeTab = TAB_OFFLINE;
    private String expandedOfflineEngine = GigaAmVoiceConfig.ENGINE_GIGAAM;

    private ScrollView mainScroll;
    private LinearLayout conflictBannerHost;

    // Hero status card
    private LinearLayout heroCard;
    private TextView heroEngineTitle;
    private TextView heroBadge;
    private TextView heroSummary;

    // Quick Start card (shown only when no offline model is downloaded yet)
    private LinearLayout quickStartCard;
    private Button btnQuickStartTiny;
    private Button btnQuickStartGiga;

    // Inline progress card
    private LinearLayout progressCard;
    private TextView progressText;
    private ProgressBar progressBar;
    private Button btnCancel;

    // Category tabs
    private TextView tabOfflineBtn;
    private TextView tabCloudBtn;
    private TextView tabSystemBtn;
    private LinearLayout offlinePanel;
    private LinearLayout cloudPanel;
    private LinearLayout systemPanel;

    // Engine rows
    private final Map<String, EngineCardHolder> offlineCards = new LinkedHashMap<>();
    private final Map<String, CloudRowHolder> cloudRows = new LinkedHashMap<>();

    // Offline model specific interactive controls
    private TextView onnxStorageHint;
    private Button btnDownloadOnnx;
    private Button btnDeleteOnnx;

    private TextView ggufStorageHint;
    private Button btnDownloadGguf;
    private Button btnDeleteGguf;

    private TextView multiStorageHint;
    private TextView multiVariantValue;
    private LinearLayout multiLangRow;
    private TextView multiLangValue;
    private Button btnDownloadMultilingual;
    private Button btnDeleteMultilingual;

    private TextView tinyStorageHint;
    private TextView tinyPackValue;
    private TextView tinyLangValue;
    private Button btnDownloadTinyAsr;
    private Button btnDeleteTinyAsr;

    private TextView ukStorageHint;
    private Button btnDownloadUk;
    private Button btnDeleteUk;

    // Shared folder footer (Offline tab) & top All Files Access banner
    private LinearLayout sharedAccessBanner;
    private boolean promptedAllFilesAccess;
    private Switch swSharedFolder;
    private TextView sharedFolderHintView;
    private Button btnMigratePrivate;
    private Button btnBulkDeleteModels;

    // Cloud tab controls
    private TextView cloudLangValue;
    private Button btnCloudKeys;

    // System tab controls
    private TextView systemBadge;
    private Button btnSelectSystem;

    // Behavior section
    private TextView segStreamBtn;
    private TextView segOnStopBtn;
    private TextView modeHintView;
    private LinearLayout silenceSection;
    private TextView segSilNeverBtn;
    private TextView segSil3sBtn;
    private TextView segSil5sBtn;

    // Overlay panel section
    private LinearLayout overlayDetailsBox;
    private TextView overlayPresetValue;

    // Mic & cleanup section
    private TextView vadBadge;

    private static final class EngineCardHolder {
        LinearLayout card;
        RadioDotView radioDot;
        TextView badge;
        ImageView chevron;
        LinearLayout details;
    }

    private static final class CloudRowHolder {
        LinearLayout row;
        RadioDotView radioDot;
        TextView badge;
    }

    /** Crisp Material 3 radio circle (2dp ring + 10dp centered inner dot when selected). */
    private static final class RadioDotView extends View {
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean selected;

        RadioDotView(Activity ctx) {
            super(ctx);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(ctx.getResources().getDisplayMetrics().density * 2f);
            dotPaint.setStyle(Paint.Style.FILL);
        }

        void setCheckedState(boolean checked, int accentColor, int outlineColor) {
            this.selected = checked;
            ringPaint.setColor(checked ? accentColor : outlineColor);
            dotPaint.setColor(accentColor);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float stroke = ringPaint.getStrokeWidth();
            float r = Math.min(cx, cy) - stroke * 0.5f - 1f;
            if (r <= 0f) return;
            canvas.drawCircle(cx, cy, r, ringPaint);
            if (selected) {
                canvas.drawCircle(cx, cy, r * 0.54f, dotPaint);
            }
        }
    }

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

        String title = I18n.tr("Голосовой ввод (ASR)", "Voice input (ASR)", "Dictado por voz (ASR)");
        setTitle(title);

        String curEngine = GigaAmVoiceConfig.getEngine(this);
        activeTab = tabForEngine(curEngine);
        expandedOfflineEngine = isOfflineEngine(curEngine) ? curEngine : GigaAmVoiceConfig.ENGINE_GIGAAM;

        int pageBg = ModUiStyle.pageBgColor(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(pageBg);
        mainScroll = scroll;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(28));
        scroll.addView(root);

        Toolbar toolbar = new Toolbar(this);
        toolbar.setBackgroundColor(pageBg);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(pageBg);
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

        // 0. Conflict warnings + Hero status card + Inline download progress card
        conflictBannerHost = new LinearLayout(this);
        conflictBannerHost.setOrientation(LinearLayout.VERTICAL);
        conflictBannerHost.setVisibility(View.GONE);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cbLp.bottomMargin = dp(10);
        root.addView(conflictBannerHost, cbLp);

        buildHeroCard(root);
        buildSharedAccessBanner(root);
        buildQuickStartCard(root);
        buildProgressCard(root);

        // 1. Speech engines & models (Offline / Cloud / System)
        addSectionHeader(root,
                I18n.tr("Распознавание речи", "Speech recognition", "Reconocimiento de voz"),
                I18n.tr("Выберите движок и скачайте нужную модель прямо внутри его карточки.",
                        "Pick an engine and manage its model or API key inside its card.",
                        "Elige un motor y gestiona su modelo o clave API en su tarjeta."),
                14);
        buildEngineTabsCard(root);

        // 2. Dictation behavior (mode, auto-stop, launch gestures)
        addSectionHeader(root,
                I18n.tr("Как работает диктовка", "Dictation behavior", "Cómo funciona el dictado"),
                I18n.tr("Способ вставки текста, автостоп и быстрый запуск.",
                        "Text insertion mode, auto-stop, and quick triggers.",
                        "Modo de inserción, pausa automática y gestos."),
                16);
        buildBehaviorCard(root);

        // 3. Voice overlay panel
        addSectionHeader(root,
                I18n.tr("Панель диктовки", "Dictation panel", "Panel de dictado"),
                I18n.tr("Оформление и кнопки всплывающей панели на клавиатуре.",
                        "Appearance and buttons of the on-keyboard dictation overlay.",
                        "Aspecto y botones del panel de dictado."),
                16);
        buildOverlayCard(root);

        // 4. Mic & text cleanup
        addSectionHeader(root,
                I18n.tr("Микрофон и очистка текста", "Microphone & cleanup", "Micrófono y limpieza"),
                I18n.tr("Фильтр шумов и случайных слов в тишине.",
                        "Background noise gate and silence hallucination filter.",
                        "Filtro de ruido ambiental y palabras fantasma."),
                16);
        buildAudioCleanupCard(root);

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

    // -------------------------------------------------------------------------
    // Section 0: Hero & Download Progress
    // -------------------------------------------------------------------------

    private void buildHeroCard(LinearLayout root) {
        heroCard = makeM3Card();
        heroCard.setClickable(true);
        heroCard.setFocusable(true);
        heroCard.setOnClickListener(v -> focusSelectedEngine());

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        View iconBadge = ModUiIcons.badge(this, ModUiIcons.Icon.MIC, ModUiStyle.accentColor(this));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(40), dp(40));
        ilp.setMarginEnd(dp(12));
        topRow.addView(iconBadge, ilp);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        TextView eyebrow = new TextView(this);
        eyebrow.setText(I18n.tr("Активный движок", "Active engine", "Motor activo"));
        eyebrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        eyebrow.setTextColor(ModUiStyle.secondaryTextColor(this));
        titleCol.addView(eyebrow);

        heroEngineTitle = new TextView(this);
        heroEngineTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        heroEngineTitle.setTypeface(mediumTypeface());
        heroEngineTitle.setTextColor(ModUiStyle.primaryTextColor(this));
        titleCol.addView(heroEngineTitle);

        topRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        heroBadge = makeBadgeView();
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(M3_BADGE_HEIGHT_DP));
        blp.setMarginStart(dp(8));
        topRow.addView(heroBadge, blp);

        heroCard.addView(topRow);

        heroSummary = new TextView(this);
        heroSummary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        heroSummary.setTextColor(ModUiStyle.secondaryTextColor(this));
        heroSummary.setPadding(0, dp(8), 0, 0);
        heroCard.addView(heroSummary);

        root.addView(heroCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void buildQuickStartCard(LinearLayout root) {
        quickStartCard = makeM3Card();

        TextView title = new TextView(this);
        title.setText(I18n.tr("Быстрый старт", "Quick Start", "Inicio rápido"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        title.setTypeface(mediumTypeface());
        title.setTextColor(ModUiStyle.primaryTextColor(this));
        quickStartCard.addView(title);

        TextView desc = new TextView(this);
        desc.setText(I18n.tr(
                "Выберите готовый вариант в одно нажатие — нужные файлы скачаются автоматически:",
                "Pick a ready setup in one tap — required files download automatically:",
                "Elige una configuración lista en un toque — los archivos se descargan solos:"));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        desc.setTextColor(ModUiStyle.secondaryTextColor(this));
        desc.setPadding(0, dp(4), 0, dp(12));
        quickStartCard.addView(desc);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        btnQuickStartTiny = makeM3Button(BTN_TONE_PRIMARY, null);
        btnQuickStartTiny.setText(I18n.tr(
                "Лёгкий · ~42 МБ\nTinyASR (RU/EN/UK)",
                "Light · ~42 MB\nTinyASR (RU/EN/UK)",
                "Ligero · ~42 MB\nTinyASR (RU/EN/UK)"));
        btnQuickStartTiny.setAllCaps(false);
        btnQuickStartTiny.setSingleLine(false);
        btnQuickStartTiny.setMaxLines(2);
        btnQuickStartTiny.setIncludeFontPadding(false);
        btnQuickStartTiny.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
        btnQuickStartTiny.setPadding(dp(6), dp(6), dp(6), dp(6));
        btnQuickStartTiny.setOnClickListener(v -> {
            if (downloading.get()) return;
            GigaAmVoiceConfig.setEngine(this, GigaAmVoiceConfig.ENGINE_TINYASR);
            GigaAmVoiceConfig.setTinyAsrPack(this, "en-ru-uk");
            GigaAmVoiceConfig.setTinyAsrLang(this, GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE);
            GigaAmVoiceConfig.setDictationMode(this, GigaAmVoiceConfig.MODE_STREAMING);
            activeTab = TAB_OFFLINE;
            expandedOfflineEngine = GigaAmVoiceConfig.ENGINE_TINYASR;
            refreshStatus();
            startTinyAsrDownload();
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(58), 1f);
        tlp.setMarginEnd(dp(8));
        btnRow.addView(btnQuickStartTiny, tlp);

        btnQuickStartGiga = makeM3Button(BTN_TONE_SECONDARY, null);
        btnQuickStartGiga.setText(I18n.tr(
                "Точный · ~247 МБ\nGigaAM (RU)",
                "Accurate · ~247 MB\nGigaAM (RU)",
                "Preciso · ~247 MB\nGigaAM (RU)"));
        btnQuickStartGiga.setAllCaps(false);
        btnQuickStartGiga.setSingleLine(false);
        btnQuickStartGiga.setMaxLines(2);
        btnQuickStartGiga.setIncludeFontPadding(false);
        btnQuickStartGiga.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11.5f);
        btnQuickStartGiga.setPadding(dp(6), dp(6), dp(6), dp(6));
        btnQuickStartGiga.setOnClickListener(v -> {
            if (downloading.get()) return;
            GigaAmVoiceConfig.setEngine(this, GigaAmVoiceConfig.ENGINE_GIGAAM);
            GigaAmVoiceConfig.setDictationMode(this, GigaAmVoiceConfig.MODE_STREAMING);
            activeTab = TAB_OFFLINE;
            expandedOfflineEngine = GigaAmVoiceConfig.ENGINE_GIGAAM;
            refreshStatus();
            startOnnxDownload();
        });
        btnRow.addView(btnQuickStartGiga, new LinearLayout.LayoutParams(0, dp(58), 1f));

        quickStartCard.addView(btnRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qlp.topMargin = dp(10);
        root.addView(quickStartCard, qlp);
    }

    private void buildProgressCard(LinearLayout root) {
        progressCard = makeM3Card();
        progressCard.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        progressText = new TextView(this);
        progressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        progressText.setTextColor(ModUiStyle.primaryTextColor(this));
        row.addView(progressText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnCancel = new Button(this);
        btnCancel.setText(I18n.tr("Отмена", "Cancel", "Cancelar"));
        ModUiStyle.styleDangerButton(btnCancel, this, 18);
        btnCancel.setSingleLine(true);
        btnCancel.setTypeface(mediumTypeface());
        btnCancel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        btnCancel.setMinWidth(0);
        btnCancel.setMinimumWidth(0);
        btnCancel.setMinHeight(dp(36));
        btnCancel.setMinimumHeight(dp(36));
        btnCancel.setPadding(dp(14), 0, dp(14), 0);
        btnCancel.setVisibility(View.GONE);
        btnCancel.setOnClickListener(v -> cancelled.set(true));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        clp.setMarginStart(dp(10));
        row.addView(btnCancel, clp);

        progressCard.addView(row);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pblp.topMargin = dp(10);
        progressCard.addView(progressBar, pblp);

        progressCard.setOnClickListener(v -> {
            if (!downloading.get()) {
                progressCard.setVisibility(View.GONE);
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        root.addView(progressCard, lp);
    }

    // -------------------------------------------------------------------------
    // Section 1: Engines & Models (Offline / Cloud / System tabs)
    // -------------------------------------------------------------------------

    private void buildEngineTabsCard(LinearLayout root) {
        LinearLayout tabTrack = makeSegmentTrack();
        tabOfflineBtn = makeSegmentButton(I18n.tr("Офлайн", "Offline", "Sin conexión"), () -> {
            activeTab = TAB_OFFLINE;
            refreshTabVisibility();
        });
        tabCloudBtn = makeSegmentButton(I18n.tr("Облако", "Cloud", "Nube"), () -> {
            activeTab = TAB_CLOUD;
            refreshTabVisibility();
        });
        tabSystemBtn = makeSegmentButton(I18n.tr("Системный", "System", "Sistema"), () -> {
            activeTab = TAB_SYSTEM;
            refreshTabVisibility();
        });
        tabTrack.addView(tabOfflineBtn, segmentItemLp());
        tabTrack.addView(tabCloudBtn, segmentItemLp());
        tabTrack.addView(tabSystemBtn, segmentItemLp());

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(M3_SEG_HEIGHT_DP));
        tlp.bottomMargin = dp(10);
        root.addView(tabTrack, tlp);

        // Offline tab container
        offlinePanel = new LinearLayout(this);
        offlinePanel.setOrientation(LinearLayout.VERTICAL);
        buildOfflinePanel(offlinePanel);
        root.addView(offlinePanel);

        // Cloud tab container
        cloudPanel = new LinearLayout(this);
        cloudPanel.setOrientation(LinearLayout.VERTICAL);
        buildCloudPanel(cloudPanel);
        root.addView(cloudPanel);

        // System tab container
        systemPanel = new LinearLayout(this);
        systemPanel.setOrientation(LinearLayout.VERTICAL);
        buildSystemPanel(systemPanel);
        root.addView(systemPanel);
    }

    private void buildOfflinePanel(LinearLayout parent) {
        // 1. GigaAM v4
        EngineCardHolder onnxCard = createOfflineEngineCard(
                GigaAmVoiceConfig.ENGINE_GIGAAM,
                "GigaAM v4",
                I18n.tr("Русский и английский · лучшее качество · ~247 МБ",
                        "Russian & English · best accuracy · ~247 MB",
                        "Ruso e inglés · mejor precisión · ~247 MB"));
        onnxStorageHint = makeDetailHint();
        onnxCard.details.addView(onnxStorageHint);

        btnDownloadOnnx = makeCompactActionButton(true, ModUiIcons.Icon.IMPORT);
        btnDownloadOnnx.setOnClickListener(v -> startOnnxDownload());
        btnDeleteOnnx = makeCompactDeleteButton();
        btnDeleteOnnx.setOnClickListener(v -> confirmDeleteModel(
                "GigaAM v4",
                GigaAmVoiceConfig.findModelDirectory(this),
                () -> GigaAmVoiceConfig.deleteOnnxModel(this)));
        onnxCard.details.addView(makeActionRow(btnDownloadOnnx, btnDeleteOnnx));
        parent.addView(onnxCard.card, cardMarginLp(0, 8));

        // 2. TinyASR (Telegram)
        EngineCardHolder tinyCard = createOfflineEngineCard(
                GigaAmVoiceConfig.ENGINE_TINYASR,
                "TinyASR (Telegram)",
                I18n.tr("Сверхбыстрый, 75 языков + авто-язык по голосу · ~37 МБ",
                        "Ultra-fast, 75 langs + voice auto-language · ~37 MB",
                        "Ultra rápido, 75 idiomas + auto-idioma por voz · ~37 MB"));
        tinyStorageHint = makeDetailHint();
        tinyCard.details.addView(tinyStorageHint);

        LinearLayout tinyPackRow = makeKeyValueRow(
                I18n.tr("Языковой пак", "Language pack", "Paquete de idiomas"),
                out -> tinyPackValue = out,
                this::showTinyAsrPackDialog);
        tinyCard.details.addView(tinyPackRow);
        tinyCard.details.addView(makeHairline());

        LinearLayout tinyLangRow = makeKeyValueRow(
                I18n.tr("Язык распознавания", "Recognition language", "Idioma de reconocimiento"),
                out -> tinyLangValue = out,
                () -> {
                    String pack = GigaAmVoiceConfig.getTinyAsrPack(this);
                    showTinyAsrLangDialog(pack, findDefaultLangForPack(pack));
                });
        tinyCard.details.addView(tinyLangRow);

        btnDownloadTinyAsr = makeCompactActionButton(true, ModUiIcons.Icon.IMPORT);
        btnDownloadTinyAsr.setOnClickListener(v -> startTinyAsrDownload());
        btnDeleteTinyAsr = makeCompactDeleteButton();
        btnDeleteTinyAsr.setOnClickListener(v -> confirmDeleteModel(
                "TinyASR",
                GigaAmVoiceConfig.findTinyAsrModelFile(this),
                () -> GigaAmVoiceConfig.deleteTinyAsrModel(this)));
        tinyCard.details.addView(makeActionRow(btnDownloadTinyAsr, btnDeleteTinyAsr));
        parent.addView(tinyCard.card, cardMarginLp(0, 8));

        // 3. GigaAM v4 Dev (GGUF)
        EngineCardHolder ggufCard = createOfflineEngineCard(
                GigaAmVoiceConfig.ENGINE_GGUF,
                "GigaAM v4 Dev (GGUF)",
                I18n.tr("Русский и английский · быстрее на слабых CPU · ~250 МБ",
                        "Russian & English · faster on older CPUs · ~250 MB",
                        "Ruso e inglés · más rápido en CPU antiguas · ~250 MB"));
        ggufStorageHint = makeDetailHint();
        ggufCard.details.addView(ggufStorageHint);

        btnDownloadGguf = makeCompactActionButton(true, ModUiIcons.Icon.IMPORT);
        btnDownloadGguf.setOnClickListener(v -> startGgufDownload());
        btnDeleteGguf = makeCompactDeleteButton();
        btnDeleteGguf.setOnClickListener(v -> confirmDeleteModel(
                "GigaAM v4 Dev",
                GigaAmVoiceConfig.findGgufModelFile(this),
                () -> GigaAmVoiceConfig.deleteGgufModel(this)));
        ggufCard.details.addView(makeActionRow(btnDownloadGguf, btnDeleteGguf));
        parent.addView(ggufCard.card, cardMarginLp(0, 8));

        // 4. GigaAM Multilingual v2
        EngineCardHolder multiCard = createOfflineEngineCard(
                GigaAmVoiceConfig.ENGINE_MULTILINGUAL,
                "GigaAM Multilingual v2",
                I18n.tr("21 язык с автоопределением и пунктуацией · 445-795 МБ",
                        "21 languages with auto-detect & punctuation · 445-795 MB",
                        "21 idiomas con autodetección y puntuación · 445-795 MB"));
        multiStorageHint = makeDetailHint();
        multiCard.details.addView(multiStorageHint);

        LinearLayout multiVarRow = makeKeyValueRow(
                I18n.tr("Формат модели", "Model format", "Formato del modelo"),
                out -> multiVariantValue = out,
                this::showMultilingualVariantDialog);
        multiCard.details.addView(multiVarRow);
        multiCard.details.addView(makeHairline());

        multiLangRow = makeKeyValueRow(
                I18n.tr("Язык распознавания", "Recognition language", "Idioma de reconocimiento"),
                out -> multiLangValue = out,
                this::showMultilingualLangDialog);
        multiCard.details.addView(multiLangRow);

        btnDownloadMultilingual = makeCompactActionButton(true, ModUiIcons.Icon.IMPORT);
        btnDownloadMultilingual.setOnClickListener(v -> startMultilingualDownload());
        btnDeleteMultilingual = makeCompactDeleteButton();
        btnDeleteMultilingual.setOnClickListener(v -> {
            String mv = GigaAmVoiceConfig.getMultilingualVariant(this);
            String ml = GigaAmVoiceConfig.getMultilingualVariantShortLabel(mv);
            confirmDeleteModel(
                    "GigaAM Multilingual v2 (" + ml + ")",
                    GigaAmVoiceConfig.findMultilingualLocation(this, mv),
                    () -> GigaAmVoiceConfig.deleteMultilingualVariant(this, mv));
        });
        multiCard.details.addView(makeActionRow(btnDownloadMultilingual, btnDeleteMultilingual));
        parent.addView(multiCard.card, cardMarginLp(0, 8));

        // 5. Optional GigaAM Ukrainian (only if patch is present)
        if (GigaAmVoiceConfig.hasUkrainian()) {
            EngineCardHolder ukCard = createOfflineEngineCard(
                    GigaAmVoiceConfig.ENGINE_UKRAINIAN,
                    "GigaAM Ukrainian",
                    I18n.tr("Только украинский (ONNX CTC, без пунктуации) · ~225 МБ",
                            "Ukrainian only (ONNX CTC, no punctuation) · ~225 MB",
                            "Solo ucraniano (ONNX CTC, sin puntuación) · ~225 MB"));
            ukStorageHint = makeDetailHint();
            ukCard.details.addView(ukStorageHint);

            ukCard.details.addView(makeSwitchRow(
                    I18n.tr("Автопереключение по укр. раскладке",
                            "Auto-switch on Ukrainian layout",
                            "Cambio automático en teclado ucraniano"),
                    null,
                    GigaAmVoiceConfig.isAutoUkByLayout(this),
                    checked -> GigaAmVoiceConfig.setAutoUkByLayout(this, checked)));

            btnDownloadUk = makeCompactActionButton(true, ModUiIcons.Icon.IMPORT);
            btnDownloadUk.setOnClickListener(v -> startUkrainianDownload());
            btnDeleteUk = makeCompactDeleteButton();
            btnDeleteUk.setOnClickListener(v -> confirmDeleteModel(
                    "GigaAM Ukrainian (ONNX)",
                    GigaAmVoiceConfig.findUkrainianModelDirectory(this),
                    () -> GigaAmVoiceConfig.deleteUkrainianModel(this)));
            ukCard.details.addView(makeActionRow(btnDownloadUk, btnDeleteUk));
            parent.addView(ukCard.card, cardMarginLp(0, 8));
        }

        // Storage location footer card (applies strictly to offline models!)
        LinearLayout storageCard = makeM3Card();
        LinearLayout sharedRow = makeSwitchRowWithRef(
                I18n.tr("Общая папка (Download/GigaAM)",
                        "Shared folder (Download/GigaAM)",
                        "Carpeta compartida (Download/GigaAM)"),
                I18n.tr("Одна копия скачанных моделей для Основной и Беты",
                        "Share downloaded models across Stable and Beta builds",
                        "Comparte modelos entre Stable y Beta"),
                GigaAmVoiceConfig.isUseSharedFolder(this),
                sw -> swSharedFolder = sw,
                checked -> {
                    GigaAmVoiceConfig.setUseSharedFolder(this, checked);
                    if (checked && !GigaAmVoiceConfig.hasAllFilesAccess()) {
                        requestAllFilesAccess();
                    }
                    refreshStatus();
                });
        storageCard.addView(sharedRow);

        sharedFolderHintView = new TextView(this);
        sharedFolderHintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        sharedFolderHintView.setTextColor(ModUiStyle.secondaryTextColor(this));
        sharedFolderHintView.setPadding(0, dp(4), 0, 0);
        sharedFolderHintView.setOnClickListener(v -> {
            if (GigaAmVoiceConfig.isUseSharedFolder(this) && !GigaAmVoiceConfig.hasAllFilesAccess()) {
                requestAllFilesAccess();
            }
        });
        storageCard.addView(sharedFolderHintView);

        btnMigratePrivate = makeM3Button(BTN_TONE_SECONDARY, ModUiIcons.Icon.ARCHIVE);
        btnMigratePrivate.setVisibility(View.GONE);
        btnMigratePrivate.setOnClickListener(v -> startPrivateMigration());
        storageCard.addView(btnMigratePrivate, m3ButtonLp(10, 0));

        btnBulkDeleteModels = makeM3Button(BTN_TONE_DANGER, ModUiIcons.Icon.TRASH);
        btnBulkDeleteModels.setVisibility(View.GONE);
        btnBulkDeleteModels.setOnClickListener(v -> showBulkDeleteModelsDialog());
        storageCard.addView(btnBulkDeleteModels, m3ButtonLp(8, 0));

        parent.addView(storageCard, cardMarginLp(2, 0));
    }

    private EngineCardHolder createOfflineEngineCard(String engineId, String name, String subtitle) {
        EngineCardHolder h = new EngineCardHolder();
        h.card = makeM3Card();

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(44));
        header.setClickable(true);
        header.setFocusable(true);
        header.setOnClickListener(v -> {
            GigaAmVoiceConfig.setEngine(this, engineId);
            expandedOfflineEngine = engineId;
            refreshStatus();
        });

        h.radioDot = makeRadioIndicator();
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(20), dp(20));
        rlp.setMarginEnd(dp(12));
        header.addView(h.radioDot, rlp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(this);
        titleTv.setText(name);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleTv.setTypeface(mediumTypeface());
        titleTv.setTextColor(ModUiStyle.primaryTextColor(this));
        textCol.addView(titleTv);

        TextView subTv = new TextView(this);
        subTv.setText(subtitle);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subTv.setTextColor(ModUiStyle.secondaryTextColor(this));
        subTv.setPadding(0, dp(2), 0, 0);
        textCol.addView(subTv);

        header.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        h.badge = makeBadgeView();
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(M3_BADGE_HEIGHT_DP));
        blp.setMarginStart(dp(8));
        header.addView(h.badge, blp);

        h.chevron = new ImageView(this);
        h.chevron.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        h.chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(18), dp(18));
        clp.setMarginStart(dp(6));
        header.addView(h.chevron, clp);

        h.card.addView(header);

        h.details = new LinearLayout(this);
        h.details.setOrientation(LinearLayout.VERTICAL);
        h.details.setPadding(0, dp(10), 0, 0);
        h.details.addView(makeHairline());
        h.card.addView(h.details);

        offlineCards.put(engineId, h);
        return h;
    }

    private void buildCloudPanel(LinearLayout parent) {
        LinearLayout providersCard = makeM3Card();

        TextView note = new TextView(this);
        note.setText(I18n.tr("Распознавание через интернет. Нужен ваш собственный API-ключ выбранного сервиса.",
                "Online recognition via your own API key. No model download needed.",
                "Reconocimiento online con tu clave API. Sin descargas."));
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        note.setTextColor(ModUiStyle.secondaryTextColor(this));
        note.setPadding(0, 0, 0, dp(10));
        providersCard.addView(note);

        providersCard.addView(makeHairline());
        providersCard.addView(createCloudProviderRow(
                GigaAmVoiceConfig.ENGINE_DEEPGRAM,
                "Deepgram Nova-3",
                I18n.tr("30+ языков · автопунктуация · быстрый",
                        "30+ languages · auto-punctuation · fast",
                        "30+ idiomas · puntuación automática")));
        providersCard.addView(makeHairline());
        providersCard.addView(createCloudProviderRow(
                GigaAmVoiceConfig.ENGINE_GROQ,
                "Groq Whisper v3 Turbo",
                I18n.tr("90+ языков · сверхбыстрый Whisper",
                        "90+ languages · ultra-fast Whisper",
                        "90+ idiomas · Whisper ultra rápido")));
        providersCard.addView(makeHairline());
        providersCard.addView(createCloudProviderRow(
                GigaAmVoiceConfig.ENGINE_ELEVENLABS,
                "ElevenLabs Scribe v2",
                I18n.tr("90+ языков · максимальная точность",
                        "90+ languages · highest accuracy",
                        "90+ idiomas · máxima precisión")));
        providersCard.addView(makeHairline());

        LinearLayout cloudLangRow = makeKeyValueRow(
                I18n.tr("Язык облачной диктовки", "Cloud dictation language", "Idioma en la nube"),
                out -> cloudLangValue = out,
                this::showCloudLanguageDialog);
        providersCard.addView(cloudLangRow);

        btnCloudKeys = makeM3Button(BTN_TONE_PRIMARY, ModUiIcons.Icon.KEY);
        btnCloudKeys.setText(I18n.tr("API-ключи и проверка связи", "API keys & connection test", "Claves API y prueba"));
        btnCloudKeys.setOnClickListener(v -> showCloudKeysDialog());
        providersCard.addView(btnCloudKeys, m3ButtonLp(10, 0));

        parent.addView(providersCard);
    }

    private LinearLayout createCloudProviderRow(String engineId, String name, String subtitle) {
        CloudRowHolder h = new CloudRowHolder();
        h.row = new LinearLayout(this);
        h.row.setOrientation(LinearLayout.HORIZONTAL);
        h.row.setGravity(Gravity.CENTER_VERTICAL);
        h.row.setMinimumHeight(dp(56));
        h.row.setPadding(0, dp(10), 0, dp(10));
        h.row.setClickable(true);
        h.row.setFocusable(true);
        h.row.setOnClickListener(v -> {
            GigaAmVoiceConfig.setEngine(this, engineId);
            refreshStatus();
        });

        h.radioDot = makeRadioIndicator();
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(20), dp(20));
        rlp.setMarginEnd(dp(12));
        h.row.addView(h.radioDot, rlp);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);

        TextView titleTv = new TextView(this);
        titleTv.setText(name);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        titleTv.setTypeface(mediumTypeface());
        titleTv.setTextColor(ModUiStyle.primaryTextColor(this));
        textCol.addView(titleTv);

        TextView subTv = new TextView(this);
        subTv.setText(subtitle);
        subTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subTv.setTextColor(ModUiStyle.secondaryTextColor(this));
        subTv.setPadding(0, dp(2), 0, 0);
        textCol.addView(subTv);

        h.row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        h.badge = makeBadgeView();
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(M3_BADGE_HEIGHT_DP));
        blp.setMarginStart(dp(8));
        h.row.addView(h.badge, blp);

        cloudRows.put(engineId, h);
        return h.row;
    }

    private void buildSystemPanel(LinearLayout parent) {
        LinearLayout card = makeM3Card();

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleTv = new TextView(this);
        titleTv.setText(I18n.tr("Встроенный SwiftKey / Google", "Built-in SwiftKey / Google", "Integrado SwiftKey / Google"));
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        titleTv.setTypeface(mediumTypeface());
        titleTv.setTextColor(ModUiStyle.primaryTextColor(this));
        top.addView(titleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        systemBadge = makeBadgeView();
        top.addView(systemBadge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(M3_BADGE_HEIGHT_DP)));
        card.addView(top);

        TextView desc = new TextView(this);
        desc.setText(I18n.tr(
                "Ничего не скачивает и не требует ключей. Качество, языки и пунктуация зависят от системного распознавания речи Google на телефоне.",
                "No model downloads or API keys required. Accuracy, languages, and punctuation depend on your device's Google speech service.",
                "No requiere descargas ni claves API. Depende del servicio de voz del sistema."));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        desc.setTextColor(ModUiStyle.secondaryTextColor(this));
        desc.setPadding(0, dp(8), 0, dp(2));
        card.addView(desc);

        btnSelectSystem = makeM3Button(BTN_TONE_PRIMARY, ModUiIcons.Icon.MIC);
        btnSelectSystem.setText(I18n.tr("Выбрать системный движок", "Use system engine", "Usar motor del sistema"));
        btnSelectSystem.setOnClickListener(v -> {
            GigaAmVoiceConfig.setEngine(this, GigaAmVoiceConfig.ENGINE_SYSTEM);
            refreshStatus();
        });
        card.addView(btnSelectSystem, m3ButtonLp(10, 0));

        parent.addView(card);
    }

    // -------------------------------------------------------------------------
    // Section 2: Behavior (Dictation mode, silence auto-stop, launch gestures)
    // -------------------------------------------------------------------------

    private void buildBehaviorCard(LinearLayout root) {
        LinearLayout card = makeM3Card();

        TextView modeTitle = makeRowLabel(I18n.tr("Вывод текста", "Text output mode", "Modo de texto"));
        card.addView(modeTitle);

        LinearLayout modeTrack = makeSegmentTrack();
        segStreamBtn = makeSegmentButton(I18n.tr("Стриминг", "Streaming", "En directo"), () -> {
            GigaAmVoiceConfig.setDictationMode(this, GigaAmVoiceConfig.MODE_STREAMING);
            refreshBehaviorControls();
        });
        segOnStopBtn = makeSegmentButton(I18n.tr("После записи", "After recording", "Al terminar"), () -> {
            GigaAmVoiceConfig.setDictationMode(this, GigaAmVoiceConfig.MODE_ON_STOP);
            refreshBehaviorControls();
        });
        modeTrack.addView(segStreamBtn, segmentItemLp());
        modeTrack.addView(segOnStopBtn, segmentItemLp());
        card.addView(modeTrack, segmentTrackLp(8, 0));

        modeHintView = new TextView(this);
        modeHintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        modeHintView.setTextColor(ModUiStyle.secondaryTextColor(this));
        modeHintView.setPadding(0, dp(6), 0, dp(2));
        card.addView(modeHintView);

        // Auto-stop timeout (shown ONLY in streaming mode so scope is crystal clear)
        silenceSection = new LinearLayout(this);
        silenceSection.setOrientation(LinearLayout.VERTICAL);
        silenceSection.setPadding(0, dp(12), 0, dp(2));

        TextView silTitle = makeRowLabel(I18n.tr(
                "Автостоп по тишине (только для стриминга)",
                "Auto-stop on silence (streaming only)",
                "Parada por silencio (solo en directo)"));
        silenceSection.addView(silTitle);

        LinearLayout silTrack = makeSegmentTrack();
        segSilNeverBtn = makeSegmentButton(I18n.tr("Вручную", "Manual", "Manual"), () -> {
            GigaAmVoiceConfig.setSilenceTimeoutMs(this, 0L);
            refreshBehaviorControls();
        });
        segSil3sBtn = makeSegmentButton(I18n.tr("3 сек", "3 s", "3 s"), () -> {
            GigaAmVoiceConfig.setSilenceTimeoutMs(this, 3000L);
            refreshBehaviorControls();
        });
        segSil5sBtn = makeSegmentButton(I18n.tr("5 сек", "5 s", "5 s"), () -> {
            GigaAmVoiceConfig.setSilenceTimeoutMs(this, 5000L);
            refreshBehaviorControls();
        });
        silTrack.addView(segSilNeverBtn, segmentItemLp());
        silTrack.addView(segSil3sBtn, segmentItemLp());
        silTrack.addView(segSil5sBtn, segmentItemLp());
        silenceSection.addView(silTrack, segmentTrackLp(8, 0));

        card.addView(silenceSection);

        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(12);
        divLp.bottomMargin = dp(2);
        card.addView(makeHairline(), divLp);

        card.addView(makeSwitchRow(
                I18n.tr("Диктовка по зажатию микрофона", "Hold mic button to dictate", "Mantener micrófono para dictar"),
                I18n.tr("Держите микрофон, пока говорите, и отпустите для вставки",
                        "Hold the mic while speaking, release to insert",
                        "Mantén pulsado mientras hablas y suelta para insertar"),
                GigaAmVoiceConfig.isHoldToTalk(this),
                checked -> GigaAmVoiceConfig.setHoldToTalk(this, checked)));

        card.addView(makeHairline());

        card.addView(makeSwitchRow(
                I18n.tr("Удержание правой части пробела", "Hold right side of spacebar", "Mantener lado derecho del espacio"),
                I18n.tr("Быстрый запуск диктовки прямо с пробела",
                        "Quickly trigger dictation right from the spacebar",
                        "Inicia el dictado desde la barra espaciadora"),
                GigaAmVoiceConfig.isSpacebarRightVoiceEnabled(this),
                checked -> GigaAmVoiceConfig.setSpacebarRightVoiceEnabled(this, checked)));

        root.addView(card);
    }

    // -------------------------------------------------------------------------
    // Section 3: Voice Overlay Panel
    // -------------------------------------------------------------------------

    private void buildOverlayCard(LinearLayout root) {
        LinearLayout card = makeM3Card();

        card.addView(makeSwitchRow(
                I18n.tr("Встроенная панель диктовки", "Built-in dictation panel", "Panel integrado de dictado"),
                I18n.tr("Стабильная панель с паузой, кнопками и быстрой сменой модели",
                        "Stable overlay with pause, actions, and quick model switcher",
                        "Panel estable con pausa, acciones y cambio rápido de modelo"),
                GigaAmVoiceConfig.isVoiceOverlayEnabled(this),
                checked -> {
                    GigaAmVoiceConfig.setVoiceOverlayEnabled(this, checked);
                    refreshOverlaySection();
                }));

        overlayDetailsBox = new LinearLayout(this);
        overlayDetailsBox.setOrientation(LinearLayout.VERTICAL);
        overlayDetailsBox.addView(makeHairline());

        LinearLayout presetRow = makeKeyValueRow(
                I18n.tr("Пресет и оформление", "Preset & appearance", "Preajuste y aspecto"),
                out -> overlayPresetValue = out,
                this::showOverlayPresetDialog);
        overlayDetailsBox.addView(presetRow);

        TextView editorTip = new TextView(this);
        editorTip.setText(I18n.tr(
                "Размер, кнопки и стиль можно менять вживую по кнопке редактирования на самой панели диктовки.",
                "Resize, reorder buttons, and change styles live via the edit button on the dictation panel.",
                "Puedes editar tamaño, botones y estilo desde el botón de edición del propio panel."));
        editorTip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        editorTip.setTextColor(ModUiStyle.secondaryTextColor(this));
        editorTip.setPadding(0, dp(2), 0, dp(2));
        overlayDetailsBox.addView(editorTip);

        Button btnReset = makeM3Button(BTN_TONE_DANGER, ModUiIcons.Icon.RESET);
        btnReset.setText(I18n.tr("Сбросить панель к стандарту", "Reset panel to standard", "Restablecer panel"));
        btnReset.setOnClickListener(v -> {
            VoiceOverlayLayout.reset(this);
            refreshStatus();
            Toast.makeText(this, I18n.tr(
                    "Панель диктовки сброшена к стандарту",
                    "Dictation panel reset to Standard",
                    "Panel restablecido al estándar"), Toast.LENGTH_SHORT).show();
        });
        overlayDetailsBox.addView(btnReset, m3ButtonLp(10, 0));

        card.addView(overlayDetailsBox);
        root.addView(card);
    }

    // -------------------------------------------------------------------------
    // Section 4: Microphone & Cleanup
    // -------------------------------------------------------------------------

    private void buildAudioCleanupCard(LinearLayout root) {
        LinearLayout card = makeM3Card();

        card.addView(makeSwitchRow(
                I18n.tr("Фильтр слов-паразитов в тишине", "Silence hallucination filter", "Filtro de palabras en silencio"),
                I18n.tr("Убирает случайные «Mm-hmm», «Ohhh», «Hmm» на паузах. Может снижать чувствительность к тихому голосу.",
                        "Drops stray 'Mm-hmm', 'Ohhh', 'Hmm' during pauses. May reduce sensitivity to quiet speech.",
                        "Elimina 'Mm-hmm', 'Ohhh', 'Hmm' en pausas. Puede reducir la sensibilidad a voz baja."),
                GigaAmVoiceConfig.isSilenceHallucinationFilterEnabled(this),
                checked -> GigaAmVoiceConfig.setSilenceHallucinationFilterEnabled(this, checked)));

        card.addView(makeHairline());

        LinearLayout vadHeader = new LinearLayout(this);
        vadHeader.setOrientation(LinearLayout.HORIZONTAL);
        vadHeader.setGravity(Gravity.CENTER_VERTICAL);
        vadHeader.setPadding(0, dp(12), 0, dp(4));

        TextView vadTitle = makeRowLabel(I18n.tr("Порог шума микрофона (VAD)", "Mic noise gate (VAD)", "Umbral de ruido (VAD)"));
        vadHeader.addView(vadTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        vadBadge = makeBadgeView();
        vadHeader.addView(vadBadge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(M3_BADGE_HEIGHT_DP)));
        card.addView(vadHeader);

        int curVad = GigaAmVoiceConfig.getVadNoiseGateLevel(this);
        updateVadBadge(curVad);

        SeekBar vadSeek = new SeekBar(this);
        vadSeek.setMax(10);
        vadSeek.setProgress(curVad);
        vadSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                updateVadBadge(progress);
                if (fromUser) GigaAmVoiceConfig.setVadNoiseGateLevel(GigaAmSettingsActivity.this, progress);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        card.addView(vadSeek);

        TextView vadHint = new TextView(this);
        vadHint.setText(I18n.tr(
                "Отсекает фоновый шум. На 0 микрофон слышит даже тихий голос.",
                "Suppresses background noise. At 0, even quiet speech is captured.",
                "Filtra el ruido de fondo. En 0 capta incluso voz baja."));
        vadHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        vadHint.setTextColor(ModUiStyle.secondaryTextColor(this));
        vadHint.setPadding(0, dp(2), 0, 0);
        card.addView(vadHint);

        card.addView(makeHairline());

        Button btnDiagnostics = makeM3Button(BTN_TONE_SECONDARY, ModUiIcons.Icon.INFO);
        btnDiagnostics.setText(I18n.tr(
                "Диагностика и лог голоса",
                "Voice diagnostics & log",
                "Diagnóstico y registro de voz"));
        btnDiagnostics.setOnClickListener(v -> showDiagnosticsDialog());
        card.addView(btnDiagnostics, m3ButtonLp(10, 0));

        root.addView(card);
    }

    private void buildSharedAccessBanner(LinearLayout root) {
        boolean dark = ModUiStyle.isDark(this);
        sharedAccessBanner = new LinearLayout(this);
        sharedAccessBanner.setOrientation(LinearLayout.VERTICAL);
        sharedAccessBanner.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(16));
        bg.setColor(dark ? 0xFF332610 : 0xFFFFF8E1);
        bg.setStroke(dp(1), dark ? 0xFF854D0E : 0xFFF59E0B);
        sharedAccessBanner.setBackground(bg);

        TextView title = new TextView(this);
        title.setText(I18n.tr(
                "Найдена папка Download/GigaAM — нужен доступ к файлам",
                "Download/GigaAM folder found — All Files Access required",
                "Carpeta Download/GigaAM encontrada — se requiere acceso"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(dark ? 0xFFFDE68A : 0xFF92400E);
        sharedAccessBanner.addView(title);

        TextView desc = new TextView(this);
        desc.setText(I18n.tr(
                "После переустановки Android скрывает уже скачанные модели (TinyASR / GigaAM) в общей папке Download/GigaAM. Выдайте «Доступ ко всем файлам», чтобы подключить их без повторного скачивания.",
                "After reinstalling, Android hides existing models (TinyASR / GigaAM) in Download/GigaAM. Grant All Files Access to reconnect them without re-downloading.",
                "Tras reinstalar, Android oculta los modelos en Download/GigaAM. Concede Acceso a todos los archivos para reconectarlos."));
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        desc.setTextColor(dark ? 0xFFFEF3C7 : 0xFF78350F);
        desc.setPadding(0, dp(4), 0, dp(10));
        sharedAccessBanner.addView(desc);

        Button grantBtn = makeM3Button(BTN_TONE_PRIMARY, ModUiIcons.Icon.ARCHIVE);
        grantBtn.setText(I18n.tr(
                "Выдать доступ ко всем файлам",
                "Grant All Files Access",
                "Conceder acceso a todos los archivos"));
        grantBtn.setOnClickListener(v -> {
            GigaAmVoiceConfig.setUseSharedFolder(this, true);
            if (swSharedFolder != null) swSharedFolder.setChecked(true);
            requestAllFilesAccess();
        });
        sharedAccessBanner.addView(grantBtn);

        sharedAccessBanner.setVisibility(View.GONE);
        root.addView(sharedAccessBanner, cardMarginLp(0, 10));
    }

    private void maybePromptAllFilesAccess() {
        if (promptedAllFilesAccess || isFinishing()) return;
        if (!GigaAmVoiceConfig.hasHiddenSharedModelsHint(this)) return;
        if (GigaAmVoiceConfig.isSelectedModelReady(this)) return;
        promptedAllFilesAccess = true;
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr(
                        "Найдена папка Download/GigaAM",
                        "Download/GigaAM folder detected",
                        "Carpeta Download/GigaAM detectada"))
                .setMessage(I18n.tr(
                        "На устройстве уже есть общая папка Download/GigaAM с моделями (TinyASR / GigaAM), но после переустановки Android закрыл доступ к ней.\n\nВыдать «Доступ ко всем файлам», чтобы клавиатура сразу увидела модели без повторного скачивания?",
                        "A shared Download/GigaAM folder already exists on this device, but Android revoked file access after reinstall.\n\nGrant All Files Access so the keyboard can immediately use your downloaded models?",
                        "Ya existe la carpeta Download/GigaAM, pero Android revocó el acceso tras reinstalar.\n\n¿Conceder Acceso a todos los archivos?"))
                .setPositiveButton(I18n.tr("Выдать доступ", "Grant access", "Conceder"), (d, w) -> {
                    GigaAmVoiceConfig.setUseSharedFolder(this, true);
                    if (swSharedFolder != null) swSharedFolder.setChecked(true);
                    requestAllFilesAccess();
                })
                .setNegativeButton(I18n.tr("Позже", "Later", "Más tarde"), null)
                .show();
    }

    private void showDiagnosticsDialog() {
        String report = GigaAmVoiceConfig.buildDiagnosticsReport(this);
        TextView tv = new TextView(this);
        tv.setText(report);
        tv.setTextIsSelectable(true);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setPadding(dp(18), dp(12), dp(18), dp(12));
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Диагностика голосового ввода", "Voice diagnostics", "Diagnóstico de voz"))
                .setView(sv)
                .setPositiveButton(I18n.tr("Копировать", "Copy", "Copiar"), (d, w) -> {
                    try {
                        android.content.ClipboardManager cm =
                                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("SwiftKey Voice Diagnostics", report));
                            Toast.makeText(this, I18n.tr("Скопировано в буфер", "Copied to clipboard", "Copiado"), Toast.LENGTH_SHORT).show();
                        }
                    } catch (Throwable ignored) {}
                })
                .setNeutralButton(I18n.tr("Сохранить TXT", "Save TXT", "Guardar TXT"), (d, w) -> {
                    new Thread(() -> {
                        try {
                            File dir = getExternalFilesDir(null);
                            if (dir == null) dir = getCacheDir();
                            File logs = new File(dir, "swiftkey-logs");
                            logs.mkdirs();
                            String stamp = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(new java.util.Date());
                            File out = new File(logs, "voice-diag-" + stamp + ".txt");
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                fos.write(report.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            }
                            runOnUiThread(() -> Toast.makeText(this,
                                    I18n.tr("Сохранено: ", "Saved: ", "Guardado: ") + out.getAbsolutePath(),
                                    Toast.LENGTH_LONG).show());
                        } catch (Throwable t) {
                            runOnUiThread(() -> Toast.makeText(this, "Error: " + t.getMessage(), Toast.LENGTH_LONG).show());
                        }
                    }).start();
                })
                .setNegativeButton(I18n.tr("Закрыть", "Close", "Cerrar"), null)
                .show();
    }

    // -------------------------------------------------------------------------
    // Refresh & State Sync
    // -------------------------------------------------------------------------

    private void refreshStatus() {
        if (conflictBannerHost != null) {
            conflictBannerHost.removeAllViews();
            java.util.List<String> warnings = SwiftKeyConflictDetector.forGigaAmVoice(this);
            if (warnings.isEmpty()) {
                conflictBannerHost.setVisibility(View.GONE);
            } else {
                conflictBannerHost.addView(ModUiStyle.warningBanner(this, warnings));
                conflictBannerHost.setVisibility(View.VISIBLE);
            }
        }

        String curEngine = GigaAmVoiceConfig.getEngine(this);
        boolean busy = downloading.get();

        File onnxDir = GigaAmVoiceConfig.findModelDirectory(this);
        File ggufFile = GigaAmVoiceConfig.findGgufModelFile(this);
        String multiVariant = GigaAmVoiceConfig.getMultilingualVariant(this);
        String multiLabel = GigaAmVoiceConfig.getMultilingualVariantShortLabel(multiVariant);
        File multiLoc = GigaAmVoiceConfig.findMultilingualLocation(this, multiVariant);
        String multiSizeHint = GigaAmVoiceConfig.MULTILINGUAL_VARIANT_Q8.equals(multiVariant)
                ? I18n.tr("~795 МиБ", "~795 MiB", "~795 MiB")
                : (GigaAmVoiceConfig.MULTILINGUAL_VARIANT_ONNX.equals(multiVariant)
                ? I18n.tr("~757 МБ", "~757 MB", "~757 MB")
                : I18n.tr("~445 МиБ", "~445 MiB", "~445 MiB"));
        File tinyModel = GigaAmVoiceConfig.isTinyAsrReady(this) ? GigaAmVoiceConfig.findTinyAsrModelFile(this) : null;
        boolean tinyLidReady = GigaAmVoiceConfig.isTinyAsrLidReady(this);
        String tinyPack = GigaAmVoiceConfig.getTinyAsrPack(this);
        String tinyLang = GigaAmVoiceConfig.getTinyAsrLang(this);
        File ukDir = GigaAmVoiceConfig.findUkrainianModelDirectory(this);

        boolean hasDg = !GigaAmVoiceConfig.getDeepgramApiKey(this).isEmpty();
        boolean hasGq = !GigaAmVoiceConfig.getGroqApiKey(this).isEmpty();
        boolean hasEl = !GigaAmVoiceConfig.getElevenLabsApiKey(this).isEmpty();

        // Hero summary
        updateHeroCard(curEngine, tinyPack, tinyLang, tinyLidReady, multiLabel);

        // Prominent top All Files Access warning when Download/GigaAM exists but is blocked by Scoped Storage
        if (sharedAccessBanner != null) {
            boolean showBanner = GigaAmVoiceConfig.hasHiddenSharedModelsHint(this);
            sharedAccessBanner.setVisibility(showBanner ? View.VISIBLE : View.GONE);
        }
        maybePromptAllFilesAccess();

        // Quick Start card: show only when no offline model is installed yet
        if (quickStartCard != null) {
            boolean anyOfflineReady = (onnxDir != null)
                    || (ggufFile != null)
                    || (multiLoc != null)
                    || (tinyModel != null)
                    || (GigaAmVoiceConfig.hasUkrainian() && ukDir != null);
            quickStartCard.setVisibility(anyOfflineReady ? View.GONE : View.VISIBLE);
            if (btnQuickStartTiny != null) btnQuickStartTiny.setEnabled(!busy);
            if (btnQuickStartGiga != null) btnQuickStartGiga.setEnabled(!busy);
        }

        // Category tab visibility & styling
        refreshTabVisibility();

        // Offline engine cards
        updateOfflineCardState(GigaAmVoiceConfig.ENGINE_GIGAAM, curEngine,
                onnxDir != null ? I18n.tr("Установлена", "Installed", "Instalado") : I18n.tr("Не скачана", "Not downloaded", "Sin descargar"),
                onnxDir != null ? ModUiStyle.BADGE_OK : ModUiStyle.BADGE_NEUTRAL);
        if (onnxStorageHint != null) {
            onnxStorageHint.setText(I18n.tr("Файлы: ONNX-модель (4 файла) · ", "Files: ONNX model (4 files) · ", "Archivos: ONNX (4 archivos) · ")
                    + formatModelStatus(onnxDir));
        }
        if (btnDownloadOnnx != null) {
            btnDownloadOnnx.setText(onnxDir != null
                    ? I18n.tr("Переустановить", "Reinstall", "Reinstalar")
                    : I18n.tr("Скачать · ~247 МБ", "Download · ~247 MB", "Descargar · ~247 MB"));
            applyM3ButtonStyle(btnDownloadOnnx, onnxDir == null ? BTN_TONE_PRIMARY : BTN_TONE_SECONDARY, ModUiIcons.Icon.IMPORT);
            btnDownloadOnnx.setEnabled(!busy);
        }
        if (btnDeleteOnnx != null) {
            btnDeleteOnnx.setVisibility(onnxDir != null ? View.VISIBLE : View.GONE);
            btnDeleteOnnx.setEnabled(!busy);
        }

        // TinyASR card
        boolean tinyRuitUpdate = GigaAmVoiceConfig.isTinyAsrRuitUpdateAvailable(this);
        String tinyBadgeText;
        int tinyBadgeTone;
        if (tinyModel == null) {
            tinyBadgeText = I18n.tr("Не скачана", "Not downloaded", "Sin descargar");
            tinyBadgeTone = ModUiStyle.BADGE_NEUTRAL;
        } else if (tinyRuitUpdate) {
            tinyBadgeText = I18n.tr("Обновить до v2", "Update to v2", "Actualizar a v2");
            tinyBadgeTone = ModUiStyle.BADGE_WARN;
        } else if (tinyLidReady) {
            tinyBadgeText = "TinyLID ✓";
            tinyBadgeTone = ModUiStyle.BADGE_OK;
        } else {
            tinyBadgeText = I18n.tr("Без TinyLID", "No TinyLID", "Sin TinyLID");
            tinyBadgeTone = ModUiStyle.BADGE_WARN;
        }
        updateOfflineCardState(GigaAmVoiceConfig.ENGINE_TINYASR, curEngine, tinyBadgeText, tinyBadgeTone);
        if (tinyStorageHint != null) {
            tinyStorageHint.setText(I18n.tr("Файлы: Silero VAD + пак " + tinyPack + " + TinyLID (~3.7 МБ) · ",
                    "Files: Silero VAD + pack " + tinyPack + " + TinyLID (~3.7 MB) · ",
                    "Archivos: Silero VAD + " + tinyPack + " + TinyLID · ") + formatModelStatus(tinyModel));
        }
        if (tinyPackValue != null) {
            tinyPackValue.setText(tinyPack);
        }
        if (tinyLangValue != null) {
            tinyLangValue.setText(GigaAmVoiceConfig.formatTinyAsrLangShort(tinyLang));
        }
        if (btnDownloadTinyAsr != null) {
            boolean needPrimary = (tinyModel == null || !tinyLidReady || tinyRuitUpdate);
            btnDownloadTinyAsr.setText(tinyModel != null
                    ? (tinyRuitUpdate
                    ? I18n.tr("Обновить до v2 · ~32 МБ", "Update to v2 · ~32 MB", "Actualizar a v2 · ~32 MB")
                    : (tinyLidReady
                    ? I18n.tr("Переустановить", "Reinstall", "Reinstalar")
                    : I18n.tr("Докачать TinyLID", "Get TinyLID", "Bajar TinyLID")))
                    : I18n.tr("Скачать · ~37 МБ", "Download · ~37 MB", "Descargar · ~37 MB"));
            applyM3ButtonStyle(btnDownloadTinyAsr, needPrimary ? BTN_TONE_PRIMARY : BTN_TONE_SECONDARY, ModUiIcons.Icon.IMPORT);
            btnDownloadTinyAsr.setEnabled(!busy);
        }
        if (btnDeleteTinyAsr != null) {
            btnDeleteTinyAsr.setVisibility(tinyModel != null ? View.VISIBLE : View.GONE);
            btnDeleteTinyAsr.setEnabled(!busy);
        }

        // GGUF Dev card
        updateOfflineCardState(GigaAmVoiceConfig.ENGINE_GGUF, curEngine,
                ggufFile != null ? I18n.tr("Установлена", "Installed", "Instalado") : I18n.tr("Не скачана", "Not downloaded", "Sin descargar"),
                ggufFile != null ? ModUiStyle.BADGE_OK : ModUiStyle.BADGE_NEUTRAL);
        if (ggufStorageHint != null) {
            ggufStorageHint.setText(I18n.tr("Файл: GGUF Q8_0 (1 файл) · ", "File: GGUF Q8_0 (1 file) · ", "Archivo: GGUF Q8_0 · ")
                    + formatModelStatus(ggufFile));
        }
        if (btnDownloadGguf != null) {
            btnDownloadGguf.setText(ggufFile != null
                    ? I18n.tr("Переустановить", "Reinstall", "Reinstalar")
                    : I18n.tr("Скачать · ~250 МБ", "Download · ~250 MB", "Descargar · ~250 MB"));
            applyM3ButtonStyle(btnDownloadGguf, ggufFile == null ? BTN_TONE_PRIMARY : BTN_TONE_SECONDARY, ModUiIcons.Icon.IMPORT);
            btnDownloadGguf.setEnabled(!busy);
        }
        if (btnDeleteGguf != null) {
            btnDeleteGguf.setVisibility(ggufFile != null ? View.VISIBLE : View.GONE);
            btnDeleteGguf.setEnabled(!busy);
        }

        // Multilingual v2 card
        updateOfflineCardState(GigaAmVoiceConfig.ENGINE_MULTILINGUAL, curEngine,
                multiLoc != null ? (multiLabel + " ✓") : I18n.tr("Не скачана", "Not downloaded", "Sin descargar"),
                multiLoc != null ? ModUiStyle.BADGE_OK : ModUiStyle.BADGE_NEUTRAL);
        if (multiStorageHint != null) {
            multiStorageHint.setText(I18n.tr("Вариант " + multiLabel + " (" + multiSizeHint + ") · ",
                    "Variant " + multiLabel + " (" + multiSizeHint + ") · ",
                    "Variante " + multiLabel + " (" + multiSizeHint + ") · ") + formatModelStatus(multiLoc));
        }
        if (multiVariantValue != null) {
            multiVariantValue.setText(multiLabel + " (" + multiSizeHint + ")");
        }
        boolean multiIsGguf = GigaAmVoiceConfig.isMultilingualGgufVariant(multiVariant);
        if (multiLangRow != null && multiLangValue != null) {
            multiLangRow.setEnabled(!busy && multiIsGguf);
            multiLangRow.setAlpha(multiIsGguf ? 1.0f : 0.5f);
            if (multiIsGguf) {
                multiLangValue.setText(GigaAmVoiceConfig.getMultilingualLangDisplayLabel(
                        GigaAmVoiceConfig.getMultilingualLang(this)));
            } else {
                multiLangValue.setText(I18n.tr("Только авто (ONNX)", "Auto only (ONNX)", "Solo auto (ONNX)"));
            }
        }
        if (btnDownloadMultilingual != null) {
            btnDownloadMultilingual.setText(multiLoc != null
                    ? I18n.tr("Переустановить", "Reinstall", "Reinstalar")
                    : I18n.tr("Скачать " + multiLabel + " · " + multiSizeHint, "Download " + multiLabel + " · " + multiSizeHint, "Descargar " + multiLabel));
            applyM3ButtonStyle(btnDownloadMultilingual, multiLoc == null ? BTN_TONE_PRIMARY : BTN_TONE_SECONDARY, ModUiIcons.Icon.IMPORT);
            btnDownloadMultilingual.setEnabled(!busy);
        }
        if (btnDeleteMultilingual != null) {
            btnDeleteMultilingual.setVisibility(multiLoc != null ? View.VISIBLE : View.GONE);
            btnDeleteMultilingual.setEnabled(!busy);
        }

        // Ukrainian optional card
        if (offlineCards.containsKey(GigaAmVoiceConfig.ENGINE_UKRAINIAN)) {
            updateOfflineCardState(GigaAmVoiceConfig.ENGINE_UKRAINIAN, curEngine,
                    ukDir != null ? I18n.tr("Установлена", "Installed", "Instalado") : I18n.tr("Не скачана", "Not downloaded", "Sin descargar"),
                    ukDir != null ? ModUiStyle.BADGE_OK : ModUiStyle.BADGE_NEUTRAL);
            if (ukStorageHint != null) {
                ukStorageHint.setText("ONNX CTC · " + formatModelStatus(ukDir));
            }
            if (btnDownloadUk != null) {
                btnDownloadUk.setText(ukDir != null
                        ? I18n.tr("Переустановить", "Reinstall", "Reinstalar")
                        : I18n.tr("Скачать · ~225 МБ", "Download · ~225 MB", "Descargar · ~225 MB"));
                applyM3ButtonStyle(btnDownloadUk, ukDir == null ? BTN_TONE_PRIMARY : BTN_TONE_SECONDARY, ModUiIcons.Icon.IMPORT);
                btnDownloadUk.setEnabled(!busy);
            }
            if (btnDeleteUk != null) {
                btnDeleteUk.setVisibility(ukDir != null ? View.VISIBLE : View.GONE);
                btnDeleteUk.setEnabled(!busy);
            }
        }

        // Shared folder status & migrate button
        boolean sharedOn = GigaAmVoiceConfig.isUseSharedFolder(this);
        boolean hasAccess = GigaAmVoiceConfig.hasAllFilesAccess();
        if (sharedFolderHintView != null) {
            if (!sharedOn) {
                sharedFolderHintView.setText(I18n.tr(
                        "Сейчас модели сохраняются отдельно в приватной папке этой сборки.",
                        "Models are currently stored inside this build's private folder.",
                        "Los modelos se guardan en la carpeta privada de esta app."));
                sharedFolderHintView.setTextColor(ModUiStyle.secondaryTextColor(this));
            } else if (hasAccess) {
                sharedFolderHintView.setText(I18n.tr(
                        "Доступ выдан: модели читаются и сохраняются в Download/GigaAM.",
                        "Access granted: models are stored in Download/GigaAM.",
                        "Acceso concedido: los modelos se guardan en Download/GigaAM."));
                sharedFolderHintView.setTextColor(ModUiStyle.isDark(this) ? 0xFF6EE7B7 : 0xFF166534);
            } else {
                sharedFolderHintView.setText(I18n.tr(
                        "Нужен доступ ко всем файлам · нажмите здесь, чтобы выдать.",
                        "All Files Access required · tap here to grant permission.",
                        "Se requiere acceso a todos los archivos · pulsa aquí."));
                sharedFolderHintView.setTextColor(ModUiStyle.isDark(this) ? 0xFFFDE68A : 0xFF92400E);
            }
        }
        if (btnMigratePrivate != null) {
            boolean showMigrate = sharedOn && hasAccess && GigaAmVoiceConfig.hasPrivateModels(this);
            btnMigratePrivate.setVisibility(showMigrate ? View.VISIBLE : View.GONE);
            if (showMigrate) {
                long mb = Math.max(1L, Math.round(GigaAmVoiceConfig.privateModelsBytes(this) / 1048576.0));
                boolean dupOnly = GigaAmVoiceConfig.allPrivateModelsExistInShared(this);
                if (dupOnly) {
                    btnMigratePrivate.setText(I18n.tr(
                            "Очистить дубль · ~" + mb + " МБ",
                            "Clean duplicate · ~" + mb + " MB",
                            "Limpiar duplicado · ~" + mb + " MB"));
                    applyM3ButtonStyle(btnMigratePrivate, BTN_TONE_DANGER, ModUiIcons.Icon.TRASH);
                } else {
                    btnMigratePrivate.setText(I18n.tr(
                            "Перенести в Download/GigaAM · ~" + mb + " МБ",
                            "Move to Download/GigaAM · ~" + mb + " MB",
                            "Mover a Download/GigaAM · ~" + mb + " MB"));
                    applyM3ButtonStyle(btnMigratePrivate, BTN_TONE_SECONDARY, ModUiIcons.Icon.ARCHIVE);
                }
                btnMigratePrivate.setEnabled(!busy);
            }
        }
        if (btnBulkDeleteModels != null) {
            java.util.List<GigaAmVoiceConfig.DownloadedModelPack> packs =
                    GigaAmVoiceConfig.listDownloadedModelPacks(this);
            if (packs.isEmpty()) {
                btnBulkDeleteModels.setVisibility(View.GONE);
            } else {
                btnBulkDeleteModels.setVisibility(View.VISIBLE);
                long totalBytes = 0L;
                int extraCount = 0;
                for (GigaAmVoiceConfig.DownloadedModelPack p : packs) {
                    totalBytes += p.sizeBytes;
                    if (!p.active) extraCount++;
                }
                long mb = Math.max(1L, Math.round(totalBytes / 1048576.0));
                if (extraCount > 0) {
                    btnBulkDeleteModels.setText(I18n.tr(
                            "Массовое удаление пакетов (" + packs.size() + " · ~" + mb + " МБ)",
                            "Bulk delete model packs (" + packs.size() + " · ~" + mb + " MB)",
                            "Eliminar paquetes (" + packs.size() + " · ~" + mb + " MB)"));
                    applyM3ButtonStyle(btnBulkDeleteModels, BTN_TONE_DANGER, ModUiIcons.Icon.TRASH);
                } else {
                    btnBulkDeleteModels.setText(I18n.tr(
                            "Скачанные пакеты (" + packs.size() + " · ~" + mb + " МБ)",
                            "Downloaded packs (" + packs.size() + " · ~" + mb + " MB)",
                            "Paquetes descargados (" + packs.size() + " · ~" + mb + " MB)"));
                    applyM3ButtonStyle(btnBulkDeleteModels, BTN_TONE_SECONDARY, ModUiIcons.Icon.TRASH);
                }
                btnBulkDeleteModels.setEnabled(!busy);
            }
        }

        // Cloud rows
        updateCloudRow(GigaAmVoiceConfig.ENGINE_DEEPGRAM, curEngine, hasDg);
        updateCloudRow(GigaAmVoiceConfig.ENGINE_GROQ, curEngine, hasGq);
        updateCloudRow(GigaAmVoiceConfig.ENGINE_ELEVENLABS, curEngine, hasEl);
        if (cloudLangValue != null) {
            cloudLangValue.setText(cloudLanguageLabel(GigaAmVoiceConfig.getCloudLanguage(this)));
        }

        // System tab
        boolean sysSelected = GigaAmVoiceConfig.ENGINE_SYSTEM.equals(curEngine);
        if (systemBadge != null) {
            systemBadge.setText(sysSelected
                    ? I18n.tr("Выбран", "Selected", "Activo")
                    : I18n.tr("Доступен", "Available", "Disponible"));
            applyBadgeStyle(systemBadge, sysSelected ? ModUiStyle.BADGE_OK : ModUiStyle.BADGE_NEUTRAL);
        }
        if (btnSelectSystem != null) {
            btnSelectSystem.setVisibility(sysSelected ? View.GONE : View.VISIBLE);
        }

        // Behavior & Overlay sections
        refreshBehaviorControls();
        refreshOverlaySection();
        if (btnCancel != null) {
            btnCancel.setVisibility(busy ? View.VISIBLE : View.GONE);
        }
    }

    private void updateHeroCard(String curEngine, String tinyPack, String tinyLang, boolean tinyLidReady, String multiLabel) {
        if (heroEngineTitle == null || heroBadge == null || heroSummary == null) return;
        String title = GigaAmVoiceConfig.getEngineDisplayName(curEngine);
        if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(curEngine)) {
            String tinyBrand = GigaAmVoiceConfig.formatTinyAsrBrand(tinyPack);
            title = tinyBrand + " (" + tinyPack + " · " + GigaAmVoiceConfig.formatTinyAsrLangShort(tinyLang) + ")";
        } else if (GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(curEngine)) {
            title = "Multilingual v2 (" + multiLabel + ")";
        }
        heroEngineTitle.setText(title);

        boolean ready = !GigaAmVoiceConfig.isCustomEngineSelected(this) || GigaAmVoiceConfig.isSelectedModelReady(this);
        boolean dark = ModUiStyle.isDark(this);
        if (!ready) {
            boolean cloud = GigaAmVoiceConfig.isCloudEngine(curEngine);
            heroBadge.setText(cloud
                    ? I18n.tr("Нужен ключ", "Key needed", "Falta clave")
                    : I18n.tr("Не скачана", "Not downloaded", "Sin modelo"));
            applyBadgeStyle(heroBadge, ModUiStyle.BADGE_WARN);
            heroSummary.setText(cloud
                    ? I18n.tr("Нажмите здесь, чтобы добавить API-ключ. Пока работает системный ввод.",
                            "Tap here to add your API key. System voice input is used until then.",
                            "Pulsa aquí para añadir tu clave API.")
                    : I18n.tr("Нажмите здесь, чтобы скачать модель. Пока работает системный ввод.",
                            "Tap here to download the model. System voice input is used until then.",
                            "Pulsa aquí para descargar el modelo."));
            heroCard.setBackground(ModUiStyle.roundedRect(
                    dark ? 0xFF2B2314 : 0xFFFFF8E1, dp(M3_CARD_RADIUS_DP), dp(1), dark ? 0xFF6B4F1D : 0xFFFFD54F));
        } else if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(curEngine) && !tinyLidReady
                && GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE.equalsIgnoreCase(tinyLang)) {
            heroBadge.setText(I18n.tr("Без TinyLID", "No TinyLID", "Sin TinyLID"));
            applyBadgeStyle(heroBadge, ModUiStyle.BADGE_WARN);
            heroSummary.setText(I18n.tr("Модель готова, но для авто-языка по голосу докачайте TinyLID (~3.7 МБ).",
                    "Model ready, download TinyLID (~3.7 MB) for voice auto-language.",
                    "Modelo listo; descarga TinyLID (~3.7 MB) para auto-idioma por voz."));
            heroCard.setBackground(ModUiStyle.roundedRect(
                    ModUiStyle.cardBgColor(this), dp(M3_CARD_RADIUS_DP), dp(1), ModUiStyle.strokeColor(this)));
        } else {
            heroBadge.setText(I18n.tr("Готов", "Ready", "Listo"));
            applyBadgeStyle(heroBadge, ModUiStyle.BADGE_OK);
            heroSummary.setText(punctuationStatus(engineToLegacyId(curEngine)));
            heroCard.setBackground(ModUiStyle.roundedRect(
                    ModUiStyle.cardBgColor(this), dp(M3_CARD_RADIUS_DP), dp(1), ModUiStyle.strokeColor(this)));
        }
    }

    private void refreshTabVisibility() {
        styleSegmentState(tabOfflineBtn, activeTab == TAB_OFFLINE);
        styleSegmentState(tabCloudBtn, activeTab == TAB_CLOUD);
        styleSegmentState(tabSystemBtn, activeTab == TAB_SYSTEM);
        if (offlinePanel != null) offlinePanel.setVisibility(activeTab == TAB_OFFLINE ? View.VISIBLE : View.GONE);
        if (cloudPanel != null) cloudPanel.setVisibility(activeTab == TAB_CLOUD ? View.VISIBLE : View.GONE);
        if (systemPanel != null) systemPanel.setVisibility(activeTab == TAB_SYSTEM ? View.VISIBLE : View.GONE);
    }

    private void updateOfflineCardState(String engineId, String curEngine, String badgeText, int badgeTone) {
        EngineCardHolder h = offlineCards.get(engineId);
        if (h == null) return;
        boolean selected = engineId.equals(curEngine);
        boolean expanded = engineId.equals(expandedOfflineEngine);
        styleRadioIndicator(h.radioDot, selected);
        h.badge.setText(badgeText);
        applyBadgeStyle(h.badge, badgeTone);
        h.chevron.setImageDrawable(ModUiIcons.drawable(
                this,
                expanded ? ModUiIcons.Icon.ARROW_DOWN : ModUiIcons.Icon.ARROW_RIGHT,
                18,
                ModUiStyle.secondaryTextColor(this)));
        h.details.setVisibility(expanded ? View.VISIBLE : View.GONE);
        int border = selected ? ModUiStyle.accentColor(this) : ModUiStyle.strokeColor(this);
        int strokeW = selected ? Math.max(2, dp(2)) : dp(1);
        h.card.setBackground(ModUiStyle.roundedRect(ModUiStyle.cardBgColor(this), dp(M3_CARD_RADIUS_DP), strokeW, border));
    }

    private void updateCloudRow(String engineId, String curEngine, boolean hasKey) {
        CloudRowHolder h = cloudRows.get(engineId);
        if (h == null) return;
        styleRadioIndicator(h.radioDot, engineId.equals(curEngine));
        h.badge.setText(hasKey
                ? I18n.tr("Ключ есть", "Key set", "Clave OK")
                : I18n.tr("Нет ключа", "No key", "Sin clave"));
        applyBadgeStyle(h.badge, hasKey ? ModUiStyle.BADGE_OK : ModUiStyle.BADGE_WARN);
    }

    private void refreshBehaviorControls() {
        boolean streaming = GigaAmVoiceConfig.isStreamingMode(this);
        styleSegmentState(segStreamBtn, streaming);
        styleSegmentState(segOnStopBtn, !streaming);
        if (modeHintView != null) {
            modeHintView.setText(streaming
                    ? I18n.tr("Слова появляются в поле ввода сразу во время речи.",
                            "Words appear live as you speak.",
                            "Las palabras aparecen mientras hablas.")
                    : I18n.tr("Нажали микрофон, сказали фразу, нажали ещё раз: вставится готовый текст.",
                            "Tap mic, speak your phrase, tap again to insert the full result.",
                            "Pulsa el micrófono, habla y vuelve a pulsar para insertar el texto."));
        }
        if (silenceSection != null) {
            silenceSection.setVisibility(streaming ? View.VISIBLE : View.GONE);
        }
        long timeout = GigaAmVoiceConfig.getSilenceTimeoutMs(this);
        styleSegmentState(segSilNeverBtn, timeout != 3000L && timeout != 5000L);
        styleSegmentState(segSil3sBtn, timeout == 3000L);
        styleSegmentState(segSil5sBtn, timeout == 5000L);
    }

    private void refreshOverlaySection() {
        boolean enabled = GigaAmVoiceConfig.isVoiceOverlayEnabled(this);
        if (overlayDetailsBox != null) {
            overlayDetailsBox.setVisibility(enabled ? View.VISIBLE : View.GONE);
        }
        if (overlayPresetValue != null) {
            VoiceOverlayLayout ov = VoiceOverlayLayout.load(this);
            overlayPresetValue.setText(VoiceOverlayLayout.getPresetLabel(ov.presetId) + " · "
                    + VoiceOverlayLayout.getStyleLabel(ov.surfaceStyle) + " · "
                    + VoiceOverlayLayout.getHeightLabel(ov.heightMode));
        }
    }

    private void focusSelectedEngine() {
        String eng = GigaAmVoiceConfig.getEngine(this);
        activeTab = tabForEngine(eng);
        if (isOfflineEngine(eng)) {
            expandedOfflineEngine = eng;
        }
        refreshStatus();
        if (GigaAmVoiceConfig.isCloudEngine(eng)) {
            if (!GigaAmVoiceConfig.isSelectedModelReady(this)) {
                showCloudKeysDialog();
            } else {
                scrollToView(cloudPanel);
            }
            return;
        }
        EngineCardHolder h = offlineCards.get(eng);
        if (h != null) {
            scrollToView(h.card);
        }
    }

    private void scrollToView(View v) {
        if (mainScroll == null || v == null) return;
        mainScroll.post(() -> {
            int y = Math.max(0, v.getTop() - dp(24));
            mainScroll.smoothScrollTo(0, y);
        });
    }

    private void updateVadBadge(int level) {
        if (vadBadge == null) return;
        String text;
        int tone;
        if (level == 0) {
            text = I18n.tr("Выкл", "Off", "Off");
            tone = ModUiStyle.BADGE_NEUTRAL;
        } else if (level <= 3) {
            text = level + "/10 · " + I18n.tr("мягкий", "gentle", "suave");
            tone = ModUiStyle.BADGE_OK;
        } else if (level <= 6) {
            text = level + "/10 · " + I18n.tr("средний", "medium", "medio");
            tone = ModUiStyle.BADGE_OK;
        } else {
            text = level + "/10 · " + I18n.tr("сильный", "strong", "fuerte");
            tone = ModUiStyle.BADGE_WARN;
        }
        vadBadge.setText(text);
        applyBadgeStyle(vadBadge, tone);
    }

    // -------------------------------------------------------------------------
    // Material 3 UI Primitive Builders
    // -------------------------------------------------------------------------

    private Typeface mediumTypeface() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    private LinearLayout makeM3Card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(ModUiStyle.roundedRect(
                ModUiStyle.cardBgColor(this), dp(M3_CARD_RADIUS_DP), dp(1), ModUiStyle.strokeColor(this)));
        box.setPadding(dp(16), dp(14), dp(16), dp(14));
        return box;
    }

    private void addSectionHeader(LinearLayout root, String title, String subtitle, int topDp) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setTypeface(mediumTypeface());
        tv.setTextColor(ModUiStyle.accentColor(this));
        tv.setPadding(dp(4), dp(topDp), dp(4), dp(2));
        root.addView(tv);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subtitle);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sub.setTextColor(ModUiStyle.secondaryTextColor(this));
            sub.setPadding(dp(4), 0, dp(4), dp(10));
            root.addView(sub);
        }
    }

    private LinearLayout makeSegmentTrack() {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setGravity(Gravity.CENTER_VERTICAL);
        track.setBackground(ModUiStyle.roundedRect(
                ModUiStyle.secondaryBgColor(this), dp(M3_SEG_RADIUS_DP), dp(1), ModUiStyle.strokeColor(this)));
        track.setPadding(dp(3), dp(3), dp(3), dp(3));
        return track;
    }

    private LinearLayout.LayoutParams segmentTrackLp(int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(M3_SEG_HEIGHT_DP));
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private LinearLayout.LayoutParams segmentItemLp() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
    }

    private TextView makeSegmentButton(String text, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        tv.setPadding(dp(8), 0, dp(8), 0);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private void styleSegmentState(TextView tv, boolean active) {
        if (tv == null) return;
        if (active) {
            int accent = ModUiStyle.accentColor(this);
            tv.setBackground(ModUiStyle.roundedRect(accent, dp(M3_SEG_RADIUS_DP - 3), 0, 0));
            tv.setTextColor(ModUiStyle.onColor(accent));
            tv.setTypeface(mediumTypeface());
        } else {
            tv.setBackground(null);
            tv.setTextColor(ModUiStyle.secondaryTextColor(this));
            tv.setTypeface(Typeface.DEFAULT);
        }
    }

    private RadioDotView makeRadioIndicator() {
        RadioDotView v = new RadioDotView(this);
        styleRadioIndicator(v, false);
        return v;
    }

    private void styleRadioIndicator(RadioDotView dot, boolean selected) {
        if (dot == null) return;
        dot.setCheckedState(selected, ModUiStyle.accentColor(this), ModUiStyle.strokeColor(this));
    }

    private TextView makeBadgeView() {
        TextView tv = new TextView(this);
        tv.setSingleLine(true);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTypeface(mediumTypeface());
        tv.setMinHeight(dp(M3_BADGE_HEIGHT_DP));
        tv.setPadding(dp(10), 0, dp(10), 0);
        return tv;
    }

    private void applyBadgeStyle(TextView badgeView, int tone) {
        if (badgeView == null) return;
        boolean dark = ModUiStyle.isDark(this);
        int bg;
        int fg;
        if (tone == ModUiStyle.BADGE_OK) {
            bg = dark ? Color.parseColor("#16362B") : Color.parseColor("#DCFCE7");
            fg = dark ? Color.parseColor("#6EE7B7") : Color.parseColor("#166534");
        } else if (tone == ModUiStyle.BADGE_WARN) {
            bg = dark ? Color.parseColor("#3A2D16") : Color.parseColor("#FEF3C7");
            fg = dark ? Color.parseColor("#FDE68A") : Color.parseColor("#92400E");
        } else {
            bg = dark ? Color.parseColor("#2A2D37") : Color.parseColor("#E2E8F0");
            fg = dark ? Color.parseColor("#CBD5E1") : Color.parseColor("#475569");
        }
        badgeView.setTextColor(fg);
        badgeView.setBackground(ModUiStyle.roundedRect(bg, dp(M3_BADGE_RADIUS_DP), 0, 0));
    }

    private TextView makeDetailHint() {
        TextView tv = new TextView(this);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTextColor(ModUiStyle.secondaryTextColor(this));
        tv.setPadding(0, dp(10), 0, dp(6));
        return tv;
    }

    private TextView makeRowLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(mediumTypeface());
        tv.setTextColor(ModUiStyle.primaryTextColor(this));
        return tv;
    }

    private View makeHairline() {
        View v = new View(this);
        v.setBackgroundColor(ModUiStyle.strokeColor(this));
        v.setAlpha(0.55f);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1))));
        return v;
    }

    private interface TextViewConsumer {
        void accept(TextView tv);
    }

    private interface SwitchConsumer {
        void accept(Switch sw);
    }

    private interface BoolConsumer {
        void accept(boolean value);
    }

    private LinearLayout makeKeyValueRow(String label, TextViewConsumer valueOut, Runnable onClick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(0, dp(8), 0, dp(8));
        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> onClick.run());

        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        lbl.setTextColor(ModUiStyle.primaryTextColor(this));
        row.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView val = new TextView(this);
        val.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        val.setTextColor(ModUiStyle.accentColor(this));
        val.setTypeface(mediumTypeface());
        val.setPadding(dp(8), 0, dp(4), 0);
        row.addView(val);
        if (valueOut != null) valueOut.accept(val);

        ImageView chev = new ImageView(this);
        chev.setImageDrawable(ModUiIcons.drawable(this, ModUiIcons.Icon.ARROW_RIGHT, 18, ModUiStyle.secondaryTextColor(this)));
        chev.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        chev.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chev, new LinearLayout.LayoutParams(dp(18), dp(18)));

        return row;
    }

    private LinearLayout makeSwitchRow(String title, String subtitle, boolean checked, BoolConsumer onChange) {
        return makeSwitchRowWithRef(title, subtitle, checked, null, onChange);
    }

    private LinearLayout makeSwitchRowWithRef(
            String title, String subtitle, boolean checked, SwitchConsumer refOut, BoolConsumer onChange) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(mediumTypeface());
        tv.setTextColor(ModUiStyle.primaryTextColor(this));
        col.addView(tv);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(this);
            sub.setText(subtitle);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            sub.setTextColor(ModUiStyle.secondaryTextColor(this));
            sub.setPadding(0, dp(2), 0, 0);
            col.addView(sub);
        }

        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener((b, isChecked) -> onChange.accept(isChecked));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginStart(dp(10));
        row.addView(sw, slp);
        if (refOut != null) refOut.accept(sw);

        row.setOnClickListener(v -> sw.toggle());
        return row;
    }

    private Button makeM3Button(int tone, ModUiIcons.Icon icon) {
        Button b = new Button(this);
        applyM3ButtonStyle(b, tone, icon);
        return b;
    }

    private void applyM3ButtonStyle(Button b, int tone, ModUiIcons.Icon icon) {
        if (tone == BTN_TONE_PRIMARY) {
            ModUiStyle.stylePrimaryButton(b, this, M3_BTN_RADIUS_DP, icon);
        } else if (tone == BTN_TONE_DANGER) {
            ModUiStyle.styleDangerButton(b, this, M3_BTN_RADIUS_DP, icon);
        } else {
            ModUiStyle.styleSecondaryButton(b, this, M3_BTN_RADIUS_DP, icon);
        }
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        b.setTypeface(mediumTypeface());
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(M3_BTN_HEIGHT_DP));
        b.setMinimumHeight(dp(M3_BTN_HEIGHT_DP));
        b.setPadding(dp(14), 0, dp(14), 0);
        b.setCompoundDrawablePadding(dp(8));
    }

    private Button makeCompactActionButton(boolean primary, ModUiIcons.Icon icon) {
        return makeM3Button(primary ? BTN_TONE_PRIMARY : BTN_TONE_SECONDARY, icon);
    }

    private Button makeCompactDeleteButton() {
        Button b = makeM3Button(BTN_TONE_DANGER, ModUiIcons.Icon.TRASH);
        b.setText(I18n.tr("Удалить", "Delete", "Eliminar"));
        return b;
    }

    private LinearLayout makeActionRow(Button primaryBtn, Button deleteBtn) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(10);
        row.setLayoutParams(rlp);

        row.addView(primaryBtn, new LinearLayout.LayoutParams(0, dp(M3_BTN_HEIGHT_DP), 1f));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(M3_BTN_HEIGHT_DP), 1f);
        dlp.setMarginStart(dp(10));
        row.addView(deleteBtn, dlp);
        return row;
    }

    private LinearLayout.LayoutParams m3ButtonLp(int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(M3_BTN_HEIGHT_DP));
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private LinearLayout.LayoutParams cardMarginLp(int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private LinearLayout.LayoutParams wrapButtonLp(int topDp, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(topDp);
        lp.bottomMargin = dp(bottomDp);
        return lp;
    }

    private void configureWrapButton(Button btn, int minHeightDp) {
        btn.setSingleLine(false);
        btn.setMinHeight(dp(minHeightDp));
        btn.setMinimumHeight(dp(minHeightDp));
        btn.setPadding(dp(14), dp(8), dp(14), dp(8));
    }

    private int dp(int value) {
        return ModUiStyle.dp(this, value);
    }

    // -------------------------------------------------------------------------
    // Lifecycle & Helpers
    // -------------------------------------------------------------------------

    static int tabForEngine(String engine) {
        if (GigaAmVoiceConfig.isCloudEngine(engine)) return TAB_CLOUD;
        if (GigaAmVoiceConfig.ENGINE_SYSTEM.equals(engine)) return TAB_SYSTEM;
        return TAB_OFFLINE;
    }

    static boolean isOfflineEngine(String engine) {
        return tabForEngine(engine) == TAB_OFFLINE;
    }

    private static int engineToLegacyId(String engine) {
        if (GigaAmVoiceConfig.ENGINE_GGUF.equals(engine)) return 2;
        if (GigaAmVoiceConfig.ENGINE_MULTILINGUAL.equals(engine)) return 9;
        if (GigaAmVoiceConfig.ENGINE_TINYASR.equals(engine)) return 8;
        if (GigaAmVoiceConfig.ENGINE_UKRAINIAN.equals(engine)) return 4;
        if (GigaAmVoiceConfig.ENGINE_DEEPGRAM.equals(engine)) return 5;
        if (GigaAmVoiceConfig.ENGINE_GROQ.equals(engine)) return 6;
        if (GigaAmVoiceConfig.ENGINE_ELEVENLABS.equals(engine)) return 7;
        if (GigaAmVoiceConfig.ENGINE_SYSTEM.equals(engine)) return 3;
        return 1;
    }

    private static String findDefaultLangForPack(String pack) {
        for (String[] row : TINYASR_AUTHOR_PACKS) {
            if (row[0].equals(pack)) return row[2];
        }
        for (String[] row : TINYASR_PACKS) {
            if (row[0].equals(pack)) return row[2];
        }
        return "ru";
    }

    @Override
    protected void onResume() {
        super.onResume();
        GigaAmVoiceConfig.invalidateModelReadyCache();
        GigaAmVoiceConfig.refreshModelReadyAsync(this);
        if (heroEngineTitle != null) {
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

    private void showBulkDeleteModelsDialog() {
        if (downloading.get()) return;
        final java.util.List<GigaAmVoiceConfig.DownloadedModelPack> packs =
                GigaAmVoiceConfig.listDownloadedModelPacks(this);
        if (packs.isEmpty()) {
            Toast.makeText(this,
                    I18n.tr("Скачанных пакетов нет", "No downloaded packs", "No hay paquetes descargados"),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final int n = packs.size();
        final CharSequence[] labels = new CharSequence[n];
        final boolean[] checked = new boolean[n];
        boolean hasInactive = false;
        for (GigaAmVoiceConfig.DownloadedModelPack p : packs) {
            if (!p.active) {
                hasInactive = true;
                break;
            }
        }
        for (int i = 0; i < n; i++) {
            GigaAmVoiceConfig.DownloadedModelPack p = packs.get(i);
            long mb = Math.max(1L, Math.round(p.sizeBytes / 1048576.0));
            String tag = p.active ? I18n.tr(" · активная", " · active", " · activo") : "";
            String scope = p.isPrivate ? I18n.tr(" · app", " · app", " · app") : "";
            labels[i] = p.title + " (~" + mb + " " + I18n.tr("МБ", "MB", "MB") + tag + scope + ")";
            // Pre-select unused ("extra") packs automatically while keeping the active pack safe.
            checked[i] = hasInactive && !p.active;
        }

        final boolean finalHasInactive = hasInactive;
        final AlertDialog[] dialogRef = new AlertDialog[1];
        Runnable updateButtons = () -> {
            AlertDialog dlg = dialogRef[0];
            if (dlg == null) return;
            int selCount = 0;
            long selBytes = 0L;
            for (int i = 0; i < n; i++) {
                if (checked[i]) {
                    selCount++;
                    selBytes += packs.get(i).sizeBytes;
                }
            }
            Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
            if (pos != null) {
                pos.setEnabled(selCount > 0);
                long mb = Math.max(1L, Math.round(selBytes / 1048576.0));
                pos.setText(selCount > 0
                        ? I18n.tr("Удалить (" + selCount + " · ~" + mb + " МБ)",
                                "Delete (" + selCount + " · ~" + mb + " MB)",
                                "Eliminar (" + selCount + " · ~" + mb + " MB)")
                        : I18n.tr("Удалить", "Delete", "Eliminar"));
            }
            Button neu = dlg.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neu != null) {
                boolean allSelected = (selCount == n);
                if (allSelected) {
                    neu.setText(finalHasInactive
                            ? I18n.tr("Только лишние", "Unused only", "Solo sobrantes")
                            : I18n.tr("Снять все", "Unselect all", "Quitar todos"));
                } else {
                    neu.setText(I18n.tr("Выбрать все", "Select all", "Seleccionar todos"));
                }
            }
        };

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Массовое удаление пакетов", "Bulk delete model packs", "Eliminar paquetes"))
                .setMultiChoiceItems(labels, checked, (d, which, isChecked) -> {
                    checked[which] = isChecked;
                    updateButtons.run();
                })
                .setPositiveButton(I18n.tr("Удалить", "Delete", "Eliminar"), (d, w) -> {
                    int deletedCount = 0;
                    long freedBytes = 0L;
                    for (int i = 0; i < n; i++) {
                        if (!checked[i]) continue;
                        GigaAmVoiceConfig.DownloadedModelPack p = packs.get(i);
                        if (GigaAmVoiceConfig.deleteDownloadedModelPack(this, p)) {
                            deletedCount++;
                            freedBytes += p.sizeBytes;
                        }
                    }
                    long freedMb = Math.max(1L, Math.round(freedBytes / 1048576.0));
                    Toast.makeText(this,
                            deletedCount > 0
                                    ? I18n.tr("Удалено пакетов: " + deletedCount + " (~" + freedMb + " МБ)",
                                            "Deleted packs: " + deletedCount + " (~" + freedMb + " MB)",
                                            "Paquetes eliminados: " + deletedCount + " (~" + freedMb + " MB)")
                                    : I18n.tr("Не удалось удалить выбранные пакеты",
                                            "Failed to delete selected packs",
                                            "No se pudieron eliminar"),
                            Toast.LENGTH_SHORT).show();
                    refreshStatus();
                })
                .setNeutralButton(I18n.tr("Выбрать все", "Select all", "Seleccionar todos"), null)
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .create();
        dialogRef[0] = dialog;
        dialog.setOnShowListener(d -> {
            updateButtons.run();
            Button neu = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (neu != null) {
                neu.setOnClickListener(v -> {
                    int selCount = 0;
                    for (boolean c : checked) if (c) selCount++;
                    boolean selectAll = selCount < n;
                    android.widget.ListView lv = dialog.getListView();
                    for (int i = 0; i < n; i++) {
                        boolean next = selectAll ? true : (finalHasInactive && !packs.get(i).active);
                        checked[i] = next;
                        if (lv != null) lv.setItemChecked(i, next);
                    }
                    updateButtons.run();
                });
            }
        });
        dialog.show();
    }

    private void confirmDeleteModel(String modelName, File location, Callable<Boolean> action) {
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
                : I18n.tr("Download/GigaAM", "Download/GigaAM", "Download/GigaAM");
        return I18n.tr("установлена", "installed", "instalado") + " (" + scope + ")";
    }

    static String punctuationStatus(int id) {
        switch (id) {
            case 4: return I18n.tr("Офлайн · только украинский · без пунктуации", "Offline · Ukrainian only · no punctuation", "Sin conexión · solo ucraniano · sin puntuación");
            case 2: return I18n.tr("Офлайн · RU/EN · автопунктуация · формат GGUF", "Offline · RU/EN · auto-punctuation · GGUF", "Sin conexión · RU/EN · puntuación automática · GGUF");
            case 9: return I18n.tr("Офлайн · 21 язык с автоопределением · автопунктуация", "Offline · 21 languages with auto-detect · auto-punctuation", "Sin conexión · 21 idiomas · puntuación automática");
            case 8: return I18n.tr("Офлайн · ~37 МБ · сверхбыстрый · автопунктуация и TinyLID", "Offline · ~37 MB · ultra-fast · auto-punctuation & TinyLID", "Sin conexión · ~37 MB · ultra rápido · TinyLID");
            case 5: return I18n.tr("Облако Deepgram Nova-3 · 30+ языков · автопунктуация", "Cloud Deepgram Nova-3 · 30+ languages · auto-punctuation", "Nube Deepgram Nova-3 · 30+ idiomas · puntuación automática");
            case 6: return I18n.tr("Облако Groq Whisper v3 Turbo · 90+ языков · сверхбыстрый", "Cloud Groq Whisper v3 Turbo · 90+ languages · ultra-fast", "Nube Groq Whisper v3 Turbo · 90+ idiomas · muy rápido");
            case 7: return I18n.tr("Облако ElevenLabs Scribe v2 · 90+ языков · макс. точность", "Cloud ElevenLabs Scribe v2 · 90+ languages · high accuracy", "Nube ElevenLabs Scribe v2 · 90+ idiomas · alta precisión");
            case 3: return I18n.tr("Системный сервис Google · без скачивания моделей", "Google system service · no model downloads", "Servicio del sistema · sin descargas");
            default: return I18n.tr("Офлайн · RU/EN · автопунктуация · макс. качество для русского", "Offline · RU/EN · auto-punctuation · best for Russian", "Sin conexión · RU/EN · puntuación automática");
        }
    }

    // -------------------------------------------------------------------------
    // Dialogs (Cloud Keys, Cloud Language, Overlay Presets, Model Options)
    // -------------------------------------------------------------------------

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
        header.setGravity(Gravity.CENTER_VERTICAL);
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
        ModUiStyle.styleSecondaryButton(pingBtn, this, 8, ModUiIcons.Icon.SEARCH);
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

    private void showOverlayPresetDialog() {
        VoiceOverlayLayout cur = VoiceOverlayLayout.load(this);
        String[] presets = VoiceOverlayLayout.ALL_PRESETS;
        String[] labels = {
                I18n.tr("Стандарт · классическая раскладка", "Standard · classic full layout", "Estándar · clásico"),
                I18n.tr("Минимализм · компактная капсула", "Minimal · compact capsule", "Minimal · cápsula compacta"),
                I18n.tr("Редактор · вставка, отмена, знаки, отправка", "Editor · paste, undo, punct, send", "Editor · edición avanzada"),
                I18n.tr("Одна рука · крупная пауза справа, Стекло", "One-hand · large right pause, Glass", "Una mano · pausa grande")
        };
        int checked = 0;
        for (int i = 0; i < presets.length; i++) {
            if (presets[i].equals(cur.presetId)) {
                checked = i;
                break;
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Пресет панели диктовки", "Dictation panel preset", "Preajuste del panel"))
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    VoiceOverlayLayout next = VoiceOverlayLayout.forPreset(presets[which]);
                    VoiceOverlayLayout.save(this, next);
                    refreshStatus();
                    dialog.dismiss();
                    Toast.makeText(this, I18n.tr("Применён пресет: ", "Preset applied: ", "Aplicado: ")
                            + VoiceOverlayLayout.getPresetLabel(next.presetId), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(I18n.tr("Закрыть", "Close", "Cerrar"), null)
                .show();
    }

    private void showMultilingualVariantDialog() {
        final String[] variants = {
                GigaAmVoiceConfig.MULTILINGUAL_VARIANT_Q4,
                GigaAmVoiceConfig.MULTILINGUAL_VARIANT_Q8,
                GigaAmVoiceConfig.MULTILINGUAL_VARIANT_ONNX
        };
        String cur = GigaAmVoiceConfig.getMultilingualVariant(this);
        int checked = 0;
        String[] labels = new String[variants.length];
        for (int i = 0; i < variants.length; i++) {
            if (variants[i].equals(cur)) checked = i;
            boolean ready = GigaAmVoiceConfig.isMultilingualVariantReady(this, variants[i]);
            String mark = ready ? " [✓]" : "";
            if (GigaAmVoiceConfig.MULTILINGUAL_VARIANT_Q4.equals(variants[i])) {
                labels[i] = I18n.tr(
                        "Q4_K_M (~445 МиБ) · оптимально, WER 4.64%" + mark,
                        "Q4_K_M (~445 MiB) · best for phones, WER 4.64%" + mark,
                        "Q4_K_M (~445 MiB) · óptimo, WER 4.64%" + mark);
            } else if (GigaAmVoiceConfig.MULTILINGUAL_VARIANT_Q8.equals(variants[i])) {
                labels[i] = I18n.tr(
                        "Q8_0 (~795 МиБ) · макс. точность, больше ОЗУ" + mark,
                        "Q8_0 (~795 MiB) · max accuracy, heavier RAM" + mark,
                        "Q8_0 (~795 MiB) · máx. precisión, más RAM" + mark);
            } else {
                labels[i] = I18n.tr(
                        "ONNX INT8 (~757 МБ) · sherpa-onnx (4 файла)" + mark,
                        "ONNX INT8 (~757 MB) · sherpa-onnx (4 files)" + mark,
                        "ONNX INT8 (~757 MB) · sherpa-onnx (4 archivos)" + mark);
            }
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Формат GigaAM Multilingual v2", "GigaAM Multilingual v2 format", "Formato GigaAM Multilingual v2"))
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    GigaAmVoiceConfig.setMultilingualVariant(this, variants[which]);
                    dialog.dismiss();
                    refreshStatus();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void showMultilingualLangDialog() {
        if (!GigaAmVoiceConfig.isMultilingualGgufVariant(GigaAmVoiceConfig.getMultilingualVariant(this))) return;
        String[] codes = GigaAmVoiceConfig.MULTILINGUAL_LANG_CODES;
        String[] nativeLabels = GigaAmVoiceConfig.MULTILINGUAL_LANG_LABELS;
        final String[] values = new String[codes.length + 1];
        final String[] labels = new String[codes.length + 1];
        values[0] = GigaAmVoiceConfig.MULTILINGUAL_LANG_AUTO;
        labels[0] = GigaAmVoiceConfig.getMultilingualLangDisplayLabel(GigaAmVoiceConfig.MULTILINGUAL_LANG_AUTO);
        String cur = GigaAmVoiceConfig.getMultilingualLang(this);
        int checked = 0;
        for (int i = 0; i < codes.length; i++) {
            values[i + 1] = codes[i];
            labels[i + 1] = nativeLabels[i];
            if (codes[i].equals(cur)) checked = i + 1;
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Язык GigaAM Multilingual v2", "GigaAM Multilingual v2 language", "Idioma GigaAM Multilingual v2"))
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    GigaAmVoiceConfig.setMultilingualLang(this, values[which]);
                    dialog.dismiss();
                    refreshStatus();
                })
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void showTinyAsrPackDialog() {
        String curPack = GigaAmVoiceConfig.getTinyAsrPack(this);
        boolean curIsAuthor = false;
        for (String[] row : TINYASR_AUTHOR_PACKS) {
            if (row[0].equals(curPack)) {
                curIsAuthor = true;
                break;
            }
        }
        String[] labels = new String[TINYASR_PACKS.length];
        int checked = -1;
        for (int i = 0; i < TINYASR_PACKS.length; i++) {
            labels[i] = TINYASR_PACKS[i][0] + " · " + TINYASR_PACKS[i][1];
            if (TINYASR_PACKS[i][0].equals(curPack)) checked = i;
        }
        String authorBtn = I18n.tr(
                "★ Авторские (" + TINYASR_AUTHOR_PACKS.length + ")",
                "★ Author (" + TINYASR_AUTHOR_PACKS.length + ")",
                "★ Autor (" + TINYASR_AUTHOR_PACKS.length + ")");
        if (curIsAuthor) {
            authorBtn = "✓ " + authorBtn;
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Языковой пак TinyASR", "TinyASR language pack", "Paquete de idioma TinyASR"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    String pack = TINYASR_PACKS[which][0];
                    GigaAmVoiceConfig.setTinyAsrPack(this, pack);
                    d.dismiss();
                    refreshStatus();
                })
                .setNeutralButton(authorBtn, (d, w) -> showTinyAsrAuthorPackDialog())
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void showTinyAsrAuthorPackDialog() {
        String curPack = GigaAmVoiceConfig.getTinyAsrPack(this);
        String[] labels = new String[TINYASR_AUTHOR_PACKS.length];
        int checked = -1;
        for (int i = 0; i < TINYASR_AUTHOR_PACKS.length; i++) {
            labels[i] = TINYASR_AUTHOR_PACKS[i][1];
            if (TINYASR_AUTHOR_PACKS[i][0].equals(curPack)) checked = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Авторские модели TinyASR", "Author & community TinyASR packs", "Modelos de autor TinyASR"))
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    String pack = TINYASR_AUTHOR_PACKS[which][0];
                    GigaAmVoiceConfig.setTinyAsrPack(this, pack);
                    d.dismiss();
                    refreshStatus();
                })
                .setNeutralButton(I18n.tr("← Назад", "← Back", "← Atrás"), (d, w) -> showTinyAsrPackDialog())
                .setNegativeButton(I18n.tr("Отмена", "Cancel", "Cancelar"), null)
                .show();
    }

    private void showTinyAsrLangDialog(String pack, String defaultLang) {
        String[] packLangs = GigaAmVoiceConfig.tinyAsrPackLangs(pack);
        String[] codes = new String[packLangs.length + 2];
        String[] labels = new String[packLangs.length + 2];
        codes[0] = GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE;
        labels[0] = GigaAmVoiceConfig.formatTinyAsrLangFull(GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE);
        codes[1] = GigaAmVoiceConfig.TINYASR_LANG_AUTO_LAYOUT;
        labels[1] = GigaAmVoiceConfig.formatTinyAsrLangFull(GigaAmVoiceConfig.TINYASR_LANG_AUTO_LAYOUT);
        String curLang = GigaAmVoiceConfig.getTinyAsrLang(this);
        int checked = GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE.equalsIgnoreCase(curLang) ? 0
                : (GigaAmVoiceConfig.TINYASR_LANG_AUTO_LAYOUT.equalsIgnoreCase(curLang) ? 1 : 2);
        for (int i = 0; i < packLangs.length; i++) {
            codes[i + 2] = packLangs[i];
            labels[i + 2] = packLangs[i].toUpperCase();
            if (packLangs[i].equalsIgnoreCase(curLang)) checked = i + 2;
            else if (i == 0 && packLangs[i].equalsIgnoreCase(defaultLang)
                    && !GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE.equalsIgnoreCase(curLang)
                    && !GigaAmVoiceConfig.TINYASR_LANG_AUTO_LAYOUT.equalsIgnoreCase(curLang)) checked = i + 2;
        }
        new AlertDialog.Builder(this)
                .setTitle(I18n.tr("Язык распознавания TinyASR", "TinyASR recognition language", "Idioma TinyASR"))
                .setSingleChoiceItems(labels, Math.min(checked, codes.length - 1), (d, which) -> {
                    String chosen = codes[which];
                    GigaAmVoiceConfig.setTinyAsrLang(this, chosen);
                    d.dismiss();
                    refreshStatus();
                    if (GigaAmVoiceConfig.TINYASR_LANG_AUTO_VOICE.equals(chosen)
                            && GigaAmVoiceConfig.isTinyAsrReady(this)
                            && !GigaAmVoiceConfig.isTinyAsrLidReady(this)) {
                        startTinyLidOnlyDownload();
                    }
                })
                .setNegativeButton(I18n.tr("Готово", "Done", "Listo"), (d, w) -> refreshStatus())
                .show();
    }

    // -------------------------------------------------------------------------
    // Model Downloads & Migration
    // -------------------------------------------------------------------------

    private void startPrivateMigration() {
        if (!downloading.compareAndSet(false, true)) return;
        final boolean dupOnly = GigaAmVoiceConfig.allPrivateModelsExistInShared(this);
        setProgressUi(false, 0, dupOnly
                ? I18n.tr("Очистка дубля...", "Cleaning duplicate...", "Limpiando duplicado...")
                : I18n.tr("Перенос модели в Download/GigaAM...", "Moving model to Download/GigaAM...", "Moviendo modelo a Download/GigaAM..."));
        scrollToView(progressCard);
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
        setProgressUi(true, 0, I18n.tr("Загрузка GigaAM v4...", "Downloading GigaAM v4...", "Descargando GigaAM v4..."));
        scrollToView(progressCard);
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
                        setProgressUi(true, pct, "GigaAM v4 [" + idx + "/" + ONNX_FILES.length + "] " + name + " (" + mb + ")");
                    });
                }
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("GigaAM v4 успешно скачана!", "GigaAM v4 downloaded!", "¡GigaAM v4 descargado!"));
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки GigaAM v4: ", "GigaAM v4 download failed: ", "Error al descargar GigaAM v4: ") + t.getMessage());
                    refreshStatus();
                });
            }
        }, "gigaam-onnx-dl").start();
    }

    private void startMultilingualDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        final String variant = GigaAmVoiceConfig.getMultilingualVariant(this);
        final String label = GigaAmVoiceConfig.getMultilingualVariantShortLabel(variant);
        setProgressUi(true, 0, I18n.tr("Загрузка Multilingual v2 (" + label + ")...", "Downloading Multilingual v2 (" + label + ")...", "Descargando Multilingual v2 (" + label + ")..."));
        scrollToView(progressCard);
        new Thread(() -> {
            File targetDir = GigaAmVoiceConfig.getTargetMultilingualDir(GigaAmSettingsActivity.this);
            if (!targetDir.exists()) targetDir.mkdirs();
            try {
                if (GigaAmVoiceConfig.isMultilingualGgufVariant(variant)) {
                    String name = GigaAmVoiceConfig.getMultilingualGgufFileName(variant);
                    File outFile = new File(targetDir, name);
                    downloadUrlToFile(MULTILINGUAL_GGUF_BASE_URL + name, outFile, (done, total) -> {
                        int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                        String mb = String.format(I18n.tr("%.1f / %.1f МБ", "%.1f / %.1f MB", "%.1f / %.1f MB"), done / 1048576f, Math.max(total, 1) / 1048576f);
                        setProgressUi(true, pct, "Multilingual v2 (" + label + ") " + mb);
                    });
                } else {
                    for (int i = 0; i < ONNX_FILES.length; i++) {
                        if (cancelled.get()) throw new RuntimeException(I18n.tr("Отменено пользователем", "Cancelled by the user", "Cancelado por el usuario"));
                        String name = ONNX_FILES[i];
                        File outFile = new File(targetDir, name);
                        final int idx = i + 1;
                        downloadUrlToFile(MULTILINGUAL_BASE_URL + name, outFile, (done, total) -> {
                            int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                            String mb = String.format(I18n.tr("%.1f / %.1f МБ", "%.1f / %.1f MB", "%.1f / %.1f MB"), done / 1048576f, Math.max(total, 1) / 1048576f);
                            setProgressUi(true, pct, "Multilingual v2 [" + idx + "/" + ONNX_FILES.length + "] " + name + " (" + mb + ")");
                        });
                    }
                }
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("Multilingual v2 (" + label + ") успешно скачана!", "Multilingual v2 (" + label + ") downloaded!", "¡Multilingual v2 (" + label + ") descargado!"));
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки Multilingual v2: ", "Multilingual v2 download failed: ", "Error al descargar Multilingual v2: ") + t.getMessage());
                    refreshStatus();
                });
            }
        }, "gigaam-multi-v2-dl").start();
    }

    private void startGgufDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        setProgressUi(true, 0, I18n.tr("Загрузка GigaAM v4 Dev...", "Downloading GigaAM v4 Dev...", "Descargando GigaAM v4 Dev..."));
        scrollToView(progressCard);
        new Thread(() -> {
            File targetDir = GigaAmVoiceConfig.getTargetGgufDir(GigaAmSettingsActivity.this);
            if (!targetDir.exists()) targetDir.mkdirs();
            File outFile = new File(targetDir, GGUF_FILE_NAME);
            try {
                downloadUrlToFile(GGUF_URL, outFile, (done, total) -> {
                    int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                    String mb = String.format(I18n.tr("%.1f / %.1f МБ", "%.1f / %.1f MB", "%.1f / %.1f MB"), done / 1048576f, Math.max(total, 1) / 1048576f);
                    setProgressUi(true, pct, "GigaAM v4 Dev (" + mb + ")");
                });
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("GigaAM v4 Dev успешно скачана!", "GigaAM v4 Dev downloaded!", "¡GigaAM v4 Dev descargado!"));
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки GigaAM v4 Dev: ", "GigaAM v4 Dev download failed: ", "Error al descargar GigaAM v4 Dev: ") + t.getMessage());
                    refreshStatus();
                });
            }
        }, "gigaam-gguf-dl").start();
    }

    private void startUkrainianDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        setProgressUi(true, 0, I18n.tr("Загрузка GigaAM Ukrainian...", "Downloading GigaAM Ukrainian...", "Descargando GigaAM Ukrainian..."));
        scrollToView(progressCard);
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
                    setProgressUi(false, 100, I18n.tr("GigaAM Ukrainian успешно скачана!", "GigaAM Ukrainian downloaded!", "¡GigaAM Ukrainian descargado!"));
                    refreshStatus();
                });
            } catch (Throwable t) {
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки Ukrainian: ", "Ukrainian download failed: ", "Error al descargar Ukrainian: ") + t.getMessage());
                    refreshStatus();
                });
            }
        }, "gigaam-uk-dl").start();
    }

    private void startTinyLidOnlyDownload() {
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        setProgressUi(true, 0, I18n.tr("Загрузка TinyLID (авто-язык, ~3.7 МБ)...", "Downloading TinyLID (~3.7 MB)...", "Descargando TinyLID (~3.7 MB)..."));
        scrollToView(progressCard);
        new Thread(() -> {
            File model = GigaAmVoiceConfig.findTinyAsrModelFile(GigaAmSettingsActivity.this);
            File targetDir = (model != null && model.getParentFile() != null)
                    ? model.getParentFile()
                    : GigaAmVoiceConfig.getTargetTinyAsrDir(GigaAmSettingsActivity.this);
            if (!targetDir.exists()) targetDir.mkdirs();
            try {
                File lidFile = new File(targetDir, GigaAmVoiceConfig.TINYASR_LID_FILE);
                downloadGzipUrlToFile(TINYASR_BASE_URL + "tinylid.bin.gz", lidFile, (done, total) -> {
                    int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                    String mb = String.format(I18n.tr("%.1f МБ", "%.1f MB", "%.1f MB"), done / 1048576f);
                    setProgressUi(true, pct, "TinyLID (" + mb + ")");
                });
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("TinyLID загружен! Автоопределение по голосу активно.", "TinyLID downloaded! Voice auto-language is ready.", "¡TinyLID descargado!"));
                    refreshStatus();
                });
            } catch (Throwable t) {
                android.util.Log.w("SwiftKeyGigaAM", "TinyLID download failed", t);
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки TinyLID: ", "TinyLID download failed: ", "Error al descargar TinyLID: ") + t.getMessage());
                    refreshStatus();
                });
            }
        }, "tinylid-dl").start();
    }

    private void startTinyAsrDownload() {
        if (GigaAmVoiceConfig.isTinyAsrReady(this)
                && !GigaAmVoiceConfig.isTinyAsrLidReady(this)
                && !GigaAmVoiceConfig.isTinyAsrRuitUpdateAvailable(this)) {
            startTinyLidOnlyDownload();
            return;
        }
        if (!downloading.compareAndSet(false, true)) return;
        cancelled.set(false);
        final String pack = GigaAmVoiceConfig.getTinyAsrPack(this);
        setProgressUi(true, 0, I18n.tr("Загрузка TinyASR (" + pack + ")...", "Downloading TinyASR (" + pack + ")...", "Descargando TinyASR (" + pack + ")..."));
        scrollToView(progressCard);
        new Thread(() -> {
            File targetDir = GigaAmVoiceConfig.getTargetTinyAsrDir(GigaAmSettingsActivity.this);
            if (!targetDir.exists()) targetDir.mkdirs();
            try {
                File vadFile = new File(targetDir, "silero_vad.onnx");
                downloadGzipUrlToFile(TINYASR_BASE_URL + "silero_vad.onnx.gz", vadFile, (done, total) -> {
                    int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                    setProgressUi(true, pct, "TinyASR [1/3] silero_vad.onnx");
                });
                File modelFile = new File(targetDir, GigaAmVoiceConfig.tinyAsrPackFileBase(pack) + ".tzf");
                String modelUrl = GigaAmVoiceConfig.resolveTinyAsrModelUrl(pack, TINYASR_BASE_URL);
                downloadGzipUrlToFile(modelUrl, modelFile, (done, total) -> {
                    int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                    String mb = String.format(I18n.tr("%.1f МБ", "%.1f MB", "%.1f MB"), done / 1048576f);
                    setProgressUi(true, pct, "TinyASR [2/3] " + pack + ".tzf (" + mb + ")");
                });
                File lidFile = new File(targetDir, GigaAmVoiceConfig.TINYASR_LID_FILE);
                downloadGzipUrlToFile(TINYASR_BASE_URL + "tinylid.bin.gz", lidFile, (done, total) -> {
                    int pct = total > 0 ? (int) ((done * 100L) / total) : 0;
                    String mb = String.format(I18n.tr("%.1f МБ", "%.1f MB", "%.1f MB"), done / 1048576f);
                    setProgressUi(true, pct, "TinyASR [3/3] tinylid.bin (" + mb + ")");
                });
                if (GigaAmVoiceConfig.TINYASR_PACK_RUIT.equals(pack)) {
                    GigaAmVoiceConfig.setTinyAsrRuitInstalledVersion(
                            GigaAmSettingsActivity.this, GigaAmVoiceConfig.TINYASR_RUIT_LATEST_VERSION);
                }
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 100, I18n.tr("TinyASR (" + pack + ") + TinyLID успешно скачаны!", "TinyASR (" + pack + ") + TinyLID downloaded!", "¡TinyASR (" + pack + ") + TinyLID descargado!"));
                    refreshStatus();
                });
            } catch (Throwable t) {
                android.util.Log.w("SwiftKeyGigaAM", "TinyASR download failed", t);
                mainHandler.post(() -> {
                    downloading.set(false);
                    setProgressUi(false, 0, I18n.tr("Ошибка загрузки TinyASR: ", "TinyASR download failed: ", "Error al descargar TinyASR: ") + t.getMessage());
                    refreshStatus();
                });
            }
        }, "tinyasr-dl").start();
    }

    private void downloadGzipUrlToFile(String urlStr, File dest, ProgressCb cb) throws Exception {
        File tmp = new File(dest.getParentFile(), dest.getName() + ".part");
        HttpURLConnection conn = openWithRedirects(urlStr, 0);
        try {
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new RuntimeException("HTTP " + code);
            }
            long totalCompressed = conn.getContentLengthLong();
            final long[] compressedRead = {0L};
            long lastUi = 0;
            InputStream raw = new BufferedInputStream(conn.getInputStream(), 65536) {
                @Override public int read(byte[] b, int off, int len) throws java.io.IOException {
                    int r = super.read(b, off, len);
                    if (r > 0) compressedRead[0] += r;
                    return r;
                }
            };
            try (GZIPInputStream gz = new GZIPInputStream(raw, 65536);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = gz.read(buf)) != -1) {
                    if (cancelled.get()) {
                        tmp.delete();
                        throw new RuntimeException(I18n.tr("Отменено", "Cancelled", "Cancelado"));
                    }
                    out.write(buf, 0, n);
                    long now = System.currentTimeMillis();
                    if (now - lastUi >= 200) {
                        lastUi = now;
                        cb.onProgress(compressedRead[0], totalCompressed);
                    }
                }
                out.flush();
            }
            cb.onProgress(compressedRead[0], totalCompressed);
            if (dest.exists()) dest.delete();
            if (!tmp.renameTo(dest)) {
                throw new RuntimeException(I18n.tr("Не удалось сохранить ", "Could not save ", "No se pudo guardar ") + dest.getName());
            }
        } finally {
            conn.disconnect();
        }
    }

    private void setProgressUi(boolean barVisible, int pct, String text) {
        mainHandler.post(() -> {
            if (progressCard != null) progressCard.setVisibility(View.VISIBLE);
            if (progressBar != null) {
                progressBar.setVisibility(barVisible ? View.VISIBLE : View.GONE);
                progressBar.setProgress(Math.max(0, Math.min(100, pct)));
            }
            if (progressText != null) progressText.setText(text);
            boolean busy = downloading.get();
            if (btnDownloadOnnx != null) btnDownloadOnnx.setEnabled(!busy);
            if (btnDownloadGguf != null) btnDownloadGguf.setEnabled(!busy);
            if (btnDownloadMultilingual != null) btnDownloadMultilingual.setEnabled(!busy);
            if (btnDownloadTinyAsr != null) btnDownloadTinyAsr.setEnabled(!busy);
            if (btnDownloadUk != null) btnDownloadUk.setEnabled(!busy);
            if (btnCancel != null) btnCancel.setVisibility(busy ? View.VISIBLE : View.GONE);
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
