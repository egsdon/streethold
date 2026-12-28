package io.streethold.contracts.workout

/**
 * What heat costs a runner. In 1,258 races every degree above about 15 °C made them 0.3 to 0.4 % slower (Mantzios et
 * al., 2022); [SHARE_PER_DEGREE] is the careful end of that, of the temperature as it feels.
 */
object Heat {
    const val COMFORTABLE_C = 15.0
    const val SHARE_PER_DEGREE = 0.003

    /** Beyond this it isn't about pace any more. */
    const val MOST = 0.06

    /** From here on it is worth running slower on purpose: about 2 %. */
    const val HOT_C = 22.0

    /** How much slower the same effort is, as a part of the pace: 0.03 is 3 %. */
    fun slower(feelsC: Double): Double = ((feelsC - COMFORTABLE_C) * SHARE_PER_DEGREE).coerceIn(0.0, MOST)
}
