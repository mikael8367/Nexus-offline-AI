#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstdio>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>
#include <unistd.h>
#include <sys/stat.h>

#include "llama.h"

namespace {
std::mutex g_engine_mutex;
std::atomic<bool> g_cancel_requested{false};
bool g_backend_initialized = false;
llama_model * g_model = nullptr;
llama_context * g_context = nullptr;
const llama_vocab * g_vocab = nullptr;
int g_context_size = 0;
int g_thread_count = 0;
uint32_t g_seed = 1729;

void release_model_locked() {
    if (g_context != nullptr) {
        llama_free(g_context);
        g_context = nullptr;
    }
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_vocab = nullptr;
    g_context_size = 0;
    g_thread_count = 0;
}

void throw_state(JNIEnv * env, const std::string & message) {
    jclass exception = env->FindClass("java/lang/IllegalStateException");
    if (exception != nullptr) {
        env->ThrowNew(exception, message.c_str());
    }
}

void append_utf8(std::string & out, uint32_t cp) {
    if (cp <= 0x7F) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0x10FFFF) {
        out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
}

std::string from_java_string(JNIEnv * env, jstring value) {
    if (value == nullptr) return {};
    const jchar * chars = env->GetStringChars(value, nullptr);
    if (chars == nullptr) return {};
    const jsize length = env->GetStringLength(value);
    std::string out;
    out.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < length) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            } else {
                cp = 0xFFFD;
            }
        } else if (cp >= 0xDC00 && cp <= 0xDFFF) {
            cp = 0xFFFD;
        }
        append_utf8(out, cp);
    }
    env->ReleaseStringChars(value, chars);
    return out;
}

jstring to_java_string(JNIEnv * env, const std::string & value) {
    std::u16string out;
    out.reserve(value.size());
    const unsigned char * p = reinterpret_cast<const unsigned char *>(value.data());
    size_t i = 0;
    while (i < value.size()) {
        uint32_t cp = 0xFFFD;
        const unsigned char c = p[i++];
        if (c < 0x80) {
            cp = c;
        } else if ((c & 0xE0) == 0xC0 && i < value.size()) {
            cp = ((c & 0x1F) << 6) | (p[i++] & 0x3F);
        } else if ((c & 0xF0) == 0xE0 && i + 1 < value.size()) {
            cp = ((c & 0x0F) << 12) | ((p[i] & 0x3F) << 6) | (p[i + 1] & 0x3F);
            i += 2;
        } else if ((c & 0xF8) == 0xF0 && i + 2 < value.size()) {
            cp = ((c & 0x07) << 18) | ((p[i] & 0x3F) << 12)
                    | ((p[i + 1] & 0x3F) << 6) | (p[i + 2] & 0x3F);
            i += 3;
        }
        if (cp <= 0xFFFF) {
            out.push_back(static_cast<char16_t>(cp));
        } else if (cp <= 0x10FFFF) {
            cp -= 0x10000;
            out.push_back(static_cast<char16_t>(0xD800 + (cp >> 10)));
            out.push_back(static_cast<char16_t>(0xDC00 + (cp & 0x3FF)));
        } else {
            out.push_back(static_cast<char16_t>(0xFFFD));
        }
    }
    return env->NewString(reinterpret_cast<const jchar *>(out.data()),
                          static_cast<jsize>(out.size()));
}

std::string format_chat(
        const std::vector<llama_chat_message> & messages,
        const std::string & system_prompt) {
    const char * tmpl = llama_model_chat_template(g_model, nullptr);
    if (tmpl != nullptr && !messages.empty()) {
        size_t total = system_prompt.size() + 2048;
        for (const auto & message : messages) {
            if (message.content != nullptr) total += std::string(message.content).size() * 2;
        }
        std::vector<char> buffer(std::min<size_t>(std::max<size_t>(total, 4096), 262144));
        int32_t length = llama_chat_apply_template(
                tmpl, messages.data(), messages.size(), true,
                buffer.data(), static_cast<int32_t>(buffer.size()));
        if (length >= 0) {
            if (static_cast<size_t>(length) >= buffer.size()) {
                if (length > 262143) throw std::runtime_error("O histórico da conversa excede o limite de formatação.");
                buffer.resize(static_cast<size_t>(length) + 1);
                length = llama_chat_apply_template(
                        tmpl, messages.data(), messages.size(), true,
                        buffer.data(), static_cast<int32_t>(buffer.size()));
            }
            if (length >= 0 && static_cast<size_t>(length) <= buffer.size()) {
                return std::string(buffer.data(), static_cast<size_t>(length));
            }
        }
    }

    // Safe fallback for GGUF files without a supported embedded chat template.
    std::string fallback;
    for (const auto & message : messages) {
        if (message.role == nullptr || message.content == nullptr) continue;
        fallback += message.role;
        fallback += ": ";
        fallback += message.content;
        fallback += "\n";
    }
    fallback += "assistant: ";
    return fallback;
}

bool decode_prompt(const std::vector<llama_token> & tokens, llama_batch_ext * batch) {
    const int32_t batch_limit = static_cast<int32_t>(llama_n_batch(g_context));
    for (size_t offset = 0; offset < tokens.size(); offset += static_cast<size_t>(batch_limit)) {
        llama_batch_ext_clear(batch);
        const size_t count = std::min(static_cast<size_t>(batch_limit), tokens.size() - offset);
        for (size_t j = 0; j < count; ++j) {
            const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[offset + j]);
            const llama_pos pos = static_cast<llama_pos>(offset + j);
            if (idx < 0 || !llama_batch_ext_set_pos(batch, idx, &pos)) return false;
            if (offset + j == tokens.size() - 1) {
                if (!llama_batch_ext_set_output_logits(batch, idx, true)) return false;
            }
        }
        if (llama_process(g_context, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) return false;
    }
    return true;
}

std::string model_info_locked() {
    if (g_model == nullptr || g_context == nullptr) return "Motor inicializado; nenhum GGUF carregado.";
    char description[160] = {};
    llama_model_desc(g_model, description, sizeof(description));
    const double size_mb = static_cast<double>(llama_model_size(g_model)) / (1024.0 * 1024.0);
    char details[320] = {};
    std::snprintf(details, sizeof(details),
            "Modelo carregado: %s • %.0f MB • contexto %d • %d threads • CPU",
            description[0] ? description : "GGUF", size_mb, g_context_size, g_thread_count);
    return details;
}
} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_com_mikael_nexusofflineai_MainActivity_nativeEngineStatus(
        JNIEnv * env, jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (!g_backend_initialized) {
        llama_backend_init();
        g_backend_initialized = true;
    }
    return to_java_string(env, std::string("llama.cpp ") + llama_version()
            + " • " + model_info_locked());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_mikael_nexusofflineai_LlamaInference_nativeLoadModel(
        JNIEnv * env, jclass /* clazz */, jint file_descriptor,
        jint requested_context, jint requested_threads) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    release_model_locked();
    g_cancel_requested.store(false);

    if (file_descriptor < 0) {
        throw_state(env, "Descritor do arquivo GGUF inválido.");
        return nullptr;
    }
    if (!g_backend_initialized) {
        llama_backend_init();
        g_backend_initialized = true;
    }

    struct stat file_stat {};
    if (fstat(file_descriptor, &file_stat) != 0 || file_stat.st_size <= 0) {
        throw_state(env, "O provedor do documento não entregou um arquivo GGUF legível e pesquisável.");
        return nullptr;
    }

    char model_path[64] = {};
    std::snprintf(model_path, sizeof(model_path), "/proc/self/fd/%d", file_descriptor);

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;
    // This pinned llama.cpp revision exposes mmap through load_mode.
    model_params.load_mode = LLAMA_LOAD_MODE_MMAP;
    model_params.lazy_mode = LLAMA_LAZY_MODE_OFF;
    g_model = llama_model_load_from_file(model_path, model_params);
    if (g_model == nullptr) {
        release_model_locked();
        throw_state(env, "llama.cpp não conseguiu abrir o GGUF. Verifique se o arquivo está íntegro e se é um único arquivo GGUF.");
        return nullptr;
    }

    const int context_size = std::max(512, std::min(2048, requested_context));
    const int threads = std::max(1, std::min(4, requested_threads));
    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = static_cast<uint32_t>(context_size);
    context_params.n_batch = static_cast<uint32_t>(std::min(context_size, 128));
    context_params.n_ubatch = static_cast<uint32_t>(std::min(context_size, 128));
    context_params.n_seq_max = 1;
    context_params.n_threads = threads;
    context_params.n_threads_batch = threads;
    context_params.offload_kqv = false;
    context_params.no_perf = true;

    g_context = llama_init_from_model(g_model, context_params);
    if (g_context == nullptr) {
        release_model_locked();
        throw_state(env, "O modelo abriu, mas não foi possível reservar memória para o contexto. Tente um GGUF menor ou uma quantização mais leve.");
        return nullptr;
    }

    if (llama_model_has_encoder(g_model) || !llama_model_has_decoder(g_model)) {
        release_model_locked();
        throw_state(env, "Este modelo não usa a arquitetura causal de chat suportada pelo Nexus.");
        return nullptr;
    }

    g_vocab = llama_model_get_vocab(g_model);
    if (g_vocab == nullptr) {
        release_model_locked();
        throw_state(env, "O GGUF não contém um vocabulário compatível.");
        return nullptr;
    }

    g_context_size = static_cast<int>(llama_n_ctx(g_context));
    g_thread_count = threads;
    return to_java_string(env, model_info_locked());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_mikael_nexusofflineai_LlamaInference_nativeGenerate(
        JNIEnv * env, jclass /* clazz */, jobjectArray jroles,
        jobjectArray jcontents, jstring jsystem_prompt, jint requested_tokens) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (g_model == nullptr || g_context == nullptr || g_vocab == nullptr) {
        throw_state(env, "Nenhum modelo local está carregado.");
        return nullptr;
    }
    if (jroles == nullptr || jcontents == nullptr) {
        throw_state(env, "Histórico da conversa inválido.");
        return nullptr;
    }

    try {
        g_cancel_requested.store(false);
        const std::string system_prompt = from_java_string(env, jsystem_prompt);
        const jsize role_count = env->GetArrayLength(jroles);
        const jsize content_count = env->GetArrayLength(jcontents);
        if (role_count != content_count || role_count > 24) {
            throw std::runtime_error("O histórico possui quantidade inválida de mensagens.");
        }

        std::vector<std::string> roles;
        std::vector<std::string> contents;
        roles.reserve(static_cast<size_t>(role_count));
        contents.reserve(static_cast<size_t>(role_count));
        for (jsize i = 0; i < role_count; ++i) {
            auto role_object = static_cast<jstring>(env->GetObjectArrayElement(jroles, i));
            auto content_object = static_cast<jstring>(env->GetObjectArrayElement(jcontents, i));
            roles.push_back(from_java_string(env, role_object));
            contents.push_back(from_java_string(env, content_object));
            if (role_object != nullptr) env->DeleteLocalRef(role_object);
            if (content_object != nullptr) env->DeleteLocalRef(content_object);
            if (contents.back().size() > 12000) {
                throw std::runtime_error("Uma mensagem excede o limite de 12 KB para inferência local.");
            }
        }

        std::vector<llama_chat_message> messages;
        messages.reserve(static_cast<size_t>(role_count) + 1);
        messages.push_back({"system", system_prompt.c_str()});
        for (size_t i = 0; i < roles.size(); ++i) {
            if (roles[i] != "user" && roles[i] != "assistant") continue;
            messages.push_back({roles[i].c_str(), contents[i].c_str()});
        }

        const std::string prompt = format_chat(messages, system_prompt);
        if (prompt.empty()) throw std::runtime_error("O prompt da conversa ficou vazio.");

        int32_t token_count = -llama_tokenize(
                g_vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                nullptr, 0, true, true);
        if (token_count <= 0 || token_count > 100000) {
            throw std::runtime_error("Não foi possível tokenizar a conversa.");
        }
        std::vector<llama_token> tokens(static_cast<size_t>(token_count));
        const int32_t tokenized = llama_tokenize(
                g_vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
        if (tokenized < 0) throw std::runtime_error("O prompt GGUF não pôde ser convertido em tokens.");
        tokens.resize(static_cast<size_t>(tokenized));

        const int max_tokens = std::max(16, std::min(384, requested_tokens));
        if (tokens.empty() || tokens.size() + static_cast<size_t>(max_tokens) + 4
                > static_cast<size_t>(g_context_size)) {
            throw std::runtime_error("A conversa ultrapassa o contexto configurado. Inicie uma conversa nova ou reduza o histórico.");
        }

        llama_memory_clear(llama_get_memory(g_context), false);
        std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)> batch(
                llama_batch_ext_init(g_context), llama_batch_ext_free);
        if (!batch) throw std::runtime_error("Não foi possível alocar o lote de tokens.");
        if (!decode_prompt(tokens, batch.get())) {
            throw std::runtime_error("Falha ao processar o texto de entrada no llama.cpp.");
        }

        llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
        sampler_params.no_perf = true;
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
                llama_sampler_chain_init(sampler_params), llama_sampler_free);
        if (!sampler) {
            throw std::runtime_error("Não foi possível iniciar o sampler.");
        }
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(40));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_p(0.90f, 1));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_temp(0.70f));
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_dist(g_seed++));

        std::string output;
        output.reserve(static_cast<size_t>(max_tokens) * 8);
        llama_pos position = static_cast<llama_pos>(tokens.size());
        for (int i = 0; i < max_tokens; ++i) {
            if (g_cancel_requested.load()) break;
            const llama_token token = llama_sampler_sample(sampler.get(), g_context, -1);
            if (llama_vocab_is_eog(g_vocab, token)) break;

            char piece[256];
            int32_t piece_length = llama_token_to_piece(g_vocab, token, piece,
                    static_cast<int32_t>(sizeof(piece)), 0, true);
            if (piece_length < 0) {
                std::vector<char> large(static_cast<size_t>(-piece_length) + 1);
                piece_length = llama_token_to_piece(g_vocab, token, large.data(),
                        static_cast<int32_t>(large.size()), 0, true);
                if (piece_length < 0) throw std::runtime_error("Falha ao converter token em texto.");
                output.append(large.data(), static_cast<size_t>(piece_length));
            } else if (piece_length > 0) {
                output.append(piece, static_cast<size_t>(piece_length));
            }

            if (i + 1 < max_tokens && !g_cancel_requested.load()) {
                llama_batch_ext_clear(batch.get());
                const int32_t idx = llama_batch_ext_add_token(batch.get(), 0, token);
                if (idx < 0 || !llama_batch_ext_set_pos(batch.get(), idx, &position)
                        || !llama_batch_ext_set_output_logits(batch.get(), idx, true)
                        || llama_process(g_context, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
                    throw std::runtime_error("Falha ao decodificar o próximo token.");
                }
                ++position;
            }
        }

        if (output.empty()) {
            if (g_cancel_requested.load()) return to_java_string(env, "Geração interrompida.");
            throw std::runtime_error("O modelo terminou sem produzir texto.");
        }
        return to_java_string(env, output);
    } catch (const std::exception & error) {
        throw_state(env, error.what());
        return nullptr;
    } catch (...) {
        throw_state(env, "Erro nativo desconhecido durante a inferência.");
        return nullptr;
    }
}

extern "C"
JNIEXPORT void JNICALL
Java_com_mikael_nexusofflineai_LlamaInference_nativeUnloadModel(
        JNIEnv * /* env */, jclass /* clazz */) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    g_cancel_requested.store(true);
    release_model_locked();
}

extern "C"
JNIEXPORT void JNICALL
Java_com_mikael_nexusofflineai_LlamaInference_nativeCancel(
        JNIEnv * /* env */, jclass /* clazz */) {
    g_cancel_requested.store(true);
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_mikael_nexusofflineai_LlamaInference_nativeIsLoaded(
        JNIEnv * /* env */, jclass /* clazz */) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    return (g_model != nullptr && g_context != nullptr) ? JNI_TRUE : JNI_FALSE;
}
