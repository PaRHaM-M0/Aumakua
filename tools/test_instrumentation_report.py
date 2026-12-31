import unittest
from instrumentation_report import convert, safe_diagnostic, safe_status_stream
from gradle_build_report import report


def run(code=0, final=True):
    return ('INSTRUMENTATION_STATUS: class=Example\nINSTRUMENTATION_STATUS: test=one\n'
            'INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: class=Example\n'
            f'INSTRUMENTATION_STATUS: test=one\nINSTRUMENTATION_STATUS_CODE: {code}\n' +
            ('INSTRUMENTATION_CODE: -1\n' if final else ''))


class InstrumentationReportTest(unittest.TestCase):
    def test_safe_diagnostics_do_not_include_upstream_urls(self):
        self.assertEqual('Device failure code=public-profile-http-403',
                         safe_diagnostic('PublicAccessBlocked(stage=public-profile-http-403)'))
        self.assertNotIn('https', safe_diagnostic('java.lang.Exception: https://example.com/?secret=x'))

    def test_soundcloud_diagnostic_exposes_only_bounded_counts(self):
        stack = ('java.lang.AssertionError: No eligible SoundCloud candidate: queries=2; results_limit=5_per_query; searched=10; '
                 'metadata_refused=10; extractor_refused=3; download_disabled=5; formats_missing=1; '
                 'source_quality_missing=1; quality_max_abr=128:1; quality_originals=0; quality_previews=0; '
                 'quality_unavailable=0; lower_tier_only=2; missing_media=0; '
                 'required=lossless-or-min-320kbps-otherwise-min-256kbps; 128_to_255_requires_explicit_choice; '
                 'track=https://secret.invalid/?token=abc')
        result = safe_diagnostic(stack)
        self.assertEqual('SoundCloud candidates exhausted: queries=2; per_query_limit=5; searched=10; metadata_refused=10; '
                         'extractor_refused=3; download_disabled=5; formats_missing=1; source_quality_missing=1; '
                         'quality_max_abr=128:1; quality_originals=0; quality_previews=0; '
                         'quality_unavailable=0; lower_tier_only=2; missing_media=0; '
                         'required=lossless-or-320kbps-otherwise-256kbps; sub_256_requires_user_consent', result)
        self.assertNotIn('secret', result)
        self.assertNotIn('token', result)

    def test_soundcloud_assertion_markers_are_safe_and_specific(self):
        self.assertEqual('Device assertion=soundcloud-duration-not-full',
                         safe_diagnostic('java.lang.AssertionError: soundcloud-duration-not-full'))

    def test_live_status_stream_is_preserved_only_when_url_free(self):
        text = run().replace("INSTRUMENTATION_STATUS_CODE: 1\n",
            "INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: stream=Pinterest cursors consumed: expected=501 seen=501 pages=6 sections=5; no ZIP offered\nINSTRUMENTATION_STATUS_CODE: 0\n")
        xml, passed = convert(text)
        self.assertTrue(passed)
        self.assertEqual("Pinterest cursors consumed: expected=501 seen=501 pages=6 sections=5; no ZIP offered",
                         xml.findtext("testcase/system-out"))
        self.assertEqual("Provider outcome omitted; diagnostic was empty or unsafe",
                         safe_status_stream("Pinterest URL https://example.test/secret"))

    def test_stage_two_metadata_and_guest_refusal_streams_are_preserved(self):
        streams = [
            'DEEZER metadata observed: issue=none; tracks=5; title_missing=0; creator_missing=5; cover_present=5; cover_hosts=cdns-images.dzcdn.net; no audio fetched',
            'DEEZER artwork: transferred_decoded=5/5; bytes=512000; dimensions=1; image_only=true; audio_fetched=false',
            'SOUNDCLOUD artwork: transferred_decoded=5/5; bytes=512000; dimensions=1; image_only=true; audio_fetched=false',
            'YouTube Music artwork: transferred_decoded=true; bytes=128000; dimensions=640x480; image_only=true; audio_fetched=false',
            'SOUNDCLOUD metadata: title_present=5/5 source=yt-dlp extractor title; creator_present=5/5 source=yt-dlp artist/uploader; cover_present=4/5 source=yt-dlp thumbnail absent_reason=source_field_empty_or_missing; no audio fetched',
            'Spotify metadata: title/creator/cover unavailable; source=none; reason=spotify-authorization-required; fabricated=false',
            'YouTube Music metadata: title=true source=youtube.com/oembed title; creator=true source=youtube.com/oembed author_name; thumbnail=present source=youtube.com/oembed thumbnail_url; audio/media URL not fetched',
            'Instagram guest posts/covers unavailable: reason=public-feed-http-401; completed_profiles=0; decoded_covers=0; feed_not_claimed_complete',
        ]
        for stream in streams:
            with self.subTest(stream=stream):
                text = run().replace('INSTRUMENTATION_STATUS_CODE: 1\n',
                    'INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: stream=' + stream + '\nINSTRUMENTATION_STATUS_CODE: 0\n')
                xml, passed = convert(text)
                self.assertTrue(passed)
                self.assertIn(stream, xml.findtext('testcase/system-out'))

    def test_soundcloud_transfer_tier_is_retained_without_track_identity(self):
        text = run().replace("INSTRUMENTATION_STATUS_CODE: 1\n",
            "INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: stream=SoundCloud transfer validated: tier=320kbps output=320kbps; candidates=10 eligible=3; source_duration_ms=245000 output_duration_ms=244000; decoded=true tags=true\nINSTRUMENTATION_STATUS_CODE: 0\n")
        xml, passed = convert(text)
        self.assertTrue(passed)
        self.assertIn("tier=320kbps", xml.findtext("testcase/system-out"))
        self.assertNotIn("track title", xml.findtext("testcase/system-out"))

    def test_deezer_and_youtube_live_outcomes_are_preserved(self):
        streams = [
            'Deezer preview validated: bytes=140000 duration_ms=30000; audio_track=true full_track=false',
            'Deezer preview unavailable: advertised=0; tracks=5; full_track=false',
            'YouTube transfer validated: bytes=5000000 duration_ms=15000; video_track=true audio_track=true video_frame_decoded=true; upstream_refusal=false',
            'YouTube upstream refusal classified honestly: youtube-verification; no successful media output',
        ]
        for stream in streams:
            with self.subTest(stream=stream):
                text = run().replace('INSTRUMENTATION_STATUS_CODE: 1\n',
                    'INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: stream=' + stream + '\nINSTRUMENTATION_STATUS_CODE: 0\n')
                xml, passed = convert(text)
                self.assertTrue(passed)
                self.assertIn(stream, xml.findtext('testcase/system-out'))

    def test_pinterest_enumeration_counters_are_preserved(self):
        for stream in (
            'Pinterest enumeration: board=five-section expected=501 seen=501 sections=5 section_labels=5 section_pages=1 section_cursors=0 feed_pages=6 feed_cursors=4 complete=true; no transfer attempted',
            'Pinterest enumeration: board=five-section stopped_at=metadata:external-http-403 complete=unknown; upstream/listing refusal; no transfer attempted',
            'Pinterest transfer: board=mixed enumerated=18/18 transferred_decoded=18/18 bytes=1024 photos=10 videos=8; no ZIP created',
            'Pinterest archive: full_short_same_board=true expected=18 enumerated=18 transferred_decoded=18/18 zip_media_entries=18 unique_media_hashes=18 zip_bytes=1234 readback_hashes=verified; complete ZIP created',
        ):
            with self.subTest(stream=stream):
                text = run().replace('INSTRUMENTATION_STATUS_CODE: 1\n',
                    'INSTRUMENTATION_STATUS_CODE: 1\nINSTRUMENTATION_STATUS: stream=' + stream + '\nINSTRUMENTATION_STATUS_CODE: 0\n')
                xml, passed = convert(text)
                self.assertTrue(passed)
                self.assertIn(stream, xml.findtext('testcase/system-out'))

    def test_gradle_compiler_errors_are_short_and_safe(self):
        diagnostics = report(
            "> Task :app:compileDebugAndroidTestKotlin FAILED\n"
            "e: file:///home/runner/work/Aumakua/Aumakua/app/src/androidTest/java/com/aumakua/app/MusicLowerQualityConsentTest.kt:24:17 Unresolved reference 'internalThing'\n"
            "Execution failed for task ':app:compileDebugAndroidTestKotlin'.\n"
        )
        self.assertEqual([
            ":app:compileDebugAndroidTestKotlin FAILED",
            "app/src/androidTest/java/com/aumakua/app/MusicLowerQualityConsentTest.kt:24:17: Unresolved reference 'internalThing'",
            "Gradle task failed: :app:compileDebugAndroidTestKotlin",
        ], diagnostics)
        self.assertNotIn("/home/runner", " ".join(diagnostics))

    def test_success(self):
        self.assertTrue(convert(run())[1])

    def test_failure_even_when_runner_finishes(self):
        self.assertFalse(convert(run(-2))[1])

    def test_skipped_not_a_passed_test(self):
        xml, passed = convert(run(-3))
        self.assertTrue(passed)
        self.assertEqual('1', xml.get('skipped'))

    def test_crash_and_truncation(self):
        for text in ('', run(final=False), run() + 'INSTRUMENTATION_FAILED: crash'):
            self.assertFalse(convert(text)[1])


if __name__ == '__main__':
    unittest.main()
