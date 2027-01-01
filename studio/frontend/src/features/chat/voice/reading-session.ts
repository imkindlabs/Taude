// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

/** Reads one text aloud, piece by piece: it can be paused, moved and sped up, and the text may still be growing. */

import { splitIntoSentences } from "./speech-text.ts";
import { planTtsChunk } from "./tts-chunk-plan.ts";

/** How loud a piece is from its start to its end, 0 to 1. */
export type Loudness = readonly number[];

interface Told {
  ended: () => void;
  failed: (error: unknown) => void;
}

/** One piece while it is heard. Seconds are always those of normal speed. */
export interface Playing {
  at: () => number;
  pause: () => void;
  resume: () => void;
  setRate: (rate: number) => void;
  stop: () => void;
}

/** One piece, ready to be heard. */
export interface ReadyPiece {
  /** Null from a voice that speaks by itself and has no recording. */
  seconds: number | null;
  wave: Loudness | null;
  start: (how: { from: number; seconds: number; rate: number; volume: number }, told: Told) => Playing;
  release: () => void;
}

export type MakePiece = (text: string, signal: AbortSignal) => ReadyPiece | Promise<ReadyPiece>;

/** An answer that is still being written. Only whole sentences are handed over, the last one when it is done. */
export interface LiveText {
  /** The question, which tells the language while there is little of the answer. */
  asked?: string;
  /** Another `part` is another beginning: what was said before a step is not the answer. */
  read: () => { part: number; sentences: readonly string[]; done: boolean };
}

export type ReadingPhase = "loading" | "playing" | "paused" | "waiting";
export type ReadingEnd = "finished" | "error" | "cancelled";

export interface ReadingView {
  phase: ReadingPhase;
  pieces: readonly { seconds: number; wave: Loudness | null }[];
  /** The piece that is heard, or about to be. */
  piece: number;
  /** Seconds of text that is written but not divided into pieces yet. */
  rest: number;
  writing: boolean;
  automatic: boolean;
  rate: number;
}

interface Piece {
  text: string;
  making?: Promise<ReadyPiece>;
  ready?: ReadyPiece;
  /** Kept when the sound itself is let go of. */
  seconds?: number;
  wave?: Loudness | null;
}

// An English voice says about 15 letters a second; the first piece that was heard corrects this.
const LETTERS_PER_SECOND = 15;
const LOOK_MS = 200;
/** Pieces kept behind the one that is heard, for going back. Older ones are made again. */
const KEPT_BEHIND = 12;
/** With this little left to hear, what is written so far is good enough for the next piece. */
const SOON_SECONDS = 2;

/** One sentence first for a fast start, then sentences merged to a budget. */
export function readAloudChunks(text: string, most?: number): string[] {
  const pending = splitIntoSentences(text);
  const chunks: string[] = [];
  while (pending.length > 0) {
    const take = planTtsChunk({ pending, first: chunks.length === 0, final: true, playing: false, waitedMs: 0, most });
    chunks.push(pending.splice(0, Math.max(1, take)).join(" "));
  }
  return chunks;
}

export class ReadingSession {
  readonly automatic: boolean;
  private make: MakePiece;
  private readonly most: number | undefined;
  private readonly volume: number;
  private readonly instead: ((error: unknown) => Promise<MakePiece | null>) | undefined;
  private readonly onStart: () => void;
  private readonly onEnd: (reason: ReadingEnd, error?: unknown) => void;

  private readonly live: LiveText | null;
  private part: number | null = null;
  /** The sentences of this part that already belong to a piece. */
  private taken: string[] = [];
  private pending: string[] = [];
  private timer: ReturnType<typeof setInterval> | undefined;
  private idleSince = Date.now();
  private written: boolean;

  private pieces: Piece[] = [];
  private index = 0;
  /** Where in the piece to go on, from 0 to 1. */
  private share = 0;
  private playing: Playing | null = null;
  private paused = false;
  private started = false;
  private over = false;
  /** Whatever was under way for an earlier place ends unheard. */
  private turn = 0;
  private rate: number;
  private readonly stop = new AbortController();
  private readonly listeners = new Set<() => void>();
  private shown: ReadingView | null = null;

  constructor(reading: {
    text: string | LiveText;
    make: MakePiece;
    most?: number;
    rate: number;
    volume: number;
    automatic?: boolean;
    /** Another voice for the rest, when this one can't. */
    instead?: (error: unknown) => Promise<MakePiece | null>;
    onStart: () => void;
    onEnd: (reason: ReadingEnd, error?: unknown) => void;
  }) {
    this.make = reading.make;
    this.most = reading.most;
    this.rate = reading.rate;
    this.volume = reading.volume;
    this.automatic = reading.automatic ?? false;
    this.instead = reading.instead;
    this.onStart = reading.onStart;
    this.onEnd = reading.onEnd;
    this.live = typeof reading.text === "string" ? null : reading.text;
    this.written = !this.live;
    if (typeof reading.text === "string") {
      this.pieces = readAloudChunks(reading.text, this.most).map((text) => ({ text }));
    } else {
      this.timer = setInterval(() => this.look(), LOOK_MS);
      this.take(reading.text.read());
      this.divide(false);
    }
  }

  /** Apart from making it, so whoever made it can be told at once. */
  begin(): void {
    if (this.pieces.length > 0) void this.go(0, 0);
    else if (this.written) this.end("finished");
  }

  // --- For the player ----------------------------------------------------------------------------------

  subscribe = (listener: () => void): (() => void) => {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  };

  view = (): ReadingView => {
    this.shown ??= {
      phase: this.paused ? "paused" : this.playing ? "playing" : this.index < this.pieces.length ? "loading" : "waiting",
      pieces: this.pieces.map((piece) => ({ seconds: this.secondsOf(piece), wave: piece.wave ?? null })),
      piece: this.index,
      rest: this.guess(this.pending.join(" ").length),
      writing: !this.written,
      automatic: this.automatic,
      rate: this.rate,
    };
    return this.shown;
  };

  /** Seconds from the beginning. */
  at(): number {
    const piece = this.pieces[this.index];
    const before = this.startOf(this.index);
    if (!piece) return before;
    const seconds = this.secondsOf(piece);
    return before + Math.min(seconds, this.playing ? this.playing.at() : this.share * seconds);
  }

  /** The sentence that is being said. */
  sentence(): string | null {
    const piece = this.pieces[this.index];
    if (!piece) return null;
    const sentences = splitIntoSentences(piece.text);
    let letters = ((this.at() - this.startOf(this.index)) / Math.max(0.1, this.secondsOf(piece))) * piece.text.length;
    for (const sentence of sentences) {
      letters -= sentence.length + 1;
      if (letters < 0) return sentence;
    }
    return sentences.at(-1) ?? null;
  }

  pause(): void {
    if (this.paused || this.over) return;
    this.paused = true;
    this.playing?.pause();
    this.changed();
  }

  resume(): void {
    if (!this.paused || this.over) return;
    this.paused = false;
    if (this.playing) this.playing.resume();
    else if (this.index < this.pieces.length) void this.go(this.index, this.share);
    else this.goOn();
    this.changed();
  }

  seek(seconds: number): void {
    if (this.over) return;
    while (this.pending.length > 0 && this.startOf(this.pieces.length) <= seconds) this.divide(true);
    if (this.pieces.length === 0) return;
    let index = 0;
    let left = Math.max(0, seconds);
    while (index < this.pieces.length - 1 && left >= this.secondsOf(this.pieces[index])) {
      left -= this.secondsOf(this.pieces[index]);
      index += 1;
    }
    void this.go(index, Math.min(0.98, left / Math.max(0.1, this.secondsOf(this.pieces[index]))));
  }

  setRate(rate: number): void {
    this.rate = rate;
    this.playing?.setRate(rate);
    this.changed();
  }

  cancel(): void {
    this.end("cancelled");
  }

  // --- Playing ------------------------------------------------------------------------------------------

  private async go(index: number, share: number): Promise<void> {
    this.turn += 1;
    const turn = this.turn;
    const gone = () => this.over || turn !== this.turn;
    this.playing?.stop();
    this.playing = null;
    this.index = index;
    this.share = share;
    this.changed();
    const piece = this.pieces[index];
    let ready: ReadyPiece;
    try {
      ready = await this.made(piece);
    } catch (error) {
      if (!gone()) void this.failed(error);
      return;
    }
    if (gone()) return;
    this.makeAhead();
    if (!this.started) {
      this.started = true;
      this.onStart();
      // Somebody may have stopped it on being told.
      if (gone()) return;
    }
    if (this.paused) return this.changed();
    const seconds = this.secondsOf(piece);
    this.playing = ready.start(
      { from: share * seconds, seconds, rate: this.rate, volume: this.volume },
      {
        ended: () => !gone() && this.next(),
        failed: (error) => {
          if (!gone()) void this.failed(error);
        },
      },
    );
    this.changed();
  }

  private next(): void {
    this.playing = null;
    this.index += 1;
    this.share = 0;
    this.idleSince = Date.now();
    for (const piece of this.pieces.slice(0, Math.max(0, this.index - KEPT_BEHIND))) this.letGo(piece);
    this.goOn();
    this.changed();
  }

  /** To the next piece, if there is one by now. */
  private goOn(): void {
    if (!this.pieces[this.index]) this.divide(true);
    if (this.pieces[this.index]) void this.go(this.index, 0);
    else if (this.written) this.end("finished");
  }

  private async failed(error: unknown): Promise<void> {
    this.turn += 1;
    const turn = this.turn;
    this.playing?.stop();
    this.playing = null;
    const other = await this.instead?.(error);
    if (this.over || turn !== this.turn) return;
    if (!other) return this.end("error", error);
    this.make = other;
    for (const piece of this.pieces.slice(this.index)) this.letGo(piece);
    void this.go(this.index, this.share);
  }

  private made(piece: Piece): Promise<ReadyPiece> {
    piece.making ??= Promise.resolve(this.make(piece.text, this.stop.signal)).then((ready) => {
      if (this.over) {
        ready.release();
        return ready;
      }
      piece.ready = ready;
      piece.seconds = ready.seconds ?? piece.seconds;
      piece.wave = ready.wave;
      this.changed();
      return ready;
    });
    // Awaited when its turn comes; until then a failure stays unheard.
    piece.making.catch(() => {});
    return piece.making;
  }

  private makeAhead(): void {
    if (!this.pieces[this.index + 1]) this.divide(false);
    const ahead = this.pieces[this.index + 1];
    if (ahead) void this.made(ahead);
  }

  private letGo(piece: Piece): void {
    piece.ready?.release();
    piece.ready = undefined;
    piece.making = undefined;
  }

  private end(reason: ReadingEnd, error?: unknown): void {
    if (this.over) return;
    this.over = true;
    this.turn += 1;
    clearInterval(this.timer);
    this.playing?.stop();
    this.playing = null;
    this.stop.abort();
    for (const piece of this.pieces) this.letGo(piece);
    this.onEnd(reason, error);
  }

  // --- A text that still grows ----------------------------------------------------------------------------

  private look(): void {
    if (!this.live || this.over) return;
    const waiting = this.index >= this.pieces.length;
    this.take(this.live.read());
    if (waiting) {
      if (!this.pieces[this.index]) this.divide(false);
      if (this.paused) return this.changed();
      if (this.pieces[this.index]) void this.go(this.index, 0);
      else if (this.written) this.end("finished");
    } else if (this.playing && !this.pieces[this.index + 1]) {
      const left = this.startOf(this.index + 1) - this.at();
      if (left / this.rate < SOON_SECONDS) this.divide(true);
      this.makeAhead();
    }
    if (!this.over) this.changed();
  }

  private take(now: ReturnType<LiveText["read"]>): void {
    if (now.part !== this.part) {
      this.part = now.part;
      this.taken = [];
      // What was about to be said led up to a step, which is now being done.
      for (const piece of this.pieces.splice(this.index + 1)) this.letGo(piece);
    }
    // The words before the end may still settle a little, so the last sentence taken is looked for where it was.
    const last = this.taken.at(-1);
    const place = this.taken.length - 1;
    const found = last === undefined ? -1 : [place, place + 1, place - 1, place + 2].find((i) => now.sentences[i] === last);
    this.pending = now.sentences.slice((found ?? place) + 1);
    if (now.done && !this.written) {
      this.written = true;
      clearInterval(this.timer);
      while (this.pending.length > 0) this.divide(true);
    }
  }

  /** Makes one piece of what is written. Without `now`, only when it is worth a request of its own. */
  private divide(now: boolean): void {
    const count = planTtsChunk({
      pending: this.pending,
      first: this.pieces.length === 0,
      final: this.written || now,
      playing: this.playing !== null,
      waitedMs: Date.now() - this.idleSince,
      most: this.most,
    });
    if (count === 0) return;
    const sentences = this.pending.splice(0, count);
    this.taken.push(...sentences);
    this.pieces.push({ text: sentences.join(" ") });
  }

  // --- Time -------------------------------------------------------------------------------------------------

  private guess(letters: number): number {
    const known = this.pieces.filter((piece) => piece.seconds !== undefined);
    const seconds = known.reduce((sum, piece) => sum + (piece.seconds ?? 0), 0);
    const said = known.reduce((sum, piece) => sum + piece.text.length, 0);
    return letters / (seconds > 1 ? said / seconds : LETTERS_PER_SECOND);
  }

  private secondsOf(piece: Piece): number {
    return piece.seconds ?? this.guess(piece.text.length);
  }

  private startOf(index: number): number {
    return this.pieces.slice(0, index).reduce((sum, piece) => sum + this.secondsOf(piece), 0);
  }

  private changed(): void {
    this.shown = null;
    for (const listener of [...this.listeners]) listener();
  }
}
