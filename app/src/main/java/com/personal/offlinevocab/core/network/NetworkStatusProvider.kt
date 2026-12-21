package com.personal.offlinevocab.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * 网络可用性提供者（A12；界面据此在断网时自动隐藏在线入口）。
 * 只读取系统网络能力（INTERNET）状态，不发起任何网络请求。
 */
interface NetworkStatusProvider {
    /** 当前是否有可用网络连接。 */
    fun isOnline(): Boolean

    /** 观察网络可用性变化；至少发射一次当前状态。 */
    fun observeOnline(): Flow<Boolean>
}

/**
 * Android 实现：基于已批准的 `ACCESS_NETWORK_STATE` 权限读取 [ConnectivityManager] 活动网络能力。
 * - 权限缺失（SecurityException）或系统服务不可用时不崩溃，按离线处理（隐藏在线入口）；
 * - [observeOnline] 注册默认网络回调，回调异常时降级为单次 [isOnline] 结果。
 */
class AndroidNetworkStatusProvider(context: Context) : NetworkStatusProvider {

    private val appContext: Context = context.applicationContext

    private fun connectivityManager(): ConnectivityManager? = try {
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    } catch (e: Exception) {
        null
    }

    override fun isOnline(): Boolean {
        return try {
            val manager = connectivityManager() ?: return false
            val activeNetwork = manager.activeNetwork ?: return false
            val capabilities = manager.getNetworkCapabilities(activeNetwork) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: SecurityException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    override fun observeOnline(): Flow<Boolean> = callbackFlow {
        val manager = connectivityManager()
        if (manager == null) {
            trySend(false)
            awaitClose { }
            return@callbackFlow
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(isOnline())
            }

            override fun onLost(network: Network) {
                trySend(isOnline())
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                trySend(isOnline())
            }
        }
        var registered = false
        try {
            manager.registerDefaultNetworkCallback(callback)
            registered = true
        } catch (e: SecurityException) {
            // 缺少 ACCESS_NETWORK_STATE 权限：退化为单次查询结果。
        } catch (e: Exception) {
            // 平台回调注册失败：退化为单次查询结果。
        }
        trySend(isOnline())
        awaitClose {
            if (registered) {
                try {
                    manager.unregisterNetworkCallback(callback)
                } catch (ignored: Exception) {
                    // 忽略注销回调时的平台异常
                }
            }
        }
    }.distinctUntilChanged().catch { emit(isOnline()) }
}
