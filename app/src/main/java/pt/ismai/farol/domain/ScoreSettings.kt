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
    /** The other numbers of the calculation. */
    val rules: ScoreRules = ScoreRules.DEFAULT,
) {
    /** Weights in the order of [WEIGHT_IDS]. */
    val weights: List<Int> get() = listOf(certificate, age, headers, email, exposure, reputation)

    /** Caps in the order of [CAP_IDS]. */
    val caps: List<Int> get() = listOf(capCertificate, capExposure, capReputation, capRedirect)

    val total: Int get() = weights.sum()

    /** Only valid settings can be saved or used. */
    val isValid: Boolean
        get() = total == TOTAL && weights.all { it in 0..TOTAL } && caps.all { it in 0..MAX_CAP } && rules.isValid

    /**
     * True if something here can make a site look better than Farol recommends: no limits or higher
     * ones, lower levels, or a score that rests on fewer checks.
     */
    val isMoreLenient: Boolean
        get() = !rules.limitsOn || caps.zip(RECOMMENDED.caps).any { (mine, recommended) -> mine > recommended } ||
            ScoreRule.entries.any { rule ->
                when (rule.group) {
                    RuleGroup.LIMITS -> rules[rule] > rule.default
                    RuleGroup.LEVELS -> rules[rule] < rule.default
                    else -> false
                }
            }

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

    /**
     * "w,w,w,w,w,w,c,c,c,c": the form kept on the device, in the account and in each analysis. Rules
     * other than the recommended ones follow it: ",limits,rule,rule,...,port;port" (limits is 0 or 1).
     * Without them the text is the one version 1.2 reads.
     */
    fun encode(): String {
        val base = (weights.map(::format) + caps).joinToString(SEPARATOR)
        if (rules == ScoreRules.DEFAULT) return base
        val extra = listOf(if (rules.limitsOn) 1 else 0) + rules.values
        return base + SEPARATOR + extra.joinToString(SEPARATOR) + SEPARATOR + rules.ports.sorted().joinToString(PORT_SEPARATOR)
    }

    /** Every number, valid or not, for a draft that must survive the end of the process. */
    fun toNumbers(): IntArray =
        (weights + caps + (if (rules.limitsOn) 1 else 0) + rules.values + rules.ports).toIntArray()

    private fun withWeights(w: List<Int>) =
        copy(certificate = w[0], age = w[1], headers = w[2], email = w[3], exposure = w[4], reputation = w[5])

    companion object {
        /** 100%, in tenths. */
        const val TOTAL = 1000
        const val MAX_CAP = 100
        private const val SEPARATOR = ","
        private const val PORT_SEPARATOR = ";"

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
            val base = WEIGHT_IDS.size + CAP_IDS.size
            // The rules: the limits switch, each rule and the list of ports.
            if (parts.size != base && parts.size != base + ScoreRule.entries.size + 2) return null
            val ports = parts.last().split(PORT_SEPARATOR).filter { it.isNotEmpty() }.map { it.toIntOrNull() ?: return null }
            val n = (if (parts.size == base) parts else parts.dropLast(1)).mapIndexed { i, part ->
                (if (i < WEIGHT_IDS.size) parse(part) else part.toIntOrNull()) ?: return null
            }
            if (parts.size == base) return ofNumbers(n).takeIf { it.isValid }
            if (n[base] !in 0..1) return null
            return ofNumbers(n + ports).takeIf { it.isValid }
        }

        /** Reads [toNumbers] back; without rules, the recommended ones. */
        fun ofNumbers(n: List<Int>): ScoreSettings {
            val base = WEIGHT_IDS.size + CAP_IDS.size
            val first = base + 1
            val last = first + ScoreRule.entries.size
            val rules = if (n.size < last) ScoreRules.DEFAULT else ScoreRules(n.subList(first, last), n.drop(last).toSet(), n[base] != 0)
            return ScoreSettings(n[0], n[1], n[2], n[3], n[4], n[5], n[6], n[7], n[8], n[9], rules)
        }
    }
}
