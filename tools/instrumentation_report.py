#!/usr/bin/env python3
"""Convert adb am instrument -r output to JUnit; never trust adb's zero exit code.
Only test names/statuses are retained. Unknown or truncated runs fail closed.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def safe_diagnostic(stack):
    # Allow generated app stage codes and narrowly-shaped diagnostic counters only;
    # never expose URLs, track names, cookies, signed query strings or upstream HTML.
    match = re.search(r'(?:stage=|PublicAccessBlocked: |ExternalAccessBlocked: |code=)([a-z0-9:_=-]+)', stack)
    if match:
        return 'Device failure code=' + match[1][:160]
    soundcloud = re.search(
        r'No eligible SoundCloud candidate: queries=(\d+); results_limit=(\d+)_per_query; searched=(\d+); '
        r'metadata_refused=(\d+); extractor_refused=(\d+); download_disabled=(\d+); '
        r'formats_missing=(\d+); source_quality_missing=(\d+); quality_max_abr=([0-9:,]+|none); '
        r'quality_originals=(\d+); quality_previews=(\d+); quality_unavailable=(\d+); lower_tier_only=(\d+); missing_media=(\d+); '
        r'required=lossless-or-min-320kbps-otherwise-min-256kbps; 128_to_255_requires_explicit_choice', stack)
    if soundcloud:
        return ('SoundCloud candidates exhausted: queries={}; per_query_limit={}; searched={}; metadata_refused={}; '
                'extractor_refused={}; download_disabled={}; formats_missing={}; source_quality_missing={}; '
                'quality_max_abr={}; quality_originals={}; quality_previews={}; '
                'quality_unavailable={}; lower_tier_only={}; missing_media={}; '
                'required=lossless-or-320kbps-otherwise-256kbps; sub_256_requires_user_consent').format(
            *soundcloud.groups())
    for marker in (
        'soundcloud-output-empty', 'soundcloud-duration-not-full',
        'soundcloud-title-tag-missing', 'soundcloud-artist-tag-missing',
        'soundcloud-artwork-tag-missing', 'soundcloud-audio-decode-failed',
        'soundcloud-output-not-readable',
    ):
        if marker in stack:
            return 'Device assertion=' + marker
    name = stack.split(':', 1)[0].split('(', 1)[0]
    return name if re.fullmatch(r'[A-Za-z0-9_.$]+', name) else 'Device assertion failed; inspect instrumentation log'


def safe_status_stream(value):
    """Keep only short, URL-free status summaries for explicit live acceptance tests."""
    value = value.strip()
    if not value or len(value) > 1200 or '://' in value or '?' in value or '@' in value:
        return 'Provider outcome omitted; diagnostic was empty or unsafe'
    if not re.fullmatch(r'[A-Za-z0-9 _=;,:./_-]+', value):
        return 'Provider outcome omitted; diagnostic contained unsupported characters'
    return value


def convert(text):
    suite = ET.Element('testsuite', name='prebuilt-device-tests')
    status = {}
    current = None
    pending_streams = []
    stream_prefixes = (
        'Pinterest cursors consumed:', 'Pinterest enumeration:', 'Pinterest transfer:', 'Pinterest full listing covered',
        'Pinterest metadata returned', 'Pinterest listing pipeline unavailable', 'Pinterest archive:',
        'Blue board listing:', 'Blue board listing unavailable:',
        'Mixed Pinterest board listing:', 'Mixed Pinterest board video thumbnail unavailable:',
        'SoundCloud transfer validated:',
        'DEEZER metadata observed:', 'DEEZER metadata:', 'SOUNDCLOUD metadata observed:', 'SOUNDCLOUD metadata:',
        'DEEZER artwork:', 'SOUNDCLOUD artwork:', 'YouTube Music artwork:',
        'Spotify metadata:', 'YouTube Music metadata:',
        'Instagram guest search:', 'Instagram guest search unavailable:',
        'Instagram guest posts/covers:', 'Instagram guest posts/covers unavailable:',
        'Instagram public Reels:', 'Instagram public Reels unavailable:',
        'Deezer preview validated:', 'Deezer preview unavailable:',
        'YouTube transfer validated:', 'YouTube upstream refusal classified honestly:',
    )
    complete = False
    crashed = False
    for line in text.splitlines():
        match = re.match(r'INSTRUMENTATION_STATUS: ([^=]+)=(.*)', line)
        if match:
            status[match[1]] = match[2]
        elif line.startswith('INSTRUMENTATION_STATUS_CODE:'):
            code = int(line.split(':', 1)[1])
            identity = (status.get('class'), status.get('test'))
            if code == 1 and all(identity):
                current = identity
                pending_streams = []
            elif code <= 0 and all(identity):
                case = ET.SubElement(suite, 'testcase', classname=identity[0], name=identity[1])
                if current != identity:
                    ET.SubElement(case, 'error', message='Missing test-start event')
                if code in (-3, -4):
                    ET.SubElement(case, 'skipped')
                elif code != 0:
                    ET.SubElement(case, 'failure', message=safe_diagnostic(status.get('stack', '')))
                stream = status.get('stream')
                if stream:
                    pending_streams.append(safe_status_stream(stream))
                reportable = [value for value in pending_streams if value.startswith(stream_prefixes)]
                if reportable:
                    ET.SubElement(case, 'system-out').text = ' | '.join(reportable)
                pending_streams = []
                current = None
            elif code <= 0 and current is not None:
                stream = status.get('stream')
                if stream:
                    safe = safe_status_stream(stream)
                    if safe.startswith(stream_prefixes):
                        pending_streams.append(safe)
            status = {}
        elif line.startswith('INSTRUMENTATION_CODE:'):
            complete = line.strip() == 'INSTRUMENTATION_CODE: -1'
        elif line.startswith(('INSTRUMENTATION_FAILED:', 'INSTRUMENTATION_ABORTED:')):
            crashed = True
    if not complete or crashed or current is not None or not len(suite):
        case = ET.SubElement(suite, 'testcase', classname='Instrumentation', name='runCompleted')
        ET.SubElement(case, 'error', message='Run crashed, produced no tests, or did not complete')
    failures = sum(c.find('failure') is not None for c in suite)
    errors = sum(c.find('error') is not None for c in suite)
    skipped = sum(c.find('skipped') is not None for c in suite)
    suite.attrib.update(tests=str(len(suite)), failures=str(failures), errors=str(errors), skipped=str(skipped))
    return suite, not (failures or errors)


if __name__ == '__main__':
    source, target = map(Path, sys.argv[1:])
    suite, passed = convert(source.read_text(errors='replace'))
    target.parent.mkdir(parents=True, exist_ok=True)
    ET.ElementTree(suite).write(target, encoding='utf-8', xml_declaration=True)
    print(f"Device tests: {suite.attrib}")
    sys.exit(0 if passed else 1)
