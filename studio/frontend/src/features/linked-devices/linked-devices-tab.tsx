// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { ComputerIcon, SmartPhone01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactElement, useCallback, useEffect, useRef, useState } from "react";
import QRCode from "react-qr-code";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { Spinner } from "@/components/ui/spinner";
import { ComputersSection } from "@/features/computers/computers-section";
import { GuestAsks, useNear } from "@/features/computers/near-parts";
import { SettingsRow } from "@/features/settings/components/settings-row";
import { SettingsSection } from "@/features/settings/components/settings-section";
import { loadKeepAwake, updateKeepAwake } from "@/features/settings/api/keep-awake";
import { loadLaunchAtLogin, updateLaunchAtLogin } from "@/features/settings/api/launch-at-login";
import { useDesktopBooleanSetting } from "@/features/settings/hooks/use-desktop-boolean-setting";
import { type TranslationKey, useLocale, useT } from "@/i18n";
import "@/i18n/en/surfaces";
import { useCopyFeedback } from "@/hooks/use-copy-feedback";
import { Tick02Icon } from "@/lib/tick-icon";
import { isTauri } from "@/lib/api-base";
import { cn } from "@/lib/utils";
import {
  type Level,
  type LineChange,
  type LineStatus,
  type LinkCode,
  type LinkedDevice,
  changeDevice,
  closeCode,
  codeState,
  loadLine,
  newCode,
  problemText,
  removeDevice,
  switchLine,
} from "./api";
import { LevelChoice } from "./level-choice";
import { LEVELS, seenText, timeLeft } from "./words";

const POLL_MS = 5_000;
const CODE_POLL_MS = 1_200;

function tunnelText(tunnel: LineStatus["tunnel"]): TranslationKey {
  if (tunnel.fetching) return "computers.devices.tunnelFetching";
  if (tunnel.state === "on") return "computers.devices.tunnelOpen";
  return tunnel.state === "starting" ? "computers.devices.tunnelOpening" : "computers.devices.tunnelClosed";
}

function State({ on, waiting, text }: { on: boolean; waiting?: boolean; text: string }) {
  return (
    <output className="flex items-center gap-1.5 text-muted-foreground text-xs" aria-live="polite">
      <span
        className={cn(
          "size-2 rounded-full bg-muted-foreground",
          on && "bg-emerald-500",
          waiting && "animate-pulse bg-switched-on-fill",
        )}
      />
      {text}
    </output>
  );
}

function Code({ code, left, onNew }: { code: LinkCode; left: number; onNew: () => void }) {
  const t = useT();
  const { copied, copy } = useCopyFeedback(1800);
  const over = left <= 0;
  return (
    <div className="flex flex-wrap items-center gap-5 rounded-[10px] border p-4">
      <div className={cn("rounded-md bg-white p-3 transition-opacity", over && "opacity-15")}>
        <QRCode value={code.link} size={168} aria-label={t("computers.devices.codeLabel")} />
      </div>
      <div className="flex min-w-[calc(14rem*var(--ui-space-scale,1))] flex-1 basis-0 flex-col gap-3">
        {over ? (
          <>
            <p className="font-medium text-sm">{t("computers.devices.codeOver")}</p>
            <Button type="button" className="self-start" onClick={onNew}>
              {t("computers.devices.newCode")}
            </Button>
          </>
        ) : (
          <>
            <ol className="flex list-decimal flex-col gap-1 pl-4 text-sm">
              <li>{t("computers.devices.stepOpen")}</li>
              <li>{t("computers.devices.stepScan")}</li>
            </ol>
            <div className="flex flex-wrap items-center gap-2">
              <code className="rounded-md bg-muted px-3 py-2 font-mono text-sm tracking-wider">{code.code}</code>
              <Button type="button" variant="outline" size="sm" onClick={() => void copy(code.code)}>
                {t(copied ? "computers.code.copied" : "computers.code.copy")}
              </Button>
            </div>
            <p className="text-muted-foreground text-xs tabular-nums">
              {t("computers.devices.codeLeft", { time: timeLeft(left) })}
            </p>
          </>
        )}
      </div>
    </div>
  );
}

/** A phone on the same Wi-Fi finds this computer while this is in sight. A code works from anywhere. */
function AddDevice({ on, busy, name, onSwitchOn, onLinked }: {
  on: boolean;
  busy: boolean;
  name: string;
  onSwitchOn: () => void;
  onLinked: () => void;
}) {
  const t = useT();
  const { guest, error: nearError, run } = useNear(on);
  const letIn = guest?.state === "done" ? guest.session : null;
  useEffect(() => {
    if (letIn) onLinked();
  }, [letIn, onLinked]);
  const [level, setLevel] = useState<Level>("full");
  const [code, setCode] = useState<LinkCode | null>(null);
  const [until, setUntil] = useState(0);
  const [now, setNow] = useState(() => Date.now());
  const [came, setCame] = useState<string | null>(null);
  const [error, setError] = useState("");
  const showing = useRef(false);

  const show = useCallback(async (next: Level) => {
    setError("");
    setCame(null);
    try {
      const made = await newCode(next);
      showing.current = true;
      setNow(Date.now());
      setUntil(Date.now() + made.seconds * 1000);
      setCode(made);
      // Showing a code also lets devices connect.
      onLinked();
    } catch (problem) {
      setCode(null);
      setError(problem instanceof Error ? problem.message : String(problem));
    }
  }, [onLinked]);

  // A code must not stay usable after the page that shows it is gone.
  useEffect(
    () => () => {
      if (showing.current) void closeCode().catch(() => undefined);
    },
    [],
  );

  // Nor after nobody can connect any more.
  const wasOn = useRef(on);
  useEffect(() => {
    if (wasOn.current && !on && showing.current) {
      showing.current = false;
      setCode(null);
      void closeCode().catch(() => undefined);
    }
    wasOn.current = on;
  }, [on]);

  useEffect(() => {
    if (!code) return;
    let over = false;
    const clock = window.setInterval(() => setNow(Date.now()), 1000);
    const look = async () => {
      const state = await codeState(code.linkedBefore).catch(() => null);
      if (over) return;
      const device = state?.linked[0];
      if (device) {
        showing.current = false;
        setCode(null);
        setCame(device.name);
        onLinked();
        return;
      }
      timer = window.setTimeout(look, CODE_POLL_MS);
    };
    let timer = window.setTimeout(look, CODE_POLL_MS);
    return () => {
      over = true;
      window.clearInterval(clock);
      window.clearTimeout(timer);
    };
  }, [code, onLinked]);

  if (guest) {
    return (
      <div className="py-3">
        <GuestAsks key={guest.session} guest={guest} error={nearError} run={run} />
      </div>
    );
  }
  return (
    <div className="flex flex-col gap-3 py-3">
      <div className="flex min-h-14 items-center gap-3 rounded-[10px] border px-4 py-3">
        {on ? (
          <>
            <Spinner className="size-4 shrink-0 text-muted-foreground" />
            <p className="text-sm">
              {t("computers.devices.finds", { name: name || t("computers.thisComputer") })}
            </p>
          </>
        ) : (
          <>
            <p className="min-w-0 flex-1 text-sm">{t("computers.devices.canFind")}</p>
            <Button type="button" variant="dark" size="sm" disabled={busy} onClick={onSwitchOn}>
              {t("computers.devices.letIt")}
            </Button>
          </>
        )}
      </div>
      {code ? (
        <>
          <LevelChoice
            level={level}
            onChange={(next) => {
              setLevel(next);
              void show(next);
            }}
          />
          <Code code={code} left={(until - now) / 1000} onNew={() => void show(level)} />
        </>
      ) : (
        <div className="flex flex-wrap items-center gap-3">
          <Button type="button" variant="outline" size="sm" onClick={() => void show(level)}>
            {t("computers.devices.showCode")}
          </Button>
          {came ? (
            <output className="flex items-center gap-1.5 text-sm text-switched-on">
              <HugeiconsIcon icon={Tick02Icon} className="size-4" />
              {t("computers.devices.linked", { name: came })}
            </output>
          ) : null}
        </div>
      )}
      {error ? (
        <p role="alert" className="text-destructive text-sm">
          {error}
        </p>
      ) : null}
    </div>
  );
}

function DeviceRow({
  device,
  now,
  onChange,
  onRemove,
}: {
  device: LinkedDevice;
  now: number;
  onChange: (change: { name?: string; level?: Level }) => void;
  onRemove: () => void;
}) {
  const t = useT();
  const locale = useLocale();
  const [name, setName] = useState(device.name);
  useEffect(() => setName(device.name), [device.name]);
  const save = () => {
    const next = name.trim();
    if (next && next !== device.name) onChange({ name: next });
    else setName(device.name);
  };
  return (
    <li className="flex flex-wrap items-center gap-3 border-t py-3 first:border-t-0">
      <HugeiconsIcon
        icon={device.level === "all" ? ComputerIcon : SmartPhone01Icon}
        strokeWidth={1.75}
        className="size-5 text-muted-foreground"
      />
      <div className="flex min-w-[calc(10rem*var(--ui-space-scale,1))] flex-1 basis-0 flex-col gap-0.5">
        <Input
          value={name}
          maxLength={60}
          aria-label={t("computers.list.name", { name: device.name })}
          onChange={(event) => setName(event.target.value)}
          onBlur={save}
          onKeyDown={(event) => {
            if (event.key === "Enter") event.currentTarget.blur();
          }}
          className="h-8 border-transparent bg-transparent px-2 font-medium text-sm hover:border-border dark:bg-transparent"
        />
        <span className="px-2 text-muted-foreground text-xs">
          {device.model !== device.name ? (
            <>
              <bdi>{device.model}</bdi> ·{" "}
            </>
          ) : null}
          <bdi>{seenText(device, now, t, locale)}</bdi>
        </span>
      </div>
      {device.level === "all" ? (
        <span className="px-2 text-muted-foreground text-xs">{t("computers.devices.everything")}</span>
      ) : (
      <Select value={device.level} onValueChange={(level) => onChange({ level: level as Level })}>
        <SelectTrigger
          size="sm"
          className="w-[calc(7.5rem*var(--ui-space-scale,1))]"
          aria-label={t("computers.devices.may", { name: device.name })}>
          <SelectValue />
        </SelectTrigger>
        <SelectContent>
          {LEVELS.map((level) => (
            <SelectItem key={level.id} value={level.id}>
              {t(level.name)}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
      )}
      <Button type="button" variant="outline" size="sm" onClick={onRemove}>
        {t("computers.list.remove")}
      </Button>
    </li>
  );
}

function DesktopSwitch({ label, description, setting }: {
  label: string;
  description: string;
  setting: ReturnType<typeof useDesktopBooleanSetting>;
}) {
  if (!setting.supported && !setting.error) return null;
  return (
    <SettingsRow
      label={label}
      description={setting.error ? <span className="text-destructive">{setting.error}</span> : description}
    >
      <Switch
        aria-label={label}
        checked={setting.value ?? false}
        disabled={setting.value === null || setting.saving}
        onCheckedChange={(next) => void setting.update(next)}
      />
    </SettingsRow>
  );
}

/** What else it takes to reach this computer for days, with nobody in front of it. The same switches as in General. */
function StaysReachable() {
  const t = useT();
  const awake = useDesktopBooleanSetting({
    enabled: isTauri,
    load: loadKeepAwake,
    save: updateKeepAwake,
    loadError: t("settings.general.power.loadError"),
    saveError: t("settings.general.power.saveError"),
  });
  const atLogin = useDesktopBooleanSetting({
    enabled: isTauri,
    load: loadLaunchAtLogin,
    save: updateLaunchAtLogin,
    loadError: t("settings.general.startup.loadError"),
    saveError: t("settings.general.startup.saveError"),
  });
  return (
    <>
      <DesktopSwitch
        label={t("settings.general.power.keepAwake")}
        description={t("settings.general.power.keepAwakeDescription")}
        setting={awake}
      />
      <DesktopSwitch
        label={t("settings.general.startup.launchAtLogin")}
        description={t("settings.general.startup.launchAtLoginDescription")}
        setting={atLogin}
      />
    </>
  );
}

export function LinkedDevicesTab(): ReactElement {
  const t = useT();
  const [line, setLine] = useState<LineStatus | null>(null);
  const [now, setNow] = useState(() => Date.now());
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [removing, setRemoving] = useState<LinkedDevice | null>(null);
  // An answer asked for before a change must not undo the change on screen.
  const turn = useRef(0);

  const refresh = useCallback(async () => {
    const mine = turn.current;
    const next = await loadLine().catch(() => null);
    if (next && mine === turn.current) {
      setLine(next);
      setNow(Date.now());
    }
  }, []);

  useEffect(() => {
    void refresh();
    const timer = window.setInterval(() => {
      if (!document.hidden) void refresh();
    }, POLL_MS);
    return () => window.clearInterval(timer);
  }, [refresh]);

  const run = async (work: () => Promise<unknown>) => {
    turn.current += 1;
    setBusy(true);
    setError("");
    try {
      await work();
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : String(problem));
    } finally {
      turn.current += 1;
      setBusy(false);
      void refresh();
    }
  };
  const change = (next: LineChange) =>
    void run(async () => setLine(await switchLine(next)));

  const on = line?.on ?? false;
  const wifiProblem = problemText(line?.wifi.error ?? null);
  const awayProblem = problemText(line?.tunnel.error ?? null);
  return (
    <div className="settings-page">
      <header className="flex min-w-0 flex-col gap-1">
        <h1 data-settings-label={t("settings.tabs.linkedDevices")} className="font-heading font-semibold text-xl">
          {t("settings.tabs.linkedDevices")}
        </h1>
        <p className="text-muted-foreground text-xs">
          {t("computers.devices.text")}
        </p>
      </header>

      <SettingsSection title={t("computers.devices.connection")}>
        <SettingsRow
          label={t("computers.devices.letConnect")}
          description={
            on ? (
              wifiProblem ? (
                <span className="text-destructive">{wifiProblem}</span>
              ) : (
                <State on={line?.wifi.state === "on"} text={t("computers.devices.openHere")} />
              )
            ) : (
              t("computers.devices.letConnectDescription")
            )
          }
        >
          <Switch
            checked={on}
            disabled={busy || !line}
            onCheckedChange={(next) => change({ on: next })}
            aria-label={t("computers.devices.letConnect")}
          />
        </SettingsRow>
        <SettingsRow
          label={t("computers.devices.away")}
          description={
            <span className="flex flex-col gap-1">
              {t("computers.devices.awayDescription")}
              {on && line?.away ? (
                awayProblem ? (
                  <span className="text-destructive">{awayProblem}</span>
                ) : (
                  <>
                    <State
                      on={line.tunnel.state === "on"}
                      waiting={line.tunnel.state === "starting"}
                      text={t(tunnelText(line.tunnel))}
                    />
                    {line.tunnel.state === "on" ? (
                      <span>{t(line.tunnel.direct ? "computers.devices.awayDirect" : "computers.devices.awayAddress")}</span>
                    ) : null}
                  </>
                )
              ) : null}
            </span>
          }
        >
          <Switch
            checked={line?.away ?? false}
            disabled={busy || !on}
            onCheckedChange={(next) => change({ away: next })}
            aria-label={t("computers.devices.away")}
          />
        </SettingsRow>
        {on && line?.away ? <StaysReachable /> : null}
        {line && line.clipboard !== null ? (
          <SettingsRow label={t("computers.clipboard.share")} description={t("computers.clipboard.shareDescription")}>
            <Switch
              checked={line.clipboard}
              disabled={busy || !on}
              onCheckedChange={(next) => change({ clipboard: next })}
              aria-label={t("computers.clipboard.share")}
            />
          </SettingsRow>
        ) : null}
        {error ? (
          <p role="alert" className="py-1.5 text-destructive text-xs">
            {error}
          </p>
        ) : null}
      </SettingsSection>

      <SettingsSection
        title={t("computers.devices.add")}
        description={t("computers.devices.addDescription")}
      >
        <AddDevice
          on={on && line?.wifi.state === "on"}
          busy={busy || !line}
          name={line?.computer ?? ""}
          onSwitchOn={() => change({ on: true })}
          onLinked={refresh}
        />
      </SettingsSection>

      <SettingsSection title={t("computers.devices.yours")} description={t("computers.devices.yoursDescription")}>
        {line?.devices.length ? (
          <ul className="flex flex-col">
            {line.devices.map((device) => (
              <DeviceRow
                key={device.id}
                device={device}
                now={now}
                onChange={(next) => void run(() => changeDevice(device.id, next))}
                onRemove={() => setRemoving(device)}
              />
            ))}
          </ul>
        ) : (
          <p className="py-3 text-muted-foreground text-sm">{t("computers.devices.none")}</p>
        )}
      </SettingsSection>

      <ComputersSection />

      <AlertDialog open={removing !== null} onOpenChange={(open) => !open && setRemoving(null)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>{t("computers.list.removeTitle", { name: removing?.name ?? "" })}</AlertDialogTitle>
            <AlertDialogDescription>{t("computers.devices.removeText")}</AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>{t("computers.cancel")}</AlertDialogCancel>
            <AlertDialogAction
              variant="destructive"
              onClick={() => {
                const gone = removing;
                setRemoving(null);
                if (gone) void run(() => removeDevice(gone.id));
              }}
            >
              {t("computers.list.remove")}
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  );
}
