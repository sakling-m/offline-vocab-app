package com.personal.offlinevocab.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowNetworkInfo

/**
 * A12：[AndroidNetworkStatusProvider] Robolectric 测试（只读网络能力状态，不发起网络请求）。
 * 覆盖：无活动网络/无 INTERNET 能力 → 离线；有 INTERNET 能力 → 在线；observeOnline 发射当前状态。
 */
@RunWith(RobolectricTestRunner::class)
@Suppress("DEPRECATION")
class AndroidNetworkStatusProviderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun connectivityManager(): ConnectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private fun setOffline() {
        val shadow = Shadows.shadowOf(connectivityManager())
        shadow.setDefaultNetworkActive(false)
        shadow.setActiveNetworkInfo(null)
    }

    private fun setOnline(withInternetCapability: Boolean) {
        val manager = connectivityManager()
        val shadow = Shadows.shadowOf(manager)
        val info = ShadowNetworkInfo.newInstance(
            NetworkInfo.DetailedState.CONNECTED,
            ConnectivityManager.TYPE_WIFI,
            0,
            true,
            NetworkInfo.State.CONNECTED,
        )
        shadow.setActiveNetworkInfo(info)
        shadow.setDefaultNetworkActive(true)
        val network = manager.activeNetwork
        assertNotNull(network)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        if (withInternetCapability) {
            Shadows.shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        shadow.setNetworkCapabilities(network, capabilities)
    }

    @Test
    fun isOnline_reflectsActiveNetworkInternetCapability() {
        val provider = AndroidNetworkStatusProvider(context)
        setOffline()
        assertFalse(provider.isOnline())
        setOnline(withInternetCapability = false)
        assertFalse(provider.isOnline())
        setOnline(withInternetCapability = true)
        assertTrue(provider.isOnline())
        setOffline()
        assertFalse(provider.isOnline())
    }

    @Test
    fun observeOnline_emitsCurrentStateOfflineAndOnline() = runBlocking {
        val provider = AndroidNetworkStatusProvider(context)
        setOffline()
        val offline = withTimeout(3_000) { provider.observeOnline().first() }
        assertFalse(offline)
        setOnline(withInternetCapability = true)
        val online = withTimeout(3_000) { provider.observeOnline().first() }
        assertTrue(online)
    }
}
