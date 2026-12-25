package com.sparkweather.app

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.sparkweather.core.data.ShownLanguage
import java.util.Locale

/**
 * Resource lookup used by non-Composable text builders (summaries, unit formatting, widgets).
 * Production code backs it with [Context.getString] and [android.content.res.Resources.getQuantityString];
 * JVM unit tests back it directly with the XML files in res/values/strings.xml and localized variants.
 */
internal interface AppStrings {
    val locale: Locale
    fun get(@StringRes id: Int): String
    fun get(@StringRes id: Int, vararg args: Any): String
    fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String
}

internal class ContextStrings(private val context: Context) : AppStrings {
    // That of the texts and not of the phone, or a phone in a third language would mix the two
    override val locale: Locale = Locale.forLanguageTag(context.getString(R.string.language_tag))

    override fun get(@StringRes id: Int): String = context.getString(id)

    override fun get(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args).withSingleStop()

    override fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
        context.resources.getQuantityString(id, quantity, *args).withSingleStop()
}

/** Which side the sign stands on is up to the language. */
internal fun AppStrings.percent(value: Int): String = get(R.string.percent, value)

/** A unit such as "мм рт. ст." at the end of a sentence brings its own full stop. */
internal fun String.withSingleStop(): String = if (".." in this) replace(DoubledStop, ".") else this

private val DoubledStop = Regex("""(?<!\.)\.\.(?!\.)""")

/** Call before anything asks for the name of a place. */
internal fun Context.tellShownLanguage() {
    ShownLanguage.locale = ContextStrings(this).locale
}

@Composable
internal fun rememberAppStrings(): AppStrings {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(context, config) { ContextStrings(context) }
}
