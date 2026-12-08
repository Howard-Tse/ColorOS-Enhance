package dev.howard.colorosenhance.diagnostics;

import java.util.List;

enum StatusLamp {
    ON("已生效"), WAIT("待触发"), FAIL("未生效"), PARTIAL("部分未生效"), NATIVE("交由系统"),
    RELOAD("待重载"), UNKNOWN("暂无上报"), OFF("已关闭");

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
        if (configured == null || points.isEmpty()) return UNKNOWN;
        if (points.contains(PARTIAL) || points.contains(FAIL) && points.contains(ON)) return PARTIAL;
        if (points.contains(FAIL)) return FAIL;
        if (points.contains(RELOAD)) return RELOAD;
        if (points.contains(ON)) return ON;
        if (points.contains(WAIT)) return WAIT;
        if (points.contains(NATIVE)) return NATIVE;
        return UNKNOWN;
    }
}
