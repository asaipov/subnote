#import <Metal/Metal.h>

// Some virtual or restricted sessions advertise a Metal backend with no usable device.
int subnote_metal_ready(void) {
    @autoreleasepool {
        id<MTLDevice> device = MTLCreateSystemDefaultDevice();
        if (!device) return 0;
        id<MTLBuffer> buffer = [device newBufferWithLength:16 * 1024 * 1024
                                                 options:MTLResourceStorageModeShared];
        return buffer != nil;
    }
}
