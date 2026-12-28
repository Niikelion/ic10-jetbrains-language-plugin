package com.niikelion.ic10_language.test.logic

import com.intellij.lang.annotation.HighlightSeverity
import com.intellij.psi.PsiFileFactory
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.niikelion.ic10_language.Ic10FileType
import com.niikelion.ic10_language.logic.ProgramCode
import com.niikelion.ic10_language.psi.Ic10File

class DigitPrefixedNameTests : BasePlatformTestCase() {
    private val program = """
        alias 1stTemp r1
        define 2ndLimit 42
        move 1stTemp 2ndLimit
        move r2 -7
        move r3 1.5
        move r4 3
        move r5 3rdLabel
        3rdLabel:
        bap 1stTemp 42 0.1 3rdEnd
        3rdEnd:
    """.trimIndent()

    private fun errors(code: String): List<String?> {
        myFixture.configureByText(Ic10FileType.Instance, code)
        return myFixture.doHighlighting(HighlightSeverity.ERROR).map { it.description }
    }

    fun testNamesStartingWithDigitsResolve() {
        InstructionTestBuilder { code ->
            ProgramCode.compile(
                PsiFileFactory.getInstance(project)
                    .createFileFromText("Test.ic10", Ic10FileType.Instance, code) as Ic10File
            )
        }.apply {
            compile(program)
            assert {
                register("r1", 42.0)
                register("r2", -7.0)
                register("r3", 1.5)
                register("r4", 3.0)
                register("r5", 7.0)
            }
        }.run()
    }

    fun testNamesStartingWithDigitsAreNotReportedAsErrors() {
        assertEquals(emptyList<String?>(), errors(program))
    }

    fun testUnknownNameStartingWithDigitIsReported() {
        assertEquals(listOf("1foo does not exist"), errors("move r0 1foo"))
    }

    fun testIssueSnippetsAreNotReportedAsErrors() {
        assertEquals(emptyList<String?>(), errors("""
            l r0 d0 RatioHydrochloricAcid
            l r0 d0 RatioOzone
            move r0 STR("ABCDEF")
            bna r0 r1 r2 5
            clamp r0 r1 0 10
        """.trimIndent()))
    }

    fun testRenameToNameStartingWithDigit() {
        myFixture.configureByText(Ic10FileType.Instance, "sta<caret>rt:\nj start")
        myFixture.renameElementAtCaret("1start")
        myFixture.checkResult("1start:\nj 1start")
    }
}
