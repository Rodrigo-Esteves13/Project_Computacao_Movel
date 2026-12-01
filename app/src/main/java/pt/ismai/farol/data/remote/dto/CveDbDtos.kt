package pt.ismai.farol.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * CVEDB (Shodan) response. [cvssV3] is preferred; without it, [cvss] is the score of the version
 * [cvssVersion] (2.0 for old entries, 4.0 for some new ones).
 */
data class CveDbResponse(
    val summary: String? = null,
    val cvss: Double? = null,
    @SerializedName("cvss_version") val cvssVersion: Double? = null,
    @SerializedName("cvss_v3") val cvssV3: Double? = null,
)
