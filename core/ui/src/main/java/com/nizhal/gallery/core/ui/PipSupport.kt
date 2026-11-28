package com.nizhal.gallery.core.ui

import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the host activity is currently rendered inside a Picture-in-Picture window. */
val LocalIsInPictureInPictureMode = staticCompositionLocalOf { false }

/** Reports whether active video playback is currently running so auto-PiP can arm cleanly. */
val LocalPipPlaybackActiveSetter = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** Triggers Picture-in-Picture entry on the host activity when supported. */
val LocalRequestPip = staticCompositionLocalOf<(() -> Unit)?> { null }
