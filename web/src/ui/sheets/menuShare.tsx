"use client";

import type { ReactNode } from "react";
import type { LaundryState } from "@/domain/models";
import * as Sel from "@/domain/selectors";
import * as Repo from "@/data/repository";
import { cls, PrimaryButton } from "../basics";
import { AppSheet } from "../sheet";
import {
  IcBadge, IcCalendar, IcCall, IcCancel, IcDelete, IcEdit, IcEye, IcPerson, IcPrint, IcReceipt, IcReplay, IcTruck,
} from "../icons";
import type { ActiveSheet } from "./types";
import type { useNav } from "../shell";

/** Ports of ui/sheets/MenuAndShare.kt. */

function MenuRow({
  icon, label, danger, onClick,
}: { icon: ReactNode; label: string; danger?: boolean; onClick: () => void }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={cls(
        "flex h-[52px] w-full items-center gap-3.5 text-left",
        danger ? "text-orangetext" : "text-ink",
      )}
    >
      <span className={danger ? "text-orangetext" : "text-inksecondary"}>{icon}</span>
      <span className="text-[16px] font-semibold">{label}</span>
    </button>
  );
}

export function OrderMenuSheet({
  state, orderId, nav, onOpen, onDismiss,
}: {
  state: LaundryState;
  orderId: number;
  nav: ReturnType<typeof useNav>;
  onOpen: (s: ActiveSheet) => void;
  onDismiss: () => void;
}) {
  const o = Sel.order(state, orderId);
  const c = Sel.customer(state, o?.custId ?? "");
  if (!o) { onDismiss(); return null; }

  return (
    <AppSheet title={c.name} subtitle={`#${Sel.orderNo(o)} · +91 ${Sel.fmtPhone(c.phone)}`} onDismiss={onDismiss}>
      <div className="flex flex-col">
        <MenuRow icon={<IcEye size={22} />} label="View order details" onClick={() => { onDismiss(); nav.openOrder(o.id); }} />
        {o.lines.length > 0 ? (
          <MenuRow icon={<IcReceipt size={22} />} label="View / send bill" onClick={() => { onDismiss(); nav.openBill(o.id); }} />
        ) : null}
        {o.lines.length > 0 && o.status !== "CANCELLED" ? (
          <MenuRow icon={<IcPrint size={22} />} label="Print tags" onClick={() => onOpen({ kind: "printTags", orderId: o.id, from: "menu" })} />
        ) : null}
        <MenuRow icon={<IcEdit size={22} />} label="Edit order / bill" onClick={() => { onDismiss(); nav.openNewOrder({ editId: o.id, from: "home" }); }} />
        {/* Any state to any state — forward, backward, delivered included. */}
        <MenuRow icon={<IcReplay size={22} />} label="Change status" onClick={() => onOpen({ kind: "changeStatus", orderId: o.id })} />
        {o.status === "CREATED" ? (
          <MenuRow icon={<IcCalendar size={22} />} label="Reschedule pickup" onClick={() => onOpen({ kind: "reschedule", orderId: o.id, which: "pickup" })} />
        ) : null}
        {o.status === "CREATED" || o.status === "RECEIVED" || o.status === "READY" ? (
          <MenuRow
            icon={<IcTruck size={22} />}
            label={o.deliveryDate !== "" ? "Reschedule delivery" : "Set delivery date"}
            onClick={() => onOpen({ kind: "reschedule", orderId: o.id, which: "drop" })}
          />
        ) : null}
        <MenuRow icon={<IcPerson size={22} />} label="Open customer khata" onClick={() => { onDismiss(); nav.openCustomer(o.custId); }} />
        {/* A wrong name or number typed by mistake: fix it from the order too (the customer keeps every order). */}
        <MenuRow
          icon={<IcBadge size={22} />}
          label="Edit customer name / number"
          onClick={() => onOpen({ kind: "customerForm", editId: o.custId, ctx: "list", trigger: "order_menu" })}
        />
        <a href={`tel:+91${c.phone}`} onClick={onDismiss} className="flex h-[52px] w-full items-center gap-3.5 text-ink">
          <span className="text-inksecondary"><IcCall size={22} /></span>
          <span className="text-[16px] font-semibold">Call {Sel.firstName(c.name)}</span>
        </a>
        {o.status === "CREATED" || o.status === "RECEIVED" || o.status === "READY" ? (
          <MenuRow
            icon={<IcCancel size={22} />}
            label={o.status === "CREATED" ? "Cancel this pickup" : "Cancel order"}
            danger
            onClick={() => onOpen({ kind: "cancel", orderId: o.id })}
          />
        ) : null}
        <MenuRow
          icon={<IcDelete size={22} />}
          label={o.lines.length > 0 ? "Delete bill" : "Delete order"}
          danger
          onClick={() => onOpen({ kind: "deleteOrder", orderId: o.id })}
        />
      </div>
    </AppSheet>
  );
}

export function ShareSummarySheet({ text, onDismiss }: { text: string; onDismiss: () => void }) {
  return (
    <AppSheet title="Share summary" onDismiss={onDismiss}>
      <div className="flex flex-col gap-3.5">
        <div className="whitespace-pre-wrap rounded-[14px] bg-card p-3.5 text-[14px] font-semibold text-inksecondary">
          {text}
        </div>
        <PrimaryButton
          h={54}
          onClick={() => {
            Repo.showInfo("Opening WhatsApp with this message…");
            window.open(`https://wa.me/?text=${encodeURIComponent(text)}`, "_blank", "noopener");
            onDismiss();
          }}
        >
          Send on WhatsApp
        </PrimaryButton>
      </div>
    </AppSheet>
  );
}
