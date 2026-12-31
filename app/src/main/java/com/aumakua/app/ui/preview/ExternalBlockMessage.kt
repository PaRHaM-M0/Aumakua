package com.aumakua.app.ui.preview

import androidx.annotation.StringRes
import com.aumakua.app.R
import com.aumakua.app.engine.ServiceLinks

/** Map safe provider stages to actionable, honest UI copy without exposing extractor text. */
internal object ExternalBlockMessage {
    @StringRes
    fun resource(service: ServiceLinks.Service?, stage: String): Int = when {
        service == ServiceLinks.Service.YOUTUBE && stage == "youtube-verification" ->
            R.string.youtube_verification_blocked
        service == ServiceLinks.Service.SOUNDCLOUD && (stage.startsWith("soundcloud-source-quality-unavailable") ||
            stage == "soundcloud-requested-quality-unavailable") -> R.string.music_quality_unavailable
        service == ServiceLinks.Service.SOUNDCLOUD && stage in setOf(
            "soundcloud-formats-missing", "download-disabled", "external-extractor-or-access") -> R.string.music_provider_unavailable
        service == ServiceLinks.Service.PINTEREST && (stage.startsWith("pinterest-board-incomplete") ||
            stage.startsWith("pinterest-board-item-unavailable") ||
            stage.startsWith("pinterest-board-opaque-media-unavailable")) -> R.string.pinterest_board_not_complete
        service == ServiceLinks.Service.PINTEREST && stage.startsWith("pinterest-resource-http-") ->
            R.string.pinterest_board_access_refused
        else -> R.string.external_access_error
    }
}
