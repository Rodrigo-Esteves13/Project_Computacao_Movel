package pt.ismai.farol.data.remote

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The two dates Farol needs from the .PT registry. Nothing else of the answer is kept. */
data class PtRegistration(val created: LocalDate, val expires: LocalDate?)

/** Registration dates of .pt domains, which have no RDAP service. */
fun interface PtWhois {
    /** Null if the registry has no such domain or its answer has no creation date. */
    suspend fun lookup(domain: String): PtRegistration?
}

private val DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val CREATED = Regex("""^Creation Date:\s*(\d{2}/\d{2}/\d{4})""", RegexOption.MULTILINE)
private val EXPIRES = Regex("""^Expiration Date:\s*(\d{2}/\d{2}/\d{4})""", RegexOption.MULTILINE)

/** Reads only the dates: the answer also carries owner names and addresses, which are discarded. */
fun parsePtWhois(answer: String): PtRegistration? {
    val created = dateIn(answer, CREATED) ?: return null
    return PtRegistration(created, dateIn(answer, EXPIRES))
}

private fun dateIn(answer: String, line: Regex): LocalDate? {
    val text = line.find(answer)?.groupValues?.get(1) ?: return null
    return try {
        LocalDate.parse(text, DATE)
    } catch (e: DateTimeParseException) {
        null
    }
}

/**
 * WHOIS (port 43) client of the official .PT registry: one line with the domain, one text answer.
 * The protocol has no encryption, so only the domain being analyzed is ever sent.
 */
class PtWhoisClient(
    private val timeoutSeconds: () -> Int,
    private val host: String = HOST,
    private val port: Int = PORT,
) : PtWhois {
    override suspend fun lookup(domain: String): PtRegistration? {
        // A line break in the name would start a second command: only host name characters pass.
        if (!HOST_NAME.matches(domain)) return null
        // A blocking socket read ignores cancellation: closing the socket is what ends it.
        val socket = Socket()
        // The name resolution inside connect() cannot be interrupted, so the answer is not a child of
        // this call: the limit on the whole lookup holds even while it is still blocked.
        val answer = CoroutineScope(SupervisorJob() + Dispatchers.IO).async { ask(socket, domain) }
        return try {
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(timeoutSeconds() * MILLIS.toLong()) { answer.await() }
            }?.let(::parsePtWhois)
        } finally {
            answer.cancel()
            socket.close()
        }
    }

    @Throws(IOException::class)
    private fun ask(socket: Socket, domain: String): String {
        val millis = timeoutSeconds() * MILLIS
        socket.connect(InetSocketAddress(host, port), millis)
        socket.soTimeout = millis
        socket.getOutputStream().apply {
            write("$domain\r\n".toByteArray(Charsets.US_ASCII))
            flush()
        }
        // Bounded read: a real answer is a few kilobytes.
        val buffer = ByteArray(MAX_ANSWER_BYTES)
        var size = 0
        val input = socket.getInputStream()
        while (size < buffer.size) {
            val read = input.read(buffer, size, buffer.size - size)
            if (read < 0) break
            size += read
        }
        return String(buffer, 0, size, Charsets.UTF_8)
    }

    private companion object {
        const val HOST = "whois.dns.pt"
        const val PORT = 43
        const val MILLIS = 1000
        const val MAX_ANSWER_BYTES = 16 * 1024
        val HOST_NAME = Regex("[A-Za-z0-9.-]{1,253}")
    }
}
