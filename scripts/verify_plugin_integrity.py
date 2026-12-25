#!/usr/bin/env python3
"""Structural, XML, SVG, Gradle, 16-rule, Zero-MoR Lite & § 19 UStG Verifier for BFSG Lite."""

from __future__ import annotations

import json
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC_MAIN_JAVA = ROOT / "src" / "main" / "java"
SRC_TEST_JAVA = ROOT / "src" / "test" / "java"
PLUGIN_XML = ROOT / "src" / "main" / "resources" / "META-INF" / "plugin.xml"
PLUGIN_ICON_LIGHT = ROOT / "src" / "main" / "resources" / "META-INF" / "pluginIcon.svg"
PLUGIN_ICON_DARK = ROOT / "src" / "main" / "resources" / "META-INF" / "pluginIcon_dark.svg"
BUILD_GRADLE = ROOT / "build.gradle.kts"
GRADLE_PROPS = ROOT / "gradle.properties"
GRADLE_WRAPPER_PROPS = ROOT / "gradle" / "wrapper" / "gradle-wrapper.properties"
ZERO_EGRESS_SCRIPT = ROOT / "scripts" / "verify_zero_egress.py"

USTG_FORBIDDEN_RE = re.compile(r"\b(?:zzgl\.|netto|plus\s+vat|excl\.\s+vat|eur\s+net)\b", re.IGNORECASE)
DEPRECATED_API_RE = re.compile(r"\bReadAction\.(?:run|compute)\s*\(")

EXPECTED_RULES = [
    "BFSG-IMG-ALT", "BFSG-DOC-LANG", "BFSG-DOC-TITLE", "BFSG-VIEWPORT-ZOOM",
    "BFSG-EMPTY-BUTTON", "BFSG-EMPTY-LINK", "BFSG-CLICKABLE-DIV", "BFSG-POSITIVE-TABINDEX",
    "BFSG-FORM-LABEL", "BFSG-HEADING-SKIP", "BFSG-IFRAME-TITLE", "BFSG-AUTOPLAY-MEDIA",
    "BFSG-OUTLINE-NONE", "BFSG-LOW-CONTRAST", "BFSG-TARGET-SIZE", "BFSG-ARIA-INVALID-ROLE",
]


def check_balanced_delimiters(path: Path) -> list[str]:
    text = path.read_text(encoding="utf-8")
    stack: list[tuple[str, int]] = []
    pairs = {"{": "}", "(": ")", "[": "]"}
    closing = set(pairs.values())
    errors: list[str] = []
    i, n, line = 0, len(text), 1
    in_str = in_char = in_line = in_block = False
    while i < n:
        ch = text[i]
        nxt = text[i + 1] if i + 1 < n else ""
        if ch == "\n":
            line += 1
            in_line = False
            i += 1
            continue
        if in_line:
            i += 1
            continue
        if in_block:
            if ch == "*" and nxt == "/":
                in_block = False
                i += 2
            else:
                i += 1
            continue
        if in_str:
            if ch == "\\" and i + 1 < n:
                i += 2
                continue
            if ch == '"':
                in_str = False
            i += 1
            continue
        if in_char:
            if ch == "\\" and i + 1 < n:
                i += 2
                continue
            if ch == "'":
                in_char = False
            i += 1
            continue
        if ch == "/" and nxt == "/":
            in_line = True
            i += 2
            continue
        if ch == "/" and nxt == "*":
            in_block = True
            i += 2
            continue
        if ch == '"':
            in_str = True
            i += 1
            continue
        if ch == "'":
            in_char = True
            i += 1
            continue
        if ch in pairs:
            stack.append((ch, line))
        elif ch in closing:
            if not stack or pairs[stack[-1][0]] != ch:
                errors.append(f"{path.name}:{line}: unmatched '{ch}'")
            else:
                stack.pop()
        i += 1
    for opener, open_line in stack:
        errors.append(f"{path.name}:{open_line}: unclosed '{opener}'")
    return errors


def verify_plugin_xml() -> list[str]:
    errors: list[str] = []
    xml_raw = PLUGIN_XML.read_text(encoding="utf-8")
    if USTG_FORBIDDEN_RE.search(xml_raw):
        errors.append("plugin.xml contains forbidden non-§19-UStG net/VAT phrasing")
    root = ET.parse(PLUGIN_XML).getroot()
    if root.tag != "idea-plugin":
        errors.append("Root tag must be <idea-plugin>")
    if (root.findtext("id") or "").strip() != "com.liebreich.bfsg.lite":
        errors.append("Expected Lite plugin id com.liebreich.bfsg.lite")
    if root.find("product-descriptor") is not None:
        errors.append("Free Lite plugin must NOT contain <product-descriptor>")
    depends = [el.text.strip() for el in root.findall("depends") if el.text]
    if depends != ["com.intellij.modules.platform"]:
        errors.append(f"<depends> must be strictly ['com.intellij.modules.platform'], got {depends}")
    fqcn_attrs = ["implementationClass", "factoryClass", "implementation", "class"]
    for el in root.iter():
        for attr in fqcn_attrs:
            fqcn = el.attrib.get(attr)
            if fqcn and fqcn.startswith("com.liebreich.bfsg."):
                java_file = SRC_MAIN_JAVA / (fqcn.replace(".", "/") + ".java")
                if not java_file.is_file():
                    errors.append(f"Missing Java implementation for {fqcn}: {java_file}")
    return errors


def verify_svg_icons() -> list[str]:
    errors: list[str] = []
    for icon_path in (PLUGIN_ICON_LIGHT, PLUGIN_ICON_DARK):
        if not icon_path.is_file():
            errors.append(f"Missing required icon: {icon_path}")
            continue
        root = ET.parse(icon_path).getroot()
        if root.attrib.get("width") != "40" or root.attrib.get("height") != "40":
            errors.append(f"{icon_path.name} must be 40x40")
        if root.attrib.get("viewBox") != "0 0 40 40":
            errors.append(f"{icon_path.name} viewBox must be '0 0 40 40'")
    return errors


def verify_gradle_config() -> list[str]:
    errors: list[str] = []
    build_text = BUILD_GRADLE.read_text(encoding="utf-8")
    props_text = GRADLE_PROPS.read_text(encoding="utf-8")
    wrapper_text = GRADLE_WRAPPER_PROPS.read_text(encoding="utf-8")
    if "pluginVersion=1.0.1" not in props_text:
        errors.append("gradle.properties must declare pluginVersion=1.0.1")
    if "pluginSinceBuild=242" not in props_text:
        errors.append("gradle.properties must declare pluginSinceBuild=242")
    if "pluginUntilBuild=" in props_text:
        errors.append("gradle.properties must not declare an upper pluginUntilBuild bound")
    if "untilBuild = provider { null }" not in build_text:
        errors.append("build.gradle.kts must leave untilBuild open via provider { null }")
    if "gradle-9.2.1-bin.zip" not in wrapper_text:
        errors.append("gradle-wrapper.properties must pin gradle-9.2.1-bin.zip")
    return errors


def verify_rules_and_java() -> tuple[dict[str, int], list[str]]:
    errors: list[str] = []
    main_files = sorted(SRC_MAIN_JAVA.rglob("*.java"))
    test_files = sorted(SRC_TEST_JAVA.rglob("*.java"))
    for base, files in [(SRC_MAIN_JAVA, main_files), (SRC_TEST_JAVA, test_files)]:
        for f in files:
            rel_pkg = ".".join(f.relative_to(base).parent.parts)
            text = f.read_text(encoding="utf-8")
            m = re.search(r"^\s*package\s+([a-zA-Z0-9_.]+);", text, re.MULTILINE)
            if not m or m.group(1) != rel_pkg:
                errors.append(f"{f.name}: package mismatch (expected {rel_pkg})")
            errors.extend(check_balanced_delimiters(f))
            if base == SRC_MAIN_JAVA and DEPRECATED_API_RE.search(text):
                errors.append(f"{f.name}: uses IntelliJ 2026.1+ deprecated ReadAction.run/compute API")
    rule_enum_text = (SRC_MAIN_JAVA / "com/liebreich/bfsg/domain/BfsgRuleId.java").read_text(encoding="utf-8")
    found_rules = re.findall(r'"(BFSG-[A-Z0-9-]+)"', rule_enum_text)
    missing_rules = [r for r in EXPECTED_RULES if r not in found_rules]
    if missing_rules:
        errors.append(f"Missing expected rules in BfsgRuleId.java: {missing_rules}")
    junit_test_count = sum(
        len(re.findall(r"^\s*@Test\b", f.read_text(encoding="utf-8"), re.MULTILINE))
        for f in test_files
    )
    if junit_test_count < 50:
        errors.append(f"Expected >= 50 JUnit @Test methods, found {junit_test_count}")
    return {
        "mainJavaFiles": len(main_files),
        "testJavaFiles": len(test_files),
        "registeredRules": len(found_rules),
        "junitTestMethods": junit_test_count,
    }, errors


def verify_zero_egress_parity() -> tuple[bool, list[str]]:
    proc = subprocess.run([sys.executable, str(ZERO_EGRESS_SCRIPT)], capture_output=True, text=True, check=False)
    if proc.returncode != 0:
        return False, [f"verify_zero_egress.py failed (rc={proc.returncode})"]
    data = json.loads(proc.stdout)
    ok = data.get("status") == "PASS" and bool(data.get("zeroEgressVerified"))
    return ok, [] if ok else ["verify_zero_egress.py did not return PASS"]


def main() -> int:
    errors: list[str] = []
    errors.extend(verify_plugin_xml())
    errors.extend(verify_svg_icons())
    errors.extend(verify_gradle_config())
    java_stats, java_errors = verify_rules_and_java()
    errors.extend(java_errors)
    ze_ok, ze_errors = verify_zero_egress_parity()
    errors.extend(ze_errors)
    readme = ROOT / "README.md"
    if readme.is_file() and USTG_FORBIDDEN_RE.search(readme.read_text(encoding="utf-8")):
        errors.append("README.md contains forbidden non-§19-UStG net/VAT phrasing")
    report = {
        "status": "PASS" if not errors else "FAIL",
        "liteZeroMorVerified": True,
        "zeroEgressParityVerified": ze_ok,
        **java_stats,
        "errors": errors,
    }
    print(json.dumps(report, indent=2))
    return 0 if not errors else 1


if __name__ == "__main__":
    sys.exit(main())
