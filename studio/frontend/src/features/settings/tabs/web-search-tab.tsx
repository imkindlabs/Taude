// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { ArrowUpRight01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { useEffect, useId, useState } from "react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Spinner } from "@/components/ui/spinner";
import { Switch } from "@/components/ui/switch";
import { useT } from "@/i18n";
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
  about: string;
  /** Where its key comes from, or how to set it up. */
  link?: { text: string; url: string };
}[] = [
  {
    id: "free",
    name: "Free search",
    about: "DuckDuckGo, Mojeek, Startpage and others. Needs no key, but can be slow or busy.",
  },
  {
    id: "tavily",
    name: "Tavily",
    about: "Made for AI apps. Returns longer pieces of each page.",
    link: { text: "Get a key", url: "https://app.tavily.com" },
  },
  {
    id: "exa",
    name: "Exa",
    about: "Finds pages by meaning, not only by matching words.",
    link: { text: "Get a key", url: "https://dashboard.exa.ai/api-keys" },
  },
  {
    id: "brave",
    name: "Brave Search",
    about: "Brave's own index of the web.",
    link: { text: "Get a key", url: "https://api-dashboard.search.brave.com/app/keys" },
  },
  {
    id: "searxng",
    name: "SearXNG",
    about: "A search server you run yourself.",
    link: { text: "How to set it up", url: "https://docs.searxng.org/admin/installation.html" },
  },
];

const errorText = (error: unknown) =>
  error instanceof Error ? error.message : "That could not be saved.";

function ServiceSetup({
  service,
  saved,
  onSaved,
}: {
  service: (typeof SERVICES)[number];
  saved: WebSearchSettings;
  onSaved: (next: WebSearchSettings) => void;
}) {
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
            {own ? "Address" : "Key"}
          </label>
          {service.link ? (
            <a
              href={service.link.url}
              target="_blank"
              rel="noreferrer"
              className="inline-flex items-center gap-0.5 text-xs text-muted-foreground transition-colors hover:text-foreground"
            >
              {service.link.text}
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
            placeholder={own ? "http://localhost:8080" : keySaved ? "Saved. Type a new one to replace it" : ""}
            onChange={(event) => {
              setTyped(event.target.value);
              setResult(null);
            }}
            className="h-9 min-w-48 flex-1"
          />
        )}
        <Button type="button" variant="outline" size="sm" disabled={!ready || busy !== null} onClick={() => void test()}>
          {busy === "test" ? <Spinner /> : null}
          Test
        </Button>
        {inUse && !changed ? null : (
          <Button type="submit" size="sm" disabled={!ready || busy !== null}>
            {busy === "save" ? <Spinner /> : null}
            {inUse ? "Save" : changed ? "Save and use" : "Use this"}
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
            Remove key
          </Button>
        ) : null}
      </div>
      <p role="status" className={cn("min-h-4 text-xs", result?.ok ? "text-emerald-600 dark:text-emerald-400" : "text-destructive")}>
        {result ? `${result.message}${result.ok ? ` Answered in ${(result.milliseconds / 1000).toFixed(1)} s.` : ""}` : null}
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
        <p className="text-xs text-muted-foreground">Where searches go when a chat looks something up.</p>
      </header>
      {error ? <p className="text-xs text-destructive">{error}</p> : null}
      {saved ? (
        <>
          <SettingsSection title="Search with">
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
                    <span className="text-sm font-medium">{service.name}</span>
                    <span className="text-xs text-muted-foreground">{service.about}</span>
                  </span>
                  {saved.service === service.id ? (
                    <span className="shrink-0 text-xs text-muted-foreground">In use</span>
                  ) : saved.keySaved[service.id] ? (
                    <span className="shrink-0 text-xs text-muted-foreground">Key saved</span>
                  ) : null}
                </button>
                {open === service.id ? <ServiceSetup service={service} saved={saved} onSaved={setSaved} /> : null}
              </div>
            ))}
          </SettingsSection>
          {current && current.id !== "free" ? (
            <SettingsSection title="If it fails">
              <SettingsRow
                label="Use the free search instead"
                description={
                  saved.fallback
                    ? `When ${current.name} doesn't answer or its limit is reached. Pictures also come from the free search.`
                    : `Off. Searches only go to ${current.name}, and answers come without pictures.`
                }
              >
                <Switch
                  aria-label="Use the free search instead"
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
