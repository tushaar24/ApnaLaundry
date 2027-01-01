"use client";

import * as AppDate from "@/core/appdate";
import type { LaundryTag } from "@/domain/laundryTags";

/**
 * Draws laundry tags as SVG, black on white: the preview and the printed page
 * are the same drawing. Text stays text (not a picture), so the printer's own
 * driver draws it sharp at any resolution, and Hindi names print too.
 *
 * Upright tags look like the app's (print/TagRender.kt). A tag wider than it
 * is long gets two columns instead, or its text would be too small to read.
 */

const FONT = "Arial, Helvetica, 'Noto Sans', 'Nirmala UI', sans-serif";
/** Drawing units per mm: one dot of a 203 dpi label printer. */
const U = 8;

interface Box { svg: string; w: number; h: number }

let ctx: CanvasRenderingContext2D | null = null;
function textWidth(text: string, size: number, bold: boolean): number {
  ctx ??= document.createElement("canvas").getContext("2d");
  if (!ctx) return text.length * size * 0.6;
  ctx.font = `${bold ? 700 : 500} ${size}px ${FONT}`;
  return ctx.measureText(text).width;
}

const esc = (s: string) => s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
const r = (n: number) => Math.round(n * 100) / 100;

function ellipsize(text: string, size: number, bold: boolean, avail: number): string {
  if (textWidth(text, size, bold) <= avail) return text;
  const chars = [...text];
  while (chars.length > 1 && textWidth(`${chars.join("").trimEnd()}…`, size, bold) > avail) chars.pop();
  return `${chars.join("").trimEnd()}…`;
}

const ASCENT = 0.93;
const LINE = 1.17;

/** A column of centred lines, `w` wide; `s` scales every size. */
class Column {
  y = 0;
  out = "";
  constructor(readonly x: number, readonly w: number, readonly s: number) {}

  /** `whole` = never cut (order number, count): the text gets smaller instead. */
  line(text: string, size: number, bold: boolean, opts: { whole?: boolean; min?: number; gap?: number } = {}) {
    const t = text.replace(/\s+/g, " ").trim();
    if (!t) return;
    let px = size * this.s;
    const need = textWidth(t, px, bold);
    if (need > this.w) px = Math.max(px * (this.w / need) * 0.99, opts.whole ? 0 : (opts.min ?? size) * this.s);
    const shown = opts.whole ? t : ellipsize(t, px, bold, this.w);
    this.out += `<text x="${r(this.x + this.w / 2)}" y="${r(this.y + px * ASCENT)}" font-size="${r(px)}" font-weight="${bold ? 700 : 500}" text-anchor="middle">${esc(shown)}</text>`;
    this.y += px * LINE + (opts.gap ?? 0) * this.s;
  }

  /** [ DC ], and a filled [EXPRESS] beside it on rush orders (under it where the tag is narrow). */
  boxes(t: LaundryTag, size: number) {
    const labels = [t.code, t.express ? "EXPRESS" : ""].filter(Boolean);
    if (labels.length === 0) return;
    const s = this.s;
    const px = size * s;
    const gap = 10 * s;
    const wide = (l: string) => Math.max(textWidth(l, px, true) + 32 * s, 100 * s);
    const rows = labels.reduce((a, l) => a + wide(l), gap * (labels.length - 1)) <= this.w ? [labels] : labels.map((l) => [l]);
    const h = px * LINE + 14 * s;
    const stroke = 3 * s;
    this.y += 8 * s;
    rows.forEach((row) => {
      const widths = row.map((l) => Math.min(wide(l), this.w));
      let x = this.x + (this.w - widths.reduce((a, b) => a + b, 0) - gap * (row.length - 1)) / 2;
      row.forEach((label, i) => {
        const filled = t.express && label === "EXPRESS";
        // A long code ("DC+WI+WF") gets smaller, never cut.
        const p = Math.min(px, px * ((widths[i] - 12 * s) / textWidth(label, px, true)));
        this.out += `<rect x="${r(x + stroke / 2)}" y="${r(this.y + stroke / 2)}" width="${r(widths[i] - stroke)}" height="${r(h - stroke)}" stroke="#000" stroke-width="${r(stroke)}" fill="${filled ? "#000" : "none"}"/>`;
        this.out += `<text x="${r(x + widths[i] / 2)}" y="${r(this.y + h / 2 + p * 0.36)}" font-size="${r(p)}" font-weight="700" text-anchor="middle"${filled ? ' fill="#fff"' : ""}>${esc(label)}</text>`;
        x += widths[i] + gap;
      });
      this.y += h + 6 * s;
    });
    this.y += 2 * s;
  }
}

function dates(t: LaundryTag): string {
  return [AppDate.dayMonth(t.date, true), t.due ? `Due ${AppDate.dayMonth(t.due)}` : ""].filter(Boolean).join(" · ");
}

function services(c: Column, t: LaundryTag, size: number) {
  t.services.slice(0, 4).forEach((s) => c.line(s, size, false, { min: size * 0.8 }));
  if (t.services.length > 4) c.line(`+${t.services.length - 4} more`, size, false);
}

/** The app's tag, `w` units wide, as tall as it needs. */
function upright(t: LaundryTag, w: number): Box {
  const s = w / 384;
  const c = new Column(10 * s, w - 20 * s, s);
  c.y = 6 * s;
  c.line(t.shop, 24, true, { gap: 4 });
  c.line(t.customer.toUpperCase(), 27, true, { min: 22 });
  c.line(`#${t.orderNo}`, 54, true, { whole: true });
  c.line(dates(t), 24, false, { whole: true });
  c.boxes(t, 32);
  c.line(t.item, 30, false, { min: 23 });
  services(c, t, 24);
  c.line(t.note ? `Note: ${t.note}` : "", 22, false);
  c.line(t.count, 54, true, { whole: true });
  return { svg: c.out, w, h: c.y + 4 * s };
}

/** Two columns: what the eye looks for on the left, the words on the right. */
function wideTag(t: LaundryTag, w: number, h: number): Box {
  const at = (s: number) => {
    const pad = 10 * s;
    const left = (w - 3 * pad) * 0.44;
    const a = new Column(pad, left, s);
    a.line(`#${t.orderNo}`, 54, true, { whole: true });
    a.boxes(t, 32);
    a.line(t.count, 50, true, { whole: true });
    const b = new Column(2 * pad + left, w - 3 * pad - left, s);
    b.line(t.shop, 22, true, { min: 18 });
    b.line(t.customer.toUpperCase(), 27, true, { min: 21 });
    b.line(t.item, 28, false, { min: 21 });
    services(b, t, 23);
    b.line(dates(t), 21, false, { whole: true });
    b.line(t.note ? `Note: ${t.note}` : "", 20, false);
    return { a, b, tall: Math.max(a.y, b.y) };
  };
  let s = w / 430;
  let d = at(s);
  // Long texts shrink, so the height isn't exactly in step with the scale: try again until it fits.
  for (let i = 0; i < 12 && d.tall > h; i++) { s *= Math.min(0.98, h / d.tall); d = at(s); }
  const mid = (c: Column) => `<g transform="translate(0 ${r((h - c.y) / 2)})">${c.out}</g>`;
  return { svg: mid(d.a) + mid(d.b), w, h };
}

/** One tag filling a `wMm` × `hMm` label, turned on its side when the label is a long strip. */
function fixedTag(t: LaundryTag, wMm: number, hMm: number): string {
  const M = 1 * U; // label printers can't reach the very edge
  const turned = hMm / wMm >= 1.5;
  const W = (turned ? hMm : wMm) * U;
  const H = (turned ? wMm : hMm) * U;
  const iw = W - 2 * M;
  const ih = H - 2 * M;
  let inner: string;
  if (iw / ih >= 1.3) inner = `<g transform="translate(${M} ${M})">${wideTag(t, iw, ih).svg}</g>`;
  else {
    const b = upright(t, iw);
    const k = Math.min(1, ih / b.h);
    inner = `<g transform="translate(${r(M + (iw - iw * k) / 2)} ${r(M + (ih - b.h * k) / 2)}) scale(${Math.round(k * 1e4) / 1e4})">${b.svg}</g>`;
  }
  return turned ? `<g transform="translate(${wMm * U} 0) rotate(90)">${inner}</g>` : inner;
}

function svg(inner: string, wMm: number, hMm: number): string {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${r(wMm * U)} ${r(hMm * U)}" font-family="${FONT}" fill="#000" style="display:block;width:${r(wMm)}mm;height:${r(hMm)}mm">${inner}</svg>`;
}

/** The printer the owner has, and its paper. */
export type TagPaper =
  | { kind: "tag"; w: number; h: number } // label / tag printer: the tag's size in mm
  | { kind: "roll"; w: 58 | 80 } // bill printer: a roll, each tag as long as it needs
  | { kind: "a4" }; // any printer: many tags on a sheet, to cut

export interface TagPages {
  /** The paper, in mm, and every page's drawing. */
  w: number;
  h: number;
  pages: string[];
  /** One tag alone, for the preview. */
  sample: string;
  sampleW: number;
  sampleH: number;
}

const A4 = { w: 210, h: 297, margin: 8, cols: 4 };

export function tagPages(tags: LaundryTag[], paper: TagPaper): TagPages {
  if (paper.kind === "tag") {
    const pages = tags.map((t) => svg(fixedTag(t, paper.w, paper.h), paper.w, paper.h));
    return { w: paper.w, h: paper.h, pages, sample: pages[0] ?? "", sampleW: paper.w, sampleH: paper.h };
  }
  if (paper.kind === "roll") {
    // A 58 mm roll prints 48 mm of its width, an 80 mm roll 72 mm.
    const iw = (paper.w === 58 ? 48 : 72) * U;
    const drawn = tags.map((t) => upright(t, iw));
    // One length for all of them: a print job has one paper size.
    const h = Math.ceil(Math.max(0, ...drawn.map((d) => d.h)) / U) + 4;
    const pages = drawn.map((d) => {
      const cut = h * U - 8;
      return svg(
        `<g transform="translate(${(paper.w * U - iw) / 2} 8)">${d.svg}</g><path d="M0 ${cut}H${paper.w * U}" stroke="#000" stroke-width="3" stroke-dasharray="10 8"/>`,
        paper.w, h,
      );
    });
    return { w: paper.w, h, pages, sample: pages[0] ?? "", sampleW: paper.w, sampleH: h };
  }
  const cw = (A4.w - 2 * A4.margin) / A4.cols;
  const drawn = tags.map((t) => upright(t, (cw - 3) * U));
  const ch = Math.max(1, ...drawn.map((d) => d.h / U + 3));
  const rows = Math.max(1, Math.floor((A4.h - 2 * A4.margin) / ch));
  const cell = (d: Box) =>
    `<rect width="${r(cw * U)}" height="${r(ch * U)}" fill="none" stroke="#000" stroke-width="1.5" stroke-dasharray="8 8"/>` +
    `<g transform="translate(12 ${r((ch * U - d.h) / 2)})">${d.svg}</g>`;
  const pages: string[] = [];
  for (let i = 0; i < drawn.length; i += rows * A4.cols) {
    const inner = drawn.slice(i, i + rows * A4.cols).map((d, j) =>
      `<g transform="translate(${r((A4.margin + (j % A4.cols) * cw) * U)} ${r((A4.margin + Math.floor(j / A4.cols) * ch) * U)})">${cell(d)}</g>`).join("");
    pages.push(svg(inner, A4.w, A4.h));
  }
  return { w: A4.w, h: A4.h, pages, sample: drawn[0] ? svg(cell(drawn[0]), cw, ch) : "", sampleW: cw, sampleH: ch };
}

/** The document the browser prints: one page per drawing, on paper of exactly that size. */
export function tagDocument(p: TagPages, title: string): string {
  return `<!doctype html><html><head><meta charset="utf-8"><title>${esc(title)}</title><style>
@page{size:${p.w}mm ${p.h}mm;margin:0}
html,body{margin:0;padding:0;background:#fff;-webkit-print-color-adjust:exact;print-color-adjust:exact}
.p{width:${p.w}mm;height:${r(p.h - 0.2)}mm;overflow:hidden;break-after:page;break-inside:avoid}
.p:last-child{break-after:auto}
</style></head><body>${p.pages.map((s) => `<div class="p">${s}</div>`).join("")}</body></html>`;
}

/** Opens the browser's print window with only the tags in it (a hidden frame, so none of the site prints). */
export function printTags(p: TagPages, title: string): void {
  document.getElementById("tag-print")?.remove();
  const frame = document.createElement("iframe");
  frame.id = "tag-print";
  frame.setAttribute("aria-hidden", "true");
  frame.tabIndex = -1;
  frame.style.cssText = "position:fixed;right:0;bottom:0;width:0;height:0;border:0";
  frame.onload = () => {
    const w = frame.contentWindow;
    if (!w) return;
    w.focus();
    w.print();
  };
  frame.srcdoc = tagDocument(p, title);
  document.body.appendChild(frame);
}
