package hooman.morphe.extension.swiftkey.gigaam;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class GigaAmModelStorageTest {
    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void deleteOnnxModelFilesRemovesOnlyOnnxModelAndKeepsGgufInSharedFolder() throws Exception {
        File shared = tmp.newFolder("GigaAM");
        File enc = new File(shared, "encoder.int8.onnx");
        File dec = new File(shared, "decoder.onnx");
        File joi = new File(shared, "joiner.onnx");
        File tok = new File(shared, "tokens.txt");
        File gguf = new File(shared, "GigaAM-Dev-Q8_0.gguf");
        File note = new File(shared, "keep.txt");
        for (File f : new File[] {enc, dec, joi, tok, gguf, note}) {
            assertTrue(f.createNewFile());
        }

        assertTrue(GigaAmVoiceConfig.isValidModelDir(shared));
        assertTrue(GigaAmVoiceConfig.deleteOnnxModelFiles(shared, false));

        assertFalse(enc.exists());
        assertFalse(dec.exists());
        assertFalse(joi.exists());
        assertFalse(tok.exists());
        assertFalse(GigaAmVoiceConfig.isValidModelDir(shared));
        assertTrue(gguf.exists());
        assertTrue(note.exists());
        assertTrue(shared.exists());
    }

    @Test
    public void deleteGgufModelFileRemovesGgufAndTempFile() throws Exception {
        File dir = tmp.newFolder("gguf");
        File gguf = new File(dir, "GigaAM-Dev-Q8_0.gguf");
        File ggufTmp = new File(dir, "GigaAM-Dev-Q8_0.gguf.tmp");
        assertTrue(gguf.createNewFile());
        assertTrue(ggufTmp.createNewFile());

        assertTrue(GigaAmVoiceConfig.deleteGgufModelFile(gguf));
        assertFalse(gguf.exists());
        assertFalse(ggufTmp.exists());
    }

    @Test
    public void deleteUkrainianModelFilesRemovesModelAndEmptyDir() throws Exception {
        File uk = tmp.newFolder("uk");
        File model = new File(uk, "model.int8.onnx");
        File tok = new File(uk, "tokens.txt");
        assertTrue(model.createNewFile());
        assertTrue(tok.createNewFile());

        assertTrue(GigaAmVoiceConfig.isValidUkrainianModelDir(uk));
        assertTrue(GigaAmVoiceConfig.deleteUkrainianModelFiles(uk, true));

        assertFalse(model.exists());
        assertFalse(tok.exists());
        assertFalse(uk.exists());
    }

    @Test
    public void migratePrivateToSharedMovesModelsAndCleansDuplicates() throws Exception {
        File priv = tmp.newFolder("priv");
        File privOnnx = new File(priv, "gigaam_v4");
        assertTrue(privOnnx.mkdirs());
        for (String name : new String[] {"encoder.int8.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"}) {
            assertTrue(new File(privOnnx, name).createNewFile());
        }
        File privGgufDir = new File(priv, "gguf");
        assertTrue(privGgufDir.mkdirs());
        assertTrue(new File(privGgufDir, "GigaAM-Dev-Q8_0.gguf").createNewFile());

        File shared = tmp.newFolder("shared");
        int moved = GigaAmVoiceConfig.migratePrivateToShared(priv, shared);
        assertTrue(moved == 2);
        assertTrue(GigaAmVoiceConfig.isValidModelDir(shared));
        assertTrue(new File(shared, "GigaAM-Dev-Q8_0.gguf").isFile());
        assertFalse(privOnnx.exists());
        assertFalse(new File(privGgufDir, "GigaAM-Dev-Q8_0.gguf").exists());

        // Second scenario: duplicate in private when shared already exists -> deletes private duplicate only
        assertTrue(privOnnx.mkdirs());
        for (String name : new String[] {"encoder.int8.onnx", "decoder.onnx", "joiner.onnx", "tokens.txt"}) {
            assertTrue(new File(privOnnx, name).createNewFile());
        }
        int cleaned = GigaAmVoiceConfig.migratePrivateToShared(priv, shared);
        assertTrue(cleaned == 1);
        assertFalse(privOnnx.exists());
        assertTrue(GigaAmVoiceConfig.isValidModelDir(shared));
    }

    @Test
    public void deleteDownloadedTinyAsrPackKeepsVadUntilLastTzfRemoved() throws Exception {
        File tinyDir = tmp.newFolder("tinyasr");
        File packA = new File(tinyDir, "en-ru-uk.tzf");
        File packB = new File(tinyDir, "ru-uz_author.tzf");
        File vad = new File(tinyDir, "silero_vad.onnx");
        File lid = new File(tinyDir, GigaAmVoiceConfig.TINYASR_LID_FILE);
        for (File f : new File[] {packA, packB, vad, lid}) {
            assertTrue(f.createNewFile());
        }

        GigaAmVoiceConfig.DownloadedModelPack pA = new GigaAmVoiceConfig.DownloadedModelPack(
                "tinyasr:en-ru-uk", "tinyasr", "TinyASR (en-ru-uk)", packA, 1024L, false, false);
        GigaAmVoiceConfig.DownloadedModelPack pB = new GigaAmVoiceConfig.DownloadedModelPack(
                "tinyasr:ru-uz_author", "tinyasr", "TinyASR RU+UZ", packB, 1024L, true, false);

        // Deleting first unused pack leaves VAD/LID intact for the remaining active pack.
        assertTrue(GigaAmVoiceConfig.deleteDownloadedModelPack(null, pA));
        assertFalse(packA.exists());
        assertTrue(packB.exists());
        assertTrue(vad.exists());
        assertTrue(lid.exists());

        // Deleting the last remaining .tzf pack also removes shared VAD & LID helpers.
        assertTrue(GigaAmVoiceConfig.deleteDownloadedModelPack(null, pB));
        assertFalse(packB.exists());
        assertFalse(vad.exists());
        assertFalse(lid.exists());
    }

    @Test
    public void tinyAsrRuitV2UpdateDetection() throws Exception {
        File ruit = tmp.newFile("en-ru-uk_ruit.tzf");
        // File modified before v2 release (2026-12-30) with no recorded version -> update available.
        assertTrue(ruit.setLastModified(GigaAmVoiceConfig.TINYASR_RUIT_V2_RELEASE_MS - 86_400_000L));
        assertTrue(GigaAmVoiceConfig.isTinyAsrRuitFileOutdated(ruit, 0));
        assertTrue(GigaAmVoiceConfig.isTinyAsrRuitFileOutdated(ruit, 1));
        assertFalse(GigaAmVoiceConfig.isTinyAsrRuitFileOutdated(ruit, GigaAmVoiceConfig.TINYASR_RUIT_LATEST_VERSION));

        // File downloaded after v2 release -> already v2.
        assertTrue(ruit.setLastModified(GigaAmVoiceConfig.TINYASR_RUIT_V2_RELEASE_MS + 3_600_000L));
        assertFalse(GigaAmVoiceConfig.isTinyAsrRuitFileOutdated(ruit, 0));
    }
}
