package com.videoshell.app.core.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParser
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.io.ByteArrayInputStream
import java.io.InputStream

@OptIn(UnstableApi::class)
class AdFilteringHlsParserFactory(
    private val enabled: Boolean,
    private val onSegmentsRemoved: (Int) -> Unit = {}
) : HlsPlaylistParserFactory {

    override fun createPlaylistParser(): ParsingLoadable.Parser<HlsPlaylist> =
        FilteringParser(HlsPlaylistParser())

    override fun createPlaylistParser(
        multivariantPlaylist: HlsMultivariantPlaylist,
        previousMediaPlaylist: HlsMediaPlaylist?
    ): ParsingLoadable.Parser<HlsPlaylist> =
        FilteringParser(HlsPlaylistParser(multivariantPlaylist, previousMediaPlaylist))

    private inner class FilteringParser(
        private val delegate: ParsingLoadable.Parser<HlsPlaylist>
    ) : ParsingLoadable.Parser<HlsPlaylist> {
        override fun parse(uri: Uri, inputStream: InputStream): HlsPlaylist {
            if (!enabled) return delegate.parse(uri, inputStream)
            val raw = inputStream.bufferedReader(Charsets.UTF_8).readText()
            val cleaned = M3u8AdCleaner.cleanMediaPlaylist(uri, raw)
            if (cleaned.removedSegments > 0) {
                onSegmentsRemoved(cleaned.removedSegments)
            }
            return delegate.parse(uri, ByteArrayInputStream(cleaned.cleanedText.toByteArray(Charsets.UTF_8)))
        }
    }
}
