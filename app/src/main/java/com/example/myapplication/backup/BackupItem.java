package com.example.myapplication.backup;

import com.example.myapplication.data.Article;
import com.example.myapplication.data.Highlight;
import com.example.myapplication.data.ScrapExport;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 백업할 기사 하나.
 *
 * @param key     기사를 가리키는 짧은 이름 (기사 id 의 해시)
 * @param heading 파일에 쓸 "## 제목" 줄
 * @param body    제목을 뺀 마크다운
 * @param quotes  하이라이트 id → 그 문장의 마크다운 (사용자가 고친 기사에 새 문장만 덧붙일 때 쓴다)
 */
public record BackupItem(String key, String title, String heading, String body, Map<Long, String> quotes) {

    public static BackupItem of(ScrapExport.Entry entry, ZoneId zone) {
        Article a = entry.article();
        Map<Long, String> quotes = new LinkedHashMap<>();
        for (Highlight h : entry.highlights()) quotes.put(h.id(), ScrapExport.quote(a, h));
        return new BackupItem(hash(a.id()), a.title(), ScrapExport.heading(a), ScrapExport.body(entry, zone), quotes);
    }

    /** 내용이 같은지 비교하는 짧은 해시 (16진수 12자) */
    static String hash(String s) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                out.append(Character.forDigit((digest[i] >> 4) & 0xF, 16)).append(Character.forDigit(digest[i] & 0xF, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // SHA-256 은 모든 기기에 있다
        }
    }
}
