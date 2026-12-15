package pt.ismai.farol.domain

import pt.ismai.farol.domain.model.CheckId

/**
 * The score parameters a user may change. Weights are percentages with one decimal place, kept in
 * tenths (217 = 21.7%) so that they add up to exactly 100%. Caps are the highest score allowed when
 * a critical result shows up (a whole number, like the score; 100 means "no cap").
 *
 * The values in [ScoreWeights] stay the Farol recommendation: with the recommended weights the score
 * is computed exactly as before (see [ScoreCalculator]).
 */
data class ScoreSettings(
    val certificate: Int,
    val age: Int,
    val headers: Int,
    val email: Int,
    val exposure: Int,
    val reputation: Int,
    val capCertificate: Int = ScoreWeights.CAP_CERTIFICATE_FAIL,
    val capExposure: Int = ScoreWeights.CAP_EXPOSURE_FAIL,
    val capReputation: Int = ScoreWeights.CAP_REPUTATION_FAIL,
    val capRedirect: Int = ScoreWeights.CAP_REDIRECT_ELSEWHERE,
) {
    /** Weights in the order of [WEIGHT_IDS]. */
    val weights: List<Int> get() = listOf(certificate, age, headers, email, exposure, reputation)

    /** Caps in the order of [CAP_IDS]. */
    val caps: List<Int> get() = listOf(capCertificate, capExposure, capReputation, capRedirect)

    val total: Int get() = weights.sum()

    /** Only valid settings can be saved or used. */
    val isValid: Boolean get() = total == TOTAL && weights.all { it in 0..TOTAL } && caps.all { it in 0..MAX_CAP }

    val hasRecommendedWeights: Boolean get() = weights == RECOMMENDED.weights

    /** Weight of the check [id], or null if the check never counts. */
    fun weight(id: String): Int? = WEIGHT_IDS.indexOf(id).takeIf { it >= 0 }?.let { weights[it] }

    /** Cap of the check [id], or null if the check never caps. */
    fun cap(id: String): Int? = CAP_IDS.indexOf(id).takeIf { it >= 0 }?.let { caps[it] }

    fun withWeight(id: String, value: Int): ScoreSettings {
        val w = weights.toMutableList()
        val i = WEIGHT_IDS.indexOf(id)
        if (i < 0) return this
        w[i] = value.coerceIn(0, TOTAL)
        return withWeights(w)
    }

    fun withCap(id: String, value: Int): ScoreSettings {
        val v = value.coerceIn(0, MAX_CAP)
        return when (id) {
            CheckId.CERTIFICATE -> copy(capCertificate = v)
            CheckId.EXPOSURE -> copy(capExposure = v)
            CheckId.REPUTATION -> copy(capReputation = v)
            CheckId.REDIRECT -> copy(capRedirect = v)
            else -> this
        }
    }

    /**
     * Makes the weights add up to 100% without moving [keep] (the slider the user just set): the
     * others share what is left in proportion to their current values, or equally if all are zero.
     */
    fun rebalanced(keep: String? = null): ScoreSettings {
        val kept = WEIGHT_IDS.indexOf(keep)
        val others = weights.indices.filter { it != kept }
        val rest = TOTAL - if (kept >= 0) weights[kept] else 0
        val sum = others.sumOf { weights[it] }
        val shares = others.map { if (sum == 0) rest.toDouble() / others.size else weights[it].toDouble() * rest / sum }
        val result = weights.toMutableList()
        others.forEachIndexed { n, i -> result[i] = shares[n].toInt() }
        // Largest remainder: the points lost by rounding down go to the biggest fractions.
        val missing = rest - others.sumOf { result[it] }
        others.indices.sortedByDescending { shares[it] - shares[it].toInt() }
            .take(missing)
            .forEach { result[others[it]]++ }
        return withWeights(result)
    }

    /** "w,w,w,w,w,w,c,c,c,c": the form kept on the device, in the account and in each analysis. */
    fun encode(): String = (weights.map(::format) + caps).joinToString(SEPARATOR)

    private fun withWeights(w: List<Int>) =
        copy(certificate = w[0], age = w[1], headers = w[2], email = w[3], exposure = w[4], reputation = w[5])

    companion object {
        /** 100%, in tenths. */
        const val TOTAL = 1000
        const val MAX_CAP = 100
        private const val SEPARATOR = ","

        val WEIGHT_IDS = listOf(
            CheckId.CERTIFICATE, CheckId.AGE, CheckId.HEADERS, CheckId.EMAIL, CheckId.EXPOSURE,
            CheckId.REPUTATION,
        )
        val CAP_IDS = listOf(CheckId.CERTIFICATE, CheckId.EXPOSURE, CheckId.REPUTATION, CheckId.REDIRECT)

        /**
         * The [ScoreWeights] points as percentages. While these are selected the score is computed
         * from the exact points; certificate shows 21.8 (not 21.7) so that the total is 100.0.
         */
        val RECOMMENDED = ScoreSettings(218, 174, 174, 174, 130, 130)

        /** For a security professional: threat intelligence and exposed services weigh more. */
        val TECHNICAL = ScoreSettings(200, 100, 100, 100, 200, 300)

        /** For an everyday user: the certificate is what matters most. */
        val SIMPLE = ScoreSettings(450, 150, 50, 50, 100, 200)

        private val WEIGHT_TEXT = Regex("([0-9]{1,3})(?:\\.([0-9]))?")

        /** Tenths as text with one decimal place: 217 is "21.7". */
        fun format(tenths: Int): String = "${tenths / 10}.${tenths % 10}"

        /** "21.7" or "21,7" or "21" as tenths; null with more decimals or anything else. */
        fun parse(text: String): Int? {
            val m = WEIGHT_TEXT.matchEntire(text.trim().replace(',', '.').removeSuffix(".")) ?: return null
            return m.groupValues[1].toInt() * 10 + (m.groupValues[2].toIntOrNull() ?: 0)
        }

        /** Null for a missing, malformed or invalid text: the recommendation then applies. */
        fun decode(text: String?): ScoreSettings? {
            val parts = text?.split(SEPARATOR) ?: return null
            if (parts.size != WEIGHT_IDS.size + CAP_IDS.size) return null
            val n = parts.mapIndexed { i, part ->
                (if (i < WEIGHT_IDS.size) parse(part) else part.toIntOrNull()) ?: return null
            }
            return ScoreSettings(n[0], n[1], n[2], n[3], n[4], n[5], n[6], n[7], n[8], n[9]).takeIf { it.isValid }
        }
    }
}
