// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

/** Connections to a server the user runs, not a company's. */
export const OWN_SERVER_TYPES: ReadonlySet<string> = new Set(["llama_cpp", "vllm", "sglang", "ollama", "custom"]);
