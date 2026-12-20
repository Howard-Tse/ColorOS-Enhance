package dev.howard.colorosenhance.installer;

import android.content.pm.PackageInstaller;
import android.os.Process;
import dev.howard.colorosenhance.diagnostics.DiagnosticPoint;
import dev.howard.colorosenhance.diagnostics.DiagnosticReporter;
import io.github.libxposed.api.XposedInterface;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.BooleanSupplier;

/** The OEM stage returns true when it takes ownership of a pending install. */
final class AdbInstallConfirmation {
    private static final int INSTALL_FROM_ADB = 0x20;
    // The native stage rewrites this flag on the system installer's return trip.
    private static final int FROM_OPLUS_INSTALLER = 0x10000000;

    private AdbInstallConfirmation() {}

    static void install(XposedInterface module, ClassLoader loader, BooleanSupplier enabled)
            throws ReflectiveOperationException {
        Class<?> manager = loader.loadClass("com.android.server.pm.OplusPackageInstallInterceptManager");
        Class<?> observer = loader.loadClass("android.content.pm.IPackageInstallObserver2");
        Method stage = manager.getDeclaredMethod("allowInterceptAdbInstallInInstallStage",
                int.class, PackageInstaller.SessionParams.class, File.class, String.class, observer);
        if (stage.getReturnType() != boolean.class || Modifier.isStatic(stage.getModifiers())
                || Modifier.isAbstract(stage.getModifiers())) throw new NoSuchMethodException(stage.getName());
        Field flags = PackageInstaller.SessionParams.class.getField("installFlags");
        if (flags.getType() != int.class || Modifier.isStatic(flags.getModifiers()))
            throw new NoSuchFieldException(flags.getName());

        module.hook(stage).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH).intercept(chain -> {
            try {
                if (enabled.getAsBoolean() && (int) chain.getArg(0) == Process.SHELL_UID
                        && chain.getArg(1) instanceof PackageInstaller.SessionParams params
                        && chain.getArg(2) instanceof File && chain.getArg(3) instanceof String pkg
                        && !pkg.isEmpty() && chain.getArg(4) != null
                        && (flags.getInt(params) & (INSTALL_FROM_ADB | FROM_OPLUS_INSTALLER)) == INSTALL_FROM_ADB) {
                    DiagnosticPoint.ADB_INSTALL_CONFIRM.observed();
                    return false; // Continue the original PackageManager session, including its checks and result.
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                DiagnosticReporter.failure(DiagnosticPoint.ADB_INSTALL_CONFIRM, failure);
            }
            return chain.proceed();
        });
    }
}
