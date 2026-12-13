/**
 * Port of core/PhoneInput.kt: what the owner types (or pastes) into a customer's mobile field.
 * Digits only; while there are more than 10, a leading "91" (country code) or "0" is dropped
 * (up to three times: "+91 …", "0…", "091…", "0091…"); then the first 10 digits are kept.
 * "+91 98765 43210" → "9876543210" (not "9198765432").
 */
export function normalizePhone(raw: string): string {
  let d = raw.replace(/\D/g, "");
  for (let i = 0; i < 3; i++) {
    if (d.length > 10) {
      if (d.startsWith("91")) d = d.slice(2);
      else if (d.startsWith("0")) d = d.slice(1);
    }
  }
  return d.slice(0, 10);
}
