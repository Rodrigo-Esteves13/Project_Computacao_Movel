package pt.ismai.farol.domain

/** CVE identifiers and the CVSS severity bands. */
object CveNames {
    private val ID = Regex("^CVE-[0-9]{4}-[0-9]{4,}$")

    /** Only a well-formed identifier goes into a web address. */
    fun isValid(id: String): Boolean = ID.matches(id)

    /** Newest first: by year, then by number. */
    fun newestFirst(ids: List<String>): List<String> = ids.distinct().sortedWith(
        compareByDescending<String> { part(it, 1) }.thenByDescending { part(it, 2) },
    )

    private fun part(id: String, index: Int): Long = id.split('-').getOrNull(index)?.toLongOrNull() ?: 0

    /** CVSS v3 and v4 share the bands; v2 has no "critical": from 7.0 up it is "high". */
    fun severity(score: Double, cvssVersion: Int): Severity = when {
        score >= 9.0 && cvssVersion >= 3 -> Severity.CRITICAL
        score >= 7.0 -> Severity.HIGH
        score >= 4.0 -> Severity.MEDIUM
        score > 0.0 -> Severity.LOW
        else -> Severity.NONE
    }

    enum class Severity { NONE, LOW, MEDIUM, HIGH, CRITICAL }
}
