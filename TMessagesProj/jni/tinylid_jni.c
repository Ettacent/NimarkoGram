// [DICTATION] JNI for tinylid (spoken language identification): org.telegram.ui.Dictation.DictationLid
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdlib.h>
#include "tinylid.h"

int dictation_threads(void);
int dictation_pin_fast(cpu_set_t *saved);
int dictation_beside_threads(void);
int dictation_pin_beside(cpu_set_t *saved);

typedef struct {
    TinylidModel *fast;
    TinylidModel *beside;
} Lid;

#define LID(handle) ((Lid *) (intptr_t) (handle))

JNIEXPORT jlong Java_org_telegram_ui_Dictation_DictationLid_nativeLoad(JNIEnv *env, jclass clazz, jbyteArray model) {
    const jsize len = (*env)->GetArrayLength(env, model);
    jbyte *bytes = (*env)->GetByteArrayElements(env, model, NULL);
    if (bytes == NULL) {
        return 0;
    }
    Lid *lid = (Lid *) calloc(1, sizeof(Lid));
    if (lid != NULL) {
        lid->fast = tinylid_load((const uint8_t *) bytes, (size_t) len);
        const int beside = dictation_beside_threads();
        if (lid->fast != NULL && beside > 1) {
            lid->beside = tinylid_load((const uint8_t *) bytes, (size_t) len);
        }
    }
    (*env)->ReleaseByteArrayElements(env, model, bytes, JNI_ABORT);
    if (lid == NULL || lid->fast == NULL) {
        free(lid);
        return 0;
    }
    tinylid_set_threads(lid->fast, (uint32_t) dictation_threads());
    if (lid->beside != NULL) tinylid_set_threads(lid->beside, (uint32_t) dictation_beside_threads());
    return (jlong) (intptr_t) lid;
}

JNIEXPORT void Java_org_telegram_ui_Dictation_DictationLid_nativeFree(JNIEnv *env, jclass clazz, jlong model) {
    Lid *lid = LID(model);
    if (lid == NULL) return;
    tinylid_free(lid->fast);
    if (lid->beside != NULL) tinylid_free(lid->beside);
    free(lid);
}

JNIEXPORT jobjectArray Java_org_telegram_ui_Dictation_DictationLid_nativeLanguages(JNIEnv *env, jclass clazz, jlong model) {
    const TinylidModel *m = LID(model)->fast;
    const uint32_t n = tinylid_num_languages(m);
    jobjectArray out = (*env)->NewObjectArray(env, (jsize) n, (*env)->FindClass(env, "java/lang/String"), NULL);
    for (uint32_t i = 0; i < n; i++) {
        jstring s = (*env)->NewStringUTF(env, tinylid_language(m, i));
        (*env)->SetObjectArrayElement(env, out, (jsize) i, s);
        (*env)->DeleteLocalRef(env, s);
    }
    return out;
}

JNIEXPORT jboolean Java_org_telegram_ui_Dictation_DictationLid_nativePredict(JNIEnv *env, jclass clazz, jlong model, jbyteArray pcm, jint offset, jint length, jboolean exact, jboolean fast, jfloatArray probs) {
    const Lid *lid = LID(model);
    const size_t n = (size_t) length / 2;
    float *audio = (float *) malloc(n * sizeof(float));
    if (audio == NULL) {
        return JNI_FALSE;
    }
    jbyte *bytes = (*env)->GetByteArrayElements(env, pcm, NULL);
    const uint8_t *p = (const uint8_t *) bytes + offset;
    for (size_t i = 0; i < n; i++) {
        audio[i] = (int16_t) (p[i * 2] | (p[i * 2 + 1] << 8)) / 32768.0f;
    }
    (*env)->ReleaseByteArrayElements(env, pcm, bytes, JNI_ABORT);
    jfloat *out = (*env)->GetFloatArrayElements(env, probs, NULL);
    int32_t r;
    if (fast || lid->beside != NULL) {
        cpu_set_t saved;
        const int pinned = fast ? dictation_pin_fast(&saved) : dictation_pin_beside(&saved);
        r = tinylid_predict_parallel(fast ? lid->fast : lid->beside, audio, n, 16000, exact ? 1 : 0, out);
        if (pinned) sched_setaffinity(0, sizeof(saved), &saved);
    } else {
        r = tinylid_predict(lid->fast, audio, n, 16000, exact ? 1 : 0, out);
    }
    (*env)->ReleaseFloatArrayElements(env, probs, out, 0);
    free(audio);
    return r == 0 ? JNI_TRUE : JNI_FALSE;
}

/** {@code probs} (from nativePredict) limited in place to the comma-separated language codes {@code langs} ("ru,en"):
 *  a language outside them gives its probability to its closest listed one (uk → ru), else to "other". */
JNIEXPORT jboolean Java_org_telegram_ui_Dictation_DictationLid_nativeRestrict(JNIEnv *env, jclass clazz, jlong model, jfloatArray probs, jstring langs) {
    const TinylidModel *m = model != 0 ? LID(model)->fast : NULL;
    if (m == NULL || probs == NULL || langs == NULL || (uint32_t) (*env)->GetArrayLength(env, probs) < tinylid_num_languages(m)) {
        return JNI_FALSE;
    }
    const char *list = (*env)->GetStringUTFChars(env, langs, NULL);
    if (list == NULL) {
        return JNI_FALSE;
    }
    jfloat *p = (*env)->GetFloatArrayElements(env, probs, NULL);
    const int32_t r = p != NULL ? tinylid_restrict(m, p, list, p) : -1;
    if (p != NULL) {
        (*env)->ReleaseFloatArrayElements(env, probs, p, 0);
    }
    (*env)->ReleaseStringUTFChars(env, langs, list);
    return r == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean Java_org_telegram_ui_Dictation_DictationLid_nativeSetVad(JNIEnv *env, jclass clazz, jlong model, jbyteArray vad) {
    Lid *lid = LID(model);
    if (lid == NULL || vad == NULL) return JNI_FALSE;
    const jsize len = (*env)->GetArrayLength(env, vad);
    jbyte *bytes = (*env)->GetByteArrayElements(env, vad, NULL);
    if (bytes == NULL) return JNI_FALSE;
    int32_t r = tinylid_set_vad(lid->fast, (const uint8_t *) bytes, (size_t) len);
    if (r == 0 && lid->beside != NULL) r = tinylid_set_vad(lid->beside, (const uint8_t *) bytes, (size_t) len);
    (*env)->ReleaseByteArrayElements(env, vad, bytes, JNI_ABORT);
    return r == 0 ? JNI_TRUE : JNI_FALSE;
}

static int64_t speech(const Lid *lid, const float *audio, size_t n, float *out, jboolean fast) {
    float *buf = out != NULL ? out : (float *) malloc((n > 0 ? n : 1) * sizeof(float));
    if (buf == NULL) return -1;
    cpu_set_t saved;
    const int pinned = fast ? dictation_pin_fast(&saved) : 0;
    const int64_t r = tinylid_speech(lid->fast, audio, n, buf);
    if (pinned) sched_setaffinity(0, sizeof(saved), &saved);
    if (out == NULL) free(buf);
    return r;
}

JNIEXPORT jbyteArray Java_org_telegram_ui_Dictation_DictationLid_nativeSpeech(JNIEnv *env, jclass clazz, jlong model, jbyteArray pcm, jint offset, jint length, jboolean fast) {
    const Lid *lid = LID(model);
    const size_t n = (size_t) length / 2;
    float *audio = (float *) malloc((n > 0 ? n : 1) * sizeof(float) * 2);
    if (lid == NULL || audio == NULL) {
        free(audio);
        return NULL;
    }
    float *out = audio + n;
    jbyte *bytes = (*env)->GetByteArrayElements(env, pcm, NULL);
    const uint8_t *p = (const uint8_t *) bytes + offset;
    for (size_t i = 0; i < n; i++) {
        audio[i] = (int16_t) (p[i * 2] | (p[i * 2 + 1] << 8)) / 32768.0f;
    }
    (*env)->ReleaseByteArrayElements(env, pcm, bytes, JNI_ABORT);
    const int64_t r = speech(lid, audio, n, out, fast);
    jbyteArray result = NULL;
    if (r >= 0) {
        int16_t *s = (int16_t *) audio;
        for (int64_t i = 0; i < r; i++) {
            const float v = out[i] * 32768.0f;
            s[i] = (int16_t) (v > 32767.0f ? 32767 : v < -32768.0f ? -32768 : (int) (v + (v >= 0 ? 0.5f : -0.5f)));
        }
        result = (*env)->NewByteArray(env, (jsize) (r * 2));
        if (result != NULL) (*env)->SetByteArrayRegion(env, result, 0, (jsize) (r * 2), (const jbyte *) s);
    }
    free(audio);
    return result;
}

JNIEXPORT jint Java_org_telegram_ui_Dictation_DictationLid_nativeSpeechMs(JNIEnv *env, jclass clazz, jlong model, jfloatArray audio, jint offset, jint length, jboolean fast) {
    const Lid *lid = LID(model);
    if (lid == NULL || audio == NULL) return -1;
    jfloat *a = (*env)->GetFloatArrayElements(env, audio, NULL);
    if (a == NULL) return -1;
    const int64_t r = speech(lid, a + offset, (size_t) length, NULL, fast);
    (*env)->ReleaseFloatArrayElements(env, audio, a, JNI_ABORT);
    return r < 0 ? -1 : (jint) (r / 16);
}
