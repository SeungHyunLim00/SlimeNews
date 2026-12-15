package com.example.myapplication.util;

import androidx.annotation.Nullable;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 원문 화면에서 "지금 보고 있는 페이지가 그 기사인지" 판단하는 도우미 */
public final class ArticleUrls {
    private ArticleUrls() {
    }

    private static final Pattern DIGITS = Pattern.compile("\\d+");

    /**
     * 두 주소가 같은 기사 페이지인지.
     * - 쿼리(?utm=…)·해시(#…)·끝의 / 만 다르면 같은 기사
     * - 같은 언론사의 PC/모바일 주소에 같은 기사 번호(8자리 이상)가 있으면 같은 기사
     *   (예: www.segye.com/newsView/20261214513469 ↔ m.segye.com/view/20261214513469)
     */
    public static boolean sameDocument(String a, @Nullable String b) {
        if (b == null) return false;
        if (docKey(a).equals(docKey(b))) return true;
        String siteA = site(a);
        String idA = articleNumber(a);
        return siteA != null && siteA.equals(site(b)) && idA.length() >= 8 && idA.equals(articleNumber(b));
    }

    /** 쿼리·해시·끝의 /·http(s):// 를 뗀 주소 */
    static String docKey(String url) {
        String u = url;
        int hash = u.indexOf('#');
        if (hash >= 0) u = u.substring(0, hash);
        int query = u.indexOf('?');
        if (query >= 0) u = u.substring(0, query);
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        if (u.startsWith("https://")) u = u.substring(8);
        else if (u.startsWith("http://")) u = u.substring(7);
        return u;
    }

    /** 언론사 주소 (www. / m. / mobile. 을 뗀 호스트). 예: m.segye.com → segye.com */
    @Nullable
    static String site(String url) {
        try {
            String host = new URI(url).getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.ROOT);
            for (String prefix : new String[]{"www.", "m.", "mobile."}) {
                if (host.startsWith(prefix)) return host.substring(prefix.length());
            }
            return host;
        } catch (Exception e) {
            return null;
        }
    }

    /** 주소 경로에서 가장 긴 숫자 (보통 기사 번호) */
    static String articleNumber(String url) {
        Matcher m = DIGITS.matcher(docKey(url));
        String longest = "";
        while (m.find()) {
            if (m.group().length() > longest.length()) longest = m.group();
        }
        return longest;
    }
}
