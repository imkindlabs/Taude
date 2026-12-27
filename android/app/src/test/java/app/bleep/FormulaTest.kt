// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Bleep contributors. See /studio/LICENSE.AGPL-3.0

package app.bleep

import app.bleep.text.Face
import app.bleep.text.Formula
import app.bleep.text.Role
import app.bleep.text.Term
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormulaTest {
    /** A formula in short, to compare by eye: (a / b), a^b, a_b, root(a). */
    private fun short(term: Term): String = when (term) {
        is Term.Sign -> term.text
        is Term.Gap -> ""
        is Term.Line -> term.all.joinToString("", transform = ::short)
        is Term.Raised -> short(term.base) + (term.up?.let { "^{${short(it)}}" } ?: "") + (term.down?.let { "_{${short(it)}}" } ?: "")
        is Term.Part -> "(${short(term.top)}${if (term.line) "/" else "|"}${short(term.bottom)})"
        is Term.Root -> "root${term.index?.let(::short) ?: ""}(${short(term.body)})"
        is Term.Fence -> "<${term.open} ${short(term.body)} ${term.close}>"
        is Term.Grid -> term.rows.joinToString(" ; ") { row -> row.joinToString(" & ", transform = ::short) }
        is Term.Marked -> "mark${term.mark}(${short(term.body)})"
        is Term.Stacked -> "${short(term.base)}over(${term.over?.let(::short)})under(${term.under?.let(::short)})"
        is Term.Framed -> "frame(${short(term.body)})"
    }

    private fun check(tex: String, wanted: String) = assertEquals(wanted, short(Formula.read(tex)))

    @Test
    fun `what schools and papers write`() {
        check("A = P\\left(1 + \\frac{r}{100}\\right)^n", "A=P<( 1+(r/100) )>^{n}")
        check("\\sum_{k=1}^{n} k = \\frac{n(n+1)}{2}", "∑^{n}_{k=1}k=(n(n+1)/2)")
        check("x = \\frac{-b \\pm \\sqrt{b^2-4ac}}{2a}", "x=(−b±root(b^{2}−4ac)/2a)")
        check("\\sqrt[3]{8} = 2", "root3(8)=2")
        check("\\int_0^\\infty e^{-x^2}\\,dx = \\frac{\\sqrt\\pi}{2}", "∫^{∞}_{0}e^{−x^{2}}dx=(root(π)/2)")
        check("f'(x) = \\lim_{h \\to 0} \\frac{f(x+h)-f(x)}{h}", "f^{′}(x)=lim_{h→0}(f(x+h)−f(x)/h)")
        check("\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}", "<( a & b ; c & d )>")
        check("|x| = \\begin{cases} x & \\text{if } x \\ge 0 \\\\ -x & \\text{otherwise} \\end{cases}", "|x|=<{ x & if x≥0 ; −x & otherwise >")
        check("\\begin{aligned} a &= b \\\\ &= c \\end{aligned}", "a & =b ;  & =c")
        check("\\binom{n}{k}", "<( (n|k) )>")
        check("\\vec{v} \\cdot \\hat{n}", "mark>(v)·mark^(n)")
        check("\\underbrace{a+b}_{\\text{sum}}", "mark{(a+b)over(null)under(sum)")
        check("P(A \\mid B) \\in \\mathbb{R}", "P(A|B)∈ℝ")
        check("1{,}000 + 12,500", "1,000+12,500")
    }

    @Test
    fun `lines without a table stand under each other`() = check("a = b \\\\ c = d", "a=b ; c=d")

    @Test
    fun `half written and wrong ones still show something`() {
        for (tex in listOf("", "\\", "\\frac", "\\frac{a", "x^", "x_{", "\\left(", "\\left( a", "\\right)", "}", "{", "&", "\\\\", "\\begin{pmatrix} a &", "\\begin", "\\sqrt[", "\\sqrt[3", "\\end{x}", "^2", "a}b", "\\foo{x}", "\\text{", "$", "\\\\\\\\", "[", "\\not", "'")) Formula.read(tex)
        check("a}b", "ab")
        check("\\foo{x}", "foox")
        Formula.read("{".repeat(5_000))
        Formula.read("\\frac{".repeat(2_000))
    }

    @Test
    fun `only simple ones are written as letters`() {
        assertTrue(Formula.isFlat(Formula.read("x^2 + y_1")))
        assertFalse(Formula.isFlat(Formula.read("\\frac{a}{b}")))
        assertFalse(Formula.isFlat(Formula.read("x_1^2")))
    }

    @Test
    fun `letters lean, numbers and names stand`() {
        assertEquals(Face.SLANTED, (Formula.read("x") as Term.Sign).face)
        assertEquals(Face.UPRIGHT, (Formula.read("42") as Term.Sign).face)
        assertEquals(Role.NAME, (Formula.read("\\sin") as Term.Sign).role)
        assertEquals("sin", (Formula.read("\\sin") as Term.Sign).text)
    }
}
