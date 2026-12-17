package com.dailyworks.apnalaundry.print

/**
 * Which nearby Bluetooth devices look like a receipt printer, for the printer list
 * (Android: print/TagPrinter.looksLikePrinter; on iPhone the list is a Bluetooth LE
 * scan, so the known printer services count too).
 */
object PrinterNames {
    private val HINTS = listOf("print", "pos", "rpp", "mtp", "thermal", "receipt", "xp-", "pt-", "mpt", "bt-58", "bt58", "58mm", "80mm")

    /**
     * BLE services cheap thermal printers write ESC/POS to (16-bit ids, or the
     * Microchip "transparent UART" one), upper case as CoreBluetooth spells them.
     */
    val PRINTER_SERVICES: List<String> = listOf("18F0", "FF00", "FFE0", "AE30", "E7810A71-73AE-499D-8C15-FAA9AEF0C3F2", "49535343-FE7D-4AE5-8FA9-9FAFD205E455")

    fun looksLikePrinter(name: String, services: Collection<String> = emptyList()): Boolean {
        if (services.any { s -> PRINTER_SERVICES.any { it.equals(s, ignoreCase = true) } }) return true
        val n = name.lowercase()
        return HINTS.any { it in n }
    }

    /** Printers first, then by name. */
    fun <T> sorted(items: List<T>, name: (T) -> String, isPrinter: (T) -> Boolean): List<T> =
        items.sortedWith(compareByDescending<T> { isPrinter(it) }.thenBy { name(it).lowercase() })
}
