"use client";

import { useEffect, useMemo, useState } from "react";
import type { LaundryState } from "@/domain/models";
import * as Sel from "@/domain/selectors";
import { pieceCount, tagForOrder, tagsPerPiece } from "@/domain/laundryTags";
import { Analytics } from "@/analytics/events";
import { FieldBox, PillChip, PrimaryButton } from "../basics";
import { AppSheet } from "../sheet";
import { printTags, tagPages, type TagPaper } from "../tagRender";

/**
 * Print tags from a computer: through the browser's print window, so on any
 * printer the computer already prints on. (The app's own Print tags talks to
 * the printer itself: ui/sheets/PrintTagsSheet.kt.)
 */

interface Saved { kind: TagPaper["kind"]; w: number; h: number; roll: 58 | 80; perPiece: boolean }

const KEY = "al_tag_printer"; // this computer's printer: not synced, kept on logout
const SIZES: [number, number][] = [[50, 50], [50, 25], [25, 50]];
const MIN = 15;
const MAX = { w: 110, h: 150 };
const START: Saved = { kind: "tag", w: 50, h: 50, roll: 58, perPiece: true };

const fits = (n: unknown, max: number): n is number => typeof n === "number" && n >= MIN && n <= max;

function load(): Saved {
  try {
    const s = JSON.parse(localStorage.getItem(KEY) ?? "null") as Partial<Saved> | null;
    if (!s) return START;
    return {
      kind: s.kind === "roll" || s.kind === "a4" ? s.kind : "tag",
      w: fits(s.w, MAX.w) ? s.w : START.w,
      h: fits(s.h, MAX.h) ? s.h : START.h,
      roll: s.roll === 80 ? 80 : 58,
      perPiece: s.perPiece !== false,
    };
  } catch {
    return START;
  }
}

export function PrintTagsSheet({
  state, orderId, from, onDismiss,
}: { state: LaundryState; orderId: number; from: string; onDismiss: () => void }) {
  const o = Sel.order(state, orderId);
  const [saved, setSaved] = useState<Saved>(load);
  const isPreset = SIZES.some(([w, h]) => w === saved.w && h === saved.h);
  const [other, setOther] = useState(!isPreset);
  const [width, setWidth] = useState(String(saved.w));
  const [length, setLength] = useState(String(saved.h));
  const [opened, setOpened] = useState(false);

  const keep = (change: Partial<Saved>) => setSaved((s) => ({ ...s, ...change }));
  useEffect(() => {
    try { localStorage.setItem(KEY, JSON.stringify(saved)); } catch { /* private window: asked again next time */ }
  }, [saved]);

  const w = other ? parseFloat(width) : saved.w;
  const h = other ? parseFloat(length) : saved.h;
  const sizeOk = saved.kind !== "tag" || (fits(w, MAX.w) && fits(h, MAX.h));

  const tags = useMemo(() => {
    if (!o) return [];
    const c = Sel.customer(state, o.custId);
    return saved.perPiece ? tagsPerPiece(state.shop, o, c) : [tagForOrder(state.shop, o, c)];
  }, [state, o, saved.perPiece]);
  const pages = useMemo(() => {
    if (!sizeOk || tags.length === 0) return null;
    const paper: TagPaper = saved.kind === "tag" ? { kind: "tag", w, h } : saved.kind === "roll" ? { kind: "roll", w: saved.roll } : { kind: "a4" };
    return tagPages(tags, paper);
  }, [tags, saved.kind, saved.roll, sizeOk, w, h]);

  if (!o) return null;
  const c = Sel.customer(state, o.custId);
  const n = tags.length;

  function print() {
    if (!o || !pages) return;
    printTags(pages, `Tags ${Sel.orderNo(o)}`);
    setOpened(true);
    const paper = saved.kind === "tag" ? `tag ${w}x${h}` : saved.kind === "roll" ? `${saved.roll}mm` : "a4";
    Analytics.tagsPrintOpened(o.id, n, saved.perPiece ? "piece" : "order", paper, from);
  }

  function typeSize(nextW: string, nextH: string) {
    setWidth(nextW);
    setLength(nextH);
    const a = parseFloat(nextW);
    const b = parseFloat(nextH);
    if (fits(a, MAX.w) && fits(b, MAX.h)) keep({ w: a, h: b });
  }

  return (
    <AppSheet title="Print tags" subtitle={`${c.name} · #${Sel.orderNo(o)}`} onDismiss={onDismiss}>
      <div className="flex flex-col gap-4">
        <div className="w-full rounded-xl bg-bluelight p-3.5 text-[14px] font-semibold text-bluetext lg:hidden">
          Tags print from a computer. Open mylaundry.work on the PC or laptop your printer is connected to.
        </div>

        <Choice title="Your printer">
          <PillChip label="Tag printer" selected={saved.kind === "tag"} onClick={() => keep({ kind: "tag" })} />
          <PillChip label="Bill printer" selected={saved.kind === "roll"} onClick={() => keep({ kind: "roll" })} />
          <PillChip label="Normal A4 printer" selected={saved.kind === "a4"} onClick={() => keep({ kind: "a4" })} />
        </Choice>

        {saved.kind === "tag" ? (
          <Choice title="Size of one tag (width × length)">
            {SIZES.map(([a, b]) => (
              <PillChip
                key={`${a}x${b}`}
                label={`${a} × ${b} mm`}
                selected={!other && saved.w === a && saved.h === b}
                onClick={() => { setOther(false); setWidth(String(a)); setLength(String(b)); keep({ w: a, h: b }); }}
              />
            ))}
            <PillChip label="Other size" selected={other} onClick={() => setOther(true)} />
            {other ? (
              <div className="flex w-full gap-2 pt-1">
                <FieldBox className="min-w-0 flex-1" value={width} onChange={(v) => typeSize(v, length)} suffix="mm" inputMode="decimal" inputProps={{ "aria-label": "Width of the tag in mm" }} />
                <span className="self-center text-[16px] font-bold text-muted">×</span>
                <FieldBox className="min-w-0 flex-1" value={length} onChange={(v) => typeSize(width, v)} suffix="mm" inputMode="decimal" inputProps={{ "aria-label": "Length of the tag in mm" }} />
              </div>
            ) : null}
            {!sizeOk ? (
              <span className="w-full text-[13px] font-semibold text-orangetext">
                Width {MIN} to {MAX.w} mm, length {MIN} to {MAX.h} mm.
              </span>
            ) : null}
          </Choice>
        ) : saved.kind === "roll" ? (
          <Choice title="Paper size">
            <PillChip label="2 inch · 58 mm" selected={saved.roll === 58} onClick={() => keep({ roll: 58 })} />
            <PillChip label="3 inch · 80 mm" selected={saved.roll === 80} onClick={() => keep({ roll: 80 })} />
          </Choice>
        ) : null}

        <Choice title="How many tags?">
          <PillChip label={`One for each cloth · ${pieceCount(o)}`} selected={saved.perPiece} onClick={() => keep({ perPiece: true })} />
          <PillChip label="One for the order" selected={!saved.perPiece} onClick={() => keep({ perPiece: false })} />
        </Choice>

        {pages ? (
          <div className="flex flex-col gap-1.5">
            <span className="text-[13px] font-semibold text-muted">
              {n > 1 ? `Tag 1 of ${n} looks like this` : "Your tag looks like this"}
            </span>
            <div className="flex w-full justify-center rounded-xl border border-cardborder bg-neutralfill p-4">
              <div
                role="img"
                aria-label={`Tag for order #${Sel.orderNo(o)}`}
                className="bg-white [&>svg]:!h-full [&>svg]:!w-full"
                style={{ width: `min(100%, ${(240 * pages.sampleW) / Math.max(pages.sampleW, pages.sampleH)}px)`, aspectRatio: `${pages.sampleW} / ${pages.sampleH}` }}
                // Made by tagRender: every text in it is escaped there.
                dangerouslySetInnerHTML={{ __html: pages.sample }}
              />
            </div>
          </div>
        ) : null}

        <PrimaryButton h={56} disabled={!pages} onClick={print}>
          {n === 1 ? "Print 1 tag" : `Print ${n} tags`}
        </PrimaryButton>

        <details className="w-full rounded-xl border border-cardborder bg-card p-3.5 text-[14px] text-inksecondary" open={opened}>
          <summary className="cursor-pointer font-bold text-ink">{opened ? "Not printing right?" : "Printing for the first time?"}</summary>
          <ol className="mt-2 flex list-decimal flex-col gap-1.5 pl-5">
            <li>Connect the printer to this computer and install its driver. If other programs already print on it, this is done.</li>
            <li>In the print window, choose your printer under Destination.</li>
            {saved.kind === "a4" ? (
              <li>Open More settings: Paper size A4, Scale 100.</li>
            ) : (
              <li>
                Open More settings: Margins None, Scale 100.{" "}
                {saved.kind === "tag" && sizeOk
                  ? `If the tag comes out cut, small or on the wrong place, set the paper (label) size to ${w} × ${h} mm in the printer's own settings on the computer.`
                  : "If the tag comes out small, choose the roll paper in the printer's own settings on the computer."}
              </li>
            )}
            {n > 1 && saved.kind !== "a4" ? <li>To print one tag again, type its number under Pages.</li> : null}
          </ol>
        </details>
      </div>
    </AppSheet>
  );
}

function Choice({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <div className="flex flex-col gap-2">
      <span className="text-[15px] font-bold">{title}</span>
      <div className="flex flex-wrap gap-1.5">{children}</div>
    </div>
  );
}
