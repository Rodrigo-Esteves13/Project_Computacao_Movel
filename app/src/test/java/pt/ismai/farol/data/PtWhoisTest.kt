package pt.ismai.farol.data

import java.net.ServerSocket
import java.time.LocalDate
import kotlin.concurrent.thread
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.ismai.farol.data.remote.PtRegistration
import pt.ismai.farol.data.remote.PtWhoisClient
import pt.ismai.farol.data.remote.parsePtWhois

class PtWhoisTest {
    // The shape of a real answer, with invented owner data.
    private val answer = """Domain: example.pt
Domain Status: Registered
Creation Date: 30/10/2002 00:00:00
Expiration Date: 02/11/2027 23:59:00
Owner Name: Somebody
"""

    private val dates = PtRegistration(LocalDate.of(2002, 10, 30), LocalDate.of(2027, 11, 2))

    @Test fun readsTheTwoDates() = assertEquals(dates, parsePtWhois(answer))

    @Test fun expiryIsOptional() =
        assertNull(parsePtWhois("Creation Date: 30/10/2002 00:00:00")!!.expires)

    @Test fun noMatchOrBadDateIsNull() {
        assertNull(parsePtWhois("zz.pt - No Match"))
        assertNull(parsePtWhois("Creation Date: 99/99/2002"))
    }

    /** A local server stands in for the registry. */
    @Test fun clientSendsTheDomainAndParsesTheAnswer() = runTest {
        ServerSocket(0).use { server ->
            var received = ""
            val worker = thread {
                server.accept().use { socket ->
                    received = socket.getInputStream().bufferedReader().readLine()
                    socket.getOutputStream().write(answer.toByteArray())
                }
            }
            val client = PtWhoisClient({ 5 }, "127.0.0.1", server.localPort)
            assertEquals(dates, client.lookup("example.pt"))
            worker.join()
            assertEquals("example.pt", received)
        }
    }

    @Test fun aNameWithALineBreakIsNeverSent() = runTest {
        // Port 1 has no server: reaching the network would throw.
        assertNull(PtWhoisClient({ 1 }, "127.0.0.1", 1).lookup("a.pt\r\nsecond"))
    }

    @Test fun aServerThatNeverAnswersIsGivenUpOn() = runTest {
        // The connection is accepted by the system, but nothing is ever sent back.
        ServerSocket(0).use { server ->
            assertNull(runCatching { PtWhoisClient({ 1 }, "127.0.0.1", server.localPort).lookup("a.pt") }.getOrNull())
        }
    }
}
