package dev.howard.colorosenhance.diagnostics;

/** Exception messages and source file paths may contain user data. Export symbols only. */
final class DiagnosticFailure {
    private DiagnosticFailure() { }

    static String describe(Throwable error) {
        StringBuilder result = new StringBuilder("exception=");
        for (int depth = 0; error != null && depth < 3; depth++, error = error.getCause()) {
            if (depth != 0) result.append(" caused-by=");
            String type = error.getClass().getName();
            result.append(type.startsWith("java.") || type.startsWith("android.") || moduleType(type)
                    ? type : "other");
            int count = 0;
            for (StackTraceElement frame : error.getStackTrace()) {
                if (!moduleType(frame.getClassName())) continue;
                String location = " at " + frame.getClassName() + "." + frame.getMethodName()
                        + ":" + frame.getLineNumber();
                if (!DiagnosticReporter.validDetail(location) || result.length() + location.length() > 540) break;
                result.append(location);
                if (++count == 3) break;
            }
        }
        return result.length() <= DiagnosticReporter.MAX_DETAIL
                ? result.toString() : result.substring(0, DiagnosticReporter.MAX_DETAIL);
    }

    private static boolean moduleType(String name) {
        return name.startsWith("dev.lsposed.fluidcloud.") || name.startsWith("dev.howard.")
                || name.startsWith("com.howard.");
    }
}
