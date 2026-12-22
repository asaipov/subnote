// 16 kHz mono float32 LE. A zero frame closes one utterance, not the process.
// Each reply is a little-endian length and an optional UTF-8 token snapshot.
#include <sherpa-onnx/c-api/c-api.h>
#include <stdio.h>
#include <string.h>
#include <stdint.h>
#include <stdlib.h>
#ifdef _WIN32
#include <io.h>
#include <fcntl.h>
#endif
static int send_frame(const char *text){
    size_t len=text?strlen(text):0;
    if(len>1048576)return 0;
    uint32_t n=(uint32_t)len;
    return fwrite(&n,4,1,stdout)==1 && (!n || fwrite(text,1,n,stdout)==n) && !fflush(stdout);
}
int main(int argc,char **argv){
#ifdef _WIN32
    _setmode(_fileno(stdin),_O_BINARY);
    _setmode(_fileno(stdout),_O_BINARY);
#endif
    if(argc!=5 && argc!=6)return 2;
    int paths=1,adaptive=0;
    char terms[16385]={0};
    uint32_t length=0;
    if(argc==6){
        if(!strcmp(argv[5],"--beam2"))paths=2;
        else if(!strcmp(argv[5],"--beam4"))paths=4;
        else if(!strcmp(argv[5],"--adaptive")){paths=4;adaptive=1;}
        else if(!strcmp(argv[5],"--beam8"))paths=8;
        else if(!strcmp(argv[5],"--beam16"))paths=16;
        else return 2;
        if(fread(&length,4,1,stdin)!=1 || length>=sizeof(terms))return 2;
        if(length && fread(terms,1,length,stdin)!=length)return 2;
    }
    SherpaOnnxOnlineRecognizerConfig c={0};
    c.feat_config.sample_rate=16000;
    c.feat_config.feature_dim=128;
    c.model_config.transducer.encoder=argv[1];
    c.model_config.transducer.decoder=argv[2];
    c.model_config.transducer.joiner=argv[3];
    c.model_config.tokens=argv[4];
    c.model_config.provider=getenv("SUBNOTE_LOW_MEMORY")?"cpu:subnote-memory.conf":"cpu";
    c.model_config.num_threads=2;
    c.decoding_method=paths>1?"modified_beam_search":"greedy_search";
    c.max_active_paths=paths;
    if(length||adaptive){
        c.model_config.modeling_unit="bpe";
        c.model_config.bpe_vocab="subnote.vocab";
        c.hotwords_buf=length?terms:NULL;
        c.hotwords_buf_size=(int32_t)length;
        c.hotwords_score=1.5f;
    }
    const SherpaOnnxOnlineRecognizer *r=SherpaOnnxCreateOnlineRecognizer(&c);
    if(!r)return 3;
    const int nbest=getenv("SUBNOTE_NBEST")!=NULL;
    const char *language=getenv("SUBNOTE_NEMO_LANGUAGE");
    char next_language[17]={0};
    const int can_switch=language&&getenv("SUBNOTE_STREAM_LANGUAGE");
    // Two stream states share the same model. High bit selects the optional
    // staggered stream, with its own acoustic cache, boundaries and timestamps.
    const SherpaOnnxOnlineStream *streams[2]={SherpaOnnxCreateOnlineStream(r),NULL};
    char topics[2049]={0};
    uint32_t count;
    float pcm[32000];
    int initialized[2]={0,0};
    int status=0;
    if(!streams[0]||!send_frame(can_switch?"ready+language":"ready"))status=4;
    while(!status && fread(&count,4,1,stdin)==1){
        // Change only the prompt for a fresh stream. Never mutate a live stream.
        if(can_switch && (count & 0xffffffe0u)==0x20000000u){
            unsigned len=count&31;
            char code[17]={0};
            if(len<2||len>16||fread(code,1,len,stdin)!=len){status=5;break;}
            if(streams[0]||streams[1]||strspn(code,"abcdefghijklmnopqrstuvwxyz-")!=len){
                if(!send_frame("busy")){status=7;break;}
                continue;
            }
            memcpy(next_language,code,len+1);
            language=next_language;
            if(!send_frame("ok")){status=7;break;}
            continue;
        }
        // Secondary estimates are disposable. Do not decode 2 s of zeros
        // just to throw away that context at an internal boundary.
        if(count==0xc0000000u){
            if(streams[1])SherpaOnnxDestroyOnlineStream(streams[1]);
            streams[1]=NULL;initialized[1]=0;
            if(!send_frame("ok")){status=7;break;}
            continue;
        }
        // Update hints only between segments, never reset the active stream.
        // sherpa-onnx merges these with the recognizer's manual hotwords.
        if(adaptive && count==0x40000000u){
            if(streams[0]||fread(&length,4,1,stdin)!=1||length>=sizeof(topics)||
               (length&&fread(topics,1,length,stdin)!=length)){status=9;break;}
            topics[length]=0;
            if(!send_frame("ok")){status=7;break;}
            continue;
        }
        unsigned index=count>>31;
        count &= 0x7fffffffu;
        if(!streams[index] && !index && topics[0])
            streams[index]=SherpaOnnxCreateOnlineStreamWithHotwords(r,topics);
        if(!streams[index])streams[index]=SherpaOnnxCreateOnlineStream(r);
        const SherpaOnnxOnlineStream *s=streams[index];
        if(!s){status=8;break;}
        if(!initialized[index]){
            if(nbest)SherpaOnnxOnlineStreamSetOption(s,"subnote_nbest","1");
            if(language)SherpaOnnxOnlineStreamSetOption(s,"language",language);
            initialized[index]=1;
        }
        if(count>32000 || (count && fread(pcm,sizeof(float),count,stdin)!=count)){status=5;break;}
        if(!count)memset(pcm,0,sizeof(pcm));
        SherpaOnnxOnlineStreamAcceptWaveform(s,16000,pcm,count?count:32000);
        if(!count)SherpaOnnxOnlineStreamInputFinished(s);
        int updated=0;
        while(SherpaOnnxIsOnlineStreamReady(r,s)){
            SherpaOnnxDecodeOnlineStream(r,s);
            updated=1;
        }
        if(updated||!count){
            const SherpaOnnxOnlineRecognizerResult *result=SherpaOnnxGetOnlineStreamResult(r,s);
            if(!result||!result->json||!send_frame(result->json))status=6;
            if(result)SherpaOnnxDestroyOnlineRecognizerResult(result);
        }else if(!send_frame(NULL))status=7;
        if(!count){
            SherpaOnnxDestroyOnlineStream(s);
            streams[index]=NULL;initialized[index]=0;
        }
    }
    for(int i=0;i<2;++i)if(streams[i])SherpaOnnxDestroyOnlineStream(streams[i]);
    SherpaOnnxDestroyOnlineRecognizer(r);
    return status;
}
