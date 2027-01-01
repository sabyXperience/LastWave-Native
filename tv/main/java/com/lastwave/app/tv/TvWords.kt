package com.lastwave.app.tv

import android.content.Context
import com.lastwave.app.R
import com.lastwave.app.data.local.AppLanguage
import java.util.Locale

/** The languages the TV's texts exist in: French in the code, the others as columns of res/raw/tv_words.tsv. */
internal val TV_LANGUAGES = listOf(
    AppLanguage.SYSTEM, AppLanguage.FRENCH, AppLanguage.ENGLISH, AppLanguage.SPANISH, AppLanguage.ITALIAN, AppLanguage.PORTUGUESE_BRAZIL, AppLanguage.GERMAN,
)

/** The language of the texts, which dates and numbers follow. */
internal var tvLocale: Locale = Locale.FRENCH
    private set
private var words = emptyMap<String, String>()
private val blank = Regex("\\{(\\d)\\}")

/** [text] in the viewer's language, its {0}, {1}… filled with [parts]. What has no translation, like a name the viewer gave, stays as it is. */
internal fun tr(text: String, vararg parts: Any?): String {
    val line = words[text] ?: text
    return if (parts.isEmpty()) line else blank.replace(line) { parts[it.groupValues[1].toInt()].toString() }
}

/** Before any text is shown. [context] already has the chosen language; one the texts do not exist in gets English. */
internal fun tvLoadWords(context: Context) {
    val lines = context.resources.openRawResource(R.raw.tv_words).bufferedReader().use { it.readLines() }.map { it.replace("\\n", "\n").split('\t') }
    val wanted = context.resources.configuration.locales[0]
    tvLocale = if (wanted.language in lines[0]) wanted else Locale.ENGLISH
    val column = lines[0].indexOf(tvLocale.language)
    words = if (column == 0) emptyMap() else lines.drop(1).associate { it[0] to it[column] }
}
