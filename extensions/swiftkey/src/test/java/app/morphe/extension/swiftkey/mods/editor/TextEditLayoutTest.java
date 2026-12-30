package app.morphe.extension.swiftkey.mods.editor;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class TextEditLayoutTest {

    @Test
    public void defaultLayoutHasFiveRowsAndWideSpacebar() {
        List<List<TextEditLayout.Cell>> rows = TextEditLayout.defaultRows();
        assertEquals(5, rows.size());
        assertEquals(6, rows.get(0).size());
        assertEquals(6, rows.get(1).size());
        assertEquals(6, rows.get(2).size());
        assertEquals(6, rows.get(3).size());
        assertEquals(4, rows.get(4).size());
        assertEquals(TextEditLayout.ACT_SPACE, rows.get(4).get(0).action);
        assertEquals(3, rows.get(4).get(0).weight);
    }

    @Test
    public void jsonRoundtripPreservesActionsLongPressAndWeights() {
        List<List<TextEditLayout.Cell>> rows = TextEditLayout.defaultRows();
        rows.get(0).get(0).action = TextEditLayout.ACT_TTS_SPEAK;
        rows.get(0).get(0).longAction = TextEditLayout.ACT_TTS_PICK_VOICE;
        rows.get(4).get(0).weight = 2;
        rows.get(4).add(1, new TextEditLayout.Cell(TextEditLayout.ACT_TTS_ADD_STRESS, TextEditLayout.ACT_TTS_OPEN_APP, 1));

        String json = TextEditLayout.toJson(rows);
        List<List<TextEditLayout.Cell>> restored = TextEditLayout.fromJson(json);

        assertEquals(5, restored.size());
        assertEquals(TextEditLayout.ACT_TTS_SPEAK, restored.get(0).get(0).action);
        assertEquals(TextEditLayout.ACT_TTS_PICK_VOICE, restored.get(0).get(0).longAction);
        assertEquals(5, restored.get(4).size());
        assertEquals(2, restored.get(4).get(0).weight);
        assertEquals(TextEditLayout.ACT_TTS_ADD_STRESS, restored.get(4).get(1).action);
        assertEquals(TextEditLayout.ACT_TTS_OPEN_APP, restored.get(4).get(1).longAction);
    }

    @Test
    public void malformedJsonFallsBackToDefaultLayout() {
        assertEquals(5, TextEditLayout.fromJson(null).size());
        assertEquals(5, TextEditLayout.fromJson("").size());
        assertEquals(5, TextEditLayout.fromJson("{broken").size());
        assertEquals(5, TextEditLayout.fromJson("[[{\"a\":\"UNDO\"}]]").size());
    }

    @Test
    public void swapCellsExchangesActionsAndLongActionsWhileKeepingWeights() {
        List<List<TextEditLayout.Cell>> rows = TextEditLayout.defaultRows();
        rows.get(0).get(0).longAction = TextEditLayout.ACT_TTS_PICK_VOICE;
        assertTrue(TextEditLayout.swapCells(rows, 0, 0, 4, 0));

        assertEquals(TextEditLayout.ACT_SPACE, rows.get(0).get(0).action);
        assertEquals(TextEditLayout.ACT_NONE, rows.get(0).get(0).longAction);
        assertEquals(1, rows.get(0).get(0).weight);

        assertEquals(TextEditLayout.ACT_UNDO, rows.get(4).get(0).action);
        assertEquals(TextEditLayout.ACT_TTS_PICK_VOICE, rows.get(4).get(0).longAction);
        assertEquals(3, rows.get(4).get(0).weight);
    }

    @Test
    public void addMyTtsButtonShrinksSpacebarAndIsIdempotent() {
        List<List<TextEditLayout.Cell>> rows = TextEditLayout.defaultRows();
        assertTrue(TextEditLayout.addMyTtsButton(rows));
        assertEquals(5, rows.get(4).size());
        assertEquals(2, rows.get(4).get(0).weight);
        assertEquals(TextEditLayout.ACT_TTS_SPEAK, rows.get(4).get(1).action);
        assertEquals(TextEditLayout.ACT_TTS_PICK_VOICE, rows.get(4).get(1).longAction);

        // Calling a second time does not duplicate TTS_SPEAK
        assertFalse(TextEditLayout.addMyTtsButton(rows));
    }

    @Test
    public void allActionsHaveUniqueIdsAndNonEmptyLabels() {
        Set<String> seen = new HashSet<>();
        for (String action : TextEditLayout.ALL_PRIMARY_ACTIONS) {
            assertNotNull(action);
            assertTrue("Duplicate action: " + action, seen.add(action));
            if (!TextEditLayout.ACT_CUSTOM_SYMBOL.equals(action)) {
                assertEquals(action, TextEditLayout.normalizePrimary(action));
            }
            assertFalse(TextEditLayout.shortLabel(action).isEmpty());
            assertFalse(TextEditLayout.fullLabel(action).isEmpty());
        }
        assertEquals(TextEditLayout.ACT_NONE, TextEditLayout.normalizeLong(TextEditLayout.ACT_EMPTY));
        assertEquals(TextEditLayout.ACT_NONE, TextEditLayout.normalizeLong("NO_SUCH_ACTION"));
    }

    @Test
    public void customSymbolActionsRoundtripAndNormalizeCleanly() {
        String emDash = TextEditLayout.makeTextAction("—");
        String guillemets = TextEditLayout.makeTextAction("«»");
        assertTrue(TextEditLayout.isTextAction(emDash));
        assertEquals("—", TextEditLayout.textPayload(emDash));
        assertEquals("«»", TextEditLayout.shortLabel(guillemets));
        assertTrue(TextEditLayout.fullLabel(emDash).contains("—"));

        List<List<TextEditLayout.Cell>> rows = TextEditLayout.defaultRows();
        rows.get(0).get(0).longAction = emDash;
        rows.get(1).get(0).action = guillemets;
        List<List<TextEditLayout.Cell>> restored = TextEditLayout.fromJson(TextEditLayout.toJson(rows));
        assertEquals(emDash, restored.get(0).get(0).longAction);
        assertEquals(guillemets, restored.get(1).get(0).action);
    }
}
