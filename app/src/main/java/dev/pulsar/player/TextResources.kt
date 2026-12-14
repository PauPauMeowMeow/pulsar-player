package dev.pulsar.player

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalContext

internal val LocalLocalizedResources = compositionLocalOf<Resources?> { null }

@Composable
internal fun text(@StringRes id: Int, vararg args: Any): String {
    val resources = LocalLocalizedResources.current ?: LocalContext.current.resources
    return if (args.isEmpty()) resources.getString(id) else resources.getString(id, *args)
}

@Composable
internal fun countText(@PluralsRes id: Int, count: Int, vararg args: Any): String {
    val resources = LocalLocalizedResources.current ?: LocalContext.current.resources
    return if (args.isEmpty()) resources.getQuantityString(id, count, count) else resources.getQuantityString(id, count, *args)
}
