import AppKit
import ApplicationServices

enum SystemPlayback {
    static func key(down:Bool) -> CGEvent? {
        let flags = (down ? 0xA : 0xB) << 8
        return NSEvent.otherEvent(with:.systemDefined,location:.zero,
                    modifierFlags:NSEvent.ModifierFlags(rawValue:UInt(flags)),
                    timestamp:ProcessInfo.processInfo.systemUptime,windowNumber:0,
                    context:nil,subtype:8,data1:(16 << 16) | flags,data2:-1)?.cgEvent
    }
    static func toggle() -> Bool {
        guard CGPreflightPostEventAccess() || CGRequestPostEventAccess(),
              let down = key(down:true), let up = key(down:false) else { return false }
        down.post(tap:.cghidEventTap)
        up.post(tap:.cghidEventTap)
        return true
    }
}
