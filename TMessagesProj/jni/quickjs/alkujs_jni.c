/*
 * AlkuGram for Android: JNI bridge to QuickJS (2025-04-26, MIT) for JavaScript plugins. One runtime and context per
 * plugin. After every evaluation the pending Promise jobs run, so `async` functions, `await fetch(...)` and timers work
 * as on iOS (JavaScriptCore). The script reaches the app only through `__alkuHost(name, json)`, which calls
 * AlkuGramJs.onHost; every call comes from the plugins' one Java thread, so the JNIEnv of the current call is kept.
 * Strings cross as UTF-8 byte arrays (JNI's own "UTF" is modified UTF-8 and mangles emoji).
 */

#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "quickjs.h"

typedef struct {
    JSRuntime *rt;
    JSContext *ctx;
    int64_t deadline_ms;
} AlkuJs;

static JNIEnv *alkujs_env = NULL;
static jclass alkujs_class = NULL;
static jmethodID alkujs_host = NULL;

static int64_t alkujs_now_ms(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t) ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

/* Stops a script that runs longer than the call's deadline (an endless loop must not freeze the plugins' thread). */
static int alkujs_interrupt(JSRuntime *rt, void *opaque) {
    AlkuJs *js = (AlkuJs *) opaque;
    return js->deadline_ms > 0 && alkujs_now_ms() > js->deadline_ms;
}

static jbyteArray alkujs_bytes(JNIEnv *env, const char *value, size_t length) {
    jbyteArray array = (*env)->NewByteArray(env, (jsize) length);
    if (array != NULL && length > 0) {
        (*env)->SetByteArrayRegion(env, array, 0, (jsize) length, (const jbyte *) value);
    }
    return array;
}

static char *alkujs_cstring(JNIEnv *env, jbyteArray array, size_t *length) {
    if (array == NULL) {
        return NULL;
    }
    jsize size = (*env)->GetArrayLength(env, array);
    char *result = malloc((size_t) size + 1);
    if (result == NULL) {
        return NULL;
    }
    (*env)->GetByteArrayRegion(env, array, 0, size, (jbyte *) result);
    result[size] = 0;
    if (length != NULL) {
        *length = (size_t) size;
    }
    return result;
}

static JSValue alkujs_host_call(JSContext *ctx, JSValueConst this_val, int argc, JSValueConst *argv) {
    JNIEnv *env = alkujs_env;
    if (env == NULL || argc < 1) {
        return JS_UNDEFINED;
    }
    size_t name_length = 0, json_length = 0;
    const char *name = JS_ToCStringLen(ctx, &name_length, argv[0]);
    const char *json = argc > 1 ? JS_ToCStringLen(ctx, &json_length, argv[1]) : NULL;
    jbyteArray jname = alkujs_bytes(env, name != NULL ? name : "", name != NULL ? name_length : 0);
    jbyteArray jjson = alkujs_bytes(env, json != NULL ? json : "", json != NULL ? json_length : 0);
    if (name != NULL) JS_FreeCString(ctx, name);
    if (json != NULL) JS_FreeCString(ctx, json);
    AlkuJs *js = (AlkuJs *) JS_GetContextOpaque(ctx);
    jbyteArray result = (jbyteArray) (*env)->CallStaticObjectMethod(env, alkujs_class, alkujs_host, (jlong) (intptr_t) js, jname, jjson);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        result = NULL;
    }
    (*env)->DeleteLocalRef(env, jname);
    (*env)->DeleteLocalRef(env, jjson);
    if (result == NULL) {
        return JS_UNDEFINED;
    }
    size_t length = 0;
    char *value = alkujs_cstring(env, result, &length);
    (*env)->DeleteLocalRef(env, result);
    if (value == NULL) {
        return JS_UNDEFINED;
    }
    JSValue string = JS_NewStringLen(ctx, value, length);
    free(value);
    return string;
}

/* The exception as "message\nstack", taken from the context. */
static char *alkujs_exception(JSContext *ctx) {
    JSValue exception = JS_GetException(ctx);
    const char *message = JS_ToCString(ctx, exception);
    const char *stack = NULL;
    JSValue stack_value = JS_UNDEFINED;
    if (JS_IsObject(exception)) {
        stack_value = JS_GetPropertyStr(ctx, exception, "stack");
        if (!JS_IsUndefined(stack_value)) {
            stack = JS_ToCString(ctx, stack_value);
        }
    }
    size_t length = (message != NULL ? strlen(message) : 5) + (stack != NULL ? strlen(stack) + 1 : 0) + 1;
    char *result = malloc(length);
    if (result != NULL) {
        snprintf(result, length, "%s%s%s", message != NULL ? message : "error", stack != NULL ? "\n" : "", stack != NULL ? stack : "");
    }
    if (message != NULL) JS_FreeCString(ctx, message);
    if (stack != NULL) JS_FreeCString(ctx, stack);
    JS_FreeValue(ctx, stack_value);
    JS_FreeValue(ctx, exception);
    return result;
}

static void alkujs_run_jobs(AlkuJs *js) {
    JSContext *job_ctx;
    for (int i = 0; i < 100000; i++) {
        int result = JS_ExecutePendingJob(js->rt, &job_ctx);
        if (result <= 0) {
            if (result < 0) {
                char *error = alkujs_exception(job_ctx);
                free(error);
            }
            if (result == 0) {
                break;
            }
        }
    }
}

JNIEXPORT jlong JNICALL Java_org_telegram_messenger_AlkuGramJs_nativeCreate(JNIEnv *env, jclass clazz) {
    alkujs_env = env;
    if (alkujs_class == NULL) {
        alkujs_class = (*env)->NewGlobalRef(env, clazz);
        alkujs_host = (*env)->GetStaticMethodID(env, clazz, "onHost", "(J[B[B)[B");
    }
    AlkuJs *js = calloc(1, sizeof(AlkuJs));
    if (js == NULL) {
        return 0;
    }
    js->rt = JS_NewRuntime();
    if (js->rt == NULL) {
        free(js);
        return 0;
    }
    JS_SetMemoryLimit(js->rt, 64 * 1024 * 1024);
    JS_SetMaxStackSize(js->rt, 512 * 1024);
    JS_SetInterruptHandler(js->rt, alkujs_interrupt, js);
    js->ctx = JS_NewContext(js->rt);
    if (js->ctx == NULL) {
        JS_FreeRuntime(js->rt);
        free(js);
        return 0;
    }
    JS_SetContextOpaque(js->ctx, js);
    JSValue global = JS_GetGlobalObject(js->ctx);
    JS_SetPropertyStr(js->ctx, global, "__alkuHost", JS_NewCFunction(js->ctx, alkujs_host_call, "__alkuHost", 2));
    JS_FreeValue(js->ctx, global);
    return (jlong) (intptr_t) js;
}

/**
 * Evaluates `code`, then runs the pending jobs. The result is JSON.stringify of the value ("" for undefined) after a
 * 0 byte, or the error after a 1 byte.
 */
JNIEXPORT jbyteArray JNICALL Java_org_telegram_messenger_AlkuGramJs_nativeEval(JNIEnv *env, jclass clazz, jlong handle, jbyteArray code, jbyteArray filename, jlong timeoutMs) {
    alkujs_env = env;
    AlkuJs *js = (AlkuJs *) (intptr_t) handle;
    if (js == NULL) {
        return NULL;
    }
    size_t code_length = 0;
    char *ccode = alkujs_cstring(env, code, &code_length);
    char *cfilename = alkujs_cstring(env, filename, NULL);
    js->deadline_ms = timeoutMs > 0 ? alkujs_now_ms() + timeoutMs : 0;
    JSValue value = JS_Eval(js->ctx, ccode != NULL ? ccode : "", code_length, cfilename != NULL ? cfilename : "<eval>", JS_EVAL_TYPE_GLOBAL);
    free(ccode);
    free(cfilename);
    jbyteArray result;
    if (JS_IsException(value)) {
        char *error = alkujs_exception(js->ctx);
        size_t length = error != NULL ? strlen(error) : 0;
        char *buffer = malloc(length + 1);
        buffer[0] = 1;
        if (length > 0) memcpy(buffer + 1, error, length);
        result = alkujs_bytes(env, buffer, length + 1);
        free(buffer);
        free(error);
    } else {
        size_t length = 0;
        const char *text = NULL;
        JSValue json = JS_UNDEFINED;
        if (!JS_IsUndefined(value) && !JS_IsFunction(js->ctx, value)) {
            json = JS_JSONStringify(js->ctx, value, JS_UNDEFINED, JS_UNDEFINED);
            if (JS_IsException(json)) {
                JSValue ignored = JS_GetException(js->ctx);
                JS_FreeValue(js->ctx, ignored);
                json = JS_UNDEFINED;
            } else if (JS_IsString(json)) {
                text = JS_ToCStringLen(js->ctx, &length, json);
            }
        }
        char *buffer = malloc(length + 1);
        buffer[0] = 0;
        if (text != NULL && length > 0) memcpy(buffer + 1, text, length);
        result = alkujs_bytes(env, buffer, length + 1);
        free(buffer);
        if (text != NULL) JS_FreeCString(js->ctx, text);
        JS_FreeValue(js->ctx, json);
    }
    JS_FreeValue(js->ctx, value);
    alkujs_run_jobs(js);
    js->deadline_ms = 0;
    return result;
}

JNIEXPORT void JNICALL Java_org_telegram_messenger_AlkuGramJs_nativeClose(JNIEnv *env, jclass clazz, jlong handle) {
    alkujs_env = env;
    AlkuJs *js = (AlkuJs *) (intptr_t) handle;
    if (js == NULL) {
        return;
    }
    JS_FreeContext(js->ctx);
    JS_FreeRuntime(js->rt);
    free(js);
}
