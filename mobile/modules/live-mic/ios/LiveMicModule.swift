import AVFoundation
import ExpoModulesCore

public class LiveMicModule: Module {
  private let mic = LiveMicEngine()

  public func definition() -> ModuleDefinition {
    Name("LiveMic")
    Events("onChange")

    OnCreate {
      self.mic.onChange = { [weak self] reason in
        guard let self else { return }
        self.sendEvent("onChange", ["live": self.mic.live, "reason": reason])
      }
      self.mic.observe()
    }

    OnDestroy {
      let mic = self.mic
      DispatchQueue.main.async { mic.shutDown() }
    }

    Function("speaker") { () -> String? in self.mic.speaker }
    Function("level") { () -> Double in Double(self.mic.level) }
    Function("health") { () -> String in self.mic.health }

    Function("setLevels") { (gain: Double, guardLevel: Double) in
      self.mic.setLevels(gain: Float(gain), guardLevel: Float(guardLevel))
    }

    AsyncFunction("requestPermission") { (promise: Promise) in
      if #available(iOS 17.0, *) {
        AVAudioApplication.requestRecordPermission { promise.resolve($0) }
      } else {
        AVAudioSession.sharedInstance().requestRecordPermission { promise.resolve($0) }
      }
    }

    AsyncFunction("start") { (gain: Double, guardLevel: Double) -> String in
      self.mic.setLevels(gain: Float(gain), guardLevel: Float(guardLevel))
      do {
        try self.mic.start()
        return ""
      } catch {
        return (error as? LiveMicEngine.Failure)?.message ?? "Sound could not start"
      }
    }.runOnQueue(.main)

    AsyncFunction("stop") {
      if self.mic.live { self.mic.stop("") }
    }.runOnQueue(.main)
  }
}
