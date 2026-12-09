/*
 * AlkuGram for Android: JNI bridge to the pocketpy interpreter that runs `.plugin` files (iOS AlkuGramPythonRuntime).
 * Every call comes from one Java thread, so the JNIEnv of the current call is kept for the callbacks Python makes
 * through `_alku.native`. Strings cross as UTF-8 byte arrays (JNI's own "UTF" is modified UTF-8 and mangles emoji).
 */

#include <jni.h>
#include <stdlib.h>
#include <string.h>

#include "alkupy.h"

static JNIEnv *alkupy_env = NULL;
static jclass alkupy_class = NULL;
static jmethodID alkupy_callback = NULL;

static jbyteArray alkupy_to_bytes(JNIEnv *env, const char *value) {
    if (value == NULL) {
        return NULL;
    }
    jsize length = (jsize) strlen(value);
    jbyteArray array = (*env)->NewByteArray(env, length);
    if (array != NULL) {
        (*env)->SetByteArrayRegion(env, array, 0, length, (const jbyte *) value);
    }
    return array;
}

static char *alkupy_from_bytes(JNIEnv *env, jbyteArray array) {
    if (array == NULL) {
        return NULL;
    }
    jsize length = (*env)->GetArrayLength(env, array);
    char *result = malloc((size_t) length + 1);
    if (result == NULL) {
        return NULL;
    }
    (*env)->GetByteArrayRegion(env, array, 0, length, (jbyte *) result);
    result[length] = 0;
    return result;
}

static char *alkupy_handle(const char *command, const char *payload) {
    JNIEnv *env = alkupy_env;
    if (env == NULL || alkupy_class == NULL || alkupy_callback == NULL) {
        return NULL;
    }
    jbyteArray jcommand = alkupy_to_bytes(env, command);
    jbyteArray jpayload = alkupy_to_bytes(env, payload);
    jbyteArray result = (jbyteArray) (*env)->CallStaticObjectMethod(env, alkupy_class, alkupy_callback, jcommand, jpayload);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        result = NULL;
    }
    char *value = alkupy_from_bytes(env, result);
    (*env)->DeleteLocalRef(env, jcommand);
    (*env)->DeleteLocalRef(env, jpayload);
    if (result != NULL) {
        (*env)->DeleteLocalRef(env, result);
    }
    return value;
}

JNIEXPORT void JNICALL Java_org_telegram_messenger_AlkuGramPython_nativeInit(JNIEnv *env, jclass clazz) {
    alkupy_env = env;
    alkupy_class = (*env)->NewGlobalRef(env, clazz);
    alkupy_callback = (*env)->GetStaticMethodID(env, clazz, "onNative", "([B[B)[B");
    alkupy_init(alkupy_handle);
}

JNIEXPORT jbyteArray JNICALL Java_org_telegram_messenger_AlkuGramPython_nativeExec(JNIEnv *env, jclass clazz, jbyteArray module, jbyteArray source, jlong timeoutMs) {
    alkupy_env = env;
    char *cmodule = alkupy_from_bytes(env, module);
    char *csource = alkupy_from_bytes(env, source);
    char *error = alkupy_exec(cmodule != NULL ? cmodule : "", csource != NULL ? csource : "", (int64_t) timeoutMs);
    free(cmodule);
    free(csource);
    jbyteArray result = alkupy_to_bytes(env, error);
    alkupy_free(error);
    return result;
}

/** The result's first byte is 1 when the call raised (the rest is the traceback), 0 otherwise. */
JNIEXPORT jbyteArray JNICALL Java_org_telegram_messenger_AlkuGramPython_nativeCall(JNIEnv *env, jclass clazz, jbyteArray module, jbyteArray function, jbyteArray payload, jlong timeoutMs) {
    alkupy_env = env;
    char *cmodule = alkupy_from_bytes(env, module);
    char *cfunction = alkupy_from_bytes(env, function);
    char *cpayload = alkupy_from_bytes(env, payload);
    int failed = 0;
    char *value = alkupy_call(cmodule != NULL ? cmodule : "", cfunction != NULL ? cfunction : "", cpayload != NULL ? cpayload : "", (int64_t) timeoutMs, &failed);
    free(cmodule);
    free(cfunction);
    free(cpayload);
    size_t length = value != NULL ? strlen(value) : 0;
    jbyteArray result = (*env)->NewByteArray(env, (jsize) length + 1);
    if (result != NULL) {
        jbyte flag = failed ? 1 : 0;
        (*env)->SetByteArrayRegion(env, result, 0, 1, &flag);
        if (length > 0) {
            (*env)->SetByteArrayRegion(env, result, 1, (jsize) length, (const jbyte *) value);
        }
    }
    alkupy_free(value);
    return result;
}
