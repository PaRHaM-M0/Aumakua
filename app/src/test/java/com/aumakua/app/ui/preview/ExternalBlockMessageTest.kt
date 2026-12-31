package com.aumakua.app.ui.preview

import com.aumakua.app.R
import com.aumakua.app.engine.ServiceLinks
import org.junit.Assert.assertEquals
import org.junit.Test

class ExternalBlockMessageTest {
    @Test fun `verification refusals are not described as extractor failures`() {
        assertEquals(R.string.youtube_verification_blocked,
            ExternalBlockMessage.resource(ServiceLinks.Service.YOUTUBE, "youtube-verification"))
    }

    @Test fun `Pinterest full-list refusals explicitly reject partial-as-complete`() {
        assertEquals(R.string.pinterest_board_access_refused,
            ExternalBlockMessage.resource(ServiceLinks.Service.PINTEREST, "pinterest-resource-http-403"))
        assertEquals(R.string.pinterest_board_not_complete,
            ExternalBlockMessage.resource(ServiceLinks.Service.PINTEREST, "pinterest-board-incomplete:expected=501:seen=186"))
        assertEquals(R.string.pinterest_board_not_complete,
            ExternalBlockMessage.resource(ServiceLinks.Service.PINTEREST, "pinterest-board-item-unavailable:cause=pinterest-resource-http-403"))
        assertEquals(R.string.pinterest_board_not_complete,
            ExternalBlockMessage.resource(ServiceLinks.Service.PINTEREST,
                "pinterest-board-opaque-media-unavailable:expected=501:seen=501:pages=10:sections=5:opaque=3"))
    }

    @Test fun `SoundCloud missing eligible source is explicitly unavailable`() {
        assertEquals(R.string.music_quality_unavailable,
            ExternalBlockMessage.resource(ServiceLinks.Service.SOUNDCLOUD,
                "soundcloud-source-quality-unavailable:formats=2:max_abr=96:originals=0:previews=0"))
        assertEquals(R.string.music_quality_unavailable,
            ExternalBlockMessage.resource(ServiceLinks.Service.SOUNDCLOUD, "soundcloud-requested-quality-unavailable"))
        assertEquals(R.string.music_provider_unavailable,
            ExternalBlockMessage.resource(ServiceLinks.Service.SOUNDCLOUD, "download-disabled"))
        assertEquals(R.string.external_access_error,
            ExternalBlockMessage.resource(ServiceLinks.Service.YOUTUBE, "some-unclassified-stage"))
    }
}
