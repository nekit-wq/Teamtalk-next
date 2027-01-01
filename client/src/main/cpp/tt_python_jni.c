#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include "pocketpy.h"

#define LOG_TAG "TTPython"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static JavaVM* g_jvm = NULL;
static jclass g_engine_class = NULL;
static jmethodID g_mid_on_print = NULL;
static jmethodID g_mid_on_import = NULL;
static jmethodID g_mid_on_native_call = NULL;
static pthread_mutex_t g_py_mutex;
static pthread_once_t g_mutex_once = PTHREAD_ONCE_INIT;
static int g_initialized = 0;

static void init_mutex(void) {
    pthread_mutexattr_t attr;
    pthread_mutexattr_init(&attr);
    pthread_mutexattr_settype(&attr, PTHREAD_MUTEX_RECURSIVE);
    pthread_mutex_init(&g_py_mutex, &attr);
    pthread_mutexattr_destroy(&attr);
}

static JNIEnv* get_env(int* attached) {
    *attached = 0;
    if (!g_jvm) return NULL;
    JNIEnv* env = NULL;
    jint res = (*g_jvm)->GetEnv(g_jvm, (void**)&env, JNI_VERSION_1_6);
    if (res == JNI_EDETACHED) {
        if ((*g_jvm)->AttachCurrentThread(g_jvm, &env, NULL) == JNI_OK) {
            *attached = 1;
        } else {
            return NULL;
        }
    }
    return env;
}

static void release_env(int attached) {
    if (attached && g_jvm) {
        (*g_jvm)->DetachCurrentThread(g_jvm);
    }
}

static void py_print_cb(const char* text) {
    if (!text) return;
    LOGI("%s", text);
    int attached = 0;
    JNIEnv* env = get_env(&attached);
    if (env && g_engine_class && g_mid_on_print) {
        jstring jtext = (*env)->NewStringUTF(env, text);
        (*env)->CallStaticVoidMethod(env, g_engine_class, g_mid_on_print, jtext);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        (*env)->DeleteLocalRef(env, jtext);
    }
    release_env(attached);
}

static char* py_import_cb(const char* path, int* data_size) {
    if (!path) return NULL;
    int attached = 0;
    JNIEnv* env = get_env(&attached);
    char* result = NULL;
    if (env && g_engine_class && g_mid_on_import) {
        jstring jpath = (*env)->NewStringUTF(env, path);
        jbyteArray jbytes = (jbyteArray)(*env)->CallStaticObjectMethod(env, g_engine_class, g_mid_on_import, jpath);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            jbytes = NULL;
        }
        (*env)->DeleteLocalRef(env, jpath);
        if (jbytes != NULL) {
            jsize len = (*env)->GetArrayLength(env, jbytes);
            result = (char*)malloc((size_t)len + 1);
            if (result) {
                (*env)->GetByteArrayRegion(env, jbytes, 0, len, (jbyte*)result);
                result[len] = '\0';
                if (data_size) *data_size = (int)len;
            }
            (*env)->DeleteLocalRef(env, jbytes);
        }
    }
    release_env(attached);
    return result;
}

static jbyteArray cstr_to_jbytes(JNIEnv* env, const char* s) {
    if (!s) s = "";
    jsize len = (jsize)strlen(s);
    jbyteArray arr = (*env)->NewByteArray(env, len);
    if (arr && len > 0) {
        (*env)->SetByteArrayRegion(env, arr, 0, len, (const jbyte*)s);
    }
    return arr;
}

static bool native_call_py(int argc, py_Ref argv) {
    if (argc < 2) {
        return py_exception(tp_TypeError, "call() requires at least (op, plugin_id)");
    }
    const char* op = py_tostr(py_arg(0));
    const char* plugin_id = py_tostr(py_arg(1));
    const char* a1 = (argc > 2 && !py_isnone(py_arg(2))) ? py_tostr(py_arg(2)) : "";
    const char* a2 = (argc > 3 && !py_isnone(py_arg(3))) ? py_tostr(py_arg(3)) : "";
    const char* a3 = (argc > 4 && !py_isnone(py_arg(4))) ? py_tostr(py_arg(4)) : "";
    if (!op) op = "";
    if (!plugin_id) plugin_id = "";
    if (!a1) a1 = "";
    if (!a2) a2 = "";
    if (!a3) a3 = "";

    int attached = 0;
    JNIEnv* env = get_env(&attached);
    if (!env || !g_engine_class || !g_mid_on_native_call) {
        release_env(attached);
        py_newstr(py_retval(), "");
        return true;
    }

    jbyteArray jop = cstr_to_jbytes(env, op);
    jbyteArray jpid = cstr_to_jbytes(env, plugin_id);
    jbyteArray ja1 = cstr_to_jbytes(env, a1);
    jbyteArray ja2 = cstr_to_jbytes(env, a2);
    jbyteArray ja3 = cstr_to_jbytes(env, a3);

    jstring jres = (jstring)(*env)->CallStaticObjectMethod(
        env, g_engine_class, g_mid_on_native_call, jop, jpid, ja1, ja2, ja3
    );

    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        jres = NULL;
    }

    (*env)->DeleteLocalRef(env, jop);
    (*env)->DeleteLocalRef(env, jpid);
    (*env)->DeleteLocalRef(env, ja1);
    (*env)->DeleteLocalRef(env, ja2);
    (*env)->DeleteLocalRef(env, ja3);

    if (jres != NULL) {
        const char* cres = (*env)->GetStringUTFChars(env, jres, NULL);
        py_newstr(py_retval(), cres ? cres : "");
        if (cres) (*env)->ReleaseStringUTFChars(env, jres, cres);
        (*env)->DeleteLocalRef(env, jres);
    } else {
        py_newstr(py_retval(), "");
    }

    release_env(attached);
    return true;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved) {
    g_jvm = vm;
    pthread_once(&g_mutex_once, init_mutex);
    return JNI_VERSION_1_6;
}

JNIEXPORT jboolean JNICALL
Java_org_nekit_ttproplus_plugin_PythonEngine_nativeInit(JNIEnv* env, jclass clazz) {
    pthread_once(&g_mutex_once, init_mutex);
    pthread_mutex_lock(&g_py_mutex);
    if (!g_engine_class) {
        g_engine_class = (jclass)(*env)->NewGlobalRef(env, clazz);
        g_mid_on_print = (*env)->GetStaticMethodID(env, g_engine_class, "onNativePrint", "(Ljava/lang/String;)V");
        g_mid_on_import = (*env)->GetStaticMethodID(env, g_engine_class, "onNativeImport", "(Ljava/lang/String;)[B");
        g_mid_on_native_call = (*env)->GetStaticMethodID(env, g_engine_class, "onNativeCallBytes", "([B[B[B[B[B)Ljava/lang/String;");
    }
    if (!g_initialized) {
        py_initialize();
        py_Callbacks* cb = py_callbacks();
        cb->print = py_print_cb;
        cb->importfile = py_import_cb;
        py_GlobalRef mod = py_newmodule("_tt_native");
        py_bindfunc(mod, "call", native_call_py);
        g_initialized = 1;
        LOGI("PocketPy %s initialized", PK_VERSION);
    }
    pthread_mutex_unlock(&g_py_mutex);
    return JNI_TRUE;
}

JNIEXPORT jstring JNICALL
Java_org_nekit_ttproplus_plugin_PythonEngine_nativeExec(
    JNIEnv* env, jclass clazz, jstring jsource, jstring jfilename, jstring jmoduleName
) {
    const char* source = (*env)->GetStringUTFChars(env, jsource, NULL);
    const char* filename = jfilename ? (*env)->GetStringUTFChars(env, jfilename, NULL) : "<plugin>";
    const char* modName = jmoduleName ? (*env)->GetStringUTFChars(env, jmoduleName, NULL) : NULL;

    pthread_mutex_lock(&g_py_mutex);
    py_GlobalRef mod = NULL;
    if (modName && modName[0] != '\0') {
        mod = py_getmodule(modName);
        if (!mod) {
            mod = py_newmodule(modName);
        }
    }

    jstring jerr = NULL;
    if (!py_exec(source, filename, EXEC_MODE, mod)) {
        char* exc = py_formatexc();
        if (exc) {
            jerr = (*env)->NewStringUTF(env, exc);
            free(exc);
        } else {
            jerr = (*env)->NewStringUTF(env, "Unknown Python error");
        }
        py_clearexc(NULL);
    }
    pthread_mutex_unlock(&g_py_mutex);

    (*env)->ReleaseStringUTFChars(env, jsource, source);
    if (jfilename) (*env)->ReleaseStringUTFChars(env, jfilename, filename);
    if (jmoduleName) (*env)->ReleaseStringUTFChars(env, jmoduleName, modName);
    return jerr;
}

JNIEXPORT jstring JNICALL
Java_org_nekit_ttproplus_plugin_PythonEngine_nativeEval(
    JNIEnv* env, jclass clazz, jstring jexpr, jstring jmoduleName
) {
    const char* expr = (*env)->GetStringUTFChars(env, jexpr, NULL);
    const char* modName = jmoduleName ? (*env)->GetStringUTFChars(env, jmoduleName, NULL) : NULL;

    pthread_mutex_lock(&g_py_mutex);
    py_GlobalRef mod = NULL;
    if (modName && modName[0] != '\0') {
        mod = py_getmodule(modName);
    }

    jstring jres = NULL;
    if (py_eval(expr, mod)) {
        py_Ref rv = py_retval();
        if (py_isnone(rv)) {
            jres = (*env)->NewStringUTF(env, "OK:");
        } else if (py_istype(rv, tp_bool)) {
            jres = (*env)->NewStringUTF(env, py_tobool(rv) ? "OK:true" : "OK:false");
        } else if (py_istype(rv, tp_str)) {
            const char* s = py_tostr(rv);
            size_t len = s ? strlen(s) : 0;
            char* buf = (char*)malloc(len + 4);
            memcpy(buf, "OK:", 3);
            if (len > 0) memcpy(buf + 3, s, len);
            buf[3 + len] = '\0';
            jres = (*env)->NewStringUTF(env, buf);
            free(buf);
        } else {
            // Convert any other value via str()
            if (py_str(rv)) {
                const char* s = py_tostr(py_retval());
                size_t len = s ? strlen(s) : 0;
                char* buf = (char*)malloc(len + 4);
                memcpy(buf, "OK:", 3);
                if (len > 0) memcpy(buf + 3, s, len);
                buf[3 + len] = '\0';
                jres = (*env)->NewStringUTF(env, buf);
                free(buf);
            } else {
                py_clearexc(NULL);
                jres = (*env)->NewStringUTF(env, "OK:");
            }
        }
    } else {
        char* exc = py_formatexc();
        const char* msg = exc ? exc : "Unknown Python error";
        size_t len = strlen(msg);
        char* buf = (char*)malloc(len + 5);
        memcpy(buf, "ERR:", 4);
        memcpy(buf + 4, msg, len);
        buf[4 + len] = '\0';
        jres = (*env)->NewStringUTF(env, buf);
        free(buf);
        if (exc) free(exc);
        py_clearexc(NULL);
    }
    pthread_mutex_unlock(&g_py_mutex);

    (*env)->ReleaseStringUTFChars(env, jexpr, expr);
    if (jmoduleName) (*env)->ReleaseStringUTFChars(env, jmoduleName, modName);
    return jres;
}
