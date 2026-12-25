// Runs preparador/Prepare.cs in a process of its own, without Unity or the game. See PrepareService.java.
#include <cstdarg>
#include <cstdio>
#include <cstdlib>
#include <dlfcn.h>
#include <string>

#ifdef __ANDROID__
#include <android/log.h>
#include <jni.h>
#endif

static void log_line(const char *format, ...)
{
    va_list args;
    va_start(args, format);
#ifdef __ANDROID__
    __android_log_vprint(ANDROID_LOG_INFO, "GckPrepare", format, args);
#else
    vprintf(format, args);
    puts("");
#endif
    va_end(args);
}

using initialize_fn = int (*)(const char *, const char *, int, const char **, const char **, void **, unsigned int *);
using create_delegate_fn = int (*)(void *, unsigned int, const char *, const char *, const char *, void **);
using start_fn = int (*)(const char *);

int gck_prepare(const std::string &native, const std::string &runtime, const char *assemblies, const char *arguments)
{
    // The same order and flags that main.cpp uses for the game.
    void *coreclr = nullptr;
    for (const char *name : {"libcrypto.so", "libssl.so", "libcoreclr.so", "libclrjit.so", "libSystem.Native.so",
                             "libSystem.Globalization.Native.so", "libSystem.IO.Compression.Native.so",
                             "libSystem.Security.Cryptography.Native.OpenSsl.so"}) {
        void *handle = dlopen((native + "/" + name).c_str(), RTLD_NOW | RTLD_GLOBAL);
        if (!handle) log_line("%s: %s", name, dlerror());
        else if (std::string(name) == "libcoreclr.so") coreclr = handle;
    }
    if (!coreclr) return -1;

    // ReadyToRun stays off as in the game. The others trade a little speed for memory.
    setenv("DOTNET_ReadyToRun", "0", 1);
    setenv("DOTNET_TieredPGO", "0", 1);
    setenv("DOTNET_gcConcurrent", "0", 1);
    setenv("DOTNET_GCConserveMemory", "9", 1);
    setenv("DOTNET_EnableDiagnostics", "0", 1);

    auto initialize = reinterpret_cast<initialize_fn>(dlsym(coreclr, "coreclr_initialize"));
    auto create_delegate = reinterpret_cast<create_delegate_fn>(dlsym(coreclr, "coreclr_create_delegate"));
    if (!initialize || !create_delegate) return -2;

    const char *keys[] = {"TRUSTED_PLATFORM_ASSEMBLIES", "APP_PATHS", "APP_CONTEXT_BASE_DIRECTORY", "NATIVE_DLL_SEARCH_DIRECTORIES"};
    const std::string search = native + "/";
    const char *values[] = {assemblies, runtime.c_str(), runtime.c_str(), search.c_str()};
    void *host = nullptr;
    unsigned int domain = 0;
    int result = initialize(runtime.c_str(), "GckPrepare", 4, keys, values, &host, &domain);
    if (result < 0) {
        log_line("coreclr_initialize: 0x%08x", result);
        return result;
    }

    start_fn start = nullptr;
    result = create_delegate(host, domain, "GckPrepare", "Gck.Prepare", "Start", reinterpret_cast<void **>(&start));
    if (result < 0) {
        log_line("coreclr_create_delegate: 0x%08x", result);
        return result;
    }
    return start(arguments);
}

#ifdef __ANDROID__
extern "C" JNIEXPORT jint JNICALL
Java_dev_allofus_fusioncore_PrepareService_run(JNIEnv *env, jclass, jstring native, jstring runtime, jstring assemblies, jstring arguments)
{
    auto text = [env](jstring value) {
        const char *chars = env->GetStringUTFChars(value, nullptr);
        std::string copy(chars);
        env->ReleaseStringUTFChars(value, chars);
        return copy;
    };
    return gck_prepare(text(native), text(runtime), text(assemblies).c_str(), text(arguments).c_str());
}
#else
int main(int, char **argv) { return gck_prepare(argv[1], argv[2], argv[3], argv[4]); }
#endif
