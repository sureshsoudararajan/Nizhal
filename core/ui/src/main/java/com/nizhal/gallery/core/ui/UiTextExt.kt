package com.nizhal.gallery.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.nizhal.gallery.core.common.UiText

/**
 * Resolves a [UiText] instance into a localized String within a Composable.
 */
@Composable
fun UiText.asString(): String = asString(LocalContext.current)
