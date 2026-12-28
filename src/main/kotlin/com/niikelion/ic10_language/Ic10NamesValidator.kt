package com.niikelion.ic10_language

import com.intellij.lang.refactoring.NamesValidator
import com.intellij.openapi.project.Project

class Ic10NamesValidator: NamesValidator {
    private val nameRegex = Regex("[0-9]*[a-zA-Z_][a-zA-Z0-9_]*")

    override fun isKeyword(name: String, project: Project?): Boolean = false
    override fun isIdentifier(name: String, project: Project?): Boolean = nameRegex.matches(name)
}
