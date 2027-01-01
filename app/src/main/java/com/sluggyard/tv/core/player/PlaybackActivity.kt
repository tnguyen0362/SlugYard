package com.sluggyard.tv.core.player

/** True while the player is on screen, so periodic background work can wait. */
object PlaybackActivity {
    @Volatile
    var playing: Boolean = false
}
