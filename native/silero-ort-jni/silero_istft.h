#ifndef SILERO_ISTFT_H
#define SILERO_ISTFT_H

#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

// Exact double-precision 48 kHz RealISTFT matching Silero v5 (n_fft=2400, hop=600, win=2400).
// Replaces the 87.9 MB istft_48k.onnx matrix-multiply graph with an O(N log N) Stockham
// mixed-radix (2^5 * 3 * 5^2 = 2400) inverse FFT and Hann overlap-add.
namespace silero_istft {

static constexpr int N_FFT = 2400;
static constexpr int N_BINS = N_FFT / 2 + 1; // 1201
static constexpr int HOP_LEN = 600;
static constexpr int WIN_LEN = 2400;
static constexpr int PAD = (WIN_LEN - HOP_LEN) / 2; // 900
static constexpr double TWO_PI = 6.283185307179586476925286766559;

// Stockham auto-sort inverse DFT for arbitrary factorization of N = 2400 (radices 2, 3, 5).
// Computes unnormalized inverse DFT: out[n] = sum_{k=0}^{N-1} in[k] * exp(+i * 2*pi*k*n / N).
inline void idft_2400(const double* in_r, const double* in_i,
                      double* out_r, double* out_i) {
    static constexpr int FACTORS[] = {5, 5, 3, 2, 2, 2, 2, 2};
    static constexpr int NUM_FACTORS = 8;
    // Constants for radix-3 and radix-5 (positive sign for IDFT: exp(+i*2*pi/r))
    static constexpr double C3_1 = -0.5;
    static constexpr double S3_1 = 0.86602540378443864676372317075294; // sin(2pi/3)
    static constexpr double C5_1 = 0.30901699437494742410229341718282;  // cos(2pi/5)
    static constexpr double S5_1 = 0.95105651629515357211643933337938;  // sin(2pi/5)
    static constexpr double C5_2 = -0.80901699437494742410229341718282; // cos(4pi/5)
    static constexpr double S5_2 = 0.58778525229247312916870595463907;  // sin(4pi/5)

    double buf_r[N_FFT];
    double buf_i[N_FFT];
    std::memcpy(buf_r, in_r, N_FFT * sizeof(double));
    std::memcpy(buf_i, in_i, N_FFT * sizeof(double));

    double* src_r = buf_r;
    double* src_i = buf_i;
    double* dst_r = out_r;
    double* dst_i = out_i;

    int stride = 1;
    int m = N_FFT;
    for (int f = 0; f < NUM_FACTORS; ++f) {
        const int r = FACTORS[f];
        m /= r;
        const double base_angle = TWO_PI / static_cast<double>(r * stride);

        for (int j = 0; j < stride; ++j) {
            const double ang = base_angle * j;
            const double w1_r = std::cos(ang);
            const double w1_i = std::sin(ang);

            if (r == 2) {
                for (int k = 0; k < m; ++k) {
                    const int i0 = k * stride + j;
                    const int i1 = (k + m) * stride + j;
                    const double a_r = src_r[i0], a_i = src_i[i0];
                    const double b0_r = src_r[i1], b0_i = src_i[i1];
                    const double b_r = b0_r * w1_r - b0_i * w1_i;
                    const double b_i = b0_r * w1_i + b0_i * w1_r;

                    const int o0 = (k * 2) * stride + j;
                    const int o1 = (k * 2 + 1) * stride + j;
                    dst_r[o0] = a_r + b_r;
                    dst_i[o0] = a_i + b_i;
                    dst_r[o1] = a_r - b_r;
                    dst_i[o1] = a_i - b_i;
                }
            } else if (r == 3) {
                const double w2_r = w1_r * w1_r - w1_i * w1_i;
                const double w2_i = 2.0 * w1_r * w1_i;
                for (int k = 0; k < m; ++k) {
                    const int i0 = k * stride + j;
                    const int i1 = (k + m) * stride + j;
                    const int i2 = (k + 2 * m) * stride + j;
                    const double x0_r = src_r[i0], x0_i = src_i[i0];
                    const double t1_r = src_r[i1], t1_i = src_i[i1];
                    const double t2_r = src_r[i2], t2_i = src_i[i2];
                    const double x1_r = t1_r * w1_r - t1_i * w1_i;
                    const double x1_i = t1_r * w1_i + t1_i * w1_r;
                    const double x2_r = t2_r * w2_r - t2_i * w2_i;
                    const double x2_i = t2_r * w2_i + t2_i * w2_r;

                    const double s_r = x1_r + x2_r;
                    const double s_i = x1_i + x2_i;
                    const double d_r = x1_r - x2_r;
                    const double d_i = x1_i - x2_i;
                    const double m1_r = x0_r + C3_1 * s_r;
                    const double m1_i = x0_i + C3_1 * s_i;
                    const double m2_r = -S3_1 * d_i;
                    const double m2_i = S3_1 * d_r;

                    const int o0 = (k * 3) * stride + j;
                    const int o1 = (k * 3 + 1) * stride + j;
                    const int o2 = (k * 3 + 2) * stride + j;
                    dst_r[o0] = x0_r + s_r;
                    dst_i[o0] = x0_i + s_i;
                    dst_r[o1] = m1_r + m2_r;
                    dst_i[o1] = m1_i + m2_i;
                    dst_r[o2] = m1_r - m2_r;
                    dst_i[o2] = m1_i - m2_i;
                }
            } else { // r == 5
                const double w2_r = w1_r * w1_r - w1_i * w1_i;
                const double w2_i = 2.0 * w1_r * w1_i;
                const double w3_r = w2_r * w1_r - w2_i * w1_i;
                const double w3_i = w2_r * w1_i + w2_i * w1_r;
                const double w4_r = w2_r * w2_r - w2_i * w2_i;
                const double w4_i = 2.0 * w2_r * w2_i;
                for (int k = 0; k < m; ++k) {
                    const int i0 = k * stride + j;
                    const int i1 = (k + m) * stride + j;
                    const int i2 = (k + 2 * m) * stride + j;
                    const int i3 = (k + 3 * m) * stride + j;
                    const int i4 = (k + 4 * m) * stride + j;
                    const double x0_r = src_r[i0], x0_i = src_i[i0];
                    const double x1_r = src_r[i1] * w1_r - src_i[i1] * w1_i;
                    const double x1_i = src_r[i1] * w1_i + src_i[i1] * w1_r;
                    const double x2_r = src_r[i2] * w2_r - src_i[i2] * w2_i;
                    const double x2_i = src_r[i2] * w2_i + src_i[i2] * w2_r;
                    const double x3_r = src_r[i3] * w3_r - src_i[i3] * w3_i;
                    const double x3_i = src_r[i3] * w3_i + src_i[i3] * w3_r;
                    const double x4_r = src_r[i4] * w4_r - src_i[i4] * w4_i;
                    const double x4_i = src_r[i4] * w4_i + src_i[i4] * w4_r;

                    const double t1_r = x1_r + x4_r, t1_i = x1_i + x4_i;
                    const double t2_r = x2_r + x3_r, t2_i = x2_i + x3_i;
                    const double t3_r = x1_r - x4_r, t3_i = x1_i - x4_i;
                    const double t4_r = x2_r - x3_r, t4_i = x2_i - x3_i;

                    const int o0 = (k * 5) * stride + j;
                    const int o1 = (k * 5 + 1) * stride + j;
                    const int o2 = (k * 5 + 2) * stride + j;
                    const int o3 = (k * 5 + 3) * stride + j;
                    const int o4 = (k * 5 + 4) * stride + j;

                    dst_r[o0] = x0_r + t1_r + t2_r;
                    dst_i[o0] = x0_i + t1_i + t2_i;

                    const double r1_r = x0_r + C5_1 * t1_r + C5_2 * t2_r;
                    const double r1_i = x0_i + C5_1 * t1_i + C5_2 * t2_i;
                    const double i1_r = -(S5_1 * t3_i + S5_2 * t4_i);
                    const double i1_i = (S5_1 * t3_r + S5_2 * t4_r);
                    dst_r[o1] = r1_r + i1_r;
                    dst_i[o1] = r1_i + i1_i;
                    dst_r[o4] = r1_r - i1_r;
                    dst_i[o4] = r1_i - i1_i;

                    const double r2_r = x0_r + C5_2 * t1_r + C5_1 * t2_r;
                    const double r2_i = x0_i + C5_2 * t1_i + C5_1 * t2_i;
                    const double i2_r = -(S5_2 * t3_i - S5_1 * t4_i);
                    const double i2_i = (S5_2 * t3_r - S5_1 * t4_r);
                    dst_r[o2] = r2_r + i2_r;
                    dst_i[o2] = r2_i + i2_i;
                    dst_r[o3] = r2_r - i2_r;
                    dst_i[o3] = r2_i - i2_i;
                }
            }
        }
        stride *= r;
        double* tmp_r = src_r; src_r = dst_r; dst_r = tmp_r;
        double* tmp_i = src_i; src_i = dst_i; dst_i = tmp_i;
    }

    if (src_r != out_r) {
        std::memcpy(out_r, src_r, N_FFT * sizeof(double));
        std::memcpy(out_i, src_i, N_FFT * sizeof(double));
    }
}

// mag, x, y are laid out as [1, 1201, T] (row-major: bin k, frame t -> index k * T + t).
inline std::vector<float> synthesize_istft(const float* mag, const float* x, const float* y, int T) {
    if (T <= 0) return {};

    // Periodic Hann window matching torch.hann_window(2400)
    static double win[WIN_LEN];
    static double win_sq[WIN_LEN];
    static bool win_init = false;
    if (!win_init) {
        for (int n = 0; n < WIN_LEN; ++n) {
            double w = 0.5 * (1.0 - std::cos(TWO_PI * static_cast<double>(n) / static_cast<double>(WIN_LEN)));
            win[n] = w;
            win_sq[n] = w * w;
        }
        win_init = true;
    }

    const int full_len = (T - 1) * HOP_LEN + WIN_LEN;
    std::vector<double> audio_acc(full_len, 0.0);
    std::vector<double> env_acc(full_len, 0.0);

    double spec_r[N_FFT];
    double spec_i[N_FFT];
    double time_r[N_FFT];
    double time_i[N_FFT];
    const double inv_n = 1.0 / static_cast<double>(N_FFT);

    for (int t = 0; t < T; ++t) {
        // Build Hermitian-mirrored spectrum for frame t
        for (int k = 0; k < N_BINS; ++k) {
            const size_t idx = static_cast<size_t>(k) * static_cast<size_t>(T) + static_cast<size_t>(t);
            const double m_val = static_cast<double>(mag[idx]);
            const double re = m_val * static_cast<double>(x[idx]);
            const double im = m_val * static_cast<double>(y[idx]);
            spec_r[k] = re;
            spec_i[k] = im;
            if (k > 0 && k < N_BINS - 1) {
                spec_r[N_FFT - k] = re;
                spec_i[N_FFT - k] = -im;
            }
        }
        idft_2400(spec_r, spec_i, time_r, time_i);
        const int base = t * HOP_LEN;
        for (int n = 0; n < WIN_LEN; ++n) {
            audio_acc[base + n] += (time_r[n] * inv_n) * win[n];
            env_acc[base + n] += win_sq[n];
        }
    }

    const int out_len = full_len - 2 * PAD;
    if (out_len <= 0) return {};
    std::vector<float> out(static_cast<size_t>(out_len));
    for (int i = 0; i < out_len; ++i) {
        const double env = env_acc[i + PAD];
        out[i] = env > 1e-8 ? static_cast<float>(audio_acc[i + PAD] / env) : 0.0f;
    }
    return out;
}

} // namespace silero_istft

#endif // SILERO_ISTFT_H
