package app.morphe.extension.swiftkey.mods.tts;

import android.util.Log;

/**
 * JNI bridge to {@code libsilero_ort_jni.so}, which dynamically links to the already-bundled
 * {@code libonnxruntime.so} via {@code dlopen}/{@code dlsym("OrtGetApiBase")} and runs Silero v5
 * Russian acoustic, vocoder, and n-gram stress ONNX sessions plus a native 48 kHz mixed-radix
 * RealISTFT (replacing the 87.9 MB {@code istft_48k.onnx}).
 */
public final class SileroNative {
    private static final String TAG = "SwiftKeySileroTts";
    private static volatile boolean loadAttempted = false;
    private static volatile boolean loaded = false;

    private SileroNative() {}

    public static synchronized boolean ensureLoaded() {
        if (loadAttempted) return loaded;
        loadAttempted = true;
        try {
            // Ensure libonnxruntime.so is mapped into the process before dlopen inside JNI
            try {
                System.loadLibrary("onnxruntime");
            } catch (Throwable ignored) {}
            System.loadLibrary("silero_ort_jni");
            loaded = true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to load libsilero_ort_jni.so", t);
            loaded = false;
        }
        return loaded;
    }

    public static boolean isAvailable() {
        return ensureLoaded();
    }

    public static native long nativeCreate(
            String acousticPath,
            String vocoderPath,
            String ngramPath,
            int numThreads);

    public static native void nativeDestroy(long handle);

    /**
     * Runs {@code ngram_core.onnx} on batched word n-grams.
     * Returns {@code int[wordCount * 4]}: {@code [stressArgmax, stressProbMilli, yoArgmax, yoProbMilli, ...]}.
     */
    public static native int[] nativePredictNgram(long handle, long[] ind, long[] offsets);

    /**
     * Synthesizes 48,000 Hz 16-bit signed PCM mono audio for a Silero v5 token sequence.
     */
    public static native short[] nativeSynthesize(
            long handle,
            long[] sequence,
            long speakerId,
            float speed);
}
