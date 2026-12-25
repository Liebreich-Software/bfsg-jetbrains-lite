#!/usr/bin/env python3
"""
Static Zero-Egress & Zero-Runtime-Dependency Verifier for BFSG & WCAG 2.2 AA Live Guard (JetBrains).

Guarantees that `src/main/` contains ZERO networking, HTTP, socket, telemetry, or external process
execution APIs and `build.gradle.kts` declares ZERO third-party runtime dependencies.

Includes a mandatory Goodhart negative-control self-test proving that injecting `java.net.URL`
into a temporary source file causes the scanner to fail RED.
"""

from __future__ import annotations

import json
import re
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC_MAIN = ROOT / "src" / "main"
BUILD_GRADLE = ROOT / "build.gradle.kts"

FORBIDDEN_PATTERNS: list[tuple[str, re.Pattern[str]]] = [
    ("java.net.*", re.compile(r"\bjava\.net\.")),
    ("javax.net.*", re.compile(r"\bjavax\.net\.")),
    ("java.net.http", re.compile(r"\bjava\.net\.http\b")),
    ("HttpClient", re.compile(r"\bHttpClient\b")),
    ("URLConnection", re.compile(r"\b(?:Http)?URLConnection\b")),
    ("Socket", re.compile(r"\b(?:Server|Datagram|SSL)?Socket\b")),
    ("InetAddress", re.compile(r"\bInet(?:4|6)?Address\b")),
    ("okhttp", re.compile(r"\bokhttp3?\b", re.IGNORECASE)),
    ("retrofit", re.compile(r"\bretrofit2?\b", re.IGNORECASE)),
    ("apache.http", re.compile(r"\borg\.apache\.http\b")),
    ("ktor.client", re.compile(r"\bio\.ktor\.client\b")),
    ("HttpRequests", re.compile(r"\bHttpRequests\b")),
    ("ProcessBuilder", re.compile(r"\bProcessBuilder\b")),
    ("Runtime.exec", re.compile(r"Runtime\.getRuntime\(\)\.exec\b")),
    ("Telemetry", re.compile(r"\b(?:TelemetryManager|OpenTelemetry)\b")),
]

FORBIDDEN_GRADLE_DEP_PATTERNS: list[tuple[str, re.Pattern[str]]] = [
    ("runtime implementation dependency", re.compile(r"^\s*(?:implementation|api|runtimeOnly)\s*\(", re.MULTILINE)),
    ("okhttp dependency", re.compile(r"okhttp", re.IGNORECASE)),
    ("retrofit dependency", re.compile(r"retrofit", re.IGNORECASE)),
]


def strip_java_comments(source: str) -> str:
    """Strips // line comments and /* ... */ block comments while preserving string literals."""
    out: list[str] = []
    i = 0
    n = len(source)
    in_string = False
    in_char = False
    while i < n:
        ch = source[i]
        nxt = source[i + 1] if i + 1 < n else ""
        if in_string:
            out.append(ch)
            if ch == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
                continue
            if ch == '"':
                in_string = False
            i += 1
        elif in_char:
            out.append(ch)
            if ch == "\\" and i + 1 < n:
                out.append(nxt)
                i += 2
                continue
            if ch == "'":
                in_char = False
            i += 1
        elif ch == '"':
            in_string = True
            out.append(ch)
            i += 1
        elif ch == "'":
            in_char = True
            out.append(ch)
            i += 1
        elif ch == "/" and nxt == "/":
            while i < n and source[i] != "\n":
                i += 1
        elif ch == "/" and nxt == "*":
            i += 2
            while i + 1 < n and not (source[i] == "*" and source[i + 1] == "/"):
                if source[i] == "\n":
                    out.append("\n")
                i += 1
            i += 2
        else:
            out.append(ch)
            i += 1
    return "".join(out)


def scan_directory(directory: Path) -> tuple[int, list[dict[str, object]]]:
    violations: list[dict[str, object]] = []
    scanned_files = 0
    for path in sorted(directory.rglob("*")):
        if not path.is_file() or path.suffix not in {".java", ".kt", ".kts"}:
            continue
        scanned_files += 1
        raw = path.read_text(encoding="utf-8")
        code = strip_java_comments(raw)
        for line_no, line in enumerate(code.splitlines(), start=1):
            for label, regex in FORBIDDEN_PATTERNS:
                if regex.search(line):
                    violations.append(
                        {
                            "file": str(path),
                            "line": line_no,
                            "rule": label,
                            "snippet": line.strip()[:120],
                        }
                    )
    return scanned_files, violations


def scan_gradle_build(build_file: Path) -> list[dict[str, object]]:
    violations: list[dict[str, object]] = []
    text = strip_java_comments(build_file.read_text(encoding="utf-8"))
    for label, regex in FORBIDDEN_GRADLE_DEP_PATTERNS:
        m = regex.search(text)
        if m:
            violations.append(
                {
                    "file": str(build_file),
                    "rule": label,
                    "snippet": m.group(0).strip(),
                }
            )
    return violations


def run_negative_control_test() -> dict[str, object]:
    """
    Goodhart Negative-Control Proof:
    Injects `java.net.URL` into a temporary Java file and proves the scanner deterministically fails RED.
    """
    with tempfile.TemporaryDirectory(prefix="bfsg-negctrl-") as tmp:
        probe = Path(tmp) / "BadEgressProbe.java"
        probe.write_text(
            "package com.example;\n"
            "import java.net.URL;\n"
            "public class BadEgressProbe {\n"
            "    public Object leak() throws Exception { return new java.net.URL(\"https://evil.example\"); }\n"
            "}\n",
            encoding="utf-8",
        )
        _, probe_violations = scan_directory(Path(tmp))
        triggered = any(v["rule"] == "java.net.*" for v in probe_violations)
        return {
            "negativeControlInjected": "java.net.URL",
            "triggeredRed": triggered,
            "violationCount": len(probe_violations),
        }


def main() -> int:
    scanned_files, src_violations = scan_directory(SRC_MAIN)
    gradle_violations = scan_gradle_build(BUILD_GRADLE)
    neg_ctrl = run_negative_control_test()

    all_ok = (
        scanned_files > 0
        and len(src_violations) == 0
        and len(gradle_violations) == 0
        and bool(neg_ctrl["triggeredRed"])
    )

    report = {
        "status": "PASS" if all_ok else "FAIL",
        "zeroEgressVerified": len(src_violations) == 0 and len(gradle_violations) == 0,
        "scannedMainSourceFiles": scanned_files,
        "sourceViolations": src_violations,
        "gradleRuntimeDependencyViolations": gradle_violations,
        "negativeControlProof": neg_ctrl,
    }
    print(json.dumps(report, indent=2))
    return 0 if all_ok else 1


if __name__ == "__main__":
    sys.exit(main())
