package com.vistaar.tv

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Remaining displacement for a damped spring with stiffness 420, damping 32 and mass 0.8. */
internal fun tabSpringRemaining(seconds: Double): Double {
    val mass = .8; val stiffness = 420.0; val damping = 32.0
    val decay = damping / (2 * mass)
    val omega = sqrt(stiffness / mass - decay * decay)
    val t = seconds.coerceAtLeast(0.0)
    return exp(-decay * t) * (cos(omega * t) + decay / omega * sin(omega * t))
}
