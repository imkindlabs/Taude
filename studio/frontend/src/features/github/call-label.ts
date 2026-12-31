// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import "@/i18n/en/surfaces";
import type { InterpolationValues, TranslationKey } from "@/i18n";
import { asksToConnect } from "./tool-call";

type Args = Record<string, unknown>;
type Say = (key: TranslationKey, values?: InterpolationValues) => string;

const text = (args: Args, key: string) => (typeof args[key] === "string" ? (args[key] as string).trim() : "");
const number = (args: Args) => (args.number === undefined || args.number === null ? "" : `#${String(args.number)}`);

const SAYS: Record<string, (args: Args, say: Say) => string> = {
  status: (_, say) => say("github.call.status"),
  list_repositories: (_, say) => say("github.call.listRepositories"),
  read_file: (args, say) => {
    const path = text(args, "path");
    return path ? say("github.call.readFile", { path }) : say("github.call.readFiles");
  },
  list_pull_requests: (_, say) => say("github.call.listPulls"),
  view_pull_request: (args, say) => say("github.call.readPull", { number: number(args) }),
  list_issues: (_, say) => say("github.call.listIssues"),
  view_issue: (args, say) => say("github.call.readIssue", { number: number(args) }),
  commit: (_, say) => say("github.call.commit"),
  push: (args, say) => {
    const branch = text(args, "branch");
    const repository = text(args, "repository") || "GitHub";
    return branch ? say("github.call.push", { branch, repository }) : say("github.call.pushThis", { repository });
  },
  pull: (_, say) => say("github.call.pull"),
  create_branch: (args, say) => say("github.call.createBranch", { branch: text(args, "branch") }),
  switch_branch: (args, say) => say("github.call.switchBranch", { branch: text(args, "branch") }),
  // Anything but a plain "false" makes a private one, as on the server.
  create_repository: (args, say) =>
    say(args.private === false ? "github.call.createPublic" : "github.call.createPrivate", {
      repository: text(args, "repository"),
    }),
  open_pull_request: (_, say) => say("github.menu.openPull"),
  merge_pull_request: (args, say) => say("github.call.mergePull", { number: number(args) }),
  create_issue: (_, say) => say("github.call.openIssue"),
  comment: (args, say) => say("github.call.comment", { number: number(args) }),
};
const NAMES_THE_REPOSITORY = new Set(["push", "create_repository"]);

/** "Push main to ada/shop": what a call does and to what, for the activity list and the approval card. */
export function githubCallLabel(args: Args, say: Say): string {
  if (asksToConnect(args)) return say("github.connect");
  const action = text(args, "action");
  const what = SAYS[action]?.(args, say).trim();
  if (!what) return "GitHub";
  const repository = NAMES_THE_REPOSITORY.has(action) ? "" : text(args, "repository");
  return repository ? `${what} · ${repository}` : what;
}

/** Everything else in the call, so nothing is approved unseen. */
export function githubCallDetails(args: Args, say: Say): { label: string; value: string }[] {
  const paths = Array.isArray(args.paths) ? args.paths.filter((path) => typeof path === "string") : [];
  const action = text(args, "action");
  const seenBy = args.private === false ? "github.call.everyone" : "github.call.onlyYou";
  const rows: [TranslationKey, string][] = [
    ["github.pull.title", text(args, "title")],
    [action === "commit" ? "github.call.message" : "github.call.text", text(args, "text")],
    ["github.call.files", paths.join("\n")],
    ["github.call.branch", ["push", "create_branch", "switch_branch"].includes(action) ? "" : text(args, "branch")],
    ["github.call.into", text(args, "base")],
    ["github.call.how", text(args, "method")],
    ["github.call.whoSees", action === "create_repository" ? say(seenBy) : ""],
    ["common.search", text(args, "query")],
  ];
  return rows.filter(([, value]) => value).map(([label, value]) => ({ label: say(label), value }));
}
