/**
 * Port of core/PhoneInput.kt: what the owner types (or pastes) into a customer's mobile field.
 * Digits only; a prefix is dropped only when exactly 10 digits are left ("+91 …", "0…", "091…",
 * "0091…"), so a real 91xx number with an extra digit typed in isn't cut to 9. Then the first 10.
 * "+91 98765 43210" → "9876543210" (not "9198765432").
 */
const PREFIXES = ["0091", "091", "91", "0"];
export function normalizePhone(raw: string): string {
  const d = raw.replace(/\D/g, "");
  const p = PREFIXES.find((x) => d.length === x.length + 10 && d.startsWith(x));
  return (p ? d.slice(p.length) : d).slice(0, 10);
}
