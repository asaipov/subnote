#import <AppKit/AppKit.h>
#import <QuartzCore/QuartzCore.h>
#include <jni.h>

// The JVM owns the content view and its layer. Insert a separate, non-interactive
// material underneath it, without reparenting the AWT view or capturing the screen.
@interface SubnoteMaterial : NSVisualEffectView
@end
@implementation SubnoteMaterial
- (NSView *)hitTest:(NSPoint)p { return nil; }
@end

JNIEXPORT void JNICALL Java_Glass_installBlur(JNIEnv *env, jclass type) {
    dispatch_async(dispatch_get_main_queue(), ^{
        for(NSWindow *window in NSApp.windows) {
            if (![window.title isEqualToString:@"Subnote Portable"]) continue;
            NSView *content=window.contentView;
            if (!content.superview) continue;
            for(NSView *view in content.superview.subviews)
                if([view isKindOfClass:SubnoteMaterial.class]) return;
            SubnoteMaterial *material=[[SubnoteMaterial alloc] initWithFrame:content.frame];
            material.autoresizingMask=NSViewWidthSizable|NSViewHeightSizable;
            material.appearance=[NSAppearance appearanceNamed:NSAppearanceNameDarkAqua];
            material.material=NSVisualEffectMaterialHUDWindow;
            material.blendingMode=NSVisualEffectBlendingModeBehindWindow;
            material.state=NSVisualEffectStateActive;
            material.wantsLayer=YES;
            material.layer.cornerRadius=32;
            material.layer.masksToBounds=YES;
            window.opaque=NO;
            window.backgroundColor=NSColor.clearColor;
            [content.superview addSubview:material positioned:NSWindowBelow relativeTo:content];
            [window invalidateShadow];
            return;
        }
    });
}
