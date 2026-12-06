package com.vostrikov.sansvsplants.ui

/**
 * An axis-aligned rectangle in the game's reference pixels (y-down).
 * Used for every on-screen button so hit-testing stays in one place.
 */
class UiRect(
    var x: Float,
    var y: Float,
    var width: Float,
    var height: Float,
) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height
    val centerX: Float get() = x + width * 0.5f
    val centerY: Float get() = y + height * 0.5f

    fun contains(px: Float, py: Float): Boolean =
        px >= x && px <= x + width && py >= y && py <= y + height

    fun set(x: Float, y: Float, width: Float, height: Float) {
        this.x = x
        this.y = y
        this.width = width
        this.height = height
    }

    /** Enlarged copy used for touch targets: fingers are not cursors. */
    fun inflatedBy(amount: Float): UiRect = UiRect(x - amount, y - amount, width + amount * 2f, height + amount * 2f)
}
