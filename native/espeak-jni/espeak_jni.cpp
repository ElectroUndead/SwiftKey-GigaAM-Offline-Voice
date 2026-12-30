#include <android/log.h>
#include <jni.h>

#include <mutex>
#include <string>
#include <vector>

#include <espeak-ng/speak_lib.h>

#define LOG_TAG "SwiftKeyEspeakJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kClauseIntonationFullStop = 0x00000000;
constexpr int kClauseIntonationComma = 0x00001000;
constexpr int kClauseIntonationQuestion = 0x00002000;
constexpr int kClauseIntonationExclamation = 0x00003000;
constexpr int kClauseTypeClause = 0x00040000;
constexpr int kClauseTypeSentence = 0x00080000;

constexpr int kClausePeriod = 40 | kClauseIntonationFullStop | kClauseTypeSentence;
constexpr int kClauseComma = 20 | kClauseIntonationComma | kClauseTypeClause;
constexpr int kClauseQuestion = 40 | kClauseIntonationQuestion | kClauseTypeSentence;
constexpr int kClauseExclamation = 45 | kClauseIntonationExclamation | kClauseTypeSentence;
constexpr int kClauseColon = 30 | kClauseIntonationFullStop | kClauseTypeClause;
constexpr int kClauseSemicolon = 30 | kClauseIntonationComma | kClauseTypeClause;

std::mutex g_mutex;
std::string g_data_dir;
std::string g_current_voice;
bool g_initialized = false;

std::string jstring_to_utf8(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* chars = env->GetStringUTFChars(s, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

bool ensure_initialized_locked(const std::string& data_dir) {
    if (data_dir.empty()) return false;
    if (g_initialized && g_data_dir == data_dir) {
        return true;
    }
    if (g_initialized) {
        espeak_Terminate();
        g_initialized = false;
        g_current_voice.clear();
    }
    int sr = espeak_Initialize(
            AUDIO_OUTPUT_SYNCHRONOUS, 0, data_dir.c_str(), espeakINITIALIZE_DONT_EXIT);
    if (sr < 0) {
        LOGE("espeak_Initialize failed for %s (rc=%d)", data_dir.c_str(), sr);
        return false;
    }
    g_data_dir = data_dir;
    g_initialized = true;
    LOGI("espeak-ng initialized (sr=%d, data=%s)", sr, data_dir.c_str());
    return true;
}

} // namespace

extern "C" {

JNIEXPORT jobjectArray JNICALL
Java_app_morphe_extension_swiftkey_mods_tts_EspeakPhonemizer_nativePhonemize(
        JNIEnv* env, jclass /*clazz*/,
        jstring jDataDir, jstring jVoice, jstring jText) {
    std::string data_dir = jstring_to_utf8(env, jDataDir);
    std::string voice = jstring_to_utf8(env, jVoice);
    std::string text = jstring_to_utf8(env, jText);
    if (data_dir.empty() || text.empty()) return nullptr;
    if (voice.empty()) voice = "en-us";

    std::vector<std::string> sentences;
    {
        std::lock_guard<std::mutex> lock(g_mutex);
        if (!ensure_initialized_locked(data_dir)) {
            return nullptr;
        }
        if (g_current_voice != voice) {
            int rc = espeak_SetVoiceByName(voice.c_str());
            if (rc != EE_OK) {
                LOGE("espeak_SetVoiceByName(%s) failed: %d", voice.c_str(), rc);
                return nullptr;
            }
            g_current_voice = voice;
        }

        const char* input_ptr = text.c_str();
        int terminator = 0;
        std::string* cur_sentence = nullptr;

        while (input_ptr != nullptr && *input_ptr != '\0') {
            const char* raw_clause = espeak_TextToPhonemesWithTerminator(
                    reinterpret_cast<const void**>(&input_ptr),
                    espeakCHARS_UTF8,
                    /*phonememode = IPA*/ 0x02,
                    &terminator);

            if (!cur_sentence) {
                sentences.emplace_back();
                cur_sentence = &sentences.back();
            }

            if (raw_clause != nullptr) {
                // Filter out (lang) switch tags emitted by espeak-ng for foreign tokens
                bool in_lang_flag = false;
                for (const char* p = raw_clause; *p != '\0'; ++p) {
                    char ch = *p;
                    if (in_lang_flag) {
                        if (ch == ')') in_lang_flag = false;
                    } else if (ch == '(') {
                        in_lang_flag = true;
                    } else {
                        cur_sentence->push_back(ch);
                    }
                }
            }

            int punct = terminator & 0x000FFFFF;
            if (punct == kClausePeriod) {
                cur_sentence->push_back('.');
            } else if (punct == kClauseQuestion) {
                cur_sentence->push_back('?');
            } else if (punct == kClauseExclamation) {
                cur_sentence->push_back('!');
            } else if (punct == kClauseComma) {
                cur_sentence->append(", ");
            } else if (punct == kClauseColon) {
                cur_sentence->append(": ");
            } else if (punct == kClauseSemicolon) {
                cur_sentence->append("; ");
            }

            if ((terminator & kClauseTypeSentence) == kClauseTypeSentence) {
                cur_sentence = nullptr;
            }
        }
    }

    // Drop any trailing empty sentence
    while (!sentences.empty() && sentences.back().empty()) {
        sentences.pop_back();
    }
    if (sentences.empty()) return nullptr;

    jclass str_cls = env->FindClass("java/lang/String");
    if (!str_cls) return nullptr;
    jobjectArray result = env->NewObjectArray(static_cast<jsize>(sentences.size()), str_cls, nullptr);
    if (!result) return nullptr;

    for (size_t i = 0; i < sentences.size(); ++i) {
        jstring js = env->NewStringUTF(sentences[i].c_str());
        if (js) {
            env->SetObjectArrayElement(result, static_cast<jsize>(i), js);
            env->DeleteLocalRef(js);
        }
    }
    return result;
}

} // extern "C"
