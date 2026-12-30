package app.morphe.extension.swiftkey.mods.settings;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import app.morphe.extension.swiftkey.I18n;

/**
 * Receives Android {@link PackageInstaller} session commit results for in-app updates.
 */
public final class ModUpdateReceiver extends BroadcastReceiver {
    private static final String TAG = "SwiftKeyModUpdater";
    public static final String ACTION_INSTALL_RESULT =
            "app.morphe.extension.swiftkey.ACTION_MOD_UPDATE_INSTALL_RESULT";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        Log.i(TAG, "PackageInstaller status=" + status + " msg=" + msg);

        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = getParcelableIntent(intent);
            if (confirm != null && !ModUpdater.launchInstallConfirm(context, confirm)) {
                ModUpdater.dispatchInstallStatus(PackageInstaller.STATUS_FAILURE, "Could not launch installer");
            }
            return;
        }

        if (status == PackageInstaller.STATUS_SUCCESS) {
            ModJournal.record(ModJournal.Event.UPDATE_INSTALL, "успешно");
            ModUpdater.cleanupCachedUpdates(context, null);
            Toast.makeText(context,
                    I18n.tr("Обновление установлено", "Update installed", "Actualizaci\u00f3n instalada"),
                    Toast.LENGTH_SHORT).show();
        } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
            // User pressed Cancel in system installer — stay quiet.
        } else {
            String errText = (status == PackageInstaller.STATUS_FAILURE_CONFLICT)
                    ? I18n.tr("Конфликт подписи APK. Установите поверх вручную или переустановите.",
                            "APK signature conflict. Install manually or reinstall.",
                            "Conflicto de firma APK. Instala manualmente.")
                    : I18n.tr("Ошибка установки: ", "Install error: ", "Error de instalaci\u00f3n: ")
                            + (msg != null && !msg.isEmpty() ? msg : String.valueOf(status));
            Toast.makeText(context, errText, Toast.LENGTH_LONG).show();
            ModJournal.record(ModJournal.Event.UPDATE_ERROR,
                    msg != null && !msg.isEmpty() ? msg : ("status=" + status));
        }
        ModUpdater.dispatchInstallStatus(status, msg);
    }

    @SuppressWarnings("deprecation")
    private static Intent getParcelableIntent(Intent src) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return src.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
        }
        return src.getParcelableExtra(Intent.EXTRA_INTENT);
    }
}
