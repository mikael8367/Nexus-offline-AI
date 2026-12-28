#include <jni.h>
#include <string>
#include <mutex>

#include "llama.h"

namespace {
std::mutex g_engine_mutex;
bool g_backend_initialized = false;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_mikael_nexusofflineai_MainActivity_nativeEngineStatus(
        JNIEnv* env,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);

    if (!g_backend_initialized) {
        llama_backend_init();
        g_backend_initialized = true;
    }

    const std::string status =
        "llama.cpp integrado; backend inicializado. Nenhum modelo GGUF carregado.";

    return env->NewStringUTF(status.c_str());
}
