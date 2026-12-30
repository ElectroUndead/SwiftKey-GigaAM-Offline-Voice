package app.morphe.extension.swiftkey.mods.tts;

import java.util.regex.Pattern;

/**
 * Cleans text for natural TTS playback by removing URLs, Markdown syntax, and emoji symbols
 * while preserving letters, numbers, punctuation, and stress marks.
 */
public final class TtsTextCleaner {
    private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]]+)\\]\\((https?://[^\\s)]+|www\\.[^\\s)]+)\\)");
    private static final Pattern URL_PATTERN = Pattern.compile("(?i)(?:https?://|www\\.)\\S+");
    private static final Pattern CODE_FENCE = Pattern.compile("```[\\s\\S]*?```");
    private static final Pattern INLINE_CODE = Pattern.compile("`([^`]+)`");
    private static final Pattern MD_EMPHASIS = Pattern.compile("(\\*\\*|__|~~|\\*)");
    private static final Pattern MD_LINE_PREFIX = Pattern.compile("(?m)^\\s*(?:#{1,6}\\s+|>+\\s*|[-*•]\\s+)");
    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]{2,}");
    private static final Pattern MULTI_NEWLINE = Pattern.compile("\\n{3,}");

    private TtsTextCleaner() {}

    /**
     * Cleans raw text for speech. Falls back to the original trimmed text if cleaning
     * would leave nothing to speak (e.g. a URL-only or emoji-only snippet).
     */
    public static String cleanForSpeech(String raw) {
        if (raw == null) return "";
        String original = raw.trim();
        if (original.isEmpty()) return "";

        String s = original;
        // Replace markdown links [label](url) with just the human-readable label
        s = MD_LINK.matcher(s).replaceAll("$1");
        // Drop raw URLs
        s = URL_PATTERN.matcher(s).replaceAll(" ");
        // Drop fenced code blocks & unwrap inline code
        s = CODE_FENCE.matcher(s).replaceAll(" ");
        s = INLINE_CODE.matcher(s).replaceAll("$1");
        // Strip markdown headings/quotes/bullets and emphasis markers
        s = MD_LINE_PREFIX.matcher(s).replaceAll("");
        s = MD_EMPHASIS.matcher(s).replaceAll("");
        // Strip emoji / pictographs while keeping Cyrillic, Latin, digits, punctuation, and stress marks
        s = stripEmojis(s);
        // Normalize whitespace
        s = MULTI_SPACE.matcher(s).replaceAll(" ");
        s = MULTI_NEWLINE.matcher(s).replaceAll("\n\n");
        s = s.trim();

        return s.isEmpty() ? original : s;
    }

    private static String stripEmojis(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        int len = s.length();
        int i = 0;
        while (i < len) {
            int cp = s.codePointAt(i);
            int charCount = Character.charCount(cp);
            if (!isEmojiCodePoint(cp)) {
                sb.appendCodePoint(cp);
            }
            i += charCount;
        }
        return sb.toString();
    }

    private static boolean isEmojiCodePoint(int cp) {
        // Variation selectors & Zero-Width Joiner
        if (cp == 0xFE0E || cp == 0xFE0F || cp == 0x200D || cp == 0x20E3) return true;
        // Supplementary pictographs, emoticons, transport, flags, supplemental symbols
        if (cp >= 0x1F000 && cp <= 0x1FAFF) return true;
        // Regional indicators
        if (cp >= 0x1F1E6 && cp <= 0x1F1FF) return true;
        // Skin tone modifiers
        if (cp >= 0x1F3FB && cp <= 0x1F3FF) return true;
        // Misc technical / dingbats / misc symbols (keep arrows, math, punctuation, currency)
        if (cp >= 0x2600 && cp <= 0x27BF) return true;
        if (cp >= 0x23E9 && cp <= 0x23FA) return true;
        return false;
    }
}
