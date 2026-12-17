// One process per listening session. Framed 16 kHz Float32 mono in, UTF-8 out.
// The controller closes stdin on stop. No service, socket or audio files.
#include <whisper.h>
#include <ggml-backend.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <stdlib.h>
#include <ctype.h>
#ifdef SUBNOTE_METAL
int subnote_metal_ready(void);
#endif

// An English word may consist of several tokens. Use the least certain
// lexical piece. Disregard punctuation and special timestamp/control tokens.
static size_t confidence(struct whisper_context *ctx, char *out, size_t cap, int timed) {
    int scores[128], n=0, gap=1;
    int begin[128], end[128];
    int count=whisper_full_n_segments(ctx) ? whisper_full_n_tokens(ctx,0) : 0;
    for (int i=0;i<count;i++) {
        if (whisper_full_get_token_id(ctx,0,i)>=whisper_token_eot(ctx)) continue;
        const unsigned char *t=(const unsigned char *)whisper_full_get_token_text(ctx,0,i);
        whisper_token_data data=whisper_full_get_token_data(ctx,0,i);
        float prob=data.p;
        int score=prob>=0 && prob<=1 ? (int)(100*prob+0.5f) : 0;
        for (;t && *t;t++) {
            if (isspace(*t)) { gap=1; continue; }
            if (!isalnum(*t) && *t<128) continue;
            if (gap) {
                if (n>=128) return 0;
                begin[n]=(int)data.t0;
                end[n]=(int)data.t1;
                scores[n++]=100;
                gap=0;
            }
            if (data.t1>end[n-1]) end[n-1]=(int)data.t1;
            if (score<scores[n-1]) scores[n-1]=score;
        }
    }
    size_t pos=0;
    for(int i=0;i<n;i++) {
        int added=timed ? snprintf(out+pos,cap-pos,"%s%d:%d:%d",i?",":"",scores[i],begin[i],end[i])
                        : snprintf(out+pos,cap-pos,"%s%d",i?",":"",scores[i]);
        if (added<0 || (size_t)added>=cap-pos) return 0;
        pos+=(size_t)added;
    }
    return pos;
}
#ifdef _WIN32
#include <io.h>
#include <fcntl.h>
#endif

// One Silero state per capture, one probability per 32 ms of new PCM.
// This worker never loads Whisper or waits for a transcription to finish.
static int stream_vad(const char *path) {
    struct whisper_vad_context_params p=whisper_vad_default_context_params();
    p.use_gpu=false;
    p.n_threads=1;
    struct whisper_vad_context *v=whisper_vad_init_from_file_with_params(path,p);
    if (!v) return 8;
    float frame[512];
    int status=0;
    while (fread(frame,sizeof(float),512,stdin)==512) {
        if (!whisper_vad_detect_speech_no_reset(v,frame,512) || whisper_vad_n_probs(v)!=1) {
            status=9;
            break;
        }
        float score=whisper_vad_probs(v)[0];
        if (!(score>=0 && score<=1) || fputc((int)(score*255+0.5f),stdout)==EOF || fflush(stdout)) {
            status=10;
            break;
        }
    }
    whisper_vad_free(v);
    return status;
}

int main(int argc, char **argv) {
#ifdef _WIN32
    _setmode(_fileno(stdin), _O_BINARY);
    _setmode(_fileno(stdout), _O_BINARY);
#endif
    int refine = argc == 3 && !strcmp(argv[2], "--refine");
    int streaming = argc == 3 && !strcmp(argv[2], "--vad");
    int phrase = argc == 3 && !strcmp(argv[2], "--phrase");
    if ((!refine && !phrase && !streaming && argc != 2) || strcmp(whisper_version(), SUBNOTE_VERSION) != 0) return 2;
    const char *dir=getenv("SUBNOTE_BACKENDS");
    if(dir)ggml_backend_load_all_from_path(dir);else ggml_backend_load_all();
    if (!ggml_backend_dev_count()) return 5;
    if (streaming) return stream_vad(argv[1]);
    struct whisper_context_params cp = whisper_context_default_params();
    const char *device=getenv("SUBNOTE_DEVICE");
    int v2=getenv("SUBNOTE_WIRE_V2")!=NULL;
    cp.use_gpu = device && !strcmp(device,"gpu") &&
        (ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_GPU) ||
         ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_IGPU));
#ifdef SUBNOTE_METAL
    if (cp.use_gpu && !subnote_metal_ready()) cp.use_gpu=false;
#endif
    // A standalone GPU worker must fail fast if the driver exposes no device.
    // The parent can then try the next backend with the same audio.
    if (!cp.use_gpu && getenv("SUBNOTE_REQUIRE_GPU")) return 7;
    fprintf(stderr,"Subnote: %s\n",cp.use_gpu?"GPU":"CPU");
    struct whisper_context *ctx = whisper_init_from_file_with_params(argv[1],cp);
    if (!ctx) return 3;
    struct whisper_full_params p = whisper_full_default_params(refine || phrase ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY);
    p.n_threads = refine ? 2 : 4;
    p.suppress_nst = true;
    if (refine || phrase) p.beam_search.beam_size = 3;
    p.language = "en";
    p.no_context = true;
    p.no_timestamps = p.single_segment = true;
    const int timed=v2 && !refine && getenv("SUBNOTE_WORD_TIMES")!=NULL;
    p.token_timestamps=timed; if(timed)p.no_timestamps=false;
    p.print_progress = p.print_special = p.print_realtime = p.print_timestamps = false;
    p.greedy.best_of = 1;
    p.temperature_inc = 0;

    struct whisper_vad_context *vad=NULL;
    const char *vad_path=getenv("SUBNOTE_VAD");
    if (v2 && !refine && vad_path && *vad_path) {
        struct whisper_vad_context_params vp=whisper_vad_default_context_params();
        vp.use_gpu=false;
        vp.n_threads=1;
        vad=whisper_vad_init_from_file_with_params(vad_path,vp);
    }
    uint32_t capacity = refine ? 400000 : 128000;
    float *pcm = calloc(capacity, sizeof(float));
    uint32_t count;
    char prompt[1025];
    if (!pcm) return 4;
    while (fread(&count, sizeof(count), 1, stdin) == 1) {
        if (!count || count > capacity || fread(pcm,sizeof(float),count,stdin) != count) break;
        int short_final=0, speaking=0;
        if (v2) {
            uint32_t size;
            if (fread(&size,4,1,stdin)!=1 || size>=sizeof(prompt)) break;
            if (size && fread(prompt,1,size,stdin)!=size) break;
            prompt[size]=0;
            const int flags=size && prompt[0]>=1 && prompt[0]<=3 ? prompt[0] : 0;
            short_final=flags & 1;
            speaking=flags & 2;
            const unsigned skip=flags ? 1u : 0u;
            p.initial_prompt=size>skip ? prompt+skip : NULL;
        }
        // Long, steady noise also triggers the energy gate. Check unconfirmed
        // windows of any length. Avoid rescanning long prefixes after the first
        // confirmed word. A missing or failed detector must not silence speech.
        if (vad && !speaking && whisper_vad_detect_speech(vad,pcm,(int)count)) {
            int n=whisper_vad_n_probs(vad);
            const float *probs=whisper_vad_probs(vad);
            float maxp=0;
            for (int i=0;i<n;i++) if (probs[i]>maxp) maxp=probs[i];
            if (n>0 && maxp<0.24f) {
                uint32_t len=1;
                if (fwrite(&len,4,1,stdout)!=1 || fputc('\t',stdout)==EOF || fflush(stdout)) break;
                continue;
            }
        }
        // Keep the full encoder budget on longer windows. Short utterances
        // do not need ten seconds of padding for each verification pass.
        p.strategy = (refine || phrase || short_final) ? WHISPER_SAMPLING_BEAM_SEARCH : WHISPER_SAMPLING_GREEDY;
        p.beam_search.beam_size = 3;
        p.audio_ctx = refine ? 0 : (phrase || short_final) ? 768 : count <= 25600 ? 256 : count <= 51200 ? 384 : 512;
#ifdef SUBNOTE_COREML
        // The compiled encoder always expects the full 30-second mel tensor.
        p.audio_ctx=0;
#endif
        if (whisper_full(ctx,p,pcm,(int)count) != 0) return 6;
        const char *line = whisper_full_n_segments(ctx) ? whisper_full_get_segment_text(ctx,0) : "";
        if (whisper_full_n_segments(ctx) && whisper_full_get_segment_no_speech_prob(ctx,0) > 0.88f) line = "";
        uint32_t len = (uint32_t)strlen(line);
        char meta[4096];
        size_t used=0;
        if (v2) {
            if (len && !refine) used=confidence(ctx,meta,sizeof(meta)-1,timed);
            meta[used++]='\t';
        }
        uint32_t total=len+(uint32_t)used;
        if (fwrite(&total,4,1,stdout)!=1 || fwrite(meta,1,used,stdout)!=used ||
            fwrite(line,1,len,stdout)!=len || fflush(stdout)) break;
    }
    if(vad)whisper_vad_free(vad);
    free(pcm);
    whisper_free(ctx);
    return 0;
}
