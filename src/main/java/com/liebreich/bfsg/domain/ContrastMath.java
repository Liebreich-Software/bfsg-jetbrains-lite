package com.liebreich.bfsg.domain;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Exact WCAG 2.2 sRGB relative-luminance contrast math, CSS color parser (hex, rgb/rgba, named),
 * and deterministic nearest-color WCAG 2.2 AA auto-contrast solver.
 * <p>
 * Mirrors Liebreich Software's BarrierPulse color engine to avoid false positives on CSS variables,
 * gradients, translucent alpha colors, and large-text 3.0:1 thresholds.
 */
public final class ContrastMath {

    private static final Pattern HEX_3_4 = Pattern.compile("^[0-9a-f]{3,4}$");
    private static final Pattern HEX_6_8 = Pattern.compile("^[0-9a-f]{6}(?:[0-9a-f]{2})?$");
    private static final Pattern RGB_FN = Pattern.compile("^rgba?\\(\\s*([^)]+?)\\s*\\)$", Pattern.CASE_INSENSITIVE);

    private static final Map<String, Rgb> NAMED_COLORS = Map.ofEntries(
            Map.entry("black", new Rgb(0, 0, 0)),
            Map.entry("white", new Rgb(255, 255, 255)),
            Map.entry("red", new Rgb(255, 0, 0)),
            Map.entry("green", new Rgb(0, 128, 0)),
            Map.entry("lime", new Rgb(0, 255, 0)),
            Map.entry("blue", new Rgb(0, 0, 255)),
            Map.entry("yellow", new Rgb(255, 255, 0)),
            Map.entry("gray", new Rgb(128, 128, 128)),
            Map.entry("grey", new Rgb(128, 128, 128)),
            Map.entry("silver", new Rgb(192, 192, 192)),
            Map.entry("darkgray", new Rgb(169, 169, 169)),
            Map.entry("darkgrey", new Rgb(169, 169, 169)),
            Map.entry("lightgray", new Rgb(211, 211, 211)),
            Map.entry("lightgrey", new Rgb(211, 211, 211)),
            Map.entry("dimgray", new Rgb(105, 105, 105)),
            Map.entry("dimgrey", new Rgb(105, 105, 105)),
            Map.entry("maroon", new Rgb(128, 0, 0)),
            Map.entry("purple", new Rgb(128, 0, 128)),
            Map.entry("fuchsia", new Rgb(255, 0, 255)),
            Map.entry("magenta", new Rgb(255, 0, 255)),
            Map.entry("olive", new Rgb(128, 128, 0)),
            Map.entry("navy", new Rgb(0, 0, 128)),
            Map.entry("teal", new Rgb(0, 128, 128)),
            Map.entry("aqua", new Rgb(0, 255, 255)),
            Map.entry("cyan", new Rgb(0, 255, 255)),
            Map.entry("orange", new Rgb(255, 165, 0)),
            Map.entry("gold", new Rgb(255, 215, 0)),
            Map.entry("coral", new Rgb(255, 127, 80)),
            Map.entry("crimson", new Rgb(220, 20, 60)),
            Map.entry("indigo", new Rgb(75, 0, 130)),
            Map.entry("ivory", new Rgb(255, 255, 240)),
            Map.entry("khaki", new Rgb(240, 230, 140)),
            Map.entry("lavender", new Rgb(230, 230, 250)),
            Map.entry("pink", new Rgb(255, 192, 203)),
            Map.entry("royalblue", new Rgb(65, 105, 225)),
            Map.entry("skyblue", new Rgb(135, 206, 235)),
            Map.entry("slategray", new Rgb(112, 128, 144)),
            Map.entry("slategrey", new Rgb(112, 128, 144)),
            Map.entry("steelblue", new Rgb(70, 130, 180)),
            Map.entry("tomato", new Rgb(255, 99, 71)),
            Map.entry("wheat", new Rgb(245, 222, 179)),
            Map.entry("whitesmoke", new Rgb(245, 245, 245))
    );

    private ContrastMath() {
    }

    public record Rgb(int r, int g, int b) {
        public Rgb {
            if (r < 0 || r > 255 || g < 0 || g > 255 || b < 0 || b > 255) {
                throw new IllegalArgumentException("RGB out of range: " + r + "," + g + "," + b);
            }
        }

        public String toHex() {
            return String.format(Locale.ROOT, "#%02x%02x%02x", r, g, b);
        }
    }

    public record ParsedColor(Rgb rgb, double alpha) {
        public boolean isOpaque() {
            return alpha >= 0.95;
        }
    }

    public record ContrastSuggestion(Rgb suggestedForeground, double achievedRatio) {
        public String hex() {
            return suggestedForeground.toHex();
        }
    }

    /**
     * Parses hex (#rgb/#rgba/#rrggbb/#rrggbbaa), rgb()/rgba(), and standard CSS named colors.
     * Returns {@code null} for CSS variables, gradients, transparent, currentColor, or unknown tokens.
     */
    public static ParsedColor parseColorAlpha(String rawValue) {
        if (rawValue == null) {
            return null;
        }
        String text = rawValue.trim().toLowerCase(Locale.ROOT);
        if (text.endsWith("!important")) {
            text = text.substring(0, text.length() - "!important".length()).trim();
        }
        if (text.isEmpty()
                || text.equals("inherit")
                || text.equals("initial")
                || text.equals("unset")
                || text.equals("revert")
                || text.equals("currentcolor")
                || text.equals("transparent")
                || text.startsWith("var(")
                || text.contains("gradient")
                || text.startsWith("url(")
                || text.startsWith("hsl")) {
            return null;
        }

        if (text.startsWith("#")) {
            String hex = text.substring(1);
            if (HEX_3_4.matcher(hex).matches()) {
                int r = Integer.parseInt("" + hex.charAt(0) + hex.charAt(0), 16);
                int g = Integer.parseInt("" + hex.charAt(1) + hex.charAt(1), 16);
                int b = Integer.parseInt("" + hex.charAt(2) + hex.charAt(2), 16);
                double alpha = 1.0;
                if (hex.length() == 4) {
                    alpha = Integer.parseInt("" + hex.charAt(3) + hex.charAt(3), 16) / 255.0;
                }
                return new ParsedColor(new Rgb(r, g, b), alpha);
            }
            if (HEX_6_8.matcher(hex).matches()) {
                int r = Integer.parseInt(hex.substring(0, 2), 16);
                int g = Integer.parseInt(hex.substring(2, 4), 16);
                int b = Integer.parseInt(hex.substring(4, 6), 16);
                double alpha = 1.0;
                if (hex.length() == 8) {
                    alpha = Integer.parseInt(hex.substring(6, 8), 16) / 255.0;
                }
                return new ParsedColor(new Rgb(r, g, b), alpha);
            }
            return null;
        }

        Matcher m = RGB_FN.matcher(text);
        if (m.matches()) {
            String body = m.group(1).trim();
            double alpha = 1.0;
            String[] parts;
            if (body.contains(",")) {
                parts = body.split("\\s*,\\s*");
                if (parts.length >= 4) {
                    Double parsedAlpha = parseAlphaToken(parts[3]);
                    if (parsedAlpha == null) {
                        return null;
                    }
                    alpha = parsedAlpha;
                }
            } else {
                int slash = body.indexOf('/');
                if (slash >= 0) {
                    String after = body.substring(slash + 1).trim();
                    String[] alphaParts = after.split("\\s+");
                    if (alphaParts.length == 0) {
                        return null;
                    }
                    Double parsedAlpha = parseAlphaToken(alphaParts[0]);
                    if (parsedAlpha == null) {
                        return null;
                    }
                    alpha = parsedAlpha;
                    body = body.substring(0, slash).trim();
                }
                parts = body.split("\\s+");
            }
            if (parts.length < 3) {
                return null;
            }
            Integer r = parseChannel(parts[0]);
            Integer g = parseChannel(parts[1]);
            Integer b = parseChannel(parts[2]);
            if (r == null || g == null || b == null) {
                return null;
            }
            return new ParsedColor(new Rgb(r, g, b), clamp(alpha, 0.0, 1.0));
        }

        Rgb named = NAMED_COLORS.get(text);
        return named != null ? new ParsedColor(named, 1.0) : null;
    }

    /**
     * Extracts a solid opaque color token from CSS {@code background} shorthand (ignoring gradients/urls).
     */
    public static ParsedColor extractBackgroundColor(String value) {
        if (value == null) {
            return null;
        }
        String lower = value.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("gradient") || lower.contains("url(")) {
            return null;
        }
        ParsedColor direct = parseColorAlpha(value);
        if (direct != null) {
            return direct;
        }
        // Check rgb(...) / rgba(...) substring first
        int rgbIdx = lower.indexOf("rgb");
        if (rgbIdx >= 0) {
            int close = lower.indexOf(')', rgbIdx);
            if (close > rgbIdx) {
                ParsedColor fn = parseColorAlpha(value.substring(rgbIdx, close + 1));
                if (fn != null) {
                    return fn;
                }
            }
        }
        for (String token : value.trim().split("\\s+")) {
            ParsedColor parsed = parseColorAlpha(token);
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    /**
     * WCAG 2.2 sRGB channel linearization (IEC 61966-2-1 threshold 0.04045).
     */
    public static double linearizeChannel(int channel) {
        double s = channel / 255.0;
        return (s <= 0.04045) ? (s / 12.92) : Math.pow((s + 0.055) / 1.055, 2.4);
    }

    /**
     * WCAG 2.2 relative luminance: {@code 0.2126*R + 0.7152*G + 0.0722*B}.
     */
    public static double relativeLuminance(Rgb color) {
        double r = linearizeChannel(color.r());
        double g = linearizeChannel(color.g());
        double b = linearizeChannel(color.b());
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    /**
     * WCAG 2.2 contrast ratio {@code (L1 + 0.05) / (L2 + 0.05)} in {@code [1.0, 21.0]}.
     */
    public static double contrastRatio(Rgb foreground, Rgb background) {
        double l1 = relativeLuminance(foreground);
        double l2 = relativeLuminance(background);
        double lighter = Math.max(l1, l2);
        double darker = Math.min(l1, l2);
        return (lighter + 0.05) / (darker + 0.05);
    }

    public static double contrastRatio(String foregroundCss, String backgroundCss) {
        ParsedColor fg = parseColorAlpha(foregroundCss);
        ParsedColor bg = parseColorAlpha(backgroundCss);
        if (fg == null || bg == null) {
            throw new IllegalArgumentException("Unsupported CSS color: " + foregroundCss + " / " + backgroundCss);
        }
        return contrastRatio(fg.rgb(), bg.rgb());
    }

    /**
     * WCAG 2.2 SC 1.4.3 large-text definition: {@code >= 24px} (18pt), or {@code >= 18.66px} (14pt) and bold ({@code >= 700}).
     */
    public static boolean isLargeText(Double fontSizePx, String fontWeight) {
        double size = fontSizePx != null ? fontSizePx : 16.0;
        int weight = parseFontWeight(fontWeight);
        return size >= 24.0 || (size >= 18.66 && weight >= 700);
    }

    public static double requiredContrast(Double fontSizePx, String fontWeight) {
        return isLargeText(fontSizePx, fontWeight) ? 3.0 : 4.5;
    }

    public static String formatRatio(double ratio) {
        return String.format(Locale.ROOT, "%.2f:1", ratio);
    }

    /**
     * Deterministic nearest-color WCAG 2.2 AA Auto-Contrast Solver.
     * <p>
     * Searches along both the darkening axis (toward {@code #000000}) and lightening axis
     * (toward {@code #ffffff}) via binary search to preserve the author's hue direction while
     * selecting the smallest RGB shift that satisfies {@code contrastRatio >= targetRatio}.
     */
    public static ContrastSuggestion suggestAaCompliantColor(Rgb foreground, Rgb background, double targetRatio) {
        double current = contrastRatio(foreground, background);
        if (current >= targetRatio) {
            return new ContrastSuggestion(foreground, current);
        }

        Rgb darkened = searchToward(foreground, new Rgb(0, 0, 0), background, targetRatio);
        Rgb lightened = searchToward(foreground, new Rgb(255, 255, 255), background, targetRatio);

        if (darkened != null && lightened != null) {
            double distDark = colorDistanceSq(foreground, darkened);
            double distLight = colorDistanceSq(foreground, lightened);
            Rgb chosen = distDark <= distLight ? darkened : lightened;
            return new ContrastSuggestion(chosen, contrastRatio(chosen, background));
        }
        if (darkened != null) {
            return new ContrastSuggestion(darkened, contrastRatio(darkened, background));
        }
        if (lightened != null) {
            return new ContrastSuggestion(lightened, contrastRatio(lightened, background));
        }

        // Fallback (for targets > 4.58 such as AAA 7:1 on mid-gray): pick higher-contrast extreme
        Rgb black = new Rgb(0, 0, 0);
        Rgb white = new Rgb(255, 255, 255);
        double blackRatio = contrastRatio(black, background);
        double whiteRatio = contrastRatio(white, background);
        return blackRatio >= whiteRatio
                ? new ContrastSuggestion(black, blackRatio)
                : new ContrastSuggestion(white, whiteRatio);
    }

    private static Rgb searchToward(Rgb start, Rgb target, Rgb background, double minRatio) {
        if (contrastRatio(target, background) < minRatio) {
            return null;
        }
        double lo = 0.0;
        double hi = 1.0;
        Rgb best = target;
        for (int iter = 0; iter < 20; iter++) {
            double mid = (lo + hi) * 0.5;
            Rgb candidate = lerp(start, target, mid);
            if (contrastRatio(candidate, background) >= minRatio) {
                best = candidate;
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return best;
    }

    private static Rgb lerp(Rgb a, Rgb b, double t) {
        int r = clampInt((int) Math.round(a.r() + (b.r() - a.r()) * t));
        int g = clampInt((int) Math.round(a.g() + (b.g() - a.g()) * t));
        int bl = clampInt((int) Math.round(a.b() + (b.b() - a.b()) * t));
        return new Rgb(r, g, bl);
    }

    private static double colorDistanceSq(Rgb a, Rgb b) {
        double dr = a.r() - b.r();
        double dg = a.g() - b.g();
        double db = a.b() - b.b();
        return dr * dr + dg * dg + db * db;
    }

    private static int parseFontWeight(String fontWeight) {
        if (fontWeight == null || fontWeight.isBlank()) {
            return 400;
        }
        String token = fontWeight.trim().toLowerCase(Locale.ROOT);
        if (token.endsWith("!important")) {
            token = token.substring(0, token.length() - "!important".length()).trim();
        }
        if (token.equals("bold") || token.equals("bolder")) {
            return 700;
        }
        try {
            return (int) Math.round(Double.parseDouble(token));
        } catch (NumberFormatException ignored) {
            return 400;
        }
    }

    private static Integer parseChannel(String raw) {
        String s = raw.trim();
        try {
            if (s.endsWith("%")) {
                double pct = Double.parseDouble(s.substring(0, s.length() - 1).trim());
                return clampInt((int) Math.round(pct * 255.0 / 100.0));
            }
            return clampInt((int) Math.round(Double.parseDouble(s)));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Double parseAlphaToken(String raw) {
        String s = raw.trim();
        try {
            if (s.endsWith("%")) {
                return Double.parseDouble(s.substring(0, s.length() - 1).trim()) / 100.0;
            }
            return Double.parseDouble(s);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static int clampInt(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
