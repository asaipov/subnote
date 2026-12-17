import AppKit
import SwiftUI
import Translation

func reply(_ result:String, failed:Bool = false) {
    var bytes = try! JSONEncoder().encode([failed ? "error":"result":result])
    bytes.append(10)
    FileHandle.standardOutput.write(bytes)
}

@MainActor final class Translator: ObservableObject {
    @Published var config:TranslationSession.Configuration?
    var source = ""
    var panel:NSPanel?
    func receive(_ text:String){
        source = text
        Task {
            let from = Locale.Language(identifier:"en"), to = Locale.Language(identifier:"ru")
            let status = await LanguageAvailability().status(from:from,to:to)
            if status == .unsupported { reply("Перевод macOS недоступен",failed:true); return }
            if status != .installed {
                panel?.ignoresMouseEvents=false; panel?.alphaValue=1; panel?.center(); panel?.makeKeyAndOrderFront(nil)
                NSApp.activate(ignoringOtherApps:true)
            }
            if config == nil {config = .init(source:from,target:to)}
            else { config?.invalidate() }
        }
    }
    func translate(_ session:TranslationSession) async {
        defer { panel?.alphaValue=0; panel?.ignoresMouseEvents=true }
        do { reply(try await session.translate(source).targetText) }
        catch { reply("Проверьте языки EN и RU в macOS",failed:true) }
    }
}
struct TranslationHost:View {
    @ObservedObject var model:Translator
    var body:some View {
        Text("Subnote · Английский → Русский").padding()
            .translationTask(model.config) { session in await model.translate(session) }
    }
}

@main struct Bridge {
    @MainActor static func main() {
        if CommandLine.arguments.last == "player" {
            while let line=readLine() {
                guard line=="media" else {reply("Неизвестная команда",failed:true);continue}
                guard SystemPlayback.toggle() else {
                    reply("Разрешите Subnote управлять компьютером в разделе «Универсальный доступ» macOS.",failed:true)
                    continue
                }
                reply("media")
            }
            return
        }
        let app=NSApplication.shared
        app.setActivationPolicy(.accessory)
        let model=Translator()
        let panel=NSPanel(contentRect:NSRect(x:0,y:0,width:400,height:120),styleMask:[.titled],backing:.buffered,defer:false)
        model.panel=panel
        panel.title="Subnote"
        panel.contentView=NSHostingView(rootView:TranslationHost(model:model))
        // Attach the view once. Show the panel only if macOS needs a language download.
        panel.alphaValue=0
        panel.ignoresMouseEvents=true
        panel.orderFrontRegardless()
        DispatchQueue.global().async {
            while let line=readLine() {
                guard let text=try? JSONDecoder().decode(String.self,from:Data(line.utf8)) else {reply("Invalid text",failed:true);continue}
                DispatchQueue.main.async { model.receive(text) }
            }
            DispatchQueue.main.async { app.terminate(nil) }
        }
        withExtendedLifetime(model){app.run()}
    }
}
