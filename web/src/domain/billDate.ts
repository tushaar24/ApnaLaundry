/**
 * The date a bill carries. An order entered after the fact — its pickup set to an earlier
 * day — is billed on that day (A and D Laundry, Vishal's report 14 Dec 2026). Kept in its own
 * field (Order.billDate, "" = createdOn) so createdOn stays "the day the order was made".
 * ISO yyyy-MM-dd compares as text. Port twin: app domain/BillDate.kt.
 */
const ISO = /^\d{4}-\d{2}-\d{2}$/;

/** Order.billDate for an order made on `madeOn` with this pickup: the pickup day when earlier, else "". */
export function billDateOf(pickupDate: string, madeOn: string): string {
  return ISO.test(pickupDate) && ISO.test(madeOn) && pickupDate < madeOn ? pickupDate : "";
}

/** An edit: follows a changed pickup day; an unchanged pickup keeps the bill's date. */
export function billDateForEdit(billDate: string, createdOn: string, oldPickup: string, newPickup: string): string {
  return newPickup === oldPickup ? billDate : billDateOf(newPickup, createdOn);
}
