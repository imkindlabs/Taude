// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

export const GITHUB_TOOL_NAME = "github";

type Args = Record<string, unknown>;

const text = (args: Args, key: string) => (typeof args[key] === "string" ? (args[key] as string).trim() : "");
const number = (args: Args) => (args.number === undefined || args.number === null ? "" : ` #${String(args.number)}`);
const on = (args: Args) => (text(args, "repository") ? ` on ${text(args, "repository")}` : "");

const SAYS: Record<string, (args: Args) => string> = {
  status: () => "Check this folder on GitHub",
  list_repositories: () => "List repositories",
  read_file: (args) => `Read ${text(args, "path") || "the files"}${on(args)}`,
  list_pull_requests: (args) => `List pull requests${on(args)}`,
  view_pull_request: (args) => `Read pull request${number(args)}${on(args)}`,
  list_issues: (args) => `List issues${on(args)}`,
  view_issue: (args) => `Read issue${number(args)}${on(args)}`,
  commit: () => "Commit changes",
  push: (args) => `Push ${text(args, "branch") || "this branch"} to ${text(args, "repository") || "GitHub"}`,
  pull: () => "Pull the latest commits",
  create_branch: (args) => `Create the branch ${text(args, "branch")}`,
  switch_branch: (args) => `Switch to ${text(args, "branch")}`,
  // Anything but a plain "false" makes a private one, as on the server.
  create_repository: (args) =>
    `Create the ${args.private === false ? "public" : "private"} repository ${text(args, "repository")}`,
  open_pull_request: (args) => `Open a pull request${on(args)}`,
  merge_pull_request: (args) => `Merge pull request${number(args)}${on(args)}`,
  create_issue: (args) => `Open an issue${on(args)}`,
  comment: (args) => `Comment on${number(args)}${on(args)}`,
};

/** "Push main to ada/shop": what a call does and to what, for the activity list and the approval card. */
export function githubCallLabel(args: Args): string {
  if (asksToConnect(args)) return "Connect GitHub";
  return (SAYS[text(args, "action")]?.(args) ?? "GitHub").trim();
}

/** Before an account is connected the tool takes no action: calling it only shows the button. */
export const asksToConnect = (args: Args): boolean => args.action === undefined;

/** Everything else in the call, so nothing is approved unseen. */
export function githubCallDetails(args: Args): { label: string; value: string }[] {
  const paths = Array.isArray(args.paths) ? args.paths.filter((path) => typeof path === "string") : [];
  const branch = text(args, "branch");
  const rows: [string, string][] = [
    ["Title", text(args, "title")],
    [text(args, "action") === "commit" ? "Message" : "Text", text(args, "text")],
    ["Files", paths.join("\n")],
    ["Branch", ["push", "create_branch", "switch_branch"].includes(text(args, "action")) ? "" : branch],
    ["Into", text(args, "base")],
    ["How", text(args, "method")],
    ["Who can see it", text(args, "action") !== "create_repository" ? "" : args.private === false ? "Everyone" : "Only you and people you invite"],
    ["Search", text(args, "query")],
  ];
  return rows.filter(([, value]) => value).map(([label, value]) => ({ label, value }));
}
