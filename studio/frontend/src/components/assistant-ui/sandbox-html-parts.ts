// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

// A page's frame may load nothing by address, so the stylesheets and scripts beside it go into the page.

import type { DefaultTreeAdapterMap } from "parse5";
import { sandboxFilePath } from "./sandbox-files.ts";
import { embedSandboxImages, imageAddress, pageFolder, RASTER, relativeFile } from "./sandbox-html-images.ts";
import type { SandboxHtmlTarget } from "./sandbox-html-open.ts";

const MAX_PARTS = 64;
const MAX_PART_BYTES = 8 * 1024 * 1024;
const MAX_IMAGE_BYTES = 16 * 1024 * 1024;
const DEADLINE_MS = 3_000;
/** Of a script's attributes, those that only speak of the file it came from. */
const OF_THE_FILE = new Set(["src", "async", "defer", "integrity", "crossorigin", "nonce"]);
const CSS_ADDRESS = /url\(\s*(["']?)([^"')]+)\1\s*\)/gi;

type Element = DefaultTreeAdapterMap["element"];
type Part = { kind: "style" | "script"; path: string; start: number; end: number; attrs: string; later: boolean };
type Options = { signal?: AbortSignal; maxBytes?: number; deadlineMs?: number };

const value = (node: Element, name: string) => node.attrs.find((attr) => attr.name === name)?.value;

function written(node: Element, keep: (name: string) => boolean): string {
  return node.attrs
    .filter(({ name }) => keep(name))
    .map(({ name, value: said }) => ` ${name}="${said.replaceAll("&", "&amp;").replaceAll('"', "&quot;")}"`)
    .join("");
}

function partOf(node: Element): Part | null {
  const at = node.sourceCodeLocation;
  if (!at) return null;
  const place = { start: at.startOffset, end: at.endOffset };
  if (node.tagName === "link") {
    const rel = (value(node, "rel") ?? "").toLowerCase().split(/\s+/);
    const path = relativeFile(value(node, "href") ?? "", /\.css$/i);
    if (!path || !rel.includes("stylesheet") || rel.includes("alternate")) return null;
    return { ...place, kind: "style", path, attrs: written(node, (name) => name === "media"), later: false };
  }
  if (node.tagName !== "script") return null;
  const path = relativeFile(value(node, "src") ?? "", /\.m?js$/i);
  if (!path) return null;
  // A module waits for the page by itself. Anything else that would have waited goes to the end of it.
  const later = value(node, "type") !== "module" && (value(node, "defer") ?? value(node, "async")) !== undefined;
  return { ...place, kind: "script", path, attrs: written(node, (name) => !OF_THE_FILE.has(name)), later };
}

async function partsOf(html: string): Promise<{ parts: Part[]; bodyEnd: number }> {
  const { parse } = await import("parse5");
  const nodes: DefaultTreeAdapterMap["node"][] = [parse(html, { sourceCodeLocationInfo: true })];
  const parts: Part[] = [];
  let bodyEnd = html.length;
  for (let node = nodes.pop(); node; node = nodes.pop()) {
    if ("childNodes" in node) nodes.push(...node.childNodes);
    if (!("tagName" in node)) continue;
    if (node.tagName === "base" && value(node, "href") !== undefined) return { parts: [], bodyEnd };
    if (node.tagName === "body") bodyEnd = node.sourceCodeLocation?.endTag?.startOffset ?? bodyEnd;
    const part = partOf(node);
    if (part) parts.push(part);
  }
  return { parts: parts.sort((a, b) => a.start - b.start).slice(0, MAX_PARTS), bodyEnd };
}

/** Its address would lead nowhere from the frame, and be told as a page of the internet that was held back. */
const missing = (path: string) =>
  `<script>console.warn(${JSON.stringify(`Could not load ${path}`).replaceAll("<", "\\u003c")})</script>`;

/** The page with its own stylesheets and scripts inside it. What cannot be read is named in the page's console. */
export async function embedSandboxParts(
  html: string,
  { sessionId, file }: SandboxHtmlTarget,
  fetchFile: typeof fetch,
  { signal, maxBytes = MAX_PART_BYTES, deadlineMs = DEADLINE_MS }: Options = {},
): Promise<string> {
  const folder = pageFolder(file);
  if (folder === null || !/<(?:link|script)[\s/]/i.test(html)) return html;
  const { parts, bodyEnd } = await partsOf(html);
  if (parts.length === 0) return html;

  const stop = new AbortController();
  const abort = () => stop.abort();
  const timer = setTimeout(abort, deadlineMs);
  signal?.addEventListener("abort", abort);
  if (signal?.aborted) abort();
  const stopped = new Promise<void>((resolve) => stop.signal.addEventListener("abort", () => resolve()));
  let room = Math.min(maxBytes, MAX_PART_BYTES);
  let imageRoom = Math.min(maxBytes, MAX_IMAGE_BYTES);
  const read = (path: string) => fetchFile(sandboxFilePath(sessionId, `${folder}${path}`), { signal: stop.signal });

  /** A stylesheet's own pictures: their addresses start at the stylesheet, not at the page. */
  async function withImages(css: string, from: string): Promise<string> {
    const beside = from.slice(0, from.lastIndexOf("/") + 1);
    const found = new Map<string, string>();
    const wanted = new Set([...css.matchAll(CSS_ADDRESS)].map((match) => match[2]));
    await Promise.all(
      [...wanted].map(async (address) => {
        const path = relativeFile(address, RASTER);
        if (!path) return;
        const url = await read(`${beside}${path}`)
          .then((response) => imageAddress(response, (size) => size <= imageRoom && (imageRoom -= size) >= 0))
          .catch(() => null);
        if (url) found.set(address, url);
      }),
    );
    return css.replace(CSS_ADDRESS, (whole, _quote, address: string) => {
      const url = found.get(address);
      return url ? `url("${url}")` : whole;
    });
  }

  const texts = new Map<string, string>();
  async function load({ path, kind }: Part): Promise<void> {
    try {
      const response = await read(path);
      const size = Number(response.headers.get("content-length"));
      if (!response.ok || !Number.isSafeInteger(size) || size > room) {
        await response.body?.cancel();
        return;
      }
      room -= size;
      const text = await response.text();
      texts.set(path, kind === "style" ? await withImages(text, path) : text);
    } catch {
      // Named as missing below.
    }
  }
  try {
    const once = [...new Map(parts.map((part) => [part.path, part])).values()];
    await Promise.race([Promise.all(once.map(load)), stopped]);
  } finally {
    clearTimeout(timer);
    signal?.removeEventListener("abort", abort);
  }

  const patches: { start: number; end: number; text: string }[] = [];
  let waiting = "";
  for (const { kind, path, start, end, attrs, later } of parts) {
    const text = texts.get(path);
    if (text === undefined) {
      patches.push({ start, end, text: missing(path) });
      continue;
    }
    const inside =
      kind === "style"
        ? `<style${attrs}>${text.replace(/<\/(?=style)/gi, "<\\/")}</style>`
        : `<script${attrs}>${text.replace(/<\/(?=script)/gi, "<\\/").replaceAll("<!--", "<\\!--")}</script>`;
    if (later) waiting += inside;
    patches.push({ start, end, text: later ? "" : inside });
  }
  if (waiting) patches.push({ start: bodyEnd, end: bodyEnd, text: waiting });
  let result = "";
  let offset = 0;
  for (const { start, end, text } of patches.sort((a, b) => a.start - b.start)) {
    result += html.slice(offset, start) + text;
    offset = end;
  }
  return result + html.slice(offset);
}

/** A page made of several files as one. */
export async function embedSandboxFiles(
  html: string,
  target: SandboxHtmlTarget,
  fetchFile: typeof fetch,
  options: Options = {},
): Promise<string> {
  const began = Date.now();
  const page = await embedSandboxParts(html, target, fetchFile, options);
  const left = (options.deadlineMs ?? DEADLINE_MS) - (Date.now() - began);
  return embedSandboxImages(page, target, fetchFile, { ...options, deadlineMs: Math.max(0, left) });
}
