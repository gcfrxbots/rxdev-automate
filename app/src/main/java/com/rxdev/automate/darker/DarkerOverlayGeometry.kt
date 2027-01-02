package com.rxdev.automate.darker

/**
 * Pure geometry check detecting when Android/HyperOS pushes an overlay below the status bar
 * or clips its height/width away from full physical display bounds.
 */
object DarkerOverlayGeometry {
    fun needsReattach(
        locX: Int,
        locY: Int,
        viewWidth: Int,
        viewHeight: Int,
        fullWidth: Int,
        fullHeight: Int,
    ): Boolean {
        if (fullWidth <= 0 || fullHeight <= 0) return false
        return locX != 0 || locY != 0 || viewWidth < fullWidth || viewHeight < fullHeight
    }
}
