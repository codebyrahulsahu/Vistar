package com.vistaar.tv

/** Hysteresis prevents diagonal movement from repeatedly opening/closing the player. */
internal fun isPhysicalPortrait(degrees: Int) = degrees in 0..30 || degrees in 330..359
internal fun isPhysicalLandscape(degrees: Int) = degrees in 60..120 || degrees in 240..300
