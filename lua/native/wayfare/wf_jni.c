/*
** JNI glue for Android and the desktop JVM: the static methods of dev.letsmoe.wayfare.lua.LuaNative.
** Results come back as one byte array: the status byte from wf_runtime.h, then the payload.
*/
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "wf_runtime.h"

#define EXPORT __attribute__((visibility("default")))

static jbyteArray to_java(JNIEnv *env, WfResult *result) {
  jbyteArray array = (*env)->NewByteArray(env, (jsize)(result->size + 1));
  if (array != NULL) {
    jbyte status = (jbyte)result->status;
    (*env)->SetByteArrayRegion(env, array, 0, 1, &status);
    if (result->size > 0) {
      (*env)->SetByteArrayRegion(env, array, 1, (jsize)result->size, (const jbyte *)result->data);
    }
  }
  wf_free_result(result);
  return array;
}

EXPORT JNIEXPORT jlong JNICALL Java_dev_letsmoe_wayfare_lua_LuaNative_create(JNIEnv *env, jclass cls,
                                                                              jlong memory_limit) {
  (void)env;
  (void)cls;
  return (jlong)(intptr_t)wf_create((size_t)memory_limit);
}

EXPORT JNIEXPORT void JNICALL Java_dev_letsmoe_wayfare_lua_LuaNative_destroy(JNIEnv *env, jclass cls,
                                                                             jlong handle) {
  (void)env;
  (void)cls;
  wf_destroy((WfRuntime *)(intptr_t)handle);
}

EXPORT JNIEXPORT jbyteArray JNICALL Java_dev_letsmoe_wayfare_lua_LuaNative_load(
    JNIEnv *env, jclass cls, jlong handle, jstring chunk_name, jbyteArray source, jlong budget) {
  (void)cls;
  const char *name = (*env)->GetStringUTFChars(env, chunk_name, NULL);
  jsize length = (*env)->GetArrayLength(env, source);
  jbyte *bytes = (*env)->GetByteArrayElements(env, source, NULL);
  WfResult result = wf_load((WfRuntime *)(intptr_t)handle, name, (const char *)bytes, (size_t)length, budget);
  (*env)->ReleaseByteArrayElements(env, source, bytes, JNI_ABORT);
  (*env)->ReleaseStringUTFChars(env, chunk_name, name);
  return to_java(env, &result);
}

EXPORT JNIEXPORT jbyteArray JNICALL Java_dev_letsmoe_wayfare_lua_LuaNative_call(
    JNIEnv *env, jclass cls, jlong handle, jstring function_name, jbyteArray argument, jlong budget) {
  (void)cls;
  const char *name = (*env)->GetStringUTFChars(env, function_name, NULL);
  jsize length = (*env)->GetArrayLength(env, argument);
  jbyte *bytes = (*env)->GetByteArrayElements(env, argument, NULL);
  WfResult result = wf_call((WfRuntime *)(intptr_t)handle, name, (const unsigned char *)bytes,
                            (size_t)length, budget);
  (*env)->ReleaseByteArrayElements(env, argument, bytes, JNI_ABORT);
  (*env)->ReleaseStringUTFChars(env, function_name, name);
  return to_java(env, &result);
}
