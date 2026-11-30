package com.github.libretube.util

import com.github.libretube.obj.PreferenceItem
import kotlinx.serialization.json.*

/** Only known user settings are imported; internal migration keys are excluded. */
object PreferenceBackupPolicy {
    enum class Kind { STRING, BOOLEAN, INT, LONG, STRINGSET }
    private val kinds = mapOf(
        "accent_color" to Kind.STRING,
        "audio_auto_rewind" to Kind.INT,
        "audio_group_filter" to Kind.STRING,
        "audio_offline_only" to Kind.BOOLEAN,
        "audio_show_artwork" to Kind.BOOLEAN,
        "autoplay" to Kind.BOOLEAN,
        "data_saver_mode_key" to Kind.STRING,
        "filter_feed" to Kind.STRINGSET,
        "filter_history_status" to Kind.INT,
        "grid" to Kind.STRING,
        "grid_landscape" to Kind.STRING,
        "hide_watched_from_feed" to Kind.BOOLEAN,
        "home_tab_content" to Kind.STRINGSET,
        "icon_change" to Kind.STRING,
        "include_timestamp_in_filename" to Kind.BOOLEAN,
        "language" to Kind.STRING,
        "last_refreshed_feed_time" to Kind.LONG,
        "last_watched_feed_time" to Kind.LONG,
        "library_bookmark_sort" to Kind.STRING,
        "library_pins_0" to Kind.STRING,
        "library_pins_1" to Kind.STRING,
        "library_playlist_sort" to Kind.STRING,
        "library_tab" to Kind.STRING,
        "local_return_youtube_dislikes" to Kind.BOOLEAN,
        "navbar_items" to Kind.STRING,
        "orientation" to Kind.STRING,
        "play_automatically" to Kind.BOOLEAN,
        "playback_speed" to Kind.STRING,
        "player_audio_quality" to Kind.STRING,
        "player_audio_quality_mobile" to Kind.STRING,
        "player_swipe_controls" to Kind.BOOLEAN,
        "playlist_sort_order" to Kind.INT,
        "playlists_order" to Kind.STRING,
        "pure_theme" to Kind.BOOLEAN,
        "region" to Kind.STRING,
        "repeat_mode" to Kind.INT,
        "search_history_toggle" to Kind.BOOLEAN,
        "seek_increment" to Kind.STRING,
        "selected_channel_group_key" to Kind.STRING,
        "selected_download_sort_type" to Kind.INT,
        "share_with_time_code" to Kind.BOOLEAN,
        "show_upcoming_in_feed" to Kind.BOOLEAN,
        "skip_silence" to Kind.BOOLEAN,
        "sort_oder_feed" to Kind.INT,
        "start_fragment" to Kind.INT,
        "theme_toggle" to Kind.STRING,
        "trending_category" to Kind.STRING,
        "watch_history_toggle" to Kind.BOOLEAN,
        "watch_positions" to Kind.STRING
    )
    fun validate(items: List<PreferenceItem>): Map<String, Any> {
        require(items.size <= 500) { "Too many settings" }
        val result = linkedMapOf<String, Any>()
        for ((key, json) in items) {
            val kind = kinds[key] ?: continue
            require(key !in result) { "Duplicate setting: $key" }
            val value: Any? = when (kind) {
                Kind.STRING -> json.takeIf { it.isString && it.content.length <= 16000 }?.content
                Kind.BOOLEAN -> json.takeUnless { it.isString }?.booleanOrNull
                Kind.INT -> json.takeUnless { it.isString }?.intOrNull
                Kind.LONG -> json.takeUnless { it.isString }?.longOrNull
                Kind.STRINGSET -> json.takeIf { it.isString && it.content.length <= 16000 }?.content?.split(',')?.toSet()
            }
            require(value != null) { "Invalid setting type: $key" }
            when (key) {
                "playback_speed" -> require((value as String).toFloatOrNull()?.let { it.isFinite() && it in 0.25f..3f } == true)
                "seek_increment" -> require((value as String).toFloatOrNull()?.let { it.isFinite() && it in 1f..600f } == true)
                "grid", "grid_landscape" -> require((value as String).toIntOrNull() in 1..12)
                "repeat_mode" -> require(value as Int in 0..2)
                "playlist_sort_order" -> require(value as Int in 0..7)
                "audio_auto_rewind" -> require(value as Int in 0..10)
                "library_tab" -> require(value in setOf("0", "1"))
                "library_playlist_sort", "library_bookmark_sort" -> require(value in setOf("0", "1", "2"))
                "start_fragment" -> require(value as Int in 0..2 || value == Int.MAX_VALUE)
            }
            result[key!!] = value
        }
        return result
    }
}
