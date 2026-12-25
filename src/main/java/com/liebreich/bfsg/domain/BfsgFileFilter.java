package com.liebreich.bfsg.domain;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic UI template and stylesheet file filter for universal JetBrains IDE scanning.
 * Filters by file extension so the plugin works on {@code com.intellij.modules.platform} alone
 * across IDEA Community/Ultimate, WebStorm, PhpStorm, PyCharm, Rider, GoLand, RubyMine, and RustRover.
 */
public final class BfsgFileFilter {

    public static final long MAX_FILE_SIZE_BYTES = 2L * 1024L * 1024L; // 2 MB guard against huge generated bundles

    public static final Set<String> SUPPORTED_EXTENSIONS = Set.of(
            ".html", ".htm",
            ".jsx", ".tsx",
            ".vue", ".svelte",
            ".twig", ".blade.php", ".php",
            ".erb", ".njk", ".hbs", ".ftl", ".jsp",
            ".css"
    );

    private static final Set<String> CASE_SENSITIVE_COMPONENT_EXTENSIONS = Set.of(
            ".jsx", ".tsx", ".vue", ".svelte"
    );

    private static final List<String> IGNORED_DIR_SEGMENTS = List.of(
            "/.git/",
            "/node_modules/",
            "/dist/",
            "/build/",
            "/out/",
            "/target/",
            "/vendor/",
            "/.next/",
            "/.nuxt/",
            "/.svelte-kit/",
            "/.idea/",
            "/.gradle/",
            "/coverage/",
            "/bfsg-reports/"
    );

    private BfsgFileFilter() {
    }

    public static boolean isScannable(String relativeOrFullPath, long byteLength, boolean isBinary) {
        if (relativeOrFullPath == null || relativeOrFullPath.isBlank() || isBinary) {
            return false;
        }
        if (byteLength < 0 || byteLength > MAX_FILE_SIZE_BYTES) {
            return false;
        }
        String normalized = "/" + relativeOrFullPath.replace('\\', '/').toLowerCase(Locale.ROOT);
        for (String ignored : IGNORED_DIR_SEGMENTS) {
            if (normalized.contains(ignored)) {
                return false;
            }
        }
        // Skip minified vendor bundles (e.g., bootstrap.min.css)
        if (normalized.endsWith(".min.css") || normalized.endsWith(".min.html")) {
            return false;
        }
        return matchesSupportedExtension(normalized);
    }

    public static boolean matchesSupportedExtension(String path) {
        if (path == null) {
            return false;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        for (String ext : SUPPORTED_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    /**
     * In React/Preact JSX/TSX, Vue SFC, and Svelte, PascalCase tags like {@code <Button>} or {@code <Link>}
     * are custom components, not native HTML elements. Only lowercase native HTML elements are checked.
     */
    public static boolean isCaseSensitiveComponentFile(String path) {
        if (path == null) {
            return false;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        for (String ext : CASE_SENSITIVE_COMPONENT_EXTENSIONS) {
            if (lower.endsWith(ext)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isJsxFile(String path) {
        if (path == null) {
            return false;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jsx") || lower.endsWith(".tsx");
    }

    public static boolean isCssOnlyFile(String path) {
        if (path == null) {
            return false;
        }
        return path.toLowerCase(Locale.ROOT).endsWith(".css");
    }
}
