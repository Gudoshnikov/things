#include "ComponentBase.h"
#include "AddInDefBase.h"
#include "IMemoryManager.h"

#if __has_include("IAndroidComponentHelper.h")
#include "IAndroidComponentHelper.h"
#elif __has_include("mobile/IAndroidComponentHelper.h")
#include "mobile/IAndroidComponentHelper.h"
#endif

#include <jni.h>

#include <atomic>
#include <string>

// Виртуальная машина приходит в JNI_OnLoad, как в шаблоне Native API.
static JavaVM* javaVm = nullptr;

namespace {
JNIEnv* CurrentEnv()
{
    if (javaVm == nullptr) {
        return nullptr;
    }
    JNIEnv* env = nullptr;
    jint state = javaVm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if (javaVm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            return nullptr;
        }
    }
    return env;
}

bool SameText(const WCHAR_T* left, const char16_t* right)
{
    if (left == nullptr || right == nullptr) {
        return false;
    }
    const auto* source = reinterpret_cast<const char16_t*>(left);
    while (*source != 0 && *right != 0) {
        if (*source != *right) {
            return false;
        }
        ++source;
        ++right;
    }
    return *source == 0 && *right == 0;
}

class CutoutAddIn final : public IComponentBase
{
public:
    bool ADDIN_API Init(void* connection) override
    {
        events = static_cast<IAddInDefBaseEx*>(connection);
        return events != nullptr;
    }

    bool ADDIN_API setMemManager(void* memory) override
    {
        manager = static_cast<IMemoryManager*>(memory);
        return manager != nullptr;
    }

    long ADDIN_API GetInfo() override
    {
        return 2000;
    }

    void ADDIN_API Done() override
    {
        events = nullptr;
        manager = nullptr;
    }

    bool ADDIN_API RegisterExtensionAs(WCHAR_T** extensionName) override
    {
        return CopyString(u"ВырезаниеФото", extensionName);
    }

    long ADDIN_API GetNProps() override
    {
        return 0;
    }

    long ADDIN_API FindProp(const WCHAR_T*) override
    {
        return -1;
    }

    const WCHAR_T* ADDIN_API GetPropName(long, long) override
    {
        return nullptr;
    }

    bool ADDIN_API GetPropVal(const long, tVariant*) override
    {
        return false;
    }

    bool ADDIN_API SetPropVal(const long, tVariant*) override
    {
        return false;
    }

    bool ADDIN_API IsPropReadable(const long) override
    {
        return false;
    }

    bool ADDIN_API IsPropWritable(const long) override
    {
        return false;
    }

    long ADDIN_API GetNMethods() override
    {
        return 1;
    }

    long ADDIN_API FindMethod(const WCHAR_T* methodName) override
    {
        if (SameText(methodName, u"НачатьВырезание") || SameText(methodName, u"StartCutout")) {
            return 0;
        }
        return -1;
    }

    const WCHAR_T* ADDIN_API GetMethodName(const long methodNumber, const long alias) override
    {
        if (methodNumber != 0) {
            return nullptr;
        }
        WCHAR_T* name = nullptr;
        const char16_t* source = alias == 0 ? u"НачатьВырезание" : u"StartCutout";
        if (!CopyString(source, &name)) {
            return nullptr;
        }
        return name;
    }

    long ADDIN_API GetNParams(const long methodNumber) override
    {
        return methodNumber == 0 ? 2 : 0;
    }

    bool ADDIN_API GetParamDefValue(const long, const long, tVariant*) override
    {
        return false;
    }

    bool ADDIN_API HasRetVal(const long) override
    {
        return false;
    }

    bool ADDIN_API CallAsProc(const long methodNumber, tVariant* params, const long size) override
    {
        if (methodNumber != 0 || params == nullptr || size < 2) {
            return false;
        }
        if (busy.exchange(true)) {
            return true;
        }
        if (!Start(params[0], params[1])) {
            busy = false;
            Send(u"Ошибка");
        }
        return true;
    }

    bool ADDIN_API CallAsFunc(const long, tVariant*, tVariant*, const long) override
    {
        return false;
    }

    void ADDIN_API SetLocale(const WCHAR_T*) override
    {
    }

    void ADDIN_API SetUserInterfaceLanguageCode(const WCHAR_T*) override
    {
    }

    void OnFinished(JNIEnv* env, jstring result)
    {
        busy = false;
        if (env == nullptr || result == nullptr) {
            Send(u"Ошибка");
            return;
        }
        const jchar* chars = env->GetStringChars(result, nullptr);
        jsize length = env->GetStringLength(result);
        std::u16string text(reinterpret_cast<const char16_t*>(chars), static_cast<size_t>(length));
        env->ReleaseStringChars(result, chars);
        Send(text.c_str());
    }

private:
    bool Start(const tVariant& jpeg, const tVariant& png)
    {
        std::u16string jpegPath = ReadString(jpeg);
        std::u16string pngPath = ReadString(png);
        if (jpegPath.empty() || pngPath.empty() || events == nullptr) {
            return false;
        }
        auto* helper = static_cast<IAndroidComponentHelper*>(
            events->GetInterface(eIAndroidComponentHelper));
        if (helper == nullptr) {
            return false;
        }
        JNIEnv* env = CurrentEnv();
        jobject activity = helper->GetActivity();
        if (env == nullptr || activity == nullptr) {
            return false;
        }
        jclass bridge = helper->FindClass(
            reinterpret_cast<const WCHAR_T*>(u"ru/things/cutout/CutoutBridge"));
        if (bridge == nullptr) {
            env->ExceptionClear();
            return false;
        }
        if (!Register(env, bridge)) {
            env->DeleteLocalRef(bridge);
            return false;
        }
        jmethodID start = env->GetStaticMethodID(
            bridge,
            "start",
            "(Landroid/app/Activity;JLjava/lang/String;Ljava/lang/String;)V");
        if (start == nullptr) {
            env->ExceptionClear();
            env->DeleteLocalRef(bridge);
            return false;
        }
        jstring jpegText = env->NewString(
            reinterpret_cast<const jchar*>(jpegPath.c_str()),
            static_cast<jsize>(jpegPath.size()));
        jstring pngText = env->NewString(
            reinterpret_cast<const jchar*>(pngPath.c_str()),
            static_cast<jsize>(pngPath.size()));
        env->CallStaticVoidMethod(bridge, start, activity, reinterpret_cast<jlong>(this), jpegText, pngText);
        bool failed = env->ExceptionCheck();
        if (failed) {
            env->ExceptionClear();
        }
        env->DeleteLocalRef(jpegText);
        env->DeleteLocalRef(pngText);
        env->DeleteLocalRef(bridge);
        return !failed;
    }

    bool Register(JNIEnv* env, jclass bridge)
    {
        static bool nativesRegistered = false;
        if (nativesRegistered) {
            return true;
        }
        JNINativeMethod method {
            const_cast<char*>("onFinished"),
            const_cast<char*>("(JLjava/lang/String;)V"),
            reinterpret_cast<void*>(&OnFinishedNative)
        };
        if (env->RegisterNatives(bridge, &method, 1) != 0) {
            env->ExceptionClear();
            return false;
        }
        nativesRegistered = true;
        return true;
    }

    void Send(const char16_t* data)
    {
        if (events == nullptr || data == nullptr) {
            return;
        }
        events->ExternalEvent(
            const_cast<WCHAR_T*>(reinterpret_cast<const WCHAR_T*>(u"ВещиВырезаниеФото")),
            const_cast<WCHAR_T*>(reinterpret_cast<const WCHAR_T*>(u"Результат")),
            const_cast<WCHAR_T*>(reinterpret_cast<const WCHAR_T*>(data)));
    }

    bool CopyString(const char16_t* source, WCHAR_T** destination)
    {
        if (manager == nullptr || source == nullptr || destination == nullptr) {
            return false;
        }
        size_t length = std::char_traits<char16_t>::length(source);
        if (!manager->AllocMemory(reinterpret_cast<void**>(destination), (length + 1) * sizeof(WCHAR_T))) {
            return false;
        }
        for (size_t index = 0; index <= length; ++index) {
            (*destination)[index] = static_cast<WCHAR_T>(source[index]);
        }
        return true;
    }

    static std::u16string ReadString(const tVariant& value)
    {
        if (value.vt != VTYPE_PWSTR || value.pwstrVal == nullptr) {
            return {};
        }
        return std::u16string(
            reinterpret_cast<const char16_t*>(value.pwstrVal),
            value.wstrLen);
    }

    static void OnFinishedNative(JNIEnv* env, jclass, jlong pointer, jstring result)
    {
        auto* self = reinterpret_cast<CutoutAddIn*>(pointer);
        if (self != nullptr) {
            self->OnFinished(env, result);
        }
    }

    IAddInDefBaseEx* events = nullptr;
    IMemoryManager* manager = nullptr;
    std::atomic<bool> busy { false };
};

}  // namespace

extern "C" {

JNIEXPORT long GetClassObject(const WCHAR_T* name, IComponentBase** object)
{
    if (object == nullptr || !SameText(name, u"ВырезаниеФото")) {
        return 0;
    }
    *object = new CutoutAddIn();
    return 1;
}

JNIEXPORT long DestroyObject(IComponentBase** object)
{
    if (object == nullptr || *object == nullptr) {
        return 0;
    }
    delete *object;
    *object = nullptr;
    return 1;
}

JNIEXPORT const WCHAR_T* GetClassNames()
{
    return reinterpret_cast<const WCHAR_T*>(u"ВырезаниеФото");
}

JNIEXPORT AppCapabilities SetPlatformCapabilities(const AppCapabilities)
{
    return eAppCapabilitiesLast;
}

JNIEXPORT AttachType GetAttachType()
{
    return eCanAttachNotIsolated;
}

}  // extern "C"

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*)
{
    javaVm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL JNI_OnUnload(JavaVM*, void*)
{
    javaVm = nullptr;
}
