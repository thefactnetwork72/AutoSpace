#include <jni.h>
#include <string>
#include <mutex>
#include <espeak-ng/speak_lib.h>

namespace {
std::mutex g_mutex;
bool g_initialized = false;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_myspace_app_media_EspeakHindiBridge_nativeInitialize(
        JNIEnv* env, jobject, jstring dataParent, jstring voiceName) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_initialized) return JNI_TRUE;
    const char* path = env->GetStringUTFChars(dataParent, nullptr);
    const char* voice = env->GetStringUTFChars(voiceName, nullptr);
    if (path == nullptr || voice == nullptr) {
        if (path) env->ReleaseStringUTFChars(dataParent, path);
        if (voice) env->ReleaseStringUTFChars(voiceName, voice);
        return JNI_FALSE;
    }
    const int rate = espeak_Initialize(AUDIO_OUTPUT_RETRIEVAL, 0, path, 0);
    env->ReleaseStringUTFChars(dataParent, path);
    const espeak_ERROR voiceResult = rate > 0 ? espeak_SetVoiceByName(voice) : EE_INTERNAL_ERROR;
    env->ReleaseStringUTFChars(voiceName, voice);
    g_initialized = rate > 0 && voiceResult == EE_OK;
    if (!g_initialized && rate > 0) espeak_Terminate();
    return g_initialized ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_myspace_app_media_EspeakHindiBridge_nativePhonemize(
        JNIEnv* env, jobject, jstring source) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_initialized || source == nullptr) return nullptr;
    const char* input = env->GetStringUTFChars(source, nullptr);
    if (input == nullptr) return nullptr;
    const void* cursor = input;
    std::string output;
    int guard = 0;
    while (cursor != nullptr && *static_cast<const char*>(cursor) != '\0' && guard++ < 4096) {
        const char* part = espeak_TextToPhonemes(&cursor, espeakCHARS_UTF8, espeakPHONEMES_IPA);
        if (part != nullptr && part[0] != '\0') {
            if (!output.empty()) output.push_back(' ');
            output.append(part);
        }
    }
    env->ReleaseStringUTFChars(source, input);
    if (guard >= 4096) return nullptr;
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_myspace_app_media_EspeakHindiBridge_nativeShutdown(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_initialized) {
        espeak_Terminate();
        g_initialized = false;
    }
}
