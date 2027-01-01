import type { Customer, Order, Shop } from "./models";
import { orderNo, trimKg } from "./selectors";

/**
 * A laundry tag: the slip pinned to a cloth so an order's clothes stay together
 * through washing and ironing. Port of domain/LaundryTags.kt — same tags as the
 * app prints, so change both.
 */
export interface LaundryTag {
  shop: string;
  customer: string;
  orderNo: string;
  date: string; // iso order date
  due: string; // iso delivery date; "" = not set
  code: string; // service code for the box: "DC", "DC+WF"; "" = no box
  item: string;
  count: string; // "3/12" on a cloth's tag, "12 pcs" on the order's one tag; "" = none
  express: boolean;
  note: string;
  services: string[]; // the service in words; on the order's tag each with its count
}

/** What one cloth's tag is for. `cloth` = false for a bag nobody counted. */
interface Piece { item: string; service: string; cloth: boolean }

const times = (n: number, p: Piece): Piece[] => Array.from({ length: Math.max(0, Math.trunc(n)) }, () => p);

/**
 * Every cloth in the order, in bill order: each counted piece; a by-weight bag's
 * listed clothes (else its count, else one tag for the bag); a not-itemised
 * bill's pieces (else one tag for all of it).
 */
function pieces(o: Order): Piece[] {
  return o.lines.flatMap((l) => {
    const listed = (l.clothes ?? []).filter((c) => c.qty > 0);
    if (l.isQuick) return l.qty > 0 ? times(l.qty, { item: "Clothes", service: "", cloth: true }) : [{ item: "Clothes", service: "", cloth: false }];
    if (l.kg > 0 && listed.length > 0) return listed.flatMap((c) => times(c.qty, { item: c.name, service: l.serviceName, cloth: true }));
    if (l.kg > 0 && l.qty > 0) return times(l.qty, { item: "Clothes", service: l.serviceName, cloth: true });
    if (l.kg > 0) return [{ item: `Bag · ${trimKg(l.kg)} kg`, service: l.serviceName, cloth: false }];
    return times(l.qty, { item: l.itemName, service: l.serviceName, cloth: true });
  });
}

/** Tags "one for each cloth" prints; 0 = the clothes aren't counted yet. */
export const pieceCount = (o: Order): number => pieces(o).length;

/** One tag per cloth, numbered "1/12" … "12/12". */
export function tagsPerPiece(shop: Shop, o: Order, c: Customer): LaundryTag[] {
  const all = pieces(o);
  return all.map((p, i) => tag(shop, o, c, serviceCode(p.service), p.item, `${i + 1}/${all.length}`, p.service.trim() ? [p.service.trim()] : []));
}

/** One tag for the whole order (for its bag): every service's code, and how many clothes. */
export function tagForOrder(shop: Shop, o: Order, c: Customer): LaundryTag {
  const all = pieces(o);
  const clothes = all.filter((p) => p.cloth).length;
  const codes = [...new Set(o.lines.filter((l) => !l.isQuick).map((l) => serviceCode(l.serviceName)).filter(Boolean))];
  const perService = new Map<string, number>();
  for (const p of all) {
    const k = p.service.trim();
    if (k) perService.set(k, (perService.get(k) ?? 0) + (p.cloth ? 1 : 0));
  }
  return tag(
    shop, o, c, codes.join("+"),
    clothes > 0 ? `${clothes} ${clothes === 1 ? "cloth" : "clothes"}` : "Clothes",
    clothes > 0 ? `${clothes} pcs` : "",
    [...perService].map(([name, n]) => (n > 0 ? `${name} × ${n}` : name)),
  );
}

/**
 * A service's short code for the tag's box — its initials, or a one-word name
 * itself: "Dry Cleaning" → "DC", "Wash & Iron" → "WI", "Iron" → "IRON".
 */
export function serviceCode(service: string): string {
  const words = service.split(/[^\p{L}\p{N}]+/u).filter((w) => w && w.toLowerCase() !== "and");
  if (words.length === 0) return "";
  if (words.length === 1) return (words[0].length <= 6 ? words[0] : words[0].slice(0, 4)).toUpperCase();
  return words.slice(0, 3).map((w) => [...w][0]).join("").toUpperCase();
}

function tag(shop: Shop, o: Order, c: Customer, code: string, item: string, count: string, services: string[]): LaundryTag {
  return {
    shop: shop.name.trim(), customer: c.name.trim(), orderNo: orderNo(o), date: o.pickupDate, due: o.deliveryDate,
    code, item, count, express: o.express, note: (o.note ?? "").trim(), services,
  };
}
