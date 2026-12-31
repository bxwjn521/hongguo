package com.xiaobu.hongguo.tv

import android.content.Context
import com.hongguotv.core.ContentRepository
import com.hongguotv.core.PlaybackDeviceSession

/** TV 直连红果官方接口的内容仓库（不再依赖 NAS 提供目录、详情与播放流）。 */
object TvCore {
    lateinit var repository: ContentRepository
        private set

    fun init(context: Context) {
        if (::repository.isInitialized) return
        val appContext = context.applicationContext
        ContentRepository.deviceStore = PreferencesPlayerDeviceStore(
            appContext.getSharedPreferences("hongguo_tv_device", Context.MODE_PRIVATE)
        )
        CodecCapabilities.init(appContext)
        repository = ContentRepository(playbackSession = PlaybackDeviceSession.shared)
    }
}
