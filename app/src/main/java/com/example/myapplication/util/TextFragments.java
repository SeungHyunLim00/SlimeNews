package com.example.myapplication.util;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * 웹 페이지의 특정 문장으로 바로 가는 링크 (Text Fragment, 크롬·사파리·엣지 지원).
 * 형식: {주소}#:~:text={앞문맥}-,{문장},-{뒤문맥}
 *
 * 브라우저는 앞문맥의 시작과 뒤문맥의 끝이 단어 경계에 맞아야 문장을 찾는다.
 * 저장된 문맥은 32자에서 잘려 바깥쪽 단어가 토막 나 있을 수 있으므로 그 단어는 버린다.
 */
public final class TextFragments {
    private TextFragments() {
    }

    /** 이보다 긴 문장은 '처음 몇 단어,마지막 몇 단어' 로 줄인다 */
    private static final int MAX_EXACT = 80;
    /** 줄일 때 앞뒤로 남기는 단어 수 */
    private static final int RANGE_WORDS = 4;
    /** 링크에 넣는 앞뒤 문맥의 단어 수. 길면 주소가 길어지고 다른 문단까지 걸쳐 못 찾기 쉽다 */
    private static final int CONTEXT_WORDS = 3;
    /** 문맥이 이 길이 이상이면 32자에서 잘린 것으로 본다 (저장할 때 양끝 공백이 최대 2자 지워진다) */
    private static final int CUT_LENGTH = 30;

    private static final String DIRECTIVE = ":~:";
    private static final String HEX = "0123456789ABCDEF";

    /** 그 문장으로 바로 가는 링크. 주소나 문장이 없으면 "" */
    public static String link(String url, String text, String prefix, String suffix) {
        if (Texts.isBlank(url)) return "";
        String quote = Texts.collapseSpaces(text);
        if (quote.isEmpty()) return "";

        String base = url.trim();
        int directive = base.indexOf(DIRECTIVE); // 크롬에서 공유한 주소에는 이미 붙어 있을 수 있다
        if (directive >= 0) base = base.substring(0, directive);
        return base + (base.indexOf('#') >= 0 ? "" : "#") + DIRECTIVE + "text=" + directive(quote, prefix, suffix);
    }

    private static String directive(String quote, String prefix, String suffix) {
        String[] words = quote.split(" ");
        int n = Math.min(RANGE_WORDS, words.length / 2);
        if (quote.length() > MAX_EXACT && n > 0) {
            return encode(join(words, 0, n)) + "," + encode(join(words, words.length - n, words.length));
        }
        String before = contextBefore(prefix);
        String after = contextAfter(suffix);
        return (before.isEmpty() ? "" : encode(before) + "-,")
                + encode(quote)
                + (after.isEmpty() ? "" : ",-" + encode(after));
    }

    /** 앞문맥에서 문장에 가까운 몇 단어 (맨 앞의 잘린 단어는 뺀다) */
    private static String contextBefore(String prefix) {
        String p = Texts.collapseSpaces(prefix);
        if (p.isEmpty()) return "";
        String[] words = p.split(" ");
        int first = p.length() >= CUT_LENGTH ? 1 : 0;
        return join(words, Math.max(first, words.length - CONTEXT_WORDS), words.length);
    }

    /** 뒤문맥에서 문장에 가까운 몇 단어 (맨 뒤의 잘린 단어는 뺀다) */
    private static String contextAfter(String suffix) {
        String s = Texts.collapseSpaces(suffix);
        if (s.isEmpty()) return "";
        String[] words = s.split(" ");
        int last = s.length() >= CUT_LENGTH ? words.length - 1 : words.length;
        return join(words, 0, Math.min(last, CONTEXT_WORDS));
    }

    private static String join(String[] words, int from, int to) {
        return String.join(" ", Arrays.asList(words).subList(from, to));
    }

    /**
     * 퍼센트 인코딩 (UTF-8). 영문자·숫자만 그대로 둔다.
     * '-' ',' '&' 는 이 문법의 구분 기호이고, 끝의 '.' 이나 ')' 는 메신저가 링크에서 빼 버리기 때문이다.
     */
    static String encode(String s) {
        StringBuilder out = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) {
                out.append((char) c);
            } else {
                out.append('%').append(HEX.charAt(c >> 4)).append(HEX.charAt(c & 0xF));
            }
        }
        return out.toString();
    }
}
