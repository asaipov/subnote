#include "../native/idle.h"
#include <cassert>
int main(){
    IdleClock idle(100);
    assert(!idle.missing(108));
    idle.received(109);
    assert(!idle.missing(158));
    unsigned samples=0;
    for(unsigned t=159;t<=409;t+=50)samples+=idle.missing(t);
    assert(samples==4800);
    assert(idle.missing(700000)==1600);
    idle.received(700010);
    assert(!idle.missing(700018));
}
