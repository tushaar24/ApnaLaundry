import type { LedgerEntry, Order, Service } from "./models";
import { gstCalc, type GstBreakdown } from "./gst";

/**
 * Pure money maths. Port of domain/LaundryMath.kt (PRODUCT_SPEC §4, §8).
 * No storage or UI dependencies.
 */

export function clothesOf(o: Pick<Order, "lines">): number {
  return o.lines.reduce((s, l) => s + l.amt, 0);
}

/** The amount GST applies to: clothes + express + fee − discount. */
export function baseOf(o: Pick<Order, "lines" | "express" | "exAmt" | "fee" | "discount">): number {
  return Math.max(0, clothesOf(o) + (o.express ? o.exAmt : 0) + o.fee - o.discount);
}

/** What `gstOf` / `amtOf` need — the GST fields are optional so a bill payload from an older server still works. */
export type Billable = Pick<Order, "lines" | "express" | "exAmt" | "fee" | "discount">
  & Partial<Pick<Order, "gstOn" | "gstPct" | "gstMode">>;

/** The order's GST breakdown (none for orders from before GST, or with GST off). */
export function gstOf(o: Billable): GstBreakdown {
  return gstCalc(baseOf(o), { gstOn: !!o.gstOn, gstPct: o.gstPct ?? 0, gstMode: o.gstMode ?? "excl" });
}

/**
 * Order total = what the customer pays: clothes + express + fee − discount,
 * plus exclusive GST rounded to the rupee (inclusive GST is already inside).
 * Never stored separately — bills, khata, payments and earnings all call this.
 */
export function amtOf(o: Billable): number {
  return gstOf(o).total;
}

/** Express amount = round(clothes × pct / 100). */
export function expressAuto(clothesTotal: number, pct: number): number {
  return Math.round((clothesTotal * pct) / 100);
}

/**
 * Re-derives a %-based express / discount from the clothes (a fixed ₹ amount
 * stays as is). Called whenever an order's clothes change — on a pickup order
 * the % is set before the clothes are counted. `legacyExpressPct` covers older
 * express orders that never stored a % and have no amount yet.
 */
export function withPctExtras<T extends Pick<Order, "lines" | "express" | "exAmt" | "exPct" | "discount" | "discPct">>(
  o: T, legacyExpressPct: number,
): T {
  const clothes = clothesOf(o);
  let { exAmt, discount } = o;
  if (o.express && o.exPct > 0) exAmt = expressAuto(clothes, o.exPct);
  else if (o.express && o.exAmt === 0) exAmt = expressAuto(clothes, legacyExpressPct);
  if (o.discPct > 0) discount = Math.round((clothes * o.discPct) / 100);
  return { ...o, exAmt: o.express ? exAmt : 0, discount };
}

export function serviceName(id: string, services: Service[], snapshot?: string | null): string {
  const s = services.find((sv) => sv.id === id);
  if (s) return s.name;
  if (snapshot && snapshot.trim()) return snapshot;
  switch (id) {
    case "wf": return "Wash & Fold";
    case "wi": return "Wash & Iron";
    case "io": return "Iron Only";
    case "dc": return "Dry Cleaning";
    case "quick": return "Not itemised";
    default: return "Other service";
  }
}

/** Not yet delivered or cancelled — its total is in the baaki but has no `BILL` entry yet. */
export function isOpen(o: Order): boolean {
  return o.status !== "DELIVERED" && o.status !== "CANCELLED";
}

/**
 * The part of a payment that paid its own order: all of a payment before delivery, and what a payment
 * at delivery put on the bill (paid in advance once the order is moved back). Port of LaundryMath.paidOnOrder.
 */
export function paidOnOrder(e: LedgerEntry): number {
  if (e.kind !== "GOT" || e.ref == null) return 0;
  return e.tag === "PRE" ? e.amt : e.tag === "DELIVER" ? Math.min(e.cover, e.amt) : 0;
}

/**
 * Khata balance for a customer.
 * balance = Σ bills + Σ old baaki + Σ bill changes + Σ open orders − Σ payments.
 * An open order counts at its current total from the moment it is created; on
 * delivery it is replaced by its `BILL` entry. `exceptOrder` leaves one open
 * order and what was paid on it (`paidOnOrder`) out (the "old" side of a delivery).
 */
export function balance(custId: string, ledger: LedgerEntry[], orders: Order[], exceptOrder?: number): number {
  let b = 0;
  for (const e of ledger) {
    if (e.custId !== custId) continue;
    if (e.kind === "BILL" || e.kind === "OLD" || e.kind === "ADJ") {
      b += e.amt;
    } else {
      // GOT
      b -= e.amt - (exceptOrder !== undefined && e.ref === exceptOrder ? paidOnOrder(e) : 0);
    }
  }
  for (const o of orders) {
    if (o.custId === custId && o.id !== exceptOrder && isOpen(o)) b += amtOf(o);
  }
  return b;
}

/** Khata money already there when `bill` was written. Port of LaundryMath.creditBefore. */
function creditBefore(bill: LedgerEntry, ledger: LedgerEntry[], orders: Order[], ownPrepaid: boolean): number {
  const mine = ledger.filter((e) => e.custId === bill.custId);
  const before = (e: LedgerEntry) => e.date < bill.date || (e.date === bill.date && e.ts < bill.ts);
  const later = new Set(mine.filter((e) => e.kind === "BILL" && e.id !== bill.id && !before(e)).map((e) => e.ref));
  const open = new Set(orders.filter(isOpen).map((o) => o.id));
  let run = 0;
  for (const e of mine) {
    if (!before(e)) continue;
    if (e.kind !== "GOT") { run += e.amt; continue; }
    const elsewhere = e.ref != null && (e.ref === bill.ref ? !ownPrepaid : later.has(e.ref) || open.has(e.ref));
    run -= e.amt - (elsewhere ? paidOnOrder(e) : 0);
  }
  return Math.max(0, -run);
}

/** How much of `bill` was paid before the order was delivered, for its khata row. Port of LaundryMath.paidBeforeBill. */
export function paidBeforeBill(bill: LedgerEntry, ledger: LedgerEntry[], orders: Order[]): number {
  const onOrder = ledger
    .filter((e) => e.custId === bill.custId && e.ref != null && e.ref === bill.ref
      // A payment at delivery counts only when it is older than the bill: the order was delivered before and moved back.
      && (e.tag === "PRE" || e.date < bill.date || (e.date === bill.date && e.ts < bill.ts)))
    .reduce((s, e) => s + paidOnOrder(e), 0);
  return Math.min(bill.amt, Math.max(onOrder, creditBefore(bill, ledger, orders, true)));
}

/**
 * Paid toward a delivered order, as shown to the owner: `order.paid` plus khata
 * money already there at delivery. Only for showing: Earnings counts with
 * `order.paid`. Port of LaundryMath.paidShown.
 */
export function paidShown(o: Order, ledger: LedgerEntry[], orders: Order[]): number {
  const amt = amtOf(o);
  if (o.status !== "DELIVERED" || o.paid >= amt) return o.paid;
  let bill: LedgerEntry | undefined;
  for (const e of ledger) {
    if (e.kind !== "BILL" || e.ref !== o.id || e.custId !== o.custId) continue;
    if (!bill || e.date > bill.date || (e.date === bill.date && e.ts > bill.ts)) bill = e;
  }
  if (!bill) return o.paid;
  return Math.min(amt, o.paid + creditBefore(bill, ledger, orders, false));
}

/**
 * What is paid of each of the customer's orders (order id → rupees), as shown: the order's own money
 * first, then what else came into the khata pays the oldest delivered orders, and after them the open
 * ones. Only for showing. Port of LaundryMath.paidByOrder.
 */
export function paidByOrder(custId: string, ledger: LedgerEntry[], orders: Order[]): Map<number, number> {
  const led = ledger.filter((e) => e.custId === custId);
  const mine = orders
    .filter((o) => o.custId === custId && o.status !== "CANCELLED")
    .sort((a, b) =>
      Number(isOpen(a)) - Number(isOpen(b)) ||
      (a.pickupDate < b.pickupDate ? -1 : a.pickupDate > b.pickupDate ? 1 : a.id - b.id));
  const paid = new Map(mine.map((o) => {
    const own = isOpen(o) ? o.pre : paidShown(o, led, mine);
    return [o.id, Math.min(Math.max(0, amtOf(o)), Math.max(0, own))] as const;
  }));
  let khata = mine.reduce((s, o) => s + amtOf(o) - paid.get(o.id)!, 0) - balance(custId, led, mine);
  for (const o of mine) {
    if (khata <= 0) break;
    const more = Math.min(khata, amtOf(o) - paid.get(o.id)!);
    if (more <= 0) continue;
    paid.set(o.id, paid.get(o.id)! + more);
    khata -= more;
  }
  return paid;
}

/** Paid toward `o`, as its bill and its screen say it. Port of LaundryMath.paidNow. */
export function paidNow(o: Order, ledger: LedgerEntry[], orders: Order[]): number {
  if (o.status !== "DELIVERED") return o.pre;
  if (o.paid >= amtOf(o)) return o.paid;
  return paidByOrder(o.custId, ledger, orders).get(o.id) ?? o.paid;
}

export interface Allocation {
  cover: number; // paid this bill
  toOld: number; // cleared old baaki
  toAdv: number; // kept as advance
  newBalance: number; // customer khata after this
  billDue: number; // bill remaining before this payment
  paidToward: number; // order.paid after this
}

/**
 * Allocation of `amountReceived` at delivery (PRODUCT_SPEC §8).
 *   billDue = total − prepaid
 *   cover   = min(received, billDue)
 *   rest    = received − cover
 *   toOld   = min(rest, oldBaaki if positive)
 *   toAdv   = rest − toOld
 */
export function deliverAllocation(
  total: number,
  prepaid: number,
  oldBalance: number,
  amountReceived: number,
): Allocation {
  const billDue = Math.max(0, total - prepaid);
  const cover = Math.min(amountReceived, billDue);
  const rest = amountReceived - cover;
  const toOld = Math.min(rest, Math.max(0, oldBalance));
  const toAdv = rest - toOld;
  const newBalance = oldBalance + total - prepaid - amountReceived;
  return { cover, toOld, toAdv, newBalance, billDue, paidToward: prepaid + cover };
}

/** Allocation when receiving a standalone khata payment (not tied to a delivery). */
export function receiveAllocation(oldBalance: number, amountReceived: number): [number, number] {
  const toOld = Math.min(amountReceived, Math.max(0, oldBalance));
  return [toOld, amountReceived - toOld]; // toOld, toAdv
}

/** Weight line amount = round(max(kg, minKg) × ratePerKg). */
export function weightAmount(kg: number, ratePerKg: number, minKg: number): number {
  return Math.round(Math.max(kg, minKg) * ratePerKg);
}

export function paymentLabel(paid: number, total: number): string {
  if (paid >= total && total > 0) return "Paid";
  if (paid > 0) return "Part paid";
  return "In khata";
}
