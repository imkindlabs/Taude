// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import { Upload01Icon } from "@hugeicons/core-free-icons";
import { HugeiconsIcon } from "@hugeicons/react";
import { type ReactElement, type ReactNode, useRef, useState } from "react";
import { publicAssetUrl } from "@/components/mascot-img";
import { Input } from "@/components/ui/input";
import { FACES, facePath } from "@/features/profile/faces";
import { PROFILE_TEXT_MAX_LENGTH, useUserProfileStore } from "@/features/profile/stores/user-profile-store";
import { initialsFromName } from "@/features/profile/utils/avatar-initials";
import { resizeImageFileToDataUrl } from "@/features/profile/utils/resize-image-file";
import { useT } from "@/i18n";
import { cn } from "@/lib/utils";

const READY_MADE = FACES.map((face) => ({ face, url: publicAssetUrl(facePath(face)) }));

function Picture({
  chosen,
  label,
  onPick,
  children,
}: {
  chosen: boolean;
  label: string;
  onPick: () => void;
  children: ReactNode;
}): ReactElement {
  return (
    <button
      type="button"
      aria-pressed={chosen}
      aria-label={label}
      title={label}
      onClick={onPick}
      className={cn(
        "flex size-[calc(44px*var(--ui-space-scale,1))] shrink-0 cursor-pointer items-center justify-center overflow-hidden rounded-lg bg-muted outline-none transition-transform hover:-translate-y-0.5 focus-visible:ring-2 focus-visible:ring-ring",
        chosen && "ring-2 ring-switched-on ring-offset-2 ring-offset-background focus-visible:ring-switched-on",
      )}
    >
      {children}
    </button>
  );
}

export function NameStep({ onNext }: { onNext: () => void }): ReactElement {
  const t = useT();
  const name = useUserProfileStore((s) => s.displayName);
  const setName = useUserProfileStore((s) => s.setDisplayName);
  const picture = useUserProfileStore((s) => s.avatarDataUrl);
  const setPicture = useUserProfileStore((s) => s.setAvatarDataUrl);
  const fileInput = useRef<HTMLInputElement>(null);
  const [upload, setUpload] = useState<"idle" | "running" | "failed">("idle");
  const own = picture !== null && !READY_MADE.some(({ url }) => url === picture) ? picture : null;

  const takeFile = async (file: File | undefined) => {
    if (!file) return;
    setUpload("running");
    try {
      setPicture(await resizeImageFileToDataUrl(file));
      setUpload("idle");
    } catch {
      setUpload("failed");
    }
  };

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        onNext();
      }}
    >
      <Input
        aria-label={t("onboarding.name.label")}
        autoComplete="given-name"
        autoFocus
        maxLength={PROFILE_TEXT_MAX_LENGTH}
        placeholder={t("onboarding.name.label")}
        value={name}
        onChange={(event) => setName(event.target.value)}
        className="h-[calc(52px*var(--ui-space-scale,1))] rounded-lg px-4 text-ui-17 md:text-ui-17"
      />
      <div role="group" aria-label={t("onboarding.name.picture")} className="mt-5 flex flex-wrap gap-2">
        <Picture chosen={picture === null} label={t("onboarding.name.initials")} onPick={() => setPicture(null)}>
          <span className="font-semibold text-muted-foreground text-sm">{initialsFromName(name.trim() || "?")}</span>
        </Picture>
        {READY_MADE.map(({ face, url }) => (
          <Picture
            key={face}
            chosen={picture === url}
            label={t(`settings.profile.faces.${face}`)}
            onPick={() => setPicture(url)}
          >
            <img alt="" src={url} draggable={false} className="size-full object-cover" />
          </Picture>
        ))}
        <Picture
          chosen={own !== null}
          label={t(upload === "running" ? "onboarding.name.uploading" : own ? "onboarding.name.yours" : "onboarding.name.upload")}
          onPick={() => fileInput.current?.click()}
        >
          {own ? (
            <img alt="" src={own} draggable={false} className="size-full object-cover" />
          ) : (
            <HugeiconsIcon
              icon={Upload01Icon}
              strokeWidth={1.75}
              className={cn("size-4.5 text-muted-foreground", upload === "running" && "animate-pulse")}
            />
          )}
        </Picture>
        <input
          ref={fileInput}
          type="file"
          accept="image/jpeg,image/png,image/webp,image/gif"
          className="sr-only"
          tabIndex={-1}
          aria-hidden="true"
          onChange={(event) => {
            void takeFile(event.target.files?.[0]);
            event.target.value = "";
          }}
        />
      </div>
      {upload === "failed" ? (
        <p role="alert" className="mt-3 text-destructive text-sm">
          {t("onboarding.name.uploadError")}
        </p>
      ) : null}
    </form>
  );
}
