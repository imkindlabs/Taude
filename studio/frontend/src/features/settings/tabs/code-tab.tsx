// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { type ReactElement, useState } from "react";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import {
  cleanBranchPrefix,
  FIX_TRIES,
  type OpenPulls,
  type RewindFiles,
  type SeparateCopies,
  useChatPreferencesStore,
} from "@/features/chat/stores/chat-preferences-store";
import { useT } from "@/i18n";
import { SettingsRow } from "../components/settings-row";
import { SettingsSection } from "../components/settings-section";

export function CodeTab(): ReactElement {
  const t = useT();
  const { separateCopies, setSeparateCopies, rewindFiles, setRewindFiles, archiveAfterPull, setArchiveAfterPull } =
    useChatPreferencesStore();
  const { openPulls, setOpenPulls, fixPulls, setFixPulls } = useChatPreferencesStore();
  return (
    <div className="settings-page">
      <header className="flex flex-col gap-1">
        <h1 className="text-xl font-semibold font-heading">{t("settings.code.title")}</h1>
      </header>
      <SettingsSection title={t("settings.code.branches")}>
        <BranchPrefix />
        <SettingsRow label={t("settings.code.copies")} description={t("settings.code.copiesDescription")}>
          <Select value={separateCopies} onValueChange={(value) => setSeparateCopies(value as SeparateCopies)}>
            <SelectTrigger size="sm" aria-label={t("settings.code.copies")}>
              <SelectValue />
            </SelectTrigger>
            <SelectContent align="end">
              <SelectItem value="beside">{t("settings.code.copiesBeside")}</SelectItem>
              <SelectItem value="inside">{t("settings.code.copiesInside")}</SelectItem>
            </SelectContent>
          </Select>
        </SettingsRow>
      </SettingsSection>
      <SettingsSection title={t("rewind.title")}>
        <SettingsRow label={t("settings.code.rewind")} description={t("settings.code.rewindDescription")}>
          <Select value={rewindFiles} onValueChange={(value) => setRewindFiles(value as RewindFiles)}>
            <SelectTrigger size="sm" aria-label={t("settings.code.rewind")}>
              <SelectValue />
            </SelectTrigger>
            <SelectContent align="end">
              <SelectItem value="ask">{t("settings.code.rewindAsk")}</SelectItem>
              <SelectItem value="undo">{t("settings.code.rewindUndo")}</SelectItem>
              <SelectItem value="keep">{t("settings.code.rewindKeep")}</SelectItem>
            </SelectContent>
          </Select>
        </SettingsRow>
      </SettingsSection>
      <SettingsSection title={t("settings.code.pulls")}>
        <SettingsRow label={t("settings.code.openPulls")} description={t("settings.code.openPullsDescription")}>
          <Select value={openPulls} onValueChange={(value) => setOpenPulls(value as OpenPulls)}>
            <SelectTrigger size="sm" aria-label={t("settings.code.openPulls")}>
              <SelectValue />
            </SelectTrigger>
            <SelectContent align="end">
              <SelectItem value="off">{t("settings.code.openPullsOff")}</SelectItem>
              <SelectItem value="draft">{t("settings.code.openPullsDraft")}</SelectItem>
              <SelectItem value="ready">{t("settings.code.openPullsReady")}</SelectItem>
            </SelectContent>
          </Select>
        </SettingsRow>
        <SettingsRow
          label={t("settings.code.fixPulls")}
          description={t("settings.code.fixPullsDescription", { count: FIX_TRIES })}
        >
          <Switch checked={fixPulls} onCheckedChange={setFixPulls} aria-label={t("settings.code.fixPulls")} />
        </SettingsRow>
        <SettingsRow label={t("settings.code.archiveDone")} description={t("settings.code.archiveDoneDescription")}>
          <Switch
            checked={archiveAfterPull}
            onCheckedChange={setArchiveAfterPull}
            aria-label={t("settings.code.archiveDone")}
          />
        </SettingsRow>
      </SettingsSection>
    </div>
  );
}

function BranchPrefix() {
  const t = useT();
  const saved = useChatPreferencesStore((state) => state.branchPrefix);
  const save = useChatPreferencesStore((state) => state.setBranchPrefix);
  const [text, setText] = useState(saved);
  const keep = () => {
    save(text);
    setText(cleanBranchPrefix(text));
  };
  return (
    <SettingsRow
      label={t("settings.code.prefix")}
      description={t("settings.code.prefixDescription", { example: `${cleanBranchPrefix(text) || "bleep"}/fix-login` })}
    >
      <Input
        value={text}
        onChange={(event) => setText(event.target.value)}
        onBlur={keep}
        onKeyDown={(event) => event.key === "Enter" && keep()}
        placeholder={t("settings.code.prefixNone")}
        maxLength={40}
        spellCheck={false}
        aria-label={t("settings.code.prefix")}
        className="h-8 w-44"
      />
    </SettingsRow>
  );
}
