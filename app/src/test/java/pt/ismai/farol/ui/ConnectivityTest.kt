package pt.ismai.farol.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import pt.ismai.farol.util.Connectivity

/** Robolectric gives a fake ConnectivityManager whose active network can be described by the test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConnectivityTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun typeOf(transport: Int): String {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addTransportType(transport)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, capabilities)
        return Connectivity(context).connectionType().name
    }

    @Test fun ethernet_isRecognised() = assertEquals("ETHERNET", typeOf(NetworkCapabilities.TRANSPORT_ETHERNET))

    @Test fun wifi_isRecognised() = assertEquals("WIFI", typeOf(NetworkCapabilities.TRANSPORT_WIFI))

    @Test fun mobileData_isRecognised() = assertEquals("MOBILE", typeOf(NetworkCapabilities.TRANSPORT_CELLULAR))
}
