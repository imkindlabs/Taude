// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import {
  ArrowTurnBackwardIcon,
  ArrowTurnForwardIcon,
  ArrowUpRight01Icon,
  Cancel01Icon,
  CircleIcon,
  Delete02Icon,
  OneCircleIcon,
  PencilIcon,
  SlashIcon,
  SquareIcon,
  TextFontIcon,
  ViewOffSlashIcon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import {
  type KeyboardEvent,
  type PointerEvent,
  type ReactElement,
  type ReactNode,
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
} from "react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { Spinner } from "@/components/ui/spinner";
import { cn } from "@/lib/utils";
import {
  type CoverStyle,
  change,
  coveredBox,
  drawMark,
  EMPTY,
  flatten,
  isDrawn,
  lineWidth,
  type Mark,
  type MarkTool,
  nextNumber,
  type Point,
  redo,
  straightened,
  textSize,
  THICKNESS,
  tonesOf,
  undo,
} from "./marks";

const TOOLS: { tool: MarkTool; label: string; key: string; icon: typeof PencilIcon }[] = [
  { tool: "redact", label: "Redact: hide for good", key: "X", icon: ViewOffSlashIcon },
  { tool: "pen", label: "Pen", key: "P", icon: PencilIcon },
  { tool: "arrow", label: "Arrow", key: "A", icon: ArrowUpRight01Icon },
  { tool: "line", label: "Line", key: "L", icon: SlashIcon },
  { tool: "rectangle", label: "Rectangle", key: "R", icon: SquareIcon },
  { tool: "ellipse", label: "Ellipse", key: "O", icon: CircleIcon },
  { tool: "number", label: "Numbered step", key: "N", icon: OneCircleIcon },
  { tool: "text", label: "Text", key: "T", icon: TextFontIcon },
];

const COLORS = [
  { value: "#ff453a", label: "Red" },
  { value: "#ffd60a", label: "Yellow" },
  { value: "#32d74b", label: "Green" },
  { value: "#3b8cff", label: "Blue" },
  { value: "#ffffff", label: "White" },
  { value: "#000000", label: "Black" },
];

const COVERS: { cover: CoverStyle; label: string }[] = [
  { cover: "solid", label: "Solid" },
  { cover: "pixels", label: "Pixels" },
  { cover: "blur", label: "Blur" },
  { cover: "brush", label: "Brush" },
];

/** A small copy to read colours from while a cover is dragged. */
const SAMPLE = 300;

function BarButton({
  label,
  hint,
  active,
  disabled,
  onClick,
  children,
}: {
  label: string;
  hint?: string;
  active?: boolean;
  disabled?: boolean;
  onClick: () => void;
  children: ReactNode;
}) {
  return (
    <button
      type="button"
      aria-label={label}
      aria-pressed={active}
      title={hint ? `${label} (${hint})` : label}
      disabled={disabled}
      onClick={onClick}
      className={cn(
        "flex size-9 shrink-0 cursor-pointer items-center justify-center rounded-[10px] outline-none transition-colors hover:bg-wash-10 focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default disabled:opacity-35",
        active && "bg-switched-on-fill text-white hover:bg-switched-on-fill",
      )}
    >
      {children}
    </button>
  );
}

const Separator = () => <span aria-hidden="true" className="mx-1 h-5 w-px shrink-0 bg-border" />;

/** Draws on a picture before it is sent. Saving gives back a new file, with the covered parts really gone. */
export function PictureMarkup({
  file,
  name,
  onSave,
  onClose,
}: {
  file: Blob;
  name: string;
  onSave: (marked: File) => Promise<void>;
  onClose: () => void;
}): ReactElement {
  // State, not a ref: the dialog puts its content on the page after this component has drawn once.
  const [stage, setStage] = useState<HTMLDivElement | null>(null);
  const canvas = useRef<HTMLCanvasElement>(null);
  const [url, setUrl] = useState<string>();
  const [natural, setNatural] = useState<{ width: number; height: number } | null>(null);
  const [room, setRoom] = useState({ width: 0, height: 0 });
  const [history, setHistory] = useState(EMPTY);
  const [tool, setTool] = useState<MarkTool>("redact");
  const [cover, setCover] = useState<CoverStyle>("solid");
  // Kept apart: black is right for hiding, red for pointing.
  const [colors, setColors] = useState({ draw: COLORS[0].value, redact: "#000000" });
  const kind = tool === "redact" ? "redact" : "draw";
  const color = colors[kind];
  const plain = tool === "redact" && (cover === "pixels" || cover === "blur");
  const sample = useRef<ImageData | null>(null);
  const [level, setLevel] = useState<number>(THICKNESS[1]);
  const [draft, setDraft] = useState<Mark | null>(null);
  const [typing, setTyping] = useState<Point | null>(null);
  const [saving, setSaving] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    const next = URL.createObjectURL(file);
    setUrl(next);
    return () => URL.revokeObjectURL(next);
  }, [file]);

  useLayoutEffect(() => {
    if (!stage) return;
    const measure = () => setRoom({ width: stage.clientWidth, height: stage.clientHeight });
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(stage);
    return () => observer.disconnect();
  }, [stage]);

  const scale = natural ? Math.min(room.width / natural.width, room.height / natural.height, 3) : 0;
  const shown = natural && scale > 0 ? { width: natural.width * scale, height: natural.height * scale } : null;
  const width = natural ? lineWidth(level, natural) : 1;

  // Only the marks are drawn here, at the size of the screen. The full picture is made once, on saving.
  useLayoutEffect(() => {
    const element = canvas.current;
    const ctx = element?.getContext("2d");
    if (!element || !ctx || !shown) return;
    const sharp = window.devicePixelRatio || 1;
    element.width = Math.round(shown.width * sharp);
    element.height = Math.round(shown.height * sharp);
    ctx.setTransform(sharp * scale, 0, 0, sharp * scale, 0, 0);
    for (const mark of history.marks) drawMark(ctx, mark);
    if (draft) drawMark(ctx, draft);
  });

  const pointAt = (event: PointerEvent): Point => {
    const box = (canvas.current as HTMLCanvasElement).getBoundingClientRect();
    const inside = (value: number, most: number) => Math.min(Math.max(value, 0), most);
    return {
      x: inside((event.clientX - box.left) / scale, natural?.width ?? 0),
      y: inside((event.clientY - box.top) / scale, natural?.height ?? 0),
    };
  };
  const add = (mark: Mark) => {
    if (isDrawn(mark)) setHistory((current) => change(current, [...current.marks, mark]));
  };

  const down = (event: PointerEvent<HTMLCanvasElement>) => {
    if (event.button !== 0 || draft || saving) return;
    setLeaving(false);
    const at = pointAt(event);
    if (tool === "text") {
      // Kept from taking the focus back from the box that opens here.
      event.preventDefault();
      setTyping(at);
      return;
    }
    if (tool === "number") {
      add({ tool, color, width, points: [at], text: nextNumber(history.marks) });
      return;
    }
    event.currentTarget.setPointerCapture(event.pointerId);
    const hiding = tool === "redact" ? { cover, seed: Math.floor(Math.random() * 2 ** 31) } : {};
    setDraft({ tool, color, width, points: [at], ...hiding });
  };
  const move = (event: PointerEvent<HTMLCanvasElement>) => {
    if (!draft) return;
    const at = pointAt(event);
    const [from] = draft.points;
    const points =
      draft.tool === "pen" || draft.cover === "brush"
        ? [...draft.points, at]
        : [from, event.shiftKey && draft.tool !== "redact" ? straightened(draft.tool, from, at) : at];
    const picture = sample.current;
    if (!picture || !natural || (draft.cover !== "pixels" && draft.cover !== "blur")) {
      setDraft({ ...draft, points });
      return;
    }
    const small = picture.width / natural.width;
    const [a, b] = points.map(({ x, y }) => ({ x: x * small, y: y * small }));
    setDraft({ ...draft, points, tones: tonesOf(picture, coveredBox(a, b)) });
  };
  const up = () => {
    if (draft) add(draft);
    setDraft(null);
  };

  const save = async () => {
    setSaving(true);
    setError("");
    try {
      await onSave(await flatten(file, name, history.marks));
      onClose();
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : String(problem));
      setSaving(false);
    }
  };
  const leave = () => {
    if (saving) return;
    if (history.marks.length > 0 && !leaving) setLeaving(true);
    else onClose();
  };

  const keys = (event: KeyboardEvent) => {
    if ((event.target as HTMLElement).closest("textarea")) return;
    const key = event.key.toLowerCase();
    if (event.ctrlKey || event.metaKey) {
      if (key === "z" || key === "y") {
        event.preventDefault();
        setHistory(key === "y" || event.shiftKey ? redo : undo);
      }
      return;
    }
    const picked = event.altKey ? undefined : TOOLS.find((entry) => entry.key.toLowerCase() === key);
    if (picked) setTool(picked.tool);
  };

  return (
    <Dialog open={true} onOpenChange={(open) => !open && leave()}>
      <DialogContent
        showCloseButton={false}
        // A reload snapshot of the window must not keep what is being covered.
        data-reload-snapshot-sensitive=""
        onKeyDown={keys}
        onEscapeKeyDown={(event) => {
          event.preventDefault();
          if (typing) setTyping(null);
          else if (draft) setDraft(null);
          else leave();
        }}
        onPointerDownOutside={(event) => event.preventDefault()}
        className="top-[var(--studio-window-chrome-top,0px)] right-0 bottom-0 left-0 flex h-auto max-h-none w-auto max-w-none translate-none flex-col gap-0 overflow-hidden rounded-none bg-background/95 p-0 ring-0 sm:max-w-none"
      >
        <DialogTitle className="sr-only">Draw on {name}</DialogTitle>
        <DialogDescription className="sr-only">
          Cover private parts, point at things or write on the picture before you send it.
        </DialogDescription>
        <div ref={setStage} className="relative m-4 mb-0 flex min-h-0 flex-1 items-center justify-center">
          <div className="relative" style={shown ?? undefined}>
            {url ? (
              <img
                src={url}
                alt={name}
                draggable={false}
                onLoad={({ currentTarget }) => {
                  const { naturalWidth, naturalHeight } = currentTarget;
                  setNatural({ width: naturalWidth, height: naturalHeight });
                  const shrink = Math.min(1, SAMPLE / Math.max(naturalWidth, naturalHeight));
                  const [w, h] = [naturalWidth, naturalHeight].map((side) => Math.max(1, Math.round(side * shrink)));
                  const ctx = new OffscreenCanvas(w, h).getContext("2d");
                  ctx?.drawImage(currentTarget, 0, 0, w, h);
                  sample.current = ctx?.getImageData(0, 0, w, h) ?? null;
                }}
                className={cn("size-full select-none", !shown && "invisible absolute")}
              />
            ) : null}
            <canvas
              ref={canvas}
              onPointerDown={down}
              onPointerMove={move}
              onPointerUp={up}
              onPointerCancel={() => setDraft(null)}
              className="absolute inset-0 size-full cursor-crosshair touch-none"
            />
            {typing ? (
              <textarea
                // biome-ignore lint/a11y/noAutofocus: it opens where the person just clicked to write
                autoFocus
                rows={1}
                aria-label="Text on the picture"
                onBlur={(event) => {
                  add({ tool: "text", color, width, points: [typing], text: event.target.value });
                  setTyping(null);
                }}
                onKeyDown={(event) => {
                  if (event.key === "Enter" && !event.shiftKey) {
                    event.preventDefault();
                    event.currentTarget.blur();
                  }
                }}
                className="absolute resize-none overflow-hidden rounded-sm border border-dashed border-wash-60 bg-black/40 p-0 font-semibold leading-[1.25] outline-none [field-sizing:content]"
                style={{ left: typing.x * scale, top: typing.y * scale, color, fontSize: textSize(width) * scale, minWidth: "4ch" }}
              />
            ) : null}
          </div>
        </div>
        <div className="flex flex-col items-center gap-2 p-4">
          {error ? (
            <p role="alert" className="text-destructive text-sm">
              {error}
            </p>
          ) : null}
          {leaving ? (
            <div role="alert" className="flex items-center gap-2 rounded-[14px] border bg-card p-2 ps-4 text-sm">
              Leave without your drawing?
              <Button type="button" size="sm" variant="outline" onClick={() => setLeaving(false)}>
                Keep drawing
              </Button>
              <Button type="button" size="sm" variant="ghost" className="text-destructive" onClick={onClose}>
                Leave
              </Button>
            </div>
          ) : (
            <div
              role="toolbar"
              aria-label="Drawing tools"
              className="flex max-w-full flex-wrap items-center justify-center gap-0.5 rounded-[14px] border bg-card p-1.5"
            >
              {TOOLS.map(({ tool: each, label, key, icon }) => (
                <BarButton key={each} label={label} hint={key} active={tool === each} onClick={() => setTool(each)}>
                  <HugeiconsIcon icon={icon} strokeWidth={1.75} className="size-5" />
                </BarButton>
              ))}
              <Separator />
              {tool === "redact" ? (
                <>
                  <div role="group" aria-label="How to hide it" className="flex items-center gap-0.5">
                    {COVERS.map(({ cover: each, label }) => (
                      <button
                        key={each}
                        type="button"
                        aria-pressed={cover === each}
                        onClick={() => setCover(each)}
                        className={cn(
                          "h-8 cursor-pointer rounded-[10px] px-2.5 text-ui-13 outline-none transition-colors hover:bg-wash-10 focus-visible:ring-2 focus-visible:ring-ring",
                          cover === each && "font-medium text-switched-on",
                        )}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                  <Separator />
                </>
              ) : null}
              {COLORS.map(({ value, label }) => (
                <button
                  key={value}
                  type="button"
                  aria-label={label}
                  aria-pressed={color === value}
                  title={label}
                  disabled={plain}
                  onClick={() => setColors((current) => ({ ...current, [kind]: value }))}
                  className={cn(
                    "mx-0.5 size-5 shrink-0 cursor-pointer rounded-full border border-wash-30 outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:cursor-default disabled:opacity-30",
                    color === value && !plain && "ring-2 ring-switched-on-fill ring-offset-2 ring-offset-card",
                  )}
                  style={{ backgroundColor: value }}
                />
              ))}
              <Separator />
              {THICKNESS.map((each, index) => (
                <BarButton
                  key={each}
                  label={["Thin", "Medium", "Thick"][index]}
                  active={level === each && (tool !== "redact" || cover === "brush")}
                  disabled={tool === "redact" && cover !== "brush"}
                  onClick={() => setLevel(each)}
                >
                  <span aria-hidden="true" className="w-4 rounded-full bg-current" style={{ height: each * 1.5 }} />
                </BarButton>
              ))}
              <Separator />
              <BarButton label="Undo" hint="Ctrl+Z" disabled={!history.past.length} onClick={() => setHistory(undo)}>
                <HugeiconsIcon icon={ArrowTurnBackwardIcon} strokeWidth={1.75} className="size-5" />
              </BarButton>
              <BarButton
                label="Redo"
                hint="Ctrl+Shift+Z"
                disabled={!history.future.length}
                onClick={() => setHistory(redo)}
              >
                <HugeiconsIcon icon={ArrowTurnForwardIcon} strokeWidth={1.75} className="size-5" />
              </BarButton>
              <BarButton
                label="Clear everything"
                disabled={!history.marks.length}
                onClick={() => setHistory((current) => change(current, []))}
              >
                <HugeiconsIcon icon={Delete02Icon} strokeWidth={1.75} className="size-5" />
              </BarButton>
              <Separator />
              <Button
                type="button"
                size="sm"
                className="mx-1 rounded-[10px]"
                disabled={!history.marks.length || saving}
                onClick={() => void save()}
              >
                {saving ? <Spinner className="size-4" /> : null}
                Save
              </Button>
              <BarButton label="Close" hint="Esc" onClick={leave}>
                <HugeiconsIcon icon={Cancel01Icon} strokeWidth={1.75} className="size-5" />
              </BarButton>
            </div>
          )}
        </div>
      </DialogContent>
    </Dialog>
  );
}
