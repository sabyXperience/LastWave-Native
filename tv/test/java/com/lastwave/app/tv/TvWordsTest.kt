package com.lastwave.app.tv

import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/** A text added to the TV without its translations fails here, or it would stay French in every language. */
class TvWordsTest {
    private val rows = File("../tv/main/res/raw/tv_words.tsv").readLines().map { it.split('\t') }
    private val blanks = Regex("\\{\\d\\}|%[.\\d]*f|\\\\n")

    @Test fun `every text has all its translations`() {
        val known = rows.map { it[0] }.toSet()
        val code = File("../tv/main/java/com/lastwave/app/tv").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
        val remote = Regex("\\{\\{(.+?)\\}\\}(?!\\})").findAll(File("../tv/main/res/raw/telecommande.html").readText())
            .map { it.groupValues[1].replace('’', '\'') }.filter { it != "fr" }
        val shown = Regex("\\btr\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(code).map { it.groupValues[1] } +
            Regex("\\btvCount\\([^\"\n]*, \"([^\"]+)\"\\)").findAll(code).flatMap { listOf(it.groupValues[1], it.groupValues[1] + "s") } + TV_FRENCH.values + remote
        val missing = shown.filter { it !in known }.toList()
        assertWithMessage("texts missing from tv_words.tsv").that(missing).isEmpty()
        assertWithMessage("tiles missing from tv_words.tsv").that(tvTiles.map { it.title }.filter { it !in known }).isEmpty()
        assertWithMessage("rows with an empty or missing column").that(rows.filter { row -> row.size != rows[0].size || row.any(String::isBlank) }).isEmpty()
    }

    @Test fun `a translation keeps the blanks of its text`() {
        fun blanksOf(text: String) = blanks.findAll(text).map { it.value }.sorted().toList()
        assertWithMessage("blanks differ").that(rows.filter { row -> row.any { blanksOf(it) != blanksOf(row[0]) } }).isEmpty()
    }
}
