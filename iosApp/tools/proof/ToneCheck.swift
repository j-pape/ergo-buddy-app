import AVFAudio
import Foundation

// Opens the .caf clips in a folder the way the app does (AVAudioFile, processing format, one buffer) and checks that every clip decodes to the expected
// length and pitch. Built for the simulator and started with `xcrun simctl spawn`, so the decoder is the one of iOS.
// usage: ToneCheck <folder> <name>=<seconds>@<hertz> ...

func fail(_ message: String) -> Never { print("FAIL: \(message)"); exit(1) }

let args = CommandLine.arguments
guard args.count >= 3 else { fail("usage: ToneCheck <folder> <name>=<seconds>@<hertz> ...") }
for spec in args[2...] {
    let parts = spec.split(whereSeparator: { "=@".contains($0) }).map(String.init)
    guard parts.count == 3, let seconds = Double(parts[1]), let hertz = Double(parts[2]) else { fail("bad spec \(spec)") }
    let url = URL(fileURLWithPath: args[1] + "/" + parts[0] + ".caf")
    guard let file = try? AVAudioFile(forReading: url) else { fail("\(parts[0]).caf cannot be opened") }
    let format = file.processingFormat
    guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(file.length)) else { fail("no buffer") }
    do { try file.read(into: buffer) } catch { fail("\(parts[0]).caf cannot be decoded: \(error)") }
    let rate = format.sampleRate
    let frames = Int(buffer.frameLength)
    let expected = seconds * rate
    guard abs(Double(frames) - expected) < rate * 0.03 else { fail("\(parts[0]).caf has \(frames) frames, expected about \(Int(expected))") }
    guard let samples = buffer.floatChannelData?[0] else { fail("no float data") }
    // pitch from the zero crossings of the middle part (the first and last 50 ms are cut off against codec edges)
    let from = Int(rate * 0.05), to = frames - Int(rate * 0.05)
    var crossings = 0
    var energy = 0.0
    for i in from..<to {
        energy += Double(samples[i] * samples[i])
        if samples[i - 1] < 0 && samples[i] >= 0 { crossings += 1 }
    }
    let measured = Double(crossings) / (Double(to - from) / rate)
    let rms = (energy / Double(to - from)).squareRoot()
    guard rms > 0.05 else { fail("\(parts[0]).caf is silent (rms \(rms))") }
    guard abs(measured - hertz) < hertz * 0.03 else { fail("\(parts[0]).caf has pitch \(measured) Hz, expected \(hertz)") }
    print("ok \(parts[0]).caf: \(frames) frames at \(Int(rate)) Hz, \(Int(measured)) Hz, rms \(String(format: "%.2f", rms))")
}
