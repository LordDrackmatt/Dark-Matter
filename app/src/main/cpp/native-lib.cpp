#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>

#define LOG_TAG "DarkMatterFluidSynth"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" {
struct _fluid_settings_t;
struct _fluid_synth_t;
struct _fluid_player_t;
typedef _fluid_settings_t fluid_settings_t;
typedef _fluid_synth_t fluid_synth_t;
typedef _fluid_player_t fluid_player_t;

fluid_settings_t* new_fluid_settings(void);
int delete_fluid_settings(fluid_settings_t*);
int fluid_settings_setnum(fluid_settings_t*, const char*, double);
int fluid_settings_setint(fluid_settings_t*, const char*, int);
fluid_synth_t* new_fluid_synth(fluid_settings_t*);
int delete_fluid_synth(fluid_synth_t*);
int fluid_synth_sfload(fluid_synth_t*, const char*, int);
int fluid_synth_cc(fluid_synth_t*, int, int, int);
int fluid_synth_all_sounds_off(fluid_synth_t*, int);
int fluid_synth_write_float(fluid_synth_t*, int, void*, int, int, void*, int, int);
fluid_player_t* new_fluid_player(fluid_synth_t*);
int delete_fluid_player(fluid_player_t*);
int fluid_player_add(fluid_player_t*, const char*);
int fluid_player_play(fluid_player_t*);
int fluid_player_stop(fluid_player_t*);
int fluid_player_join(fluid_player_t*);
int fluid_player_seek(fluid_player_t*, int);
}

static std::mutex gMutex;
static fluid_settings_t* gSettings = nullptr;
static fluid_synth_t* gSynth = nullptr;
static fluid_player_t* gPlayer = nullptr;
static int gSampleRate = 44100;
static int gSfId = -1;
static bool gLoaded = false;

static void stopPlayerLocked() {
    if (!gPlayer) return;
    fluid_player_stop(gPlayer);
    fluid_player_join(gPlayer);
    delete_fluid_player(gPlayer);
    gPlayer = nullptr;
}

static void destroyLocked() {
    stopPlayerLocked();
    if (gSynth) {
        delete_fluid_synth(gSynth);
        gSynth = nullptr;
    }
    if (gSettings) {
        delete_fluid_settings(gSettings);
        gSettings = nullptr;
    }
    gSfId = -1;
    gLoaded = false;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativeInit(
    JNIEnv* env, jobject, jstring sf2Path, jint sampleRate) {
    if (!sf2Path) return JNI_FALSE;
    const char* path = env->GetStringUTFChars(sf2Path, nullptr);
    if (!path) return JNI_FALSE;

    std::lock_guard<std::mutex> lock(gMutex);
    destroyLocked();

    gSampleRate = sampleRate > 0 ? sampleRate : 44100;
    gSettings = new_fluid_settings();
    if (!gSettings) {
        env->ReleaseStringUTFChars(sf2Path, path);
        return JNI_FALSE;
    }

    fluid_settings_setnum(gSettings, "synth.sample-rate", gSampleRate);
    fluid_settings_setnum(gSettings, "synth.gain", 0.8);
    fluid_settings_setnum(gSettings, "synth.reverb.active", 0.0);
    fluid_settings_setnum(gSettings, "synth.chorus.active", 0.0);
    fluid_settings_setint(gSettings, "synth.polyphony", 256);

    gSynth = new_fluid_synth(gSettings);
    if (!gSynth) {
        env->ReleaseStringUTFChars(sf2Path, path);
        destroyLocked();
        return JNI_FALSE;
    }

    gSfId = fluid_synth_sfload(gSynth, path, 1);
    env->ReleaseStringUTFChars(sf2Path, path);
    gLoaded = gSfId >= 0;

    if (!gLoaded) {
        LOGE("No se pudo cargar el SoundFont SF2.");
        destroyLocked();
    }
    return gLoaded ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativeLoadMidi(
    JNIEnv* env, jobject, jstring midiPath) {
    if (!midiPath) return JNI_FALSE;
    const char* path = env->GetStringUTFChars(midiPath, nullptr);
    if (!path) return JNI_FALSE;

    std::lock_guard<std::mutex> lock(gMutex);
    if (!gSynth || !gLoaded) {
        env->ReleaseStringUTFChars(midiPath, path);
        return JNI_FALSE;
    }

    stopPlayerLocked();
    gPlayer = new_fluid_player(gSynth);
    const int added = gPlayer ? fluid_player_add(gPlayer, path) : -1;
    env->ReleaseStringUTFChars(midiPath, path);

    if (added != 0) {
        LOGE("FluidSynth no pudo cargar el archivo MIDI.");
        stopPlayerLocked();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativePlay(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gPlayer) return JNI_FALSE;
    return fluid_player_play(gPlayer) == 0 ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativeStop(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (gPlayer) fluid_player_stop(gPlayer);
}

extern "C" JNIEXPORT void JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativeSeek(JNIEnv*, jobject, jint tick) {
    std::lock_guard<std::mutex> lock(gMutex);
    if (gPlayer) fluid_player_seek(gPlayer, std::max(0, static_cast<int>(tick)));
}

extern "C" JNIEXPORT void JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativeSetChannelMix(
    JNIEnv*, jobject, jint channel, jfloat volume, jboolean muted) {
    if (channel < 0 || channel > 15) return;
    std::lock_guard<std::mutex> lock(gMutex);
    if (!gSynth) return;

    const float bounded = std::max(0.0f, std::min(1.0f, volume));
    const int midiVolume = muted ? 0 : static_cast<int>(bounded * 127.0f);
    fluid_synth_cc(gSynth, channel, 7, midiVolume);
    if (muted) fluid_synth_all_sounds_off(gSynth, channel);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativeRender(
    JNIEnv* env, jobject, jshortArray output, jint frames) {
    if (!output || frames <= 0) return 0;
    const jsize outputLength = env->GetArrayLength(output);
    if (outputLength < frames * 2) return -1;

    std::vector<float> left(static_cast<size_t>(frames));
    std::vector<float> right(static_cast<size_t>(frames));

    {
        std::lock_guard<std::mutex> lock(gMutex);
        if (!gSynth || !gLoaded) return -1;
        const int result = fluid_synth_write_float(
            gSynth, frames,
            left.data(), 0, 1,
            right.data(), 0, 1
        );
        if (result != 0) return -1;
    }

    std::vector<jshort> pcm(static_cast<size_t>(frames) * 2);
    for (int i = 0; i < frames; ++i) {
        const float l = std::max(-1.0f, std::min(1.0f, left[i]));
        const float r = std::max(-1.0f, std::min(1.0f, right[i]));
        pcm[static_cast<size_t>(i) * 2] = static_cast<jshort>(l * 32767.0f);
        pcm[static_cast<size_t>(i) * 2 + 1] = static_cast<jshort>(r * 32767.0f);
    }

    env->SetShortArrayRegion(output, 0, frames * 2, pcm.data());
    return frames;
}

extern "C" JNIEXPORT void JNICALL
Java_com_darkmatter_music_FluidSynthEngine_nativeRelease(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(gMutex);
    destroyLocked();
}
