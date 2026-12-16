package com.example.myapplication.util;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 웹 페이지의 특정 문장으로 바로 가는 링크를 만든다. 주소 뒤에 {@code #:~:text=앞문맥-,문장,-뒤문맥}을 붙이는
 * Text Fragment 문법이고 크롬, 사파리, 엣지가 알아듣는다.
 *
 * <p>브라우저는 앞문맥의 시작과 뒤문맥의 끝이 단어 경계에 맞아야 문장을 찾는다. 저장된 문맥은 32자에서 잘려 바깥쪽
 * 단어가 토막 났을 수 있으므로 그 단어는 버린다.
 */
public final class TextFragments {
    private TextFragments() {
    }

    /** 이보다 긴 문장은 '처음 몇 단어,마지막 몇 단어'로 줄인다 */
    private static final int MAX_EXACT = 80;
    /** 줄일 때 앞뒤로 남기는 단어 수 */
    private static final int RANGE_WORDS = 4;
    /** 링크에 넣는 앞뒤 문맥의 단어 수. 길면 주소가 길어지고 다른 문단까지 걸쳐 못 찾기 쉽다 */
    private static final int CONTEXT_WORDS = 3;
    /** 문맥이 이 길이 이상이면 32자에서 잘린 것으로 본다 (저장할 때 양끝 공백이 최대 2자 지워진다) */
    private static final int CUT_LENGTH = 30;

    /** 짧은 링크: 이보다 단어가 많으면 '처음 3단어,마지막 2단어'로 */
    private static final int SHORT_MAX_WORDS = 5;
    /** 짧은 링크: 이보다 짧은 구절은 같은 말이 또 있을 수 있어 앞뒤 문맥을 붙인다 */
    private static final int SHORT_NEEDS_CONTEXT = 12;

    private static final String DIRECTIVE = ":~:";
    private static final String HEX = "0123456789ABCDEF";

    /** 그 문장으로 바로 가는 링크. 주소나 문장이 없으면 "" */
    public static String link(String url, String text, String prefix, String suffix) {
        String quote = Texts.collapseSpaces(text);
        if (quote.isEmpty()) return "";
        return attach(url, Collections.singletonList(directive(quote, prefix, suffix)));
    }

    /** 주소 뒤에 text= 조각들을 붙인다. 여러 개면 브라우저가 모두 표시하고 첫 문장으로 스크롤한다 */
    public static String attach(String url, List<String> directives) {
        if (Texts.isBlank(url)) return "";
        String base = url.trim();
        int directive = base.indexOf(DIRECTIVE); // 크롬에서 공유한 주소에는 이미 붙어 있을 수 있다
        if (directive >= 0) base = base.substring(0, directive);
        if (directives.isEmpty()) return base;
        return base + (base.indexOf('#') >= 0 ? "" : "#") + DIRECTIVE
                + "text=" + String.join("&text=", directives);
    }

    private static String directive(String quote, String prefix, String suffix) {
        String[] words = quote.split(" ");
        int n = Math.min(RANGE_WORDS, words.length / 2);
        if (quote.length() > MAX_EXACT && n > 0) {
            return range(quote, words, n, n, suffix, false);
        }
        String before = contextBefore(prefix, CONTEXT_WORDS);
        String after = contextAfter(suffix, CONTEXT_WORDS);
        return (before.isEmpty() ? "" : encode(before) + "-,")
                + encode(quote)
                + (after.isEmpty() ? "" : ",-" + encode(after));
    }

    /**
     * 메신저에 그대로 보이는 주소용 짧은 조각. 한글은 인코딩하지 않는다 (한 글자가 9자로 늘어난다).
     * 주소를 열 때 브라우저가 알아서 인코딩한다.
     */
    public static String shortDirective(String text, String prefix, String suffix) {
        String quote = Texts.collapseSpaces(text);
        if (quote.isEmpty()) return "";
        String[] words = quote.split(" ");
        if (words.length > SHORT_MAX_WORDS) return range(quote, words, 3, 2, suffix, true);

        boolean ambiguous = quote.length() < SHORT_NEEDS_CONTEXT;
        String before = ambiguous ? contextBefore(prefix, 1) : "";
        String after = ambiguous || endsInsideWord(quote, suffix) ? contextAfter(suffix, 1) : "";
        return (before.isEmpty() ? "" : encode(before, true) + "-,")
                + encode(quote, true)
                + (after.isEmpty() ? "" : ",-" + encode(after, true));
    }

    /** '처음 몇 단어,마지막 몇 단어' (필요하면 뒤문맥 한 단어) */
    private static String range(String quote, String[] words, int head, int tail, String suffix, boolean keepHangul) {
        String start = join(words, 0, head);
        // 끝 단어들이 문장 안에서 먼저 한 번 더 나오면 거기서 끊기므로, 한 번만 나올 때까지 늘린다
        while (head + tail < words.length
                && quote.indexOf(join(words, words.length - tail, words.length), start.length())
                < quote.length() - join(words, words.length - tail, words.length).length()) {
            tail++;
        }
        String after = endsInsideWord(quote, suffix) ? contextAfter(suffix, 1) : "";
        return encode(start, keepHangul) + ","
                + encode(join(words, words.length - tail, words.length), keepHangul)
                + (after.isEmpty() ? "" : ",-" + encode(after, keepHangul));
    }

    /**
     * 문장이 단어 중간에서 끝났을 수 있는지 (예: "강화" 까지만 칠했는데 원문은 "강화에").
     * 이때는 뒤문맥이 있어야 브라우저가 단어 중간에서 끝나는 것을 허락한다.
     * 저장된 뒤문맥은 앞 공백이 지워져 있어, 둘 다 글자로 이어지면 그럴 수 있다고 본다.
     */
    private static boolean endsInsideWord(String quote, String suffix) {
        String s = Texts.collapseSpaces(suffix);
        return !s.isEmpty() && Character.isLetterOrDigit(quote.charAt(quote.length() - 1))
                && Character.isLetterOrDigit(s.charAt(0));
    }

    /** 앞문맥에서 문장에 가까운 몇 단어 (맨 앞의 잘린 단어는 뺀다) */
    private static String contextBefore(String prefix, int count) {
        String p = Texts.collapseSpaces(prefix);
        if (p.isEmpty()) return "";
        String[] words = p.split(" ");
        int first = p.length() >= CUT_LENGTH ? 1 : 0;
        return join(words, Math.max(first, words.length - count), words.length);
    }

    /** 뒤문맥에서 문장에 가까운 몇 단어 (맨 뒤의 잘린 단어는 뺀다) */
    private static String contextAfter(String suffix, int count) {
        String s = Texts.collapseSpaces(suffix);
        if (s.isEmpty()) return "";
        String[] words = s.split(" ");
        int last = s.length() >= CUT_LENGTH ? words.length - 1 : words.length;
        return join(words, 0, Math.min(last, count));
    }

    private static String join(String[] words, int from, int to) {
        return String.join(" ", Arrays.asList(words).subList(from, to));
    }

    /**
     * 퍼센트 인코딩 (UTF-8). 영문자·숫자만 그대로 둔다.
     * '-' ',' '&'는 이 문법의 구분 기호이고, 끝의 '.'이나 ')'는 메신저가 링크에서 빼 버리기 때문이다.
     */
    private static String encode(String s) {
        return encode(s, false);
    }

    /** keepHangul이면 한글 글자도 그대로 둔다 */
    private static String encode(String s, boolean keepHangul) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            boolean plain = (cp >= 'a' && cp <= 'z') || (cp >= 'A' && cp <= 'Z') || (cp >= '0' && cp <= '9')
                    || (keepHangul && cp >= '가' && cp <= '힣');
            if (plain) {
                out.append((char) cp);
                continue;
            }
            for (byte b : new String(Character.toChars(cp)).getBytes(StandardCharsets.UTF_8)) {
                out.append('%').append(HEX.charAt((b >> 4) & 0xF)).append(HEX.charAt(b & 0xF));
            }
        }
        return out.toString();
    }
}
