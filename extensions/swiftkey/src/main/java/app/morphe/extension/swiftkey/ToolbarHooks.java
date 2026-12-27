package app.morphe.extension.swiftkey;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.os.UserManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.WeakHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

public final class ToolbarHooks {
    static final String PREFS = "swiftkey_clean_toolbar";
    private static WeakReference<View> currentToolbar = new WeakReference<>(null);
    private static final WeakHashMap<View, Integer> baseToolbarHeights = new WeakHashMap<>();
    private static boolean sizingApplied;
    private ToolbarHooks() {}

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static void resetToStock(Context context) {
        prefs(context).edit().remove("order").putBoolean("enabled", false).apply();
        refresh();
    }

    /** Replaces the native six-slot customiser entry without changing the other menu buttons. */
    public static void bindEditor(View entry, View.OnClickListener originalListener) {
        entry.setOnClickListener(clicked -> {
            Context context = clicked.getContext();
            Intent intent = new Intent(context, ToolbarSettingsActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(intent);
        });
    }

    public static ArrayList<Object> select(List<?> dynamic, List<?> fixed, List<?> overflow, View toolbar) {
        ArrayList<Object> original = new ArrayList<>(dynamic);
        original.addAll(fixed);
        UserManager userManager = (UserManager) toolbar.getContext().getSystemService(Context.USER_SERVICE);
        if (userManager != null && !userManager.isUserUnlocked()) return original;
        currentToolbar = new WeakReference<>(toolbar);
        scheduleApplySizing(toolbar);
        LinkedHashMap<Integer, Object> available = new LinkedHashMap<>();
        for (List<?> source : new List<?>[]{dynamic, fixed, overflow}) {
            for (Object item : source) available.putIfAbsent(ToolbarBridge.itemId(item), item);
        }
        SharedPreferences preferences = prefs(toolbar.getContext());
        remember(preferences, available, dynamic);
        if (!preferences.getBoolean("enabled", false)) return moveMicToRight(dynamic, fixed);
        int width = toolbar.getWidth();
        if (width <= 0) width = toolbar.getResources().getDisplayMetrics().widthPixels;
        float density = toolbar.getResources().getDisplayMetrics().density;
        int capacity = Math.max(2, (int) (width / (48f * density)));
        ArrayList<Object> selected = ToolbarSelection.choose(available,
            ToolbarSelection.parse(preferences.getString("order", "")), capacity);
        // The host's ConstraintSet chain rejects fewer than two views.
        return selected.size() < 2 ? original : selected;
    }

    private static void remember(SharedPreferences preferences, LinkedHashMap<Integer, Object> available,
                                 List<?> dynamic) {
        try {
            // Keep descriptors, never host item objects, keyboard context or typed text.
            LinkedHashMap<Integer, JSONObject> descriptors = new LinkedHashMap<>();
            JSONArray old = new JSONArray(preferences.getString("catalog", "[]"));
            for (int i = 0; i < old.length(); i++) {
                JSONObject item = old.getJSONObject(i);
                descriptors.put(item.getInt("id"), item);
            }
            for (int id : available.keySet()) {
                if (id == ToolbarSelection.MORE) continue;
                Object item = available.get(id);
                String label = ToolbarBridge.caption(item);
                if (id == 90) label = I18n.tr("Заглавная I", "Capital I", "I mayúscula"); else if (id == 91) label = I18n.tr("Ввод двумя пальцами", "Two-thumb typing", "Escritura con dos pulgares");
                if (label == null || label.isEmpty()) continue;
                descriptors.put(id, new JSONObject().put("id", id).put("label", label)
                    .put("icon", ToolbarBridge.icon(item)));
            }
            JSONArray catalog = new JSONArray();
            for (JSONObject descriptor : descriptors.values()) catalog.put(descriptor);
            String encoded = catalog.toString();
            SharedPreferences.Editor editor = preferences.edit();
            boolean changed = !encoded.equals(preferences.getString("catalog", "[]"));
            if (changed) editor.putString("catalog", encoded);
            if (!preferences.contains("order")) {
                List<Integer> ids = new ArrayList<>();
                for (Object item : dynamic) ids.add(ToolbarBridge.itemId(item));
                editor.putString("order", ToolbarSelection.encode(ids));
                changed = true;
            }
            if (changed) editor.apply();
        } catch (org.json.JSONException ignored) {
            preferences.edit().remove("catalog").apply();
        }
    }

    private static ArrayList<Object> moveMicToRight(List<?> dynamic, List<?> fixed) {
        ArrayList<Object> reordered = new ArrayList<>(dynamic.size() + fixed.size());
        Object micItem = null;
        for (Object item : dynamic) {
            String cap = ToolbarBridge.caption(item);
            if (micItem == null && cap != null) {
                String lower = cap.toLowerCase();
                // Keep Russian and English matches: SwiftKey may label the item in either language
                if (lower.contains("voice") || lower.contains("voz") || lower.contains("mic") || lower.contains("голос") || lower.contains("микрофон")) {
                    micItem = item;
                    continue;
                }
            }
            reordered.add(item);
        }
        if (micItem != null) reordered.add(micItem);
        reordered.addAll(fixed);
        return reordered;
    }

    static void refresh() {
        View toolbar = currentToolbar.get();
        if (toolbar != null && toolbar.isAttachedToWindow()) {
            toolbar.post(() -> {
                ToolbarBridge.refresh(toolbar);
                applySizing(toolbar);
            });
        }
    }

    /** Re-applies toolbar height, icon size, and candidate strip visibility/sizing on live views. */
    public static void refreshSizing() {
        View toolbar = currentToolbar.get();
        if (toolbar != null && toolbar.isAttachedToWindow()) {
            toolbar.post(() -> applySizing(toolbar));
        }
        try {
            app.morphe.extension.swiftkey.mods.visual.KeyDrawHook.refreshCandidateSizing();
        } catch (Throwable ignored) {
        }
    }

    private static void scheduleApplySizing(View toolbar) {
        if (toolbar == null) return;
        if (!sizingApplied && ModSettings.toolbarHeightScale() == 1f
                && ModSettings.toolbarIconSizeScale() == 1f) {
            return;
        }
        toolbar.post(() -> applySizing(toolbar));
    }

    /** Applies ModSettings toolbar height % and icon size % to a live toolbar view. */
    public static void applySizing(View toolbar) {
        if (toolbar == null) return;
        float heightScale = ModSettings.toolbarHeightScale();
        float iconScale = ModSettings.toolbarIconSizeScale();
        if (!sizingApplied && heightScale == 1f && iconScale == 1f) return;
        try {
            if (heightScale != 1f || baseToolbarHeights.containsKey(toolbar)) {
                ViewGroup.LayoutParams lp = toolbar.getLayoutParams();
                if (lp != null) {
                    Integer base = baseToolbarHeights.get(toolbar);
                    if (base == null) {
                        int measured = lp.height > 0 ? lp.height : toolbar.getHeight();
                        if (measured > 0) {
                            base = measured;
                            baseToolbarHeights.put(toolbar, base);
                        }
                    }
                    if (base != null && base > 0) {
                        int target = Math.max(1, Math.round(base * heightScale));
                        if (lp.height != target) {
                            lp.height = target;
                            toolbar.setMinimumHeight(target);
                            toolbar.setLayoutParams(lp);
                            toolbar.requestLayout();
                        }
                    }
                }
            }
            applyIconScaleRecursive(toolbar, iconScale);
            sizingApplied = heightScale != 1f || iconScale != 1f;
        } catch (Throwable ignored) {
        }
    }

    private static void applyIconScaleRecursive(View view, float iconScale) {
        if (view instanceof ImageView) {
            if (Math.abs(view.getScaleX() - iconScale) > 0.005f) {
                view.setScaleX(iconScale);
                view.setScaleY(iconScale);
            }
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyIconScaleRecursive(vg.getChildAt(i), iconScale);
            }
        }
    }
}
