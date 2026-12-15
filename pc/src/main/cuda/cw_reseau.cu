/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 *
 * The skimmer's CW network (ModeleCw: convolutions, bidirectional GRU, linear layer, softmax) for a graphics card,
 * written here from end to end, the same arithmetic as the Kotlin reader. Built into PTX with
 *     nvcc -ptx -arch=compute_60 -O3 cw_reseau.cu -o ../resources/fr/f4ioz/satcombo/cw/skimmer/cw_reseau.ptx
 * and loaded by the driver (cuModuleLoadData): nothing but the NVIDIA driver is needed on the PC. Reception only.
 */
extern "C" {

__device__ __forceinline__ float sigm(float x) { return 1.0f / (1.0f + expf(-x)); }

// y[b][s][o]: convolution along time; x [b][t][i]; w [o][i][k] (the order of the weights file).
__global__ void conv1d(const float* x, const float* w, const float* bias, float* y,
                       int B, int tin, int cin, int cout, int k, int pas, int bord, int tout, int relu) {
    long idx = (long)blockIdx.x * blockDim.x + threadIdx.x;
    long total = (long)B * tout * cout;
    if (idx >= total) return;
    int o = (int)(idx % cout);
    int s = (int)((idx / cout) % tout);
    int b = (int)(idx / ((long)cout * tout));
    float acc = bias[o];
    int t0 = s * pas - bord;
    for (int kk = 0; kk < k; kk++) {
        int tt = t0 + kk;
        if (tt < 0 || tt >= tin) continue;
        const float* xp = x + ((long)b * tin + tt) * cin;
        const float* wp = w + (long)o * cin * k + kk;
        for (int i = 0; i < cin; i++) acc += wp[(long)i * k] * xp[i];
    }
    y[idx] = (relu && acc < 0.0f) ? 0.0f : acc;
}

// The GRU's input part of the gates for every step, both directions: gi[b][d][s][3h].
__global__ void gru_entree(const float* x, const float* wih, const float* bih, float* gi, int B, int T, int cin, int h) {
    long idx = (long)blockIdx.x * blockDim.x + threadIdx.x;
    int h3 = 3 * h;
    long total = (long)B * 2 * T * h3;
    if (idx >= total) return;
    int j = (int)(idx % h3);
    int s = (int)((idx / h3) % T);
    int d = (int)((idx / ((long)h3 * T)) % 2);
    int b = (int)(idx / ((long)h3 * T * 2));
    const float* xp = x + ((long)b * T + s) * cin;
    const float* wp = wih + ((long)d * h3 + j) * cin;
    float acc = bih[d * h3 + j];
    for (int i = 0; i < cin; i++) acc += wp[i] * xp[i];
    gi[idx] = acc;
}

// One step n of both directions: y[b][s][d*h + j]; the previous step's state is read from y itself.
__global__ void gru_pas(const float* gi, const float* whh, const float* bhh, float* y, int B, int T, int h, int n) {
    long idx = (long)blockIdx.x * blockDim.x + threadIdx.x;
    long total = (long)B * 2 * h;
    if (idx >= total) return;
    int j = (int)(idx % h);
    int d = (int)((idx / h) % 2);
    int b = (int)(idx / ((long)h * 2));
    int s = d == 0 ? n : T - 1 - n;
    int sp = d == 0 ? s - 1 : s + 1;
    const float* hp = (n == 0) ? 0 : y + ((long)b * T + sp) * 2 * h + d * h;
    const float* wr = whh + ((long)d * 3 * h + j) * h;
    const float* wz = whh + ((long)d * 3 * h + h + j) * h;
    const float* wn = whh + ((long)d * 3 * h + 2 * h + j) * h;
    float gr = bhh[d * 3 * h + j], gz = bhh[d * 3 * h + h + j], gn = bhh[d * 3 * h + 2 * h + j];
    if (hp) {
        for (int i = 0; i < h; i++) { float v = hp[i]; gr += wr[i] * v; gz += wz[i] * v; gn += wn[i] * v; }
    }
    const float* g = gi + (((long)b * 2 + d) * T + s) * 3 * h;
    float r = sigm(g[j] + gr);
    float z = sigm(g[h + j] + gz);
    float nn = tanhf(g[2 * h + j] + r * gn);
    float hv = hp ? hp[j] : 0.0f;
    y[((long)b * T + s) * 2 * h + d * h + j] = (1.0f - z) * nn + z * hv;
}

// Linear layer then softmax over the classes (cout <= 64), one thread per (b, step).
__global__ void lineaire_softmax(const float* x, const float* w, const float* bias, float* y, int B, int S, int cin, int cout) {
    long idx = (long)blockIdx.x * blockDim.x + threadIdx.x;
    if (idx >= (long)B * S) return;
    const float* xp = x + idx * cin;
    float l[64];
    float m = -3.0e38f;
    for (int o = 0; o < cout; o++) {
        float acc = bias[o];
        const float* wp = w + (long)o * cin;
        for (int i = 0; i < cin; i++) acc += wp[i] * xp[i];
        l[o] = acc;
        if (acc > m) m = acc;
    }
    float z = 0.0f;
    for (int o = 0; o < cout; o++) { l[o] = expf(l[o] - m); z += l[o]; }
    for (int o = 0; o < cout; o++) y[idx * cout + o] = l[o] / z;
}

}
