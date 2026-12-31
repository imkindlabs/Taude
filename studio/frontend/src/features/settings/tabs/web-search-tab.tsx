// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import { ArrowUpRight01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useEffect, useId, useState } from "react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { Switch } from "@/components/ui/switch";
import { type TranslationKey, translate, useT } from "@/i18n";
import { cn } from "@/lib/utils";
import {
  type WebSearchServiceId,
  type WebSearchSettings,
  type WebSearchTest,
  loadWebSearch,
  removeWebSearchKey,
  saveWebSearch,
  saveWebSearchKey,
  testWebSearch,
} from "../api/web-search";
import { SettingsRow } from "../components/settings-row";
import { SettingsSection } from "../components/settings-section";

const SERVICES: {
  id: WebSearchServiceId;
  name: string;
  about: TranslationKey;
  /** Where its key comes from, or how to set it up. */
  link?: { text: TranslationKey; url: string };
}[] = [
  {
    id: "free",
    name: "",
    about: "webSearch.freeAbout",
  },
  {
    id: "tavily",
    name: "Tavily",
    about: "webSearch.tavilyAbout",
    link: { text: "webSearch.getKey", url: "https://app.tavily.com" },
  },
  {
    id: "exa",
    name: "Exa",
    about: "webSearch.exaAbout",
    link: { text: "webSearch.getKey", url: "https://dashboard.exa.ai/api-keys" },
  },
  {
    id: "brave",
    name: "Brave Search",
    about: "webSearch.braveAbout",
    link: { text: "webSearch.getKey", url: "https://api-dashboard.search.brave.com/app/keys" },
  },
  {
    id: "searxng",
    name: "SearXNG",
    about: "webSearch.searxngAbout",
    link: { text: "webSearch.howSetUp", url: "https://docs.searxng.org/admin/installation.html" },
  },
];

const errorText = (error: unknown) =>
  error instanceof Error ? error.message : translate("webSearch.cantSave");

function ServiceSetup({
  service,
  saved,
  onSaved,
}: {
  service: (typeof SERVICES)[number];
  saved: WebSearchSettings;
  onSaved: (next: WebSearchSettings) => void;
}) {
  const t = useT();
  const own = service.id === "searxng";
  const free = service.id === "free";
  const keySaved = saved.keySaved[service.id] === true;
  const [typed, setTyped] = useState(own ? saved.searxngUrl : "");
  const [busy, setBusy] = useState<"save" | "test" | null>(null);
  const [result, setResult] = useState<WebSearchTest | null>(null);
  const inputId = useId();
  const value = typed.trim();
  const inUse = saved.service === service.id;
  const ready = free || value !== "" || (!own && keySaved);
  const changed = own ? value !== saved.searxngUrl : value !== "";

  const run = async (what: "save" | "test", work: () => Promise<void>) => {
    setBusy(what);
    setResult(null);
    try {
      await work();
    } catch (error) {
      if (what === "test") setResult({ ok: false, message: errorText(error), milliseconds: 0 });
      else toast.error(errorText(error));
    } finally {
      setBusy(null);
    }
  };
  const save = () =>
    run("save", async () => {
      if (!own && value) await saveWebSearchKey(service.id, value);
      onSaved(
        await saveWebSearch({ service: service.id, ...(own ? { searxng_url: value } : {}) }),
      );
      if (!own) setTyped("");
    });
  const test = () =>
    run("test", async () =>
      setResult(
        await testWebSearch(service.id, value ? (own ? { searxng_url: value } : { key: value }) : {}),
      ),
    );

  return (
    <form
      className="flex flex-col gap-2 pt-1 pb-3 pl-7"
      onSubmit={(event) => {
        event.preventDefault();
        if (ready && busy === null && (changed || !inUse)) void save();
      }}
    >
      {free ? null : (
        <div className="flex items-center justify-between gap-3">
          <label htmlFor={inputId} className="text-xs text-muted-foreground">
            {t(own ? "webSearch.address" : "webSearch.key")}
          </label>
          {service.link ? (
            <a
              href={service.link.url}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-0.5 text-xs text-muted-foreground transition-colors hover:text-foreground"
            >
              {t(service.link.text)}
              <HugeiconsIcon icon={ArrowUpRight01Icon} className="size-3" />
            </a>
          ) : null}
        </div>
      )}
      <div className="flex flex-wrap items-center gap-2">
        {free ? null : (
          <Input
            id={inputId}
            type={own ? "text" : "password"}
            autoComplete="off"
            spellCheck={false}
            value={typed}
            placeholder={own ? "http://localhost:8080" : keySaved ? t("webSearch.replaceKey") : ""}
            onChange={(event) => {
              setTyped(event.target.value);
              setResult(null);
            }}
            className="h-9 min-w-48 flex-1"
          />
        )}
        <Button type="button" variant="outline" size="sm" disabled={!ready || busy !== null} onClick={() => void test()}>
          {busy === "test" ? <Spinner /> : null}
          {t("webSearch.test")}
        </Button>
        {inUse && !changed ? null : (
          <Button type="submit" size="sm" disabled={!ready || busy !== null}>
            {busy === "save" ? <Spinner /> : null}
            {t(inUse ? "common.save" : changed ? "webSearch.saveAndUse" : "webSearch.useThis")}
          </Button>
        )}
        {!own && keySaved ? (
          <Button
            type="button"
            variant="ghost"
            size="sm"
            disabled={busy !== null}
            onClick={() => void run("save", async () => onSaved(await removeWebSearchKey(service.id)))}
          >
            {t("webSearch.removeKey")}
          </Button>
        ) : null}
      </div>
      <p role="status" className={cn("min-h-4 text-xs", result?.ok ? "text-emerald-600 dark:text-emerald-400" : "text-destructive")}>
        {result ? `${result.message}${result.ok ? ` ${t("webSearch.answeredIn", { seconds: (result.milliseconds / 1000).toFixed(1) })}` : ""}` : null}
      </p>
    </form>
  );
}

export function WebSearchTab() {
  const t = useT();
  const [saved, setSaved] = useState<WebSearchSettings | null>(null);
  const [open, setOpen] = useState<WebSearchServiceId | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let live = true;
    loadWebSearch().then(
      (next) => {
        if (!live) return;
        setSaved(next);
        setOpen(next.service);
      },
      (reason) => live && setError(errorText(reason)),
    );
    return () => {
      live = false;
    };
  }, []);

  const current = SERVICES.find((service) => service.id === saved?.service);
  return (
    <div className="settings-page">
      <header className="flex min-w-0 flex-col gap-1">
        <h1 data-settings-label={t("settings.tabs.webSearch")} className="text-xl font-semibold font-heading">
          {t("settings.tabs.webSearch")}
        </h1>
        <p className="text-xs text-muted-foreground">{t("webSearch.where")}</p>
      </header>
      {error ? <p className="text-xs text-destructive">{error}</p> : null}
      {saved ? (
        <>
          <SettingsSection title={t("webSearch.searchWith")}>
            {SERVICES.map((service) => (
              <div key={service.id} className="border-b border-border/50 last:border-0">
                <button
                  type="button"
                  aria-expanded={open === service.id}
                  onClick={() => setOpen(service.id)}
                  className="flex w-full cursor-pointer items-center gap-3 rounded-lg py-3 text-left outline-none focus-visible:ring-2 focus-visible:ring-ring"
                >
                  <span
                    aria-hidden={true}
                    className={cn(
                      "flex size-4 shrink-0 items-center justify-center rounded-full border",
                      saved.service === service.id ? "border-switched-on" : "border-muted-foreground/50",
                    )}
                  >
                    {saved.service === service.id ? <span className="size-2 rounded-full bg-switched-on-fill" /> : null}
                  </span>
                  <span className="flex min-w-0 flex-1 flex-col gap-0.5">
                    <span data-settings-label={service.name || undefined} className="text-sm font-medium">
                      {service.name || t("webSearch.free")}
                    </span>
                    <span className="text-xs text-muted-foreground">{t(service.about)}</span>
                  </span>
                  {saved.service === service.id ? (
                    <span className="shrink-0 text-xs text-muted-foreground">{t("webSearch.inUse")}</span>
                  ) : saved.keySaved[service.id] ? (
                    <span className="shrink-0 text-xs text-muted-foreground">{t("webSearch.keySaved")}</span>
                  ) : null}
                </button>
                {open === service.id ? <ServiceSetup service={service} saved={saved} onSaved={setSaved} /> : null}
              </div>
            ))}
          </SettingsSection>
          {current && current.id !== "free" ? (
            <SettingsSection title={t("webSearch.ifFails")}>
              <SettingsRow
                label={t("webSearch.useFree")}
                description={t(saved.fallback ? "webSearch.fallbackOn" : "webSearch.fallbackOff", { name: current.name })}
              >
                <Switch
                  aria-label={t("webSearch.useFree")}
                  checked={saved.fallback}
                  onCheckedChange={(fallback) =>
                    void saveWebSearch({ fallback }).then(setSaved, (reason) => toast.error(errorText(reason)))
                  }
                />
              </SettingsRow>
            </SettingsSection>
          ) : null}
        </>
      ) : null}
    </div>
  );
}
