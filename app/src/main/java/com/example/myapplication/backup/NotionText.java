package com.example.myapplication.backup;

import com.example.myapplication.util.Texts;

import java.util.ArrayList;
import java.util.List;

/** 노션 MCP가 주고받는 글을 다듬는다. 안드로이드 클래스를 쓰지 않아 폰 없이 테스트할 수 있다. */
public final class NotionText {
    private NotionText() {
    }

    private static final String CONTENT_START = "<content>";
    private static final String CONTENT_END = "</content>";

    /**
     * notion-fetch 결과에서 페이지 내용만 꺼낸다. 앞뒤에는 주소와 속성이 붙어 있다.
     *
     * <p>표시를 못 찾으면 전체를 돌려준다. 그러면 사용자가 고친 페이지로 보일 수는 있어도 덮어쓰지는 않는다.
     */
    public static String contentOf(String fetched) {
        int start = fetched.indexOf(CONTENT_START);
        int end = fetched.lastIndexOf(CONTENT_END);
        if (start < 0 || end < start) {
            return fetched.trim();
        }
        return fetched.substring(start + CONTENT_START.length(), end).trim();
    }

    /**
     * 글의 끝부분 중 글 전체에서 한 번만 나오는 가장 짧은 줄 묶음.
     *
     * <p>노션 MCP에는 '끝에 붙이기'가 없고 '찾아 바꾸기'만 있다. 찾을 글이 두 군데면 거절당해서, 마지막 줄부터 한
     * 줄씩 늘려 가며 하나뿐인 곳을 찾는다.
     */
    public static String uniqueTail(String content) {
        String text = Texts.trimEnd(content);
        int start = text.length();
        while (start > 0) {
            start = text.lastIndexOf('\n', start - 2) + 1;
            String tail = text.substring(start);
            if (!Texts.isBlank(tail) && text.indexOf(tail) == start) {
                return tail;
            }
        }
        return text;
    }

    /** 서버가 보낸 이벤트 스트림(SSE)에서 이벤트마다 data를 이어 붙여 돌려준다. */
    public static List<String> eventData(String stream) {
        List<String> events = new ArrayList<>();
        StringBuilder data = new StringBuilder();
        for (String line : stream.split("\r\n|\r|\n", -1)) {
            if (line.startsWith("data:")) {
                if (data.length() > 0) {
                    data.append('\n');
                }
                String value = line.substring("data:".length());
                data.append(value.startsWith(" ") ? value.substring(1) : value);
            } else if (line.isEmpty() && data.length() > 0) {
                events.add(data.toString());
                data.setLength(0);
            }
        }
        if (data.length() > 0) {
            events.add(data.toString());
        }
        return events;
    }
}
