package org.teamerum.sink.adapter.out.mysql;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

record PartitionPlan(List<LocalDate> add, List<String> drop) {

    private static final DateTimeFormatter NAME = DateTimeFormatter.BASIC_ISO_DATE;

    static String name(LocalDate day) {
        return "p" + NAME.format(day);
    }

    static long lessThanMs(LocalDate day) {
        return day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    static PartitionPlan of(
            LocalDate today, int aheadDays, int retentionDays, List<String> existing) {
        LocalDate last = null;
        List<String> drop = new ArrayList<>();
        LocalDate oldestKept = today.minusDays(retentionDays);
        for (String partition : existing) {
            LocalDate day = parse(partition);
            if (day == null) {
                continue;
            }
            if (last == null || day.isAfter(last)) {
                last = day;
            }
            if (day.isBefore(oldestKept)) {
                drop.add(partition);
            }
        }
        List<LocalDate> add = new ArrayList<>();
        LocalDate next = last == null ? today : last.plusDays(1);
        for (LocalDate day = next; !day.isAfter(today.plusDays(aheadDays)); day = day.plusDays(1)) {
            add.add(day);
        }
        return new PartitionPlan(add, drop);
    }

    private static LocalDate parse(String partition) {
        if (partition.length() != 9 || partition.charAt(0) != 'p') {
            return null;
        }
        try {
            return LocalDate.parse(partition.substring(1), NAME);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }
}
