# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""``python -m studio.door``: how a computer that signed in here over SSH asks for this one's server.
The work is in ``core.computers.door``; this only puts the server's own folder on the path."""

import sys
from pathlib import Path

if __name__ == "__main__":
    sys.path.insert(0, str(Path(__file__).resolve().parent / "backend"))
    from core.computers.door import main

    sys.exit(main())
