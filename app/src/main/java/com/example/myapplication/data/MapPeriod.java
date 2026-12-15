package com.example.myapplication.data;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

/** 버블 지도 기간 필터 */
public enum MapPeriod {
    TODAY("오늘"),
    WEEK("이번 주");

    public final String label;

    MapPeriod(String label) {
        this.label = label;
    }

    /** 기간이 시작되는 시각 (오늘 0시 / 이번 주 월요일 0시, 기기 시간대 기준) */
    public long startMillis(long now, ZoneId zone) {
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        LocalDate start = this == TODAY ? today : today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return start.atStartOfDay(zone).toInstant().toEpochMilli();
    }
}
