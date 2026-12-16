package com.example.myapplication.data.remote;

import androidx.annotation.Nullable;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;

/**
 * 피드의 날짜를 읽는다. RSS 표준은 "Mon, 14 Dec 2026 16:26:10 +0900" 꼴이지만 지키지 않는 언론사가 많다.
 */
public final class RssDates {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /** 위에서부터 하나씩 맞춰 본다. */
    private static final List<Format> FORMATS = Arrays.asList(
            s -> ZonedDateTime.parse(s, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant(),
            s -> OffsetDateTime.parse(s).toInstant(),
            korean("yyyy-MM-dd HH:mm:ss"),
            korean("yyyy-MM-dd HH:mm"),
            korean("yyyy.MM.dd HH:mm:ss"));

    private interface Format {
        Instant parse(String text);
    }

    private RssDates() {
    }

    /** 시간대를 적지 않은 날짜는 한국 시간으로 본다. */
    private static Format korean(String pattern) {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(pattern);
        return s -> LocalDateTime.parse(s, formatter).atZone(KST).toInstant();
    }

    /** @return 읽을 수 없으면 지금 시각. 1970년으로 두면 받자마자 오래된 기사로 지워진다 */
    public static long parse(@Nullable String value) {
        if (value != null) {
            // "Mon,14 Dec"처럼 쉼표 뒤를 붙여 쓴 피드가 있다.
            String text = value.trim().replaceAll(",(?=\\S)", ", ");
            for (Format format : FORMATS) {
                try {
                    return format.parse(text).toEpochMilli();
                } catch (DateTimeParseException ignored) {
                    // 다음 모양으로 다시
                }
            }
        }
        return System.currentTimeMillis();
    }
}
