package app.morphe.extension.swiftkey.mods.tts;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

/**
 * Quick Settings tile ("Озвучить буфер / Стоп") that reads the system clipboard aloud
 * from any screen (websites, Telegram channels, readers) without opening the keyboard,
 * and stops playback on a second tap.
 */
public final class TtsQuickTileService extends TileService {
    private static final int REQ_CLIPBOARD_TRAMPOLINE = 49108;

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
        String clip = TtsBridge.sanitizeText(TtsBridge.readClipboardText(this));
        if (!clip.isEmpty()) {
            TtsBridge.speakText(this, clip);
            syncTile();
            return;
        }
        // Android 10+ may restrict background clipboard reads when SwiftKey is not the active IME;
        // briefly open an invisible 1-frame focus trampoline to read the clipboard and start TTS.
        launchClipboardTrampoline();
    }

    @SuppressWarnings("deprecation")
    private void launchClipboardTrampoline() {
        try {
            Intent intent = new Intent(this, TtsProcessTextActivity.class);
            intent.putExtra(TtsProcessTextActivity.EXTRA_READ_CLIPBOARD, true);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            if (Build.VERSION.SDK_INT >= 34) {
                PendingIntent pi = PendingIntent.getActivity(
                        this,
                        REQ_CLIPBOARD_TRAMPOLINE,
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
        tile.setState(speaking ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(speaking
                ? I18n.tr("Стоп озвучка", "Stop reading", "Detener TTS")
                : I18n.tr("Озвучить буфер", "Read clipboard", "Leer portapapeles"));
        if (Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(speaking
                    ? I18n.tr("Идёт чтение…", "Reading…", "Leyendo…")
                    : TtsBridge.activeEngineBadgeLabel(this));
        }
        tile.updateTile();
    }
}
