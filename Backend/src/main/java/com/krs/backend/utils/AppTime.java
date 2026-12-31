package com.krs.backend.utils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Single source of truth for Indian Standard Time (IST, Asia/Kolkata, UTC+5:30).
 * Ensures every deadline, countdown, alert, task due date, and activity log timestamp
 * behaves identically regardless of server or browser timezone.
 */
public final class AppTime {

    public static final String IST_ZONE_ID = "Asia/Kolkata";
    public static final String IST_OFFSET_STR = "+05:30";
    public static final ZoneId IST_ZONE = ZoneId.of(IST_ZONE_ID);
    public static final ZoneOffset IST_OFFSET = ZoneOffset.of(IST_OFFSET_STR);
    public static final DateTimeFormatter IST_DISPLAY_DATETIME =
            DateTimeFormatter.ofPattern("dd-MM-yyyy hh:mm a 'IST'");
    public static final DateTimeFormatter IST_DISPLAY_DATE =
            DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private AppTime() {
    }

    public static LocalDateTime nowDateTime() {
        return LocalDateTime.now(IST_ZONE);
    }

    public static LocalDate today() {
        return LocalDate.now(IST_ZONE);
    }

    public static ZonedDateTime nowZoned() {
        return ZonedDateTime.now(IST_ZONE);
    }

    public static OffsetDateTime toIstOffset(LocalDateTime localDateTime) {
        return localDateTime != null ? localDateTime.atZone(IST_ZONE).toOffsetDateTime() : null;
    }

    public static LocalDateTime instantToIst(Instant instant) {
        return instant != null ? LocalDateTime.ofInstant(instant, IST_ZONE) : null;
    }

    /**
     * Exact calendar month addition matching Java LocalDate.plusMonths (clamps day on shorter months).
     * Example: 2026-08-31 + 6 months = 2027-02-28.
     */
    public static LocalDate plusMonthsClamped(LocalDate baseDate, int months) {
        if (baseDate == null || months <= 0) {
            return null;
        }
        return baseDate.plusMonths(months);
    }
}
