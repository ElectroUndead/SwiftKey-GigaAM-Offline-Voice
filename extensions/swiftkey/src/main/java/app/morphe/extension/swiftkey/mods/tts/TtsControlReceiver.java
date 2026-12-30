package app.morphe.extension.swiftkey.mods.tts;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

/**
 * Handles Stop and live speed-cycle actions from the compact TTS playback notification.
 */
public final class TtsControlReceiver extends BroadcastReceiver {
    public static final String ACTION_STOP = "app.morphe.extension.swiftkey.mods.tts.ACTION_STOP";
    public static final String ACTION_CYCLE_SPEED = "app.morphe.extension.swiftkey.mods.tts.ACTION_CYCLE_SPEED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        ModSettings.init(context);
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            TtsBridge.stop();
        } else if (ACTION_CYCLE_SPEED.equals(action)) {
            TtsBridge.cycleSpeedAndRestart(context);
        }
    }
}
