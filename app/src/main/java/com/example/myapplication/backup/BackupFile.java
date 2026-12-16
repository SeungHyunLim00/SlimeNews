package com.example.myapplication.backup;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 백업용 .md 파일을 이어 쓴다.
 *
 * <p>기사마다 화면에 안 보이는 주석으로 감싸 두고 다음 백업 때 그 구간만 고친다. 새 기사는 맨 위에 넣고,
 * 바뀐 기사는 그 구간만 새로 쓴다. 사용자가 직접 고친 기사는 덮어쓰지 않고 새로 칠한 문장만 구간 끝에 붙인다.
 * 앱에서 지운 기사나 주석 밖에 적은 메모는 건드리지 않는다.
 *
 * <p>글만 다루므로 안드로이드 없이 테스트할 수 있다.
 */
public final class BackupFile {
    private BackupFile() {
    }

    private static final String HEADER_KEY = "header";

    public record Result(String text, int added, int updated) {
    }

    public static Result merge(String existing, String header, List<BackupItem> items) {
        String text = existing == null ? "" : existing.replace("\r\n", "\n");

        // 머리말 (마지막 백업 날짜 등). 사용자가 지웠으면 맨 위에 다시 만든다
        Block head = find(text, HEADER_KEY);
        String headBlock = wrap(HEADER_KEY, header, "");
        text = head == null ? headBlock + (text.isEmpty() ? "" : "\n" + text) : head.replaceIn(text, headBlock);

        int added = 0;
        int updated = 0;
        StringBuilder fresh = new StringBuilder();
        for (BackupItem item : items) {
            String content = item.heading() + item.body();
            Block old = find(text, item.key());
            if (old == null) {
                if (text.contains(startMark(item.key()))) continue; // 끝 주석이 지워졌다. 어디까지가 이 기사인지 몰라 건드리지 않는다.
                fresh.append('\n').append(wrap(item.key(), content, joinIds(item.quotes().keySet())));
                added++;
            } else if (old.inner.equals(content)) {
                continue;
            } else if (BackupItem.hash(old.inner).equals(old.hash)) {
                text = old.replaceIn(text, wrap(item.key(), content, joinIds(item.quotes().keySet())));
                updated++;
            } else {
                String extra = newQuotes(item, parseIds(old.ids));
                if (extra.isEmpty()) continue;
                Set<Long> ids = parseIds(old.ids);
                ids.addAll(item.quotes().keySet());
                // 해시를 새로 쓰면 다음 백업 때 사용자가 고친 기사인 줄 모르고 덮어쓴다.
                text = old.replaceIn(text, startMark(item.key()) + old.hash + " " + joinIds(ids) + " -->\n"
                        + old.inner + extra + endMark(item.key()));
                updated++;
            }
        }
        if (fresh.length() > 0) {
            int at = find(text, HEADER_KEY).end;
            text = text.substring(0, at) + fresh + text.substring(at);
        }
        return new Result(text, added, updated);
    }

    /** 아직 백업하지 않은 문장들의 마크다운 */
    static String newQuotes(BackupItem item, Set<Long> known) {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Long, String> q : item.quotes().entrySet()) {
            if (!known.contains(q.getKey())) out.append('\n').append(q.getValue());
        }
        return out.toString();
    }

    static String joinIds(Set<Long> ids) {
        List<String> parts = new ArrayList<>();
        for (Long id : ids) parts.add(String.valueOf(id));
        return String.join(",", parts);
    }

    static Set<Long> parseIds(String s) {
        Set<Long> ids = new LinkedHashSet<>();
        for (String part : s.split(",")) {
            if (!part.isEmpty()) ids.add(Long.parseLong(part));
        }
        return ids;
    }

    // 주석으로 감싼 구간

    private static String startMark(String key) {
        return "<!-- slimenews:" + key + " ";
    }

    private static String endMark(String key) {
        return "<!-- /slimenews:" + key + " -->\n";
    }

    private static String wrap(String key, String content, String ids) {
        return startMark(key) + BackupItem.hash(content) + " " + ids + " -->\n" + content + endMark(key);
    }

    private record Block(int start, int end, String hash, String ids, String inner) {
        String replaceIn(String text, String block) {
            return text.substring(0, start) + block + text.substring(end);
        }
    }

    private static Block find(String text, String key) {
        Matcher m = Pattern.compile(Pattern.quote(startMark(key)) + "([0-9a-f]{12}) ([0-9,]{0,20000}) -->\n").matcher(text);
        if (!m.find()) return null;
        String mark = endMark(key).trim();
        int close = text.indexOf(mark, m.end());
        if (close < 0) return null;
        int end = close + mark.length();
        if (end < text.length() && text.charAt(end) == '\n') end++;
        return new Block(m.start(), end, m.group(1), m.group(2), text.substring(m.end(), close));
    }
}
