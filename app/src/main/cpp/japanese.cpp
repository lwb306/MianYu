// Single-sentence Marian inference for the bundled, versioned Japanese -> Chinese model.
// All parameter views point into a read-only mapped asset. No strings, paths or network I/O here.
#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <limits>
#include <stdexcept>
#include <vector>
#if defined(__ANDROID__)
#include <jni.h>
#endif
#if defined(__ARM_NEON)
#include <arm_neon.h>
#elif defined(__SSE2__)
#include <emmintrin.h>
#endif

namespace miyu {
constexpr int Width = 512, Head = 64, FF = 2048, Layers = 6, Vocabulary = 65001;
constexpr int End = 0, Start = Vocabulary - 1, MaxTokens = 128;
using Row = std::array<float, Width>;
using Rows = std::vector<Row>;

// Both inputs are symmetric int8 in [-127,127]. Two products fit in int16,
// and even the largest reduction (2048 elements) fits in int32.
inline int dot(const int8_t* a, const int8_t* b, int size) {
#if defined(__ARM_NEON)
    int32x4_t accum = vdupq_n_s32(0);
    for (int i = 0; i < size; i += 16) {
        const int8x16_t u = vld1q_s8(a + i), v = vld1q_s8(b + i);
        int16x8_t pair = vmull_s8(vget_low_s8(u), vget_low_s8(v));
        pair = vmlal_s8(pair, vget_high_s8(u), vget_high_s8(v));
        accum = vpadalq_s16(accum, pair);
    }
    const int32x2_t half = vadd_s32(vget_low_s32(accum), vget_high_s32(accum));
    return vget_lane_s32(half, 0) + vget_lane_s32(half, 1);
#elif defined(__SSE2__)
    const __m128i zero = _mm_setzero_si128();
    __m128i accum = zero;
    for (int i = 0; i < size; i += 16) {
        const __m128i x = _mm_loadu_si128(reinterpret_cast<const __m128i*>(a + i));
        const __m128i y = _mm_loadu_si128(reinterpret_cast<const __m128i*>(b + i));
        const __m128i sx = _mm_cmpgt_epi8(zero, x), sy = _mm_cmpgt_epi8(zero, y);
        const __m128i lo = _mm_madd_epi16(_mm_unpacklo_epi8(x, sx), _mm_unpacklo_epi8(y, sy));
        const __m128i hi = _mm_madd_epi16(_mm_unpackhi_epi8(x, sx), _mm_unpackhi_epi8(y, sy));
        accum = _mm_add_epi32(accum, _mm_add_epi32(lo, hi));
    }
    accum = _mm_add_epi32(accum, _mm_srli_si128(accum, 8));
    return _mm_cvtsi128_si32(_mm_add_epi32(accum, _mm_srli_si128(accum, 4)));
#else
    int sum = 0;
    for (int i = 0; i < size; ++i) sum += a[i] * b[i];
    return sum;
#endif
}

struct Reader {
    const uint8_t* next;
    size_t left;
    template<class T> const T* take(size_t n) {
        if (n > left / sizeof(T) || reinterpret_cast<uintptr_t>(next) % alignof(T))
            throw std::invalid_argument("Truncated or misaligned model");
        const auto* p = reinterpret_cast<const T*>(next);
        next += n * sizeof(T);
        left -= n * sizeof(T);
        return p;
    }
};

template<size_t N> struct Quantized {
    std::array<int8_t, N> data;
    float scale;
    explicit Quantized(const std::array<float, N>& x) {
        static_assert(N == Width || N == FF);
        float peak = 1e-10f;
        for (float v : x) peak = std::max(peak, std::abs(v));
        scale = peak / 127.f;
        const float inv = 1.f / scale;
        for (size_t i = 0; i < N; ++i) data[i] = static_cast<int8_t>(std::nearbyint(x[i] * inv));
    }
};

struct Matrix {
    const float* scales;
    const int8_t* weights;
    const float* bias;
    void read(Reader& r, int rows = Width, int cols = Width) {
        scales = r.take<float>(rows);
        weights = r.take<int8_t>(static_cast<size_t>(rows) * cols);
        bias = r.take<float>(rows);
    }
    template<size_t N> float value(int row, const Quantized<N>& v) const {
        return bias[row] + (v.scale * scales[row]) * dot(weights + row * N, v.data.data(), N);
    }
    template<size_t N, size_t M>
    void apply(const Quantized<N>& v, std::array<float, M>& output) const {
        for (size_t i = 0; i < M; ++i) output[i] = value(static_cast<int>(i), v);
    }
};

struct Residual {
    const float* gain;
    const float* bias;
    void read(Reader& r) {
        gain = r.take<float>(Width);
        bias = r.take<float>(Width);
    }
    void add(Row& x, const Row& y) const {
        float mean = 0.f;
        for (int j = 0; j < Width; ++j) { x[j] += y[j]; mean += x[j]; }
        mean /= Width;
        float variance = 0.f;
        for (float v : x) variance += (v - mean) * (v - mean);
        const float inv = 1.f / std::sqrt(variance / Width + 1e-5f);
        for (int j = 0; j < Width; ++j) x[j] = (x[j] - mean) * inv * gain[j] + bias[j];
    }
};

struct History {
    Rows keys, values;
    void reserve(size_t n) { keys.reserve(n); values.reserve(n); }
};

struct Attention {
    Matrix query, key, value, out;
    Residual residual;
    void read(Reader& data) {
        query.read(data); key.read(data); value.read(data); out.read(data); residual.read(data);
    }
    void remember(const Row& x, History& state) const {
        const Quantized<Width> q(x);
        key.apply(q, state.keys.emplace_back());
        value.apply(q, state.values.emplace_back());
    }
    void prepare(const Rows& source, History& state) const {
        state.reserve(source.size());
        for (const Row& x : source) remember(x, state);
    }
    void apply(Row& x, const History& state) const {
        Row q, output, merged{};
        query.apply(Quantized<Width>(x), q);
        const size_t count = state.keys.size();
        std::array<float, MaxTokens> scores;
        for (int start = 0; start < Width; start += Head) {
            float best = -std::numeric_limits<float>::infinity();
            for (size_t i = 0; i < count; ++i) {
                float score = 0.f;
                for (int j = start; j < start + Head; ++j) score += q[j] * state.keys[i][j];
                scores[i] = score * 0.125f;
                best = std::max(best, scores[i]);
            }
            float total = 0.f;
            for (size_t i = 0; i < count; ++i) {
                scores[i] = std::exp(scores[i] - best);
                total += scores[i];
            }
            for (size_t i = 0; i < count; ++i) {
                const float scale = scores[i] / total;
                for (int j = start; j < start + Head; ++j) merged[j] += scale * state.values[i][j];
            }
        }
        out.apply(Quantized<Width>(merged), output);
        residual.add(x, output);
    }
};

struct Block {
    Attention self, cross;
    Matrix up, down;
    Residual final;
    void read(Reader& r, bool decoder) {
        self.read(r);
        if (decoder) cross.read(r);
        up.read(r, FF, Width);
        down.read(r, Width, FF);
        final.read(r);
    }
    void finish(Row& x) const {
        std::array<float, FF> y;
        Row z;
        up.apply(Quantized<Width>(x), y);
        for (float& v : y) v /= 1.f + std::exp(-v);
        down.apply(Quantized<FF>(y), z);
        final.add(x, z);
    }
};

struct Model {
    Matrix words;
    std::array<Block, Layers> encoder, decoder;
    explicit Model(const void* data, size_t size) {
        Reader r{static_cast<const uint8_t*>(data), size};
        if (!data || std::memcmp(r.take<uint8_t>(8), "MYJAZH01", 8))
            throw std::invalid_argument("Unknown model");
        const uint32_t* dims = r.take<uint32_t>(4);
        if (dims[0] != Vocabulary || dims[1] != Width || dims[2] != FF || dims[3] != Layers)
            throw std::invalid_argument("Unknown architecture");
        words.read(r, Vocabulary);
        for (auto& block : encoder) block.read(r, false);
        for (auto& block : decoder) block.read(r, true);
        if (r.left) throw std::invalid_argument("Unexpected trailing data");
    }

    Row embed(int token, int position) const {
        Row x;
        const float scale = words.scales[token] * std::sqrt(static_cast<float>(Width));
        const int8_t* row = words.weights + token * Width;
        static const std::array<double, Width/2> rates = [] {
            std::array<double, Width/2> r{};
            for (int j = 0; j < Width/2; ++j) r[j] = std::pow(10000., -2. * j / Width);
            return r;
        }();
        for (int i = 0; i < Width/2; ++i) {
            const double a = position * rates[i];
            x[i] = row[i] * scale + static_cast<float>(std::sin(a));
            x[i+Width/2] = row[i+Width/2] * scale + static_cast<float>(std::cos(a));
        }
        return x;
    }

    int bestWord(const Row& x) const {
        Quantized<Width> input(x);
        int winner = End;
        float best = words.value(End, input);
        // Token 1 is <unk> and the last token is the decoder start/padding token.
        for (int i = 2; i < Start; ++i) {
            const float score = words.value(i, input);
            if (score > best) { best = score; winner = i; }
        }
        return winner;
    }

    template<class Cancel>
    std::vector<int> translate(const std::vector<int>& input, Cancel cancelled) const {
        if (input.size() < 2 || input.size() > MaxTokens || input.back() != End) return {};
        Rows hidden;
        hidden.reserve(input.size());
        for (int id : input) {
            if (id < 0 || id >= Start) return {};
            hidden.push_back(embed(id, static_cast<int>(hidden.size())));
        }
        for (const auto& block : encoder) {
            if (cancelled()) return {};
            History state;
            block.self.prepare(hidden, state);
            for (auto& x : hidden) {
                block.self.apply(x, state);
                block.finish(x);
            }
        }

        const int limit = std::min(MaxTokens, static_cast<int>(input.size()) * 2 + 9);
        std::array<History, Layers> memory, past;
        for (int layer = 0; layer < Layers; ++layer) {
            if (cancelled()) return {};
            decoder[layer].cross.prepare(hidden, memory[layer]);
            past[layer].reserve(limit);
        }
        int token = Start;
        std::vector<int> result;
        for (int step = 0; step < limit; ++step) {
            if (cancelled()) return {};
            Row x = embed(token, step);
            for (int i = 0; i < Layers; ++i) {
                const auto& block = decoder[i];
                block.self.remember(x, past[i]);
                block.self.apply(x, past[i]);
                block.cross.apply(x, memory[i]);
                block.finish(x);
            }
            token = bestWord(x);
            if (token == End) return result;
            result.push_back(token);
            // Do not spend the generation budget on a repeating suffix.
            for (int period = 1; period <= 8 && period * 4 <= step+1; ++period) {
                auto end = result.end();
                if (std::equal(end - 4*period, end - period, end - 3*period)) return {};
            }
        }
        return {}; // Unfinished generation. The UI retains the original text.
    }
};
} // namespace miyu

#if defined(__ANDROID__)
extern "C" JNIEXPORT jintArray JNICALL
Java_cn_mianyu_asmr_translation_NativeJapanese_decode(
    JNIEnv* env, jobject, jobject buffer, jintArray ids, jobject guard) {
    if (!buffer || !ids || !guard) return nullptr;
    const jsize n = env->GetArrayLength(ids);
    if (n < 2 || n > miyu::MaxTokens) return nullptr;
    auto* raw = env->GetDirectBufferAddress(buffer);
    const jlong size = env->GetDirectBufferCapacity(buffer);
    if (!raw || size < 24 || size > 100000000) return nullptr;
    const jclass klass = env->GetObjectClass(guard);
    if (!klass) return nullptr;
    const jmethodID check = env->GetMethodID(klass, "cancelled", "()Z");
    if (!check) return nullptr;
    try {
        std::vector<int> source(n);
        env->GetIntArrayRegion(ids, 0, n, source.data());
        if (env->ExceptionCheck()) return nullptr;
        const miyu::Model model(raw, static_cast<size_t>(size));
        auto out = model.translate(source, [&] {
            const bool stop = env->CallBooleanMethod(guard, check);
            return env->ExceptionCheck() || stop;
        });
        if (env->ExceptionCheck() || out.empty()) return nullptr;
        auto* target = env->NewIntArray(static_cast<jsize>(out.size()));
        if (target) env->SetIntArrayRegion(target, 0, static_cast<jsize>(out.size()), out.data());
        return target;
    } catch (const std::exception&) {
        return nullptr;
    }
}
#endif
