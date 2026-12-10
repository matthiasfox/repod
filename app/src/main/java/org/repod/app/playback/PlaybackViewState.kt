package org.repod.app.playback

import org.repod.app.library.AudioCollection

data class PlaybackViewState(
    val collection: AudioCollection,
    val trackIndex: Int = 0,
    val positionSeconds: Int = 0,
    val isPlaying: Boolean = false,
) {
    val collectionId get() = collection.id
    val track get() = collection.tracks[trackIndex]
}
