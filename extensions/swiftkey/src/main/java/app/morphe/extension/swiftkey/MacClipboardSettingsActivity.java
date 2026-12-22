package app.morphe.extension.swiftkey;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Locale;

/** Private activity, reached from SwiftKey settings, that pairs the keyboard with the Mac. */
public final class MacClipboardSettingsActivity extends Activity {
    private boolean dark;
    private boolean ru;
    private int textColor;
    private int mutedColor;
    private TextView status;

    private String t(String ruText, String enText) {
        return ru ? ruText : enText;
    }

    @Override public void onCreate(Bundle state) {
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        ru = locale != null && "ru".equalsIgnoreCase(locale.getLanguage());
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
            == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        textColor = dark ? Color.rgb(237, 242, 245) : Color.rgb(26, 37, 44);
        mutedColor = dark ? Color.rgb(167, 182, 191) : Color.rgb(88, 106, 116);
        buildScreen();
        testConnection();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String label, int size, boolean strong) {
        TextView view = new TextView(this);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(textColor);
        if (strong) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, dp(8), 0, dp(8));
        return view;
    }

    private Button button(String label, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setOnClickListener(click);
        return button;
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(dark ? Color.rgb(16, 24, 31) : Color.WHITE);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(20) + insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                dp(20) + insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = button("‹", view -> finish());
        back.setContentDescription(t("Назад", "Back"));
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.addView(text(t("Буфер обмена с Mac", "Clipboard with Mac"), 21, true), new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView intro = text(t(
            "Текст, скопированный на телефоне, появится на Mac. Текст с Mac будет готов к вставке здесь при открытии клавиатуры. "
                + "Конфиденциальные данные Android (например, пароли из менеджера паролей) остаются на телефоне. "
                + "Работает в одной сети Wi-Fi или через Tailscale.",
            "Text copied on this phone will appear on your Mac. Text copied on the Mac is ready to paste here when the keyboard opens. "
                + "Items marked as sensitive by Android (for example passwords from a password manager) stay on the phone. "
                + "Works on the same Wi-Fi network or through Tailscale."), 15, false);
        intro.setTextColor(mutedColor);
        body.addView(intro);
        status = text("", 16, true);
        body.addView(status);
        body.addView(button(t("Вставить код сопряжения", "Paste pairing code"), view -> pasteCode()));
        body.addView(button(t("Проверить подключение", "Test connection"), view -> testConnection()));
        body.addView(button(t("Отвязать Mac", "Unpair"), view -> new AlertDialog.Builder(this)
            .setTitle(t("Отвязать Mac?", "Unpair Mac?"))
            .setMessage(t("Синхронизация буфера остановится, пока вы снова не вставите код сопряжения.",
                "Copying will stop syncing until you paste the pairing code again."))
            .setNegativeButton(t("Отмена", "Cancel"), null)
            .setPositiveButton(t("Отвязать", "Unpair"), (dialog, which) -> unpair())
            .show()));
        TextView help = text(t(
            "Для сопряжения откройте QR-код на Mac, отсканируйте его камерой телефона, "
                + "скопируйте текст и нажмите «Вставить код сопряжения». После сопряжения телефон удалит код из буфера. "
                + "Также удалите его из истории буфера SwiftKey.",
            "To pair, open the pairing QR code on your Mac, scan it with the phone camera, "
                + "copy the text and tap \"Paste pairing code\". The phone removes the code from the clipboard "
                + "after pairing. Also remove it from the SwiftKey clipboard history."), 14, false);
        help.setTextColor(mutedColor);
        body.addView(help);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        root.requestApplyInsets();
    }

    private void pasteCode() {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        ClipData clip = clipboard.getPrimaryClip();
        CharSequence code = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
        try {
            MacClipboardPairing.parse(code == null ? null : code.toString()).save(this);
        } catch (IllegalArgumentException error) {
            status.setText(error.getMessage());
            return;
        } catch (IOException | GeneralSecurityException error) {
            status.setText(t("Не удалось сохранить сопряжение на телефоне.", "Failed to save pairing on the phone."));
            return;
        }
        // The code holds the Mac password. Remove it from the clipboard now that it is stored.
        if (Build.VERSION.SDK_INT >= 28) clipboard.clearPrimaryClip();
        MacClipboardSync.reload();
        testConnection();
    }

    private void unpair() {
        MacClipboardPairing.clear(this);
        MacClipboardSync.reload();
        status.setText(t("Не подключено.", "Not paired."));
    }

    private void testConnection() {
        status.setText(t("Подключение к Mac…", "Connecting to Mac…"));
        new Thread(() -> {
            String result;
            try {
                MacClipboardPairing pairing = MacClipboardPairing.load(this);
                if (pairing == null) {
                    result = t("Не подключено.", "Not paired.");
                } else {
                    MacClipboardClient client = new MacClipboardClient(pairing);
                    client.fetch();
                    result = t("Подключено к Mac (" + client.currentHost() + ").",
                        "Connected to Mac at " + client.currentHost() + ".");
                }
            } catch (IOException | GeneralSecurityException error) {
                result = t("Нет связи с Mac: " + error.getMessage()
                    + ". Проверьте, что Mac не спит и находится в той же сети Wi-Fi или включён Tailscale.",
                    "Could not reach Mac: " + error.getMessage()
                    + ". Check that the Mac is awake and on the same Wi-Fi, or that Tailscale is on.");
            }
            String message = result;
            runOnUiThread(() -> status.setText(message));
        }, "mac-clipboard-test").start();
    }
}
