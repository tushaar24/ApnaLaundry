package com.dailyworks.apnalaundry.print

import com.dailyworks.apnalaundry.core.tr
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

/** Desktop (development only): no Bluetooth printers — the sheet says so, the preview still draws. */
internal actual object ThermalPrinters {
    actual val status: StateFlow<BluetoothStatus> = MutableStateFlow(BluetoothStatus.UNSUPPORTED)

    actual fun start() {}

    actual fun scan(): Flow<List<PrinterDevice>> = flowOf(emptyList())

    actual suspend fun connect(id: String, name: String): PrinterLink =
        throw PrintError("no_bluetooth", tr("Printing is not supported here."))

    actual fun openSettings() {}
}
