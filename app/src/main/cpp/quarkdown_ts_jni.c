#include <jni.h>
#include <stdint.h>

#include "tree_sitter/api.h"

const TSLanguage *tree_sitter_quarkdown(void);
const TSLanguage *tree_sitter_quarkdown_inline(void);

JNIEXPORT jlong JNICALL
Java_dev_quarkdown_editor_android_treesitter_Native_quarkdownLanguage(
    JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;
  return (jlong)(intptr_t)tree_sitter_quarkdown();
}

JNIEXPORT jlong JNICALL
Java_dev_quarkdown_editor_android_treesitter_Native_quarkdownInlineLanguage(
    JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;
  return (jlong)(intptr_t)tree_sitter_quarkdown_inline();
}
