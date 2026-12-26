// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { BRAND_SOURCE_URL, UPSTREAM_NAME, UPSTREAM_SOURCE_URL } from "@/config/brand";
import { ShutdownDialog } from "@/components/shutdown-dialog";
import { Button } from "@/components/ui/button";
import { useNpuStatus } from "@/features/npu";
import { openOnboarding } from "@/features/onboarding/store";
import { removeTrainingUnloadGuard } from "@/features/training";
import { hardwareGpuMemoryGb } from "@/hooks/gpu-vram";
import { useCopyFeedback } from "@/hooks/use-copy-feedback";
import { type HardwareInfo, useHardwareInfo } from "@/hooks/use-hardware-info";
import type { LlamaUpdateStatus } from "@/hooks/use-llama-update-check";
import { useSystemInfo } from "@/hooks/use-system";
import { type TranslationKey, useT } from "@/i18n";
import { isTauri } from "@/lib/api-base";
import { Copy01Icon } from "@/lib/copy-icon";
import { Tick02Icon } from "@/lib/tick-icon";
import { toast } from "@/lib/toast";
import {
  ArrowUpRight01Icon,
  Book03Icon,
  Cancel01Icon,
  Compass01Icon,
  MessageNotification01Icon,
  NewReleasesIcon,
} from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactNode, useEffect, useState } from "react";
import { InferenceEnginesSection } from "@/features/model-picker/components/inference-engines";
import { EngineVersionsSection } from "../components/engine-versions-section";
import { StandaloneEnvironmentSection } from "./resources-tab";
import { SettingsRow } from "../components/settings-row";
import { SettingsSection } from "../components/settings-section";
import {
  fetchStudioVersions,
  type StudioVersions,
  StudioVersionSection,
} from "../components/studio-version-section";
import { formatAboutDiagnostics } from "../lib/about-diagnostics";
import { useDesktopAppVersion } from "../use-desktop-app-version";
import { useSettingsDialogStore } from "../stores/settings-dialog-store";

// Every reported runtime: a dual CUDA+XPU build reports both. Module scope keeps AboutTab under
// the complexity limit.
type RuntimeRow = { labelKey: TranslationKey; version: string };

function acceleratorRuntimes(hw: HardwareInfo): RuntimeRow[] {
  const rows: RuntimeRow[] = [];
  if (hw.cuda) {
    rows.push({ labelKey: "settings.about.cuda", version: hw.cuda });
  }
  if (hw.rocm) {
    rows.push({ labelKey: "settings.about.rocm", version: hw.rocm });
  }
  if (hw.xpu) {
    rows.push({ labelKey: "settings.about.xpu", version: hw.xpu });
  }
  return rows;
}

function aboutGpuMemoryText(
  gpu: HardwareInfo["gpus"][number],
  t: ReturnType<typeof useT>,
): string {
  const memory = hardwareGpuMemoryGb(gpu);
  if (!memory) return "";
  const gpuMemoryGb =
    memory.gb < 1 ? memory.gb.toFixed(1) : Math.round(memory.gb);
  return memory.integrated
    ? ` · ${gpuMemoryGb} GiB (${t("settings.about.gpuIntegrated")})`
    : ` · ${gpuMemoryGb} GiB`;
}

function AboutLink({ href, icon, children }: { href: string; icon?: typeof Book03Icon; children: ReactNode }) {
  return (
    <a
      href={href}
      target="_blank"
      rel="noopener noreferrer"
      className="inline-flex items-center gap-1 text-xs font-medium text-muted-foreground hover:text-foreground"
    >
      {icon ? <HugeiconsIcon icon={icon} className="size-3.5" /> : null}
      {children}
      <HugeiconsIcon icon={ArrowUpRight01Icon} className="size-3" />
    </a>
  );
}

export function AboutTab() {
  const t = useT();
  const hw = useHardwareInfo();
  const systemInfo = useSystemInfo();
  const [llamaStatus, setLlamaStatus] = useState<LlamaUpdateStatus | null>(
    null,
  );
  const [npuStatus] = useNpuStatus();
  const runtimes = acceleratorRuntimes(hw);
  const [shutdownOpen, setShutdownOpen] = useState(false);
  const desktopAppVersion = useDesktopAppVersion();
  const [studioVersions, setStudioVersions] = useState<StudioVersions>({
    packageVersion: null,
    studioVersion: null,
  });
  const { copied, copy } = useCopyFeedback(2000);

  useEffect(() => {
    let canceled = false;

    fetchStudioVersions().then((versions) => {
      if (!canceled) {
        setStudioVersions(versions);
      }
    });
    return () => {
      canceled = true;
    };
  }, []);

  function handleCopyDiagnostics() {
    const text = formatAboutDiagnostics({
      studioVersion: studioVersions.studioVersion ?? "dev",
      packageVersion: studioVersions.packageVersion ?? "dev",
      desktopAppVersion,
      hardware: hw,
      llamaStatus,
      npuStatus,
      system: systemInfo,
    });
    void copy(text).then((ok) => {
      if (!ok) toast.error(t("linkMenu.copyFailed"));
    });
  }

  return (
    <div className="settings-page">
      <header className="flex items-start justify-between gap-3">
        <div className="flex flex-col gap-1">
          <h1 className="text-xl font-semibold font-heading">
            {t("settings.about.title")}
          </h1>
          <p className="text-xs text-muted-foreground">
            {t("settings.about.description")}
          </p>
        </div>
        <Button
          variant="outline"
          size="sm"
          onClick={handleCopyDiagnostics}
          data-testid="copy-about-diagnostics"
        >
          <HugeiconsIcon
            icon={copied ? Tick02Icon : Copy01Icon}
            className="size-3.5 mr-1.5"
          />
          {copied
            ? t("settings.about.update.copied")
            : t("desktopUpdate.banner.copyDiagnostics")}
        </Button>
      </header>

      <StudioVersionSection
        desktopAppVersion={desktopAppVersion}
        versions={studioVersions}
        showBackendVersion
      />

      <EngineVersionsSection onStatusChange={setLlamaStatus} />
      <InferenceEnginesSection />

      <StandaloneEnvironmentSection />

      {hw.gpus.length > 0 || runtimes.length > 0 ? (
        <SettingsSection title={t("settings.about.hardware")}>
          {hw.gpus.map((gpu, i) => (
            <SettingsRow
              // biome-ignore lint/suspicious/noArrayIndexKey: The hardware API does not expose a stable device id.
              key={i}
              label={
                hw.gpus.length > 1
                  ? `${t("settings.about.gpu")} ${i}`
                  : t("settings.about.gpu")
              }
            >
              <code className="font-mono text-xs text-muted-foreground">
                {gpu.name ?? "—"}
                {aboutGpuMemoryText(gpu, t)}
              </code>
            </SettingsRow>
          ))}
          {runtimes.map((rt) => (
            <SettingsRow key={rt.labelKey} label={t(rt.labelKey)}>
              <code className="font-mono text-xs text-muted-foreground">
                {rt.version}
              </code>
            </SettingsRow>
          ))}
        </SettingsSection>
      ) : null}

      <SettingsSection title={t("settings.about.help")}>
        <SettingsRow
          label={t("onboarding.settingsLabel")}
          description={t("onboarding.settingsDescription")}
        >
          <button
            type="button"
            onClick={() => {
              useSettingsDialogStore.getState().closeDialog();
              openOnboarding();
            }}
            className="inline-flex items-center gap-1 text-xs font-medium text-muted-foreground hover:text-foreground"
          >
            <HugeiconsIcon icon={Compass01Icon} className="size-3.5" />
            {t("onboarding.settingsOpen")}
          </button>
        </SettingsRow>
        <SettingsRow
          label={t("settings.about.documentation")}
          description={`Written for ${UPSTREAM_NAME}, so some names and pages differ.`}
        >
          <AboutLink href="https://unsloth.ai/docs" icon={Book03Icon}>
            unsloth.ai/docs
          </AboutLink>
        </SettingsRow>
        {BRAND_SOURCE_URL ? (
          <>
            <SettingsRow label={t("settings.about.releaseNotes")}>
              <AboutLink href={`${BRAND_SOURCE_URL}/releases`} icon={NewReleasesIcon}>
                {t("settings.about.whatsNew")}
              </AboutLink>
            </SettingsRow>
            <SettingsRow label={t("settings.about.feedback")}>
              <AboutLink href={`${BRAND_SOURCE_URL}/issues`} icon={MessageNotification01Icon}>
                {t("settings.about.reportIssue")}
              </AboutLink>
            </SettingsRow>
          </>
        ) : null}
      </SettingsSection>

      <SettingsSection title={t("settings.about.license.sectionTitle")}>
        <SettingsRow
          label="Source code"
          description="Free to use, change and share under AGPL-3.0. Changed versions must share their source too."
        >
          {BRAND_SOURCE_URL ? (
            <AboutLink href={BRAND_SOURCE_URL}>{BRAND_SOURCE_URL.replace(/^https:\/\//, "")}</AboutLink>
          ) : (
            <span className="text-xs text-muted-foreground">Linked here once published</span>
          )}
        </SettingsRow>
        <SettingsRow
          label={`Built on ${UPSTREAM_NAME}`}
          description={`A changed version of ${UPSTREAM_NAME} Desktop. Not made or endorsed by the ${UPSTREAM_NAME} team.`}
        >
          <AboutLink href={UPSTREAM_SOURCE_URL}>{UPSTREAM_SOURCE_URL.replace("https://", "")}</AboutLink>
        </SettingsRow>
        <SettingsRow label="License">
          <AboutLink href="https://www.gnu.org/licenses/agpl-3.0.html">
            {t("settings.about.license.studioLicense")}
          </AboutLink>
        </SettingsRow>
      </SettingsSection>

      {!isTauri && (
        <SettingsSection danger={true} title={t("settings.about.dangerZone")}>
          <SettingsRow
            label={t("settings.about.shutDownStudio")}
            description={t("settings.about.shutDownStudioDescription")}
          >
            <Button
              variant="outline"
              size="sm"
              onClick={() => setShutdownOpen(true)}
              className="text-destructive hover:text-destructive"
            >
              <HugeiconsIcon icon={Cancel01Icon} className="size-3.5 mr-1.5" />
              {t("settings.about.shutDown")}
            </Button>
          </SettingsRow>
        </SettingsSection>
      )}

      {!isTauri && (
        <ShutdownDialog
          open={shutdownOpen}
          onOpenChange={setShutdownOpen}
          onAfterShutdown={removeTrainingUnloadGuard}
        />
      )}
    </div>
  );
}
