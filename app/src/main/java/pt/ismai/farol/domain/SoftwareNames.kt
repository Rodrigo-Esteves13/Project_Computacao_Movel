package pt.ismai.farol.domain

/** InternetDB names software in the CPE form "cpe:/a:vendor:product:version". */
object SoftwareNames {
    private const val PREFIX_PARTS = 2

    /** "cpe:/a:openbsd:openssh:6.6.1p1" -> "openbsd openssh 6.6.1p1". */
    fun readable(cpe: String): String =
        cpe.split(':').drop(PREFIX_PARTS).filter { it.isNotBlank() }.joinToString(" ").replace('_', ' ').ifEmpty { cpe }
}
