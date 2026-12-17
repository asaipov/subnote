#pragma once
#include <atomic>
#include <set>
#include <string>

// IDs are scoped to one process lifetime. Never attach a saved PID to a new app.
static std::string sourceId(DWORD pid,std::wstring *name=nullptr){
    HANDLE p=OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION,FALSE,pid);
    if(!p)return {};
    FILETIME born{},end{},kernel{},user{};
    wchar_t file[2048];DWORD n=2048;
    bool ok=GetProcessTimes(p,&born,&end,&kernel,&user)&&QueryFullProcessImageNameW(p,0,file,&n);
    CloseHandle(p);
    if(!ok)return {};
    if(name){*name=std::wstring(file,n);*name=name->substr(name->find_last_of(L"\\/")+1);}
    return std::to_string(pid)+"-"+std::to_string(born.dwHighDateTime)+"-"+std::to_string(born.dwLowDateTime);
}
static BOOL CALLBACK listWindow(HWND w,LPARAM data){
    if(!IsWindowVisible(w)||GetWindow(w,GW_OWNER)||!GetWindowTextLengthW(w))return TRUE;
    DWORD pid=0;GetWindowThreadProcessId(w,&pid);
    if(!reinterpret_cast<std::set<DWORD>*>(data)->insert(pid).second)return TRUE;
    std::wstring name;
    auto id=sourceId(pid,&name);
    if(id.empty()||name==L"Subnote.exe")return TRUE;
    char utf8[8192];
    if(WideCharToMultiByte(CP_UTF8,0,name.c_str(),-1,utf8,sizeof(utf8),nullptr,nullptr))
        std::printf("%s\t%s (%lu)\n",id.c_str(),utf8,(unsigned long)pid);
    return TRUE;
}
class Activation final:public IActivateAudioInterfaceCompletionHandler {
    std::atomic<ULONG> refs{1};
public:
    HANDLE done=CreateEventW(nullptr,TRUE,FALSE,nullptr);
    HRESULT status=E_FAIL;
    ComPtr<IAudioClient> client;
    ~Activation(){if(done)CloseHandle(done);}
    HRESULT STDMETHODCALLTYPE QueryInterface(REFIID id,void** out) override {
        if(!out)return E_POINTER;
        *out=nullptr;
        if(id!=__uuidof(IUnknown)&&id!=__uuidof(IAgileObject)&&id!=__uuidof(IActivateAudioInterfaceCompletionHandler))
            return E_NOINTERFACE;
        *out=static_cast<IActivateAudioInterfaceCompletionHandler*>(this);AddRef();return S_OK;
    }
    ULONG STDMETHODCALLTYPE AddRef() override {return ++refs;}
    ULONG STDMETHODCALLTYPE Release() override {auto n=--refs;if(!n)delete this;return n;}
    HRESULT STDMETHODCALLTYPE ActivateCompleted(IActivateAudioInterfaceAsyncOperation* operation) override {
        HRESULT hr=E_FAIL;
        ComPtr<IUnknown> obj;
        status=operation->GetActivateResult(&hr,obj.GetAddressOf());
        if(SUCCEEDED(status))status=hr;
        if(SUCCEEDED(status))status=obj?obj.As(&client):E_FAIL;
        SetEvent(done);return S_OK;
    }
};
static ComPtr<IAudioClient> captureProcess(const char* id){
    DWORD pid=static_cast<DWORD>(std::strtoul(id,nullptr,10));
    if(!pid||sourceId(pid)!=id)throw E_INVALIDARG;
    HMODULE mm=LoadLibraryExW(L"Mmdevapi.dll",nullptr,LOAD_LIBRARY_SEARCH_SYSTEM32);
    if(!mm)throw E_NOTIMPL;
    auto activate=reinterpret_cast<decltype(&ActivateAudioInterfaceAsync)>(GetProcAddress(mm,"ActivateAudioInterfaceAsync"));
    if(!activate)throw E_NOTIMPL;
    // AUDIOCLIENT_ACTIVATION_PARAMS layout (older MinGW lacks the SDK header).
    struct { DWORD type,pid,mode; } params{1,pid,0};
    PROPVARIANT data{};data.vt=VT_BLOB;
    data.blob.cbSize=sizeof(params);data.blob.pBlobData=reinterpret_cast<BYTE*>(&params);
    ComPtr<Activation> cb;cb.Attach(new Activation());
    if(!cb->done)throw E_FAIL;
    ComPtr<IActivateAudioInterfaceAsyncOperation> job;
    check(activate(L"VAD\\Process_Loopback",__uuidof(IAudioClient),&data,cb.Get(),job.GetAddressOf()));
    if(WaitForSingleObject(cb->done,5000)!=WAIT_OBJECT_0)throw E_FAIL;
    check(cb->status);
    if(sourceId(pid)!=id)throw E_INVALIDARG;
    return cb->client;
}
