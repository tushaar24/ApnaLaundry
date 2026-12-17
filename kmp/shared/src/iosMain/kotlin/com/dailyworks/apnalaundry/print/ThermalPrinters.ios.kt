package com.dailyworks.apnalaundry.print

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.tr
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCSignatureOverride
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import platform.CoreBluetooth.CBAdvertisementDataLocalNameKey
import platform.CoreBluetooth.CBAdvertisementDataServiceUUIDsKey
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCentralManagerScanOptionAllowDuplicatesKey
import platform.CoreBluetooth.CBCharacteristic
import platform.CoreBluetooth.CBCharacteristicWriteWithResponse
import platform.CoreBluetooth.CBCharacteristicWriteWithoutResponse
import platform.CoreBluetooth.CBManager
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerAuthorizationDenied
import platform.CoreBluetooth.CBManagerAuthorizationNotDetermined
import platform.CoreBluetooth.CBManagerAuthorizationRestricted
import platform.CoreBluetooth.CBManagerStatePoweredOff
import platform.CoreBluetooth.CBManagerStatePoweredOn
import platform.CoreBluetooth.CBManagerStateUnauthorized
import platform.CoreBluetooth.CBManagerStateUnsupported
import platform.CoreBluetooth.CBPeripheral
import platform.CoreBluetooth.CBPeripheralDelegateProtocol
import platform.CoreBluetooth.CBService
import platform.CoreBluetooth.CBUUID
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSNumber
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.darwin.NSObject

/**
 * iPhone: Bluetooth Low Energy printers through CoreBluetooth. An iPhone app can't
 * open classic Bluetooth serial (SPP) the way the Android app does, so this finds
 * printers by a BLE scan (no pairing in Settings), connects, looks for the
 * characteristic the printer takes ESC/POS on and writes to it in packets.
 * Everything — the manager's queue, the delegates, these calls — is on the main thread.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal actual object ThermalPrinters {
    private val _status = MutableStateFlow(BluetoothStatus.CHECKING)
    actual val status: StateFlow<BluetoothStatus> = _status

    private var manager: CBCentralManager? = null
    // CBCentralManager.delegate is weak: this keeps it alive.
    private val centralDelegate = CentralDelegate()

    /** Every printer-ish peripheral seen this run, by identifier (a strong reference: CoreBluetooth drops unreferenced ones). */
    private val peripherals = HashMap<String, CBPeripheral>()
    private val devices = LinkedHashMap<String, PrinterDevice>()
    private val found = MutableStateFlow<List<PrinterDevice>>(emptyList())
    private var scanners = 0
    private val connections = HashMap<String, Connection>()

    init {
        _status.value = when (CBManager.authorization) {
            CBManagerAuthorizationNotDetermined -> BluetoothStatus.NOT_ASKED
            CBManagerAuthorizationDenied, CBManagerAuthorizationRestricted -> BluetoothStatus.DENIED
            else -> BluetoothStatus.CHECKING
        }
        // Allowed before: start now, so the sheet knows at once whether Bluetooth is on.
        if (CBManager.authorization == CBManagerAuthorizationAllowedAlways) start()
    }

    actual fun start() {
        if (manager != null) return
        if (_status.value == BluetoothStatus.NOT_ASKED) _status.value = BluetoothStatus.CHECKING
        // queue = null: the main queue. The system asks the owner to allow Bluetooth the first time.
        manager = CBCentralManager(delegate = centralDelegate, queue = null)
    }

    actual fun openSettings() {
        Platform.openUrl(UIApplicationOpenSettingsURLString)
    }

    // ---------------- state ----------------

    private fun onState(state: Long) {
        _status.value = when (state) {
            CBManagerStatePoweredOn -> BluetoothStatus.ON
            CBManagerStatePoweredOff -> BluetoothStatus.OFF
            CBManagerStateUnauthorized -> BluetoothStatus.DENIED
            CBManagerStateUnsupported -> BluetoothStatus.UNSUPPORTED
            else -> BluetoothStatus.CHECKING // unknown / resetting: it reports again shortly
        }
        if (state != CBManagerStatePoweredOn) {
            connections.values.toList().forEach { it.fail(lost()) }
            connections.clear()
        } else if (scanners > 0) {
            beginScan()
        }
    }

    // ---------------- scan ----------------

    actual fun scan(): Flow<List<PrinterDevice>> = callbackFlow {
        start()
        scanners++
        val job = launch {
            status.collectLatest { st ->
                if (st == BluetoothStatus.ON) {
                    beginScan()
                    found.collect { send(it) }
                } else send(emptyList())
            }
        }
        awaitClose {
            job.cancel()
            scanners--
            if (scanners == 0) endScan()
        }
    }

    private fun beginScan() {
        val m = manager ?: return
        if (m.state != CBManagerStatePoweredOn) return
        // Printers already connected to the phone (by the system or another app) don't advertise: ask for them.
        runCatching {
            m.retrieveConnectedPeripheralsWithServices(PrinterNames.PRINTER_SERVICES.map { CBUUID.UUIDWithString(it) })
                .filterIsInstance<CBPeripheral>()
                .forEach { onDiscover(it, emptyMap<Any?, Any?>()) }
        }
        // No service filter: many cheap printers advertise none, only a name.
        if (!m.isScanning()) m.scanForPeripheralsWithServices(null, mapOf<Any?, Any?>(CBCentralManagerScanOptionAllowDuplicatesKey to false))
    }

    private fun endScan() {
        val m = manager ?: return
        if (m.state == CBManagerStatePoweredOn && m.isScanning()) m.stopScan()
    }

    private fun onDiscover(p: CBPeripheral, adv: Map<Any?, *>) {
        val id = p.identifier.UUIDString
        val advName = adv[CBAdvertisementDataLocalNameKey] as? String
        val services = (adv[CBAdvertisementDataServiceUUIDsKey] as? List<*>).orEmpty().mapNotNull { (it as? CBUUID)?.UUIDString }
        val name = (p.name ?: advName).orEmpty().trim()
        val printer = PrinterNames.looksLikePrinter(name, services)
        // Unnamed BLE devices (watches, beacons, earbuds…) are noise — unless they offer a printer service.
        if (name.isEmpty() && !printer) return
        peripherals[id] = p
        val dev = PrinterDevice(id, name.ifEmpty { "Printer ${id.take(4)}" }, printer)
        if (devices[id] == dev) return
        devices[id] = dev
        found.value = PrinterNames.sorted(devices.values.toList(), { it.name }, { it.isPrinter })
    }

    // ---------------- connect ----------------

    private fun notFound() = PrintError("connect", tr("Printer not found. Tap ‘Change’ and choose it again."))
    private fun couldNot(name: String) =
        PrintError("connect", tr("Could not connect to {printer}. Switch the printer on, keep it near the phone, and try again.", "printer" to name))
    private fun lost() = PrintError("write", tr("Printing stopped. Check the printer is on and has paper, then try again."))

    private val UUID_RE = Regex("^[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}$")

    actual suspend fun connect(id: String, name: String): PrinterLink = withContext(Dispatchers.Main) {
        start()
        val st = withTimeoutOrNull(4_000) { status.first { it != BluetoothStatus.CHECKING } } ?: status.value
        when (st) {
            BluetoothStatus.UNSUPPORTED -> throw PrintError("no_bluetooth", tr("This phone has no Bluetooth."))
            BluetoothStatus.DENIED, BluetoothStatus.NOT_ASKED -> throw PrintError("permission", tr("Bluetooth is not allowed for this app."))
            BluetoothStatus.ON -> Unit
            else -> throw PrintError("bluetooth_off", tr("Bluetooth is off. Turn it on and try again."))
        }
        val m = manager ?: throw notFound()
        if (!UUID_RE.matches(id)) throw notFound()

        // Known this run, or known to the system from before (no scan needed), or found by a short scan.
        var p: CBPeripheral? = peripherals[id]
            ?: m.retrievePeripheralsWithIdentifiers(listOf(NSUUID(uUIDString = id))).filterIsInstance<CBPeripheral>().firstOrNull()
        if (p == null) p = findByScan(id)
        val peripheral = p ?: throw notFound()
        peripherals[id] = peripheral

        connections.remove(id)?.fail(couldNot(name))
        val conn = Connection(id, peripheral)
        connections[id] = conn
        try {
            withTimeout(15_000) {
                conn.connected = CompletableDeferred()
                m.connectPeripheral(peripheral, null)
                conn.connected!!.await()
                peripheral.delegate = conn
                conn.step = CompletableDeferred()
                peripheral.discoverServices(null)
                conn.step!!.await()
                for (svc in peripheral.services.orEmpty().filterIsInstance<CBService>()) {
                    if (shortId(svc.UUID) in SKIP_SERVICES) continue
                    conn.step = CompletableDeferred()
                    peripheral.discoverCharacteristics(null, svc)
                    conn.step!!.await()
                }
            }
            val (ch, type) = pickCharacteristic(peripheral)
                ?: throw PrintError("unsupported_printer", tr("{printer} can't be used for printing. Choose your printer from the list.", "printer" to name))
            BleLink(m, conn, ch, type)
        } catch (e: TimeoutCancellationException) {
            drop(m, conn)
            throw couldNot(name)
        } catch (e: CancellationException) {
            drop(m, conn)
            throw e
        } catch (e: PrintError) {
            drop(m, conn)
            throw if (e.reason == "unsupported_printer") e else couldNot(name)
        } catch (e: Throwable) {
            drop(m, conn)
            throw couldNot(name)
        }
    }

    private fun drop(m: CBCentralManager, conn: Connection) {
        conn.gone = true
        if (connections[conn.id] === conn) connections.remove(conn.id)
        runCatching { m.cancelPeripheralConnection(conn.p) }
    }

    /** A printer chosen earlier that the system no longer knows: scan for it a few seconds. */
    private suspend fun findByScan(id: String): CBPeripheral? {
        scanners++
        try {
            beginScan()
            withTimeoutOrNull(8_000) { found.first { list -> list.any { it.id == id } } }
        } finally {
            scanners--
            if (scanners == 0) endScan()
        }
        return peripherals[id]
    }

    // ---------------- which characteristic ----------------

    /** Write characteristics of the common printer services, best first. */
    private val PREFERRED_CHARS = listOf(
        "2AF1", // service 18F0
        "49535343-8841-43F4-A8D4-ECBE34729BB3", // Microchip transparent UART
        "BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F", // service E7810A71-…
        "FF02", // service FF00
        "FFE1", // service FFE0
        "AE01", // service AE30
    )

    /** Standard services that never take print data (GAP, GATT, device info, battery, DFU…). */
    private val SKIP_SERVICES = setOf("1800", "1801", "180A", "180F", "FE59", "1805", "1804")

    private fun shortId(u: CBUUID): String = u.UUIDString.uppercase()

    private const val PROP_WRITE_NO_RESPONSE = 0x04uL
    private const val PROP_WRITE = 0x08uL

    private fun pickCharacteristic(p: CBPeripheral): Pair<CBCharacteristic, Long>? {
        val all = p.services.orEmpty().filterIsInstance<CBService>().flatMap { s ->
            s.characteristics.orEmpty().filterIsInstance<CBCharacteristic>().map { s to it }
        }.filter { (_, c) -> (c.properties and (PROP_WRITE or PROP_WRITE_NO_RESPONSE)) != 0uL }
        val best = PREFERRED_CHARS.firstNotNullOfOrNull { want -> all.firstOrNull { shortId(it.second.UUID) == want } }
            ?: all.firstOrNull { (s, _) -> PrinterNames.PRINTER_SERVICES.any { it == shortId(s.UUID) } }
            ?: all.firstOrNull { (s, _) -> shortId(s.UUID) !in SKIP_SERVICES }
            ?: return null
        val c = best.second
        // Without response is many times faster; the printer's pace is kept by canSendWriteWithoutResponse
        // and the pauses between image bands (TagPrinter).
        val type = if ((c.properties and PROP_WRITE_NO_RESPONSE) != 0uL) CBCharacteristicWriteWithoutResponse else CBCharacteristicWriteWithResponse
        return c to type
    }

    // ---------------- the link ----------------

    private class BleLink(val m: CBCentralManager, val conn: Connection, val ch: CBCharacteristic, val type: Long) : PrinterLink {
        private val chunk: Int = runCatching { conn.p.maximumWriteValueLengthForType(type).toInt() }.getOrDefault(20).coerceIn(20, 180)

        override suspend fun write(bytes: ByteArray) = withContext(Dispatchers.Main) {
            var off = 0
            while (off < bytes.size) {
                if (conn.gone) throw lost()
                val n = minOf(chunk, bytes.size - off)
                val data = bytes.toNSData(off, n)
                if (type == CBCharacteristicWriteWithoutResponse) {
                    if (!conn.p.canSendWriteWithoutResponse) {
                        val ready = CompletableDeferred<Unit>()
                        conn.ready = ready
                        // Some iOS versions never say "ready": after a moment, carry on anyway.
                        if (withTimeoutOrNull(1_000) { ready.await() } == null) delay(20)
                        conn.ready = null
                        if (conn.gone) throw lost()
                    }
                    conn.p.writeValue(data, ch, type)
                } else {
                    val done = CompletableDeferred<Unit>()
                    conn.write = done
                    conn.p.writeValue(data, ch, type)
                    withTimeoutOrNull(5_000) { done.await() } ?: throw lost()
                    conn.write = null
                }
                off += n
            }
        }

        override fun close() {
            drop(m, conn)
        }
    }

    private fun ByteArray.toNSData(off: Int, len: Int): NSData =
        usePinned { NSData.create(bytes = it.addressOf(off), length = len.toULong()) }

    /** One connection's pending steps; also the peripheral's delegate (CBPeripheral.delegate is weak — [connections] holds it). */
    private class Connection(val id: String, val p: CBPeripheral) : NSObject(), CBPeripheralDelegateProtocol {
        var connected: CompletableDeferred<Unit>? = null
        var step: CompletableDeferred<Unit>? = null
        var write: CompletableDeferred<Unit>? = null
        var ready: CompletableDeferred<Unit>? = null
        var gone = false

        fun fail(e: Throwable) {
            gone = true
            listOfNotNull(connected, step, write, ready).forEach { it.completeExceptionally(e) }
        }

        private fun finish(d: CompletableDeferred<Unit>?, error: NSError?) {
            if (d == null) return
            if (error == null) d.complete(Unit) else d.completeExceptionally(PrintError("write", error.localizedDescription))
        }

        override fun peripheral(peripheral: CBPeripheral, didDiscoverServices: NSError?) = finish(step, didDiscoverServices)

        @ObjCSignatureOverride
        override fun peripheral(peripheral: CBPeripheral, didDiscoverCharacteristicsForService: CBService, error: NSError?) = finish(step, error)

        @ObjCSignatureOverride
        override fun peripheral(peripheral: CBPeripheral, didWriteValueForCharacteristic: CBCharacteristic, error: NSError?) = finish(write, error)

        override fun peripheralIsReadyToSendWriteWithoutResponse(peripheral: CBPeripheral) {
            ready?.complete(Unit)
        }
    }

    private class CentralDelegate : NSObject(), CBCentralManagerDelegateProtocol {
        override fun centralManagerDidUpdateState(central: CBCentralManager) = onState(central.state)

        override fun centralManager(central: CBCentralManager, didDiscoverPeripheral: CBPeripheral, advertisementData: Map<Any?, *>, RSSI: NSNumber) =
            onDiscover(didDiscoverPeripheral, advertisementData)

        override fun centralManager(central: CBCentralManager, didConnectPeripheral: CBPeripheral) {
            connections[didConnectPeripheral.identifier.UUIDString]?.connected?.complete(Unit)
        }

        @ObjCSignatureOverride
        override fun centralManager(central: CBCentralManager, didFailToConnectPeripheral: CBPeripheral, error: NSError?) {
            connections[didFailToConnectPeripheral.identifier.UUIDString]?.fail(PrintError("connect", error?.localizedDescription ?: "connect failed"))
        }

        @ObjCSignatureOverride
        override fun centralManager(central: CBCentralManager, didDisconnectPeripheral: CBPeripheral, error: NSError?) {
            val id = didDisconnectPeripheral.identifier.UUIDString
            val conn = connections[id] ?: return
            // A late "disconnected" from the last print must not break a new connection still being made.
            if (conn.connected?.isCompleted != true) return
            connections.remove(id)
            conn.fail(lost())
        }
    }
}
