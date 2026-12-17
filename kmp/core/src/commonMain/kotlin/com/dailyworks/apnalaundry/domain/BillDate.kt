package com.dailyworks.apnalaundry.domain

/**
 * The date a bill carries. An order entered after the fact — its pickup set to an
 * earlier day — is billed on that day, so a shop that writes up yesterday's clothes
 * this morning gets yesterday's bill (A and D Laundry, Vishal's report 14 Dec 2026).
 *
 * Kept in its own field (Order.billDate, "" = the day the order was made) rather than
 * by moving Order.createdOn: createdOn is "the day the order was made", which the
 * serial-number run (Selectors.nextSerial) and "orders taken today" read.
 * Dates are ISO yyyy-MM-dd, so they compare as text. Port twin: web/src/domain/billDate.ts.
 */
object BillDate {
    private val ISO = Regex("""\d{4}-\d{2}-\d{2}""")

    /** Order.billDate for an order made on [madeOn] with this pickup: the pickup day when it is earlier, else "". */
    fun of(pickupDate: String, madeOn: String): String =
        if (ISO.matches(pickupDate) && ISO.matches(madeOn) && pickupDate < madeOn) pickupDate else ""

    /** An edit: follows a changed pickup day; an unchanged pickup keeps the bill's date. */
    fun forEdit(billDate: String, createdOn: String, oldPickup: String, newPickup: String): String =
        if (newPickup == oldPickup) billDate else of(newPickup, createdOn)

    /** The day printed on [o]'s bill. */
    fun shown(o: Order): String = o.billDate.ifBlank { o.createdOn }
}
