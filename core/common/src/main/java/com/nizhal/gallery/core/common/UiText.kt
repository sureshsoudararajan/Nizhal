package com.nizhal.gallery.core.common

import android.content.Context
import androidx.annotation.StringRes

/**
 * Abstraction over UI-facing text so ViewModels and repositories can emit
 * localized string resource IDs (with optional format arguments) without
 * holding a Context reference.
 */
sealed interface UiText {
    data class DynamicString(val value: String) : UiText

    data class StringResource(
        @param:StringRes val resId: Int,
        val args: List<Any> = emptyList()
    ) : UiText {
        constructor(@StringRes resId: Int, vararg formatArgs: Any) : this(resId, formatArgs.toList())
    }

    fun asString(context: Context): String = when (this) {
        is DynamicString -> value
        is StringResource -> if (args.isEmpty()) {
            context.getString(resId)
        } else {
            val resolvedArgs = args.map { arg ->
                if (arg is UiText) arg.asString(context) else arg
            }.toTypedArray()
            context.getString(resId, *resolvedArgs)
        }
    }
}
