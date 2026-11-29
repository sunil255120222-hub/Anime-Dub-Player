
#include <jni.h>
#include <string>

extern "C"
JNIEXPORT jstring JNICALL
Java_com_animedub_player_MainActivity_stringFromJNI(
        JNIEnv* env,
        jobject /* this */) {
    std::string message = "Whisper Native Engine Ready";
    return env->NewStringUTF(message.c_str());
}
