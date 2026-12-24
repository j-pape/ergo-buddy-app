package nl.ergobuddy.ios

/** A Bluetooth backend that does nothing but note what it is asked; the test plays CoreBluetooth by calling [IosBle] itself. */
internal class FakeBleBackend : IosBleBackend {
    var authorization = 3
    var state = 5
    var connectResult = true
    val connects = ArrayList<String>()
    val cancels = ArrayList<String>()
    val operations = ArrayList<Triple<Int, String, String>>() // kind, uuid, value
    var scanning = false
    var callbacks: IosBleCallbacks? = null

    override fun authorization(): Int = authorization
    override fun state(): Int = state
    override fun start(callbacks: IosBleCallbacks) { this.callbacks = callbacks }
    override fun startScan() { scanning = true }
    override fun stopScan() { scanning = false }
    override fun connect(address: String): Boolean { connects += address; return connectResult }
    override fun cancel(address: String) { cancels += address }
    override fun operate(address: String, kind: Int, uuid: String, valueHex: String): Boolean { operations += Triple(kind, uuid, valueHex); return true }
}
