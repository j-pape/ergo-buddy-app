import Foundation
import CoreBluetooth
import QuartzCore
import Shared

// CoreBluetooth for the ergometer and the heart rate strap: scanning, connecting, discovering and the operations on the characteristics of a Concept2 PM5, an FTMS rower
// (WaterRower) or a strap (Heart Rate Service). Kotlin (shared/src/iosMain/.../ios/IosBle.kt) asks through `IosBleBackend` and hears back through `IosBleCallbacks`;
// the logic (which characteristics, in which order, reconnecting, the parsers) is common Kotlin code. This file does no ergometer logic: it only delivers raw bytes.
// Adapted from roei-coach. NOT RUN YET: written without a Mac.
//
// Threads: CoreBluetooth runs on its own serial queue. The phone time of a message is taken as the first thing in the CoreBluetooth callback, then the result goes to the
// main thread, where Kotlin runs (like Android, where the time is taken in the binder callback and the work moves to the main thread).

private func nowNanos() -> Int64 { Int64(CACurrentMediaTime() * 1_000_000_000) }

private let baseSuffix = "-0000-1000-8000-00805f9b34fb"

/// Lower-case 128-bit text of a UUID (`2AD1` becomes `00002ad1-0000-1000-8000-00805f9b34fb`), the form that Kotlin uses.
private func normalized(_ u: CBUUID) -> String {
    let s = u.uuidString.lowercased()
    switch s.count {
    case 4: return "0000" + s + baseSuffix
    case 8: return s + baseSuffix
    default: return s
    }
}

/// The CBUUID of such text; standard 16-bit UUIDs go back to their short form, because that is how they are advertised and compared.
private func cbUUID(_ s: String) -> CBUUID {
    if s.hasPrefix("0000") && s.hasSuffix(baseSuffix) && s.count == 36 { return CBUUID(string: String(s.dropFirst(4).prefix(4))) }
    return CBUUID(string: s)
}

private func hexOf(_ d: Data) -> String { d.map { String(format: "%02x", $0) }.joined() }

private func dataOf(hex: String) -> Data? {
    var out = Data()
    var i = hex.startIndex
    while i < hex.endIndex {
        guard let j = hex.index(i, offsetBy: 2, limitedBy: hex.endIndex), let b = UInt8(hex[i..<j], radix: 16) else { return nil }
        out.append(b)
        i = j
    }
    return out
}

/// One connection: the peripheral, its characteristics after discovery and the reads that are waiting for an answer (a read answer and a notification arrive in the same callback).
private final class Link {
    let peripheral: CBPeripheral
    var characteristics: [String: CBCharacteristic] = [:]
    var pendingServices = 0
    var ready = false
    var pendingReads = Set<String>()
    init(_ p: CBPeripheral) { peripheral = p }
}

final class SwiftBleBackend: NSObject, IosBleBackend, CBCentralManagerDelegate, CBPeripheralDelegate {
    private let queue = DispatchQueue(label: "nl.ergobuddy.ble")
    // everything below is only touched on `queue`
    private var manager: CBCentralManager?
    private var callbacks: IosBleCallbacks?
    private var known: [String: CBPeripheral] = [:]
    private var links: [String: Link] = [:]

    private func toMain(_ f: @escaping (IosBleCallbacks) -> Void) {
        DispatchQueue.main.async { [weak self] in
            if let cb = self?.callbacks { f(cb) }
        }
    }

    private func address(of p: CBPeripheral) -> String { p.identifier.uuidString }

    // MARK: IosBleBackend (from Kotlin, main thread)

    func authorization() -> Int32 { Int32(CBManager.authorization.rawValue) }

    func state() -> Int32 { queue.sync { () -> Int32 in manager.map { Int32($0.state.rawValue) } ?? -1 } }

    func start(callbacks: IosBleCallbacks) {
        queue.sync {
            self.callbacks = callbacks
            // creating the manager is what asks for permission the first time (NSBluetoothAlwaysUsageDescription) and warns when Bluetooth is off
            if manager == nil { manager = CBCentralManager(delegate: self, queue: queue, options: [CBCentralManagerOptionShowPowerAlertKey: true]) }
        }
    }

    func startScan() {
        queue.sync {
            // no service filter, like the Android scan: Kotlin classifies every advertisement (service, else name), so a device that does not put its service in the
            // advertisement is still found. (Only works in the foreground; fine for pairing.) Duplicates on: the signal strength keeps updating.
            manager?.scanForPeripherals(withServices: nil, options: [CBCentralManagerScanOptionAllowDuplicatesKey: true])
        }
    }

    func stopScan() { queue.sync { manager?.stopScan() } }

    func connect(address: String) -> Bool {
        queue.sync { () -> Bool in
            guard let m = manager, m.state == .poweredOn else { return false }
            var found = known[address]
            if found == nil, let id = UUID(uuidString: address) {
                found = m.retrievePeripherals(withIdentifiers: [id]).first
                if let f = found { known[address] = f }
            }
            guard let p = found else { return false }
            links[address] = Link(p)
            p.delegate = self
            m.connect(p, options: nil)
            return true
        }
    }

    func cancel(address: String) {
        queue.sync {
            guard let link = links.removeValue(forKey: address) else { return }
            manager?.cancelPeripheralConnection(link.peripheral)
        }
    }

    func operate(address: String, kind: Int32, uuid: String, valueHex: String) -> Bool {
        queue.sync { () -> Bool in
            guard let link = links[address], link.ready, let ch = link.characteristics[uuid] else { return false }
            let p = link.peripheral
            switch kind {
            case 0:
                link.pendingReads.insert(uuid)
                p.readValue(for: ch)
                return true
            case 1:
                guard let data = dataOf(hex: valueHex) else { return false }
                p.writeValue(data, for: ch, type: .withResponse)
                return true
            case 2:
                guard ch.properties.contains(.notify) || ch.properties.contains(.indicate) else { return false }
                p.setNotifyValue(true, for: ch)
                return true
            default:
                return false
            }
        }
    }

    // MARK: CBCentralManagerDelegate (on `queue`)

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        let t = nowNanos()
        let s = Int32(central.state.rawValue)
        if central.state != .poweredOn {
            // all connections are gone when Bluetooth goes off; the Kotlin side reconnects by its own rules
            let gone = Array(links.keys)
            links.removeAll()
            for a in gone { toMain { $0.down(address: a, nanos: t, reason: 0, code: 0) } }
        }
        toMain { $0.stateChanged(state: s) }
    }

    func centralManager(_ central: CBCentralManager, didDiscover peripheral: CBPeripheral, advertisementData: [String: Any], rssi RSSI: NSNumber) {
        let a = address(of: peripheral)
        known[a] = peripheral
        let r = RSSI.intValue
        if r == 127 { return } // 127 = signal strength not available
        let name = (advertisementData[CBAdvertisementDataLocalNameKey] as? String) ?? peripheral.name
        let services = ((advertisementData[CBAdvertisementDataServiceUUIDsKey] as? [CBUUID]) ?? []).map { normalized($0) }
        toMain { $0.found(address: a, name: name, rssi: Int32(r), services: services) }
    }

    func centralManager(_ central: CBCentralManager, didConnect peripheral: CBPeripheral) {
        let a = address(of: peripheral)
        guard links[a] != nil else { return }
        toMain { $0.connected(address: a) }
        peripheral.discoverServices(nil)
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect peripheral: CBPeripheral, error: Error?) {
        let t = nowNanos()
        let a = address(of: peripheral)
        guard links.removeValue(forKey: a) != nil else { return }
        let code = Int32((error as NSError?)?.code ?? 0)
        toMain { $0.down(address: a, nanos: t, reason: 1, code: code) }
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral peripheral: CBPeripheral, error: Error?) {
        let t = nowNanos()
        let a = address(of: peripheral)
        guard links.removeValue(forKey: a) != nil else { return } // we cancelled it ourselves: nothing to report
        let code = Int32((error as NSError?)?.code ?? 0)
        toMain { $0.down(address: a, nanos: t, reason: 0, code: code) }
    }

    // MARK: CBPeripheralDelegate (on `queue`)

    private func discoveryFailed(_ a: String, _ error: Error) {
        let t = nowNanos()
        links.removeValue(forKey: a)
        let code = Int32((error as NSError).code)
        toMain { $0.down(address: a, nanos: t, reason: 2, code: code) }
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverServices error: Error?) {
        let a = address(of: peripheral)
        guard let link = links[a] else { return }
        if let e = error { discoveryFailed(a, e); return }
        let services = peripheral.services ?? []
        link.pendingServices = services.count
        if services.isEmpty { finishDiscovery(a, link); return }
        for s in services { peripheral.discoverCharacteristics(nil, for: s) }
    }

    func peripheral(_ peripheral: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        let a = address(of: peripheral)
        guard let link = links[a] else { return }
        if let e = error { discoveryFailed(a, e); return }
        for c in service.characteristics ?? [] { link.characteristics[normalized(c.uuid)] = c }
        link.pendingServices -= 1
        if link.pendingServices <= 0 { finishDiscovery(a, link) }
    }

    private func finishDiscovery(_ a: String, _ link: Link) {
        if link.ready { return }
        link.ready = true
        let chars = Array(link.characteristics.keys)
        toMain { $0.ready(address: a, characteristics: chars) }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateValueFor characteristic: CBCharacteristic, error: Error?) {
        let t = nowNanos() // the phone time of this message: as early as possible
        let a = address(of: peripheral)
        guard let link = links[a] else { return }
        let u = normalized(characteristic.uuid)
        let hex = hexOf(characteristic.value ?? Data())
        if link.pendingReads.remove(u) != nil {
            let ok = error == nil
            let code = Int32((error as NSError?)?.code ?? 0)
            toMain { cb in
                if ok { cb.value(address: a, uuid: u, valueHex: hex, nanos: t, isRead: true) }
                cb.opDone(address: a, kind: 0, uuid: u, success: ok, code: code)
            }
        } else if error == nil {
            toMain { $0.value(address: a, uuid: u, valueHex: hex, nanos: t, isRead: false) }
        }
    }

    func peripheral(_ peripheral: CBPeripheral, didWriteValueFor characteristic: CBCharacteristic, error: Error?) {
        let a = address(of: peripheral)
        let u = normalized(characteristic.uuid)
        let ok = error == nil
        let code = Int32((error as NSError?)?.code ?? 0)
        toMain { $0.opDone(address: a, kind: 1, uuid: u, success: ok, code: code) }
    }

    func peripheral(_ peripheral: CBPeripheral, didUpdateNotificationStateFor characteristic: CBCharacteristic, error: Error?) {
        let a = address(of: peripheral)
        let u = normalized(characteristic.uuid)
        let ok = error == nil && characteristic.isNotifying
        let code = Int32((error as NSError?)?.code ?? 0)
        toMain { $0.opDone(address: a, kind: 2, uuid: u, success: ok, code: code) }
    }
}
