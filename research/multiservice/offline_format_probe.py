#!/usr/bin/env python3
"""Research only. Run against the pinned upstream yt-dlp with PYTHONPATH.
No live extraction, media fetching, subprocess or muxing. Synthetic URLs only.
Source snapshot: c404ebb1d95c121005dccef65b551abe3b785cca.
"""
import copy
import json
from yt_dlp import YoutubeDL
from yt_dlp.extractor import get_info_extractor
from yt_dlp.version import __version__


def video(fid, width, height, *, audio=False, codec="avc1.640028", ext="mp4", fps=30):
    return dict(format_id=fid, url=f"https://media.example.invalid/{fid}.{ext}",
                width=width, height=height, vcodec=codec,
                acodec="mp4a.40.2" if audio else "none", ext=ext, fps=fps)


def audio():
    return dict(format_id="aac", url="https://media.example.invalid/audio.m4a",
                ext="m4a", vcodec="none", acodec="mp4a.40.2", abr=128)


def select(formats, spec="bv*+ba/b", sort=None):
    def deny_network(*args, **kwargs):
        raise AssertionError("Network requests are forbidden in this fixture probe")
    with YoutubeDL(dict(quiet=True, no_warnings=True, simulate=True,
                        check_formats=False, format=spec, format_sort=sort or [])) as ydl:
        ydl.urlopen = deny_network
        info = ydl.process_ie_result(dict(id="offline-fixture", title="offline-fixture",
                                         formats=copy.deepcopy(formats)), download=False)
        return dict(selection=info["format_id"],
                    streams=[dict(id=f["format_id"], video=f.get("vcodec"), audio=f.get("acodec"))
                             for f in info.get("requested_formats", [info])])


results = []


def case(name, formats, expected, **kwargs):
    result = select(formats, **kwargs)
    assert result["selection"] == expected, (name, result, expected)
    results.append(dict(name=name, expected=expected, actual=result, passed=True))


base = [video("combined360", 640, 360, audio=True), video("v720", 1280, 720),
        video("v1080", 1920, 1080), video("v2160", 3840, 2160), audio()]
case("highest_combines_separate_av", base, "v2160+aac")
case("landscape_strict_1080_height_filter", base, "v1080+aac",
     spec="bv*[height<=1080]+ba/b[height<=1080]")
case("landscape_strict_720_height_filter", base, "v720+aac",
     spec="bv*[height<=720]+ba/b[height<=720]")
case("unavailable_1080_returns_720_not_invented_1080",
     [f for f in base if f["format_id"] != "v1080"], "v720+aac",
     spec="bv*[height<=1080]+ba/b[height<=1080]")
portrait = [video("portrait360", 360, 640, audio=True),
            video("portrait1080", 1080, 1920), audio()]
case("height_filter_wrongly_rejects_portrait_1080_class", portrait, "portrait360",
     spec="bv*[height<=1080]+ba/b[height<=1080]")
case("short_edge_sort_understands_portrait", portrait, "portrait1080+aac", sort=["res:1080"])
case("preferred_resolution_is_not_a_hard_cap",
     [video("only2160", 3840, 2160), audio()], "only2160+aac", sort=["res:720"])
case("source_with_no_audio_remains_silent", [video("silent", 1280, 720)], "silent")
case("available_fps_matters",
     [video("720_30", 1280, 720, audio=True), video("720_60", 1280, 720, audio=True, fps=60)],
     "720_60", sort=["res", "fps"])
case("compatible_codec_selection_is_distinct_from_highest_resolution",
     [video("av1_2160", 3840, 2160, codec="av01.0.12M.08"),
      video("avc1080", 1920, 1080), audio()], "avc1080+aac",
     spec="bv*[ext=mp4][vcodec^=avc1]+ba[ext=m4a]/b[ext=mp4][vcodec^=avc1]")

url_cases = [
    ("Pinterest", "https://www.pinterest.com/pin/664281013778109217/", True),
    ("Pinterest", "https://www.pinterest.com/pin/title--664281013778109217/", True),
    ("Pinterest", "https://pin.it/example", False),  # needs redirect normalization
    ("Twitter", "https://x.com/example/status/123456789/video/2", True),
    ("Twitter", "https://twitter.com/example/status/123456789", True),
    ("Twitter", "https://x.com.attacker.invalid/example/status/123456789", False),
    ("TikTok", "https://www.tiktok.com/@example/video/123456789", True),
    ("TikTokVM", "https://vm.tiktok.com/example/", True),
    ("TikTokVM", "https://vt.tiktok.com/example/", True),
    ("Youtube", "https://www.youtube.com/watch?v=BaW_jenozKc", True),
    ("Youtube", "https://youtu.be/BaW_jenozKc", True),
    ("Youtube", "https://www.youtube.com/shorts/BaW_jenozKc", True),
]
for extractor, url, expected in url_cases:
    actual = get_info_extractor(extractor).suitable(url)
    assert actual == expected, (extractor, url, actual, expected)
    results.append(dict(name=f"url_{extractor}", url=url, expected=expected, actual=actual, passed=True))

print(json.dumps(dict(scope="OFFLINE SYNTHETIC FIXTURES ONLY; NO LIVE DOWNLOADS OR MERGING",
                      engine_version=__version__,
                      source_commit="c404ebb1d95c121005dccef65b551abe3b785cca",
                      passed=len(results), results=results), indent=2))
