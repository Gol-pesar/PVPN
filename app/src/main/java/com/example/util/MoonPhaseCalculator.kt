package com.example.util

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Astronomical lunar phase snapshot calculated for a specific instant using
 * Jean Meeus's lunar illumination algorithm (Astronomical Algorithms, Ch. 48).
 *
 * @property cycleFraction Normalized synodic cycle in [0f, 1f):
 *   0.00 = New Moon, 0.25 = First Quarter, 0.50 = Full Moon, 0.75 = Last Quarter.
 * @property illumination Illuminated fraction of the lunar disc in [0f, 1f].
 * @property isWaxing True from New Moon -> Full Moon (right side lit in Northern Hemisphere),
 *   false from Full Moon -> New Moon (left side lit in Northern Hemisphere).
 * @property ageDays Lunar age in days within the 29.53-day synodic month.
 */
data class MoonPhaseInfo(
    val cycleFraction: Float,
    val illumination: Float,
    val isWaxing: Boolean,
    val ageDays: Float
)

object MoonPhaseCalculator {

    const val SYNODIC_MONTH_DAYS = 29.530588853

    /**
     * Calculates the real astronomical Moon phase in the sky for [epochMillis] (UTC).
     */
    fun calculate(epochMillis: Long = System.currentTimeMillis()): MoonPhaseInfo {
        val jd = (epochMillis.toDouble() / 86_400_000.0) + 2440587.5
        val t = (jd - 2451545.0) / 36525.0
        val t2 = t * t
        val t3 = t2 * t

        // Mean elongation of the Moon from the Sun (degrees)
        val dDeg = 297.8501921 + 445267.1114034 * t - 0.0018819 * t2 + t3 / 545868.0
        // Sun's mean anomaly (degrees)
        val mDeg = 357.5291092 + 35999.0502909 * t - 0.0001536 * t2
        // Moon's mean anomaly (degrees)
        val mpDeg = 134.9633964 + 477198.8675055 * t + 0.0087414 * t2

        val dRad = degToRad(dDeg)
        val mRad = degToRad(mDeg)
        val mpRad = degToRad(mpDeg)

        // True phase elongation including major elliptical orbit perturbations
        val trueElongationDeg = normalizeDeg(
            dDeg +
                6.289 * sin(mpRad) -
                2.100 * sin(mRad) +
                1.274 * sin(2.0 * dRad - mpRad) +
                0.658 * sin(2.0 * dRad) +
                0.214 * sin(2.0 * mpRad) +
                0.110 * sin(dRad)
        )

        val trueElongRad = degToRad(trueElongationDeg)
        val illumination = ((1.0 - cos(trueElongRad)) * 0.5).coerceIn(0.0, 1.0)
        val cycleFraction = (trueElongationDeg / 360.0).coerceIn(0.0, 0.999999)
        val isWaxing = trueElongationDeg < 180.0
        val ageDays = cycleFraction * SYNODIC_MONTH_DAYS

        return MoonPhaseInfo(
            cycleFraction = cycleFraction.toFloat(),
            illumination = illumination.toFloat(),
            isWaxing = isWaxing,
            ageDays = ageDays.toFloat()
        )
    }

    private fun normalizeDeg(deg: Double): Double {
        val m = deg % 360.0
        return if (m < 0.0) m + 360.0 else m
    }

    private fun degToRad(deg: Double): Double = deg * (PI / 180.0)
}
