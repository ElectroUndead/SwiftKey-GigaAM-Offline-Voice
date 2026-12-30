package app.morphe.extension.swiftkey.mods.tts;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.ModUiIcons;
import app.morphe.extension.swiftkey.ModUiStyle;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Compact Material 3 floating mini-player bar attached at the top of the IME {@code inputArea}
 * while TTS is speaking, offering chunk progress, 1-tap live speed cycling, and Stop.
 */
public final class TtsMiniPlayer {
    private static final String TAG_PLAYER = "swiftkey_reborn_tts_mini_player";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int[] SPEED_STEPS = {100, 125, 150, 200, 75};

    private static WeakReference<View> barRef = new WeakReference<>(null);
    private static WeakReference<TextView> statusRef = new WeakReference<>(null);
    private static WeakReference<TextView> speedRef = new WeakReference<>(null);

    private TtsMiniPlayer() {}

    public static int nextSpeedPercent(int currentPercent) {
        for (int i = 0; i < SPEED_STEPS.length; i++) {
            if (currentPercent == SPEED_STEPS[i]) {
                return SPEED_STEPS[(i + 1) % SPEED_STEPS.length];
            }
        }
        return 125;
    }

    public static String formatSpeedLabel(int percent) {
        float val = percent / 100f;
        if (percent % 100 == 0) return String.format(Locale.US, "%.1f×", val);
        if (percent % 10 == 0) return String.format(Locale.US, "%.1f×", val);
        return String.format(Locale.US, "%.2f×", val);
    }

    public static void showOrUpdate(InputMethodService ims, int currentChunkOneBased, int totalChunks) {
        if (ims == null || !ModSettings.ttsMiniPlayer()) return;
        MAIN.post(() -> {
            try {
                if (!ims.isInputViewShown()) return;
                Dialog dlg = ims.getWindow();
                if (dlg == null || dlg.getWindow() == null) return;
                ViewGroup inputArea = dlg.getWindow().getDecorView().findViewById(android.R.id.inputArea);
                if (inputArea == null) return;

                String label = buildStatusText(currentChunkOneBased, totalChunks);
                String speedText = formatSpeedLabel(ModSettings.ttsSpeechRatePercent());

                View existing = inputArea.findViewWithTag(TAG_PLAYER);
                if (existing != null && existing == barRef.get()) {
                    TextView st = statusRef.get();
                    if (st != null) st.setText(label);
                    TextView sp = speedRef.get();
                    if (sp != null) sp.setText(speedText);
                    return;
                }
                if (existing != null) inputArea.removeView(existing);

                boolean dark = ModUiStyle.isDark(ims);
                int accent = ModUiStyle.accentColor(ims);
                int barBg = dark ? Color.parseColor("#1A1E29") : Color.parseColor("#F5F7FC");
                int barStroke = dark ? Color.parseColor("#30384D") : Color.parseColor("#D1D9EC");
                int chipBg = dark ? Color.parseColor("#252B3B") : Color.parseColor("#E5ECF8");
                int primaryText = ModUiStyle.primaryTextColor(ims);

                LinearLayout bar = new LinearLayout(ims);
                bar.setTag(TAG_PLAYER);
                bar.setOrientation(LinearLayout.HORIZONTAL);
                bar.setGravity(Gravity.CENTER_VERTICAL);
                bar.setPadding(dp(ims, 10), dp(ims, 4), dp(ims, 8), dp(ims, 4));
                bar.setBackground(ModUiStyle.roundedRect(barBg, dp(ims, 16), dp(ims, 1), barStroke));
                bar.setClickable(true);
                bar.setElevation(dp(ims, 4));

                ImageView icon = new ImageView(ims);
                icon.setImageDrawable(ModUiIcons.drawable(ims, ModUiIcons.Icon.SPEAKER, 18, accent));
                LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(ims, 18), dp(ims, 18));
                icLp.setMarginEnd(dp(ims, 8));
                bar.addView(icon, icLp);

                TextView statusTv = new TextView(ims);
                statusTv.setText(label);
                statusTv.setTextColor(primaryText);
                statusTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                statusTv.setTypeface(Typeface.DEFAULT_BOLD);
                statusTv.setSingleLine(true);
                bar.addView(statusTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                TextView speedBtn = new TextView(ims);
                speedBtn.setText(speedText);
                speedBtn.setGravity(Gravity.CENTER);
                speedBtn.setTextColor(primaryText);
                speedBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                speedBtn.setTypeface(Typeface.DEFAULT_BOLD);
                speedBtn.setPadding(dp(ims, 10), dp(ims, 5), dp(ims, 10), dp(ims, 5));
                speedBtn.setBackground(ModUiStyle.roundedRect(chipBg, dp(ims, 11), dp(ims, 1), barStroke));
                speedBtn.setOnClickListener(v -> {
                    int next = nextSpeedPercent(ModSettings.ttsSpeechRatePercent());
                    ModSettings.preferences(ims).edit().putInt(ModSettings.TTS_SPEECH_RATE, next).apply();
                    speedBtn.setText(formatSpeedLabel(next));
                    TtsBridge.restartFromCurrentChunk(ims);
                });
                LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(ims, 30));
                spLp.setMarginEnd(dp(ims, 6));
                bar.addView(speedBtn, spLp);

                TextView stopBtn = new TextView(ims);
                stopBtn.setText(I18n.tr("■ Стоп", "■ Stop", "■ Parar"));
                stopBtn.setGravity(Gravity.CENTER);
                stopBtn.setTextColor(ModUiStyle.onColor(accent));
                stopBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                stopBtn.setTypeface(Typeface.DEFAULT_BOLD);
                stopBtn.setPadding(dp(ims, 11), dp(ims, 5), dp(ims, 11), dp(ims, 5));
                stopBtn.setBackground(ModUiStyle.roundedRect(accent, dp(ims, 11), 0, 0));
                stopBtn.setOnClickListener(v -> TtsBridge.stop());
                bar.addView(stopBtn, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, dp(ims, 30)));

                FrameLayout.LayoutParams bLp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(ims, 40), Gravity.TOP);
                int hMargin = dp(ims, 8);
                bLp.setMargins(hMargin, dp(ims, 4), hMargin, 0);
                inputArea.addView(bar, bLp);

                barRef = new WeakReference<>(bar);
                statusRef = new WeakReference<>(statusTv);
                speedRef = new WeakReference<>(speedBtn);
            } catch (Throwable ignored) {
            }
        });
    }

    public static void hide() {
        MAIN.post(() -> {
            View bar = barRef.get();
            if (bar != null && bar.getParent() instanceof ViewGroup) {
                try {
                    ((ViewGroup) bar.getParent()).removeView(bar);
                } catch (Throwable ignored) {
                }
            }
            barRef = new WeakReference<>(null);
            statusRef = new WeakReference<>(null);
            speedRef = new WeakReference<>(null);
        });
    }

    private static String buildStatusText(int current, int total) {
        String base = I18n.tr("Озвучка", "Reading", "Leyendo");
        if (total > 1) {
            return base + " · " + Math.max(1, current) + "/" + total;
        }
        return base;
    }

    private static int dp(Context ctx, int value) {
        return ModUiStyle.dp(ctx, value);
    }
}
