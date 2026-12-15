package com.nizhal.gallery.core.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.nizhal.gallery.core.common.SubtitleBackground

/** Whether the host activity is currently rendered inside a Picture-in-Picture window. */
val LocalIsInPictureInPictureMode = staticCompositionLocalOf { false }

/** Reports whether active video playback is currently running so auto-PiP can arm cleanly. */
val LocalPipPlaybackActiveSetter = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** Triggers Picture-in-Picture entry on the host activity when supported. */
val LocalRequestPip = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Preferred subtitle background mode across gallery, vault, and external video players. */
val LocalSubtitleBackground = staticCompositionLocalOf { SubtitleBackground.TRANSPARENT }

/** Persists a newly chosen subtitle background mode across video playback sessions. */
val LocalSubtitleBackgroundSetter = staticCompositionLocalOf<(SubtitleBackground) -> Unit> { {} }

/** Whether video player duration shows remaining time (`-mm:ss` / `-h:mm:ss`) instead of total duration. */
val LocalShowRemainingVideoTime = staticCompositionLocalOf { false }

/** Persists the user's remaining vs total duration display preference. */
val LocalShowRemainingVideoTimeSetter = staticCompositionLocalOf<(Boolean) -> Unit> { {} }
