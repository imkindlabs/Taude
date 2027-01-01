# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""Turns the Markdown a model wrote into a real Word, PDF, Excel or PowerPoint file.

Small models write a good letter and then trip over the package that would make a Word file of it. So they
only write the text, and this makes the file. It runs as a program of its own (text in, file out): the
packages it needs are large, and this way the server's memory is free of them again afterwards. For the same
reason it imports nothing from the server.

    python made_documents.py docx Taude FOLDER < letter.md > letter.docx

FOLDER is where the pictures lie that the text names. None is read from outside it.
"""

import csv
import datetime
import importlib.util
import io
import locale
import math
import os
import re
import sys
import unicodedata
import zipfile
from dataclasses import dataclass, field
from pathlib import Path

INK = "1F1F1F"
SOFT = "6B6B6B"
LINK = "1A5FB4"
SHADE = "F1F1EF"
RULE = "D5D5D2"
# The end of every file made here: the last line of a PDF, the comment of the others, which are zip archives.
# Any program that saves the file writes a new end, so a file that still has this one is as it was made.
MARK = "made by {name}"


class CannotMake(Exception):
    """Said to the model as it is."""


@dataclass
class Span:
    text: str
    bold: bool = False
    italic: bool = False
    strike: bool = False
    code: bool = False
    href: str = ""


@dataclass
class Block:
    """``kind`` is heading, text, item, table, picture, code, quote or rule."""

    kind: str
    spans: list = field(default_factory = list)
    level: int = 0
    number: "int | None" = None
    # The first of its list, so a second list counts from its own start.
    first: bool = False
    rows: list = field(default_factory = list)
    file: str = ""

    @property
    def text(self) -> str:
        return plain(self.spans)


def plain(spans: list) -> str:
    return "".join(span.text for span in spans)


# ---- Reading the Markdown ----


def _spans(tokens: list) -> list:
    spans, on, href = [], {"bold": 0, "italic": 0, "strike": 0}, ""
    marks = {"strong": "bold", "em": "italic", "s": "strike"}

    def add(text: str, code: bool = False) -> None:
        if text:
            spans.append(Span(text, on["bold"] > 0, on["italic"] > 0, on["strike"] > 0, code, href))

    for token in tokens:
        name, _, step = token.type.rpartition("_")
        if name in marks and step in ("open", "close"):
            on[marks[name]] += 1 if step == "open" else -1
        elif token.type == "link_open":
            target = str(token.attrGet("href") or "")
            href = target if re.match(r"(?i)(https?|mailto):", target) else ""
        elif token.type == "link_close":
            href = ""
        elif token.type in ("softbreak", "hardbreak"):
            add("\n")
        elif token.type == "html_inline":
            add("\n" if re.fullmatch(r"(?i)<br\s*/?>", token.content) else "")
        elif token.type == "image":
            add(token.content)
        else:
            add(token.content, token.type == "code_inline")
    return spans


def read(text: str) -> "list[Block]":
    """The text's blocks in order. A line break stays one, as in a letter's address."""
    from markdown_it import MarkdownIt

    tokens = MarkdownIt("commonmark").enable(["table", "strikethrough"]).parse(text)
    blocks: "list[Block]" = []
    lists: list = []
    quotes = heading = 0
    item: "Block | None" = None
    for token in tokens:
        kind = token.type
        if kind in ("bullet_list_open", "ordered_list_open"):
            start = int(token.attrGet("start") or 1) if kind == "ordered_list_open" else None
            lists.append({"next": start, "first": True})
        elif kind in ("bullet_list_close", "ordered_list_close"):
            lists.pop()
        elif kind == "list_item_open":
            now = lists[-1]
            item = Block("item", level = len(lists), number = now["next"], first = now["first"])
            now["first"] = False
            if now["next"] is not None:
                now["next"] += 1
        elif kind == "heading_open":
            heading = int(token.tag[1:])
        elif kind == "heading_close":
            heading = 0
        elif kind == "blockquote_open":
            quotes += 1
        elif kind == "blockquote_close":
            quotes -= 1
        elif kind == "table_open":
            blocks.append(Block("table"))
        elif kind == "tr_open":
            blocks[-1].rows.append([])
        elif kind == "inline":
            inside = token.children or []
            spans = _spans(inside)
            pictures = [one for one in inside if one.type == "image"]
            if blocks and blocks[-1].kind == "table" and token.level >= 3 and blocks[-1].rows and not lists:
                blocks[-1].rows[-1].append(spans)
            elif heading:
                blocks.append(Block("heading", spans, heading))
            elif pictures and not plain(_spans([one for one in inside if one.type != "image"])).strip():
                item = None
                blocks += [Block("picture", [Span(one.content)], file = str(one.attrGet("src") or "")) for one in pictures]
            elif item is not None:
                item.spans = spans
                blocks.append(item)
                item = None
            else:
                blocks.append(Block("quote" if quotes else "text", spans, len(lists)))
        elif kind in ("fence", "code_block"):
            blocks.append(Block("code", [Span(token.content.rstrip("\n"), code = True)], len(lists)))
        elif kind == "hr":
            blocks.append(Block("rule"))
        elif kind == "html_block":
            words = re.sub(r"<!--.*?-->|<[^>]+>", "", token.content, flags = re.S).strip()
            if words:
                blocks.append(Block("text", [Span(words)]))
    return [block for block in blocks if block.kind in ("rule", "table", "picture") or block.text.strip()]


def title_of(blocks: "list[Block]") -> str:
    return next((" ".join(block.text.split()) for block in blocks if block.kind == "heading"), "")[:200]


def column_shares(rows: list) -> "list[float]":
    """How much of the width each column gets: as much as its longest text asks for, within reason."""
    count = max(map(len, rows))
    wants = [max(6, min(40, max(len(plain(row[at])) if at < len(row) else 0 for row in rows))) for at in range(count)]
    return [want / sum(wants) for want in wants]


def picture(named: str, folder: str) -> "tuple[io.BytesIO, float, float]":
    """A picture of the working directory as PNG, and its width and height in inches."""
    from urllib.parse import unquote

    from PIL import Image

    root = os.path.realpath(folder)
    path = os.path.realpath(os.path.join(root, unquote(named)))
    if re.match(r"(?i)[a-z]{2,}:", named) or os.path.commonprefix([path, os.path.join(root, "")]) != os.path.join(root, ""):
        raise CannotMake(f"'{named}' is not a picture in the working directory. Save it there first, or leave it out.")
    try:
        with Image.open(path) as opened:
            opened.load()
            dots = float((opened.info.get("dpi") or (0, 0))[0])
            dots = dots if 50 <= dots <= 1200 else 144
            image = opened if opened.mode in ("RGB", "RGBA", "L") else opened.convert("RGBA")
            out = io.BytesIO()
            image.save(out, "PNG")
    except (OSError, ValueError, Image.DecompressionBombError):
        raise CannotMake(f"There is no picture '{named}' in the working directory that could be read. Make it first, or leave it out.") from None
    out.seek(0)
    return out, image.width / dots, image.height / dots


def right_to_left(text: str) -> bool:
    for letter in text:
        side = unicodedata.bidirectional(letter)
        if side in ("L", "R", "AL"):
            return side != "L"
    return False


def letter_paper() -> bool:
    """The United States and Canada print on Letter, everybody else on A4."""
    try:
        locale.setlocale(locale.LC_CTYPE, "")
        place = locale.getlocale(locale.LC_CTYPE)[0] or ""
    except (locale.Error, ValueError):
        return False
    return bool(re.search(r"_(US|CA|United States|Canada)\b", place))


# ---- Word ----


# What comes after these three in a paragraph's settings. Word refuses a file that has them in another order.
_AFTER = {
    "w:pBdr": "w:shd w:tabs w:suppressAutoHyphens w:kinsoku w:wordWrap w:overflowPunct w:topLinePunct w:autoSpaceDE w:autoSpaceDN",
    "w:shd": "w:tabs w:suppressAutoHyphens w:kinsoku w:wordWrap w:overflowPunct w:topLinePunct w:autoSpaceDE w:autoSpaceDN",
    "w:bidi": "",
}
_LAST = "w:bidi w:adjustRightInd w:snapToGrid w:spacing w:ind w:contextualSpacing w:mirrorIndents w:suppressOverlap w:jc"
_LAST += " w:textDirection w:textAlignment w:textboxTightWrap w:outlineLvl w:divId w:cnfStyle w:rPr w:sectPr w:pPrChange"


def docx(text: str, name: str, folder: str) -> bytes:
    from docx import Document
    from docx.enum.text import WD_BREAK
    from docx.opc.constants import RELATIONSHIP_TYPE
    from docx.oxml import OxmlElement
    from docx.oxml.ns import qn
    from docx.shared import Inches, Mm, Pt, RGBColor

    blocks = read(text)
    made = Document()
    page = made.sections[0]
    page.page_width, page.page_height = (Mm(215.9), Mm(279.4)) if letter_paper() else (Mm(210), Mm(297))
    page.left_margin = page.right_margin = page.top_margin = page.bottom_margin = Mm(25)
    page.footer_distance = Mm(12)

    def element(tag: str, **values: str):
        made_one = OxmlElement(tag)
        for key, value in values.items():
            made_one.set(qn(f"w:{key}"), value)
        return made_one

    def settle(paragraph, tag: str, one) -> None:
        after = [other for other in f"{_AFTER[tag]} {_LAST}".split() if other != tag]
        paragraph._p.get_or_add_pPr().insert_element_before(one, *after)

    normal = made.styles["Normal"]
    normal.font.name, normal.font.size = "Calibri", Pt(11)
    normal.paragraph_format.space_after, normal.paragraph_format.line_spacing = Pt(8), 1.12
    for level, size in enumerate((20, 15, 12.5, 11, 11, 11), 1):
        style = made.styles[f"Heading {level}"]
        style.font.name, style.font.size, style.font.bold = "Calibri", Pt(size), True
        style.font.color.rgb = RGBColor.from_string(INK)
        # The theme's own heading font would win over the name set here.
        for theme in [key for key in style.element.rPr.rFonts.attrib if "heme" in key]:
            del style.element.rPr.rFonts.attrib[theme]
        # Arabic and Hebrew letters have a size of their own.
        for other in style.element.rPr.findall(qn("w:szCs")):
            other.set(qn("w:val"), str(int(size * 2)))
        style.paragraph_format.space_before = Pt(0 if level == 1 else 14 if level == 2 else 10)
        style.paragraph_format.space_after = Pt(8 if level == 1 else 4)

    def write(paragraph, spans: list) -> None:
        turned = right_to_left(plain(spans))
        if turned:
            settle(paragraph, "w:bidi", element("w:bidi"))
        for span in spans:
            run = paragraph.add_run()
            for index, line in enumerate(span.text.split("\n")):
                if index:
                    run.add_break(WD_BREAK.LINE)
                run.add_text(line)
            run.bold, run.italic, run.font.strike = span.bold or None, span.italic or None, span.strike or None
            run.font.cs_bold, run.font.cs_italic = run.bold, run.italic
            if span.code:
                run.font.name, run.font.size = "Consolas", Pt(10)
            if turned:
                run._r.get_or_add_rPr().append(element("w:rtl"))
            if span.href:
                run.font.color.rgb, run.font.underline = RGBColor.from_string(LINK), True
                link = OxmlElement("w:hyperlink")
                link.set(qn("r:id"), made.part.relate_to(span.href, RELATIONSHIP_TYPE.HYPERLINK, is_external = True))
                link.append(run._r)
                paragraph._p.append(link)

    counting = made.part.numbering_part.numbering_definitions._numbering
    lists: dict = {}

    def number(paragraph, style: str, block: Block) -> None:
        """Each list counts from its own start; the style alone would go on counting through the document."""
        if block.first or style not in lists:
            of_style = made.styles[style].element.pPr.numPr.numId.val
            one = counting.add_num(counting.num_having_numId(of_style).abstractNumId.val)
            one.add_lvlOverride(ilvl = 0).add_startOverride(block.number)
            lists[style] = one.numId
        numbered = paragraph._p.get_or_add_pPr().get_or_add_numPr()
        numbered.get_or_add_ilvl().val, numbered.get_or_add_numId().val = 0, lists[style]

    def shade(color: str):
        return element("w:shd", val = "clear", color = "auto", fill = color)

    room = page.page_width - page.left_margin - page.right_margin

    listed = None
    for block in blocks:
        deep = min(block.level, 3)
        if listed and block.kind != "item":
            listed.paragraph_format.space_after = Pt(8)
            listed = None
        if block.kind == "heading":
            write(made.add_heading(level = min(block.level, 6)), block.spans)
        elif block.kind == "item":
            style = ("List Bullet" if block.number is None else "List Number") + (f" {deep}" if deep > 1 else "")
            listed = paragraph = made.add_paragraph(style = style)
            paragraph.paragraph_format.space_after = Pt(3)
            if block.number is not None:
                number(paragraph, style, block)
            write(paragraph, block.spans)
        elif block.kind == "table":
            rows = [row for row in block.rows if row]
            if not rows:
                continue
            shares = column_shares(rows)
            table = made.add_table(len(rows), len(shares), style = "Table Grid")
            edges = OxmlElement("w:tblBorders")
            for side in ("top", "left", "bottom", "right", "insideH", "insideV"):
                edges.append(element(f"w:{side}", val = "single", sz = "4", space = "0", color = RULE))
            table._tbl.tblPr.insert_element_before(edges, "w:shd", "w:tblLayout", "w:tblCellMar", "w:tblLook")
            if right_to_left("".join(map(plain, rows[0]))):
                table._tbl.tblPr.insert_element_before(element("w:bidiVisual"), "w:tblW", "w:jc", "w:tblBorders")
            for column, share in zip(table.columns, shares):
                column.width = int(room * share)
            for at, row in enumerate(rows):
                for cell, share in zip(table.rows[at].cells, shares):
                    cell.width = int(room * share)
                for cell, spans in zip(table.rows[at].cells, row):
                    paragraph = cell.paragraphs[0]
                    paragraph.paragraph_format.space_after = Pt(2)
                    paragraph.paragraph_format.space_before = Pt(2)
                    write(paragraph, [Span(**{**vars(span), "bold": True}) for span in spans] if at == 0 else spans)
                    if at == 0:
                        cell._tc.get_or_add_tcPr().append(shade(SHADE))
            # The head row again on every page the table reaches.
            table.rows[0]._tr.get_or_add_trPr().append(element("w:tblHeader", val = "true"))
            made.add_paragraph().paragraph_format.space_after = Pt(4)
        elif block.kind == "rule":
            paragraph = made.add_paragraph()
            edge = OxmlElement("w:pBdr")
            edge.append(element("w:bottom", val = "single", sz = "6", space = "1", color = RULE))
            settle(paragraph, "w:pBdr", edge)
        elif block.kind == "picture":
            data, across, down = picture(block.file, folder)
            fit = min(1, room / Inches(1) / across, 7.5 / down)
            made.add_picture(data, Inches(across * fit), Inches(down * fit))
        else:
            paragraph = made.add_paragraph()
            if block.level:
                paragraph.paragraph_format.left_indent = Mm(7 * deep)
            if block.kind == "quote":
                paragraph.paragraph_format.left_indent = Mm(8)
                block.spans = [Span(**{**vars(span), "italic": True}) for span in block.spans]
            if block.kind == "code":
                settle(paragraph, "w:shd", shade(SHADE))
            write(paragraph, block.spans)

    about = made.core_properties
    about.author, about.comments, about.title, about.last_modified_by = "", "", title_of(blocks), name
    about.created = about.modified = datetime.datetime.now(datetime.timezone.utc).replace(tzinfo = None)
    out = io.BytesIO()
    made.save(out)
    return out.getvalue()


# ---- PDF ----

# Scripts whose letters join or change places. The PDF package sets one letter after another.
_JOINED = ((0x0590, 0x08FF), (0x0900, 0x109F), (0x1780, 0x17FF), (0xFB1D, 0xFDFF), (0xFE70, 0xFEFF))


def _code_fonts() -> "list[Path]":
    """Where a font for code may lie, letters all as wide as each other."""
    drawing = importlib.util.find_spec("matplotlib")
    drawn = Path(drawing.submodule_search_locations[0]) if drawing and drawing.submodule_search_locations else Path()
    return [Path("C:/Windows/Fonts/consola.ttf"), Path("/System/Library/Fonts/Menlo.ttc"), drawn / "mpl-data/fonts/ttf/DejaVuSansMono.ttf"]


def _font_families() -> "list[tuple[str, tuple]]":
    """Regular, bold, italic and both, as files that may exist on this computer."""
    windows, mac = Path("C:/Windows/Fonts"), Path("/System/Library/Fonts/Supplemental")
    families = [
        ("Arial", tuple(windows / f"arial{end}.ttf" for end in ("", "bd", "i", "bi"))),
        ("Arial", tuple(mac / f"Arial{end}.ttf" for end in ("", " Bold", " Italic", " Bold Italic"))),
    ]
    drawing = importlib.util.find_spec("matplotlib")
    if drawing and drawing.submodule_search_locations:
        fonts = Path(drawing.submodule_search_locations[0]) / "mpl-data/fonts/ttf"
        ends = ("", "-Bold", "-Oblique", "-BoldOblique")
        families.append(("DejaVu", tuple(fonts / f"DejaVuSans{end}.ttf" for end in ends)))
    # Chinese, Japanese and Korean. They have no italics.
    for name, usual, strong in (
        ("YaHei", windows / "msyh.ttc", windows / "msyhbd.ttc"),
        ("Gothic", windows / "msgothic.ttc", windows / "msgothic.ttc"),
        ("Malgun", windows / "malgun.ttf", windows / "malgunbd.ttf"),
        ("ArialUnicode", mac / "Arial Unicode.ttf", mac / "Arial Unicode.ttf"),
        ("WenQuanYi", *[Path("/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc")] * 2),
    ):
        families.append((name, (usual, strong, usual, strong)))
    return families


def _pdf_font(text: str) -> "tuple[str, set]":
    """The first family with every letter of ``text``, and the signs it lacks, which are left out."""
    from reportlab.lib.fonts import addMapping
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.ttfonts import TTFont

    if any(low <= ord(letter) <= high for letter in text for low, high in _JOINED):
        raise CannotMake(
            "This script needs a program that joins its letters, and a PDF made here would not. Create the "
            "same text as a .docx file instead. The user can save that as a PDF."
        )
    needed = {letter for letter in text if not letter.isspace()}
    for name, files in _font_families():
        if not all(file.is_file() for file in files):
            continue
        try:
            faces = [TTFont(f"{name}{index}", str(file), subfontIndex = 0) for index, file in enumerate(files)]
        except Exception:  # a font this package can't read; the next one may do
            continue
        missing = {letter for letter in needed if ord(letter) not in faces[0].face.charToGlyph}
        # Emoji and other signs can go; a letter can't.
        if any(unicodedata.category(letter)[0] in "LN" for letter in missing):
            continue
        for index, face in enumerate(faces):
            pdfmetrics.registerFont(face)
            addMapping(name, index & 1, index >> 1, face.fontName)
        return name, missing
    raise CannotMake(
        "No font on this computer has all the letters of this text for a PDF. Create it as a .docx file instead."
    )


def _pdf_code_font(code: str, otherwise: str) -> str:
    """A font for the code in the text, or the text's own where none has all the letters."""
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.ttfonts import TTFont

    for file in filter(Path.is_file, _code_fonts()):
        try:
            face = TTFont("Code", str(file), subfontIndex = 0)
        except Exception:  # as above
            continue
        if all(letter.isspace() or ord(letter) in face.face.charToGlyph for letter in code):
            pdfmetrics.registerFont(face)
            return "Code"
    return otherwise


def pdf(text: str, name: str, folder: str) -> bytes:
    from xml.sax.saxutils import escape, quoteattr

    from reportlab.lib.colors import HexColor
    from reportlab.lib.pagesizes import A4, LETTER
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.lib.units import inch, mm
    from reportlab.platypus import HRFlowable, Image, Paragraph, SimpleDocTemplate, Spacer, Table, TableStyle

    blocks = read(text)
    everything = "".join(
        block.text + "".join(plain(cell) for row in block.rows for cell in row) for block in blocks
    )
    font, missing = _pdf_font(everything)
    without = {ord(letter): None for letter in missing}
    pieces = [span for block in blocks for spans in (block.spans, *(cell for row in block.rows for cell in row)) for span in spans]
    code_font = _pdf_code_font("".join(span.text for span in pieces if span.code).translate(without), f"{font}0")
    # Chinese and Japanese have no spaces to break a line at.
    dense = any(0x2E80 <= ord(letter) <= 0x9FFF for letter in everything)
    paper = LETTER if letter_paper() else A4
    room = paper[0] - 50 * mm

    def style(size: float, **more) -> ParagraphStyle:
        look = {"fontName": f"{font}0", "leading": size * 1.38, "textColor": HexColor(f"#{INK}"), "spaceAfter": 7}
        return ParagraphStyle(f"s{size}{sorted(more)}", fontSize = size, wordWrap = "CJK" if dense else None, **{**look, **more})

    def markup(spans: list, bold: bool = False) -> str:
        parts = []
        for span in spans:
            part = escape(span.text.translate(without)).replace("\n", "<br/>")
            if span.code:
                # Every space counts in code.
                part = re.sub(r"  +| (?=<br/>)", lambda gap: "&nbsp;" * len(gap[0]), part.replace("\t", "    "))
                part = f'<font face="{code_font}" backColor="#{SHADE}">{part}</font>'
            for wanted, tag in ((span.bold or bold, "b"), (span.italic, "i"), (span.strike, "strike")):
                part = f"<{tag}>{part}</{tag}>" if wanted else part
            if span.href:
                part = f'<link href={quoteattr(span.href)} color="#{LINK}">{part}</link>'
            parts.append(part)
        return "".join(parts)

    body, cell = style(10.5), style(9.5, spaceAfter = 0)
    story = []
    before = ""
    for block in blocks:
        if before == "item" and block.kind != "item":
            story.append(Spacer(1, 5))
        before = block.kind
        indent = 6 * mm * block.level
        if block.kind == "heading":
            size = (20, 15, 12.5, 11, 10.5, 10.5)[min(block.level, 6) - 1]
            above = 0 if block.level == 1 else 12 if block.level == 2 else 8
            look = style(size, leading = size * 1.25, spaceBefore = above, spaceAfter = 6, keepWithNext = 1)
            story.append(Paragraph(markup(block.spans, True), look))
        elif block.kind == "item":
            sign = "•" if block.number is None else f"{block.number}."
            look = style(10.5, leftIndent = indent, bulletIndent = indent - 5 * mm, spaceAfter = 3, bulletFontName = f"{font}0")
            story.append(Paragraph(markup(block.spans), look, bulletText = sign))
        elif block.kind == "table":
            rows = [row for row in block.rows if row]
            if not rows:
                continue
            widths = [room * share for share in column_shares(rows)]
            rows = [row + [[]] * (len(widths) - len(row)) for row in rows]
            cells = [[Paragraph(markup(spans, at == 0), cell) for spans in row] for at, row in enumerate(rows)]
            table = Table(cells, widths, repeatRows = 1, splitInRow = 1)
            table.setStyle(TableStyle([
                ("GRID", (0, 0), (-1, -1), 0.5, HexColor(f"#{RULE}")),
                ("BACKGROUND", (0, 0), (-1, 0), HexColor(f"#{SHADE}")),
                ("VALIGN", (0, 0), (-1, -1), "TOP"),
                ("TOPPADDING", (0, 0), (-1, -1), 4),
                ("BOTTOMPADDING", (0, 0), (-1, -1), 5),
            ]))
            story += [Spacer(1, 3), table, Spacer(1, 10)]
        elif block.kind == "rule":
            story.append(HRFlowable(width = "100%", thickness = 0.6, color = HexColor(f"#{RULE}"), spaceBefore = 6, spaceAfter = 10))
        elif block.kind == "picture":
            data, across, down = picture(block.file, folder)
            fit = min(1, room / inch / across, 7.5 / down)
            story += [Image(data, across * fit * inch, down * fit * inch, hAlign = "LEFT"), Spacer(1, 10)]
        elif block.kind == "code":
            look = style(9, leftIndent = indent + 6, rightIndent = 6, backColor = HexColor(f"#{SHADE}"), borderPadding = 6, spaceBefore = 6, spaceAfter = 12)
            story.append(Paragraph(markup([Span(block.text, code = True)]), look))
        elif block.kind == "quote":
            look = style(10.5, leftIndent = 8 * mm, textColor = HexColor(f"#{SOFT}"))
            story.append(Paragraph(markup(block.spans), look))
        else:
            story.append(Paragraph(markup(block.spans), style(10.5, leftIndent = indent) if indent else body))

    def page_number(canvas, page) -> None:
        canvas.setFont(f"{font}0", 8.5)
        canvas.setFillColor(HexColor(f"#{SOFT}"))
        canvas.drawCentredString(paper[0] / 2, 12 * mm, str(page.page))

    out = io.BytesIO()
    SimpleDocTemplate(
        out, pagesize = paper, leftMargin = 25 * mm, rightMargin = 25 * mm, topMargin = 23 * mm, bottomMargin = 23 * mm,
        title = title_of(blocks), author = "", creator = name, producer = name,
    ).build(story, onLaterPages = page_number)
    return out.getvalue() + f"%{MARK.format(name = name)}".encode()


# ---- Excel ----


# What makes a formula ask another program, file or website. Such a text stays a text.
_REACHES_OUT = re.compile(r"(?i)[|\[]|\b(webservice|filterxml|hyperlink|image|rtd|dde|call|import\w+)\s*\(")


def is_formula(text: str) -> bool:
    return len(text) > 1 and text[0] == "=" and not _REACHES_OUT.search(text)


def value_of(text: str) -> "tuple[object, str]":
    """What a cell holds and how it is shown: a number to count with where the text is one."""
    text = text.strip()
    date = re.fullmatch(r"(\d{4})-(\d\d)-(\d\d)", text)
    if date:
        try:
            return datetime.date(*map(int, date.groups())), "yyyy-mm-dd"
        except ValueError:
            return text, "General"
    found = re.fullmatch(r"([-+]?)([$€£¥₹]?)([-+]?)(\d{1,3}(?:,\d{3})+|\d+)(\.\d+)?\s?([%€]?)", text)
    if not found:
        return text, "General"
    before, money, after, whole, part, end = found.groups()
    digits = whole.replace(",", "")
    # 007, a phone number or a card number is no amount.
    if (len(digits) > 1 and digits[0] == "0") or len(digits) > 15 or (before and after) or (before == "+" and not part and not end):
        return text, "General"
    amount = float(digits + (part or "")) * (-1 if "-" in before + after else 1)
    places = len(part or ".") - 1
    show = ("#,##0" if "," in whole or money or end == "€" else "0") + ("." + "0" * places if places else "")
    if end == "%":
        return round(amount / 100, places + 2), show + "%"
    if money or end:
        show = f'{show} "€"' if end else f'"{money}"{show}'
    elif "," not in whole:
        show = "General"
    return (amount if part else int(amount)), show


def _sheets(text: str) -> "list[tuple[str, list[list[str]]]]":
    """Each sheet's name and rows. Rows stay where they were written, because formulas count them."""
    blocks = read(text) if re.search(r"(?m)^\s*\|?\s*:?-{3,}:?\s*(\||$)", text) else []
    sheets, called = [], ""
    for block in blocks:
        if block.kind == "heading":
            called = block.text
        elif block.kind == "table":
            sheets.append((called, [[plain(cell) for cell in row] for row in block.rows if row]))
            called = ""
    if sheets:
        return sheets
    lines = re.sub(r"\A\s*```\w*\n|\n```\s*\Z", "", text).strip("\n")
    # The sign most lines have. Of two in as many lines the first: "1,5;2,5" holds two numbers.
    mark = max("\t;,", key = lambda sign: sum(sign in line for line in lines.split("\n")))
    rows = list(csv.reader(io.StringIO(lines), delimiter = mark, skipinitialspace = mark != "\t"))
    return [(rows[0][0] if rows and _head_row(rows) else "", rows)]


def _head_row(rows: "list[list[str]]") -> int:
    """Where the columns are named: under a title, if the table has one."""
    return next((at for at, row in enumerate(rows) if sum(map(bool, row)) > 1), 0)


def xlsx(text: str, name: str, folder: str) -> bytes:
    from openpyxl import Workbook
    from openpyxl.styles import Alignment, Border, Font, PatternFill, Side
    from openpyxl.utils import get_column_letter

    book = Workbook()
    book.remove(book.active)
    used: set = set()
    for index, (called, rows) in enumerate(_sheets(text), 1):
        title = re.sub(r"[\[\]:*?/\\']", " ", " ".join(called.split()))[:28].strip() or f"Sheet{index}"
        title = title if title.lower() not in used else f"{title[:25]} {index}"
        used.add(title.lower())
        sheet = book.create_sheet(title)
        head = _head_row(rows) + 1
        longest: dict = {}
        numbers: dict = {}
        for down, row in enumerate(rows, 1):
            for across, said in enumerate(row, 1):
                formula = down > head and is_formula(said.strip())
                value, show = (said.strip(), "General") if down <= head or formula else value_of(said)
                cell = sheet.cell(down, across)
                cell.value = value
                if formula and not re.search(r"(?i)/|count", value):
                    # A sum of prices is a price.
                    asked = (sheet[ref].number_format for ref in re.findall(r"(?<![A-Z!$])[A-Z]{1,2}[1-9]\d{0,5}\b(?!\()", value.replace("$", "")))
                    show = next((one for one in asked if '"' in one), "General")
                elif isinstance(value, str):
                    # A text that only looks like a formula is none.
                    cell.data_type = "s"
                cell.number_format = show
                if down < head:
                    cell.font = Font(bold = True, size = 14)
                    continue
                cell.alignment = Alignment(vertical = "top", wrap_text = len(said) > 50 or "\n" in said)
                longest[across] = max(longest.get(across, 0), 10 if formula else max(map(len, said.split("\n"))))
                if down > head and said.strip():
                    numbers.setdefault(across, []).append(formula or not isinstance(value, str))
        for cell in sheet[head] if rows else ():
            cell.font, cell.fill = Font(bold = True), PatternFill("solid", start_color = SHADE)
            cell.border = Border(bottom = Side("thin", color = RULE))
            if all(numbers.get(cell.column, [False])):
                cell.alignment = Alignment(horizontal = "right", vertical = "top")
        for across, length in longest.items():
            sheet.column_dimensions[get_column_letter(across)].width = max(9, min(52, length + 3))
        if len(rows) > head:
            sheet.freeze_panes = f"A{head + 1}"
        sheet.sheet_view.rightToLeft = right_to_left("".join(rows[0]) if rows else "")
    book.properties.creator, book.properties.lastModifiedBy = "", name
    out = io.BytesIO()
    book.save(out)
    return out.getvalue()


# ---- PowerPoint ----

_LINES_A_SLIDE = 13


# "Slide 2: Costs" says where it stands, which the slide itself shows.
_LABEL = re.compile(r"(?i)^\W*(slide|folie|dia|diapositiv[ae]|slajd|\u0441\u043b\u0430\u0439\u0434|\u30b9\u30e9\u30a4\u30c9|\uc2ac\ub77c\uc774\ub4dc|\u5e7b\u706f\u7247)\s*\d+\W*(title( slide)?\W*$)?")


def _slides(blocks: "list[Block]") -> list:
    """Each slide's title and what stands under it. A heading of the first two levels starts one, and so does a line."""
    slides: list = []
    fresh, level, labelled = True, 0, False
    for block in blocks:
        if block.kind == "rule":
            fresh = True
            continue
        if block.kind != "heading" or block.level > 2:
            if fresh or not slides:
                slides.append(([], []))
            slides[-1][1].append(block)
        else:
            label = _LABEL.match(block.text)
            title = [Span(block.text[label.end():])] if label else block.spans
            # "Slide 2: Costs" and "What it costs" right under it are one slide, and so are two headings alike.
            if not fresh and slides and not slides[-1][1] and (labelled or block.level <= level):
                if plain(slides[-1][0]).strip():
                    slides[-1][1].append(Block("heading", title, 3))
                else:
                    slides[-1] = (title, [])
            else:
                slides.append((title, []))
            level, labelled = block.level, bool(label)
        fresh = False
    named: list = []
    for title, body in slides:
        if not plain(title).strip() and body and body[0].kind == "heading":
            title, body = body[0].spans, body[1:]
        # The talk's name alone, and then once more on its first slide.
        if len(named) == 1 and not named[0][1] and plain(named[0][0]).strip() == plain(title).strip():
            named.pop()
        if body or plain(title).strip():
            named.append((title, body))
    return named


def _pages(body: "list[Block]") -> list:
    """What fits on one slide each. A table and a picture get a slide of their own."""
    pages, room = [], 0
    for block in body:
        if block.kind in ("table", "picture"):
            pages.append([block])
            room = 0
            continue
        lines = sum(math.ceil(max(1, len(line)) / 75) for line in block.text.split("\n"))
        if not pages or lines > room and pages[-1]:
            pages.append([])
            room = _LINES_A_SLIDE
        pages[-1].append(block)
        room -= lines
    return pages or [[]]


def pptx(text: str, name: str, folder: str) -> bytes:
    from pptx import Presentation
    from pptx.dml.color import RGBColor
    from pptx.enum.text import MSO_ANCHOR, PP_ALIGN
    from pptx.util import Emu, Inches, Pt

    blocks = read(text)
    show = Presentation()
    show.slide_width, show.slide_height = Inches(13.333), Inches(7.5)
    ink, soft = RGBColor.from_string(INK), RGBColor.from_string(SOFT)
    left, wide = Inches(0.9), Inches(11.5)

    def write(paragraph, spans: list, size: float, bold: bool = False, color = ink) -> None:
        paragraph.alignment = PP_ALIGN.LEFT
        if right_to_left(plain(spans)):
            paragraph.alignment = PP_ALIGN.RIGHT
            paragraph._p.get_or_add_pPr().set("rtl", "1")
        for span in spans:
            for index, line in enumerate(span.text.split("\n")):
                if index:
                    paragraph.add_line_break()
                run = paragraph.add_run()
                run.text = line
                run.font.size, run.font.color.rgb = Pt(size), color
                run.font.bold, run.font.italic = span.bold or bold, span.italic
                if span.code:
                    run.font.name = "Consolas"
                if span.href:
                    run.hyperlink.address = span.href

    def put(shape, top: float, height: float, anchor) -> object:
        shape.left, shape.top, shape.width, shape.height = left, Inches(top), wide, Inches(height)
        frame = shape.text_frame
        frame.word_wrap, frame.vertical_anchor = True, anchor
        return frame

    slides = _slides(blocks)
    for at, (title, body) in enumerate(slides):
        # A heading with nothing under it opens the talk or a part of it, and so does the first with a line or two.
        few = len(body) <= 2 and all(block.kind in ("text", "heading", "quote") for block in body)
        if title and (not body or (at == 0 and len(slides) > 1 and few)):
            slide = show.slides.add_slide(show.slide_layouts[0])
            write(put(slide.shapes.title, 2.2, 1.8, MSO_ANCHOR.BOTTOM).paragraphs[0], title, 48, True)
            under = slide.placeholders[1]
            if body:
                frame = put(under, 4.15, 1.8, MSO_ANCHOR.TOP)
                for index, block in enumerate(body):
                    write(frame.paragraphs[0] if index == 0 else frame.add_paragraph(), block.spans, 24, color = soft)
            else:
                under._element.getparent().remove(under._element)
        else:
            for blocks_here in _pages(body):
                table = blocks_here[0] if blocks_here and blocks_here[0].kind == "table" else None
                shown = blocks_here[0] if blocks_here and blocks_here[0].kind == "picture" else None
                slide = show.slides.add_slide(show.slide_layouts[5 if table or shown or not blocks_here else 1])
                write(put(slide.shapes.title, 0.55, 1.1, MSO_ANCHOR.MIDDLE).paragraphs[0], title, 34, True)
                if table:
                    rows = [row for row in table.rows if row]
                    shares = column_shares(rows)
                    size = 18 if len(rows) <= 8 else 14 if len(rows) <= 13 else 11
                    grid = slide.shapes.add_table(len(rows), len(shares), left, Inches(1.9), wide, Emu(int(Pt(size) * 2.2 * len(rows)))).table
                    for column, share in zip(grid.columns, shares):
                        column.width = Emu(int(wide * share))
                    for down, row in enumerate(rows):
                        for across, spans in enumerate(row):
                            cell = grid.cell(down, across)
                            write(cell.text_frame.paragraphs[0], spans, size, down == 0)
                            cell.fill.solid()
                            cell.fill.fore_color.rgb = RGBColor.from_string(SHADE if down == 0 else "FFFFFF")
                elif shown:
                    data, across, down = picture(shown.file, folder)
                    fit = min(11.5 / across, 5.1 / down)
                    slide.shapes.add_picture(data, left, Inches(1.85), Inches(across * fit), Inches(down * fit))
                elif blocks_here:
                    lines = sum(math.ceil(max(1, len(block.text)) / 70) for block in blocks_here)
                    size = 24 if lines <= 6 else 20 if lines <= 10 else 17
                    frame = put(slide.placeholders[1], 1.85, 5.0, MSO_ANCHOR.TOP)
                    for index, block in enumerate(blocks_here):
                        paragraph = frame.paragraphs[0] if index == 0 else frame.add_paragraph()
                        paragraph.space_after = Pt(size * 0.4)
                        if block.kind == "item":
                            paragraph.level = min(block.level, 5) - 1
                            if block.number is not None:
                                counted = paragraph._p.get_or_add_pPr()
                                kind = counted.makeelement("{http://schemas.openxmlformats.org/drawingml/2006/main}buAutoNum", {"type": "arabicPeriod", "startAt": str(block.number)})
                                counted.append(kind)
                        else:
                            # The layout draws a dot before every line; these are no list.
                            flat = paragraph._p.get_or_add_pPr()
                            flat.set("marL", "0")
                            flat.set("indent", "0")
                            flat.append(flat.makeelement("{http://schemas.openxmlformats.org/drawingml/2006/main}buNone", {}))
                        small = size - 2 * max(0, block.level - 1) if block.kind == "item" else size
                        write(paragraph, block.spans, small, block.kind == "heading", soft if block.kind == "quote" else ink)
    about = show.core_properties
    about.author, about.title, about.last_modified_by = "", title_of(blocks), name
    out = io.BytesIO()
    show.save(out)
    return out.getvalue()


MAKERS = {"docx": docx, "pdf": pdf, "xlsx": xlsx, "pptx": pptx}


def make(kind: str, text: str, name: str, folder: str = ".") -> bytes:
    if re.match(r"\s*(<!doctype html|<html\b)", text, re.I):
        raise CannotMake(f"Write the text as Markdown, not as HTML, or save it as .html instead of .{kind}.")
    # Signs that none of these formats may hold.
    text = re.sub("[\x00-\x08\x0b\x0c\x0e-\x1f\ud800-\udfff\ufffe\uffff]", "", text.replace("\r\n", "\n"))
    # Settings for some other program, as slides written in Markdown often start with.
    text = re.sub(r"\A\s*---\n(?:[\w-]+:.*\n)+---\n", "", text)
    made = MAKERS[kind](text, name, folder)
    if kind == "pdf":
        return made
    whole = io.BytesIO(made)
    with zipfile.ZipFile(whole, "a") as archive:
        archive.comment = MARK.format(name = name).encode()
    return whole.getvalue()


def main() -> int:
    kind, name, folder = sys.argv[1:4]
    try:
        made = make(kind, sys.stdin.buffer.read().decode("utf-8"), name, folder)
    except CannotMake as why:
        sys.stderr.write(str(why))
        return 2
    sys.stdout.buffer.write(made)
    return 0


if __name__ == "__main__":
    sys.exit(main())
