#!/usr/bin/env python3
"""Surface bounded Kotlin/Gradle build errors as GitHub annotations."""
import re
import sys
from pathlib import Path

KOTLIN_ERROR = re.compile(r"^e: (?:file://)?(?:[^:]+?)(app/[^:]+):(\d+):(\d+)\s+(.+)$")
TASK_FAILED = re.compile(r"^> Task (:[A-Za-z0-9:_-]+) FAILED$")
EXECUTION_FAILED = re.compile(r"^Execution failed for task ['\"]([^'\"]+)['\"]\.$")
WHAT_WENT_WRONG = re.compile(r"^\* What went wrong:")
SAFE_TEXT = re.compile(r"[^A-Za-z0-9_./:$'() ,+\-\[\]<>`=]+")


def report(text: str) -> list[str]:
    diagnostics: list[str] = []
    for raw in text.splitlines():
        line = raw.strip()
        match = KOTLIN_ERROR.match(line)
        if match:
            path, row, column, message = match.groups()
            message = SAFE_TEXT.sub("?", message)[:220]
            diagnostics.append(f"{path}:{row}:{column}: {message}")
            continue
        if TASK_FAILED.match(line):
            diagnostics.append(line[len("> Task "):])
            continue
        match = EXECUTION_FAILED.match(line)
        if match:
            diagnostics.append(f"Gradle task failed: {match.group(1)}")
            continue
        if WHAT_WENT_WRONG.match(line):
            diagnostics.append("Gradle reported a build failure; see filtered compiler/task diagnostics")
    return list(dict.fromkeys(diagnostics))[:30]


def main() -> int:
    if len(sys.argv) != 2:
        print("usage: gradle_build_report.py <gradle-log>", file=sys.stderr)
        return 2
    diagnostics = report(Path(sys.argv[1]).read_text(errors="replace"))
    if not diagnostics:
        print("::error title=Instrumented build diagnostics::Build failed; no filtered Kotlin/task diagnostic was available")
    else:
        for detail in diagnostics:
            print(f"::error title=Instrumented build diagnostics::{detail}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
