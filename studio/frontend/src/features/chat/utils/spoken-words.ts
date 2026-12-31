// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Turns what is written for the eye into what somebody would say who tells you about it. */

const HASH = /^(?=.*\d)(?=.*[a-f])[\da-f]{7,40}$/;
const PLACE = /(?::\d+(?:-\d+)?){1,2}$/;
const PATH = /^(?:[a-z]:)?[^\s:]*[\\/][^\s:]+$/i;
const SHORT_COMMAND = /^[\w./@ -]{1,40}$/;

/** `parseUserInput`, `user_input` and `user-input` as words. Names in one case stay as they are. */
function nameAsWords(name: string): string {
  return name
    .replace(/([a-z\d])([A-Z])/g, (_, before: string, after: string) => `${before} ${after.toLowerCase()}`)
    .replace(/(?<=[\p{L}\d])[_-]+(?=[\p{L}\d])/gu, " ");
}

/** A piece of code inside a sentence: the file without its folders, the function without its brackets. */
export function codeAsWords(code: string): string {
  const text = code.trim().replace(PLACE, "");
  if (HASH.test(text)) return "";
  if (PATH.test(text) && !/^\/\w+$/.test(text)) {
    return nameAsWords(text.split(/[\\/]/).filter(Boolean).pop() ?? "");
  }
  return nameAsWords(text)
    .replace(/[()[\]{}<>;$"'|]+/g, " ")
    .replace(/\s+([,.])/g, "$1")
    .trim();
}

/** What is said of a block of code: a short command, as somebody would name it, and nothing of a longer one. */
export function blockAsWords(block: string): string {
  const line = block.trim().replace(/^\$ /, "");
  if (!SHORT_COMMAND.test(line)) return "";
  return line.split(" ").map(codeAsWords).join(" ");
}

const ENGLISH = /\b(?:the|and|is|are|was|to|of|it|you|that|with|for|not|this|now)\b/gi;

const isEnglish = (text: string) => (text.match(ENGLISH)?.length ?? 0) * 12 >= (text.match(/\S+/g)?.length ?? 0);

const UNITS: [RegExp, string][] = [
  // cart.py, github.com; not e.g. or 2.7.3.
  [/(\w{2,})\.(?=[a-z]{2,5}\b)/g, "$1 dot "],
  [/(\d)\s?tok(?:ens)?\/s\b/g, "$1 tokens per second"],
  [/(\d)\s?ms\b/g, "$1 milliseconds"],
  [/(\d)\s?KB\b/g, "$1 kilobytes"],
  [/(\d)\s?MB\b/g, "$1 megabytes"],
  [/(\d)\s?GB\b/g, "$1 gigabytes"],
  [/\s?(?:→|->|=>)\s?/g, " to "],
  [/≥\s?/g, "at least "],
  [/≤\s?/g, "at most "],
  [/[~≈]\s?(?=\d)/g, "about "],
  [/(\d)\s?×\s?(?=\d)/g, "$1 times "],
  [/(\d)×/g, "$1 times"],
];

/** The finished words: addresses by their site, and in English signs and units in full. */
export function proseAsWords(text: string): string {
  const said = text.replace(/https?:\/\/(?:www\.)?([^\s/:?#)]+)[^\s)]*/g, "$1").replace(/\((?:\s|,)*\)/g, "");
  return isEnglish(said) ? UNITS.reduce((words, [sign, name]) => words.replace(sign, name), said) : said;
}
