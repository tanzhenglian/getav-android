package io.github.tanzhenglian.getav.android.cast

import io.github.tanzhenglian.getav.android.web.FilmSource
import java.io.File

/**
 * 局域网内发现的 DLNA / UPnP 媒体渲染器设备（如小米电视及主流智能电视）。
 */
data class DlnaDevice(
    val udn: String,
    val friendlyName: String,
    val manufacturer: String,
    val modelName: String,
    val host: String,
    val locationUrl: String,
    val avTransportControlUrl: String,
    val renderingControlUrl: String?
) {
    val stableId: String
        get() = udn.ifBlank { avTransportControlUrl }

    val subtitleLabel: String
        get() = listOf(manufacturer, modelName)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(friendlyName.trim(), ignoreCase = true) }
            .distinct()
            .joinToString(" · ")
            .ifBlank { host }
}

enum class CastTransportState {
    CONNECTING,
    PLAYING,
    PAUSED,
    BUFFERING,
    STOPPED,
    ERROR
}

sealed class CastMediaSource {
    abstract val filmId: String
    abstract val title: String
    abstract val qualityLabel: String?

    data class OfflineDirectory(
        override val filmId: String,
        override val title: String,
        val movieDir: File,
        val hasSubtitle: Boolean,
        override val qualityLabel: String
    ) : CastMediaSource()

    data class OnlineStream(
        override val filmId: String,
        override val title: String,
        val filmSource: FilmSource,
        val preferredPlaylistUrl: String? = null,
        override val qualityLabel: String? = null,
        val preloadedSubtitleBytes: ByteArray? = null,
        val subtitleUrl: String? = null
    ) : CastMediaSource()
}

data class TvCastState(
    val scanning: Boolean = false,
    val devices: List<DlnaDevice> = emptyList(),
    val connectedDevice: DlnaDevice? = null,
    val activeFilmId: String? = null,
    val activeTitle: String? = null,
    val activeQualityLabel: String? = null,
    val transportState: CastTransportState = CastTransportState.STOPPED,
    val positionSeconds: Double = 0.0,
    val durationSeconds: Double = 0.0,
    val volume: Int? = null,
    val errorMessage: String? = null
) {
    val isCasting: Boolean
        get() = connectedDevice != null
}
