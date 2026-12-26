# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Which of upstream's features this app serves. The interface has its own copy in src/config/features.ts."""

import os

# Training, data recipes and exporting trained models. Off: this app only runs models, so the routes
# are not mounted. The variable is for the test suite, which still covers that code.
TRAINING_ENABLED = os.environ.get("BLEEP_TRAINING") == "1"
