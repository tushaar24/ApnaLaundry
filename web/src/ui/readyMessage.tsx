"use client";

import { useState } from "react";
import { cleanReadyLine, READY_LINE_MAX, sampleOrder } from "@/domain/billDetails";
import { statusMessage } from "@/domain/statusMessage";
import type { LaundryState } from "@/domain/models";
import * as Repo from "@/data/repository";
import { AppSheet } from "./sheet";
import { EditorFooter } from "./onboarding/billFields";

/** The last line of "your clothes are ready", in the owner's own words. Port of ui/screens/settings/ReadyMessage.kt. */
export function ReadyMessageSheet({ state, nextOrder, onClose }: { state: LaundryState; nextOrder: number; onClose: () => void }) {
  const { shop } = state;
  const [line, setLine] = useState(shop.readyLine);
  const save = (v: string) => { Repo.setReadyLine(v); onClose(); };
  const sample = { ...sampleOrder(state.services, shop.expressPct, nextOrder), status: "READY" as const };
  return (
    <AppSheet
      title="Order ready message"
      subtitle="Customers get this on WhatsApp when their clothes are ready. Write the last line in your own words."
      onDismiss={onClose}
    >
      <p className="rounded-xl bg-neutralfill p-3.5 text-[14px] font-medium">
        {statusMessage({ name: shop.name, readyLine: cleanReadyLine(line) }, "Priya", sample).replace(/\*/g, "")}
      </p>
      <label htmlFor="ready-line" className="mt-4 block text-[13px] font-bold text-inksecondary">Last line</label>
      <textarea
        id="ready-line"
        value={line}
        onChange={(e) => setLine(e.target.value.slice(0, READY_LINE_MAX))}
        placeholder="You can collect them anytime."
        rows={3}
        className="mt-1.5 w-full resize-none rounded-xl border-[1.5px] border-fieldborder bg-card px-3.5 py-3 text-[15px] font-medium text-ink placeholder:text-muted"
      />
      <p className="mt-1 flex justify-between gap-3 text-[13px] text-muted">
        <span>For home delivery, the message says when you will deliver instead of this line.</span>
        <span className="text-[12px] text-faint">{line.length}/{READY_LINE_MAX}</span>
      </p>
      <EditorFooter canRemove={shop.readyLine !== ""} onRemove={() => save("")} onDone={() => save(cleanReadyLine(line))} />
    </AppSheet>
  );
}
