"use client";

import { Suspense, useEffect, useMemo, useRef, useState } from "react";
import { useSearchParams } from "next/navigation";
import * as AppDate from "@/core/appdate";
import { rupees } from "@/core/money";
import { isGstinValid } from "@/domain/billDetails";
import { billDateOf } from "@/domain/billDate";
import { previousKhata } from "@/domain/billReceipt";
import {
  GST_RATE_CHIPS, fmtPct, gstCalc, gstHint, gstInclusiveLine, gstPctFrom, gstRowLabel, gstRowValue, roundOffValue, type GstMode,
} from "@/domain/gst";
import { expressAuto } from "@/domain/laundryMath";
import type { Route } from "@/domain/models";
import * as Sel from "@/domain/selectors";
import * as Repo from "@/data/repository";
import { syncApi } from "@/data/syncApi";
import { useAppStore, useLaundryState } from "@/data/store";
import { Analytics } from "@/analytics/events";
import {
  AppCard, Avatar, cls, DateTimeBox, Divider, FieldBox, PillChip, PrimaryButton, SectionLabel, Toggle, TopBar,
} from "@/ui/basics";
import { ClothesEditor, useClothesState } from "@/ui/clothes";
import { RatesView } from "@/ui/screens/rates";
import { IcCalendar, IcClock, IcEdit } from "@/ui/icons";
import { SheetHost } from "@/ui/sheets/host";
import type { ActiveSheet } from "@/ui/sheets/types";
import { Shell, useNav } from "@/ui/shell";

/** New / edit order — port of ui/screens/neworder/NewOrderScreen.kt. */

export default function NewOrderPage() {
  return (
    <Shell tab={null} showMobileNav={false} wide>
      <Suspense>
        <NewOrderScreen />
      </Suspense>
    </Shell>
  );
}

function tatText(n: number): string {
  if (n === 0) return "same day";
  if (n === 1) return "in 1 day";
  return `in ${n} days`;
}

function NewOrderScreen() {
  const params = useSearchParams();
  const editId = (() => {
    const v = parseInt(params.get("edit") ?? "", 10);
    return Number.isNaN(v) || v <= 0 ? null : v;
  })();
  const presetCustId = params.get("cust") || null;

  const state = useLaundryState();
  const nav = useNav();
  const services = state.services;
  const clothes = useClothesState(services);
  const editingOrder = editId != null ? Sel.order(state, editId) : undefined;

  const [custId, setCustId] = useState<string | null>(presetCustId);
  const [query, setQuery] = useState(params.get("q") ?? ""); // from Home "New order for …"
  const [pickup, setPickup] = useState<Route>("SHOP");
  const [delivery, setDelivery] = useState<Route>("SHOP");
  const [pickupDate, setPickupDate] = useState(AppDate.today());
  const [pickupTime, setPickupTime] = useState("");
  const [nDD, setNDD] = useState(""); // "" = auto, "none" = cleared, else manual iso
  const [deliveryTime, setDeliveryTime] = useState("");
  const [feeText, setFeeText] = useState("");
  const [express, setExpress] = useState(false);
  // null = follow the automatic amount (pct of clothes); a string = the owner
  // typed their own, which may be "" mid-edit (must NOT snap back to auto).
  // Express and discount: each a % of the clothes or a fixed ₹ amount.
  const [exMode, setExMode] = useState<"pct" | "amt">("pct");
  const [exPctText, setExPctText] = useState(String(state.shop.expressPct));
  const [exAmtText, setExAmtText] = useState("");
  const [discOn, setDiscOn] = useState(false);
  const [editingRates, setEditingRates] = useState(false); // rate list opened over this form
  const [discMode, setDiscMode] = useState<"pct" | "amt">("amt");
  const [discountText, setDiscountText] = useState("");
  // GST: pre-filled from the shop's last-used setting; on a NEW order every
  // change is saved back as the default (an edit changes this order only).
  const [gstOn, setGstOn] = useState(state.shop.gstOn);
  const [gstPctText, setGstPctText] = useState(state.shop.gstPct > 0 ? fmtPct(state.shop.gstPct) : "");
  const [gstMode, setGstMode] = useState<GstMode>(state.shop.gstMode);
  const [serialText, setSerialText] = useState(""); // "" = the order id
  const [note, setNote] = useState(""); // owner's note on the order
  const [khataOnBill, setKhataOnBill] = useState(true); // old baaki / advance on this bill (1.0.24)
  // A new order starts every customer with the switch on (a choice for one customer must not ride along to the next).
  useEffect(() => { if (editId == null) setKhataOnBill(true); }, [custId, editId]);
  const [serialTouched, setSerialTouched] = useState(false);
  const [quickAmt, setQuickAmt] = useState("");
  const [quickPcs, setQuickPcs] = useState("");
  const [showQuickBox, setShowQuickBox] = useState(false);
  const [active, setActive] = useState<ActiveSheet | null>(null);
  const [loaded, setLoaded] = useState(false);

  // New Order Started — once per screen open, tagged new vs edit + entry point.
  useEffect(() => {
    Analytics.screen("new_order");
    const from = params.get("from");
    Analytics.newOrderStarted(
      presetCustId ? "customer" : from === "empty_home" ? "empty_home" : "home",
      editId != null,
    );
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Prefill for edit mode.
  useEffect(() => {
    const o = editingOrder;
    if (!o || loaded || services.length === 0) return;
    setCustId(o.custId);
    setPickup(o.pickup);
    setDelivery(o.delivery);
    setPickupDate(o.pickupDate);
    setPickupTime(AppDate.to24h(o.pickupTime));
    setDeliveryTime(AppDate.to24h(o.deliveryTime));
    setNDD(o.deliveryDate === "" ? "none" : o.ddAuto ? "" : o.deliveryDate);
    setFeeText(o.fee > 0 ? String(o.fee) : "");
    setExpress(o.express);
    setDiscOn(o.discPct > 0 || o.discount > 0);
    if (o.discPct > 0) { setDiscMode("pct"); setDiscountText(String(o.discPct)); }
    else { setDiscMode("amt"); setDiscountText(o.discount > 0 ? String(o.discount) : ""); }
    // An order from before GST (or with it off) shows the shop's current rate / type, switched off.
    setGstOn(o.gstOn);
    setGstPctText(o.gstPct > 0 ? fmtPct(o.gstPct) : state.shop.gstPct > 0 ? fmtPct(state.shop.gstPct) : "");
    setGstMode(o.gstOn ? o.gstMode : state.shop.gstMode);
    setSerialText(Sel.orderNo(o)); // the number it shows today (its serial, else the order id)
    setNote(o.note ?? "");
    setKhataOnBill(o.khataOnBill !== false);
    // Same base as the live auto amount below: every line, quick amount included.
    const clothesTotalForEx = o.lines.reduce((s, l) => s + l.amt, 0);
    if (o.express && o.exPct > 0) { setExMode("pct"); setExPctText(String(o.exPct)); }
    else if (o.express && o.exAmt > 0) { setExMode("amt"); setExAmtText(String(o.exAmt)); }
    else { setExMode("pct"); setExPctText(String(state.shop.expressPct)); }
    for (const l of o.lines) {
      if (l.isQuick) {
        setQuickAmt(String(l.amt));
        setQuickPcs(l.qty > 0 ? String(l.qty) : "");
        setShowQuickBox(true);
      } else if (l.kg > 0) {
        clothes.setWeight(l.serviceId, Sel.trimKg(l.kg));
        if (l.qty > 0) clothes.setPcs(l.serviceId, String(l.qty));
      } else {
        clothes.bump(l.serviceId, l.itemName, l.qty);
        const base =
          services.find((s) => s.id === l.serviceId)?.items.find((it) => it.name === l.itemName)?.price ?? l.base;
        if (l.price !== base) clothes.setPrice(l.serviceId, l.itemName, String(l.price));
      }
    }
    const firstReal = o.lines.find((l) => !l.isQuick);
    if (firstReal) clothes.select(firstReal.serviceId);
    setLoaded(true);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [editingOrder?.id, services.length, loaded]);

  // New order: start from the last order's number + 1 — or, for the first
  // order, the number it will get (orders may still be loading, so follow
  // them until the owner types their own).
  const nextOrderId = useAppStore((s) => s.rows.shop?.nextOrder ?? 1001);
  const suggestedSerial = editId == null ? Sel.nextSerial(state, nextOrderId) : "";
  useEffect(() => {
    if (editId == null && !serialTouched) setSerialText(suggestedSerial);
  }, [editId, serialTouched, suggestedSerial]);

  const cust = custId != null ? Sel.customer(state, custId) : null;
  const anyHome = pickup === "HOME" || delivery === "HOME";
  const exPct = parseInt(exPctText, 10) || 0;
  const discPct = discOn && discMode === "pct" ? Math.min(100, parseInt(discountText, 10) || 0) : 0;

  const quickAmount = showQuickBox ? parseInt(quickAmt, 10) || 0 : 0;
  const clothesTotal = clothes.total(services) + quickAmount;
  const exAuto = expressAuto(clothesTotal, exPct);
  const exAmt = express ? (exMode === "pct" ? exAuto : parseInt(exAmtText, 10) || 0) : 0;
  const fee = anyHome ? parseInt(feeText, 10) || 0 : 0;
  const discount = !discOn ? 0 : discMode === "pct" ? Math.round((clothesTotal * discPct) / 100) : parseInt(discountText, 10) || 0;
  const gstPct = gstPctFrom(gstPctText);
  // The live total goes through the same maths as every saved order (gstCalc → amtOf).
  const gst = gstCalc(Math.max(0, clothesTotal + exAmt + fee - discount), { gstOn, gstPct, gstMode });
  const grand = gst.total;
  const empty = clothesTotal === 0;

  /** One GST change on the form; on a new order it also becomes the shop's default straight away. */
  function changeGst(patch: { on?: boolean; pctText?: string; mode?: GstMode }) {
    const on = patch.on ?? gstOn;
    const pctText = patch.pctText ?? gstPctText;
    const mode = patch.mode ?? gstMode;
    if (patch.on !== undefined) setGstOn(on);
    if (patch.pctText !== undefined) setGstPctText(pctText);
    if (patch.mode !== undefined) setGstMode(mode);
    if (editId == null) Repo.setGstDefaults({ gstOn: on, gstPct: gstPctFrom(pctText), gstMode: mode });
  }

  // delivery date resolution
  const usedWithTat = services.filter(
    (s) =>
      s.readyInDays != null &&
      ((s.mode === "WEIGHT" && (parseFloat(clothes.state.weight[s.id] ?? "") || 0) > 0) ||
        (s.mode === "PIECE" && Object.values(clothes.state.qty[s.id] ?? {}).some((q) => q > 0))),
  );
  const basis = usedWithTat.length
    ? usedWithTat.reduce((a, b) => ((a.readyInDays ?? 0) >= (b.readyInDays ?? 0) ? a : b))
    : null;
  const autoDrop = basis ? AppDate.add(pickupDate, basis.readyInDays ?? 0) : "";
  const cleared = nDD === "none";
  const manual = !cleared && nDD !== "" && nDD >= pickupDate;
  const dropIso = cleared ? "" : manual ? nDD : autoDrop;
  const ddAuto = !cleared && !manual && autoDrop !== "";

  const ready = cust != null && (!anyHome || cust.address !== "");
  const ctaLabel =
    cust == null
      ? "Choose a customer"
      : anyHome && cust.address === ""
        ? "Add address first"
        : editId != null
          ? "Save changes"
          : empty && pickup === "HOME"
            ? "Schedule pickup"
            : empty
              ? "Save order"
              : "Save & make bill";

  const hint = cleared
    ? "No delivery date. You can set it later from the ⋯ menu."
    : manual
      ? "You set this date."
      : basis
        ? `Set automatically: ${basis.name} is ready ${tatText(basis.readyInDays ?? 0)}.`
        : "Optional. Set “Ready in” on a service in Rates and this date fills itself.";

  const saving = useRef(false);
  async function save() {
    if (!ready || !cust || saving.current) return;
    saving.current = true;
    let serialNo = serialText;
    if (editId == null) {
      const mine = useAppStore.getState().rows.orders.filter((o) => o.dirty && !o.deleted).map((o) => ({ serialNo: Sel.orderNo(o), createdOn: o.createdOn }));
      const given = await syncApi.billNumber({ custId: cust.id, createdOn: AppDate.today(), typed: serialTouched ? serialText.trim() : "", suggest: suggestedSerial, mine });
      if (given) serialNo = given;
    }
    const result = Repo.saveOrder({
      editId,
      custId: cust.id,
      pickup,
      delivery,
      pickupDate,
      pickupTime24: pickupTime,
      deliveryDate: dropIso,
      deliveryTime24: deliveryTime,
      ddAuto,
      fee,
      express,
      exAmt,
      exPct: express && exMode === "pct" ? exPct : 0,
      discount,
      discPct,
      gstOn,
      gstPct,
      gstMode,
      lines: clothes.lines(services),
      quickAmount: showQuickBox ? parseInt(quickAmt, 10) || 0 : 0,
      quickPieces: showQuickBox ? parseInt(quickPcs, 10) || 0 : 0,
      serialNo,
      note,
      khataOnBill,
    });
    // The saved form must not stay in history (the app's nav graph pops it) —
    // otherwise browser Back lands on a blank "New order" after saving.
    if (editId != null) nav.back();
    else if (result.goToBill) nav.openBill(result.orderId, "new", { replace: true });
    else nav.openHome({ replace: true });
  }

  // ---- live bill card (shared mobile/desktop) ----
  const billCard =
    clothesTotal > 0 ? (
      <AppCard>
        <div className="flex flex-col gap-1.5 p-3.5">
          <BillLine label="Clothes" value={rupees(clothesTotal)} />
          {exAmt > 0 ? <BillLine label="Express" value={`+ ${rupees(exAmt)}`} /> : null}
          {fee > 0 ? <BillLine label="Pickup / delivery" value={`+ ${rupees(fee)}`} /> : null}
          {discount > 0 ? <BillLine label="Discount" value={`− ${rupees(discount)}`} tone="var(--color-orangetext)" /> : null}
          {gst.on && gst.mode === "excl" ? <BillLine label={gstRowLabel(gst)} value={gstRowValue(gst)} /> : null}
          {gst.on && gst.mode === "excl" && gst.roundOffPaise !== 0 ? <BillLine label="Round off" value={roundOffValue(gst)} /> : null}
          <Divider />
          <div className="flex w-full justify-between">
            <span className="text-[16px] font-bold">Total</span>
            <span className="bric text-[22px]">{rupees(grand)}</span>
          </div>
          {gst.on && gst.mode === "incl" ? <span className="text-[12px] text-muted">{gstInclusiveLine(gst)}</span> : null}
        </div>
      </AppCard>
    ) : null;

  return (
    <div className="flex min-h-dvh flex-col">
      <TopBar
        title={editId != null ? "Edit order" : "New order"}
        onBack={nav.back}
        trailing={editId != null && editingOrder ? <span className="text-[14px] text-muted">#{Sel.orderNo(editingOrder)}</span> : undefined}
      />
      <div className="flex-1 lg:grid lg:grid-cols-[1fr_320px] lg:items-start lg:gap-6">
        <div className="flex flex-col gap-[22px] px-4 pb-6 pt-0.5">
          {/* ---- serial no. ---- */}
          <FieldBox
            value={serialText}
            onChange={(v) => { setSerialTouched(true); setSerialText(v.replace(/[^\w/-]/g, "").slice(0, 12)); }}
            prefix="#"
            placeholder="Serial no."
            suffix="Serial no."
            h={48}
          />

          {/* ---- customer ---- */}
          <div className="flex flex-col gap-2">
            <SectionLabel text="Customer" />
            {cust ? (
              <div className="flex w-full items-center gap-2.5 rounded-[14px] border-[1.5px] border-blue bg-bluelight p-2.5">
                <Avatar text={Sel.initials(cust.name)} />
                <div className="min-w-0 flex-1">
                  <div className="text-[16px] font-bold">{cust.name}</div>
                  <div className="text-[13px] text-inksecondary">
                    {Sel.fmtPhone(cust.phone)}
                    {" · "}
                    {Sel.orderCount(state, cust) > 0 ? Sel.countNoun(Sel.orderCount(state, cust), "order") : "New customer"}
                    {Sel.balance(state, cust.id) > 0 ? ` · ${rupees(Sel.balance(state, cust.id))} baaki` : ""}
                    {Sel.balance(state, cust.id) < 0 ? ` · ${rupees(-Sel.balance(state, cust.id))} advance` : ""}
                  </div>
                </div>
                {editId == null ? (
                  <button type="button" onClick={() => { setCustId(null); setQuery(""); }} className="text-[14px] font-bold text-blue">
                    Change
                  </button>
                ) : null}
              </div>
            ) : (
              <CustomerPicker
                query={query}
                setQuery={setQuery}
                onPick={(id) => { setCustId(id); setQuery(""); }}
                onAddNew={(prefillName, prefillPhone) =>
                  setActive({
                    kind: "customerForm",
                    editId: null,
                    ctx: "order",
                    prefillName,
                    prefillPhone,
                    needAddress: anyHome,
                    onSaved: (id) => { setCustId(id); setQuery(""); },
                  })
                }
              />
            )}
          </div>

          {/* ---- pickup / delivery ---- */}
          <div className="flex flex-col gap-3.5">
            <RouteChoice label="Pickup" value={pickup} shopLabel="At shop" homeLabel="From home" onChange={setPickup} />
            <RouteChoice label="Delivery" value={delivery} shopLabel="At shop" homeLabel="To home" onChange={setDelivery} />
            {anyHome ? (
              <AppCard>
                <div className="flex flex-col gap-2.5 p-3.5">
                  <div className="flex w-full items-center">
                    <div className="min-w-0 flex-1">
                      <div className="text-[13px] font-bold text-inksecondary">Address</div>
                      <div
                        className={cls(
                          "text-[14px]",
                          cust?.address ? "text-inksecondary" : "text-orangetext",
                        )}
                      >
                        {cust ? cust.address || "No address saved yet" : "Choose a customer first"}
                      </div>
                    </div>
                    {cust ? (
                      <button
                        type="button"
                        className="text-[14px] font-bold text-blue"
                        onClick={() =>
                          setActive({
                            kind: "customerForm",
                            editId: cust.id,
                            ctx: "order",
                            needAddress: true,
                            trigger: "address_card",
                            onSaved: (id) => setCustId(id),
                          })
                        }
                      >
                        {cust.address ? "Change" : "Add"}
                      </button>
                    ) : null}
                  </div>
                  <FieldBox
                    value={feeText}
                    onChange={(v) => setFeeText(v.replace(/\D/g, "").slice(0, 4))}
                    prefix="₹"
                    placeholder="Pickup / delivery charge (optional)"
                    h={48}
                    inputMode="numeric"
                  />
                </div>
              </AppCard>
            ) : null}
          </div>

          {/* ---- dates ---- */}
          <div className="flex flex-col gap-4">
            <DateRow
              label="Pickup"
              dateText={AppDate.short(pickupDate)}
              dateIsSet
              dateValue={pickupDate}
              time24={pickupTime}
              onPickDate={setPickupDate}
              onPickTime={setPickupTime}
            />
            <BillDateHint pickupDate={pickupDate} madeOn={editingOrder?.createdOn || AppDate.today()} />
            <div className="flex flex-col gap-2">
              <DateRow
                label="Delivery"
                dateText={dropIso !== "" ? AppDate.short(dropIso) : "Add date (optional)"}
                dateIsSet={dropIso !== ""}
                dateValue={dropIso !== "" ? dropIso : AppDate.add(pickupDate, 1)}
                minIso={pickupDate}
                time24={deliveryTime}
                onPickDate={setNDD}
                onPickTime={setDeliveryTime}
              />
              <div className="flex items-center gap-2">
                <span className="flex-1 text-[13px] text-muted">{hint}</span>
                {dropIso !== "" ? (
                  <button type="button" onClick={() => setNDD("none")} className="shrink-0 text-[13px] font-bold text-blue">
                    Remove date
                  </button>
                ) : cleared ? (
                  <button type="button" onClick={() => setNDD("")} className="shrink-0 text-[13px] font-bold text-blue">
                    Use automatic
                  </button>
                ) : null}
              </div>
            </div>
          </div>

          {/* ---- clothes ---- */}
          <div className="flex flex-col gap-2.5">
            <div className="flex items-center justify-between gap-2 pr-1">
              <SectionLabel text="Clothes" />
              <button
                type="button"
                onClick={() => setEditingRates(true)}
                className="flex h-9 shrink-0 items-center gap-1.5 rounded-full bg-bluelight px-3.5 text-[13px] font-bold text-blue"
              >
                <IcEdit size={14} /> Edit services
              </button>
            </div>
            <ClothesEditor
              services={services}
              api={clothes}
              editablePrice
              onAddItem={(svc, name, price) => {
                // Save to the rate list (or price an item it didn't offer), then put 1 in this order.
                const has = svc.items.some((it) => it.name === name);
                const items = has
                  ? svc.items.map((it) => (it.name === name ? { ...it, price: it.price && it.price > 0 ? it.price : price } : it))
                  : [...svc.items, { name, price }];
                Repo.upsertService({ ...svc, items });
                clothes.bump(svc.id, name, 1);
                Repo.showInfo(`${name} · ₹${price} added to ${svc.name}`);
              }}
            />
            {showQuickBox ? (
              <AppCard>
                <div className="flex flex-col gap-2 p-3.5">
                  <div className="flex w-full items-center">
                    <span className="flex-1 text-[15px] font-bold">Quick bill</span>
                    <button
                      type="button"
                      onClick={() => { setShowQuickBox(false); setQuickAmt(""); setQuickPcs(""); }}
                      className="text-[13px] font-bold text-blue"
                    >
                      Remove
                    </button>
                  </div>
                  <div className="flex gap-2">
                    <FieldBox
                      value={quickAmt}
                      onChange={(v) => setQuickAmt(v.replace(/\D/g, "").slice(0, 6))}
                      prefix="₹"
                      placeholder="Amount"
                      h={48}
                      className="flex-1"
                      inputMode="numeric"
                    />
                    <FieldBox
                      value={quickPcs}
                      onChange={(v) => setQuickPcs(v.replace(/\D/g, "").slice(0, 3))}
                      placeholder="Pieces"
                      h={48}
                      className="flex-1"
                      inputMode="numeric"
                    />
                  </div>
                </div>
              </AppCard>
            ) : null}
          </div>

          {/* ---- extras ---- */}
          <div className="flex flex-col gap-3">
            <SectionLabel text="Extras" />
            <ExtraCard
              title="Express order"
              sub="Washed first · charge extra"
              tone="orange"
              on={express}
              onToggle={() => setExpress((v) => !v)}
              mode={exMode}
              onMode={setExMode}
              value={exMode === "pct" ? exPctText : exAmtText}
              onChange={(v) => (exMode === "pct" ? setExPctText(v) : setExAmtText(v))}
              effect={
                exAmt > 0
                  ? `Adds ${rupees(exAmt)} to the bill`
                  : exMode === "pct" && clothesTotal === 0
                    ? "Worked out from the clothes once they're counted"
                    : "Type the express charge"
              }
            />
            <ExtraCard
              title="Discount"
              sub="Take money off this bill"
              tone="green"
              on={discOn}
              onToggle={() => { setDiscOn((v) => !v); setDiscountText(""); }}
              mode={discMode}
              onMode={(m) => { setDiscMode(m); setDiscountText(""); }}
              value={discountText}
              onChange={setDiscountText}
              effect={
                discount > 0
                  ? `Takes ${rupees(discount)} off the bill`
                  : discMode === "pct" && clothesTotal === 0
                    ? "Worked out from the clothes once they're counted"
                    : "Type the discount"
              }
            />
            <GstCard
              on={gstOn}
              onToggle={() => changeGst({ on: !gstOn })}
              mode={gstMode}
              onMode={(m) => changeGst({ mode: m })}
              pctText={gstPctText}
              onPct={(v) => changeGst({ pctText: v })}
              hint={gstHint(gstOn, gstPct, gstMode)}
              noGstin={gstOn && !isGstinValid(state.shop.gstin)}
              footnote={editId != null ? "Changes here apply to this order only." : "Saved for your next orders. You can change it on any order."}
            />
          </div>

          {/* ---- note ---- */}
          <div className="flex flex-col gap-2">
            <SectionLabel text="Note" />
            <textarea
              value={note}
              onChange={(e) => setNote(e.target.value.slice(0, 500))}
              placeholder="Optional — e.g. Starch the shirts, stain on the collar"
              rows={2}
              aria-label="Note"
              className="w-full resize-none rounded-xl border-[1.5px] border-fieldborder bg-card px-3.5 py-3 text-[16px] font-semibold outline-none placeholder:font-normal placeholder:text-faint focus:border-blue"
            />
          </div>

          {/* ---- old baaki / advance on this bill ---- */}
          {cust ? (
            <KhataOnBillCard
              previous={previousKhata(state, cust.id, editingOrder ?? null)}
              on={khataOnBill}
              onToggle={() => setKhataOnBill((v) => !v)}
            />
          ) : null}

          {/* ---- live bill (mobile, inline) ---- */}
          <div className="lg:hidden">{billCard}</div>
        </div>

        {/* ---- desktop: sticky live bill ---- */}
        <div className="hidden lg:block lg:sticky lg:top-6 lg:pb-6">
          {billCard ?? (
            <AppCard>
              <div className="p-4 text-[14px] text-muted">Add clothes to see the live bill.</div>
            </AppCard>
          )}
          <div className="mt-4">
            <PrimaryButton disabled={!ready} onClick={save}>
              {ctaLabel}
            </PrimaryButton>
          </div>
        </div>
      </div>

      {/* ---- sticky bottom bar (mobile) ---- */}
      <div className="sticky bottom-0 w-full border-t border-divider bg-card p-4 lg:hidden">
        <PrimaryButton disabled={!ready} onClick={save}>
          {ctaLabel}
        </PrimaryButton>
      </div>

      {editingRates ? (
        // The rate list over this form, so nothing typed here is lost.
        <div className="fixed inset-0 z-50 overflow-y-auto bg-bg lg:pl-[240px]">
          <div className="mx-auto w-full max-w-[640px]">
            <RatesView from="edit" onDone={() => setEditingRates(false)} onBack={() => setEditingRates(false)} />
          </div>
        </div>
      ) : null}
      <SheetHost active={active} state={state} nav={nav} onOpen={setActive} onDismiss={() => setActive(null)} />
    </div>
  );
}

function CustomerPicker({
  query, setQuery, onPick, onAddNew,
}: {
  query: string;
  setQuery: (v: string) => void;
  onPick: (id: string) => void;
  onAddNew: (prefillName: string, prefillPhone: string) => void;
}) {
  const state = useLaundryState();
  const q = query.trim();
  const qd = q.replace(/\D/g, "");
  const results = useMemo(() => {
    if (q === "") return state.customers.slice().sort((a, b) => a.agoRank - b.agoRank).slice(0, 3);
    return state.customers
      .filter((c) => c.name.toLowerCase().includes(q.toLowerCase()) || (qd.length >= 3 && c.phone.includes(qd)))
      .slice(0, 4);
  }, [state.customers, q, qd]);
  const isPhone = q !== "" && /^[\d\s+]+$/.test(q);

  return (
    <div className="w-full rounded-[14px] border-2 border-blue bg-card">
      <FieldBox
        value={query}
        onChange={setQuery}
        placeholder="Search name or phone number"
        h={54}
        borderColor="transparent"
        borderWidth={0}
      />
      {q === "" ? <SectionLabel text="Recent customers" className="px-3.5 pt-1.5" /> : null}
      {results.map((r) => (
        <button
          key={r.id}
          type="button"
          onClick={() => onPick(r.id)}
          className="flex w-full items-center gap-2.5 px-3.5 py-2 text-left hover:bg-bg"
        >
          <Avatar text={Sel.initials(r.name)} size={34} bg="var(--color-neutralfill)" fg="var(--color-inksecondary)" />
          <span className="flex min-w-0 flex-1 flex-col">
            <span className="truncate text-[15px] font-bold">{r.name}</span>
            <span className="text-[13px] text-muted">{Sel.fmtPhone(r.phone)}</span>
          </span>
          <span className="text-[12px] text-muted">
            {Sel.orderCount(state, r) > 0 ? Sel.countNoun(Sel.orderCount(state, r), "order") : "New"}
          </span>
        </button>
      ))}
      <div className="p-2.5">
        <button
          type="button"
          onClick={() => onAddNew(isPhone ? "" : q, isPhone ? qd.slice(-10) : "")}
          className="h-[50px] w-full rounded-xl border-[1.5px] border-blue text-[15px] font-bold text-blue"
        >
          {q === "" ? "Add new customer" : `Add “${q}” as new customer`}
        </button>
      </div>
    </div>
  );
}

function RouteChoice({
  label, value, shopLabel, homeLabel, onChange,
}: {
  label: string;
  value: Route;
  shopLabel: string;
  homeLabel: string;
  onChange: (r: Route) => void;
}) {
  return (
    <div className="flex flex-col gap-1.5">
      <span className="text-[14px] font-semibold">{label}</span>
      <div className="flex w-full gap-2">
        {([["SHOP", shopLabel], ["HOME", homeLabel]] as [Route, string][]).map(([r, lb]) => {
          const selected = value === r;
          return (
            <button
              key={r}
              type="button"
              onClick={() => onChange(r)}
              className={cls(
                "h-[54px] flex-1 rounded-[14px] text-[15px] font-bold",
                selected ? "border-[1.5px] border-blue bg-bluelight text-blue" : "border border-cardborder bg-card text-ink",
              )}
            >
              {lb}
            </button>
          );
        })}
      </div>
    </div>
  );
}

function DateRow({
  label, dateText, dateIsSet, dateValue, minIso, time24, onPickDate, onPickTime,
}: {
  label: string;
  dateText: string;
  dateIsSet: boolean;
  dateValue: string;
  minIso?: string;
  time24: string;
  onPickDate: (iso: string) => void;
  onPickTime: (t: string) => void;
}) {
  return (
    <div className="flex flex-col gap-1.5">
      <span className="text-[15px] font-bold">{label}</span>
      <div className="flex w-full gap-2">
        <DateTimeBox
          className="flex-[1.45]"
          icon={<IcCalendar size={20} />}
          iconTint="var(--color-blue)"
          text={dateText}
          isSet={dateIsSet}
          type="date"
          value={dateValue}
          min={minIso}
          onPick={onPickDate}
        />
        <DateTimeBox
          className="flex-1"
          icon={<IcClock size={20} />}
          iconTint={time24 !== "" ? "var(--color-inksecondary)" : "var(--color-muted)"}
          text={time24 !== "" ? AppDate.to12h(time24) : "Time (optional)"}
          isSet={time24 !== ""}
          type="time"
          value={time24}
          onPick={onPickTime}
        />
      </div>
    </div>
  );
}

function BillLine({ label, value, tone }: { label: string; value: string; tone?: string }) {
  return (
    <div className="flex w-full justify-between">
      <span className="text-[15px] text-inksecondary">{label}</span>
      <span className="text-[15px] font-semibold" style={tone ? { color: tone } : undefined}>{value}</span>
    </div>
  );
}

/**
 * Express charge / discount on an order: a card with an on/off switch; when on,
 * pick "Perc %" or "Fixed ₹", type the number, and see what it does to
 * the bill in plain words.
 */
function ExtraCard({
  title, sub, tone, on, onToggle, mode, onMode, value, onChange, effect,
}: {
  title: string;
  sub: string;
  tone: "orange" | "green";
  on: boolean;
  onToggle: () => void;
  mode: "pct" | "amt";
  onMode: (m: "pct" | "amt") => void;
  value: string;
  onChange: (v: string) => void;
  effect: string;
}) {
  const accent = tone === "orange" ? "var(--color-orange)" : "var(--color-greentext)";
  return (
    <AppCard>
      <div className="flex w-full flex-col">
        <div className="flex w-full items-center p-3.5">
          <div className="min-w-0 flex-1">
            <div className={cls("text-[15px] font-bold", tone === "orange" ? "text-orangetext" : "text-greentext")}>{title}</div>
            <div className="text-[13px] text-muted">{sub}</div>
          </div>
          <Toggle on={on} onColor={accent} onToggle={onToggle} />
        </div>
        {on ? (
          <div className="flex flex-col gap-2.5 border-t border-divider p-3.5">
            <div className="flex w-full gap-1 rounded-xl bg-segtrack p-1" role="radiogroup" aria-label={`${title} as`}>
              {([["pct", "Perc %"], ["amt", "Fixed ₹"]] as const).map(([m, label]) => (
                <button
                  key={m}
                  type="button"
                  role="radio"
                  aria-checked={mode === m}
                  onClick={() => onMode(m)}
                  className={cls("h-10 flex-1 rounded-[9px] text-[14px] font-bold", mode === m ? "bg-card text-ink shadow-sm" : "text-inksecondary")}
                >
                  {label}
                </button>
              ))}
            </div>
            <FieldBox
              value={value}
              onChange={(v) => onChange(v.replace(/\D/g, "").slice(0, mode === "pct" ? 3 : 5))}
              prefix={mode === "amt" ? "₹" : undefined}
              suffix={mode === "pct" ? "%" : undefined}
              placeholder={mode === "pct" ? "e.g. 50" : "e.g. 100"}
              h={48}
              inputMode="numeric"
              inputProps={{ "aria-label": `${title} ${mode === "pct" ? "percent" : "amount"}` }}
            />
            <span className="text-[13px] font-semibold" style={{ color: value ? accent : undefined }}>{effect}</span>
          </div>
        ) : null}
      </div>
    </AppCard>
  );
}

const GST_MODES: [GstMode, string, string][] = [
  ["excl", "Exclusive", "Add GST on top"],
  ["incl", "Inclusive", "GST is in my price"],
];

/**
 * GST on an order: a switch; when on, Exclusive (added on top) or Inclusive
 * (already in the price), the rate as quick chips or a typed %, a nudge to add
 * the GSTIN when the bill has none, and where the setting is saved.
 */
function GstCard({
  on, onToggle, mode, onMode, pctText, onPct, hint, noGstin, footnote,
}: {
  on: boolean;
  onToggle: () => void;
  mode: GstMode;
  onMode: (m: GstMode) => void;
  pctText: string;
  onPct: (v: string) => void;
  hint: string;
  noGstin: boolean;
  footnote: string;
}) {
  const pct = gstPctFrom(pctText);
  return (
    <AppCard>
      <div className="flex w-full flex-col">
        <div className="flex w-full items-center p-3.5">
          <div className="min-w-0 flex-1">
            <div className="text-[15px] font-bold">GST</div>
            <div className="text-[13px] text-muted">{hint}</div>
          </div>
          <Toggle on={on} onToggle={onToggle} />
        </div>
        {on ? (
          <div className="flex flex-col gap-3 border-t border-divider p-3.5">
            <div className="grid grid-cols-2 gap-2" role="radiogroup" aria-label="GST type">
              {GST_MODES.map(([m, label, sub]) => {
                const sel = mode === m;
                return (
                  <button
                    key={m}
                    type="button"
                    role="radio"
                    aria-checked={sel}
                    onClick={() => onMode(m)}
                    className={cls(
                      "flex min-h-14 flex-col justify-center gap-0.5 rounded-xl border-2 px-2.5 py-2 text-left",
                      sel ? "border-blue bg-bluelight" : "border-fieldborder bg-card",
                    )}
                  >
                    <span className={cls("text-[15px] font-bold", sel ? "text-blue" : "text-ink")}>{label}</span>
                    <span className="text-[12px] font-semibold text-muted">{sub}</span>
                  </button>
                );
              })}
            </div>
            <div className="flex flex-wrap items-center gap-1.5">
              <span className="mr-auto text-[14px] font-bold">GST rate</span>
              {GST_RATE_CHIPS.map((r) => (
                <PillChip key={r} label={`${r}%`} selected={pct === r} onClick={() => onPct(String(r))} />
              ))}
              <FieldBox
                value={pctText}
                onChange={(v) => onPct(v.replace(/[^0-9.]/g, "").slice(0, 5))}
                suffix="%"
                h={44}
                className="w-[86px]"
                inputMode="decimal"
                textClass="text-[16px] font-bold text-right"
                inputProps={{ "aria-label": "GST rate in percent" }}
              />
            </div>
            {noGstin ? (
              <span className="rounded-[10px] bg-orangelight px-2.5 py-2 text-[13px] leading-snug text-orangedeep">
                Your GSTIN is not on the bill yet. Add it in Settings → Bill design &amp; details.
              </span>
            ) : null}
            <span className="text-[12px] leading-snug text-disabledfg">{footnote}</span>
          </div>
        ) : null}
      </div>
    </AppCard>
  );
}

/** Under the pickup date: an order entered after the fact is billed on its pickup day (domain/billDate). */
function BillDateHint({ pickupDate, madeOn }: { pickupDate: string; madeOn: string }) {
  const d = billDateOf(pickupDate, madeOn);
  if (!d) return null;
  return <div className="-mt-2 text-[13px] font-semibold text-blue">The bill will be dated {AppDate.plain(d)}, the pickup day.</div>;
}

/**
 * Old baaki / advance on this bill (Vishal's report, 14 Dec 2026): a customer with something in the
 * khata gets a switch — on (the default, as before 1.0.24) the bill adds the old baaki or takes the
 * advance off "Total to pay"; off, the bill shows this order only. Port twin: app KhataOnBillCard.
 */
function KhataOnBillCard({ previous, on, onToggle }: { previous: number; on: boolean; onToggle: () => void }) {
  if (previous === 0) return null;
  const owes = previous > 0;
  const amount = rupees(Math.abs(previous));
  const sub = owes
    ? on ? "Added to “Total to pay” on this bill." : "Not on this bill. It stays in the khata."
    : on ? "Taken off “Total to pay” on this bill." : "Not used on this bill. It stays in the khata.";
  return (
    <AppCard>
      <div className="flex w-full items-center p-3.5">
        <div className="min-w-0 flex-1">
          <div className={cls("text-[15px] font-bold", owes ? "text-orangetext" : "text-greentext")}>
            {owes ? `Old baaki ${amount}` : `Advance with you ${amount}`}
          </div>
          <div className="text-[13px] text-muted">{sub}</div>
        </div>
        <Toggle on={on} onToggle={onToggle} />
      </div>
    </AppCard>
  );
}
