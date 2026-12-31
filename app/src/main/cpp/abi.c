#include <jni.h>

/* Enforce an ARM64 Android native ABI, without third-party dependencies. */
#if !defined(__aarch64__)
#error "Doc Pro requires arm64-v8a"
#endif

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)vm;
    (void)reserved;
    return JNI_VERSION_1_6;
}
