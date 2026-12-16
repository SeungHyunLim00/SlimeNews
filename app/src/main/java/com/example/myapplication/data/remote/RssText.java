package com.example.myapplication.data.remote;

import com.example.myapplication.util.Texts;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** 피드에 든 HTML에서 목록에 보여 줄 짧은 요약을 뽑는다. */
public final class RssText {

    private static final int SUMMARY_MAX = 300;

    /** 문장 중간에 끼어 있어도 문단을 끊지 않는 태그 */
    private static final Set<String> INLINE_TAGS =
            new HashSet<>(Arrays.asList("b", "strong", "i", "em", "span", "a", "u", "font"));

    private static final Pattern CAPTION = Pattern.compile("^\\((사진|영상|그래픽|자료|화면|출처)[^)]*\\)$");

    private RssText() {
    }

    /**
     * HTML을 문단으로 나눈다. p 태그가 없고 br로만 줄을 바꾼 기사도 있어서, p 밖에 흩어진 글자도
     * 원래 순서대로 모은다.
     *
     * @param strict 사진 설명이나 저작권 문구 같은 문단을 빼려면 true
     */
    public static List<String> paragraphs(String html, boolean strict) {
        Element body = Jsoup.parseBodyFragment(html).body();
        List<String> blocks = new ArrayList<>();
        StringBuilder loose = new StringBuilder();
        for (Node node : body.childNodes()) {
            if (node instanceof TextNode text) {
                loose.append(text.text());
            } else if (node instanceof Element el && INLINE_TAGS.contains(el.tagName())) {
                loose.append(el.text());
            } else {
                // br, img, div 등. 여기서 문단이 끊긴다.
                flush(loose, blocks);
                if (node instanceof Element el && el.tagName().equals("p")) {
                    blocks.add(el.text());
                }
            }
        }
        flush(loose, blocks);
        if (blocks.isEmpty()) {
            blocks.add(body.text());
        }

        Set<String> result = new LinkedHashSet<>(); // 같은 문단이 두 번 들어 있는 피드가 있다
        for (String block : blocks) {
            String p = block.replace(' ', ' ').trim();
            if (p.length() < 2) {
                continue;
            }
            if (!strict) {
                result.add(Texts.trimStart(p, "▲ "));
            } else if (isArticleText(p)) {
                result.add(p);
            }
        }
        return new ArrayList<>(result);
    }

    private static void flush(StringBuilder loose, List<String> blocks) {
        if (!Texts.isBlank(loose.toString())) {
            blocks.add(loose.toString());
        }
        loose.setLength(0);
    }

    /** 앱 설치 안내(▶), 저작권 문구(ⓒ), 사진 설명(▲)이 아닌 진짜 기사 문장인지 */
    static boolean isArticleText(String text) {
        return !text.startsWith("▶")
                && !text.startsWith("ⓒ")
                && !text.startsWith("▲")
                && !text.startsWith("※")
                && !text.contains("무단복제")
                && !text.contains("무단 전재")
                && !CAPTION.matcher(text).matches();
    }

    /** 300자 안에서 되도록 문장이 끝나는 곳을 찾아 자른다. */
    public static String shorten(String text) {
        String t = text.replaceAll("\\s+", " ").trim();
        if (t.length() <= SUMMARY_MAX) {
            return t;
        }
        String cut = t.substring(0, SUMMARY_MAX);
        int end = Math.max(cut.lastIndexOf(". "), cut.lastIndexOf("다."));
        if (end < SUMMARY_MAX / 3) {
            // 너무 앞에서 끊기면 내용이 거의 남지 않으니 그냥 줄인다.
            return Texts.trimEnd(cut) + "…";
        }
        boolean endsWithDa = cut.charAt(end) == '다';
        return cut.substring(0, end + 1).trim() + (endsWithDa ? "." : "");
    }
}
