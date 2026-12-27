# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Python's page parser without its slow spots. Pages come from anywhere, so a broken one must not hold up the reader."""

from __future__ import annotations

from html.parser import HTMLParser
from typing import Optional


class QuickHTMLParser(HTMLParser):
    """Python's own parser (3.12.10 for one) reads to the end of the page again for every tag and comment that is
    never finished: 400 KB of them kept it busy for twenty minutes. What can't be whole is not tried again here."""

    _page: Optional[str] = None
    _last_end = -1
    _open_comment: Optional[int] = None

    def _look(self) -> None:
        if self.rawdata is not self._page:
            self._page, self._last_end, self._open_comment = self.rawdata, self.rawdata.rfind(">"), None

    def check_for_whole_start_tag(self, i: int) -> int:
        self._look()
        return super().check_for_whole_start_tag(i) if i < self._last_end else -1

    def parse_comment(self, i: int, report: int = 1) -> int:
        self._look()
        # Where one comment found no end, a later one finds none either.
        if i >= self._last_end or (self._open_comment is not None and i >= self._open_comment):
            return -1
        end = super().parse_comment(i, report)
        if end < 0:
            self._open_comment = i
        return end
