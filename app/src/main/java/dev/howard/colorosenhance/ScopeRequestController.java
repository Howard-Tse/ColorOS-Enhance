package dev.howard.colorosenhance;

import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint.Scope;
import io.github.libxposed.service.XposedService;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/** Only the module's declared system hosts are eligible for this user-initiated request. */
final class ScopeRequestController {
    private static final long CALLBACK_TIMEOUT_MS = 180_000;
    private final Handler main;
    private final PackageManager packages;
    private final Runnable changed;
    private XposedService pending;
    private Runnable timeout;
    private String message = "";

    ScopeRequestController(Handler main, PackageManager packages, Runnable changed) {
        this.main = main;
        this.packages = packages;
        this.changed = changed;
    }

    boolean running() { return pending != null; }
    String message() { return message; }

    void request(XposedService service) {
        if (service == null || pending != null) return;
        message = "正在检查已授权的作用域…";
        pending = service;
        Runnable expiry = () -> finish(service, "请求已超时，可重试或在 LSPosed 中手动勾选。");
        timeout = expiry;
        main.postDelayed(expiry, CALLBACK_TIMEOUT_MS);
        changed.run();
        new Thread(() -> submit(service, expiry), "coloros-scope-request").start();
    }

    void serviceChanged(XposedService service) {
        if (pending != null && pending != service)
            finish(pending, "LSPosed 服务连接已变化，请重新申请。");
    }

    private void submit(XposedService service, Runnable attempt) {
        try {
            List<String> missing = missing(service.getScope(), this::installedHost);
            if (missing.isEmpty()) {
                onResult(service, attempt, "此设备的模块作用域已全部授权。");
                return;
            }
            main.post(() -> {
                if (pending != service || timeout != attempt) return;
                message = "请在 LSPosed 的授权通知中确认请求。";
                changed.run();
            });
            service.requestScope(missing, new XposedService.OnScopeEventListener() {
                @Override public void onScopeRequestApproved(List<String> approved) {
                    String result = approved != null && approved.containsAll(missing)
                            ? "作用域已授权。重载相关进程后生效，系统框架需要重启手机。"
                            : "LSPosed 只批准了部分作用域，可重试或在管理器中检查。";
                    onResult(service, attempt, result);
                }

                @Override public void onScopeRequestFailed(String reason) {
                    onResult(service, attempt, "LSPosed 未批准请求，可在管理器中手动勾选。");
                }
            });
        } catch (RuntimeException | LinkageError unavailable) {
            onResult(service, attempt, "当前框架无法完成申请，请在 LSPosed 中手动勾选。");
        }
    }

    private void onResult(XposedService service, Runnable attempt, String result) {
        main.post(() -> {
            if (timeout == attempt) finish(service, result);
        });
    }

    private void finish(XposedService service, String result) {
        if (pending != service) return;
        main.removeCallbacks(timeout);
        pending = null;
        timeout = null;
        message = result;
        changed.run();
    }

    private boolean installedHost(String name) {
        try {
            ApplicationInfo info = packages.getApplicationInfo(name, 0);
            return (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
        } catch (PackageManager.NameNotFoundException unavailable) {
            return false;
        }
    }

    static List<String> missing(List<String> granted, Predicate<String> installed) {
        return Arrays.stream(Scope.values()).filter(scope -> scope == Scope.SYSTEM || installed.test(scope.packageName))
                .map(Scope::requestName).filter(name -> !granted.contains(name)).toList();
    }
}
