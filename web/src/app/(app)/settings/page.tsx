"use client";

import * as AppDate from "@/core/appdate";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import * as Repo from "@/data/repository";
import { logout } from "@/data/auth";
import { AppSheet } from "@/ui/sheet";
import { useLaundryState } from "@/data/store";
import { paywallInfo, useBillingStore, inCancelGrace, accessUntilIso } from "@/data/billingStore";
import { useScreenView } from "@/analytics/useScreenView";
import { AppCard, FieldBox, SectionLabel } from "@/ui/basics";
import { IcChevronRight } from "@/ui/icons";
import { ReadyMessageSheet } from "@/ui/readyMessage";
import { Shell, useNav } from "@/ui/shell";

/** Settings — port of ui/screens/settings/SettingsScreen.kt. */

export default function SettingsPage() {
  return (
    <Shell tab="settings">
      <SettingsScreen />
    </Shell>
  );
}

function SettingsScreen() {
  const state = useLaundryState();
  const nav = useNav();
  const router = useRouter();
  const shop = state.shop;
  const [name, setName] = useState(shop.name);
  const [readyOpen, setReadyOpen] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);
  const [askLogout, setAskLogout] = useState(false);
  useScreenView("settings");

  const billing = useBillingStore((s) => s.status);
  const refreshBilling = useBillingStore((s) => s.refresh);
  const pay = paywallInfo(billing);
  const graceCancelled = inCancelGrace(billing);
  const graceUntil = graceCancelled ? accessUntilIso(billing) : null;
  useEffect(() => { void refreshBilling(); }, [refreshBilling]);

  async function doLogout() {
    if (loggingOut) return;
    setLoggingOut(true);
    try {
      await logout();
      router.replace("/login");
    } catch (e) {
      Repo.showInfo(e instanceof Error ? e.message : "Couldn't log out — try again");
      setLoggingOut(false);
    }
  }

  return (
    <div className="flex min-h-dvh flex-col gap-4 p-4">
      <h1 className="bric text-[28px]">Settings</h1>

      {/* Shop name */}
      <div className="flex flex-col gap-2">
        <SectionLabel text="Shop name" />
        <FieldBox
          value={name}
          onChange={(v) => {
            setName(v);
            Repo.updateShop(v, shop.expressPct);
          }}
        />
      </div>

      {/* Rate card */}
      <AppCard onClick={() => nav.openRates("settings")}>
        <div className="flex w-full items-center justify-between p-4">
          <span className="flex flex-col">
            <span className="text-[16px] font-bold">Rate card</span>
            <span className="text-[13px] text-muted">Services and prices</span>
          </span>
          <span className="text-[15px] font-bold text-blue">Edit</span>
        </div>
      </AppCard>

      {/* Bill design & details (same screen as onboarding step 3) */}
      <AppCard onClick={nav.openBillDesign}>
        <div className="flex w-full items-center justify-between p-4">
          <span className="flex flex-col">
            <span className="text-[16px] font-bold">Bill design & details</span>
            <span className="text-[13px] text-muted">Design, logo, UPI QR, address, email, GSTIN, terms</span>
          </span>
          <span className="text-[15px] font-bold text-blue">Edit</span>
        </div>
      </AppCard>

      {/* The order-ready message's last line */}
      <AppCard onClick={() => setReadyOpen(true)}>
        <div className="flex w-full items-center justify-between gap-3 p-4">
          <span className="flex min-w-0 flex-col">
            <span className="text-[16px] font-bold">Order ready message</span>
            <span className="line-clamp-2 text-[13px] text-muted">{shop.readyLine || "You can collect them anytime."}</span>
          </span>
          <span className="text-[15px] font-bold text-blue">Edit</span>
        </div>
      </AppCard>
      {readyOpen ? <ReadyMessageSheet state={state} nextOrder={1001} onClose={() => setReadyOpen(false)} /> : null}

      {/* Subscription row (manage / cancel the plan) — also while a cancelled
          plan still runs, so the owner can see until when. */}
      {pay.hasActive || graceCancelled ? (
        <AppCard onClick={nav.openSubscription}>
          <div className="flex w-full items-center justify-between p-4">
            <span className="flex min-w-0 flex-col">
              <span className="text-[16px] font-bold">
                {billing?.subscription?.plan === "annual" ? "Yearly" : "Monthly"} plan
                {graceCancelled ? <span className="text-orangetext"> · Cancelled</span> : null}
              </span>
              <span className="text-[13px] text-muted">
                {graceCancelled
                  ? graceUntil ? `Works till ${AppDate.plain(graceUntil.slice(0, 10))}` : "Works till the end of the paid period"
                  : "Unlimited orders"}
              </span>
            </span>
            <span className="text-muted"><IcChevronRight size={20} /></span>
          </div>
        </AppCard>
      ) : null}

      {/* Phone */}
      <AppCard>
        <div className="flex w-full justify-between p-4">
          <span className="text-[15px] font-semibold text-muted">Phone</span>
          <span className="text-[15px] font-bold">+91 {shop.phone}</span>
        </div>
      </AppCard>

      {/* Coming later */}
      <AppCard bg="var(--color-neutralfill)" borderColor="var(--color-neutralfill)">
        <div className="flex flex-col gap-1 p-4">
          <span className="text-[13px] font-bold text-muted">Coming later</span>
          <span className="text-[14px] text-inksecondary">staff logins · Hindi</span>
        </div>
      </AppCard>

      <button type="button" onClick={() => { if (!loggingOut) setAskLogout(true); }} className="flex h-[52px] w-full items-center justify-center">
        <span className="text-[15px] font-bold text-orangetext">
          {loggingOut ? "Logging out…" : "Log out / restart"}
        </span>
      </button>

      {askLogout && (
        <AppSheet title="Log out?" subtitle="Your orders and khata stay saved. Log in with the same number to see them again." onDismiss={() => setAskLogout(false)}>
          <div className="flex gap-2">
            <button type="button" onClick={() => setAskLogout(false)} className="h-[48px] flex-1 rounded-[14px] bg-neutralfill text-[15px] font-bold text-inksecondary">Not now</button>
            <button type="button" onClick={() => { setAskLogout(false); void doLogout(); }} className="h-[48px] flex-1 rounded-[14px] bg-orange text-[15px] font-bold text-white">Log out</button>
          </div>
        </AppSheet>
      )}
    </div>
  );
}
