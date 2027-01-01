package app.morphe.extension.swiftkey.mods.tts;

import android.app.PendingIntent;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

/**
 * Quick Settings tile ("Озвучить буфер / Стоп") that reads the system clipboard aloud
 * from any screen (websites, Telegram channels, readers) without opening the keyboard,
 * and stops playback on a second tap.
 */
public final class TtsQuickTileService extends TileService {
    private static final int REQ_CLIPBOARD_TRAMPOLINE = 49108;
    private static final int REQ_SCREEN_TRAMPOLINE = 49109;

    /** Prompts Android 13+ system dialog to add this tile directly to the Quick Settings shade. */
    public static void requestAddTile(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(appCtx, I18n.tr(
                    "Откройте шторку → Изменить → добавьте «Озвучить (SwiftKey)»",
                    "Open Quick Settings → Edit → add «Read (SwiftKey)»",
                    "Abre Ajustes rápidos → Editar → añade «Leer (SwiftKey)»"), Toast.LENGTH_LONG).show();
            return;
        }
        try {
            StatusBarManager sbm = (StatusBarManager) appCtx.getSystemService(Context.STATUS_BAR_SERVICE);
            if (sbm == null) return;
            ComponentName cn = new ComponentName(appCtx, TtsQuickTileService.class);
            int iconRes = appCtx.getResources().getIdentifier(
                    "swiftkey_tts_tile_icon", "drawable", appCtx.getPackageName());
            Icon icon = Icon.createWithResource(appCtx,
                    iconRes != 0 ? iconRes : android.R.drawable.ic_lock_silent_mode_off);
            String label = I18n.tr("Озвучить (SwiftKey)", "Read (SwiftKey)", "Leer (SwiftKey)");
            sbm.requestAddTileService(cn, label, icon, appCtx.getMainExecutor(), resultCode -> {
                if (resultCode == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED) {
                    Toast.makeText(appCtx, I18n.tr(
                            "Плитка «Озвучить (SwiftKey)» добавлена в шторку",
                            "«Read (SwiftKey)» tile added to Quick Settings",
                            "Mosaico «Leer (SwiftKey)» añadido"), Toast.LENGTH_SHORT).show();
                } else if (resultCode == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED) {
                    Toast.makeText(appCtx, I18n.tr(
                            "Плитка уже добавлена в шторку",
                            "Tile is already in Quick Settings",
                            "El mosaico ya está añadido"), Toast.LENGTH_SHORT).show();
                }
            });
        } catch (Throwable ignored) {
            Toast.makeText(appCtx, I18n.tr(
                    "Добавьте плитку «Озвучить (SwiftKey)» в редакторе шторки",
                    "Add «Read (SwiftKey)» tile in Quick Settings editor",
                    "Añade el mosaico «Leer (SwiftKey)» en el editor"), Toast.LENGTH_LONG).show();
        }
    }

    /** Requests Android to refresh the Quick Settings tile state when playback starts or stops. */
    public static void requestSync(Context context) {
        if (context == null || Build.VERSION.SDK_INT < 24) return;
        Context appCtx = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        try {
            TileService.requestListeningState(appCtx, new ComponentName(appCtx, TtsQuickTileService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        ModSettings.init(this);
        syncTile();
    }

    @Override
    public void onClick() {
        super.onClick();
        ModSettings.init(this);
        if (TtsBridge.isSpeaking()) {
            TtsBridge.stop();
            syncTile();
            return;
        }
        // When Screen Reader is active in "Full screen" mode, collapse the Quick Settings shade
        // first via our transparent trampoline so the browser/app underneath is exposed (not SystemUI).
        boolean preferScreen = TtsScreenReaderService.isConnected()
                && ModSettings.TTS_EXPAND_SCREEN.equals(ModSettings.ttsSelectionExpand());
        if (preferScreen) {
            launchTrampoline(TtsProcessTextActivity.EXTRA_READ_SCREEN, REQ_SCREEN_TRAMPOLINE);
            syncTile();
            return;
        }
        String clip = TtsBridge.sanitizeText(TtsBridge.readClipboardText(this));
        if (!clip.isEmpty()) {
            TtsBridge.speakText(this, clip);
            syncTile();
            return;
        }
        if (TtsScreenReaderService.isConnected()) {
            launchTrampoline(TtsProcessTextActivity.EXTRA_READ_SCREEN, REQ_SCREEN_TRAMPOLINE);
            syncTile();
            return;
        }
        // Android 10+ may restrict background clipboard reads when SwiftKey is not the active IME;
        // briefly open an invisible 1-frame focus trampoline to read the clipboard and start TTS.
        launchTrampoline(TtsProcessTextActivity.EXTRA_READ_CLIPBOARD, REQ_CLIPBOARD_TRAMPOLINE);
    }

    @SuppressWarnings("deprecation")
    private void launchTrampoline(String extraFlag, int requestCode) {
        try {
            Intent intent = new Intent(this, TtsProcessTextActivity.class);
            intent.putExtra(extraFlag, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(
                        this,
                        requestCode,
                        intent,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                startActivityAndCollapse(pi);
            } else {
                startActivityAndCollapse(intent);
            }
        } catch (Throwable ignored) {
        }
    }

    private void syncTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean speaking = TtsBridge.isSpeaking();
        boolean preferScreen = TtsScreenReaderService.isConnected()
                && ModSettings.TTS_EXPAND_SCREEN.equals(ModSettings.ttsSelectionExpand());
        tile.setState(speaking ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(speaking
                ? I18n.tr("Стоп (SwiftKey)", "Stop (SwiftKey)", "Detener (SwiftKey)")
                : I18n.tr("Озвучить (SwiftKey)", "Read (SwiftKey)", "Leer (SwiftKey)"));
        if (Build.VERSION.SDK_INT >= 29) {
            String engineBadge = TtsBridge.activeEngineBadgeLabel(this);
            String idleSubtitle = preferScreen
                    ? I18n.tr("Экран · ", "Screen · ", "Pantalla · ") + engineBadge
                    : engineBadge;
            tile.setSubtitle(speaking
                    ? I18n.tr("Идёт чтение…", "Reading…", "Leyendo…")
                    : idleSubtitle);
        }
        tile.updateTile();
    }
}
