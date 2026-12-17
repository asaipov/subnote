#pragma once
#include <cstdint>

// Do not mistake normal packet jitter for a pause. Never replay a long
// sleep/wake gap as minutes of queued silence.
class IdleClock {
    std::uint64_t last;
public:
    explicit IdleClock(std::uint64_t t):last(t){}
    void received(std::uint64_t now){last=now;}
    unsigned missing(std::uint64_t now){
        auto elapsed=now-last;
        if(elapsed<50)return 0;
        last=now;
        return elapsed>100 ? 1600 : static_cast<unsigned>(elapsed*16);
    }
};
