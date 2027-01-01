# SPDX-License-Identifier: AGPL-3.0-only
# Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

"""A model writes Markdown or CSV and gets a Word, PDF, Excel or PowerPoint file that such a program opens."""

import datetime
import io
import subprocess
import sys

import pytest

from core.inference import made_documents as made

LETTER = """# Heater repair

Maria Lopez
12 Oak Street

The heater in **4B** is *cold*, see [the rules](https://example.org/heat) and `clause 7`.

1. A visit
2. A small heater
   - with a thermostat

And:

1. Again from one

| Room | Now |
| --- | --- |
| Living room | 14 |

> Quoted

```
def warm():
    return 20
```

---

Sam \U0001f600
"""


def _word(text, folder = "."):
    from docx import Document

    return Document(io.BytesIO(made.make("docx", text, "App", str(folder))))


def test_word_has_real_headings_lists_tables_and_links():
    paper = _word(LETTER)
    by_style = {}
    for paragraph in paper.paragraphs:
        by_style.setdefault(paragraph.style.name, []).append(paragraph)
    assert [one.text for one in by_style["Heading 1"]] == ["Heater repair"]
    assert [one.text for one in by_style["List Number"]] == ["A visit", "A small heater", "Again from one"]
    assert [one.text for one in by_style["List Bullet 2"]] == ["with a thermostat"]
    # The second list counts on its own.
    lists = [one._p.pPr.numPr.numId.val for one in by_style["List Number"]]
    assert lists[0] == lists[1] != lists[2]
    texts = [one.text for one in by_style["Normal"]]
    assert "Maria Lopez\n12 Oak Street" in texts
    assert "def warm():\n    return 20" in texts and "Sam \U0001f600" in texts
    sentence = next(one for one in by_style["Normal"] if one.text.startswith("The heater"))
    assert [run.text for run in sentence.runs if run.bold] == ["4B"]
    assert [link.address for link in sentence.hyperlinks] == ["https://example.org/heat"]
    assert [[cell.text for cell in row.cells] for row in paper.tables[0].rows] == [["Room", "Now"], ["Living room", "14"]]
    assert paper.core_properties.title == "Heater repair" and not paper.core_properties.author


def test_word_settings_are_in_the_order_word_asks_for():
    paper = _word("# خطاب\n\n1. المدفأة\n\n> اقتباس\n\n```\nx\n```\n\n---\n\n| الغرفة | الحرارة |\n| --- | --- |\n| الصالة | 14 |\n")
    order = "pStyle keepNext keepLines numPr pBdr shd bidi spacing ind jc rPr".split()
    seen = set()
    for paragraph in paper.element.iter("{http://schemas.openxmlformats.org/wordprocessingml/2006/main}pPr"):
        names = [child.tag.split("}")[1] for child in paragraph]
        assert names == sorted(names, key = order.index)
        seen.update(names)
    assert {"numPr", "pBdr", "shd", "bidi", "spacing"} <= seen
    assert paper.tables[0]._tbl.tblPr.find("{*}bidiVisual") is not None


def _pages(data):
    return pytest.importorskip("pypdf").PdfReader(io.BytesIO(data)).pages


def test_pdf_can_be_read_back():
    data = made.make("pdf", LETTER, "App")
    text = "\n".join(page.extract_text() for page in _pages(data))
    for words in ("Heater repair", "12 Oak Street", "with a thermostat", "Living room", "return 20", "Sam"):
        assert words in text
    assert data.endswith(b"made by App")


def test_pdf_of_joined_letters_points_to_word():
    with pytest.raises(made.CannotMake, match = ".docx"):
        made.make("pdf", "مرحبا", "App")


@pytest.mark.parametrize(
    ("said", "value", "show"),
    [
        ("12", 12, "General"),
        ("1,200.50", 1200.5, "#,##0.00"),
        ("$4.50", 4.5, '"$"#,##0.00'),
        ("-$3", -3, '"$"#,##0'),
        ("7.5%", 0.075, "0.0%"),
        ("20 €", 20, '#,##0 "€"'),
        ("2026-12-01", datetime.date(2026, 12, 1), "yyyy-mm-dd"),
        ("2026-13-01", "2026-13-01", "General"),
        ("007", "007", "General"),
        ("+4930123456", "+4930123456", "General"),
        ("4111111111111111", "4111111111111111", "General"),
        ("1.2.3", "1.2.3", "General"),
        ("about 5", "about 5", "General"),
    ],
)
def test_a_cell_is_a_number_only_where_it_is_one(said, value, show):
    assert made.value_of(said) == (value, show)


def _book(text):
    from openpyxl import load_workbook

    return load_workbook(io.BytesIO(made.make("xlsx", text, "App")))


def test_excel_counts_and_reaches_out_to_nobody():
    sheet = _book('Item,Price,Note\nPaper,$4.50,"a, b"\nPens,$2.00,"=WEBSERVICE(""http://x"")"\nSum,=SUM(B2:B3),=cmd|x\n').active
    assert [cell.value for cell in sheet[1]] == ["Item", "Price", "Note"]
    assert (sheet["B2"].value, sheet["C2"].value) == (4.5, "a, b")
    assert (sheet["B4"].data_type, sheet["B4"].number_format) == ("f", '"$"#,##0.00')
    assert sheet["C3"].data_type == sheet["C4"].data_type == "s"
    assert sheet.freeze_panes == "A2" and sheet["A1"].font.bold


def test_excel_makes_a_sheet_of_every_markdown_table():
    book = _book("# Budget\n\n| What | Cost |\n| --- | --- |\n| Rent | 900 |\n\n## Trips: 2027\n\n| Where |\n| --- |\n| Rome |\n")
    assert book.sheetnames == ["Budget", "Trips  2027"]
    assert [[cell.value for cell in row] for row in book["Budget"].rows] == [["What", "Cost"], ["Rent", 900]]


def test_excel_keeps_a_title_above_the_columns_and_rows_where_formulas_look_for_them():
    book = _book("Monthly Budget\n\nItem\tAmount\nRent\t900\nFood\t350\nTotal\t=SUM(B4:B5)\n")
    sheet = book.active
    assert (sheet.title, sheet["A1"].value, sheet["A3"].value, sheet["B4"].value) == ("Monthly Budget", "Monthly Budget", "Item", 900)
    assert sheet["B6"].value == "=SUM(B4:B5)" and sheet.freeze_panes == "A4"
    assert sheet["A3"].fill.fill_type == "solid" and sheet["A1"].fill.fill_type is None


def test_excel_reads_other_separators_and_a_fence_around_it():
    assert [cell.value for cell in _book("```csv\na;b\n1;2\n```").active[2]] == [1, 2]
    assert [cell.value for cell in _book("a\tb\n1\t2").active[2]] == [1, 2]


def _slides(text, folder = "."):
    from pptx import Presentation

    return list(Presentation(io.BytesIO(made.make("pptx", text, "App", str(folder)))).slides)


def test_powerpoint_has_a_slide_for_every_heading():
    slides = _slides("# Bees\nWhy they matter\n\n## Food\n- Three of four crops\n  - in cities too\n\n## Costs\n| What | Price |\n| --- | --- |\n| Seeds | $20 |\n\n## Thanks\n")
    assert [slide.shapes.title.text for slide in slides] == ["Bees", "Food", "Costs", "Thanks"]
    assert slides[0].placeholders[1].text == "Why they matter"
    assert [(one.text, one.level) for one in slides[1].placeholders[1].text_frame.paragraphs] == [("Three of four crops", 0), ("in cities too", 1)]
    table = next(shape for shape in slides[2].shapes if shape.has_table).table
    assert [cell.text for row in table.rows for cell in row.cells] == ["What", "Price", "Seeds", "$20"]


def test_slides_are_told_apart_however_a_model_writes_them():
    slides = _slides(
        "---\nmarp: true\ntheme: x\n---\n# Bees\n\n## Slide 1: Start\n\n# Why they matter\n\n> Quoted\n\n---\n\n"
        "## Slide 2\n\n# Food\n\n- One\n\n---\n\n# Thank you!\n\n# Together\n\n**Contact:** us\n\n---\n\n# End\n"
    )
    assert [slide.shapes.title.text for slide in slides] == ["Bees", "Start", "Food", "Thank you!", "End"]
    under = [[one.text for one in slide.placeholders[1].text_frame.paragraphs] for slide in slides[1:4]]
    assert under == [["Why they matter", "Quoted"], ["One"], ["Together", "Contact: us"]]
    slides = _slides("# Bees\n\n## Slide 1: Title Slide\n\n### Bees\n\n### Tiny workers\n\n## Slide 2\n\n### Food\n\n- One\n")
    assert [[shape.text_frame.text for shape in slide.placeholders] for slide in slides] == [["Bees", "Tiny workers"], ["Food", "One"]]


def test_powerpoint_carries_on_when_a_slide_is_full():
    slides = _slides("## Long\n" + "\n".join(f"- Point {at}" for at in range(30)))
    assert [slide.shapes.title.text for slide in slides] == ["Long"] * 3


def test_a_picture_of_the_folder_goes_into_the_file_and_no_other(tmp_path):
    from PIL import Image

    folder = tmp_path / "work"
    folder.mkdir()
    Image.new("RGB", (600, 300), "red").save(folder / "my chart.webp")
    Image.new("RGB", (60, 30), "red").save(tmp_path / "outside.png")
    text = "## Sales\n\n![Sales](my%20chart.webp)\n"
    assert len(_word(text, folder).inline_shapes) == 1
    assert len(_pages(made.make("pdf", text, "App", str(folder)))[0].images) == 1
    assert any(shape.shape_type == 13 for shape in _slides(text, folder)[0].shapes)
    for name in ("../outside.png", (tmp_path / "outside.png").as_posix(), "https://example.org/a.png", "missing.png"):
        with pytest.raises(made.CannotMake, match = "working directory"):
            made.make("docx", f"![x]({name})", "App", str(folder))


@pytest.mark.parametrize("kind", made.MAKERS)
def test_odd_texts_still_make_a_file(kind):
    for text in ("x", "\x00\x0b\ufffe", "| a |\n| --- |\n", "<b>hi</b>\n\n<br>", "****\n- \n1. \n#\n", "a" * 5000, "- a\n" * 300):
        assert made.make(kind, text, "App").endswith(b"made by App")


def test_a_web_page_is_no_document():
    with pytest.raises(made.CannotMake, match = "Markdown"):
        made.make("docx", "<!DOCTYPE html><p>Hi", "App")


def test_as_a_program_it_needs_nothing_of_the_server():
    run = [sys.executable, "-I", made.__file__, "docx", "App", "."]
    done = subprocess.run(run, input = "Grüße".encode(), capture_output = True, timeout = 60)
    assert done.returncode == 0 and done.stdout.startswith(b"PK")
    done = subprocess.run(run, input = b"<html>", capture_output = True, timeout = 60)
    assert (done.returncode, done.stdout) == (2, b"") and b"Markdown" in done.stderr
