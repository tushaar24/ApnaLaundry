/**
 * Finding a cloth in a long rate list on New order (Vishal's report, 14 Dec 2026: staff scroll
 * the whole dry-cleaning list to find an item). Port twin: app domain/ItemSearch.kt.
 * Every word of the query starts a word of the name, or appears in it with spaces and
 * punctuation ignored, case-insensitive: "sar" → "Saree", "tshirt" → "T-Shirt".
 */
export const ITEM_SEARCH_FROM = 8; // the box shows once a service lists more clothes than this

const words = (s: string) => s.toLowerCase().split(/[^\p{L}\p{M}\p{N}]+/u).filter(Boolean);
const squash = (s: string) => s.toLowerCase().replace(/[^\p{L}\p{M}\p{N}]/gu, "");

export function itemMatches(name: string, query: string): boolean {
  const q = words(query);
  if (!q.length) return true;
  const w = words(name);
  const flat = squash(name);
  return q.every((part) => w.some((x) => x.startsWith(part)) || flat.includes(part)) || flat.includes(squash(query));
}

/** `items` filtered by `query`; ones already on the order (`keep`) always stay listed. */
export function filterItems<T>(items: T[], query: string, name: (t: T) => string, keep: (t: T) => boolean = () => false): T[] {
  return query.trim() === "" ? items : items.filter((it) => keep(it) || itemMatches(name(it), query));
}
