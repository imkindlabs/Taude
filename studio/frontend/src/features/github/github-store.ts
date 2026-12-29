// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

import { create } from "zustand";
import { authFetch } from "@/features/auth";
import { formatApiErrorBody } from "@/lib/format-fastapi-error";
import { toast } from "@/lib/toast";
import { GITHUB_TOOL_NAME } from "./tool-call";

export interface GitHubStatus {
  connected: boolean;
  login: string | null;
  name: string | null;
  source: "cli" | "code" | "token" | null;
  /** GitHub CLI is installed on the computer Bleep runs on. */
  cli: boolean;
  /** This build can sign in with a code. */
  code: boolean;
  tokenUrl: string;
  /** Whether models may use the account, in every chat of this computer. */
  modelsMay: boolean;
}

export interface GitHubRepository {
  name: string;
  description: string;
  private: boolean;
  branch: string;
}

export type CodePoll = { pending: true; wait: number } | ({ pending: false } & GitHubStatus);

async function call<T>(path: string, method = "GET", body?: object): Promise<T> {
  const response = await authFetch(`/api/github${path}`, {
    method,
    ...(body ? { headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) } : {}),
  });
  const payload = await response.json().catch(() => null);
  if (!response.ok) throw new Error(formatApiErrorBody(payload) ?? `Request failed (${response.status})`);
  return payload as T;
}

interface GitHubState {
  status: GitHubStatus | null;
  dialogOpen: boolean;
}

export const useGitHub = create<GitHubState>()(() => ({ status: null, dialogOpen: false }));

export const openGitHubDialog = () => useGitHub.setState({ dialogOpen: true });

async function keep(work: Promise<GitHubStatus>): Promise<GitHubStatus> {
  const status = await work;
  useGitHub.setState({ status });
  return status;
}

export const refreshGitHub = () => keep(call<GitHubStatus>("")).catch(() => null);
export const connectWithCli = () => keep(call<GitHubStatus>("/cli", "POST"));
export const connectWithToken = (token: string) => keep(call<GitHubStatus>("/token", "POST", { token }));
/** Turns at once, and back if the computer did not take it. */
export async function letModels(modelsMay: boolean): Promise<void> {
  const before = useGitHub.getState().status;
  if (before) useGitHub.setState({ status: { ...before, modelsMay } });
  try {
    await keep(call<GitHubStatus>("", "PATCH", { modelsMay }));
  } catch (error) {
    useGitHub.setState({ status: before });
    toast.error(error instanceof Error ? error.message : String(error));
  }
}
export const disconnectGitHub = () => keep(call<GitHubStatus>("", "DELETE"));
export const startCode = () => call<{ id: string; code: string; url: string; wait: number }>("/code", "POST");
export async function pollCode(id: string): Promise<CodePoll> {
  const found = await call<CodePoll>(`/code/${encodeURIComponent(id)}`, "POST");
  if (!found.pending) useGitHub.setState({ status: found });
  return found;
}
export const listRepositories = (query: string) =>
  call<{ repositories: GitHubRepository[] }>(`/repositories?q=${encodeURIComponent(query)}`).then(
    (found) => found.repositories,
  );
export const cloneRepository = (repository: string) =>
  call<{ path: string; projectId: string }>("/clone", "POST", { repository });

/** The tool to ask for with this message. The server decides: it needs an open folder and the owner's switch, and
 *  before an account is connected the model only gets a way to show the Connect button. */
export const githubTool = (codeToolsOn: boolean): string[] => (codeToolsOn ? [GITHUB_TOOL_NAME] : []);
