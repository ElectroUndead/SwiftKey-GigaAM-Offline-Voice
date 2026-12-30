package app.morphe.extension.swiftkey.mods.tts;

import android.media.AudioFormat;
import android.speech.tts.SynthesisCallback;
import android.speech.tts.SynthesisRequest;
import android.speech.tts.TextToSpeech;
import android.speech.tts.TextToSpeechService;

import app.morphe.extension.swiftkey.mods.settings.ModSettings;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Registers SwiftKey Reborn's built-in Sherpa-ONNX offline voices as a standard Android system
 * {@link TextToSpeechService}, allowing any third-party app (e-book readers, TalkBack, browsers)
 * to use the downloaded voices without installing MyTTS or RuVoice.
 */
public final class TtsSystemService extends TextToSpeechService {
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    @Override
    public void onCreate() {
        super.onCreate();
        ModSettings.init(this);
    }

    @Override
    protected int onIsLanguageAvailable(String lang, String country, String variant) {
        if (!SherpaTtsEngine.hasAnyInstalledVoice(this)) {
            return TextToSpeech.LANG_MISSING_DATA;
        }
        String l = lang != null ? lang.toLowerCase() : "";
        if (l.startsWith("ru") || l.startsWith("uk") || l.startsWith("en")) {
            return TextToSpeech.LANG_COUNTRY_AVAILABLE;
        }
        return TextToSpeech.LANG_AVAILABLE;
    }

    @Override
    protected String[] onGetLanguage() {
        SherpaTtsEngine.VoiceModel v = SherpaTtsEngine.resolveActiveVoice(this);
        if (v != null && "en".equals(v.lang)) return new String[]{"eng", "USA", ""};
        if (v != null && "uk".equals(v.lang)) return new String[]{"ukr", "UKR", ""};
        return new String[]{"rus", "RUS", ""};
    }

    @Override
    protected int onLoadLanguage(String lang, String country, String variant) {
        return onIsLanguageAvailable(lang, country, variant);
    }

    @Override
    protected void onStop() {
        cancelled.set(true);
    }

    @Override
    protected void onSynthesizeText(SynthesisRequest request, SynthesisCallback callback) {
        if (request == null || callback == null) return;
        ModSettings.init(this);
        cancelled.set(false);

        CharSequence cs = request.getCharSequenceText();
        String text = cs != null ? cs.toString().trim() : "";
        if (text.isEmpty()) {
            callback.done();
            return;
        }
        if (ModSettings.ttsSmartClean()) {
            text = TtsTextCleaner.cleanForSpeech(text);
        }
        if (text.isEmpty()) {
            callback.done();
            return;
        }

        int reqRate = request.getSpeechRate();
        float speed = reqRate > 0 ? Math.max(0.5f, Math.min(2.0f, reqRate / 100f)) : ModSettings.ttsSpeechRate();
        final boolean[] started = {false};

        boolean ok = SherpaTtsEngine.synthesizeForSystemService(this, text, speed, cancelled, (sr, pcm, len) -> {
            if (cancelled.get()) return false;
            if (!started[0]) {
                callback.start(sr, AudioFormat.ENCODING_PCM_16BIT, 1);
                started[0] = true;
            }
            int maxChunk = Math.max(1024, callback.getMaxBufferSize());
            int off = 0;
            while (off < len && !cancelled.get()) {
                int n = Math.min(maxChunk, len - off);
                if (callback.audioAvailable(pcm, off, n) != TextToSpeech.SUCCESS) {
                    return false;
                }
                off += n;
            }
            return !cancelled.get();
        });

        if (ok || started[0]) {
            callback.done();
        } else {
            callback.error();
        }
    }
}
