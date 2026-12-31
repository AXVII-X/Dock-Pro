#include <jni.h>

/* Enforce supported ARM Android native ABIs, without third-party dependencies. */
#if !defined(__aarch64__) && !defined(__arm__)
#error "Doc Pro requires arm64-v8a or armeabi-v7a"
#endif

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)vm;
    (void)reserved;
    return JNI_VERSION_1_6;
}
