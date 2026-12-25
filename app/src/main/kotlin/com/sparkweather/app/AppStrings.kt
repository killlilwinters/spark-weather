package com.sparkweather.app

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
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
    override val locale: Locale
        get() = context.resources.configuration.locales[0] ?: Locale.getDefault()

    override fun get(@StringRes id: Int): String = context.getString(id)

    override fun get(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    override fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
        context.resources.getQuantityString(id, quantity, *args)
}

@Composable
internal fun rememberAppStrings(): AppStrings {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    return remember(context, config) { ContextStrings(context) }
}
