package com.personal.offlinevocab.feature.lookup.online

import android.content.Context
import com.personal.offlinevocab.core.network.AndroidNetworkStatusProvider
import com.personal.offlinevocab.core.network.FreeDictionaryApiResponseParser
import com.personal.offlinevocab.core.network.NetworkStatusProvider
import com.personal.offlinevocab.core.network.OnlineHttpTransport
import com.personal.offlinevocab.core.network.OnlineLookupConfig
import com.personal.offlinevocab.core.network.OnlineLookupDataSource
import com.personal.offlinevocab.core.network.OnlineLookupDataSourceFactory
import com.personal.offlinevocab.core.network.OnlineLookupResponseParser

/**
 * A12 在线查词依赖集合（A15 在 `AppContainer` 创建一次并传给 `LookupRoute` / `LookupEntryDependencies`）。
 *
 * - [createDefault]：Free Dictionary API 适配器配置但 **默认禁用**（`isAvailable = false`，不发任何网络请求，
 *   界面隐藏在线入口）；因公开接口服务条款未完全核实，按 A12 停止条件保持默认禁用；
 * - [create]：主控确认条款/署名（如关于页写明 Free Dictionary API / Wiktionary CC BY-SA 3.0）后，
 *   传入 `OnlineLookupConfig.freeDictionaryApi(enabled = true)` 或自定义 HTTPS 端点模板即可启用真实在线查询；
 * - 测试/调试可传入自定义 [OnlineLookupDataSource] 替身（直接构造 [OnlineLookupDependencies]）。
 */
class OnlineLookupDependencies(
    val dataSource: OnlineLookupDataSource,
    val networkStatusProvider: NetworkStatusProvider,
    val config: OnlineLookupConfig? = null,
) {
    companion object {
        fun createDefault(context: Context): OnlineLookupDependencies = OnlineLookupDependencies(
            dataSource = OnlineLookupDataSourceFactory.createDefault(),
            networkStatusProvider = AndroidNetworkStatusProvider(context),
            config = OnlineLookupConfig.freeDictionaryApiDefault(),
        )

        fun create(
            context: Context,
            config: OnlineLookupConfig,
            transport: OnlineHttpTransport? = null,
            parser: OnlineLookupResponseParser = FreeDictionaryApiResponseParser,
        ): OnlineLookupDependencies = OnlineLookupDependencies(
            dataSource = OnlineLookupDataSourceFactory.create(config, transport, parser),
            networkStatusProvider = AndroidNetworkStatusProvider(context),
            config = config,
        )
    }
}
