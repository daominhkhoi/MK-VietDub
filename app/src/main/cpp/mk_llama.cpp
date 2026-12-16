// MK-VietDub: cầu nối JNI tối giản tới llama.cpp để chạy model dịch HY-MT trên máy.
// Chỉ dùng API C trong llama.h để ít phụ thuộc vào các phần hay thay đổi của llama.cpp.

#include <jni.h>

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

#if defined(__ANDROID__)
#include <android/log.h>
#define MK_LOG(prio, ...) __android_log_print(prio, "MkLlama", __VA_ARGS__)
#define MK_INFO ANDROID_LOG_INFO
#define MK_WARN ANDROID_LOG_WARN
#define MK_ERR ANDROID_LOG_ERROR
#else
#include <cstdio>
#define MK_LOG(prio, ...) (fprintf(stderr, __VA_ARGS__), fputc('\n', stderr))
#define MK_INFO 0
#define MK_WARN 1
#define MK_ERR 2
#endif

namespace {

struct MkLlama {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    std::string chat_template;
    int n_batch = 512;
    std::mutex mu;
};

void log_callback(ggml_log_level level, const char *text, void * /*user*/) {
    if (level >= GGML_LOG_LEVEL_WARN) {
        MK_LOG(MK_WARN, "%s", text);
    }
}

std::string bytes_to_string(JNIEnv *env, jbyteArray arr) {
    if (arr == nullptr) return {};
    const jsize n = env->GetArrayLength(arr);
    std::string out(static_cast<size_t>(n), '\0');
    if (n > 0) {
        env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte *>(&out[0]));
    }
    return out;
}

jbyteArray string_to_bytes(JNIEnv *env, const std::string &s) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(s.size()));
    if (arr != nullptr && !s.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(s.size()),
                                reinterpret_cast<const jbyte *>(s.data()));
    }
    return arr;
}

// Áp dụng chat template của model cho đúng 1 tin nhắn người dùng.
std::string format_prompt(const MkLlama &h, const std::string &user_text) {
    llama_chat_message msg{"user", user_text.c_str()};
    if (!h.chat_template.empty()) {
        std::vector<char> buf(user_text.size() * 2 + 512);
        int32_t n = llama_chat_apply_template(h.chat_template.c_str(), &msg, 1, true,
                                              buf.data(), static_cast<int32_t>(buf.size()));
        if (n > static_cast<int32_t>(buf.size())) {
            buf.resize(static_cast<size_t>(n) + 1);
            n = llama_chat_apply_template(h.chat_template.c_str(), &msg, 1, true, buf.data(),
                                          static_cast<int32_t>(buf.size()));
        }
        if (n > 0) {
            return std::string(buf.data(), static_cast<size_t>(n));
        }
        MK_LOG(MK_WARN, "chat template không áp dụng được (%d), dùng định dạng dự phòng", n);
    }
    // Định dạng dự phòng của dòng Hunyuan dense.
    return std::string("<\xEF\xBD\x9Chy_begin\xE2\x96\x81of\xE2\x96\x81sentence\xEF\xBD\x9C>") +
           "<\xEF\xBD\x9Chy_User\xEF\xBD\x9C>" + user_text + "<\xEF\xBD\x9Chy_Assistant\xEF\xBD\x9C>";
}

std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text) {
    int32_t n = -llama_tokenize(vocab, text.data(), static_cast<int32_t>(text.size()), nullptr, 0,
                                true, true);
    if (n <= 0) return {};
    std::vector<llama_token> toks(static_cast<size_t>(n));
    int32_t got = llama_tokenize(vocab, text.data(), static_cast<int32_t>(text.size()), toks.data(),
                                 n, true, true);
    if (got < 0) return {};
    toks.resize(static_cast<size_t>(got));
    // Nếu template đã có sẵn BOS dạng chữ, tránh BOS bị lặp 2 lần.
    const llama_token bos = llama_vocab_bos(vocab);
    if (toks.size() >= 2 && toks[0] == bos && toks[1] == bos) {
        toks.erase(toks.begin());
    }
    return toks;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_mk_vietdub_engine_LlamaBridge_nativeLoad(JNIEnv *env, jobject /*thiz*/, jstring jpath,
                                                  jint n_threads, jint n_ctx) {
    static std::once_flag once;
    std::call_once(once, [] {
        llama_log_set(log_callback, nullptr);
        llama_backend_init();
    });

    const char *cpath = env->GetStringUTFChars(jpath, nullptr);
    std::string path(cpath ? cpath : "");
    env->ReleaseStringUTFChars(jpath, cpath);

    llama_model_params mp = llama_model_default_params();
    llama_model *model = llama_model_load_from_file(path.c_str(), mp);
    if (model == nullptr) {
        MK_LOG(MK_ERR, "Không nạp được model: %s", path.c_str());
        return 0;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(n_ctx);
    cp.n_batch = 512;
    cp.n_ubatch = 512;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads;
    cp.no_perf = true;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (ctx == nullptr) {
        MK_LOG(MK_ERR, "Không tạo được context");
        llama_model_free(model);
        return 0;
    }

    auto *h = new MkLlama();
    h->model = model;
    h->ctx = ctx;
    h->vocab = llama_model_get_vocab(model);
    h->n_batch = static_cast<int>(cp.n_batch);
    const char *tmpl = llama_model_chat_template(model, nullptr);
    if (tmpl != nullptr) h->chat_template = tmpl;
    MK_LOG(MK_INFO, "Đã nạp model, template dài %zu ký tự", h->chat_template.size());
    return reinterpret_cast<jlong>(h);
}

// Trả về chuỗi prompt sau khi áp chat template (để ghi log/kiểm tra).
JNIEXPORT jbyteArray JNICALL
Java_com_mk_vietdub_engine_LlamaBridge_nativeFormat(JNIEnv *env, jobject /*thiz*/, jlong handle,
                                                    jbyteArray jprompt) {
    auto *h = reinterpret_cast<MkLlama *>(handle);
    if (h == nullptr) return string_to_bytes(env, "");
    return string_to_bytes(env, format_prompt(*h, bytes_to_string(env, jprompt)));
}

// Sinh bản dịch cho 1 prompt. Mỗi lần gọi là độc lập: xóa KV cache trước khi chạy.
JNIEXPORT jbyteArray JNICALL
Java_com_mk_vietdub_engine_LlamaBridge_nativeGenerate(JNIEnv *env, jobject /*thiz*/, jlong handle,
                                                      jbyteArray jprompt, jint max_tokens,
                                                      jfloat temp, jint top_k, jfloat top_p,
                                                      jfloat repeat_penalty, jint seed) {
    auto *h = reinterpret_cast<MkLlama *>(handle);
    if (h == nullptr) return nullptr;
    std::lock_guard<std::mutex> lock(h->mu);

    const std::string prompt = format_prompt(*h, bytes_to_string(env, jprompt));
    std::vector<llama_token> toks = tokenize(h->vocab, prompt);
    if (toks.empty()) return string_to_bytes(env, "");

    const int n_ctx = static_cast<int>(llama_n_ctx(h->ctx));
    if (static_cast<int>(toks.size()) >= n_ctx - 8) {
        // Prompt quá dài: giữ phần cuối (câu cần dịch luôn nằm ở cuối).
        toks.erase(toks.begin(), toks.end() - (n_ctx - 64));
    }
    int budget = std::min<int>(max_tokens, n_ctx - static_cast<int>(toks.size()) - 4);
    if (budget <= 0) budget = 1;

    llama_memory_clear(llama_get_memory(h->ctx), true);

    // Nạp prompt theo từng khối n_batch.
    for (size_t i = 0; i < toks.size(); i += static_cast<size_t>(h->n_batch)) {
        const int32_t n = static_cast<int32_t>(
            std::min<size_t>(static_cast<size_t>(h->n_batch), toks.size() - i));
        if (llama_decode(h->ctx, llama_batch_get_one(toks.data() + i, n)) != 0) {
            MK_LOG(MK_ERR, "llama_decode lỗi khi nạp prompt");
            return string_to_bytes(env, "");
        }
    }

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(
                                      llama_vocab_n_tokens(h->vocab), 64, repeat_penalty, 0.0f, 0.0f));
    if (temp <= 0.0f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(top_k));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(top_p, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(static_cast<uint32_t>(seed)));
    }

    std::string out;
    char piece[256];
    for (int i = 0; i < budget; ++i) {
        llama_token tok = llama_sampler_sample(smpl, h->ctx, -1);
        if (llama_vocab_is_eog(h->vocab, tok)) break;
        const int32_t n = llama_token_to_piece(h->vocab, tok, piece, sizeof(piece), 0, false);
        if (n > 0) out.append(piece, static_cast<size_t>(n));
        if (llama_decode(h->ctx, llama_batch_get_one(&tok, 1)) != 0) {
            MK_LOG(MK_ERR, "llama_decode lỗi khi sinh token");
            break;
        }
    }
    llama_sampler_free(smpl);
    return string_to_bytes(env, out);
}

JNIEXPORT jstring JNICALL
Java_com_mk_vietdub_engine_LlamaBridge_nativeSystemInfo(JNIEnv *env, jobject /*thiz*/) {
    return env->NewStringUTF(llama_print_system_info());
}

JNIEXPORT void JNICALL
Java_com_mk_vietdub_engine_LlamaBridge_nativeFree(JNIEnv * /*env*/, jobject /*thiz*/,
                                                  jlong handle) {
    auto *h = reinterpret_cast<MkLlama *>(handle);
    if (h == nullptr) return;
    {
        std::lock_guard<std::mutex> lock(h->mu);
        if (h->ctx) llama_free(h->ctx);
        if (h->model) llama_model_free(h->model);
    }
    delete h;
}

}  // extern "C"
