// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import { BrushCleaningIcon } from "@/lib/brush-cleaning-icon";
import { ChevronLeftStandardIcon, ChevronRightStandardIcon } from "@/lib/chevron-icons";
import { useIsAccountOwner } from "@/features/auth";
import { resolveSettingsTab, settingsTabVisible } from "./settings-tab-visibility";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogTitle,
} from "@/components/ui/dialog";
import { findMessage, type TranslationKey, useT } from "@/i18n";
import { useHubSource } from "@/lib/hf-endpoint";
import { MicIcon } from "@/lib/mic-icon";
import { cn } from "@/lib/utils";
import { useFullInstallUpgrade } from "@/hooks/use-full-install-upgrade";
import { useScrollFades } from "@/hooks/use-scroll-fades";
import { ListScrollbar } from "@/components/assistant-ui/composer-model-picker/list-scrollbar";
import { UpdateDot, useUnseenUpdate } from "@/components/update-dot";
import { useUiSpaceScale } from "@/hooks/use-ui-space-scale";
import { scheduleIdleTask } from "@/lib/schedule-idle-task";
import {
  Download01Icon,
  Refresh01Icon,
  Cursor02Icon,
  ApiIcon,
  BotIcon,
  Cancel01Icon,
  CancelCircleIcon,
  CloudIcon,
  ComputerTerminal01Icon,
  SourceCodeIcon,
  DatabaseSettingIcon,
  EnergyRectangleIcon,
  InternetIcon,
  HelpCircleIcon,
  HomeWifiIcon,
  LibrariesIcon,
  Search01Icon,
  SmartPhone01Icon,
  UserCircleIcon,
  MaskTheater02Icon,
} from "@hugeicons/core-free-icons";
import { ShieldCogIcon } from "@/lib/shield-cog-icon";
import {
  AssistantIcon,
  ChipIcon,
  FileSearchIcon,
  MessageCircleIcon,
  PersonalizationIcon,
  Settings01Icon,
} from "@/lib/hugeicons-derived";
import { ConnectorPlugIcon } from "@/lib/plug-icon";
import { HugeiconsIcon } from "@hugeicons/react";
import { motion, useReducedMotion } from "motion/react";
import {
  Component,
  type ComponentType,
  type FC,
  type ReactNode,
  type RefObject,
  Suspense,
  lazy,
  memo,
  useCallback,
  useDeferredValue,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
} from "react";
import { DIALOG_SETTINGS_SEARCH_INDEX as SETTINGS_SEARCH_INDEX } from "./dialog-search-index";
import { foldSearchText, searchTerms } from "@/lib/search-match";
import {
  aboutSnippet,
  renderedSearchEntries,
  searchAboutMatches,
  searchRowMatches,
  searchTabMatches,
  settingsSearchRows,
} from "./settings-search";
import { markSettingsHit } from "./settings-hit";
import { MatchedText } from "./components/matched-text";
import {
  type SettingsTab,
  useSettingsDialogStore,
} from "./stores/settings-dialog-store";

interface SettingsPanelProps {
  searchEntry?: string;
}

// Loaded on first view so panels do not run before first paint; also drives the prefetch.
const TAB_LOADERS = {
  accounts: () =>
    import("./tabs/accounts-tab").then((m) => ({ default: m.AccountsTab })),
  general: () =>
    import("./tabs/general-tab").then((m) => ({ default: m.GeneralTab })),
  profile: () =>
    import("./tabs/profile-tab").then((m) => ({ default: m.ProfileTab })),
  appearance: () =>
    import("./tabs/appearance-tab").then((m) => ({ default: m.AppearanceTab })),
  resources: () =>
    import("./tabs/resources-tab").then((m) => ({ default: m.ResourcesTab })),
  chat: () => import("./tabs/chat-tab").then((m) => ({ default: m.ChatTab })),
  code: () => import("./tabs/code-tab").then((m) => ({ default: m.CodeTab })),
  characters: () =>
    import("./tabs/characters-tab").then((m) => ({ default: m.CharactersTab })),
  assistants: () =>
    import("./tabs/assistants-tab").then((m) => ({ default: m.AssistantsTab })),
  personalization: () =>
    import("./tabs/personalization-tab").then((m) => ({
      default: m.PersonalizationTab,
    })),
  sandbox: () =>
    import("./tabs/sandbox-tab").then((m) => ({ default: m.SandboxTab })),
  "web-search": () =>
    import("./tabs/web-search-tab").then((m) => ({ default: m.WebSearchTab })),
  browser: () =>
    import("./tabs/browser-tab").then((m) => ({ default: m.BrowserTab })),
  "computer-use": () =>
    import("./tabs/computer-use-tab").then((m) => ({ default: m.ComputerUseTab })),
  voice: () =>
    import("./tabs/voice-tab").then((m) => ({ default: m.VoiceTab })),
  connections: () =>
    import("./tabs/connections-tab").then((m) => ({
      default: m.ConnectionsTab,
    })),
  connectors: () => import("@/features/connectors").then((m) => m.loadConnectorsPage()),
  library: () =>
    import("./tabs/library-tab").then((m) => ({ default: m.LibraryTab })),
  data: () => import("./tabs/data-tab").then((m) => ({ default: m.DataTab })),
  "import-export": () =>
    import("./tabs/import-export-tab").then((m) => ({
      default: m.ImportExportTab,
    })),
  knowledge: () =>
    import("./tabs/knowledge-tab").then((m) => ({ default: m.KnowledgeTab })),
  "keyboard-shortcuts": () =>
    import("./tabs/keyboard-shortcuts-tab").then((m) => ({
      default: m.KeyboardShortcutsTab,
    })),
  "api-keys": () =>
    import("./tabs/api-keys-tab").then((m) => ({ default: m.ApiKeysTab })),
  "linked-devices": () =>
    import("@/features/linked-devices/linked-devices-tab").then((m) => ({
      default: m.LinkedDevicesTab,
    })),
  "remote-lan": () =>
    import("./tabs/remote-lan-tab").then((m) => ({ default: m.RemoteLanTab })),
  agents: () =>
    import("./tabs/agents-tab").then((m) => ({ default: m.AgentsTab })),
  debugging: () =>
    import("./tabs/debugging-tab").then((m) => ({ default: m.DebuggingTab })),
  about: () =>
    import("./tabs/about-tab").then((m) => ({ default: m.AboutTab })),
} satisfies Record<SettingsTab, () => Promise<{ default: FC<SettingsPanelProps> }>>;

// Arrived panel modules (render without suspending) and requests in flight.
const loadedTabs: Partial<Record<SettingsTab, FC<SettingsPanelProps>>> = {};
const tabRequests: Partial<
  Record<SettingsTab, Promise<{ default: FC<SettingsPanelProps> }>>
> = {};

function loadTab(id: SettingsTab): Promise<{ default: FC<SettingsPanelProps> }> {
  let request = tabRequests[id];
  if (!request) {
    request = TAB_LOADERS[id]().then(
      (m) => {
        loadedTabs[id] = m.default;
        return m;
      },
      (error: unknown) => {
        // Not kept: a failed prefetch must not become the panel's own load, which tries afresh.
        tabRequests[id] = undefined;
        throw error;
      },
    );
    tabRequests[id] = request;
  }
  return request;
}

// It warms panels nobody asked for yet, so a failed chunk must not surface as a rejection.
function prefetchTab(id: SettingsTab): boolean {
  if (loadedTabs[id] || tabRequests[id]) {
    return false;
  }
  loadTab(id).catch(() => undefined);
  return true;
}

function lazyTabs(): Record<SettingsTab, ComponentType<SettingsPanelProps>> {
  const out = {} as Record<SettingsTab, ComponentType<SettingsPanelProps>>;
  for (const id of Object.keys(TAB_LOADERS) as SettingsTab[]) {
    out[id] = lazy(() => loadTab(id));
  }
  return out;
}

const LAZY_TABS = lazyTabs();
// Panels already shown once; a first view paints the dialog first and the panel right after.
const shownTabs = new Set<SettingsTab>();
// Past the first paint and the chat's history load.
const STARTUP_PREFETCH_DELAY_MS = 3000;
// The other panels load once per page, one per idle slot after an open.
const tabsLeftToPrefetch: SettingsTab[] = Object.keys(TAB_LOADERS) as SettingsTab[];

/** Marks the panel that has committed, from inside Suspense: while a panel is still loading its
 *  fallback replaces this whole subtree, so the marker is absent. A hidden empty element (no box,
 *  no text) rather than an effect on the pane: the pane's ref is not attached yet when a child's
 *  layout effect runs on first open. The long-chat gate's Settings sweep waits on it. */
function PanelCommitted({ tab, children }: { tab: SettingsTab; children: ReactNode }) {
  useLayoutEffect(() => {
    shownTabs.add(tab);
  }, [tab]);
  return (
    <>
      <span hidden aria-hidden="true" data-settings-panel-ready={tab} />
      {children}
    </>
  );
}

interface PanelBoundaryProps {
  tab: SettingsTab;
  message: string;
  reloadLabel: string;
  children: ReactNode;
}

interface PanelBoundaryState {
  tab: SettingsTab;
  failed: boolean;
}

/**
 * Nothing above this root dialog catches a failed panel import. Reload rather than retry: the
 * module map caches the failure (whatwg/html#6768), while no-store index.html gets new chunk names.
 */
class SettingsPanelBoundary extends Component<
  PanelBoundaryProps,
  PanelBoundaryState
> {
  state: PanelBoundaryState = { tab: this.props.tab, failed: false };

  static getDerivedStateFromError(): Partial<PanelBoundaryState> {
    return { failed: true };
  }

  // One panel's failure must not hold the other tabs.
  static getDerivedStateFromProps(
    props: PanelBoundaryProps,
    state: PanelBoundaryState,
  ): Partial<PanelBoundaryState> | null {
    return props.tab === state.tab ? null : { tab: props.tab, failed: false };
  }

  render() {
    if (!this.state.failed) {
      return this.props.children;
    }
    return (
      <div
        data-settings-panel-failed=""
        className="flex min-h-40 flex-1 flex-col items-center justify-center gap-3 text-center"
      >
        <p className="text-muted-foreground text-sm">{this.props.message}</p>
        <Button
          variant="outline"
          size="sm"
          onClick={() => {
            window.location.reload();
          }}
        >
          <HugeiconsIcon icon={Refresh01Icon} className="size-3.5" />
          {this.props.reloadLabel}
        </Button>
      </div>
    );
  }
}

interface TabDef {
  id: SettingsTab;
  labelKey?: TranslationKey;
  icon?: typeof Settings01Icon;
  iconComponent?: FC<{ className?: string }>;
}

const tabName = (tab: TabDef, t: (key: TranslationKey) => string): string =>
  tab.labelKey ? t(tab.labelKey) : tab.id;

const TABS: TabDef[] = [
  { id: "general", labelKey: "settings.tabs.general", icon: Settings01Icon },
  {
    id: "profile",
    labelKey: "settings.tabs.profile",
    icon: UserCircleIcon,
  },
  {
    id: "appearance",
    labelKey: "settings.tabs.appearance",
    icon: BrushCleaningIcon,
  },
  {
    id: "resources",
    labelKey: "settings.tabs.resources",
    icon: ChipIcon,
  },
  {
    id: "chat",
    labelKey: "settings.tabs.chat",
    icon: MessageCircleIcon,
  },
  {
    id: "code",
    labelKey: "settings.code.title",
    icon: SourceCodeIcon,
  },
  {
    id: "personalization",
    labelKey: "settings.tabs.personalization",
    icon: PersonalizationIcon,
  },
  {
    id: "import-export",
    labelKey: "settings.tabs.importExport",
    icon: Download01Icon,
  },
  {
    id: "data",
    labelKey: "settings.tabs.data",
    icon: DatabaseSettingIcon,
  },
  {
    id: "sandbox",
    labelKey: "settings.tabs.sandbox",
    icon: ShieldCogIcon,
  },
  {
    id: "connectors",
    labelKey: "settings.tabs.connectors",
    icon: ConnectorPlugIcon,
  },
  {
    id: "api-keys",
    labelKey: "settings.tabs.apiKeys",
    icon: ApiIcon,
  },
  {
    id: "linked-devices",
    labelKey: "settings.tabs.linkedDevices",
    icon: SmartPhone01Icon,
  },
  {
    id: "remote-lan",
    labelKey: "settings.tabs.remoteLan",
    icon: HomeWifiIcon,
  },
  {
    id: "connections",
    labelKey: "settings.tabs.connections",
    icon: CloudIcon,
  },
  {
    id: "accounts",
    labelKey: "settings.tabs.accounts",
    icon: UserCircleIcon,
  },
  {
    id: "agents",
    labelKey: "settings.tabs.agents",
    icon: BotIcon,
  },
  {
    id: "voice",
    labelKey: "settings.tabs.voice",
    iconComponent: MicIcon,
  },
  {
    id: "web-search",
    labelKey: "settings.tabs.webSearch",
    icon: Search01Icon,
  },
  {
    id: "browser",
    labelKey: "browser.settingsTitle",
    icon: InternetIcon,
  },
  {
    id: "computer-use",
    labelKey: "computerUse.settings.title",
    icon: Cursor02Icon,
  },
  {
    id: "characters",
    labelKey: "settings.tabs.characters",
    icon: MaskTheater02Icon,
  },
  {
    id: "assistants",
    labelKey: "settings.tabs.assistants",
    icon: AssistantIcon,
  },
  {
    id: "keyboard-shortcuts",
    labelKey: "settings.tabs.keyboardShortcuts",
    icon: EnergyRectangleIcon,
  },
  {
    id: "library",
    labelKey: "shell.navigation.library",
    icon: LibrariesIcon,
  },
  {
    id: "knowledge",
    labelKey: "settings.tabs.knowledge",
    icon: FileSearchIcon,
  },
  {
    id: "debugging",
    labelKey: "settings.tabs.debugging",
    icon: ComputerTerminal01Icon,
  },
  { id: "about", labelKey: "settings.tabs.about", icon: HelpCircleIcon },
];

/** Rail groups; within one, tabs keep their TABS order. */
export const SETTINGS_NAV_GROUPS: {
  headingKey: TranslationKey | null;
  ids: SettingsTab[];
}[] = [
  {
    headingKey: null,
    ids: [
      "general",
      "profile",
      "appearance",
      "resources",
      "chat",
      "code",
      "personalization",
      "voice",
      "web-search",
      "browser",
      "keyboard-shortcuts",
    ],
  },
  {
    headingKey: "settings.navGroups.connections",
    ids: ["linked-devices", "connectors", "api-keys", "remote-lan", "connections", "agents"],
  },
  {
    headingKey: "settings.navGroups.assistants",
    ids: ["computer-use", "characters", "assistants"],
  },
  {
    headingKey: "settings.navGroups.dataAccess",
    ids: ["import-export", "data", "sandbox", "accounts", "library", "knowledge"],
  },
  { headingKey: null, ids: ["debugging", "about"] },
];


/** Stack below sm (608px: 640px less the 2rem margin) scaled by the UI. */
function useStackedLayout(): boolean {
  const width = 608 * useUiSpaceScale();
  const query = `(width < ${width + 32}px)`;
  const narrow = useSyncExternalStore(
    (onChange) => {
      const list = window.matchMedia(query);
      list.addEventListener("change", onChange);
      return () => list.removeEventListener("change", onChange);
    },
    () => window.matchMedia(query).matches,
    () => false,
  );
  return width > 1000 || narrow;
}

interface PendingScroll {
  tab: SettingsTab;
  entry: string;
  near?: string;
}

type SearchResult = { tab: SettingsTab; entry?: string; near?: string };

/** Under this many rows found by name, their descriptions are searched too. */
const FEW_RESULTS = 6;

interface SettingsPanelPaneProps {
  activeTab: SettingsTab;
  isOwner: boolean;
  pendingScroll: PendingScroll | null;
  onPendingScrollDone: () => void;
  scrollRef: RefObject<HTMLDivElement | null>;
}

/** The active tab's panel, mounted with the dialog content and memoised against its re-renders. */
const SettingsPanelPane = memo(function SettingsPanelPane({
  activeTab,
  isOwner,
  pendingScroll,
  onPendingScrollDone,
  scrollRef,
}: SettingsPanelPaneProps) {
  const t = useT();
  const requestedTab = resolveSettingsTab(activeTab, isOwner);
  // Deferred so the nav highlight updates first; null only for a tab's first view.
  const deferredTab = useDeferredValue<SettingsTab | null>(
    requestedTab,
    shownTabs.has(requestedTab) ? undefined : null,
  );
  const panelTab = deferredTab === null ? null : resolveSettingsTab(deferredTab, isOwner);
  // A module that has already arrived renders directly: lazy() would still suspend once on it.
  // Picked once per tab while mounted, so the panel's component type never changes under it.
  const Tab = useMemo(
    () => (panelTab === null ? null : (loadedTabs[panelTab] ?? LAZY_TABS[panelTab])),
    [panelTab],
  );

  // Shared scroller: reset per tab. panelTab, not activeTab, so the old panel does not jump mid-defer.
  // Not on mount or for the first panel: the scroller mounts with the dialog, already at the top.
  const scrolledTabRef = useRef(panelTab);
  useLayoutEffect(() => {
    const previous = scrolledTabRef.current;
    if (previous === panelTab) {
      return;
    }
    scrolledTabRef.current = panelTab;
    if (previous !== null) {
      scrollRef.current?.scrollTo({ top: 0, behavior: "instant" });
    }
  }, [panelTab, scrollRef]);

  // Panels render deferred and load lazily, so observe until the target row exists.
  useEffect(() => {
    if (!pendingScroll) {
      return;
    }
    // Wait for the destination tab, or a same-named row in the previous tab could match.
    if (panelTab !== pendingScroll.tab) {
      return;
    }
    const root = scrollRef.current;
    if (!root) {
      return;
    }
    const labelled = (label: string) =>
      [...root.querySelectorAll<HTMLElement>("[data-settings-label]")].find(
        (el) => el.dataset.settingsLabel === label,
      );
    let late = false;
    const attempt = (): boolean => {
      const target =
        labelled(pendingScroll.entry) ??
        (late && pendingScroll.near ? labelled(pendingScroll.near) : undefined);
      if (target) {
        markSettingsHit(target);
        onPendingScrollDone();
        return true;
      }
      return false;
    };
    const observer = new MutationObserver(() => {
      if (attempt()) {
        observer.disconnect();
      }
    });
    observer.observe(root, { childList: true, subtree: true });
    const frame = window.requestAnimationFrame(() => {
      if (attempt()) {
        observer.disconnect();
      }
    });
    // A row its page leaves out right now: go to the switch that brings it out instead.
    const near = window.setTimeout(() => {
      late = true;
      if (attempt()) {
        observer.disconnect();
      }
    }, 900);
    // And stop looking, or it would jump there much later.
    const giveUp = window.setTimeout(onPendingScrollDone, 4000);
    return () => {
      window.clearTimeout(near);
      window.clearTimeout(giveUp);
      observer.disconnect();
      window.cancelAnimationFrame(frame);
    };
  }, [pendingScroll, panelTab, scrollRef, onPendingScrollDone]);

  if (panelTab === null || Tab === null) {
    return null;
  }
  return (
    // Only a panel's first view waits, so a promptly arriving panel never flashes the fallback.
    <SettingsPanelBoundary
      tab={panelTab}
      message={t("settings.dialog.panelFailed")}
      reloadLabel={t("settings.dialog.panelReload")}
    >
      <Suspense
        fallback={
          <div className="fade-in fill-mode-both flex flex-1 animate-in items-center justify-center text-muted-foreground text-sm delay-300 duration-150">
            {t("common.loading")}
          </div>
        }
      >
        <PanelCommitted tab={panelTab}>
          <Tab
            searchEntry={
              pendingScroll?.tab === panelTab ? pendingScroll.entry : undefined
            }
          />
        </PanelCommitted>
      </Suspense>
    </SettingsPanelBoundary>
  );
});

export function SettingsDialog() {
  const t = useT();
  const isOwner = useIsAccountOwner();
  const stacked = useStackedLayout();
  const hubSource = useHubSource();
  const canUpgradeToFullInstall = useFullInstallUpgrade() !== null;
  const { attach: attachRail, onScroll: onRailScroll, className: railFadeClass } = useScrollFades();
  // The list's own scroll bar width, so the tab pills keep equal side insets with or without one.
  const railRef = useCallback(
    (node: HTMLElement | null) => {
      attachRail(node);
      if (!node) {
        return;
      }
      // Observer only (it fires once on observe): a read mid-commit forces layout.
      const sync = () => {
        const width = `${node.offsetWidth - node.clientWidth}px`;
        if ((node.style.getPropertyValue("--rail-scrollbar") || "0px") !== width) {
          node.style.setProperty("--rail-scrollbar", width);
        }
      };
      const observer = new ResizeObserver(sync);
      observer.observe(node);
      return () => {
        observer.disconnect();
        attachRail(null);
      };
    },
    [attachRail],
  );
  const visibleTabs = useMemo(() => TABS.filter((tab) => settingsTabVisible(tab.id, isOwner)), [isOwner]);
  // A group whose every tab is hidden (a managed account) drops its heading too.
  const navGroups = useMemo(
    () =>
      SETTINGS_NAV_GROUPS.map((group) => ({
        headingKey: group.headingKey,
        tabs: visibleTabs.filter((tab) => group.ids.includes(tab.id)),
      })).filter((group) => group.tabs.length > 0),
    [visibleTabs],
  );
  const open = useSettingsDialogStore((s) => s.open);
  const requestedTab = useSettingsDialogStore((s) => s.activeTab);
  const activeTab = resolveSettingsTab(requestedTab, isOwner);
  const setActiveTab = useSettingsDialogStore((s) => s.setActiveTab);
  const closeDialog = useSettingsDialogStore((s) => s.closeDialog);
  const browsing = useSettingsDialogStore((s) => s.browsing);
  const browseTabs = useSettingsDialogStore((s) => s.browseTabs);
  const listShown = !stacked || browsing;
  const panelShown = !stacked || !browsing;
  const backRef = useRef<HTMLButtonElement | null>(null);
  // A window that narrows (a turned phone) keeps its open panel.
  useEffect(() => {
    if (open && browsing && !stacked) {
      setActiveTab(activeTab);
    }
  }, [open, browsing, stacked, activeTab, setActiveTab]);
  const opener = useSettingsDialogStore((s) => s.opener);
  const openerFallback = useSettingsDialogStore((s) => s.openerFallback);
  const reduced = useReducedMotion();
  const [query, setQuery] = useState("");

  // On idle after startup: prefetch the opening tab and the shortcuts list.
  useEffect(() => {
    let cancelIdle: (() => void) | undefined;
    const timer = window.setTimeout(() => {
      cancelIdle = scheduleIdleTask(() => {
        prefetchTab(resolveSettingsTab(useSettingsDialogStore.getState().activeTab, isOwner));
        prefetchTab("keyboard-shortcuts");
      }, 2000);
    }, STARTUP_PREFETCH_DELAY_MS);
    return () => {
      window.clearTimeout(timer);
      cancelIdle?.();
    };
  }, [isOwner]);

  // Prefetch other panels on idle once opened; nothing runs while closed.
  useEffect(() => {
    if (!open || tabsLeftToPrefetch.length === 0) {
      return;
    }
    let cancel: (() => void) | undefined;
    const next = () => {
      // Panels already loaded or loading cost no slot.
      for (let id = tabsLeftToPrefetch.shift(); id; id = tabsLeftToPrefetch.shift()) {
        if (prefetchTab(id)) {
          break;
        }
      }
      if (tabsLeftToPrefetch.length > 0) {
        cancel = scheduleIdleTask(next);
      }
    };
    cancel = scheduleIdleTask(next);
    return () => cancel?.();
  }, [open]);

  const searching = query.trim() !== "";
  const searchTabs = useMemo(
    () =>
      searching
        ? visibleTabs.map((tab) => {
            const tabLabel = tabName(tab, t);
            return {
              tab,
              tabLabel,
              tabHaystack: foldSearchText(tabLabel),
              rows: settingsSearchRows(
                renderedSearchEntries(
                  SETTINGS_SEARCH_INDEX,
                  tab.id,
                  hubSource,
                  isOwner,
                  canUpgradeToFullInstall,
                ),
                tab.id,
                t,
                findMessage,
              ),
            };
          })
        : null,
    [searching, t, visibleTabs, hubSource, isOwner, canUpgradeToFullInstall],
  );

  const results = useMemo(() => {
    const tokens = searchTerms(query);
    if (!searchTabs || tokens.length === 0) {
      return null;
    }
    const collect = (matches: typeof searchRowMatches, withAbout: boolean) =>
      searchTabs
        .map(({ tab, tabLabel, tabHaystack, rows }) => {
          const entries = new Map<string, { about?: string; near?: string }>();
          for (const row of rows) {
            if (!entries.has(row.label) && matches(row, tabHaystack, tokens)) {
              entries.set(row.label, {
                near: row.near,
                about:
                  withAbout && row.about && !searchRowMatches(row, tabHaystack, tokens)
                    ? aboutSnippet(row.about, tokens)
                    : undefined,
              });
            }
          }
          return {
            tab,
            tabLabel,
            entries: [...entries].map(([label, more]) => ({ label, ...more })),
            named: [...entries.keys()].some((label) =>
              tokens.every((token) => foldSearchText(label).includes(token)),
            ),
            tabMatches: searchTabMatches(tabHaystack, tokens),
          };
        })
        .filter((r) => r.tabMatches || r.entries.length > 0)
        // Pages with the word in a name come before pages that only know it as a synonym.
        .sort((a, b) => Number(b.named) - Number(a.named));
    const byName = collect(searchRowMatches, false);
    if (byName.reduce((n, r) => n + r.entries.length, 0) >= FEW_RESULTS) {
      return byName;
    }
    return collect(
      (row, tab, words) => searchRowMatches(row, tab, words) || searchAboutMatches(row, tab, words),
      true,
    );
  }, [query, searchTabs]);
  // The results as one list, for the arrow keys. The first row leads, not the page above it.
  const flatResults = useMemo(
    () =>
      (results ?? []).flatMap(({ tab, entries }) => [
        { tab: tab.id } as SearchResult,
        ...entries.map(({ label, near }): SearchResult => ({ tab: tab.id, entry: label, near })),
      ]),
    [results],
  );
  const [picked, setPicked] = useState<number | null>(null);
  const firstRow = flatResults.findIndex((r) => r.entry !== undefined);
  const pickedIndex = Math.min(picked ?? Math.max(0, firstRow), flatResults.length - 1);
  const pickedResult = flatResults[pickedIndex];
  const pickedRef = useRef<HTMLButtonElement | null>(null);
  useEffect(() => {
    if (picked !== null) pickedRef.current?.scrollIntoView({ block: "nearest" });
  }, [picked]);

  const [pendingScroll, setPendingScroll] = useState<PendingScroll | null>(null);
  const clearPendingScroll = useCallback(() => setPendingScroll(null), []);
  // Last result opened; the query stays so the list can be reused.
  const [openedResult, setOpenedResult] = useState<{
    tab: SettingsTab;
    entry?: string;
  } | null>(null);
  const mainScrollRef = useRef<HTMLDivElement | null>(null);

  // Opened from outside for one row (Ctrl+K).
  const entryRequested = useSettingsDialogStore((s) => s.entryRequested);
  useEffect(() => {
    if (!open || !entryRequested) {
      return;
    }
    useSettingsDialogStore.getState().consumeEntryRequest();
    setPendingScroll({ tab: activeTab, entry: entryRequested.label, near: entryRequested.near });
  }, [open, entryRequested, activeTab]);

  const openResult = ({ tab, entry, near }: SearchResult) => {
    setActiveTab(tab);
    setOpenedResult({ tab, entry });
    setPendingScroll(entry ? { tab, entry, near } : null);
  };
  const pickProps = (tab: SettingsTab, entry?: string) => {
    const here = pickedResult?.tab === tab && pickedResult.entry === entry;
    return { ref: here ? pickedRef : undefined, "data-picked": here || undefined };
  };
  // A panel link can switch tabs, so mark the opened row only while its tab is shown.
  const currentResult = openedResult?.tab === activeTab ? openedResult : null;
  const search = (words: string) => {
    setQuery(words);
    setPicked(null);
    setOpenedResult(null);
  };
  const clearSearch = () => search("");
  const onSearchKeyDown = (event: React.KeyboardEvent<HTMLInputElement>) => {
    if (event.nativeEvent.isComposing || !flatResults.length) return;
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      const step = event.key === "ArrowDown" ? 1 : -1;
      setPicked((pickedIndex + step + flatResults.length) % flatResults.length);
    } else if (event.key === "Enter" && pickedResult) {
      event.preventDefault();
      openResult(pickedResult);
    }
  };

  useEffect(() => {
    if (open) {
      return;
    }
    const frame = window.requestAnimationFrame(() => {
      setQuery("");
      setOpenedResult(null);
      setPendingScroll(null);
    });
    return () => window.cancelAnimationFrame(frame);
  }, [open]);
  const tabButtonRefs = useRef<Record<SettingsTab, HTMLButtonElement | null>>({
    accounts: null,
    general: null,
    profile: null,
    appearance: null,
    resources: null,
    chat: null,
    code: null,
    characters: null,
    assistants: null,
    personalization: null,
    sandbox: null,
    "web-search": null,
    browser: null,
    "computer-use": null,
    voice: null,
    connections: null,
    connectors: null,
    "keyboard-shortcuts": null,
    library: null,
    data: null,
    "import-export": null,
    knowledge: null,
    "api-keys": null,
    "linked-devices": null,
    "remote-lan": null,
    agents: null,
    debugging: null,
    about: null,
  });

  const focusTabButton = useCallback((tab: SettingsTab): boolean => {
    const button = tabButtonRefs.current[tab];
    if (!button) {
      return false;
    }
    button.focus({ preventScroll: true });
    if (document.activeElement !== button) {
      return false;
    }
    // "nearest" moves only the list, never the panel beside it.
    button.scrollIntoView({ block: "nearest", inline: "nearest" });
    return true;
  }, []);

  // Tab changes while open (a search result, a deep link): focus follows the active tab.
  useEffect(() => {
    if (!open) {
      return;
    }
    const frame = window.requestAnimationFrame(() => {
      if (!listShown) {
        backRef.current?.focus({ preventScroll: true });
      } else if (document.activeElement !== tabButtonRefs.current[activeTab]) {
        focusTabButton(activeTab);
      }
    });
    return () => window.cancelAnimationFrame(frame);
  }, [open, activeTab, listShown, focusTabButton]);

  const unseenUpdate = useUnseenUpdate();
  const renderNavTab = (tab: TabDef) => {
    const active = activeTab === tab.id;
    return (
      <button
        key={tab.id}
        // Stable handle for UI tests: the label is translated.
        data-testid={`settings-tab-${tab.id}`}
        ref={(node) => {
          tabButtonRefs.current[tab.id] = node;
        }}
        type="button"
        onClick={() => setActiveTab(tab.id)}
        className={cn(
          "relative flex h-[calc(32px*var(--ui-space-scale,1))] items-center gap-3 rounded-md px-2.5 text-ui-15 font-normal transition-colors",
          // Otherwise the flex item shrinks to its text when the list scrolls.
          "shrink-0",
          "focus-visible:outline-none",
          "group-data-stacked/settings:h-[calc(44px*var(--ui-space-scale,1))] group-data-stacked/settings:gap-3.5 group-data-stacked/settings:text-ui-16",
          active && !stacked
            ? "text-accent-foreground"
            : "text-[#383835] dark:text-foreground hover:bg-accent hover:text-accent-foreground focus-visible:ring-1 focus-visible:ring-ring",
        )}
      >
        {active && !stacked && (
          <motion.span
            layoutId="settings-active-pill"
            className="absolute inset-0 rounded-md bg-accent"
            transition={
              reduced
                ? { duration: 0 }
                : {
                    type: "spring",
                    stiffness: 500,
                    damping: 35,
                    mass: 0.5,
                  }
            }
          />
        )}
        {tab.iconComponent ? (
          <tab.iconComponent className="relative z-10 size-icon" />
        ) : tab.icon ? (
          <HugeiconsIcon
            icon={tab.icon}
            strokeWidth={1.75}
            className="relative z-10 size-icon"
          />
        ) : null}
        <span className="relative z-10 min-w-0 truncate">
          {tabName(tab, t)}
        </span>
        {tab.id === "general" && unseenUpdate && <UpdateDot className="relative z-10" />}
        {stacked && (
          <HugeiconsIcon
            icon={ChevronRightStandardIcon}
            strokeWidth={1.75}
            className="ml-auto size-4 shrink-0 text-muted-foreground/60"
          />
        )}
      </button>
    );
  };

  return (
    <>
      <Dialog open={open} onOpenChange={(o) => !o && closeDialog()}>
        <DialogContent
          data-settings-dialog
          onEscapeKeyDown={(event) => {
            const input = event.target;
            // Escape empties a search first; the next one closes the dialog.
            if (
              input instanceof HTMLInputElement &&
              input.value &&
              (input.hasAttribute("data-connector-search") ||
                input.dataset.typeToActivate === "settings-search")
            ) {
              event.preventDefault();
            }
            // Escape closes the suggestion popup, not the dialog.
            if (input instanceof HTMLInputElement && input.getAttribute("role") === "combobox" && input.getAttribute("aria-expanded") === "true") {
              event.preventDefault();
            }
          }}
          showCloseButton={false}
          // One focus move: each one restyles the page in WebKit.
          onOpenAutoFocus={(e) => {
            if (focusTabButton(activeTab)) {
              e.preventDefault();
            }
          }}
          overlayClassName="bg-black/40"
          overlayTone="strong"
          onCloseAutoFocus={(e) => {
            // radix loses its previous-focus reference when tab focus runs in requestAnimationFrame.
            const focusTarget = [opener, openerFallback].find(
              (element) =>
                element?.isConnected && !element.closest("[inert], [hidden]"),
            );
            if (focusTarget) {
              e.preventDefault();
              focusTarget.focus({ preventScroll: true });
            }
          }}
          className={cn(
            "settings-surface !max-w-[min(1040px,calc(100vw-2rem))] h-[min(780px,calc(100dvh-var(--studio-window-chrome-top,0px)-2.5rem))] w-[min(1040px,calc(100vw-2rem))] p-0 overflow-hidden",
            "shadow-border rounded-2xl border border-border ring-0",
            // Same chrome-subtracted height the shared DialogContent uses at this
            // breakpoint: a plain h-dvh wins tailwind-merge and would hang the surface
            // (and its overflow-hidden bottom edge) below the window. 0px on web.
            "max-sm:h-[calc(100dvh-var(--studio-window-chrome-top,0px))] max-sm:w-dvw max-sm:!max-w-none max-sm:rounded-none max-sm:border-0",
            "3xl:w-[min(1220px,calc(100vw-2rem))] 3xl:!max-w-[min(1220px,calc(100vw-2rem))] 3xl:h-[min(960px,calc(100dvh-var(--studio-window-chrome-top,0px)-2rem))]",
          )}
        >
          <DialogTitle className="sr-only">
            {t("settings.dialog.title")}
          </DialogTitle>
          <DialogDescription className="sr-only">
            {t("settings.dialog.description")}
          </DialogDescription>
          <div
            data-stacked={stacked || undefined}
            className="group/settings relative flex h-full min-h-0 min-w-0 w-full flex-col"
          >
            {/* Visual only: the dialog's sr-only DialogTitle already names it. */}
            <p
              aria-hidden={true}
              hidden={!listShown}
              className="flex h-[calc(46px*var(--ui-space-scale,1))] shrink-0 items-center border-b border-border px-5 text-ui-16 font-semibold text-foreground group-data-stacked/settings:h-[calc(54px*var(--ui-space-scale,1))] group-data-stacked/settings:border-b-0 group-data-stacked/settings:text-xl"
            >
              {t("settings.dialog.title")}
            </p>
            <div className="flex min-h-0 min-w-0 flex-1 group-data-stacked/settings:flex-col">
            {/* Match the app shell: tabs on the sidebar fill, content on the
                page fill, so both track the active palette. */}
            <aside
              hidden={!listShown}
              className={cn(
                "flex w-[min(calc(224px*var(--ui-space-scale,1)),50%)] shrink-0 flex-col border-r border-border text-foreground px-2 pt-4 pb-2 group-data-stacked/settings:min-h-0 group-data-stacked/settings:pt-0 group-data-stacked/settings:w-full group-data-stacked/settings:flex-1 group-data-stacked/settings:border-r-0",
                !stacked && "md:max-lg:w-[min(calc(208px*var(--ui-space-scale,1)),50%)]",
              )}
            >
              <div className="relative mx-1 mb-3 shrink-0">
                <HugeiconsIcon
                  icon={Search01Icon}
                  strokeWidth={1.75}
                  className="pointer-events-none absolute top-1/2 left-2.5 size-icon -translate-y-1/2 text-muted-foreground"
                />
                <input
                  value={query}
                  onChange={(e) => search(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Escape" && query) {
                      e.stopPropagation();
                      clearSearch();
                      return;
                    }
                    onSearchKeyDown(e);
                  }}
                  data-type-to-activate="settings-search"
                  placeholder={t("common.search")}
                  aria-label={t("settings.dialog.searchPlaceholder")}
                  className="h-[calc(28px*var(--ui-space-scale,1))] w-full rounded-md border-0 bg-[rgb(0_0_0_/_calc(0.05*var(--contrast-wash-gain,1)))] pr-8 pl-[calc(var(--spacing)*5.5+var(--icon-size))] text-ui-15 text-foreground outline-none transition-colors placeholder:text-muted-foreground focus-visible:ring-1 focus-visible:ring-ring dark:bg-[rgb(255_255_255_/_calc(0.06*var(--contrast-wash-gain,1)))] group-data-stacked/settings:h-[calc(40px*var(--ui-space-scale,1))]"
                />
                {query && (
                  <button
                    type="button"
                    onClick={clearSearch}
                    aria-label={t("settings.dialog.closeAriaLabel")}
                    className="absolute top-1/2 right-2 flex size-4 -translate-y-1/2 items-center justify-center rounded-sm text-muted-foreground hover:text-foreground"
                  >
                    <HugeiconsIcon icon={CancelCircleIcon} className="size-4" />
                  </button>
                )}
              </div>
              {results ? (
                <div className="hover-scrollbar flex min-h-0 flex-1 flex-col gap-1 overflow-y-auto p-1 group-data-stacked/settings:[&_button]:h-[calc(40px*var(--ui-space-scale,1))]">
                  {results.length === 0 ? (
                    <p className="px-3 py-2 text-sm text-muted-foreground">
                      {t("settings.dialog.searchNoResults")}
                    </p>
                  ) : (
                    results.map(({ tab, tabLabel, entries }) => (
                      <div key={tab.id} className="flex flex-col">
                        <button
                          type="button"
                          {...pickProps(tab.id)}
                          onClick={() => openResult({ tab: tab.id })}
                          aria-current={
                            currentResult?.tab === tab.id && !currentResult.entry
                              ? "true"
                              : undefined
                          }
                          className="flex h-[calc(30px*var(--ui-space-scale,1))] items-center gap-3 rounded-md px-2.5 text-ui-14 text-muted-foreground transition-colors hover:bg-accent hover:text-accent-foreground data-picked:ring-1 data-picked:ring-ring data-picked:ring-inset aria-[current=true]:bg-accent aria-[current=true]:text-accent-foreground"
                        >
                          {tab.iconComponent ? (
                            <tab.iconComponent className="size-icon shrink-0" />
                          ) : tab.icon ? (
                            <HugeiconsIcon
                              icon={tab.icon}
                              strokeWidth={1.75}
                              className="size-icon shrink-0"
                            />
                          ) : null}
                          <span className="min-w-0 truncate">
                            <MatchedText text={tabLabel} query={query} />
                          </span>
                        </button>
                        {entries.map(({ label: entry, about, near }) => (
                          <button
                            key={entry}
                            type="button"
                            {...pickProps(tab.id, entry)}
                            onClick={() => openResult({ tab: tab.id, entry, near })}
                            aria-current={
                              currentResult?.tab === tab.id &&
                              currentResult.entry === entry
                                ? "true"
                                : undefined
                            }
                            className="flex flex-col items-start justify-center rounded-md pl-[calc(var(--spacing)*5.5+var(--icon-size))] pr-2.5 text-left text-ui-15 text-foreground transition-colors hover:bg-accent hover:text-accent-foreground data-picked:ring-1 data-picked:ring-ring data-picked:ring-inset aria-[current=true]:bg-accent aria-[current=true]:text-accent-foreground h-auto! min-h-[calc(30px*var(--ui-space-scale,1))] py-1 leading-ui-19 group-data-stacked/settings:min-h-[calc(40px*var(--ui-space-scale,1))]"
                          >
                            <span className="line-clamp-2 w-full">
                              <MatchedText text={entry} query={query} />
                            </span>
                            {about ? (
                              <span className="w-full truncate text-ui-13p5 text-muted-foreground">
                                <MatchedText text={about} query={query} />
                              </span>
                            ) : null}
                          </button>
                        ))}
                      </div>
                    ))
                  )}
                </div>
              ) : null}
              <nav
                ref={railRef}
                onScroll={onRailScroll}
                className={cn(
                  // Scroll bar at the panel edge: right padding gives back --rail-scrollbar, left
                  // widens to match.
                  "hover-scrollbar settings-rail-fade -mx-2 flex min-h-0 flex-1 flex-col gap-0.5 overflow-y-auto py-1 pl-[max(calc(var(--spacing)*3),var(--rail-scrollbar,0px))] pr-[max(0px,calc(var(--spacing)*3-var(--rail-scrollbar,0px)))]",
                  railFadeClass,
                  results !== null && "hidden",
                )}
              >
                {navGroups.map((group, index) => {
                  const headingId = group.headingKey ? `settings-nav-group-${index}` : undefined;
                  return (
                    <div
                      key={group.headingKey ?? `group-${index}`}
                      className="relative flex flex-col gap-0.5 [&:not(:first-child)]:mt-2.5 [&:not(:first-child)]:border-t [&:not(:first-child)]:border-border [&:not(:first-child)]:pt-2.5"
                    >
                      {headingId && group.headingKey ? (
                        <h3
                          id={headingId}
                          className="sr-only"
                        >
                          {t(group.headingKey)}
                        </h3>
                      ) : null}
                      {/* The heading stays outside the group it names, so screen readers say it once. */}
                      <div
                        // biome-ignore lint/a11y/useSemanticElements: a fieldset brings a default box and min-width.
                        role="group"
                        aria-labelledby={headingId}
                        className="flex flex-col gap-0.5"
                      >
                        {group.tabs.map(renderNavTab)}
                      </div>
                    </div>
                  );
                })}
              </nav>
            </aside>

            <button
              type="button"
              onClick={closeDialog}
              className="absolute top-[calc(8px*var(--ui-space-scale,1))] end-3 z-10 flex size-[calc(30px*var(--ui-space-scale,1))] items-center justify-center rounded-md text-[#383835] dark:text-foreground transition-colors hover:bg-accent hover:text-accent-foreground focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring group-data-stacked/settings:top-2 group-data-stacked/settings:size-[calc(40px*var(--ui-space-scale,1))]"
              aria-label={t("settings.dialog.closeAriaLabel")}
            >
              <HugeiconsIcon icon={Cancel01Icon} className="size-4 group-data-stacked/settings:size-4.5" />
            </button>

            <main className="relative flex min-h-0 min-w-0 flex-1 flex-col" hidden={!panelShown}>
                {stacked && (
                  <div className="flex h-[calc(54px*var(--ui-space-scale,1))] shrink-0 items-center px-2">
                    <button
                      ref={backRef}
                      type="button"
                      onClick={browseTabs}
                      className="flex h-[calc(40px*var(--ui-space-scale,1))] items-center gap-1 rounded-md pr-3.5 pl-2 font-heading text-ui-16 font-medium text-foreground transition-colors hover:bg-accent focus-visible:outline-none focus-visible:ring-1 focus-visible:ring-ring"
                    >
                      <HugeiconsIcon icon={ChevronLeftStandardIcon} strokeWidth={1.75} className="size-5" />
                      {t("settings.dialog.title")}
                    </button>
                  </div>
                )}
                <div
                  ref={mainScrollRef}
                  data-settings-main-scroll=""
                  // Native bar hidden (index.css); the drawn thumb overlays the edge.
                  className="relative flex min-h-0 min-w-0 flex-1 flex-col overflow-y-auto ps-6 pe-8 pt-5 pb-10 group-data-stacked/settings:px-5 group-data-stacked/settings:pt-2"
                >
                  <SettingsPanelPane
                    activeTab={activeTab}
                    isOwner={isOwner}
                    pendingScroll={pendingScroll}
                    onPendingScrollDone={clearPendingScroll}
                    scrollRef={mainScrollRef}
                  />
                </div>
                {/* Drawn: a macOS overlay bar insets its thumb and ignores ::-webkit-scrollbar. */}
                <ListScrollbar
                  target={mainScrollRef}
                  flush={true}
                  inset={2}
                  thumbClassName="settings-scroll-thumb"
                />
            </main>
            </div>
          </div>
        </DialogContent>
      </Dialog>
    </>
  );
}
