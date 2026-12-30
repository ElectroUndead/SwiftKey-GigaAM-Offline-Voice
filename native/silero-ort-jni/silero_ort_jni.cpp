#include <android/log.h>
#include <dlfcn.h>
#include <jni.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vector>

#include "onnxruntime_c_api.h"
#include "silero_istft.h"

#define LOG_TAG "SwiftKeySileroJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

using OrtGetApiBaseFn = const OrtApiBase* (*)(void);

const OrtApi* g_ort = nullptr;
void* g_ort_lib = nullptr;

const OrtApi* load_ort_api() {
    if (g_ort != nullptr) return g_ort;
    if (g_ort_lib == nullptr) {
        g_ort_lib = dlopen("libonnxruntime.so", RTLD_NOW | RTLD_GLOBAL);
        if (g_ort_lib == nullptr) {
            LOGE("dlopen(libonnxruntime.so) failed: %s", dlerror());
            return nullptr;
        }
    }
    auto get_base = reinterpret_cast<OrtGetApiBaseFn>(dlsym(g_ort_lib, "OrtGetApiBase"));
    if (get_base == nullptr) {
        LOGE("dlsym(OrtGetApiBase) failed: %s", dlerror());
        return nullptr;
    }
    const OrtApiBase* base = get_base();
    if (base == nullptr) {
        LOGE("OrtGetApiBase() returned null");
        return nullptr;
    }
    const OrtApi* api = base->GetApi(ORT_API_VERSION);
    if (api == nullptr) {
        LOGE("GetApi(%d) returned null (lib version: %s)",
             ORT_API_VERSION, base->GetVersionString ? base->GetVersionString() : "?");
        return nullptr;
    }
    LOGI("Loaded ORT C API v%d (runtime %s)",
         ORT_API_VERSION, base->GetVersionString ? base->GetVersionString() : "?");
    g_ort = api;
    return g_ort;
}

bool check_status(const OrtApi* ort, OrtStatus* st, const char* what) {
    if (st == nullptr) return true;
    const char* msg = ort->GetErrorMessage(st);
    LOGE("ORT error in %s: %s", what, msg ? msg : "unknown");
    ort->ReleaseStatus(st);
    return false;
}

struct SileroHandle {
    const OrtApi* ort = nullptr;
    OrtEnv* env = nullptr;
    OrtMemoryInfo* mem_info = nullptr;
    OrtSession* acoustic = nullptr;
    OrtSession* vocoder = nullptr;
    OrtSession* ngram = nullptr;

    ~SileroHandle() {
        if (ort) {
            if (ngram) ort->ReleaseSession(ngram);
            if (vocoder) ort->ReleaseSession(vocoder);
            if (acoustic) ort->ReleaseSession(acoustic);
            if (mem_info) ort->ReleaseMemoryInfo(mem_info);
            if (env) ort->ReleaseEnv(env);
        }
    }
};

std::string jstring_to_utf8(JNIEnv* env, jstring s) {
    if (s == nullptr) return {};
    const char* chars = env->GetStringUTFChars(s, nullptr);
    if (chars == nullptr) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

OrtSession* create_session(const OrtApi* ort, OrtEnv* env, const std::string& path, int threads) {
    OrtSessionOptions* opts = nullptr;
    if (!check_status(ort, ort->CreateSessionOptions(&opts), "CreateSessionOptions")) {
        return nullptr;
    }
    check_status(ort, ort->SetIntraOpNumThreads(opts, threads), "SetIntraOpNumThreads");
    check_status(ort, ort->SetInterOpNumThreads(opts, 1), "SetInterOpNumThreads");
    check_status(ort, ort->SetSessionGraphOptimizationLevel(opts, ORT_ENABLE_ALL), "SetSessionGraphOptimizationLevel");

    OrtSession* sess = nullptr;
    OrtStatus* st = ort->CreateSession(env, path.c_str(), opts, &sess);
    ort->ReleaseSessionOptions(opts);
    if (!check_status(ort, st, path.c_str())) {
        return nullptr;
    }
    return sess;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_app_morphe_extension_swiftkey_mods_tts_SileroNative_nativeCreate(
        JNIEnv* env, jclass /*clazz*/,
        jstring jAcoustic, jstring jVocoder, jstring jNgram, jint numThreads) {
    const OrtApi* ort = load_ort_api();
    if (!ort) return 0;

    std::string acoustic_path = jstring_to_utf8(env, jAcoustic);
    std::string vocoder_path = jstring_to_utf8(env, jVocoder);
    std::string ngram_path = jstring_to_utf8(env, jNgram);
    if (acoustic_path.empty() || vocoder_path.empty()) {
        LOGE("nativeCreate: empty acoustic or vocoder path");
        return 0;
    }

    int threads = std::max(1, std::min(4, static_cast<int>(numThreads)));
    auto* h = new SileroHandle();
    h->ort = ort;

    if (!check_status(ort, ort->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "SileroV5", &h->env), "CreateEnv")) {
        delete h;
        return 0;
    }
    if (!check_status(ort, ort->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &h->mem_info), "CreateCpuMemoryInfo")) {
        delete h;
        return 0;
    }

    h->acoustic = create_session(ort, h->env, acoustic_path, threads);
    if (!h->acoustic) {
        delete h;
        return 0;
    }
    h->vocoder = create_session(ort, h->env, vocoder_path, threads);
    if (!h->vocoder) {
        delete h;
        return 0;
    }
    if (!ngram_path.empty()) {
        h->ngram = create_session(ort, h->env, ngram_path, 1);
        if (!h->ngram) {
            LOGW("nativeCreate: optional ngram session failed to load; continuing without neural stress");
        }
    }
    LOGI("Silero v5 sessions ready (threads=%d, ngram=%s)", threads, h->ngram ? "yes" : "no");
    return reinterpret_cast<jlong>(h);
}

JNIEXPORT void JNICALL
Java_app_morphe_extension_swiftkey_mods_tts_SileroNative_nativeDestroy(
        JNIEnv* /*env*/, jclass /*clazz*/, jlong handle) {
    auto* h = reinterpret_cast<SileroHandle*>(handle);
    delete h;
}

// Runs ngram_core.onnx on batched word n-grams.
// Returns int[W * 4]: for each word i -> [stressArgmax, stressProbMilli, yoArgmax, yoProbMilli].
JNIEXPORT jintArray JNICALL
Java_app_morphe_extension_swiftkey_mods_tts_SileroNative_nativePredictNgram(
        JNIEnv* env, jclass /*clazz*/, jlong handle, jlongArray jInd, jlongArray jOffsets) {
    auto* h = reinterpret_cast<SileroHandle*>(handle);
    if (!h || !h->ort || !h->ngram || !jInd || !jOffsets) return nullptr;

    jsize ind_len = env->GetArrayLength(jInd);
    jsize off_len = env->GetArrayLength(jOffsets);
    if (ind_len <= 0 || off_len <= 0) return nullptr;

    std::vector<int64_t> ind(static_cast<size_t>(ind_len));
    std::vector<int64_t> offsets(static_cast<size_t>(off_len));
    env->GetLongArrayRegion(jInd, 0, ind_len, reinterpret_cast<jlong*>(ind.data()));
    env->GetLongArrayRegion(jOffsets, 0, off_len, reinterpret_cast<jlong*>(offsets.data()));

    const OrtApi* ort = h->ort;
    int64_t ind_shape[1] = {ind_len};
    int64_t off_shape[1] = {off_len};

    OrtValue* in_ind = nullptr;
    OrtValue* in_off = nullptr;
    if (!check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, ind.data(), ind.size() * sizeof(int64_t),
            ind_shape, 1, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &in_ind), "ngram ind")) {
        return nullptr;
    }
    if (!check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, offsets.data(), offsets.size() * sizeof(int64_t),
            off_shape, 1, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &in_off), "ngram offsets")) {
        ort->ReleaseValue(in_ind);
        return nullptr;
    }

    const char* in_names[2] = {"ind", "offsets"};
    const OrtValue* in_vals[2] = {in_ind, in_off};
    const char* out_names[2] = {"stress_logits", "yo_logits"};
    OrtValue* out_vals[2] = {nullptr, nullptr};

    bool ok = check_status(ort, ort->Run(h->ngram, nullptr, in_names, in_vals, 2, out_names, 2, out_vals), "ngram Run");
    ort->ReleaseValue(in_ind);
    ort->ReleaseValue(in_off);
    if (!ok || !out_vals[0] || !out_vals[1]) {
        if (out_vals[0]) ort->ReleaseValue(out_vals[0]);
        if (out_vals[1]) ort->ReleaseValue(out_vals[1]);
        return nullptr;
    }

    auto read_2d = [&](OrtValue* val, float** data_out, int64_t& rows, int64_t& cols) -> bool {
        OrtTensorTypeAndShapeInfo* info = nullptr;
        if (!check_status(ort, ort->GetTensorTypeAndShape(val, &info), "GetTensorTypeAndShape")) return false;
        size_t ndims = 0;
        if (!check_status(ort, ort->GetDimensionsCount(info, &ndims), "GetDimensionsCount")) {
            ort->ReleaseTensorTypeAndShapeInfo(info);
            return false;
        }
        std::vector<int64_t> dims(ndims);
        if (!check_status(ort, ort->GetDimensions(info, dims.data(), ndims), "GetDimensions")) {
            ort->ReleaseTensorTypeAndShapeInfo(info);
            return false;
        }
        ort->ReleaseTensorTypeAndShapeInfo(info);
        if (ndims != 2) return false;
        rows = dims[0];
        cols = dims[1];
        return check_status(ort, ort->GetTensorMutableData(val, reinterpret_cast<void**>(data_out)), "GetTensorMutableData");
    };

    float* s_data = nullptr;
    float* y_data = nullptr;
    int64_t s_rows = 0, s_cols = 0, y_rows = 0, y_cols = 0;
    bool shapes_ok = read_2d(out_vals[0], &s_data, s_rows, s_cols)
            && read_2d(out_vals[1], &y_data, y_rows, y_cols)
            && s_rows == off_len && y_rows == off_len && s_cols > 0 && y_cols > 0;

    jintArray result = nullptr;
    if (shapes_ok) {
        std::vector<jint> packed(static_cast<size_t>(off_len) * 4);
        auto softmax_argmax = [](const float* row, int64_t cols, jint& best_idx, jint& best_prob_milli) {
            double max_v = static_cast<double>(row[0]);
            int64_t arg = 0;
            for (int64_t c = 1; c < cols; ++c) {
                double v = static_cast<double>(row[c]);
                if (v > max_v) { max_v = v; arg = c; }
            }
            double sum = 0.0;
            for (int64_t c = 0; c < cols; ++c) {
                sum += std::exp(static_cast<double>(row[c]) - max_v);
            }
            double prob = sum > 0.0 ? (1.0 / sum) : 0.0;
            best_idx = static_cast<jint>(arg);
            best_prob_milli = static_cast<jint>(std::lround(prob * 1000.0));
        };
        for (int64_t w = 0; w < off_len; ++w) {
            softmax_argmax(s_data + w * s_cols, s_cols, packed[w * 4 + 0], packed[w * 4 + 1]);
            softmax_argmax(y_data + w * y_cols, y_cols, packed[w * 4 + 2], packed[w * 4 + 3]);
        }
        result = env->NewIntArray(static_cast<jsize>(packed.size()));
        if (result) {
            env->SetIntArrayRegion(result, 0, static_cast<jsize>(packed.size()), packed.data());
        }
    }

    ort->ReleaseValue(out_vals[0]);
    ort->ReleaseValue(out_vals[1]);
    return result;
}

// Synthesizes 48 kHz 16-bit signed PCM mono audio for a tokenized Silero v5 sequence.
JNIEXPORT jshortArray JNICALL
Java_app_morphe_extension_swiftkey_mods_tts_SileroNative_nativeSynthesize(
        JNIEnv* env, jclass /*clazz*/, jlong handle,
        jlongArray jSeq, jlong speakerId, jfloat speed) {
    auto* h = reinterpret_cast<SileroHandle*>(handle);
    if (!h || !h->ort || !h->acoustic || !h->vocoder || !jSeq) return nullptr;

    jsize seq_len = env->GetArrayLength(jSeq);
    if (seq_len <= 0) return nullptr;

    std::vector<int64_t> seq(static_cast<size_t>(seq_len));
    env->GetLongArrayRegion(jSeq, 0, seq_len, reinterpret_cast<jlong*>(seq.data()));

    float clamped_speed = std::max(0.5f, std::min(2.5f, static_cast<float>(speed)));
    // In Silero v5 acoustic_v5_ru.onnx, durs_rate is a speed multiplier (>1 = faster, <1 = slower).
    float dur_scale = clamped_speed;

    int64_t spk[1] = {static_cast<int64_t>(speakerId)};
    std::vector<float> durs_rate(static_cast<size_t>(seq_len), dur_scale);
    std::vector<float> pitch_coefs(static_cast<size_t>(seq_len), 1.0f);

    const OrtApi* ort = h->ort;
    int64_t seq_shape[2] = {1, seq_len};
    int64_t spk_shape[1] = {1};

    OrtValue* in_seq = nullptr;
    OrtValue* in_spk = nullptr;
    OrtValue* in_dur = nullptr;
    OrtValue* in_pitch = nullptr;

    auto release_acoustic_inputs = [&]() {
        if (in_seq) ort->ReleaseValue(in_seq);
        if (in_spk) ort->ReleaseValue(in_spk);
        if (in_dur) ort->ReleaseValue(in_dur);
        if (in_pitch) ort->ReleaseValue(in_pitch);
    };

    if (!check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, seq.data(), seq.size() * sizeof(int64_t),
            seq_shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &in_seq), "seq")
        || !check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, spk, sizeof(spk),
            spk_shape, 1, ONNX_TENSOR_ELEMENT_DATA_TYPE_INT64, &in_spk), "spk")
        || !check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, durs_rate.data(), durs_rate.size() * sizeof(float),
            seq_shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in_dur), "durs_rate")
        || !check_status(ort, ort->CreateTensorWithDataAsOrtValue(
            h->mem_info, pitch_coefs.data(), pitch_coefs.size() * sizeof(float),
            seq_shape, 2, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in_pitch), "pitch_coefs")) {
        release_acoustic_inputs();
        return nullptr;
    }

    const char* ac_in_names[4] = {"sequence", "speaker_ids", "durs_rate", "pitch_coefs"};
    const OrtValue* ac_in_vals[4] = {in_seq, in_spk, in_dur, in_pitch};
    const char* ac_out_names[1] = {"mel"};
    OrtValue* ac_out_vals[1] = {nullptr};

    bool ac_ok = check_status(ort, ort->Run(
            h->acoustic, nullptr, ac_in_names, ac_in_vals, 4, ac_out_names, 1, ac_out_vals), "acoustic Run");
    release_acoustic_inputs();
    if (!ac_ok || !ac_out_vals[0]) {
        if (ac_out_vals[0]) ort->ReleaseValue(ac_out_vals[0]);
        return nullptr;
    }

    // Feed mel directly to vocoder -> mag, x, y
    const char* voc_in_names[1] = {"mel"};
    const OrtValue* voc_in_vals[1] = {ac_out_vals[0]};
    const char* voc_out_names[3] = {"mag", "x", "y"};
    OrtValue* voc_out_vals[3] = {nullptr, nullptr, nullptr};

    bool voc_ok = check_status(ort, ort->Run(
            h->vocoder, nullptr, voc_in_names, voc_in_vals, 1, voc_out_names, 3, voc_out_vals), "vocoder Run");
    ort->ReleaseValue(ac_out_vals[0]);
    if (!voc_ok || !voc_out_vals[0] || !voc_out_vals[1] || !voc_out_vals[2]) {
        for (auto* v : voc_out_vals) if (v) ort->ReleaseValue(v);
        return nullptr;
    }

    OrtTensorTypeAndShapeInfo* mag_info = nullptr;
    bool shape_ok = check_status(ort, ort->GetTensorTypeAndShape(voc_out_vals[0], &mag_info), "mag shape");
    int64_t bins = 0, frames = 0;
    if (shape_ok && mag_info) {
        size_t ndims = 0;
        bool dims_ok = check_status(ort, ort->GetDimensionsCount(mag_info, &ndims), "mag GetDimensionsCount");
        std::vector<int64_t> dims(dims_ok ? ndims : 0);
        if (dims_ok && ndims > 0) {
            dims_ok = check_status(ort, ort->GetDimensions(mag_info, dims.data(), ndims), "mag GetDimensions");
        }
        ort->ReleaseTensorTypeAndShapeInfo(mag_info);
        if (dims_ok && ndims == 3 && dims[0] == 1) {
            bins = dims[1];
            frames = dims[2];
        } else {
            LOGE("Unexpected vocoder mag ndims=%zu", ndims);
            shape_ok = false;
        }
    }

    float* mag_data = nullptr;
    float* x_data = nullptr;
    float* y_data = nullptr;
    if (shape_ok && bins == silero_istft::N_BINS && frames > 0) {
        shape_ok = check_status(ort, ort->GetTensorMutableData(voc_out_vals[0], reinterpret_cast<void**>(&mag_data)), "mag data")
                && check_status(ort, ort->GetTensorMutableData(voc_out_vals[1], reinterpret_cast<void**>(&x_data)), "x data")
                && check_status(ort, ort->GetTensorMutableData(voc_out_vals[2], reinterpret_cast<void**>(&y_data)), "y data");
    } else {
        LOGE("Unexpected vocoder shape bins=%lld frames=%lld (expected bins=%d)",
             static_cast<long long>(bins), static_cast<long long>(frames), silero_istft::N_BINS);
        shape_ok = false;
    }

    jshortArray pcm_out = nullptr;
    if (shape_ok) {
        std::vector<float> audio = silero_istft::synthesize_istft(mag_data, x_data, y_data, static_cast<int>(frames));
        if (!audio.empty()) {
            std::vector<jshort> pcm(audio.size());
            for (size_t i = 0; i < audio.size(); ++i) {
                float s = std::max(-1.0f, std::min(1.0f, audio[i]));
                pcm[i] = static_cast<jshort>(std::lrintf(s * 32767.0f));
            }
            pcm_out = env->NewShortArray(static_cast<jsize>(pcm.size()));
            if (pcm_out) {
                env->SetShortArrayRegion(pcm_out, 0, static_cast<jsize>(pcm.size()), pcm.data());
            }
        }
    }

    for (auto* v : voc_out_vals) ort->ReleaseValue(v);
    return pcm_out;
}

} // extern "C"
