#pragma once
#include <algorithm>
#include <cmath>
#include <vector>

// Streaming windowed-sinc filter. Phase is an integer in the source clock;
// output count stays floor(input_frames * 16000 / rate) across WASAPI packets.
class Mono16k {
    unsigned rate,phase=0,pos=0,taps;
    std::vector<float> history,coeff;
    static constexpr unsigned phases=320;
public:
    explicit Mono16k(unsigned hz):rate(hz),taps(2*((hz+999)/1000)+1),
        history(taps),coeff(phases*taps) {
        const double pi=3.141592653589793, cut=.45*std::min(1.0,16000.0/hz);
        for(unsigned p=0;p<phases;p++){
            double sum=0;
            for(unsigned i=0;i<taps;i++){
                double x=double(i)-taps/2-double(p)/phases;
                double z=2*pi*i/(taps-1);
                double v=(x==0?2*cut:std::sin(2*pi*cut*x)/(pi*x))*
                         (.42-.5*std::cos(z)+.08*std::cos(2*z));
                coeff[p*taps+i]=float(v);sum+=v;
            }
            for(unsigned i=0;i<taps;i++)coeff[p*taps+i]/=float(sum);
        }
    }
    void reset(){std::fill(history.begin(),history.end(),0);pos=phase=0;}
    void push(float sample,std::vector<float>& out){
        if(!std::isfinite(sample))sample=0;
        if(rate==16000){out.push_back(sample);return;}
        history[pos]=sample;
        phase+=16000;
        while(phase>=rate){
            phase-=rate;
            const float *c=coeff.data()+(phase*phases/16000)*taps;
            double y=0;unsigned j=pos;
            for(unsigned i=0;i<taps;i++){
                y+=history[j]*c[i];j=j?j-1:taps-1;
            }
            out.push_back(float(y));
        }
        if(++pos==taps)pos=0;
    }
};
