package app.morphe.extension.swiftkey.mods.editor;

import android.content.Context;
import android.content.SharedPreferences;

import app.morphe.extension.swiftkey.I18n;
import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Serializable 5-row customizable grid layout for {@link TextEditOverlay}.
 *
 * <p>Each cell stores a primary action, an optional long-press action, and a relative width
 * weight (1..3). The default layout matches the classic 5x6 panel identically.</p>
 */
public final class TextEditLayout {
    public static final String ACT_NONE = "NONE";
    public static final String ACT_EMPTY = "EMPTY";

    // Row 1 defaults
    public static final String ACT_UNDO = "UNDO";
    public static final String ACT_REDO = "REDO";
    public static final String ACT_DOC_START = "DOC_START";
    public static final String ACT_DOC_END = "DOC_END";
    public static final String ACT_SELECT_LINE = "SELECT_LINE";
    public static final String ACT_CLIPBOARD = "CLIPBOARD";

    // Row 2 defaults
    public static final String ACT_TAB = "TAB";
    public static final String ACT_BACKSPACE = "BACKSPACE";
    public static final String ACT_CUT = "CUT";
    public static final String ACT_PASTE = "PASTE";
    public static final String ACT_SELECT_ALL = "SELECT_ALL";
    public static final String ACT_COPY = "COPY";

    // Row 3 defaults
    public static final String ACT_ENTER = "ENTER";
    public static final String ACT_DEL_WORD_LEFT = "DEL_WORD_LEFT";
    public static final String ACT_DEL_WORD_RIGHT = "DEL_WORD_RIGHT";
    public static final String ACT_LINE_START = "LINE_START";
    public static final String ACT_UP = "UP";
    public static final String ACT_LINE_END = "LINE_END";

    // Row 4 defaults
    public static final String ACT_CLOSE_ABC = "CLOSE_ABC";
    public static final String ACT_TOGGLE_CASE = "TOGGLE_CASE";
    public static final String ACT_SELECT_WORD = "SELECT_WORD";
    public static final String ACT_LEFT = "LEFT";
    public static final String ACT_SELECT_MODE = "SELECT_MODE";
    public static final String ACT_RIGHT = "RIGHT";

    // Row 5 defaults
    public static final String ACT_SPACE = "SPACE";
    public static final String ACT_WORD_LEFT = "WORD_LEFT";
    public static final String ACT_DOWN = "DOWN";
    public static final String ACT_WORD_RIGHT = "WORD_RIGHT";

    // Extra & TTS / MyTTS actions
    public static final String ACT_TTS_SPEAK = "TTS_SPEAK";
    public static final String ACT_TTS_CLIPBOARD = "TTS_CLIPBOARD";
    public static final String ACT_TTS_SHARE_AUDIO = "TTS_SHARE_AUDIO";
    public static final String ACT_TTS_PICK_VOICE = "TTS_PICK_VOICE";
    public static final String ACT_TTS_ADD_STRESS = "TTS_ADD_STRESS";
    public static final String ACT_TTS_OPEN_APP = "TTS_OPEN_APP";
    public static final String ACT_HIDE_KEYBOARD = "HIDE_KEYBOARD";
    public static final String ACT_OPEN_SETTINGS = "OPEN_SETTINGS";
    /** Sentinel picker option to assign an arbitrary symbol or text snippet. */
    public static final String ACT_CUSTOM_SYMBOL = "CUSTOM_SYMBOL";
    /** Prefix for custom text/symbol actions, e.g. {@code TEXT:—} or {@code TEXT:«»}. */
    public static final String TEXT_PREFIX = "TEXT:";

    /** Quick-pick popular symbols offered in inline and dialog pickers. */
    public static final String[] QUICK_SYMBOLS = {
            "—", "…", "«»", "«", "»", "№", "₽", "•", "✓", "→", "←",
            "()", "[]", "{}", "\"\"", "''", "ё", "Ё", "@", "#", "~", "`"
    };

    public static final int MAX_CELLS_PER_ROW = 6;
    public static final int ROW_COUNT = 5;

    /** All assignable primary actions (in picker order). */
    public static final String[] ALL_PRIMARY_ACTIONS = {
            ACT_CUSTOM_SYMBOL,
            ACT_TTS_SPEAK,
            ACT_TTS_CLIPBOARD,
            ACT_TTS_SHARE_AUDIO,
            ACT_TTS_PICK_VOICE,
            ACT_TTS_ADD_STRESS,
            ACT_TTS_OPEN_APP,
            ACT_UNDO,
            ACT_REDO,
            ACT_COPY,
            ACT_PASTE,
            ACT_CUT,
            ACT_CLIPBOARD,
            ACT_SELECT_ALL,
            ACT_SELECT_MODE,
            ACT_SELECT_WORD,
            ACT_SELECT_LINE,
            ACT_TOGGLE_CASE,
            ACT_UP,
            ACT_DOWN,
            ACT_LEFT,
            ACT_RIGHT,
            ACT_WORD_LEFT,
            ACT_WORD_RIGHT,
            ACT_LINE_START,
            ACT_LINE_END,
            ACT_DOC_START,
            ACT_DOC_END,
            ACT_BACKSPACE,
            ACT_DEL_WORD_LEFT,
            ACT_DEL_WORD_RIGHT,
            ACT_TAB,
            ACT_ENTER,
            ACT_SPACE,
            ACT_CLOSE_ABC,
            ACT_HIDE_KEYBOARD,
            ACT_OPEN_SETTINGS,
            ACT_EMPTY
    };

    /** Assignable long-press actions (starts with NONE). */
    public static final String[] ALL_LONG_ACTIONS;

    static {
        ALL_LONG_ACTIONS = new String[ALL_PRIMARY_ACTIONS.length];
        ALL_LONG_ACTIONS[0] = ACT_NONE;
        int idx = 1;
        for (String a : ALL_PRIMARY_ACTIONS) {
            if (!ACT_EMPTY.equals(a)) {
                ALL_LONG_ACTIONS[idx++] = a;
            }
        }
    }

    public static final class Cell {
        public String action;
        public String longAction;
        public int weight;

        public Cell(String action, String longAction, int weight) {
            this.action = normalizePrimary(action);
            this.longAction = normalizeLong(longAction);
            this.weight = clampWeight(weight);
        }

        public Cell copy() {
            return new Cell(action, longAction, weight);
        }
    }

    private TextEditLayout() {}

    public static int clampWeight(int weight) {
        return Math.max(1, Math.min(3, weight));
    }

    public static boolean isTextAction(String action) {
        return action != null && action.startsWith(TEXT_PREFIX) && action.length() > TEXT_PREFIX.length();
    }

    public static String textPayload(String action) {
        if (!isTextAction(action)) return "";
        return action.substring(TEXT_PREFIX.length());
    }

    public static String makeTextAction(String text) {
        if (text == null || text.isEmpty()) return ACT_NONE;
        String clean = text.length() > 32 ? text.substring(0, 32) : text;
        return TEXT_PREFIX + clean;
    }

    public static String normalizePrimary(String action) {
        if (action == null) return ACT_EMPTY;
        if (isTextAction(action)) return makeTextAction(textPayload(action));
        for (String a : ALL_PRIMARY_ACTIONS) {
            if (!ACT_CUSTOM_SYMBOL.equals(a) && a.equals(action)) return a;
        }
        return ACT_EMPTY;
    }

    public static String normalizeLong(String action) {
        if (action == null || ACT_NONE.equals(action) || ACT_EMPTY.equals(action) || ACT_CUSTOM_SYMBOL.equals(action)) {
            return ACT_NONE;
        }
        if (isTextAction(action)) return makeTextAction(textPayload(action));
        for (String a : ALL_PRIMARY_ACTIONS) {
            if (!ACT_CUSTOM_SYMBOL.equals(a) && a.equals(action)) return a;
        }
        return ACT_NONE;
    }

    public static boolean isRepeatableByDefault(String action) {
        if (action == null) return false;
        switch (action) {
            case ACT_BACKSPACE:
            case ACT_DEL_WORD_LEFT:
            case ACT_DEL_WORD_RIGHT:
            case ACT_UP:
            case ACT_DOWN:
            case ACT_LEFT:
            case ACT_RIGHT:
            case ACT_WORD_LEFT:
            case ACT_WORD_RIGHT:
                return true;
            default:
                return false;
        }
    }

    public static List<List<Cell>> defaultRows() {
        List<List<Cell>> rows = new ArrayList<>(ROW_COUNT);

        // Row 0: Undo, Redo, Doc Start, Doc End, Select Line, Clipboard
        rows.add(row(
                cell(ACT_UNDO), cell(ACT_REDO), cell(ACT_DOC_START),
                cell(ACT_DOC_END), cell(ACT_SELECT_LINE), cell(ACT_CLIPBOARD)));

        // Row 1: Tab, Backspace, Cut, Paste, Select All, Copy
        rows.add(row(
                cell(ACT_TAB), cell(ACT_BACKSPACE), cell(ACT_CUT),
                cell(ACT_PASTE), cell(ACT_SELECT_ALL), cell(ACT_COPY)));

        // Row 2: Enter, Del Word Left, Del Word Right, Line Start, Up, Line End
        rows.add(row(
                cell(ACT_ENTER), cell(ACT_DEL_WORD_LEFT), cell(ACT_DEL_WORD_RIGHT),
                cell(ACT_LINE_START), cell(ACT_UP), cell(ACT_LINE_END)));

        // Row 3: ABC, Toggle Case, Select Word, Left, Select Mode, Right
        rows.add(row(
                cell(ACT_CLOSE_ABC), cell(ACT_TOGGLE_CASE), cell(ACT_SELECT_WORD),
                cell(ACT_LEFT), cell(ACT_SELECT_MODE), cell(ACT_RIGHT)));

        // Row 4: Wide Spacebar (weight 3), Word Left, Down, Word Right
        rows.add(row(
                new Cell(ACT_SPACE, ACT_NONE, 3),
                cell(ACT_WORD_LEFT), cell(ACT_DOWN), cell(ACT_WORD_RIGHT)));

        return rows;
    }

    private static Cell cell(String action) {
        return new Cell(action, ACT_NONE, 1);
    }

    private static List<Cell> row(Cell... cells) {
        List<Cell> list = new ArrayList<>(cells.length);
        for (Cell c : cells) list.add(c);
        return list;
    }

    public static List<List<Cell>> deepCopy(List<List<Cell>> rows) {
        List<List<Cell>> out = new ArrayList<>(rows.size());
        for (List<Cell> r : rows) {
            List<Cell> nr = new ArrayList<>(r.size());
            for (Cell c : r) nr.add(c.copy());
            out.add(nr);
        }
        return out;
    }

    public static List<List<Cell>> load(Context context) {
        String json = ModSettings.textEditLayoutJson();
        if ((json == null || json.trim().isEmpty()) && context != null) {
            try {
                SharedPreferences p = ModSettings.preferences(context);
                if (p != null) {
                    json = p.getString(ModSettings.TEXT_EDIT_LAYOUT_JSON, "");
                }
            } catch (Throwable ignored) {
            }
        }
        return fromJson(json);
    }

    public static void save(Context context, List<List<Cell>> rows) {
        if (context == null) return;
        String json = toJson(rows);
        SharedPreferences p = ModSettings.preferences(context);
        if (p != null) {
            p.edit().putString(ModSettings.TEXT_EDIT_LAYOUT_JSON, json).apply();
        }
    }

    public static void reset(Context context) {
        if (context == null) return;
        SharedPreferences p = ModSettings.preferences(context);
        if (p != null) {
            p.edit().putString(ModSettings.TEXT_EDIT_LAYOUT_JSON, "").apply();
        }
    }

    public static String toJson(List<List<Cell>> rows) {
        JSONArray root = new JSONArray();
        if (rows != null) {
            for (List<Cell> row : rows) {
                JSONArray rArr = new JSONArray();
                if (row != null) {
                    for (Cell c : row) {
                        if (c == null) continue;
                        try {
                            JSONObject o = new JSONObject();
                            o.put("a", normalizePrimary(c.action));
                            String l = normalizeLong(c.longAction);
                            if (!ACT_NONE.equals(l)) o.put("l", l);
                            int w = clampWeight(c.weight);
                            if (w != 1) o.put("w", w);
                            rArr.put(o);
                        } catch (Throwable ignored) {
                        }
                    }
                }
                root.put(rArr);
            }
        }
        return root.toString();
    }

    public static List<List<Cell>> fromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return defaultRows();
        }
        try {
            JSONArray root = new JSONArray(json);
            if (root.length() != ROW_COUNT) {
                return defaultRows();
            }
            List<List<Cell>> rows = new ArrayList<>(ROW_COUNT);
            for (int r = 0; r < ROW_COUNT; r++) {
                JSONArray rArr = root.optJSONArray(r);
                if (rArr == null || rArr.length() == 0) {
                    return defaultRows();
                }
                List<Cell> row = new ArrayList<>(rArr.length());
                int count = Math.min(rArr.length(), MAX_CELLS_PER_ROW);
                for (int c = 0; c < count; c++) {
                    JSONObject o = rArr.optJSONObject(c);
                    if (o == null) continue;
                    String action = o.optString("a", ACT_EMPTY);
                    String longAction = o.optString("l", ACT_NONE);
                    int weight = o.optInt("w", 1);
                    row.add(new Cell(action, longAction, weight));
                }
                if (row.isEmpty()) return defaultRows();
                rows.add(row);
            }
            return rows;
        } catch (Throwable ignored) {
            return defaultRows();
        }
    }

    /** Swaps primary + long-press actions between two cells while preserving each slot's weight. */
    public static boolean swapCells(List<List<Cell>> rows, int r1, int c1, int r2, int c2) {
        if (rows == null || r1 < 0 || r1 >= rows.size() || r2 < 0 || r2 >= rows.size()) return false;
        List<Cell> row1 = rows.get(r1);
        List<Cell> row2 = rows.get(r2);
        if (c1 < 0 || c1 >= row1.size() || c2 < 0 || c2 >= row2.size()) return false;
        if (r1 == r2 && c1 == c2) return false;
        Cell a = row1.get(c1);
        Cell b = row2.get(c2);
        String tmpA = a.action;
        String tmpL = a.longAction;
        a.action = b.action;
        a.longAction = b.longAction;
        b.action = tmpA;
        b.longAction = tmpL;
        return true;
    }

    /**
     * Quick helper: inserts a MyTTS Speak button (with Pick Voice on long-press) into the layout.
     * Prefers filling an EMPTY cell, or splitting a wide Spacebar (weight >= 2) into Space + MyTTS.
     * Returns true if added, false if a TTS_SPEAK button already exists or no room is available.
     */
    public static boolean addMyTtsButton(List<List<Cell>> rows) {
        if (rows == null || rows.isEmpty()) return false;
        for (List<Cell> r : rows) {
            for (Cell c : r) {
                if (ACT_TTS_SPEAK.equals(c.action)) return false;
            }
        }
        // 1. Reuse any EMPTY cell first.
        for (List<Cell> r : rows) {
            for (Cell c : r) {
                if (ACT_EMPTY.equals(c.action)) {
                    c.action = ACT_TTS_SPEAK;
                    c.longAction = ACT_TTS_PICK_VOICE;
                    return true;
                }
            }
        }
        // 2. Shrink wide spacebar (weight >= 2) in row 4 if row has < MAX_CELLS_PER_ROW.
        for (List<Cell> r : rows) {
            if (r.size() < MAX_CELLS_PER_ROW) {
                for (int i = 0; i < r.size(); i++) {
                    Cell c = r.get(i);
                    if (c.weight >= 2) {
                        c.weight -= 1;
                        r.add(i + 1, new Cell(ACT_TTS_SPEAK, ACT_TTS_PICK_VOICE, 1));
                        return true;
                    }
                }
                r.add(new Cell(ACT_TTS_SPEAK, ACT_TTS_PICK_VOICE, 1));
                return true;
            }
        }
        return false;
    }

    /** Short compact text/glyph for corner hints or fallbacks. */
    public static String shortLabel(String action) {
        if (action == null) return "·";
        if (isTextAction(action)) {
            String p = textPayload(action);
            return p.length() > 4 ? p.substring(0, 4) : p;
        }
        switch (action) {
            case ACT_CUSTOM_SYMBOL: return "№";
            case ACT_NONE: return "—";
            case ACT_EMPTY: return "·";
            case ACT_UNDO: return "↶";
            case ACT_REDO: return "↷";
            case ACT_DOC_START: return "⤒";
            case ACT_DOC_END: return "⤓";
            case ACT_SELECT_LINE: return "≡";
            case ACT_CLIPBOARD: return I18n.tr("Буф", "Clip", "Port");
            case ACT_TAB: return "⇥";
            case ACT_BACKSPACE: return "⌫";
            case ACT_CUT: return "✂";
            case ACT_PASTE: return "Вст";
            case ACT_SELECT_ALL: return "Всё";
            case ACT_COPY: return "Коп";
            case ACT_ENTER: return "↵";
            case ACT_DEL_WORD_LEFT: return "a←";
            case ACT_DEL_WORD_RIGHT: return "→b";
            case ACT_LINE_START: return "⇤";
            case ACT_UP: return "↑";
            case ACT_LINE_END: return "⇥";
            case ACT_CLOSE_ABC: return I18n.tr("АБВ", "ABC", "ABC");
            case ACT_TOGGLE_CASE: return "Aa";
            case ACT_SELECT_WORD: return "Слв";
            case ACT_LEFT: return "←";
            case ACT_SELECT_MODE: return "<·>";
            case ACT_RIGHT: return "→";
            case ACT_SPACE: return "␣";
            case ACT_WORD_LEFT: return "←W";
            case ACT_DOWN: return "↓";
            case ACT_WORD_RIGHT: return "W→";
            case ACT_TTS_SPEAK: return "TTS";
            case ACT_TTS_CLIPBOARD: return I18n.tr("Буф♪", "Clp♪", "Prt♪");
            case ACT_TTS_SHARE_AUDIO: return ".m4a";
            case ACT_TTS_PICK_VOICE: return I18n.tr("Гол", "Voc", "Voz");
            case ACT_TTS_ADD_STRESS: return "а́";
            case ACT_TTS_OPEN_APP: return "MyTTS";
            case ACT_HIDE_KEYBOARD: return "⌄";
            case ACT_OPEN_SETTINGS: return "⚙";
            default: return "?";
        }
    }

    /** Localized human-readable name for action pickers. */
    public static String fullLabel(String action) {
        if (action == null) return I18n.tr("Нет", "None", "Ninguna");
        if (isTextAction(action)) {
            return I18n.tr("Символ: ", "Symbol: ", "Símbolo: ") + textPayload(action);
        }
        switch (action) {
            case ACT_CUSTOM_SYMBOL:
                return I18n.tr("Свой символ / текст…", "Custom symbol / text…", "Símbolo / texto propio…");
            case ACT_NONE:
                return I18n.tr("Нет (автоповтор / настройка)", "None (auto-repeat / config)", "Ninguna (repetir / config)");
            case ACT_EMPTY:
                return I18n.tr("Пустая ячейка", "Empty slot", "Espacio vacío");
            case ACT_TTS_SPEAK:
                return I18n.tr("TTS: Озвучить / Стоп", "TTS: Speak / Stop", "TTS: Leer / Detener");
            case ACT_TTS_CLIPBOARD:
                return I18n.tr("TTS: Озвучить буфер обмена", "TTS: Read clipboard", "TTS: Leer portapapeles");
            case ACT_TTS_SHARE_AUDIO:
                return I18n.tr("TTS: Отправить аудио (.m4a)", "TTS: Share audio (.m4a)", "TTS: Enviar audio (.m4a)");
            case ACT_TTS_PICK_VOICE:
                return I18n.tr("MyTTS: Выбор голоса", "MyTTS: Pick voice", "MyTTS: Elegir voz");
            case ACT_TTS_ADD_STRESS:
                return I18n.tr("MyTTS: Добавить ударение", "MyTTS: Add word stress", "MyTTS: Añadir acento");
            case ACT_TTS_OPEN_APP:
                return I18n.tr("MyTTS: Открыть настройки", "MyTTS: Open app", "MyTTS: Abrir app");
            case ACT_UNDO:
                return I18n.tr("Отменить (Undo)", "Undo", "Deshacer");
            case ACT_REDO:
                return I18n.tr("Повторить (Redo)", "Redo", "Rehacer");
            case ACT_DOC_START:
                return I18n.tr("В начало текста", "Document start", "Inicio del texto");
            case ACT_DOC_END:
                return I18n.tr("В конец текста", "Document end", "Fin del texto");
            case ACT_SELECT_LINE:
                return I18n.tr("Выделить строку", "Select line", "Seleccionar línea");
            case ACT_CLIPBOARD:
                return I18n.tr("Буфер обмена", "Clipboard panel", "Portapapeles");
            case ACT_TAB:
                return "Tab";
            case ACT_BACKSPACE:
                return "Backspace";
            case ACT_CUT:
                return I18n.tr("Вырезать", "Cut", "Cortar");
            case ACT_PASTE:
                return I18n.tr("Вставить", "Paste", "Pegar");
            case ACT_SELECT_ALL:
                return I18n.tr("Выделить всё", "Select all", "Seleccionar todo");
            case ACT_COPY:
                return I18n.tr("Копировать", "Copy", "Copiar");
            case ACT_ENTER:
                return "Enter";
            case ACT_DEL_WORD_LEFT:
                return I18n.tr("Удалить слово слева (a←)", "Delete word left (a←)", "Borrar palabra izq. (a←)");
            case ACT_DEL_WORD_RIGHT:
                return I18n.tr("Удалить слово справа (→b)", "Delete word right (→b)", "Borrar palabra der. (→b)");
            case ACT_LINE_START:
                return I18n.tr("В начало строки", "Line start", "Inicio de línea");
            case ACT_UP:
                return I18n.tr("Курсор вверх", "Cursor up", "Cursor arriba");
            case ACT_LINE_END:
                return I18n.tr("В конец строки", "Line end", "Fin de línea");
            case ACT_CLOSE_ABC:
                return I18n.tr("Вернуться к клавиатуре (АБВ)", "Back to keyboard (ABC)", "Volver al teclado (ABC)");
            case ACT_TOGGLE_CASE:
                return I18n.tr("Сменить регистр (Aa)", "Toggle case (Aa)", "Cambiar mayúsculas (Aa)");
            case ACT_SELECT_WORD:
                return I18n.tr("Выделить слово", "Select word", "Seleccionar palabra");
            case ACT_LEFT:
                return I18n.tr("Курсор влево", "Cursor left", "Cursor izquierda");
            case ACT_SELECT_MODE:
                return I18n.tr("Режим выделения (<···>)", "Selection mode (<···>)", "Modo selección (<···>)");
            case ACT_RIGHT:
                return I18n.tr("Курсор вправо", "Cursor right", "Cursor derecha");
            case ACT_SPACE:
                return I18n.tr("Пробел", "Space", "Espacio");
            case ACT_WORD_LEFT:
                return I18n.tr("На слово влево", "Word left", "Palabra izquierda");
            case ACT_DOWN:
                return I18n.tr("Курсор вниз", "Cursor down", "Cursor abajo");
            case ACT_WORD_RIGHT:
                return I18n.tr("На слово вправо", "Word right", "Palabra derecha");
            case ACT_HIDE_KEYBOARD:
                return I18n.tr("Скрыть клавиатуру", "Hide keyboard", "Ocultar teclado");
            case ACT_OPEN_SETTINGS:
                return I18n.tr("Настройки панели", "Panel settings", "Ajustes del panel");
            default:
                return action;
        }
    }
}
