# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

"""Pages with tags that never end are read as quickly as others, and say the same as Python's own parser says."""

import random
import time
from html.parser import HTMLParser

import pytest

from core.inference._html_to_md import html_to_markdown
from core.quick_html import QuickHTMLParser


def _told(kind, page, sizes):
    said = []

    class Told(kind):
        def handle_starttag(self, tag, attrs): said.append(("start", tag, attrs, self.getpos()))
        def handle_endtag(self, tag): said.append(("end", tag, self.getpos()))
        def handle_comment(self, data): said.append(("comment", data))
        def handle_decl(self, decl): said.append(("decl", decl))
        def handle_data(self, data): said.append(("data", data))

    parser = Told()
    at = 0
    for size in sizes:
        parser.feed(page[at : at + size])
        at += size
    parser.feed(page[at:])
    parser.close()
    return said


def test_it_says_what_pythons_own_parser_says():
    pieces = [
        "<p>", "</p>", "<a href='x'>", '<a href="y', "<b ", "<b/>", "<!--", "-->", "--", ">", "'", '"', "text ", "<!doctype html>",
        "<![CDATA[", "]]>", "<!x", "<?pi", "&amp;", "&", "<script>", "</script>", "<", "\n", "<noscript ", "=", "</",
    ]
    pick = random.Random(7)
    for _ in range(3000):
        page = "".join(pick.choices(pieces, k = pick.randint(1, 14)))
        cuts = [pick.randint(0, 9) for _ in range(pick.randint(0, 3))]
        assert _told(QuickHTMLParser, page, cuts) == _told(HTMLParser, page, cuts), (page, cuts)


@pytest.mark.parametrize("bit", ["<noscript ", "<a href='", "<!--", "<!-- x", "</a", "<![CDATA[", "<!x", "<?x", "<b x>"])
@pytest.mark.parametrize("end", ["", ">"])
def test_what_never_ends_does_not_hold_up_the_reader(bit, end):
    page = "<head>" + bit * 20_000 + end
    start = time.perf_counter()
    html_to_markdown(page, main_content = True)
    assert time.perf_counter() - start < 5
