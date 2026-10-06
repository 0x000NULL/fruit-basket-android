#!/usr/bin/env python3
"""Prints which instrumented tests failed and why, for CI logs and the run summary.

    scripts/test-failures.py [results dir]

Reads the connected-test JUnit XML (default app/build/outputs/androidTest-results/connected)
and each failed test's logcat beside it. Gradle itself only says "There were failing tests".
When the test process dies (signal 9, a native crash) the XML has no message, so the lines
from the logcat that say so are shown instead. Writes Markdown to $GITHUB_STEP_SUMMARY too.
"""

import glob
import os
import re
import sys
import xml.etree.ElementTree as ET

DEATH = re.compile(r"FATAL EXCEPTION|exited due to signal|Process crashed|AndroidRuntime: |Fatal signal|TestRunner: failed")


def main() -> int:
    root = sys.argv[1] if len(sys.argv) > 1 else "app/build/outputs/androidTest-results/connected"
    reports = glob.glob(os.path.join(root, "**", "TEST-*.xml"), recursive=True)
    if not reports:
        print(f"no test results under {root}")
        return 0
    out = []
    for report in reports:
        suite = ET.parse(report).getroot()
        out.append(f"{suite.get('tests')} tests, {suite.get('failures')} failed, {suite.get('errors')} errors ({os.path.basename(report)})")
        for case in suite.iter("testcase"):
            for problem in case.findall("failure") + case.findall("error"):
                name = f"{case.get('classname')}#{case.get('name')}"
                text = (problem.get("message") or problem.text or "").strip()
                out.append(f"\nFAILED {name}")
                out.extend("    " + line for line in text.splitlines()[:25])
                logcats = glob.glob(os.path.join(os.path.dirname(report), "**", f"logcat-{case.get('classname')}-{case.get('name')}.txt"), recursive=True)
                for logcat in logcats:
                    with open(logcat, encoding="utf-8", errors="replace") as f:
                        lines = [line.rstrip() for line in f if DEATH.search(line)]
                    if lines:
                        out.append("    logcat:")
                        out.extend("    " + line for line in lines[:25])
                if not text and not logcats:
                    out.append("    (no message and no logcat)")
    print("\n".join(out))
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as f:
            f.write("### Instrumented test failures\n\n```\n" + "\n".join(out) + "\n```\n")
    return 0


if __name__ == "__main__":
    sys.exit(main())
