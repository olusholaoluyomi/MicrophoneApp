import AVFoundation

/// Built-in microphone in, Bluetooth speaker out. Everything except `level`, `health`,
/// `speaker` and `setLevels` runs on the main queue.
final class LiveMicEngine {
  struct Failure: Error {
    let message: String
  }

  /// Called on the main queue when sound stops or the speaker changes.
  var onChange: ((_ reason: String) -> Void)?

  private let session = AVAudioSession.sharedInstance()
  private let lock = NSLock() // guards core, gain and guardLevel
  private var core: OpaquePointer?
  private var gain: Float = 1
  private var guardLevel: Float = 0.6
  private var engine: AVAudioEngine?
  private var observers: [NSObjectProtocol] = []

  var live: Bool { engine != nil }

  /// Name of the connected Bluetooth speaker. nil when sound would come from the phone itself.
  var speaker: String? {
    session.currentRoute.outputs.first {
      $0.portType == .bluetoothA2DP || $0.portType == .bluetoothLE
    }?.portName
  }

  var level: Float {
    lock.withLock { core.map { mic_core_level($0) } ?? 0 }
  }

  var health: String {
    lock.withLock {
      core.map { "Echo \(mic_core_echo_ms($0)) ms, buffer \(mic_core_buffer_ms($0)) ms, gaps \(mic_core_gaps($0))" } ?? ""
    }
  }

  func setLevels(gain: Float, guardLevel: Float) {
    lock.withLock {
      self.gain = gain
      self.guardLevel = guardLevel
      if let core { mic_core_set(core, gain, guardLevel) }
    }
  }

  func observe() {
    let center = NotificationCenter.default
    func on(_ name: Notification.Name, _ run: @escaping (Notification) -> Void) {
      observers.append(center.addObserver(forName: name, object: nil, queue: .main, using: run))
    }
    on(AVAudioSession.interruptionNotification) { [weak self] note in
      let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt
      if raw == AVAudioSession.InterruptionType.began.rawValue, self?.live == true {
        self?.stop("Another app took the sound")
      }
    }
    on(AVAudioSession.routeChangeNotification) { [weak self] _ in
      guard let self else { return }
      if self.live && self.speaker == nil {
        // Never fall back to the phone's own speaker: it would howl
        self.stop("Speaker disconnected")
      } else {
        self.onChange?("")
      }
    }
    on(AVAudioSession.mediaServicesWereResetNotification) { [weak self] _ in
      if self?.live == true { self?.stop("Sound restarted. Tap again") }
    }
    on(.AVAudioEngineConfigurationChange) { [weak self] note in
      guard let self, let engine = self.engine, note.object as? AVAudioEngine === engine else { return }
      self.tearDown()
      do {
        try self.build()
      } catch {
        self.stop("Speaker changed. Tap again")
      }
    }
  }

  func shutDown() {
    observers.forEach(NotificationCenter.default.removeObserver)
    observers = []
    if live { stop("") }
  }

  func start() throws {
    if live { return }
    do {
      // A2DP keeps full speaker quality while the phone's own mic is used
      try session.setCategory(.playAndRecord, mode: .default, options: [.allowBluetoothA2DP])
      try session.setPreferredIOBufferDuration(0.01)
      try session.setActive(true)
      if let mic = session.availableInputs?.first(where: { $0.portType == .builtInMic }) {
        try session.setPreferredInput(mic)
      }
      guard speaker != nil else { throw Failure(message: "Connect your speaker") }
      try build()
    } catch {
      tearDown()
      release()
      throw error as? Failure ?? Failure(message: "Sound could not start")
    }
    onChange?("")
  }

  func stop(_ reason: String) {
    tearDown()
    release()
    onChange?(reason)
  }

  private func release() {
    try? session.setActive(false, options: .notifyOthersOnDeactivation)
    try? session.setCategory(.ambient)
  }

  private func build() throws {
    let engine = AVAudioEngine()
    let input = engine.inputNode
    let inFormat = input.outputFormat(forBus: 0)
    guard inFormat.sampleRate > 0, inFormat.channelCount > 0,
      let mono = AVAudioFormat(standardFormatWithSampleRate: inFormat.sampleRate, channels: 1),
      let core = mic_core_create(Int32(inFormat.sampleRate))
    else { throw Failure(message: "Microphone not available") }

    let sink = AVAudioSinkNode { _, frames, buffers in
      let list = UnsafeMutableAudioBufferListPointer(UnsafeMutablePointer(mutating: buffers))
      if let data = list[0].mData {
        mic_core_push(core, data.assumingMemoryBound(to: Float.self), Int32(frames))
      }
      return noErr
    }
    let source = AVAudioSourceNode(format: mono) { _, _, frames, buffers in
      let list = UnsafeMutableAudioBufferListPointer(buffers)
      if let data = list[0].mData {
        mic_core_pull(core, data.assumingMemoryBound(to: Float.self), Int32(frames))
      }
      return noErr
    }
    engine.attach(sink)
    engine.attach(source)
    engine.connect(input, to: sink, format: inFormat)
    engine.connect(source, to: engine.mainMixerNode, format: mono)

    lock.withLock {
      mic_core_set(core, gain, guardLevel)
      self.core = core
    }
    self.engine = engine
    engine.prepare()
    try engine.start()
  }

  private func tearDown() {
    engine?.stop() // returns once the audio thread is done with core
    engine = nil
    lock.withLock {
      if let core { mic_core_destroy(core) }
      core = nil
    }
  }
}
