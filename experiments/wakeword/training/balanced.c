#include <jni.h>
#include <stdlib.h>
#include "tensorflow/lite/experimental/microfrontend/lib/frontend_util.h"

#define METHOD(name) Java_app_kusz_wakeprobe_Stream_##name

JNIEXPORT jlong JNICALL METHOD(createFrontend)(JNIEnv *env, jclass cls) {
    struct FrontendConfig config;
    FrontendFillConfigWithDefaults(&config);
    config.window.size_ms = 30;
    config.filterbank.num_channels = 40;
    config.pcan_gain_control.enable_pcan = 1;
    struct FrontendState *state = calloc(1, sizeof(*state));
    if (!state) return 0;
    if (!FrontendPopulateState(&config, state, 16000)) {
        FrontendFreeStateContents(state);
        free(state);
        return 0;
    }
    return (jlong)state;
}

JNIEXPORT void JNICALL METHOD(resetFrontend)(JNIEnv *env, jclass cls, jlong handle, jboolean close) {
    struct FrontendState *state = (struct FrontendState *)handle;
    FrontendReset(state);
    if (close) {
        FrontendFreeStateContents(state);
        free(state);
    }
}

JNIEXPORT jint JNICALL METHOD(process)(JNIEnv *env, jclass cls, jlong handle,
                                       jshortArray input, jfloatArray row) {
    jshort pcm[160];
    jfloat values[40];
    size_t used;
    (*env)->GetShortArrayRegion(env, input, 0, 160, pcm);
    struct FrontendOutput out = FrontendProcessSamples((struct FrontendState *)handle,
                                                       pcm, 160, &used);
    if (used != 160 || (out.size && out.size != 40)) return -1;
    if (!out.size) return 0;
    for (int i = 0; i < 40; ++i) values[i] = out.values[i] / 256.f;
    (*env)->SetFloatArrayRegion(env, row, 0, 40, values);
    return 40;
}
