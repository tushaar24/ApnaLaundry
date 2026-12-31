package com.dailyworks.apnalaundry.print

import com.dailyworks.apnalaundry.core.Platform
import com.dailyworks.apnalaundry.core.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A nearby Bluetooth device; [isPrinter] = it offers a printer service or is named like one. [id] = the system's id for it. */
data class PrinterDevice(val id: String, val name: String, val isPrinter: Boolean)

/** Why printing failed: [reason] for analytics, the message for the owner. */
class PrintError(val reason: String, message: String) : Exception(message)

/** Bluetooth as the print sheet sees it. */
enum class BluetoothStatus {
    /** Waiting for the system to say. */
    CHECKING,
    /** The app hasn't asked for Bluetooth yet ([ThermalPrinters.start] asks). */
    NOT_ASKED,
    /** The owner said no (or the phone's restrictions do): only the phone's Settings can change it. */
    DENIED,
    OFF,
    ON,
    /** No Bluetooth LE here (or no printing on this platform). */
    UNSUPPORTED,
}

/** An open connection to a printer. */
interface PrinterLink {
    /** Sends [bytes] in full (in pieces the link can carry). Throws [PrintError] when the printer is gone. */
    suspend fun write(bytes: ByteArray)
    fun close()
}

/**
 * The phone's Bluetooth printers. iOS: Bluetooth Low Energy (CoreBluetooth) —
 * iPhones can't open classic Bluetooth serial (SPP) to printers, so the printer
 * must speak BLE (most cheap 58 / 80 mm ones do, beside classic). Nothing on desktop.
 * Everything here runs on the main thread.
 */
internal expect object ThermalPrinters {
    /** Bluetooth's state, kept up to date. Doesn't ask the owner anything. */
    val status: StateFlow<BluetoothStatus>

    /** Starts Bluetooth — the first time, the system asks the owner to allow it. */
    fun start()

    /** Nearby devices with a name, printers first, growing while collected (a scan runs meanwhile). */
    fun scan(): Flow<List<PrinterDevice>>

    /** Connects to the printer [id] (as [PrinterDevice.id]). Throws [PrintError]. */
    suspend fun connect(id: String, name: String): PrinterLink

    /** The app's page in the phone's Settings (to allow Bluetooth). */
    fun openSettings()
}

/**
 * Laundry tags (and the customer's bill, print/ReceiptRender) on a Bluetooth
 * thermal printer — the 58 / 80 mm kind shops use for receipts — as ESC/POS
 * raster images. KMP port of the Android app's print/TagPrinter; the link is
 * [ThermalPrinters] (BLE on iPhone) instead of classic Bluetooth serial.
 */
object TagPrinter {
    /**
     * Prints [images] (tags, or a bill) in order on printer [id]. [what] = "tag" | "bill"
     * for the stop message. [onProgress] gets 0 once connected, then the count sent.
     * Throws [PrintError].
     */
    suspend fun printImages(
        id: String, name: String, images: List<ThermalImage>, what: String = "tag",
        onProgress: (Int) -> Unit,
    ) {
        when (ThermalPrinters.status.value) {
            BluetoothStatus.UNSUPPORTED -> throw PrintError("no_bluetooth", tr("This phone has no Bluetooth."))
            BluetoothStatus.DENIED, BluetoothStatus.NOT_ASKED -> throw PrintError("permission", tr("Bluetooth is not allowed for this app."))
            BluetoothStatus.OFF -> throw PrintError("bluetooth_off", tr("Bluetooth is off. Turn it on and try again."))
            else -> Unit
        }
        val link = ThermalPrinters.connect(id, name)
        try {
            link.write(EscPos.INIT)
            onProgress(0)
            images.forEachIndexed { i, img ->
                currentCoroutineContext().ensureActive()
                // One complete image band (64 rows ≈ 3 KB on 58 mm paper) per write, then a pause sized to
                // the printer's speed (~16 KB/s). A bill is several times a tag: written in one go it overflows
                // a cheap printer's buffer; paused mid-band the printer drops the image and prints text garbage.
                val bands = img.rasterBands(band = 64)
                try {
                    for (b in bands) {
                        currentCoroutineContext().ensureActive()
                        link.write(b)
                        delay(b.size / 16L)
                    }
                } catch (e: PrintError) {
                    throw PrintError(
                        "write",
                        if (what == "tag" && images.size > 1) tr("Printing stopped at tag {i} of {n}. Check the printer is on and has paper, then try again.", "i" to i + 1, "n" to images.size)
                        else tr("Printing stopped. Check the printer is on and has paper, then try again."),
                    )
                }
                delay(150) // let the page finish before the next image / the feed
                onProgress(i + 1)
            }
            link.write(EscPos.feed(4))
            delay(600) // the last bytes reach the printer before the link drops
        } catch (e: CancellationException) {
            throw e
        } catch (e: PrintError) {
            throw e
        } catch (e: Exception) {
            throw PrintError("write", tr("Printing stopped. Check the printer is on and has paper, then try again."))
        } finally {
            runCatching { link.close() }
        }
    }
}

/** The tag printer and choices, kept on this phone (not synced, kept on logout — it's the shop's hardware). */
class TagPrefs {
    @Serializable
    private data class Saved(val id: String = "", val name: String = "", val wide: Boolean = false, val perPiece: Boolean = true)

    private val json = Json { ignoreUnknownKeys = true }
    private var saved: Saved = runCatching { Platform.readFile(FILE)?.let { json.decodeFromString<Saved>(it) } }.getOrNull() ?: Saved()

    private fun save(s: Saved) {
        saved = s
        runCatching { Platform.writeFile(FILE, json.encodeToString(Saved.serializer(), s)) }
    }

    /** The printer's id (iOS: the peripheral's identifier UUID). */
    var id: String
        get() = saved.id
        set(v) = save(saved.copy(id = v))

    var name: String
        get() = saved.name
        set(v) = save(saved.copy(name = v))

    /** 3-inch (80 mm) paper; false = 2-inch (58 mm), the common one. */
    var wide: Boolean
        get() = saved.wide
        set(v) = save(saved.copy(wide = v))

    /** One tag per cloth; false = one tag for the whole order. */
    var perPiece: Boolean
        get() = saved.perPiece
        set(v) = save(saved.copy(perPiece = v))

    private companion object {
        const val FILE = "tag_printer.json"
    }
}
