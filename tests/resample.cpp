#include "../native/resample.h"
#include <cassert>
#include <cstdio>
static double level(unsigned rate,double hz){
    Mono16k convert(rate);
    std::vector<float> output;
    for(unsigned n=0;n<rate;n++)convert.push(std::sin(6.283185307179586*hz*n/rate),output);
    assert(output.size()==16000);
    double sum=0;
    for(unsigned i=160;i<output.size();i++)sum+=output[i]*output[i];
    return 10*std::log10(2*sum/15840);
}
int main(){
    for(unsigned hz:{8000,16000,22050,32000,44100,48000,96000,192000}){
        double db=level(hz,1000);
        assert(std::abs(db)<.1);
        if(hz>=32000){
            double image=level(hz,10000);
            std::printf("%u: %.2f dB\n",hz,image);
            assert(image < -55);
        }
    }
}
