package com.xiaobu.hongguo.tv

import android.os.Handler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.BandwidthMeter
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicLong

/**
 * 包装默认带宽估计器，同时按真实收到的网络字节数统计实际下载速度，
 * 避免直接显示 ExoPlayer 带宽估计值在分片突发下载时出现虚高。
 */
@UnstableApi
class TrackingBandwidthMeter(
    private val delegate: BandwidthMeter
) : BandwidthMeter, TransferListener {
    private val receivedBytes = AtomicLong(0L)

    val totalBytesReceived: Long
        get() = receivedBytes.get()

    override fun getBitrateEstimate(): Long = delegate.bitrateEstimate

    override fun getTransferListener(): TransferListener = this

    override fun addEventListener(handler: Handler, listener: BandwidthMeter.EventListener) {
        delegate.addEventListener(handler, listener)
    }

    override fun removeEventListener(listener: BandwidthMeter.EventListener) {
        delegate.removeEventListener(listener)
    }

    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        delegate.transferListener?.onTransferInitializing(source, dataSpec, isNetwork)
    }

    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        delegate.transferListener?.onTransferStart(source, dataSpec, isNetwork)
    }

    override fun onBytesTransferred(
        source: DataSource,
        dataSpec: DataSpec,
        isNetwork: Boolean,
        bytesTransferred: Int
    ) {
        if (isNetwork && bytesTransferred > 0) {
            receivedBytes.addAndGet(bytesTransferred.toLong())
        }
        delegate.transferListener?.onBytesTransferred(source, dataSpec, isNetwork, bytesTransferred)
    }

    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
        delegate.transferListener?.onTransferEnd(source, dataSpec, isNetwork)
    }
}


@Composable
fun rememberNetworkSpeedMb(bandwidthMeter: BandwidthMeter?): Double {
    var netSpeedMb by remember { mutableStateOf(0.0) }
    LaunchedEffect(bandwidthMeter) {
        val tracker = bandwidthMeter as? TrackingBandwidthMeter
        val samples = ArrayDeque<Pair<Long, Long>>()
        while (isActive) {
            if (tracker != null) {
                val nowNs = System.nanoTime()
                val bytes = tracker.totalBytesReceived
                samples.addLast(nowNs to bytes)
                while (samples.size > 2 && nowNs - samples.first().first > 3_000_000_000L) {
                    samples.removeFirst()
                }
                if (samples.size >= 2) {
                    val (startNs, startBytes) = samples.first()
                    val elapsedSec = (nowNs - startNs) / 1_000_000_000.0
                    val deltaBytes = (bytes - startBytes).coerceAtLeast(0L)
                    netSpeedMb = if (elapsedSec > 0.5) {
                        deltaBytes / elapsedSec / 1024.0 / 1024.0
                    } else {
                        0.0
                    }
                } else {
                    netSpeedMb = 0.0
                }
            } else {
                val bits = runCatching { bandwidthMeter?.bitrateEstimate ?: 0L }.getOrDefault(0L)
                netSpeedMb = if (bits > 0L) bits / 8.0 / 1024.0 / 1024.0 else 0.0
            }
            delay(500)
        }
    }
    return netSpeedMb
}
