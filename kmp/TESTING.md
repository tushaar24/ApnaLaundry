# MyLaundry iOS: test plan

Run these on the iOS simulator (MacBook) or on Revyl with the `MyLaundry-simulator` build from the "iOS app (KMP)" GitHub Actions run. Keep the Android app open on a phone logged into the same shop so you can cross-check sync.

**Test login:** any app-review number `10000000xx` (e.g. `1000000042`). No SMS is sent; the OTP is `10000` + last digit (`100002`). It talks to the production API, so use a review number, not a real shop.

## Automated (run in CI on every push)

```bash
cd kmp
./gradlew :core:jvmTest                    # Linux / any machine
./gradlew :core:iosSimulatorArm64Test      # Mac only
```

Covers bill maths, GST, dates, item search, khata, billing grace, phone input, repository flows (order lifecycle, payments, undo, khata), bill message text, and sync push/pull against a mocked server.

## Manual cases

| # | Area | Steps | Expected |
|---|------|-------|----------|
| 1 | Language | Fresh install → pick Hindi | All screens in Hindi; Settings → Language switches back to English live |
| 2 | Login | Enter `1000000042` → OTP `100002` | Lands on shop setup (new) or Orders (existing shop) |
| 3 | Login errors | Wrong OTP | Error shown, can retry; invalid phone keeps button disabled |
| 4 | Setup | Enter shop name, area, rates | Orders tab opens; rates appear in Settings → Rates |
| 5 | New order (pieces) | Orders → + → customer name/phone, add shirt ×3, trouser ×2 | Total matches rates; order appears under "Pending" |
| 6 | New order (kg) | Add a by-weight service, 2.5 kg | Amount = rate × kg |
| 7 | New order options | Express, pickup date tomorrow, GST on, advance ₹100 | Card shows dates, GST in total, balance = total − 100 |
| 8 | Lifecycle | Open order → Picked up → Ready → Deliver (cash) | Status updates each step; earnings show cash |
| 9 | Split payment | Deliver with UPI + cash | Both amounts recorded, balance 0 |
| 10 | Pay later | Deliver without paying | Customer khata shows baaki |
| 11 | Undo | Deliver then tap Undo on the toast | Order back to Ready, payment removed |
| 12 | Cancel / delete | Cancel an order, then delete another | Cancelled shows tag; deleted disappears (also from Android after sync) |
| 13 | Reschedule | Change delivery date | New date on card and detail |
| 14 | WhatsApp bill | Order → Send bill | WhatsApp opens with bill text and link; link opens the bill page |
| 15 | Customers | Customers tab → search by name/phone | Results filter as you type |
| 16 | Khata | Customer → Receive payment ₹50; Add old baaki ₹200; remove an entry | Balance updates each time; undo works |
| 17 | Edit customer | Change name/phone | Shows on orders too |
| 18 | Rates | Add service, edit price, delete service | New orders use updated rates |
| 19 | Shop details | Edit address/UPI/GST number | Bill message reflects them |
| 20 | Earnings | Today / week / month | Totals match delivered orders; hide amounts toggle hides ₹ |
| 21 | Offline | Airplane mode → create order → back online | Order saved locally; appears on Android within ~1 min |
| 22 | Sync in | Create/edit an order on Android | Appears on iOS after foregrounding or within 60s |
| 23 | Order limit | Shop without plan, past free orders | "Order limit" screen instead of new order (plan purchase not in iOS yet) |
| 24 | Logout | Settings → Log out → log in again | Data downloads again from server |
| 25 | Relaunch | Kill app and reopen | Still logged in, data intact |

Report failures with the case number, a screenshot and what you expected.
