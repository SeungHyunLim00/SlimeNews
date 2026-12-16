package com.example.myapplication.util;

/**
 * 문자열 도우미.
 * (String.isBlank()·strip() 같은 Java 11 메서드는 안드로이드 13 미만 기기에 없어서 직접 만든다)
 */
public final class Texts {
    private Texts() {
    }

    public static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    /** 줄바꿈·연속 공백을 한 칸으로 접고 양끝을 자른다 (null 이면 "") */
    public static String collapseSpaces(String s) {
        return s == null ? "" : s.replaceAll("[\\s\u00A0]+", " ").trim();
    }

    /** 오른쪽 공백만 지운다 */
    public static String trimEnd(String s) {
        int end = s.length();
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) end--;
        return s.substring(0, end);
    }

    /** 왼쪽에서 chars 에 들어 있는 글자들을 지운다 */
    public static String trimStart(String s, String chars) {
        int start = 0;
        while (start < s.length() && chars.indexOf(s.charAt(start)) >= 0) start++;
        return s.substring(start);
    }

    /** 앞에서 n 글자 (짧으면 전체) */
    public static String take(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n);
    }

    /** 대소문자 무시 포함 여부 */
    public static boolean containsIgnoreCase(String text, String part) {
        return text.toLowerCase(java.util.Locale.ROOT).contains(part.toLowerCase(java.util.Locale.ROOT));
    }
}
