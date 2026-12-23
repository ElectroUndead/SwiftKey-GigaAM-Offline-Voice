package app.morphe.extension.swiftkey.mods.layout;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

public class LayoutPresetsTest {
    private static SwiftKeyLayoutCodec.Key k(String label, double width) {
        return new SwiftKeyLayoutCodec.Key(
                null,
                "",
                null,
                "",
                label,
                "",
                width,
                (byte) 0,
                null,
                null
        );
    }

    private static SwiftKeyLayoutCodec.Layout sampleRuLayout() {
        SwiftKeyLayoutCodec.Row r0 = new SwiftKeyLayoutCodec.Row(0, (byte) 0, 1.0,
                new java.util.ArrayList<>(Arrays.asList(k("1", 10), k("2", 10), k("3", 10), k("4", 10), k("5", 10),
                        k("6", 10), k("7", 10), k("8", 10), k("9", 10), k("0", 10))));
        SwiftKeyLayoutCodec.Row r1 = new SwiftKeyLayoutCodec.Row(0, (byte) 0, 1.0,
                new java.util.ArrayList<>(Arrays.asList(k("й", 20), k("е", 20), k("ь", 20), k("р", 20), k("н", 20))));
        SwiftKeyLayoutCodec.Row r2 = new SwiftKeyLayoutCodec.Row(0, (byte) 0, 1.0,
                new java.util.ArrayList<>(Arrays.asList(k("<", 15), k(",", 15), k(" ", 40), k(".", 15), k(">", 15))));
        return new SwiftKeyLayoutCodec.Layout(null,
                Arrays.asList(r0, r1, r2), new byte[0]);
    }

    @Test
    public void arrowsTopRightMovesArrowsToRow0AndNormalizes() {
        SwiftKeyLayoutCodec.Layout l = sampleRuLayout();
        LayoutPresets.ApplyResult res = LayoutPresets.apply(l, LayoutPresets.Preset.ARROWS_TOP_RIGHT);
        assertTrue(res.modifiedKeys >= 2);
        assertEquals(12, l.rows.get(0).keys.size());
        assertEquals(3, l.rows.get(2).keys.size());
        assertEquals(100.0, l.rows.get(0).totalWidth(), 0.2);
        assertEquals(100.0, l.rows.get(2).totalWidth(), 0.2);
    }

    @Test
    public void passwordRuEnSetsLatinHints() {
        SwiftKeyLayoutCodec.Layout l = sampleRuLayout();
        LayoutPresets.ApplyResult res = LayoutPresets.apply(l, LayoutPresets.Preset.PASSWORD_RU_EN);
        assertTrue(res.modifiedKeys >= 5);
        assertEquals("q", l.rows.get(1).keys.get(0).hint);
        assertTrue(l.rows.get(1).keys.get(0).longPress.startsWith("q"));
    }

    @Test
    public void jbak2XmlImportAppliesHintsAndPopups() {
        SwiftKeyLayoutCodec.Layout l = sampleRuLayout();
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<Keyboard>"
                + "<Row><Key android:keyLabel=\"е\" android:smallLabel=\"ё\" android:popupCharacters=\"ё€\"/>"
                + "<Key android:keyLabel=\"р\\n₽\" android:popupCharacters=\"₽®\"/></Row>"
                + "</Keyboard>";
        byte[] bytes = xml.getBytes(StandardCharsets.UTF_8);
        assertTrue(LayoutPresets.looksLikeJbak2OrZip(bytes));
        LayoutPresets.ApplyResult res = LayoutPresets.importJbak2IntoLayout(l, bytes);
        assertEquals(2, res.modifiedKeys);
        assertEquals("ё", l.rows.get(1).keys.get(1).hint);
        assertEquals("₽", l.rows.get(1).keys.get(3).hint);
    }

    @Test
    public void buildDiffLinesReportsMovedAndUpdatedKeys() {
        SwiftKeyLayoutCodec.Layout before = sampleRuLayout();
        SwiftKeyLayoutCodec.Layout after = before.copy();
        LayoutPresets.apply(after, LayoutPresets.Preset.ARROWS_TOP_RIGHT);
        String diff = String.join("\n", LayoutPresets.buildDiffLines(before, after, true));
        assertTrue(diff.contains("добавлены:"));
        assertTrue(diff.contains("удалены:"));

        SwiftKeyLayoutCodec.Layout typoAfter = before.copy();
        LayoutPresets.apply(typoAfter, LayoutPresets.Preset.TYPOGRAPHY_TEXT);
        String typoDiff = String.join("\n", LayoutPresets.buildDiffLines(before, typoAfter, true));
        assertTrue(typoDiff.contains("₽"));
        assertTrue(typoDiff.contains("№"));
        assertTrue(typoDiff.contains("удержание +"));
    }
}
