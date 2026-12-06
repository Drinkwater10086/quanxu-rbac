package com.quanxu.rbac.ui;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

/**
 * 数据库时间列统一存 UTC，界面按本机时区显示和录入。
 */
final class TimeSupport {
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private TimeSupport() {
    }

    static String format(LocalDateTime utc) {
        if (utc == null) {
            return "";
        }
        return DISPLAY.format(utc.atOffset(ZoneOffset.UTC)
                .atZoneSameInstant(ZoneId.systemDefault())
                .toLocalDateTime());
    }

    static LocalDateTime parse(String text) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(value, INPUT)
                    .atZone(ZoneId.systemDefault())
                    .withZoneSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime();
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("时间格式应为 yyyy-MM-dd HH:mm。");
        }
    }
}
