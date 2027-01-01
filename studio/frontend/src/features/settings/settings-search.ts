// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Unsloth AI Inc. team. All rights reserved. See /studio/LICENSE.AGPL-3.0

import type { TranslationKey } from "@/i18n";
import type { HubSource } from "@/lib/hf-endpoint";
import "../../i18n/en/surfaces.ts";
import { foldSearchText, searchTerms } from "../../lib/search-match.ts";
import type { SettingsTab } from "./stores/settings-dialog-store";

/** Tab names always match, so tabs without translatable rows stay reachable. */
export const SETTINGS_SEARCH_INDEX: Record<SettingsTab, TranslationKey[]> = {
  accounts: [
    "settings.accounts.title",
    "settings.accounts.create",
    "settings.general.managedProviderUrls.sectionTitle",
    "settings.general.managedProviderUrls.enableLabel",
  ],
  general: [
    "settings.general.password",
    "settings.about.packageVersion",
    "settings.general.huggingFaceToken",
    "settings.appearance.language.label",
    "settings.appearance.language.spellCheck",
    "settings.appearance.language.spellCheckLanguage",
    "settings.general.display.title",
    "settings.general.display.time",
    "settings.general.display.fahrenheit",
    "settings.general.notifications.sectionTitle",
    "settings.general.notifications.showLoadedModels",
    "settings.general.notifications.updateReminders",
    "settings.general.previewSharing.sectionTitle",
    "settings.general.previewSharing.enableLabel",
    "settings.general.previewSharing.revokeLabel",
    "settings.general.rag.sectionTitle",
    "settings.general.rag.embeddingModel",
    "settings.general.rag.device",
    "settings.general.mlWarmup.sectionTitle",
    "settings.general.mlWarmup.hardwareLabel",
    "settings.general.mlWarmup.textLabel",
    "settings.general.mlWarmup.datasetsLabel",
    "settings.general.mlWarmup.mediaLabel",
    "settings.general.mlWarmup.quantizationLabel",
    "settings.general.helperLlm.preloadOnStartup",
    "settings.general.transfers.sectionTitle",
    "settings.general.hub.source",
    "settings.general.hub.endpoint",
    "settings.general.hub.datasetsServer",
    "settings.general.downloads.transport",
    "settings.general.downloads.https",
    "settings.general.downloads.xet",
    "settings.general.downloads.auto",
    "settings.general.downloads.speedLimit",
    "settings.general.uploads.maxUploadSize",
    "settings.general.resetPreferences.sectionTitle",
    "settings.general.resetPreferences.label",
  ],
  profile: [
    "settings.profile.title",
    "settings.profile.description",
    "settings.profile.displayName",
    "settings.profile.nickname",
    "settings.general.password",
    // Only always-rendered labels: the avatarShape popover and conditional cards have no anchor.
    "settings.profile.stats.title",
    "settings.profile.stats.lifetimeTokens",
    "settings.profile.stats.peakTokens",
    "settings.profile.stats.longestChat",
    "settings.profile.stats.currentStreak",
    "settings.profile.stats.longestStreak",
  ],
  appearance: [
    "chatBackground.title",
    "chatBackground.material",
    "chatBackground.glassTheme",
    "chatBackground.materialStyle",
    "chatBackground.materialMenus",
    "chatBackground.materialStrength",
    "chatBackground.lens",
    "chatBackground.fade",
    "chatBackground.zoom",
    "chatBackground.effect",
    "chatBackground.visibility",
    "chatBackground.blur",
    "settings.appearance.theme.label",
    "settings.appearance.theme.title",
    "settings.appearance.custom.preferencesTitle",
    "settings.appearance.palette.label",
    "settings.appearance.holiday.label",
    "settings.appearance.custom.colors.accent",
    "settings.appearance.custom.colors.background",
    "settings.appearance.custom.colors.foreground",
    "settings.appearance.custom.uiFont.label",
    "settings.appearance.custom.headingFont.label",
    "settings.appearance.custom.chatFont.label",
    "settings.profile.greetingSloth",
    "settings.appearance.code.title",
    "settings.appearance.custom.codeFont.label",
    "settings.appearance.code.lineNumbers.label",
    "settings.appearance.code.wordWrap.label",
    "settings.appearance.code.ligatures.label",
    "settings.appearance.code.tabSize.label",
    "settings.appearance.composer.title",
    "settings.appearance.custom.chatWidth.label",
    "settings.chat.composerPosition",
    "chatBackground.outline",
    "settings.chat.modelPickerSize.title",
    "settings.chat.modelPickerSize.width",
    "settings.chat.modelPickerSize.height",
    "settings.chat.modelPickerSize.scale",
    "settings.chat.modelSelection.pickerMonochromeIcons",
    "settings.appearance.custom.contrast.label",
    "settings.appearance.custom.corners.label",
    "settings.appearance.custom.pointerCursors.label",
    "settings.appearance.custom.reduceMotion.label",
    "settings.appearance.custom.uiFontSize.label",
    "settings.appearance.custom.interfaceScale.label",
    "settings.appearance.custom.elementOutline.label",
    "settings.appearance.custom.codeFontSize.label",
    "settings.appearance.custom.fontSmoothing.label",
    "settings.appearance.layout.compactSidebar",
    "settings.appearance.sidebarNav.title",
    "settings.appearance.sidebarMenu.title",
    "settings.appearance.sidebarMenu.darkModeToggle",
  ],
  resources: [
    "settings.resources.liveMonitor.title",
    "settings.resources.liveMonitor.cpu",
    "settings.resources.liveMonitor.ram",
    "settings.resources.liveMonitor.vram",
    "settings.resources.liveMonitor.disk",
    "settings.resources.liveMonitor.refreshRate",
    "settings.resources.liveMonitor.unslothShare",
    "settings.resources.liveMonitor.modelBreakdown",
    "settings.resources.floatingWindow",
    "settings.resources.showFloatingWindow",
    "settings.resources.liveMonitor.detailedView",
    "settings.resources.monitorPage",
    "settings.resources.monitorWindow",
    "settings.resources.gpu.title",
    "settings.resources.modelMemory.title",
    "settings.resources.modelMemory.keepResident",
    "settings.resources.modelMemory.noRamReserve",
    "settings.resources.modelMemory.multiModel",
    "settings.resources.modelMemory.allowOversizedLoad",
    "settings.general.modelAutoSwitch.mediaIdleUnload",
    "settings.resources.storage.title",
    "settings.resources.storage.modelsFolder",
    "settings.resources.storage.projectsFolder.label",
    "settings.resources.storage.futureDownloads",
    "settings.resources.storage.systemDisk",
    "settings.resources.storage.caches.label",
    "settings.resources.llamaBackend.title",
    "settings.resources.llamaBackend.label",
    "settings.resources.llamaBackend.customPath.label",
    "settings.resources.environment.title",
    "settings.resources.environment.backend",
    "settings.resources.environment.python",
    "settings.resources.environment.torch",
    "settings.resources.environment.transformers",
    "settings.resources.liveUpdates",
    "settings.about.engines.title",
    "settings.about.llamaCppVersion",
    "settings.about.whisperCppVersion",
    "settings.about.audioCppVersion",
    "settings.about.engines.updatesLabel",
    "managedEngines.title",
    "settings.general.developerMode.sectionTitle",
    "settings.general.developerMode.videoCpu",
    "settings.general.developerMode.claudeAgent",
  ],
  chat: [
    "composerSettings.title",
    "composerSettings.sendShortcut",
    "composerSettings.followUp",
    "composerSettings.shareDraft",
    "composerSettings.draftPreview",
    "composerSettings.richPaste",
    "settings.chat.pastedTextThreshold",
    "composerSettings.showContext",
    "settings.appearance.custom.sentAttachments.label",
    "settings.general.chatDefaults",
    "settings.chat.turnNavigation",
    "settings.chat.groups.conversations.title",
    "settings.chat.groups.replies.title",
    "settings.chat.groups.thinkingTools.title",
    "settings.chat.library.label",
    "settings.chat.groups.display.title",
    "settings.chat.modelSelection.title",
    "settings.chat.modelSelection.fitOnDeviceOnly",
    "settings.chat.modelSelection.pickerExpandLoaded",
    "settings.chat.modelSelection.showMemoryBar",
    "settings.chat.modelSelection.expandQuantizations",
    "settings.chat.modelSelection.showAllQuantizations",
    "settings.chat.currentDate.label",
    "settings.chat.temporaryByDefault",
    "settings.general.autoTitleNewChats",
    "settings.chat.projectAttachments",
    "settings.chat.rememberParamsPerModel",
    "settings.chat.autoCompact",
    "settings.chat.autoCompactAt",
    "settings.chat.keepRunningWhenTabClosed",
    "settings.chat.toolResultLimit",
    "settings.chat.firstTokenLabel",
    "settings.chat.autoScroll",
    "settings.chat.replyNotification",
    "settings.chat.view.label",
    "settings.chat.thinking.visibility",
    "settings.chat.tools.visibility",
    "settings.chat.tools.foldIntoThinking",
    "settings.chat.tools.followUpQuestions",
    "settings.chat.nextMessage",
    "settings.chat.recap",
    "settings.chat.webSearch.images",
    "settings.chat.showLinkPreviews",
    "settings.chat.showReplyTimes",
    "settings.chat.showResponseModel",
    "settings.chat.showGenerationDetails",
    "settings.chat.generationStatsUpdates",
    "settings.chat.groups.menu.title",
    "settings.chat.menu.descriptions",
    "settings.chat.menu.width",
  ],
  browser: [
    "browser.agentSettings.title",
    "browser.agentSettings.enable",
    "browser.agentSettings.history",
    "browser.agentSettings.scripts",
    "browser.agentSettings.cursor",
    "browser.agentSettings.permissionsTitle",
    "browser.linksTitle",
    "browser.openLinksSetting",
    "browser.openFilesSetting",
    "settings.chat.artifacts.title",
    "settings.chat.artifacts.collapseHtmlBlocks",
    "settings.chat.artifacts.allowNetworkAccess",
    "browser.tabsTitle",
    "browser.switchToNewTabsSetting",
    "browser.defaultZoomSetting",
    "browser.blockAdsSetting",
    "browser.addressBarTitle",
    "browser.searchEngineSetting",
    "browser.showFullUrlSetting",
    "browser.newTabPageTitle",
    "browser.showSuggestedSetting",
    "browser.showRecentsSetting",
    "browser.hiddenSuggestionsSetting",
    "browser.bookmarksTitle",
    "browser.bookmarksToolbarSetting",
    "browser.bookmarks.showEditor",
    "browser.importBookmarksSetting",
    "browser.downloadsTitle",
    "browser.askWhereToSaveSetting",
    "browser.askBeforeDownloadingSetting",
    "browser.askBeforeProgramDownloadsSetting",
    "browser.downloadSitesSetting",
    "browser.saveDownloadHistorySetting",
    "browser.capture.title",
    "browser.capture.camera",
    "browser.capture.microphone",
    "browser.capture.sites",
    "browser.browsingDataTitle",
    "browser.saveHistorySetting",
    "browser.historyRetentionSetting",
    "browser.importHistorySetting",
    "browser.historySetting",
    "browser.downloadsSetting",
    "browser.clearDataSetting",
    "browser.annotationsTitle",
    "browser.annotationScreenshotsSetting",
  ],
  library: [
    "settings.library.storageSection",
    "settings.library.locationsSection",
    "settings.library.locationUploads",
    "settings.library.locationExports",
    "settings.library.layoutSection",
    "settings.library.cardSize",
    "settings.library.imageLayout",
    "settings.library.showCardDates",
    "settings.library.downloadsSection",
    "settings.library.imageInfoStamp",
    "settings.library.browsingSection",
    "settings.library.startTab",
    "settings.library.sort",
    "settings.library.suggestedLimit",
    "settings.library.tabsSection",
    "settings.library.contentSection",
    "settings.library.showChatAttachments",
    "settings.library.showChatToolFiles",
    "settings.library.showGeneratedMedia",
    "settings.library.categoryFineTunes",
    "settings.library.deletingSection",
    "settings.library.confirmDelete",
    "settings.library.reset",
  ],
  data: [
    "settings.data.manageFiles.label",
    "settings.data.chatsSection",
    "settings.data.fineTuneExport",
    "settings.data.archivedChats",
    "settings.data.archiveUnused",
    "settings.data.archiveAllChats",
    "settings.data.confirmBeforeDeleting",
    "settings.data.sandboxFiles",
    "settings.data.deletionSection",
    "settings.data.archives",
    "settings.data.archivedImages",
    "settings.data.archivedVideos",
    "settings.data.archivedAudio",
    "settings.data.uploadedFiles",
    "settings.data.filesSection",
    "settings.library.dataStorage",
    "settings.chat.clearAllChats",
    "settings.general.rag.sectionTitle",
    "settings.general.rag.embeddingModel",
    "settings.general.rag.device",
  ],
  "import-export": [
    "settings.importExport.title",
    "settings.importExport.syncSection",
    "settings.importExport.keepInSync",
    "settings.importExport.contentToSync",
    "settings.importExport.fromAppsSection",
    "settings.importExport.otherApps",
    "settings.importExport.unslothRow",
    "settings.importExport.fromFileSection",
    "settings.chat.importChats",
    "settings.chat.exportHistory",
    "settings.importExport.exportChoose",
    "settings.importExport.exportSection",
    "settings.data.fineTuneExport",
  ],
  knowledge: [
    "settings.general.rag.sectionTitle",
    "settings.general.rag.embeddingModel",
    "settings.general.rag.device",
  ],
  assistants: [
    "settings.assistants.newChatSection",
    "settings.assistants.starters",
    "settings.assistants.modelHint",
    "settings.assistants.defaultAssistant",
    "settings.assistants.chatSection",
    "settings.assistants.newSection",
    "characters.assistants.webFetch",
    "characters.assistants.deepResearch",
    "characters.assistants.codeTools",
    "characters.assistants.mcpTools",
    "characters.assistants.thinking",
    "settings.assistants.yoursSection",
  ],
  characters: [
    "settings.characters.cardShape",
    "settings.characters.sort",
    "settings.characters.avatars",
    "settings.characters.timestamps",
    "settings.characters.replySuggestions",
    "settings.characters.trimIncomplete",
    "settings.characters.collapseBlankLines",
    "settings.characters.examples",
    "settings.characters.loreScanDepth",
    "settings.characters.loreBudget",
    "settings.characters.replyOrder",
    "settings.characters.selfReplies",
  ],
  "api-keys": [
    "settings.apiKeys.title",
    "settings.apiKeys.description",
    "settings.apiKeys.accessTokens",
    "settings.apiKeys.audioApi.title",
    "settings.apiKeys.mediaApi.title",
    "settings.apiKeys.trainingApi.title",
    "settings.apiKeys.decisionApi.title",
    "settings.apiKeys.decisionApi.enable",
    "settings.apiKeys.decisionApi.model",
    "settings.resources.liveMonitor.apiTitle",
    "settings.resources.liveMonitor.autoOpen",
    "settings.general.modelAutoSwitch.sectionTitle",
    "settings.general.modelAutoSwitch.enable",
    "settings.general.modelAutoSwitch.autoDownload",
    "settings.general.modelAutoSwitch.idleUnload",
    "settings.general.modelAutoSwitch.mediaEnable",
    "settings.general.modelAliases.sectionTitle",
    "settings.apiKeys.mcp.title",
    "settings.general.modelAutoSwitch.keepKv",
  ],
  "linked-devices": [
    "computers.devices.letConnect",
    "computers.devices.away",
    "computers.clipboard.share",
    "computers.devices.add",
    "computers.devices.yours",
    "computers.list.title",
  ],
  // the English card labels cannot match localized keys, so the header carries both entries.
  "remote-lan": ["settings.remoteLan.title", "settings.remoteLan.description"],
  agents: [
    // every key needs a rendered data-settings-label as its scroll target.
    "settings.agents.title",
    "settings.agents.description",
    "settings.agents.intro",
    "settings.agents.agent",
    "settings.agents.model",
    "settings.agents.quantization",
    // subagent.title has no stable scroll target because its label mounts conditionally.
    "settings.agents.options.title",
    "settings.agents.remote.title",
    "settings.agents.passthrough.title",
    "settings.agents.dryRun.title",
    "settings.mcp.title",
    "settings.apiKeys.mcp.title",
  ],
  connections: [],
  connectors: ["settings.tabs.connectors"],
  personalization: [
    "settings.chat.memory.title",
    "settings.chat.memory.enable",
    "context.memoryTitle",
    "settings.chat.globalSystemPrompt.label",
  ],
  voice: [
    "settings.voice.dictation.sectionTitle",
    "settings.voice.dictation.micTargetLabel",
    "settings.voice.dictation.engineLabel",
    "settings.voice.dictation.connectionLabel",
    "settings.voice.dictation.sttModelLabel",
    "settings.voice.dictation.sttDeviceLabel",
    "settings.voice.dictation.sttContextLabel",
    "settings.voice.dictation.microphoneLabel",
    "settings.voice.dictation.languageLabel",
    "settings.voice.dictionary.manageLabel",
    "settings.voice.recents.sectionTitle",
    "settings.voice.readAloud.sectionTitle",
    "settings.voice.readAloud.buttonLabel",
    "settings.voice.readAloud.autoLabel",
    "settings.voice.readAloud.engineLabel",
    "settings.voice.readAloud.connectionLabel",
    "settings.voice.readAloud.modelLabel",
    "settings.voice.readAloud.keepBothLabel",
    "settings.voice.readAloud.voiceLabel",
    "settings.voice.readAloud.speedLabel",
    "settings.voice.readAloud.pitchLabel",
    "settings.voice.readAloud.volumeLabel",
    "settings.voice.readAloud.listen",
  ],
  "keyboard-shortcuts": [
    "settings.keyboardShortcuts.title",
    "settings.keyboardShortcuts.groups.voice",
    "settings.keyboardShortcuts.groups.navigation",
    "settings.keyboardShortcuts.groups.browsers",
    "settings.keyboardShortcuts.actions.newChat.label",
    "settings.keyboardShortcuts.actions.newTemporaryChat.label",
    "settings.keyboardShortcuts.actions.archiveChat.label",
    "settings.keyboardShortcuts.actions.newStandaloneChat.label",
    "settings.keyboardShortcuts.actions.markChatUnread.label",
    "settings.keyboardShortcuts.actions.togglePinChat.label",
    "settings.keyboardShortcuts.actions.selectAllChats.label",
    "settings.keyboardShortcuts.actions.clearChatSelection.label",
    "settings.keyboardShortcuts.actions.deleteSelectedChats.label",
    "settings.keyboardShortcuts.actions.nextRecentlyViewedChat.label",
    "settings.keyboardShortcuts.actions.nextChat.label",
    "settings.keyboardShortcuts.actions.nextChatNeedingAttention.label",
    "settings.keyboardShortcuts.actions.previousRecentlyViewedChat.label",
    "settings.keyboardShortcuts.actions.previousChat.label",
    "settings.keyboardShortcuts.actions.goToRecentChat1.label",
    "settings.keyboardShortcuts.actions.goToRecentChat2.label",
    "settings.keyboardShortcuts.actions.goToRecentChat3.label",
    "settings.keyboardShortcuts.actions.goToRecentChat4.label",
    "settings.keyboardShortcuts.actions.goToRecentChat5.label",
    "settings.keyboardShortcuts.actions.goToRecentChat6.label",
    "settings.keyboardShortcuts.actions.goToRecentChat7.label",
    "settings.keyboardShortcuts.actions.goToRecentChat8.label",
    "settings.keyboardShortcuts.actions.goToRecentChat9.label",
    "settings.keyboardShortcuts.actions.switchToChat.label",
    "settings.keyboardShortcuts.actions.switchToProjects.label",
    "settings.keyboardShortcuts.actions.switchToHub.label",
    "settings.keyboardShortcuts.actions.switchToTrain.label",
    "settings.keyboardShortcuts.actions.switchToRecipes.label",
    "settings.keyboardShortcuts.actions.switchToImages.label",
    "settings.keyboardShortcuts.actions.switchToVideo.label",
    "settings.keyboardShortcuts.actions.switchToAudio.label",
    "settings.keyboardShortcuts.actions.switchToExport.label",
    "settings.keyboardShortcuts.actions.findInPage.label",
    "settings.keyboardShortcuts.actions.newBrowserTab.label",
    "settings.keyboardShortcuts.actions.reopenBrowserTab.label",
    "settings.keyboardShortcuts.actions.toggleBrowserFullView.label",
    "settings.keyboardShortcuts.actions.toggleEditorPreview.label",
    "settings.keyboardShortcuts.actions.openSidePanelPlan.label",
    "settings.keyboardShortcuts.actions.openSidePanelActivity.label",
    "settings.keyboardShortcuts.actions.openSidePanelFiles.label",
    "settings.keyboardShortcuts.actions.openSidePanelChanges.label",
    "settings.keyboardShortcuts.actions.openSidePanelSideChat.label",
    "settings.keyboardShortcuts.actions.openSidePanelTerminal.label",
    "settings.keyboardShortcuts.actions.toggleSidePanel.label",
    "settings.keyboardShortcuts.actions.toggleApiMonitor.label",
    "settings.keyboardShortcuts.actions.toggleSidebar.label",
    "settings.keyboardShortcuts.actions.openMcpServers.label",
    "settings.keyboardShortcuts.actions.openChatFiles.label",
    "settings.keyboardShortcuts.actions.clearAllUnreads.label",
    "settings.keyboardShortcuts.actions.logOut.label",
    "settings.keyboardShortcuts.actions.openSettings.label",
    "settings.keyboardShortcuts.actions.approveToolRequest.label",
    "settings.keyboardShortcuts.actions.alwaysAllowToolRequest.label",
    "settings.keyboardShortcuts.actions.declineToolRequest.label",
    "settings.keyboardShortcuts.actions.attachFiles.label",
    "settings.keyboardShortcuts.actions.openComposerMenu.label",
    "settings.keyboardShortcuts.actions.cycleReasoningEffort.label",
    "settings.keyboardShortcuts.actions.decreaseReasoningEffort.label",
    "settings.keyboardShortcuts.actions.increaseReasoningEffort.label",
    "settings.keyboardShortcuts.actions.openModelPicker.label",
    "settings.keyboardShortcuts.actions.openProjectPicker.label",
    "settings.keyboardShortcuts.actions.startDictation.label",
    "settings.keyboardShortcuts.actions.readLastReplyAloud.label",
    "settings.keyboardShortcuts.actions.toggleAutoReadAloud.label",
    "settings.keyboardShortcuts.actions.sendMessage.label",
    "settings.keyboardShortcuts.actions.queueMessage.label",
    "settings.keyboardShortcuts.actions.steerMessage.label",
    "settings.keyboardShortcuts.actions.forkWithPrompt.label",
    "settings.keyboardShortcuts.actions.stopGeneration.label",
    "settings.keyboardShortcuts.actions.copyChatAsMarkdown.label",
    "settings.keyboardShortcuts.actions.copySessionId.label",
    "settings.keyboardShortcuts.actions.forkChat.label",
    "settings.keyboardShortcuts.actions.openCommandPalette.label",
    "settings.keyboardShortcuts.actions.searchChats.label",
    "settings.keyboardShortcuts.actions.renameChat.label",
    "settings.keyboardShortcuts.actions.openKeyboardShortcuts.label",
  ],
  // The Windows rows render only on Windows; createSettingsSearchIndex adds them there.
  sandbox: [
    "settings.general.permissions.sectionTitle",
    "settings.general.permissions.names.ask",
    "settings.general.permissions.names.auto",
    "settings.general.permissions.names.plan",
    "settings.sandbox.levelLabel",
    "settings.sandbox.levelRowLabel",
    "settings.sandbox.trustedFoldersTitle",
    "settings.sandbox.toolsSection",
    "settings.sandbox.python",
    "settings.sandbox.terminal",
    "settings.sandbox.memoryLabel",
  ],
  "web-search": ["settings.tabs.webSearch"],
  code: [
    "settings.code.branches",
    "settings.code.prefix",
    "settings.code.copies",
    "rewind.title",
    "settings.code.rewind",
    "settings.code.pulls",
    "settings.code.openPulls",
    "settings.code.fixPulls",
    "settings.code.archiveDone",
  ],
  "computer-use": [
    "computerUse.settings.title",
    "computerUse.settings.control",
    "computerUse.settings.anyApp",
    "computerUse.settings.browser",
    "computerUse.settings.allowedApps",
    "computerUse.settings.blockedApps",
    "computerUse.settings.coordinates",
  ],
  debugging: [
    "settings.debugging.logSection",
    "settings.debugging.source",
    "settings.debugging.path",
    "settings.debugging.mode",
    "settings.debugging.keywords",
  ],
  about: [
    "settings.about.studioVersion",
    "settings.about.packageVersion",
    "settings.about.engines.title",
    "settings.about.engines.updatesLabel",
    "settings.about.llamaCppVersion",
    "settings.about.whisperCppVersion",
    "settings.about.audioCppVersion",
    "managedEngines.title",
    "settings.resources.environment.title",
    "onboarding.settingsLabel",
    "settings.about.updates",
    "settings.about.releaseNotes",
    "settings.about.documentation",
    "settings.about.help",
    "settings.about.feedback",
    "settings.about.hardware",
    "settings.about.license.sectionTitle",
    "settings.about.dangerZone",
    "settings.about.shutDownStudio",
  ],
};

export function createSettingsSearchIndex({
  desktop,
  closeToTray,
  menuBarIcon,
  windows = false,
}: {
  desktop: boolean;
  closeToTray: boolean;
  menuBarIcon: boolean;
  windows?: boolean;
}): Record<SettingsTab, TranslationKey[]> {
  if (!desktop) {
    return SETTINGS_SEARCH_INDEX;
  }
  return {
    ...SETTINGS_SEARCH_INDEX,
    sandbox: windows
      ? [
          ...SETTINGS_SEARCH_INDEX.sandbox,
          "settings.sandbox.windowsSection",
          "settings.sandbox.builtinLabel",
          "settings.sandbox.optInLabel",
        ]
      : SETTINGS_SEARCH_INDEX.sandbox,
    general: [
      ...SETTINGS_SEARCH_INDEX.general,
      "settings.about.updates",
      "settings.general.desktopApp.sectionTitle",
      "settings.general.startup.launchAtLogin",
      ...(closeToTray ? (["settings.general.startup.closeToTray"] as const) : []),
      ...(menuBarIcon
        ? ([
            "settings.general.startup.menuBarIcon",
            "settings.general.startup.hideFromDock",
          ] as const)
        : []),
      "settings.general.power.keepAwake",
      "settings.general.desktopApp.serverPort",
      // Desktop only, like the row itself: DesktopRepairControl renders nothing without a
      // Tauri repair controller, so indexing it on the web build would scroll to a row
      // that is not there. Worth indexing at all because the capability message for a host
      // whose PyTorch cannot use its GPUs says to "use Repair installation in Settings",
      // and searching Settings for "repair" answered "No settings found."
      "settings.general.repairInstall.label",
      "settings.general.fullInstall.label",
    ],
    // Desktop only, like the Rendering section it scrolls to.
    appearance: SETTINGS_SEARCH_INDEX.appearance.flatMap((key) =>
      key === "settings.appearance.sidebarNav.title"
        ? (["settings.appearance.gpuRendering.label", key] as const)
        : [key],
    ),
    browser: [...SETTINGS_SEARCH_INDEX.browser, "browser.downloadLocationSetting"],
    about: SETTINGS_SEARCH_INDEX.about.filter(
      (key) => key !== "settings.about.updates",
    ),
  };
}

const HUGGING_FACE_ONLY_ENTRIES: ReadonlySet<TranslationKey> = new Set([
  "settings.general.hub.endpoint",
  "settings.general.hub.datasetsServer",
]);

const FULL_INSTALL_ENTRY: TranslationKey = "settings.general.fullInstall.label";

// owner-only rows on tabs visible to every account.
const OWNER_ONLY_ENTRIES: ReadonlySet<TranslationKey> = new Set([
  "settings.sandbox.windowsSection",
  "settings.sandbox.builtinLabel",
  "settings.sandbox.optInLabel",
  "settings.sandbox.memoryLabel",
  "settings.resources.storage.projectsFolder.label",
  "settings.general.mlWarmup.sectionTitle",
  "settings.general.mlWarmup.hardwareLabel",
  "settings.general.mlWarmup.textLabel",
  "settings.general.mlWarmup.datasetsLabel",
  "settings.general.mlWarmup.mediaLabel",
  "settings.general.mlWarmup.quantizationLabel",
  "settings.sandbox.trustedFoldersTitle",
  "settings.sandbox.toolsSection",
  "settings.sandbox.python",
  "settings.sandbox.terminal",
  "settings.apiKeys.mcp.title",
  "settings.general.modelAutoSwitch.keepKv",
  "settings.chat.toolResultLimit",
  "settings.chat.firstTokenLabel",
]);

export function renderedSearchEntries(
  index: Record<SettingsTab, TranslationKey[]>,
  tab: SettingsTab,
  hubSource: HubSource,
  isOwner = true,
  canUpgradeToFullInstall = false,
): TranslationKey[] {
  return index[tab].filter(
    (key) =>
      !(hubSource === "modelscope" && HUGGING_FACE_ONLY_ENTRIES.has(key)) &&
      (isOwner || !OWNER_ONLY_ENTRIES.has(key)) &&
      (canUpgradeToFullInstall || key !== FULL_INSTALL_ENTRY),
  );
}

/** Value is a translation key of space-separated synonyms; it is never rendered. */
export const SETTINGS_SEARCH_KEYWORDS: Partial<
  Record<TranslationKey, TranslationKey>
> = {
  "settings.resources.storage.modelsFolder":
    "settings.resources.storage.modelsFolderKeywords",
  "settings.resources.storage.projectsFolder.label":
    "settings.resources.storage.projectsFolder.keywords",
  "settings.sandbox.toolsSection": "settings.sandbox.setupKeywords",
  // A Chat only user searches for what is missing ("train", "pytorch", "video"), not "Install type".
  "settings.general.fullInstall.label": "settings.general.fullInstall.keywords",
  // "purge", "prune" and the tool names are in none of the labels, so the row
  // the feature is named after was unreachable by search.
  "settings.resources.storage.caches.label":
    "settings.resources.storage.caches.keywords",
  // match mlock, vram, ulimit, and pin even though the labels omit them.
  "settings.resources.modelMemory.title":
    "settings.resources.modelMemory.modelMemoryKeywords",
  "settings.resources.modelMemory.keepResident":
    "settings.resources.modelMemory.modelMemoryKeywords",
  "settings.resources.modelMemory.noRamReserve":
    "settings.resources.modelMemory.modelMemoryKeywords",
  // match swap, fit, evict and the model kinds the multi-model labels omit.
  "settings.resources.modelMemory.multiModel":
    "settings.resources.modelMemory.multiModelKeywords",
  "settings.general.modelAutoSwitch.mediaIdleUnload":
    "settings.resources.modelMemory.mediaIdleUnloadKeywords",
  "settings.general.modelAutoSwitch.keepKv":
    "settings.general.modelAutoSwitch.keepKvKeywords",
  // match "sleep" and "caffeinate", which the label omits.
  "settings.general.power.keepAwake": "settings.general.power.keepAwakeKeywords",
  // The page behind the row calls it a dictionary.
  "settings.voice.dictionary.manageLabel": "settings.voice.dictionary.sectionTitle",
  "settings.chat.memory.title": "settings.chat.memory.keywords",
  "settings.chat.memory.enable": "settings.chat.memory.keywords",
  "settings.chat.autoCompact": "settings.chat.autoCompactKeywords",
  "settings.chat.autoCompactAt": "settings.chat.autoCompactKeywords",
  "settings.chat.keepRunningWhenTabClosed":
    "settings.chat.keepRunningWhenTabClosedKeywords",
  "settings.chat.firstTokenLabel": "settings.chat.firstTokenKeywords",
  "settings.chat.toolResultLimit": "settings.chat.toolResultLimitKeywords",
  // match action verbs omitted from these descriptive labels.
  "settings.chat.view.label": "settings.chat.visibilityKeywords",
  "settings.chat.thinking.visibility": "settings.chat.visibilityKeywords",
  "settings.chat.tools.visibility": "settings.chat.visibilityKeywords",
  "settings.chat.tools.foldIntoThinking": "settings.chat.visibilityKeywords",
  "settings.chat.tools.followUpQuestions":
    "settings.chat.tools.followUpQuestionsDescription",
  "settings.chat.autoScroll": "settings.chat.autoScrollKeywords",
  "settings.chat.replyNotification": "settings.chat.replyNotificationKeywords",
  "settings.chat.showLinkPreviews": "settings.chat.showLinkPreviewsDescription",
  // "llama", "llama.cpp" and "gguf" are only in the descriptions of the engine rows.
  "settings.resources.llamaBackend.title": "settings.resources.llamaBackend.description",
  "settings.resources.llamaBackend.label": "settings.resources.llamaBackend.description",
  "settings.resources.llamaBackend.customPath.label":
    "settings.resources.llamaBackend.customPath.hint",
  "settings.chat.showReplyTimes": "settings.chat.showReplyTimesKeywords",
  "settings.chat.showGenerationDetails": "settings.chat.showGenerationDetailsKeywords",
  "settings.chat.generationStatsUpdates": "settings.chat.generationStatsUpdatesKeywords",
  // match protocol and agent names omitted from the title.
  "settings.apiKeys.mcp.title": "settings.apiKeys.mcp.keywords",
  "computers.devices.letConnect": "computers.devices.keywords",
  "computers.devices.away": "computers.devices.keywords",
  "computers.devices.add": "computers.devices.keywords",
  "computers.devices.yours": "computers.devices.keywords",
  // the intro names only some agents; every listed one has to find this page.
  "settings.agents.agent": "settings.agents.agentKeywords",
};

/** Its name must equal the rendered label: it is the row's scroll target. */
type ExtraRow = ({ label: string } | { key: TranslationKey }) & {
  keywords?: string;
  before?: TranslationKey;
  /** The label to go to while the row itself is not shown. */
  near?: string;
};

const LEARNED_MEMORY_KEYWORDS =
  "memories remember recall forget facts preferences personal project personalization personalisation";
const NETWORK_KEYWORDS = "network wifi wi-fi lan phone remote share address port url";
const KEYLESS_KEYWORDS = "api key token password no key authentication openai anthropic";

/** Rows with search words of their own, and rows whose labels are written in their page. */
export const UNTRANSLATED_ROWS: Partial<
  Record<SettingsTab, readonly ExtraRow[]>
> = {
  personalization: [
    {
      label: "Memory",
      keywords: LEARNED_MEMORY_KEYWORDS,
      before: "settings.chat.memory.title",
    },
    {
      label: "Use memory",
      keywords: LEARNED_MEMORY_KEYWORDS,
      before: "settings.chat.memory.title",
    },
    {
      label: "Memories for",
      keywords: "memory personal project scope",
      before: "settings.chat.memory.title",
    },
  ],
  "web-search": [
    { key: "webSearch.searchWith", keywords: "engine provider duckduckgo google bing brave searxng tavily" },
    { key: "webSearch.ifFails", keywords: "fallback free search error limit" },
    { key: "webSearch.useFree", keywords: "fallback error limit" },
    { label: "Tavily", keywords: "search engine key" },
    { label: "Exa", keywords: "search engine key" },
    { label: "Brave Search", keywords: "search engine key" },
    { label: "SearXNG", keywords: "search engine server" },
  ],
  characters: [
    {
      key: "settings.rolePlay.label",
      keywords: "roleplay rp persona companion",
      before: "settings.characters.cardShape",
    },
  ],
  "api-keys": [
    { label: "Keyless API access", keywords: KEYLESS_KEYWORDS },
    { label: "Browser access (CORS)", keywords: "origin website cross-origin allow" },
    { label: "Global HTTPS", keywords: `cloudflare tunnel public ${NETWORK_KEYWORDS}` },
  ],
  "remote-lan": [
    { label: "Remote access", keywords: `cloudflare tunnel public ${NETWORK_KEYWORDS}` },
    { label: "Cloudflare URL", keywords: `tunnel public internet https ${NETWORK_KEYWORDS}` },
    { label: "Remote password", keywords: `sign in login ${NETWORK_KEYWORDS}`, near: "Remote access" },
    { label: "Start automatically", keywords: `startup launch ${NETWORK_KEYWORDS}` },
    { label: "LAN access", keywords: NETWORK_KEYWORDS },
    { label: "Local network", keywords: NETWORK_KEYWORDS },
    { label: "Port", keywords: NETWORK_KEYWORDS },
    { label: "Addresses", keywords: `tailscale vpn ip ${NETWORK_KEYWORDS}` },
    { label: "Keyless API access", keywords: KEYLESS_KEYWORDS },
    { label: "Chat and inference", keywords: KEYLESS_KEYWORDS },
    { label: "Everything else", keywords: KEYLESS_KEYWORDS },
    { label: "Allow tools", keywords: KEYLESS_KEYWORDS },
    { label: "Browser access (CORS)", keywords: "origin website cross-origin allow" },
    { label: "Any page on this computer", keywords: "cors origin website localhost", near: "Browser access (CORS)" },
  ],
  connections: [
    { label: "Your providers", keywords: "api key openai anthropic openrouter ollama llama.cpp custom server endpoint" },
  ],
  sandbox: [
    {
      key: "settings.folderLock.title",
      keywords: "sandbox restrict access project files outside",
      before: "settings.general.permissions.sectionTitle",
    },
    {
      key: "settings.folderLock.label",
      keywords: "sandbox restrict access project files outside",
      before: "settings.general.permissions.sectionTitle",
    },
  ],
  about: [
    { key: "settings.aboutApp.source", keywords: "github repository open source" },
    { key: "settings.aboutApp.license", keywords: "agpl open source legal" },
  ],
};

/** Rows a switch or a choice brings out, and where that switch is: found while hidden, the search goes there. */
const SHOWN_BY: Partial<Record<TranslationKey, TranslationKey>> = {
  "chatBackground.material": "chatBackground.glassTheme",
  "chatBackground.materialStyle": "chatBackground.glassTheme",
  "chatBackground.materialMenus": "chatBackground.glassTheme",
  "chatBackground.materialStrength": "chatBackground.glassTheme",
  "chatBackground.lens": "chatBackground.glassTheme",
  "chatBackground.fade": "chatBackground.title",
  "chatBackground.zoom": "chatBackground.title",
  "chatBackground.effect": "chatBackground.title",
  "chatBackground.visibility": "chatBackground.title",
  "chatBackground.blur": "chatBackground.title",
  "settings.appearance.language.spellCheckLanguage": "settings.appearance.language.spellCheck",
  "settings.voice.dictation.connectionLabel": "settings.voice.dictation.engineLabel",
  "settings.voice.dictation.sttModelLabel": "settings.voice.dictation.engineLabel",
  "settings.voice.dictation.sttDeviceLabel": "settings.voice.dictation.engineLabel",
  "settings.voice.dictation.sttContextLabel": "settings.voice.dictation.engineLabel",
  "settings.voice.readAloud.connectionLabel": "settings.voice.readAloud.engineLabel",
  "settings.voice.readAloud.modelLabel": "settings.voice.readAloud.engineLabel",
  "settings.voice.readAloud.keepBothLabel": "settings.voice.readAloud.engineLabel",
  "settings.voice.readAloud.pitchLabel": "settings.voice.readAloud.engineLabel",
  "settings.voice.readAloud.listen": "settings.voice.readAloud.voiceLabel",
  "settings.apiKeys.decisionApi.enable": "settings.apiKeys.decisionApi.title",
  "settings.apiKeys.decisionApi.model": "settings.apiKeys.decisionApi.title",
  "settings.sandbox.levelRowLabel": "settings.sandbox.toolsSection",
  "settings.sandbox.levelLabel": "settings.sandbox.toolsSection",
  "settings.sandbox.trustedFoldersTitle": "settings.sandbox.toolsSection",
};
/** The switch that brings out everything about role-play. */
const ROLE_PLAY_SWITCH: TranslationKey = "settings.rolePlay.label";

export type SettingsSearchRow = {
  label: string;
  haystack: string;
  /** The line under the row's name, as shown. */
  about?: string;
  /** The label to go to while the row itself is not shown. */
  near?: string;
};

/** Where a row's description may live, given its label's key. The catalogs use a handful of habits. */
export function descriptionKeys(key: string): string[] {
  const cut = key.lastIndexOf(".");
  const base = key.slice(0, cut);
  const last = key.slice(cut + 1);
  const stem = last.replace(/(Label|Title|Setting)$/, "");
  return [
    `${key}Description`,
    `${key}Hint`,
    ...(last === "label" || last === "title"
      ? [`${base}.description`, `${base}.hint`, `${base}Description`]
      : []),
    ...(stem !== last && stem ? [`${base}.${stem}Description`, `${base}.${stem}Hint`] : []),
  ];
}

export function settingsSearchRows(
  keys: readonly TranslationKey[],
  tab: SettingsTab,
  t: (key: TranslationKey) => string,
  /** Reads a key that may not exist. Without it, descriptions are not searched. */
  find?: (key: string) => string | undefined,
): SettingsSearchRow[] {
  const untranslated = UNTRANSLATED_ROWS[tab] ?? [];
  const nameOf = (row: ExtraRow) => ("key" in row ? t(row.key) : row.label);
  const toRow = (label: string, keywords = "", about?: string, near?: string): SettingsSearchRow => ({
    label,
    haystack: foldSearchText(`${label} ${keywords}`),
    ...(about ? { about } : {}),
    ...(near ? { near } : {}),
  });
  const nearOf = (key: TranslationKey): string | undefined => {
    const shownBy = SHOWN_BY[key];
    if (shownBy) return t(shownBy);
    return tab === "characters" ? t(ROLE_PLAY_SWITCH) : undefined;
  };
  const aboutOf = (key: string): string | undefined => {
    if (!find) return undefined;
    for (const candidate of descriptionKeys(key)) {
      const text = find(candidate);
      // A template's {placeholders} are filled in by its row, so it is not what the row says.
      if (text && !text.includes("{")) return text;
    }
    return undefined;
  };
  const rows: SettingsSearchRow[] = [];
  for (const key of keys) {
    for (const row of untranslated) {
      if (row.before === key) {
        rows.push(toRow(nameOf(row), row.keywords, undefined, row.near));
      }
    }
    if (key === "settings.tabs.connectors") {
      rows.push(toRow(t(key), [
        t("settings.connectors.custom"), t("settings.connectors.signIn"), t("settings.connectors.token"),
        "Skills agent skill SKILL.md import plugins connectors MCP server Model Context Protocol OAuth Google Workspace Gmail Drive Calendar Sheets Docs Slides",
        "Slack Notion HubSpot Zapier GitHub Atlassian Hugging Face Stripe Supabase",
      ].join(" ")));
      continue;
    }
    const keywordsKey = SETTINGS_SEARCH_KEYWORDS[key];
    rows.push(toRow(t(key), keywordsKey ? t(keywordsKey) : "", aboutOf(key), nearOf(key)));
  }
  for (const row of untranslated) {
    if (!(row.before && keys.includes(row.before))) {
      rows.push(toRow(nameOf(row), row.keywords, undefined, row.near));
    }
  }
  return rows;
}

function tokenIn(haystack: string, token: string): boolean {
  if (haystack.includes(token)) {
    return true;
  }
  if (token.length > 4 && token.endsWith("ies")) {
    return haystack.includes(`${token.slice(0, -3)}y`);
  }
  if (token.length > 3 && token.endsWith("s")) {
    return haystack.includes(token.slice(0, -1));
  }
  return false;
}

export function searchRowMatches(
  row: SettingsSearchRow,
  tabHaystack: string,
  tokens: readonly string[],
): boolean {
  let ownMatch = false;
  for (const token of tokens) {
    if (tokenIn(row.haystack, token)) {
      ownMatch = true;
    } else if (!tokenIn(tabHaystack, token)) {
      return false;
    }
  }
  return ownMatch;
}

/** Rows that only their description answers for; worth showing when names alone find little. */
export function searchAboutMatches(
  row: SettingsSearchRow,
  tabHaystack: string,
  tokens: readonly string[],
): boolean {
  if (!row.about) return false;
  return searchRowMatches(
    { label: row.label, haystack: `${row.haystack} ${foldSearchText(row.about)}` },
    tabHaystack,
    tokens,
  );
}

export type FoundSetting = {
  tab: SettingsTab;
  /** The page's name. */
  name: string;
  /** The row on it; without one, the page itself. */
  label?: string;
  near?: string;
};

/**
 * Pages and single rows that answer to a query, as one short list: pages by name first, then rows whose name starts
 * with the words, has them, or is only known by them. Descriptions are read when no name fits.
 */
export function findSettings(
  query: string,
  pages: readonly { tab: SettingsTab; name: string; rows: readonly SettingsSearchRow[] }[],
  most = 20,
): FoundSetting[] {
  const tokens = searchTerms(query);
  if (tokens.length === 0) return [];
  const words = tokens.join(" ");
  const rank = (label: string): number => {
    const name = foldSearchText(label);
    if (name.startsWith(words)) return 1;
    if (tokens.every((token) => ` ${name}`.includes(` ${token}`))) return 2;
    return tokens.every((token) => name.includes(token)) ? 3 : 4;
  };
  const collect = (matches: typeof searchRowMatches) => {
    const found: { at: number; one: FoundSetting }[] = [];
    for (const { tab, name, rows } of pages) {
      const page = foldSearchText(name);
      if (searchTabMatches(page, tokens)) found.push({ at: 0, one: { tab, name } });
      const seen = new Set<string>();
      for (const row of rows) {
        if (seen.has(row.label) || !matches(row, page, tokens)) continue;
        seen.add(row.label);
        // A row with the page's own name would only be the page a second time.
        if (row.label === name) continue;
        found.push({ at: rank(row.label), one: { tab, name, label: row.label, near: row.near } });
      }
    }
    return found.sort((a, b) => a.at - b.at).map(({ one }) => one).slice(0, most);
  };
  const byName = collect(searchRowMatches);
  return byName.length > 0 ? byName : collect(searchAboutMatches);
}

/** The part of a description around its first match, short enough for the list. */
export function aboutSnippet(about: string, tokens: readonly string[], room = 34): string {
  const folded = foldSearchText(about);
  const hits = tokens.map((token) => folded.indexOf(token)).filter((at) => at >= 0);
  if (hits.length === 0 || folded.length !== about.length) return about;
  const at = Math.min(...hits);
  if (at <= room / 2) return about;
  const from = about.indexOf(" ", at - Math.floor(room / 2)) + 1;
  return from > 0 && from <= at ? `…${about.slice(from)}` : about;
}

export function searchTabMatches(
  tabHaystack: string,
  tokens: readonly string[],
): boolean {
  return (
    tokens.length > 0 && tokens.every((token) => tokenIn(tabHaystack, token))
  );
}
