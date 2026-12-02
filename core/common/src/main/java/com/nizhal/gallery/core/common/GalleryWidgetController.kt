package com.nizhal.gallery.core.common

/**
 * Abstraction exposed to feature modules so Settings or Privacy screens can
 * refresh active home-screen gallery widgets or request widget pinning cleanly.
 */
interface GalleryWidgetController {
    fun refreshWidgets()
    fun requestPinWidget(): Boolean
}
