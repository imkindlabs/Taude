// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

import * as deviceVoice from "../../src/features/chat/voice/reading-device-voice.ts";
import * as session from "../../src/features/chat/voice/reading-session.ts";
import * as sound from "../../src/features/chat/voice/reading-sound.ts";

/** The player itself is the real one in every test of the speech adapter. */
export const READING_MODULES = {
  "../voice/reading-device-voice": deviceVoice,
  "../voice/reading-session": session,
  "../voice/reading-sound": sound,
};
