// WASAPI shared-mode render loopback. Write little endian float mono at 16 kHz.
#define NOMINMAX
#include <windows.h>
#include <mmdeviceapi.h>
#include <audioclient.h>
#include <wrl/client.h>
#include <mmreg.h>
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <io.h>
#include <fcntl.h>
#include <vector>
#include <memory>
#include <cstdint>
#include "idle.h"
#include "resample.h"
using Microsoft::WRL::ComPtr;
static void check(HRESULT h) { if (FAILED(h)) throw h; }
#include "process_audio.h"
static int capture() {
    ComPtr<IMMDeviceEnumerator> devices;
    ComPtr<IMMDevice> speakers;
    ComPtr<IAudioClient> audio;
    ComPtr<IAudioCaptureClient> data;
    WAVEFORMATEX requested{WAVE_FORMAT_PCM,2,48000,192000,4,16,0};
    WAVEFORMATEX *mix=&requested;
    const char* selected=std::getenv("SUBNOTE_CAPTURE_BUNDLE");
    if(selected&&*selected){
        audio=captureProcess(selected);
    }else{
        check(CoCreateInstance(__uuidof(MMDeviceEnumerator),nullptr,CLSCTX_ALL,IID_PPV_ARGS(&devices)));
        check(devices->GetDefaultAudioEndpoint(eRender,eMultimedia,&speakers));
        check(speakers->Activate(__uuidof(IAudioClient),CLSCTX_ALL,nullptr,(void**)audio.GetAddressOf()));
        check(audio->GetMixFormat(&mix));
    }
    std::unique_ptr<WAVEFORMATEX,decltype(&CoTaskMemFree)> guard(mix==&requested?nullptr:mix,CoTaskMemFree);
    DWORD tag=mix->wFormatTag;
    if(tag==WAVE_FORMAT_EXTENSIBLE && mix->cbSize>=22)
        tag=reinterpret_cast<WAVEFORMATEXTENSIBLE*>(mix)->SubFormat.Data1;
    const unsigned bytes=mix->wBitsPerSample/8;
    const bool fp=tag==WAVE_FORMAT_IEEE_FLOAT;
    if(!mix->nChannels || mix->nSamplesPerSec<8000 || mix->nSamplesPerSec>384000 || (fp && bytes!=4) ||
       (!fp && (tag!=WAVE_FORMAT_PCM || bytes<2 || bytes>4))) return 3;
    check(audio->Initialize(AUDCLNT_SHAREMODE_SHARED,AUDCLNT_STREAMFLAGS_LOOPBACK|(mix==&requested?AUDCLNT_STREAMFLAGS_AUTOCONVERTPCM:0),1000000,0,mix,nullptr));
    check(audio->GetService(IID_PPV_ARGS(&data)));
    check(audio->Start());
    Mono16k converter(mix->nSamplesPerSec);
    bool first=true,hadIdle=false;
    const bool framed=std::getenv("SUBNOTE_PCM_V1")!=nullptr;
    auto header=[](int32_t n){return std::fwrite(&n,sizeof(n),1,stdout)==1;};
    if(framed&&!header(0x534e5031))return 4;
    auto emit=[&](const float *pcm,size_t n){
        return !n || ((!framed||header(static_cast<int32_t>(n))) &&
                       std::fwrite(pcm,sizeof(float),n,stdout)==n && !std::fflush(stdout));
    };
    std::vector<float> output;
    IdleClock idle(GetTickCount64());
    const float quiet[1600]={};
    for(;;) {
        UINT32 size;
        check(data->GetNextPacketSize(&size));
        // With no render client WASAPI loopback may stop delivering packets.
        // Supply silence at the original rate so the final word gets committed.
        if(!size){
            const auto count=idle.missing(GetTickCount64());
            if(count)hadIdle=true;
            if(!emit(quiet,count))break;
            Sleep(8);
            continue;
        }
        idle.received(GetTickCount64());
        BYTE *buffer=nullptr;
        DWORD flags=0;
        check(data->GetBuffer(&buffer,&size,&flags,nullptr,nullptr));
        if(!first && (flags&AUDCLNT_BUFFERFLAGS_DATA_DISCONTINUITY)){
            if(framed){if(!header(0)){data->ReleaseBuffer(size);break;}}
            else {std::fprintf(stderr,"SUBNOTE_GAP 1\n");std::fflush(stderr);}
            converter.reset();
        }else if(hadIdle)converter.reset();
        first=false;hadIdle=false;
        output.clear();
        for(UINT32 i=0;i<size;i++){
            double mono=0;
            if(!(flags&AUDCLNT_BUFFERFLAGS_SILENT)){
                for(unsigned c=0;c<mix->nChannels;c++){
                    auto src=buffer+i*mix->nBlockAlign+c*bytes;
                    if(fp){float value;std::memcpy(&value,src,4);mono+=value;}
                    else {int32_t value=0;std::memcpy(reinterpret_cast<BYTE*>(&value)+4-bytes,src,bytes);mono+=value/2147483648.0;}
                }
                mono/=mix->nChannels;
            }
            converter.push(float(mono),output);
        }
        check(data->ReleaseBuffer(size));
        if(!emit(output.data(),output.size()))break;
    }
    audio->Stop();
    return 0;
}
int main(int argc, char **argv){
    if(argc==2 && !std::strcmp(argv[1],"--list-apps")){
        std::set<DWORD> seen;EnumWindows(listWindow,reinterpret_cast<LPARAM>(&seen));return 0;
    }
    if(argc==2 && !std::strcmp(argv[1],"--media")){
        INPUT key[2]{};
        for(auto &k:key){k.type=INPUT_KEYBOARD;k.ki.wVk=VK_MEDIA_PLAY_PAUSE;}
        key[1].ki.dwFlags=KEYEVENTF_KEYUP;
        return SendInput(2,key,sizeof(INPUT))==2 ? 0 : 1;
    }
    _setmode(_fileno(stdout),_O_BINARY);
    if(FAILED(CoInitializeEx(nullptr,COINIT_MULTITHREADED)))return 1;
    int result=2;
    try{result=capture();}catch(HRESULT h){if(std::getenv("SUBNOTE_CAPTURE_BUNDLE"))std::fprintf(stderr,"SUBNOTE_AUDIO Selected app unavailable. Restart playback and select the app again.\n");std::fprintf(stderr,"WASAPI 0x%08lx\n",static_cast<unsigned long>(h));}
    CoUninitialize();return result;
}
