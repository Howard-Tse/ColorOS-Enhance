package dev.howard.colorosenhance.diagnostics;

import java.util.List;

enum StatusLamp {
    ON("已生效"), WAIT("待触发"), FAIL("未生效"), PARTIAL("部分未生效"), NATIVE("交由系统"),
    RELOAD("待重载"), UNKNOWN("待确认"), OFF("未启用"), CONFIGURED("已配置"),
    PREVIOUS("上次报告"), MIXED("部分已确认");

    final String label;
    StatusLamp(String label) { this.label = label; }

    static StatusLamp resolve(Boolean configured, DiagnosticPoint.State state) {
        if (Boolean.FALSE.equals(configured)) return OFF;
        if (configured == null || state == null) return UNKNOWN;
        return switch (state) {
            case ACTIVE -> ON;
            case INSTALLED, READY, WAITING -> WAIT;
            case FAILED, UNSUPPORTED -> FAIL;
            case PARTIAL -> PARTIAL;
            case NATIVE, SAFE_MODE -> NATIVE;
            case RESTART -> RELOAD;
        };
    }

    static StatusLamp summarize(Boolean configured, List<StatusLamp> points) {
        if (Boolean.FALSE.equals(configured)) return OFF;
        if (configured == null) return UNKNOWN;
        if (points.isEmpty()) return CONFIGURED;
        points = points.stream().filter(p -> p != OFF).toList();
        if (points.isEmpty()) return CONFIGURED;
        if (points.contains(PARTIAL) || points.contains(FAIL) && points.contains(ON)) return PARTIAL;
        if (points.contains(FAIL)) return FAIL;
        if (points.contains(RELOAD)) return RELOAD;
        if (points.contains(ON)) return points.stream().allMatch(p -> p == ON) ? ON : MIXED;
        if (points.contains(UNKNOWN)) return UNKNOWN;
        if (points.contains(PREVIOUS)) return PREVIOUS;
        if (points.contains(WAIT)) return WAIT;
        if (points.contains(NATIVE)) return NATIVE;
        return UNKNOWN;
    }
}
