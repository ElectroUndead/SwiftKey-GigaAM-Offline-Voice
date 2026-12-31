// Adapted from gusruben/swiftkey-mods, GPL-3.0. See THIRD_PARTY_NOTICES.md.
package app.morphe.extension.swiftkey.mods.toolbar;

import android.content.Intent;
import android.inputmethodservice.InputMethodService;
import android.util.Log;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;


import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.mods.editor.TextEditOverlay;
import app.morphe.extension.swiftkey.mods.layout.LayoutStudioScreen;
import app.morphe.extension.swiftkey.mods.settings.ModsSettingsScreen;
import app.morphe.extension.swiftkey.mods.theme.ThemeStudioScreen;
import app.morphe.extension.swiftkey.mods.tts.TtsBridge;
import app.morphe.extension.swiftkey.mods.twothumb.TwoThumbMode;
import app.morphe.extension.swiftkey.mods.typing.CapitalIPatch;
import hooman.morphe.extension.swiftkey.gigaam.GigaAmVoiceHook;

/**
 * The mods' toolbar buttons. Each patch appends its id to SwiftKey's list of known toolbar items
 * ({@code add*}, injected in that list's static initializer), and one hook in the toolbar item
 * factory asks {@link #create} for every id SwiftKey has no case for.
 */
@SuppressWarnings("unused")
public final class ToolbarItems {
    public static final int WRITING_ASSISTANT = 36;
    public static final int COPY = 92;
    public static final int PASTE = 93;
    public static final int SELECT_ALL = 94;
    public static final int TTS = 95;
    // Use dedicated mod id (96) instead of hijacking SwiftKey's stock Microsoft AI Editor (id 36)
    // so stock Editor / Tone Rewrite and our 5x6 Text Edit Panel coexist cleanly.
    public static final int EDITOR = 96;
    public static final int MOD_SETTINGS = 97;
    public static final int THEME_STUDIO = 98;
    public static final int LAYOUT_STUDIO = 99;
    public static final int TTS_SETTINGS = 100;
    public static final int ASR_SETTINGS = 101;

    private static final String TAG = "SwiftKeyMods";
    // Same telemetry slot as the autocorrect button; the item needs one.
    private static final String TELEMETRY_ITEM_NAME = "AUTOCORRECT";

    private static Constructor<?> itemConstructor;

    private ToolbarItems() {
    }

    private static List<Integer> add(List<Integer> items, int id) {
        List<Integer> list = new ArrayList<>(items);
        if (!list.contains(id)) list.add(id);
        return Collections.unmodifiableList(list);
    }

    public static List<Integer> addCapitalI(List<Integer> items) {
        return add(items, CapitalIPatch.TOOLBAR_ITEM_ID);
    }

    public static List<Integer> addTwoThumb(List<Integer> items) {
        return add(items, TwoThumbMode.TOOLBAR_ITEM_ID);
    }

    public static List<Integer> addTts(List<Integer> items) {
        return add(items, TTS);
    }

    public static List<Integer> addModSettings(List<Integer> items) {
        List<Integer> list = new ArrayList<>(items);
        for (int id : new int[]{MOD_SETTINGS, THEME_STUDIO, LAYOUT_STUDIO, TTS_SETTINGS, ASR_SETTINGS}) {
            if (!list.contains(id)) list.add(id);
        }
        return Collections.unmodifiableList(list);
    }

    /** Exposes stock Microsoft Writing Assistant (id 36) in the top-level toolbar item list. */
    public static List<Integer> addWritingAssistant(List<Integer> items) {
        return add(items, WRITING_ASSISTANT);
    }

    public static List<Integer> addTextActions(List<Integer> items) {
        List<Integer> list = new ArrayList<>(items);
        for (int id : new int[]{EDITOR, COPY, PASTE, SELECT_ALL}) {
            if (!list.contains(id)) list.add(id);
        }
        return Collections.unmodifiableList(list);
    }

    public static String textActionLabel(int id) {
        switch (id) {
            case EDITOR: return I18n.tr("Редактор текста", "Text editor", "Editor de texto");
            case COPY: return I18n.tr("Копировать", "Copy", "Copiar");
            case PASTE: return I18n.tr("Вставить", "Paste", "Pegar");
            case SELECT_ALL: return I18n.tr("Выделить всё", "Select all", "Seleccionar todo");
            case TTS: return I18n.tr("Озвучка (TTS)", "Read aloud (TTS)", "Leer en voz alta (TTS)");
            case MOD_SETTINGS: return I18n.tr("Настройки мода", "Mod settings", "Ajustes del mod");
            case THEME_STUDIO: return "Theme Studio";
            case LAYOUT_STUDIO: return "Layout Studio";
            case TTS_SETTINGS: return I18n.tr("Настройки TTS", "TTS settings", "Ajustes TTS");
            case ASR_SETTINGS: return I18n.tr("Голосовой ввод (ASR)", "Voice input (ASR)", "Voz (ASR)");
            default: throw new IllegalArgumentException("Unknown text action: " + id);
        }
    }

    /**
     * Injected in the toolbar item factory before its "No toolbar item" throw.
     *
     * @return The item for [id], or null when it isn't one of ours (the factory then throws as stock).
     */
    public static Object create(Class<?> itemClass, int id) {
        if (id == CapitalIPatch.TOOLBAR_ITEM_ID) return CapitalIPatch.createToolbarItem(itemClass);
        if (id == TwoThumbMode.TOOLBAR_ITEM_ID) return TwoThumbMode.createToolbarItem(itemClass);
        if (id == TTS) {
            String label = textActionLabel(TTS);
            return toggleItem(itemClass, id, () -> ToolbarIcons.TTS, () -> label, label,
                    () -> {
                        InputMethodService ims = GigaAmVoiceHook.getActiveInputMethodService();
                        if (ims != null) TtsBridge.speakOrStop(ims);
                    },
                    () -> {
                        InputMethodService ims = GigaAmVoiceHook.getActiveInputMethodService();
                        if (ims != null) TtsBridge.showQuickMenu(ims);
                    });
        }
        if (id == MOD_SETTINGS) {
            return shortcutItem(itemClass, id, ToolbarIcons.MOD_SETTINGS, ims -> ModsSettingsScreen.intent(ims));
        }
        if (id == THEME_STUDIO) {
            return shortcutItem(itemClass, id, ToolbarIcons.THEME_STUDIO, ims -> ThemeStudioScreen.intent(ims));
        }
        if (id == LAYOUT_STUDIO) {
            return shortcutItem(itemClass, id, ToolbarIcons.LAYOUT_STUDIO, ims -> LayoutStudioScreen.intent(ims, null));
        }
        if (id == TTS_SETTINGS) {
            return shortcutItem(itemClass, id, ToolbarIcons.TTS_SETTINGS, ims -> ModsSettingsScreen.ttsIntent(ims));
        }
        if (id == ASR_SETTINGS) {
            return shortcutItem(itemClass, id, ToolbarIcons.ASR_SETTINGS, ims -> {
                Intent i = new Intent();
                i.setClassName(ims, "hooman.morphe.extension.swiftkey.gigaam.GigaAmSettingsActivity");
                return i;
            });
        }
        if (id == EDITOR && TextEditOverlay.isPatchEnabled()) {
            String label = textActionLabel(EDITOR);
            return toggleItem(itemClass, id, () -> ToolbarIcons.EDITOR, () -> label, label,
                    () -> runTextAction(EDITOR));
        }
        if (id >= COPY && id <= SELECT_ALL && TextEditOverlay.isPatchEnabled()) {
            String label = textActionLabel(id);
            return toggleItem(itemClass, id, () -> ToolbarIcons.textActionIcon(id), () -> label, label,
                    () -> runTextAction(id));
        }
        return null;
    }

    private interface IntentFactory {
        Intent build(InputMethodService ims);
    }

    private static Object shortcutItem(Class<?> itemClass, int id, int iconId, IntentFactory factory) {
        String label = textActionLabel(id);
        return toggleItem(itemClass, id, () -> iconId, () -> label, label,
                () -> {
                    InputMethodService ims = GigaAmVoiceHook.getActiveInputMethodService();
                    if (ims != null) {
                        try {
                            Intent i = factory.build(ims);
                            if (i != null) {
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                ims.startActivity(i);
                            }
                        } catch (Throwable t) {
                            Log.w(TAG, "Failed opening toolbar shortcut id=" + id, t);
                        }
                    }
                });
    }

    private static void runTextAction(int id) {
        InputMethodService ims = GigaAmVoiceHook.getActiveInputMethodService();
        if (ims == null || !ims.isInputViewShown()) return;
        switch (id) {
            case EDITOR:
                if (TextEditOverlay.isVisible()) TextEditOverlay.hide(ims);
                else TextEditOverlay.show(ims);
                break;
            case COPY: TextEditOverlay.performCopy(ims); break;
            case PASTE: TextEditOverlay.performPaste(ims); break;
            case SELECT_ALL: TextEditOverlay.performSelectAll(ims); break;
        }
    }

    /**
     * Builds an on/off button with the toolbar's toggle item class (the one autocorrect and
     * incognito use): id, telemetry enum, icon, descriptions, caption, click, long click,
     * pre-click, observables, visible, actionable. Built reflectively, so no obfuscated names.
     */
    public static Object toggleItem(Class<?> itemClass, int id, Supplier<Integer> icon, Supplier<String> description,
                                    String caption, Runnable click) {
        return toggleItem(itemClass, id, icon, description, caption, click, null);
    }

    public static Object toggleItem(Class<?> itemClass, int id, Supplier<Integer> icon, Supplier<String> description,
                                    String caption, Runnable click, Runnable longClick) {
        try {
            if (itemConstructor == null) {
                for (Constructor<?> constructor : itemClass.getDeclaredConstructors()) {
                    if (constructor.getParameterTypes().length == 12) itemConstructor = constructor;
                }
                if (itemConstructor == null) throw new IllegalStateException("No item constructor in " + itemClass);
                itemConstructor.setAccessible(true);
            }
            Class<?>[] types = itemConstructor.getParameterTypes();
            Supplier<String> captionSupplier = () -> caption;
            Supplier<Boolean> always = () -> Boolean.TRUE;
            return itemConstructor.newInstance(
                    id,
                    telemetryItem(types[1]),
                    icon,
                    description, // Description when actionable, which is always.
                    description,
                    captionSupplier, // Label in the expanded tool grid.
                    listener(types[6], click), // Click.
                    listener(types[7], longClick), // Long click.
                    listener(types[8], null), // Before either click.
                    Collections.emptyList(), // Observables; the button redraws itself after a click.
                    always, // Visible.
                    always // Actionable.
            );
        } catch (Exception ex) {
            Log.e(TAG, "Toolbar item " + id + " failed", ex);
            throw new RuntimeException(ex);
        }
    }

    /** Implements one of the toolbar's single-method listener interfaces. */
    private static Object listener(Class<?> type, Runnable action) {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class) {
                switch (method.getName()) {
                    case "equals":
                        return proxy == args[0];
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    default:
                        return "ModsToolbarListener";
                }
            }
            boolean handled = false;
            if (action != null) {
                action.run();
                handled = true;
            }
            // The long click listener returns whether it handled the click.
            return method.getReturnType() == boolean.class ? Boolean.valueOf(handled) : null;
        };
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object telemetryItem(Class<?> type) {
        try {
            return Enum.valueOf((Class) type, TELEMETRY_ITEM_NAME);
        } catch (Exception ex) {
            return type.getEnumConstants()[0];
        }
    }
}
