package com.nizhal.gallery.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Shape definitions for the Nizhal app using Material 3 shape scale.
 */
val NizhalShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

/**
 * Additional shape tokens for specific use cases.
 */
object NizhalShapeTokens {
    val Thumbnail = RoundedCornerShape(8.dp)
    val ThumbnailSelected = RoundedCornerShape(16.dp)
    val Card = RoundedCornerShape(12.dp)
    val Dialog = RoundedCornerShape(28.dp)
    val BottomSheet = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    val Chip = RoundedCornerShape(8.dp)
    val SearchBar = RoundedCornerShape(28.dp)
    val FloatingActionButton = RoundedCornerShape(16.dp)
    val NavigationBar = RoundedCornerShape(0.dp)
    val FullRound = RoundedCornerShape(50)
}
