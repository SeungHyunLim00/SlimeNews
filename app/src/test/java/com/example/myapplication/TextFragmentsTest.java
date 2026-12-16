package com.example.myapplication;

import static org.junit.Assert.assertEquals;

import com.example.myapplication.util.TextFragments;

import org.junit.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** 원문의 그 문장으로 가는 링크 (#:~:text=…) */
public class TextFragmentsTest {

    private static final String URL = "https://news.example.com/a/1";

    /** 링크를 읽기 쉽게 되돌린다 */
    private static String decoded(String link) throws Exception {
        return URLDecoder.decode(link, StandardCharsets.UTF_8.name());
    }

    private static String cs(int n) {
        StringBuilder s = new StringBuilder();
        while (s.length() < n) s.append('c');
        return s.toString();
    }

    @Test
    public void addsContextAroundTheSentence() throws Exception {
        assertEquals(URL + "#:~:text=앞 문맥-,칠한 문장,-뒤 문맥",
                decoded(TextFragments.link(URL, "칠한 문장", "앞 문맥", "뒤 문맥")));
    }

    @Test
    public void leavesOutEmptyContext() {
        assertEquals(URL + "#:~:text=abc", TextFragments.link(URL, "abc", "", null));
        assertEquals(URL + "#:~:text=p-,abc", TextFragments.link(URL, "abc", "p", " "));
        assertEquals(URL + "#:~:text=abc,-s", TextFragments.link(URL, "abc", "", "s"));
    }

    @Test
    public void encodesSyntaxCharactersAndSpaces() {
        assertEquals(URL + "#:~:text=A%2DB%2C%20C%26D%20100%25%2E",
                TextFragments.link(URL, "A-B, C&D 100%.", "", ""));
        assertEquals(URL + "#:~:text=%EA%B0%80", TextFragments.link(URL, "가", "", ""));
        assertEquals(URL + "#:~:text=%F0%9F%98%80", TextFragments.link(URL, "😀", "", ""));
    }

    @Test
    public void dropsWordsCutAt32Characters() throws Exception {
        // 저장된 문맥은 32자에서 잘린 뒤 양끝 공백이 지워진다 ("행은", "전망" 은 토막 난 단어)
        String prefix = "행은 지난해 같은 기간보다 수출이 크게 늘었다고 밝혔다.";
        String suffix = "전문가들은 내년에도 이런 흐름이 계속 이어질 것으로 전망";
        assertEquals(31, prefix.length());
        assertEquals(31, suffix.length());
        assertEquals(URL + "#:~:text=크게 늘었다고 밝혔다.-,문장,-전문가들은 내년에도 이런",
                decoded(TextFragments.link(URL, "문장", prefix, suffix)));

        // 남는 단어가 없으면 문맥을 뺀다
        String oneWord = "abcdefghijklmnopqrstuvwxyzabcdef";
        assertEquals(URL + "#:~:text=x", TextFragments.link(URL, "x", oneWord, oneWord));
        assertEquals(URL + "#:~:text=whole-,x,-whole",
                TextFragments.link(URL, "x", "cutcutcutcutcutcutcutcutcu whole", "whole cutcutcutcutcutcutcutcutcu"));
    }

    @Test
    public void shortensLongSentenceToFirstAndLastWords() throws Exception {
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= 30; i++) text.append("단어").append(i).append(' ');
        assertEquals(URL + "#:~:text=단어1 단어2 단어3 단어4,단어27 단어28 단어29 단어30",
                decoded(TextFragments.link(URL, text.toString(), "앞", "”라고 말했다")));
    }

    @Test
    public void keepsSentenceOf80Characters() {
        String text = "a b" + cs(77); // 80자
        assertEquals(URL + "#:~:text=a%20b" + cs(77), TextFragments.link(URL, text, "", ""));
        assertEquals(URL + "#:~:text=a,b" + cs(78), TextFragments.link(URL, text + "c", "", ""));
        // 띄어쓰기가 없으면 줄일 수 없으니 그대로
        assertEquals(URL + "#:~:text=" + cs(90), TextFragments.link(URL, cs(90), "", ""));
    }

    @Test
    public void joinsExistingFragment() {
        assertEquals(URL + "#top:~:text=x", TextFragments.link(URL + "#top", "x", "", ""));
        assertEquals(URL + "#:~:text=x", TextFragments.link(URL + "#", "x", "", ""));
        // 이미 다른 문장을 가리키던 링크는 바꿔 끼운다
        assertEquals(URL + "#:~:text=x", TextFragments.link(URL + "#:~:text=old", "x", "", ""));
        assertEquals(URL + "#top:~:text=x", TextFragments.link(URL + "#top:~:text=old", "x", "", ""));
    }

    @Test
    public void noLinkWithoutAddressOrSentence() {
        assertEquals("", TextFragments.link("", "x", "", ""));
        assertEquals("", TextFragments.link(null, "x", "", ""));
        assertEquals("", TextFragments.link(URL, " \n ", "", ""));
    }

    @Test
    public void longSentenceEndingInsideWordNeedsSuffix() throws Exception {
        // "강화" 까지만 칠했고 원문은 "강화하려는": 뒤문맥이 없으면 브라우저가 못 찾는다
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= 30; i++) text.append("단어").append(i).append(' ');
        assertEquals(URL + "#:~:text=단어1 단어2 단어3 단어4,단어28 단어29 단어30 강화,-하려는",
                decoded(TextFragments.link(URL, text + "강화", "앞", "하려는 움직임이")));
    }

    @Test
    public void shortDirectiveKeepsHangulReadable() {
        assertEquals("러시아의%20군사적%20위협이,기능을%20강화,-하려는",
                TextFragments.shortDirective("러시아의 군사적 위협이 고조되는 가운데 정보기관을 신설하거나 기능을 강화", "기자입니다. 구독", "하려는 움직임이"));
        // 문장 부호로 끝나면 뒤문맥이 필요 없다
        assertEquals("가나다라%20마바사아%20자차카타%2E",
                TextFragments.shortDirective("가나다라 마바사아 자차카타.", "앞", "뒤 문맥"));
        // 짧은 구절은 같은 말이 또 있을 수 있어 앞뒤 한 단어씩
        assertEquals("밝혔다%2E-,공사%20구간은,-모두", TextFragments.shortDirective("공사 구간은", "15일 밝혔다.", "모두 12km"));
    }

    @Test
    public void shortRangeEndIsUniqueInsideSentence() {
        // 마지막 두 단어 "늘고 있다" 가 문장 안에 두 번: 한 번만 나올 때까지 늘린다
        assertEquals("수출이%20크게%20늘고,수입도%20늘고%20있다%2E",
                TextFragments.shortDirective("수출이 크게 늘고 또 늘고 있다. 그리고 수입도 늘고 있다.", "", ""));
    }

    @Test
    public void attachesSeveralDirectives() {
        assertEquals(URL + "#:~:text=a&text=b", TextFragments.attach(URL, java.util.Arrays.asList("a", "b")));
        assertEquals("", TextFragments.attach("", java.util.Arrays.asList("a", "b")));
    }
}
