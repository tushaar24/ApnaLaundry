package com.dailyworks.apnalaundry.print

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.dailyworks.apnalaundry.core.tr
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * A printer on a USB cable (with an OTG adapter in the phone): most tag
 * printers sold in India have only that, no Bluetooth. Two kinds, two
 * languages: bill printers (EscPos) and tag / label printers (Tspl).
 */
object UsbPrinter {
    /** TSC's USB vendor id: its printers are always tag printers. */
    private const val TSC = 0x1203
    private const val PERMISSION = "com.dailyworks.apnalaundry.USB_PERMISSION"
    private const val CHUNK = 4096
    /** A printer that takes nothing for this long is off, out of paper or has its lid open. */
    private const val WAIT_MS = 15_000

    data class Device(val address: String, val name: String, val isTagPrinter: Boolean)

    private class Port(val intf: UsbInterface, val out: UsbEndpoint)

    private fun manager(context: Context): UsbManager? = context.getSystemService(UsbManager::class.java)

    /** The printers plugged into the phone now. */
    fun attached(context: Context): List<Device> =
        runCatching { manager(context)?.deviceList?.values.orEmpty() }.getOrDefault(emptyList())
            .filter { port(it) != null }
            .map { d ->
                val maker = runCatching { d.manufacturerName }.getOrNull().orEmpty().trim()
                val model = runCatching { d.productName }.getOrNull().orEmpty().trim()
                val name = listOf(maker, model).filter { it.isNotEmpty() }.distinct().joinToString(" ").ifEmpty { tr("USB printer") }
                Device(address(d.vendorId, d.productId), name, isTagPrinter(d.vendorId, name))
            }.distinctBy { it.address }

    /** The same printer keeps this when it's plugged in again. */
    fun address(vendorId: Int, productId: Int): String = "usb:%04x:%04x".format(java.util.Locale.ROOT, vendorId, productId)

    fun isUsb(address: String): Boolean = address.startsWith("usb:")

    /** Our guess of the kind; the owner can change it on the sheet. */
    fun isTagPrinter(vendorId: Int, name: String): Boolean =
        vendorId == TSC || Regex("""\btsc\b|label|barcode|\bte2\d\d|\bttp|\btdp|\blp ?4""", RegexOption.IGNORE_CASE).containsMatchIn(name)

    private fun port(d: UsbDevice): Port? {
        for (i in 0 until d.interfaceCount) {
            val intf = d.getInterface(i)
            if (intf.interfaceClass != UsbConstants.USB_CLASS_PRINTER) continue
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type == UsbConstants.USB_ENDPOINT_XFER_BULK && ep.direction == UsbConstants.USB_DIR_OUT) return Port(intf, ep)
            }
        }
        return null
    }

    /** Bill printer: [images] in order, then paper to tear at. */
    suspend fun printRoll(context: Context, address: String, images: List<Bitmap>, what: String, onProgress: (Int) -> Unit) =
        send(context, address, images.map { EscPos.INIT + EscPos.raster(it, band = 64) }, EscPos.feed(4), what, onProgress)

    /** Tag printer: each image on a tag of [wMm] × [hMm]. */
    suspend fun printTags(context: Context, address: String, images: List<Bitmap>, wMm: Int, hMm: Int, gap: Boolean, onProgress: (Int) -> Unit) =
        send(context, address, images.map { Tspl.tag(it, wMm, hMm, gap) }, ByteArray(0), "tag", onProgress)

    private suspend fun send(
        context: Context, address: String, jobs: List<ByteArray>, end: ByteArray, what: String, onProgress: (Int) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val usb = manager(context)
        val device = usb?.deviceList?.values?.firstOrNull { address(it.vendorId, it.productId) == address && port(it) != null }
            ?: throw TagPrinter.PrintError("usb_gone", tr("The printer is not connected. Check the USB cable and that the printer is on, then try again."))
        if (!usb.hasPermission(device) && !askPermission(context, usb, device)) {
            throw TagPrinter.PrintError("usb_permission", tr("The phone did not allow the printer. Tap ‘Try again’, then tap ‘OK’ when the phone asks."))
        }
        val cannotOpen = { TagPrinter.PrintError("usb_open", tr("Could not start the printer. Take out the USB cable, put it back, and try again.")) }
        val port = port(device) ?: throw cannotOpen()
        val link = runCatching { usb.openDevice(device) }.getOrNull() ?: throw cannotOpen()
        try {
            if (!link.claimInterface(port.intf, true)) throw cannotOpen()
            android.util.Log.i("UsbPrinter", "${jobs.size} ${what}s, ${jobs.sumOf { it.size }} bytes, to $address")
            withContext(Dispatchers.Main) { onProgress(0) }
            // The printer itself holds the cable back while its memory is full: no pauses needed, unlike Bluetooth.
            suspend fun write(data: ByteArray): Boolean = writeAll(data, CHUNK) { from, n ->
                ensureActive()
                link.bulkTransfer(port.out, data, from, n, WAIT_MS)
            }
            jobs.forEachIndexed { i, job ->
                if (!write(job)) throw TagPrinter.PrintError("write", TagPrinter.stoppedText(what, i, jobs.size))
                withContext(Dispatchers.Main) { onProgress(i + 1) }
            }
            if (end.isNotEmpty()) write(end)
        } finally {
            runCatching { link.releaseInterface(port.intf) }
            runCatching { link.close() }
        }
    }

    /** Everything in [data], in pieces; [send] says how much of a piece was taken (0 or less = none). */
    suspend fun writeAll(data: ByteArray, chunk: Int, send: suspend (from: Int, n: Int) -> Int): Boolean {
        var at = 0
        while (at < data.size) {
            val sent = send(at, minOf(chunk, data.size - at))
            if (sent <= 0) return false
            at += sent
        }
        return true
    }

    /** The phone's own "Allow MyLaundry to access the printer?" */
    private suspend fun askPermission(context: Context, usb: UsbManager, device: UsbDevice): Boolean = suspendCancellableCoroutine { done ->
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                runCatching { app.unregisterReceiver(this) }
                if (done.isActive) done.resume(usb.hasPermission(device))
            }
        }
        ContextCompat.registerReceiver(app, receiver, IntentFilter(PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
        done.invokeOnCancellation { runCatching { app.unregisterReceiver(receiver) } }
        // Mutable: the system writes its answer into it.
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        usb.requestPermission(device, PendingIntent.getBroadcast(app, 0, Intent(PERMISSION).setPackage(app.packageName), flags))
    }
}
