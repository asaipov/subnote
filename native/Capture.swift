import AppKit
import AVFoundation
import CoreAudio
import Synchronization

// Enumerate audio clients only. Selection never falls back to global recording.
struct AudioClient {
    let object: AudioObjectID
    let pid: pid_t
    let bundle: String
    static func clients() -> [AudioClient] {
        let root = AudioObjectID(kAudioObjectSystemObject)
        func address(_ selector: AudioObjectPropertySelector) -> AudioObjectPropertyAddress {
            AudioObjectPropertyAddress(mSelector:selector, mScope:kAudioObjectPropertyScopeGlobal,
                                       mElement:kAudioObjectPropertyElementMain)
        }
        var a = address(kAudioHardwarePropertyProcessObjectList)
        var size: UInt32 = 0
        guard AudioObjectGetPropertyDataSize(root,&a,0,nil,&size)==noErr, size>0 else { return [] }
        var list = [AudioObjectID](repeating:0,count:Int(size)/4)
        guard AudioObjectGetPropertyData(root,&a,0,nil,&size,&list)==noErr else { return [] }
        return list.compactMap { object in
            var p = address(kAudioProcessPropertyPID)
            var pid: pid_t = 0, bytes = UInt32(MemoryLayout<pid_t>.size)
            guard AudioObjectGetPropertyData(object,&p,0,nil,&bytes,&pid)==noErr, pid>0 else { return nil }
            var b = address(kAudioProcessPropertyBundleID)
            var value: Unmanaged<CFString>?
            bytes = UInt32(MemoryLayout.size(ofValue:value))
            let status = AudioObjectGetPropertyData(object,&b,0,nil,&bytes,&value)
            let bundle = status == noErr ? (value?.takeRetainedValue() as String? ?? "") : ""
            return AudioClient(object:object,pid:pid,bundle:bundle)
        }
    }
    var own: Bool { pid == getppid() || pid == getpid() || bundle.hasPrefix("local.subnote.") }
}

struct PlayerSoundError: LocalizedError {
    let step: String
    let code: OSStatus
    var errorDescription: String? {
        "Не удалось получить звук (\(step), код \(code)). Проверьте доступ к системному аудио, включите видео и повторите."
    }
}

// One real-time producer, one consumer. The callback never blocks, creates
// speech objects, or holds onto memory owned by the Core Audio driver.
final class MonoQueue: @unchecked Sendable {
    private let samples: UnsafeMutablePointer<Float>
    private let capacity: Int
    let lost = Atomic<Int>(0)
    private let head = Atomic<Int>(0)
    private let tail = Atomic<Int>(0)
    init(capacity: Int = 131072) {
        self.capacity = capacity
        samples = .allocate(capacity: capacity)
        samples.initialize(repeating:0, count:capacity)
    }
    deinit { samples.deinitialize(count:capacity); samples.deallocate() }

    func write(_ source: UnsafePointer<Float>, count: Int) {
        let start = head.load(ordering:.relaxed)
        let available = capacity - (start - tail.load(ordering:.acquiring))
        guard count > 0 else { return }
        guard count <= available && lost.load(ordering:.acquiring)==0 else {
            lost.wrappingAdd(count,ordering:.releasing)
            return
        }
        let offset = start % capacity
        let first = min(count, capacity - offset)
        (samples + offset).update(from:source,count:first)
        if count > first { samples.update(from:source + first,count:count - first) }
        head.store(start + count,ordering:.releasing)
    }

    func takeLoss() -> Int {
        guard lost.load(ordering:.acquiring)>0,
              head.load(ordering:.acquiring)==tail.load(ordering:.relaxed) else {return 0}
        return lost.exchange(0,ordering:.acquiringAndReleasing)
    }

    func read(format:AVAudioFormat) -> AVAudioPCMBuffer? {
        let start = tail.load(ordering:.relaxed)
        let count = head.load(ordering:.acquiring) - start
        guard count > 0,
              let pcm = AVAudioPCMBuffer(pcmFormat:format,frameCapacity:AVAudioFrameCount(count)),
              let destination = pcm.floatChannelData?[0] else { return nil }
        let offset = start % capacity
        let first = min(count, capacity - offset)
        destination.update(from:samples + offset,count:first)
        if count > first { (destination + first).update(from:samples,count:count - first) }
        pcm.frameLength = AVAudioFrameCount(count)
        tail.store(start + count,ordering:.releasing)
        return pcm
    }
}

@MainActor
final class PlayerAudio {
    private var tap = AudioObjectID(kAudioObjectUnknown)
    private var device = AudioObjectID(kAudioObjectUnknown)
    private var callback: AudioDeviceIOProcID?
    private var reader: Task<Void,Never>?
    private(set) var lastFrame = ContinuousClock.now

    func start(deliver:@escaping (AVAudioPCMBuffer) -> Void, gap:@escaping (Int) -> Void) throws {
        let clients = AudioClient.clients()
        let desc: CATapDescription
        if let source=ProcessInfo.processInfo.environment["SUBNOTE_CAPTURE_BUNDLE"], !source.isEmpty {
            let appPids = Set(NSRunningApplication.runningApplications(withBundleIdentifier:source).map { $0.processIdentifier })
            let ids = clients.filter {
                !$0.own && ($0.bundle == source || appPids.contains($0.pid) || $0.bundle.hasPrefix(source+".helper"))
            }.map { $0.object }
            guard !ids.isEmpty else { throw PlayerSoundError(step:"источник звука не найден, включите воспроизведение в выбранном приложении",code:-2) }
            desc = CATapDescription(monoMixdownOfProcesses:ids)
        } else {
            desc = CATapDescription(monoGlobalTapButExcludeProcesses:clients.filter { $0.own }.map { $0.object })
        }
        desc.name = "Subnote Audio"
        desc.isPrivate = true
        desc.muteBehavior = .unmuted
        desc.uuid = UUID()
        func check(_ status:OSStatus,_ step:String) throws {
            if status != noErr { throw PlayerSoundError(step:step,code:status) }
        }
        do {
            try check(AudioHardwareCreateProcessTap(desc,&tap),"доступ к аудио")
            guard tap != kAudioObjectUnknown else {
                throw PlayerSoundError(step:"создание аудиопотока",code:kAudioHardwareBadObjectError)
            }
            var key = AudioObjectPropertyAddress(mSelector:kAudioTapPropertyFormat,mScope:kAudioObjectPropertyScopeGlobal,mElement:kAudioObjectPropertyElementMain)
            var asbd = AudioStreamBasicDescription()
            var size = UInt32(MemoryLayout.size(ofValue:asbd))
            try check(AudioObjectGetPropertyData(tap,&key,0,nil,&size,&asbd),"формат")
            guard asbd.mFormatID == kAudioFormatLinearPCM,
                  asbd.mFormatFlags & kAudioFormatFlagIsFloat != 0, asbd.mBitsPerChannel == 32,
                  asbd.mChannelsPerFrame == 1, asbd.mSampleRate > 0,
                  let format = AVAudioFormat(standardFormatWithSampleRate:asbd.mSampleRate,channels:1) else {
                throw PlayerSoundError(step:"Неподдерживаемый формат аудио. Выберите встроенные динамики и повторите.",code:-1)
            }
            let subTap: [String:Any] = [
                kAudioSubTapUIDKey:desc.uuid.uuidString, kAudioSubTapDriftCompensationKey:true
            ]
            let specification: [String:Any] = [
                kAudioAggregateDeviceNameKey:"Subnote Audio",
                kAudioAggregateDeviceUIDKey:"local.subnote.portable." + UUID().uuidString,
                kAudioAggregateDeviceIsPrivateKey:true,
                kAudioAggregateDeviceTapAutoStartKey:true,
                kAudioAggregateDeviceTapListKey:[subTap]
            ]
            try check(AudioHardwareCreateAggregateDevice(specification as CFDictionary,&device),"аудиоустройство")
            let ring = MonoQueue()
            try check(AudioDeviceCreateIOProcIDWithBlock(&callback,device,nil,Self.inputBlock(ring)),"поток")
            guard let callback else { throw PlayerSoundError(step:"Не удалось запустить аудиопоток.",code:-1) }
            try check(AudioDeviceStart(device,callback),"запуск")
            lastFrame = .now
            reader = Task {
                while !Task.isCancelled {
                    try? await Task.sleep(nanoseconds:10_000_000)
                    if Task.isCancelled { break }
                    if let pcm = ring.read(format:format) { lastFrame = .now; deliver(pcm) }
                    let lost = ring.takeLoss()
                    if lost > 0 { gap(max(1,Int((Double(lost)*16000/format.sampleRate).rounded()))) }
                }
            }
        } catch {
            stop()
            throw error
        }
    }

    nonisolated private static func inputBlock(_ ring:MonoQueue) -> AudioDeviceIOBlock {
        { _,input,_,_,_ in
            guard input.pointee.mNumberBuffers > 0 else { return }
            let buffer = input.pointee.mBuffers
            guard buffer.mNumberChannels == 1, let data = buffer.mData else { return }
            ring.write(data.assumingMemoryBound(to:Float.self),count:Int(buffer.mDataByteSize)/MemoryLayout<Float>.size)
        }
    }

    func stop() {
        reader?.cancel()
        reader = nil
        if let callback, device != 0 {
            AudioDeviceStop(device,callback)
            AudioDeviceDestroyIOProcID(device,callback)
        }
        callback = nil
        if device != 0 { AudioHardwareDestroyAggregateDevice(device); device = 0 }
        if tap != 0 { AudioHardwareDestroyProcessTap(tap); tap = 0 }
    }
}


@main struct Capture {
    static func fail(_ message: String) -> Never {
        FileHandle.standardError.write(Data(("SUBNOTE_AUDIO " + message + "\n").utf8))
        exit(1)
    }
    @MainActor static func main() async {
        if CommandLine.arguments.contains("--list-apps") {
            let apps = NSWorkspace.shared.runningApplications.filter {
                $0.activationPolicy == .regular && $0.processIdentifier != getppid()
            }.compactMap { $0.bundleIdentifier }
            let audio = AudioClient.clients().filter { !$0.own && !$0.bundle.isEmpty }.map { $0.bundle }
            for id in Set(apps+audio).sorted() {
                guard !id.contains("\n") && !id.contains("\t") else { continue }
                let name = NSRunningApplication.runningApplications(withBundleIdentifier:id).first?.localizedName ?? id
                print(id+"\t"+name.replacingOccurrences(of:"\n",with:" "))
            }
            return
        }
        let tap = PlayerAudio()
        let format = AVAudioFormat(standardFormatWithSampleRate:16000,channels:1)!
        var converter:AVAudioConverter?
        let framed = ProcessInfo.processInfo.environment["SUBNOTE_PCM_V1"] == "1"
        func header(_ value:Int32) {
            var n=value.littleEndian
            withUnsafeBytes(of:&n) { FileHandle.standardOutput.write(Data($0)) }
        }
        if framed { header(0x534e5031) }
        func gap(_ lost:Int) {
            converter=nil
            if framed { header(-Int32(clamping:lost)) }
            else { FileHandle.standardError.write(Data("SUBNOTE_DROP \(lost)\n".utf8)) }
        }
        func deliver(_ pcm: AVAudioPCMBuffer) {
            if converter == nil { converter = AVAudioConverter(from:pcm.format,to:format) }
            let length = AVAudioFrameCount(Double(pcm.frameLength)*16000/pcm.format.sampleRate)+128
            guard let converter, let buffer = AVAudioPCMBuffer(pcmFormat:format,frameCapacity:length) else { fail("Не удалось преобразовать формат звука.") }
            var used=false
            var err:NSError?
            let status = converter.convert(to:buffer,error:&err) { _, flag in
                if used { flag.pointee = .noDataNow; return nil }
                used=true;flag.pointee = .haveData;return pcm
            }
            guard status != .error, let channel=buffer.floatChannelData?[0] else { fail("Ошибка преобразования системного звука.") }
            guard buffer.frameLength>0 else {return}
            if framed {header(Int32(buffer.frameLength))}
            FileHandle.standardOutput.write(Data(bytes:channel,count:Int(buffer.frameLength)*4))
        }
        defer { tap.stop() }
        // Retry transient Core Audio failures after a device switch. Silent PCM
        // is still a healthy stream. Never restart simply because a video is paused.
        var retries = 0
        while !Task.isCancelled {
            converter = nil
            do {
                try tap.start(deliver: deliver,gap:gap)
                let started = ContinuousClock.now
                while !Task.isCancelled {
                    try await Task.sleep(for:.milliseconds(500))
                    if tap.lastFrame.duration(to:.now) > .seconds(4) {
                        throw PlayerSoundError(step:"нет аудиокадров",code:kAudioHardwareBadDeviceError)
                    }
                    if started.duration(to:.now) > .seconds(15) { retries = 0 }
                }
            } catch let error as PlayerSoundError {
                tap.stop()
                guard retries < 2, [kAudioHardwareBadObjectError,kAudioHardwareBadDeviceError].contains(error.code) else {
                    fail(error.localizedDescription)
                }
                if framed {gap(0)}
                retries += 1
                try? await Task.sleep(for:.milliseconds(300 * retries))
            } catch is CancellationError {
                return
            } catch {
                tap.stop()
                fail(error.localizedDescription)
            }
        }
    }
}
