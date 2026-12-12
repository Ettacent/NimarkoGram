/* Modifications Copyright (C) 2026 Ettacent */
#include <jni.h>

static jobject invalidCall(JNIEnv *env) {
    jclass error = env->FindClass("java/lang/IllegalArgumentException");
    if (error) env->ThrowNew(error, "Invalid parent method arguments");
    return nullptr;
}

static jobject box(JNIEnv *env, const char *name, const char *signature, jvalue value) {
    if (env->ExceptionCheck()) return nullptr;
    jclass wrapper = env->FindClass(name);
    if (!wrapper) return nullptr;
    jmethodID factory = env->GetStaticMethodID(wrapper, "valueOf", signature);
    return factory ? env->CallStaticObjectMethodA(wrapper, factory, &value) : nullptr;
}

#define PRIMITIVES(M) \
    M(Z, Boolean, Boolean, boolean, z) \
    M(B, Byte, Byte, byte, b) \
    M(C, Char, Character, char, c) \
    M(S, Short, Short, short, s) \
    M(I, Int, Integer, int, i) \
    M(J, Long, Long, long, j) \
    M(F, Float, Float, float, f) \
    M(D, Double, Double, double, d)

extern "C" JNIEXPORT jobject JNICALL
Java_app_nimarkogram_messenger_plugins_partial_SuperCall_dispatch(
        JNIEnv *env, jclass cls, jobject method, jobject receiver, jobjectArray args) {
    jmethodID check = env->GetStaticMethodID(cls, "checked",
            "(Ljava/lang/reflect/Method;Ljava/lang/Object;[Ljava/lang/Object;)[Ljava/lang/Object;");
    if (!check) return nullptr;
    if (!method) {
        env->ThrowNew(env->FindClass("java/lang/NullPointerException"), "method");
        return nullptr;
    }
    jmethodID target = env->FromReflectedMethod(method);
    if (!target || (!receiver && !args)) return nullptr;
    auto values = static_cast<jobjectArray>(env->CallStaticObjectMethod(cls, check, method, receiver, args));
    if (env->ExceptionCheck() || !values) return nullptr;
    jsize count = env->GetArrayLength(values) - 2;
    if (!args || count < 0 || count > 254 || count != env->GetArrayLength(args)) return invalidCall(env);
    if (env->EnsureLocalCapacity(count + 8) < 0) return nullptr;
    auto owner = static_cast<jclass>(env->GetObjectArrayElement(values, 0));
    if (!owner) return nullptr;
    auto types = static_cast<jbyteArray>(env->GetObjectArrayElement(values, 1));
    if (!types || env->GetArrayLength(types) != count + 1) return invalidCall(env);
    jbyte kinds[255];
    env->GetByteArrayRegion(types, 0, count + 1, kinds);
    if (env->ExceptionCheck()) return nullptr;
    jvalue argv[254];
    for (jsize n = 0; n < count; ++n) {
        jobject arg = env->GetObjectArrayElement(values, n + 2);
        if (env->ExceptionCheck()) return nullptr;
        if (kinds[n + 1] == 'L') {
            argv[n].l = arg;
            continue;
        }
        if (!arg) return invalidCall(env);
        jclass wrapper = env->GetObjectClass(arg);
        if (!wrapper) return nullptr;
        switch (kinds[n + 1]) {
#define UNBOX(tag, type, boxed, primitive, field) \
            case #tag[0]: { \
                jmethodID read = env->GetMethodID(wrapper, #primitive "Value", "()" #tag); \
                if (!read) return nullptr; \
                argv[n].field = env->Call##type##Method(arg, read); \
                break; \
            }
            PRIMITIVES(UNBOX)
            default: return invalidCall(env);
#undef UNBOX
        }
        if (env->ExceptionCheck()) return nullptr;
        env->DeleteLocalRef(wrapper);
        env->DeleteLocalRef(arg);
    }
    jvalue result{};
    switch (kinds[0]) {
        case 'L': return env->CallNonvirtualObjectMethodA(receiver, owner, target, argv);
        case 'V':
            env->CallNonvirtualVoidMethodA(receiver, owner, target, argv);
            return nullptr;
#define INVOKE(tag, type, boxed, primitive, field) \
        case #tag[0]: \
            result.field = env->CallNonvirtual##type##MethodA(receiver, owner, target, argv); \
            return box(env, "java/lang/" #boxed, "(" #tag ")Ljava/lang/" #boxed ";", result);
        PRIMITIVES(INVOKE)
        default: return invalidCall(env);
#undef INVOKE
    }
    return nullptr;
}
