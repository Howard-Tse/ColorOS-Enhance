package dev.howard.colorosenhance.diagnostics;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Environment;
import dev.lsposed.fluidcloud.FirmwareDexReport;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

final class DiagnosticInterfaces {
    private static final int CLASS_LIMIT = 128;
    private static final int MAX_DEX_BYTES = 24 * 1024 * 1024;
    private static final Pattern DEX_ENTRY = Pattern.compile("classes[0-9]*\\.dex");
    private static final String PLUGIN = "com.oplus.systemui.plugins.";
    private static final String SEEDLING = PLUGIN + "seedling.";
    private static final Target SEEDLING_SDK = new Target(SeedlingSdkDiagnostics.PACKAGE, List.of(
            "com.oplus.seedling.sdk.plugin.PluginManager", "com.oplus.seedling.framework.manager.SeedlingManager",
            "com.oplus.seedling.framework.manager.SeedlingSdkInternal", "com.oplus.seedling.sdk.manager.ISeedlingManager",
            "t7.f0", "s7.f0", "a8.f0", "z9.l", "y9.l", "ga.l"),
            List.of());
    private static final Target SYSTEM_FRAMEWORK = new Target("android", List.of(
            "com.android.server.pm.OplusPackageInstallInterceptManager",
            "com.android.server.wm.Transition", "com.android.server.wm.TransitionController",
            "com.android.server.wm.DisplayContent", "com.android.server.wm.DisplayPolicy",
            "com.android.server.wm.WindowState", "com.android.server.wm.NavBarFadeAnimationController",
            "android.window.TransitionInfo", "android.window.TransitionInfo$Change",
            "android.window.BackNavigationInfo", "android.view.InsetsFrameProvider"), List.of());

    record Target(String name, List<String> anchors, List<String> families) {
        boolean matches(String name) {
            return anchors.contains(name) || families.stream().anyMatch(name::startsWith);
        }
        int relatedRemaining(Set<String> found) {
            return Math.max(0, CLASS_LIMIT - anchors.size()
                    - (int) found.stream().filter(name -> !anchors.contains(name)).count());
        }
    }

    static final List<Target> TARGETS = List.of(
        SYSTEM_FRAMEWORK,
        new Target("com.android.systemui", List.of(
                "com.oplus.systemui.statusbar.seeding.CapsulePluginContainerController",
                "com.oplus.systemui.statusbar.seeding.SeedlingPluginManager",
                "com.oplus.systemui.statusbar.SysUiStateControllerImpl",
                "com.android.systemui.plugins.statusbar.SeedlingPlugin",
                "com.android.systemui.keyguard.OplusBlackScreenGestureCallback",
                "com.android.systemui.statusbar.window.data.repository.StatusBarWindowStatePerDisplayRepositoryImpl",
                "com.oplus.systemui.keyguard.ui.view.section.OplusKgdMaskSection",
                "com.oplus.keyguard.ui.OplusKeyguardStyleClock",
                "com.oplus.keyguard.plugin.KeyguardPlugin",
                "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRowControllerManager",
                "com.oplus.systemui.statusbar.notification.customcard.OplusCustomRow",
                "com.android.systemui.battery.BatteryMeterView",
                "com.android.systemui.statusbar.phone.StatusIconContainer",
                "com.android.systemui.statusbar.phone.ui.IconManager",
                "com.android.systemui.statusbar.phone.KeyguardStatusBarView",
                "com.oplus.systemui.statusbar.pipeline.battery.ui.view.StatBatteryMeterView",
                "com.oplus.keyguard.VFXController",
                "com.oplus.systemui.statusbar.OplusKeyguardStatusBarColorController",
                "com.oplus.systemui.qs.OplusQSCarrierTextController$OplusCarrierTextCallbackInfo",
                "com.oplus.systemui.statusbar.widget.OplusStatCarrierTextController",
                "com.oplus.systemui.qs.widget.OplusSecondCarrierText$1",
                "com.oplus.systemui.qs.widget.OplusSecondCarrierText$2",
                "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.StackedMobileIconViewModelImpl",
                "com.android.systemui.statusbar.pipeline.mobile.ui.viewmodel.StackedMobileIconViewModelKairos",
                "com.android.systemui.statusbar.pipeline.shared.ui.composable.OplusStackedMobileIconLayoutStrategyKt",
                "com.oplus.systemui.statusbar.pipeline.ui.viewmodel.OplusStackedMobileIconViewModelImpl",
                "com.oplus.systemui.statusbar.phone.dynamic.pipeline.data.dynamicevent.DynamicEventRepository",
                "com.oplus.systemui.statusbar.phone.dynamic.icon.OplusStatusBarIconView",
                "com.oplus.systemui.statusbar.phone.dynamic.DynamicIconAnimationController",
                "com.oplus.systemui.statusbar.phone.dynamic.pipeline.ui.model.TipModel",
                "com.oplus.systemui.separate.OplusSimpleQSFakeController",
                PLUGIN + "qs.customize.view.viewholder.EditableMediaViewHolder",
                PLUGIN + "qs.customize.view.animation.drag.DragEventProxy",
                PLUGIN + "qs.customize.view.animation.drag.data.InputDragData",
                PLUGIN + "qs.customize.view.animation.drag.helper.RecyclerViewDragHelper",
                "com.oplusos.systemui.common.viewholder.GridData",
                PLUGIN + "qs.customize.data.algorithm.DeformAlgHelper",
                PLUGIN + "qs.customize.data.algorithm.DataConvertorKt",
                PLUGIN + "qs.customize.data.model.SepTileEntity",
                PLUGIN + "qs.customize.data.model.SepTileEntityCache",
                PLUGIN + "qs.customize.data.repo.SepEditDBTileRepository",
                "com.oplus.systemui.qs.media.OplusQsBaseMediaPanelView",
                "com.oplus.systemui.qs.media.OplusLottieButton",
                "com.oplus.systemui.qs.media.OplusQsPlayPauseButton",
                PLUGIN + "qs.customize.view.viewholder.BaseEditableViewHolder",
                PLUGIN + "qs.customize.view.animation.deform.MediaDeformationAnimationController",
                "com.oplus.systemui.qs.media.SepQsLargeMediaPanelView",
                "com.oplus.systemui.qs.media.OplusQsLargeMediaPanelView",
                "com.oplus.systemui.separate.OplusSeparateNotificationAndQSExImpl",
                "com.oplus.systemui.panelanimation.OplusPanelAnimationExImpl$PanelExpandedFraction",
                "com.android.systemui.statusbar.pipeline.shared.ui.viewmodel.HomeStatusBarViewModelImpl$isNotificationIconContainerVisible$1",
                "com.oplus.systemui.statusbar.pipeline.shared.ui.viewmodel.OplusHomeStatusBarViewModelImpl$isSeedlingContainerVisible$1",
                "com.oplus.systemui.statusbar.pipeline.shared.ui.binder.OplusHomeStatusBarViewBinderImpl$bind$1$1$3$1",
                "com.oplus.systemui.plugins.qs.seamless.SeparateQSFakeStatusController",
                "com.oplus.systemui.seamless.widget.SystemIconFakeFrame",
                "com.oplus.systemui.seamless.widget.NotificationFakeFrame",
                "com.android.systemui.navigationbar.views.NavigationBar",
                "com.android.systemui.navigationbar.views.NavigationBarTransitions",
                "com.android.systemui.navigationbar.NavigationBar",
                "com.android.systemui.navigationbar.NavigationBarTransitions",
                "com.oplus.systemui.navigationbar.gesture.sidegesture.OplusNavigationHandle",
                "com.oplus.systemui.navigationbar.gesture.sidegesture.NavigationGestureDetector",
                "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector",
                "com.oplus.systemui.navigationbar.gesture.sidegesture.view.SideGestureNavView",
                "com.oplus.systemui.navigationbar.utils.OplusNavBarUtils",
                "com.android.systemui.shared.navigationbar.RegionSamplingHelper",
                "com.android.wm.shell.transition.Transitions",
                "com.android.wm.shell.recents.RecentsTransitionHandler$RecentsController",
                "com.android.wm.shell.back.BackAnimationController"),
                List.of("com.oplus.systemui.aod.scene.PanoramicAod", "com.oplus.systemui.statusbar.seeding.",
                        "com.oplus.systemui.statusbar.phone.OplusStatusBar", "com.oplus.systemui.battery.OplusBattery",
                        "com.android.systemui.battery.BatteryMeterView")),
        new Target("com.oplus.systemui.plugins", List.of(
                SEEDLING + "capsule.ui.view.CapsuleContainerRoot", SEEDLING + "capsule.ui.view.CapsuleContainer",
                SEEDLING + "capsule.ui.view.CapsuleView", SEEDLING + "capsule.data.repo.d",
                SEEDLING + "card.ui.view.CardContainer", SEEDLING + "card.ui.view.CardView",
                SEEDLING + "card.ui.view.InstantContainer", SEEDLING + "card.window.i",
                SEEDLING + "plugin.process.StateChangeHandler", SEEDLING + "data.interactor.l",
                SEEDLING + "plugin.process.c", SEEDLING + "data.interactor.a",
                PLUGIN + "r8.tb", PLUGIN + "r8.hb", PLUGIN + "r8.el", PLUGIN + "r8.ck",
                PLUGIN + "r8.hk1", PLUGIN + "r8.f8", PLUGIN + "r8.y7",
                PLUGIN + "r8.co", PLUGIN + "r8.ha1", PLUGIN + "r8.ag1",
                PLUGIN + "r8.jm0", PLUGIN + "r8.zl0", PLUGIN + "r8.rl0",
                PLUGIN + "r8.ix0", PLUGIN + "r8.yw0", PLUGIN + "r8.vo",
                PLUGIN + "shared.template.section.media.g2",
                PLUGIN + "shared.data.parse.s", PLUGIN + "qs.OplusQSRootView",
                PLUGIN + "qs.OplusQSRootViewComponent", PLUGIN + "qs.customize.view.animation.pull.PullAnimationProxy",
                PLUGIN + "shared.template.component.view.CustomLottieView",
                "com.oplus.systemui.livealert.notification.origin.d",
                "m4.q", "h4.e", "a5.h", "a5.i", "k3.b", "w4.j", "x4.h", "u4.d", "t5.i", "p6.c", "x6.c"),
                List.of(SEEDLING + "card.window.", SEEDLING + "plugin.process.",
                        SEEDLING + "capsule.data.repo.", SEEDLING + "notification.",
                        PLUGIN + "shared.template.component.media.view.LyricsRecyclerView")),
        SEEDLING_SDK,
        new Target("com.android.settings", List.of("com.oplus.settings.widget.preference.SettingsPreferenceCategory",
                "com.oplus.settings.widget.preference.SettingsSimpleJumpPreference"),
                List.of("com.oplus.settings.system.OplusSystem", "com.oplus.settings.widget.preference.SettingsTitle")),
        new Target("com.android.launcher", List.of("com.android.launcher.Launcher",
                "com.android.launcher.pageindicators.OplusPageIndicator",
                "com.android.launcher3.OplusBubbleTextView", "com.android.launcher3.util.SmoothRoundedManager",
                "com.android.launcher3.folder.FolderRoundImageView", "com.android.launcher3.folder.FlexibleFolderIcon",
                "com.android.launcher3.folder.OplusFolder",
                "com.android.launcher3.card.TitleCardView", "com.android.launcher3.card.groupcard.GroupCardView",
                "com.android.launcher3.OplusHotseat", "com.android.launcher3.Hotseat",
                "com.android.launcher3.OplusWorkspace", "com.android.launcher3.ShortcutAndWidgetContainer",
                "com.android.launcher3.uioverrides.states.blurdrawable.MaterialBlurAnimHelper",
                "com.android.launcher3.BaseQuickstepLauncher", "com.android.launcher3.Launcher",
                "com.android.launcher3.QuickstepTransitionManager", "com.android.quickstep.SystemUiProxy"), List.of()),
        new Target("com.heytap.colorfulengine", List.of("com.oplus.vfxsdk.naive2.parse.COERenderer",
                "com.oplus.vfxsdk.naive2.coe.engine.NativeEngine", "com.oplus.vfxsdk.naive2.COEEngine"), List.of()),
        new Target("com.android.phone", List.of("com.android.phone.PhoneInterfaceManager",
                "com.android.internal.telephony.RIL", "com.android.internal.telephony.CommandsInterface",
                "com.android.internal.telephony.uicc.PinStorage", "com.android.internal.telephony.uicc.UiccProfile",
                "com.android.internal.telephony.uicc.UiccController", "com.android.internal.telephony.uicc.UiccSlot",
                "com.android.internal.telephony.uicc.IccCardStatus", "com.android.internal.telephony.uicc.IccSlotStatus"),
                List.of("com.android.phone.simlock.", "com.android.phone.SimPin"))
    );

    private DiagnosticInterfaces() { }

    static int write(Context context, ZipOutputStream zip, SeedlingSdkDiagnostics.Snapshot sdk) throws IOException {
        int files = 0;
        for (Target target : TARGETS) {
            zip.putNextEntry(new ZipEntry("interfaces/" + target.name() + ".txt"));
            var writer = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
            int matches = target == SEEDLING_SDK ? writeSeedling(context, sdk, writer)
                    : target == SYSTEM_FRAMEWORK ? writeFramework(Environment.getRootDirectory(), writer)
                    : writePackage(context, target, writer);
            if (matches != 0) files++;
            writer.flush();
            zip.closeEntry();
        }
        return files;
    }

    static int writeFramework(File system, Writer output) throws IOException {
        output.write("android\n");
        var found = new LinkedHashSet<String>();
        var framework = new File(system, "framework");
        for (String name : List.of("services.jar", "framework.jar", "oplus-services.jar")) {
            writeApk(new File(framework, name), name, SYSTEM_FRAMEWORK, found, output);
        }
        return finishReport(SYSTEM_FRAMEWORK, found, output);
    }

    private static int writeSeedling(Context context, SeedlingSdkDiagnostics.Snapshot snapshot, Writer output) throws IOException {
        if (!snapshot.available()) {
            output.write("Loaded SDK unavailable: " + snapshot.status().label + "\n");
            output.write("Fallback: registered package, if available\n");
            return writePackage(context, SEEDLING_SDK, output);
        }
        output.write(SeedlingSdkDiagnostics.PACKAGE + "\n");
        output.write(snapshot.loaded() ? "Source: active SystemUI SDK class loader\n"
                : "Source: OEM-configured SystemUI SDK archive (not loaded)\n");
        output.write("Version: " + DiagnosticEnvironment.version(snapshot.version(), snapshot.code()) + "\n");
        output.write(snapshot.interfaces());
        return snapshot.classes();
    }

    static int writeLoadedSeedling(File archive, Writer output) throws IOException {
        Set<String> found = new LinkedHashSet<>();
        writeApk(archive, "seedling-sdk", SEEDLING_SDK, found, output);
        return finishReport(SEEDLING_SDK, found, output);
    }

    private static int writePackage(Context context, Target target, Writer output) throws IOException {
        var info = DiagnosticEnvironment.packageInfo(context, target.name());
        var app = info == null ? null : info.applicationInfo;
        output.write(target.name() + "\n");
        if (app == null || (app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0) {
            output.write("package unavailable or not installed as a system package\n");
            return 0;
        }
        List<String> paths = new ArrayList<>();
        paths.add(app.sourceDir);
        if (app.splitSourceDirs != null) paths.addAll(Arrays.asList(app.splitSourceDirs));
        Set<String> found = new LinkedHashSet<>();
        for (int i = 0; i < paths.size() && found.size() < CLASS_LIMIT; i++) {
            String entry = i == 0 ? "base" : "split-" + i;
            String path = paths.get(i);
            if (path == null) output.write("[" + entry + "] APK unavailable\n");
            else writeApk(new File(path), entry, target, found, output);
        }
        if (target.name().equals("com.android.phone")) {
            var telephony = new File(Environment.getRootDirectory(), "framework/telephony-common.jar");
            writeApk(telephony, "telephony-common.jar", target, found, output);
        }
        return finishReport(target, found, output);
    }

    private static int finishReport(Target target, Set<String> found, Writer output) throws IOException {
        output.write("\nMatched classes: " + found.size()
                + (target.relatedRemaining(found) == 0 ? " (related-class limit reached)" : "") + "\n");
        List<String> absent = target.anchors().stream().filter(name -> !found.contains(name)).toList();
        if (!absent.isEmpty()) output.write("Candidate anchors not seen (including other firmware variants):\n  "
                + String.join("\n  ", absent) + "\n");
        return found.size();
    }

    static void writeApk(File path, String label, Target target, Set<String> found, Writer output) throws IOException {
        ZipFile archive;
        try { archive = new ZipFile(path); }
        catch (IOException | SecurityException unavailable) {
            output.write("[" + label + "] Archive unavailable\n");
            return;
        }
        try (archive) {
            var entries = archive.entries();
            while (entries.hasMoreElements() && found.size() < CLASS_LIMIT) {
                var entry = entries.nextElement();
                if (!DEX_ENTRY.matcher(entry.getName()).matches()) continue;
                String source = label + "/" + entry.getName();
                if (entry.getSize() < 0 || entry.getSize() > MAX_DEX_BYTES) {
                    output.write("[" + source + "] DEX size outside collection limit\n");
                    continue;
                }
                byte[] bytes;
                try (var stream = archive.getInputStream(entry)) {
                    bytes = stream.readNBytes((int) entry.getSize() + 1);
                } catch (IOException unavailable) {
                    output.write("[" + source + "] Could not read DEX\n");
                    continue;
                }
                if (bytes.length != entry.getSize()) {
                    output.write("[" + source + "] Unexpected DEX size\n");
                    continue;
                }
                try {
                    found.addAll(FirmwareDexReport.write(bytes, source, name -> !found.contains(name) && target.matches(name),
                            target.anchors()::contains, CLASS_LIMIT - found.size(), target.relatedRemaining(found), output));
                } catch (IllegalArgumentException | IndexOutOfBoundsException | ArithmeticException malformed) {
                    output.write("[" + source + "] DEX format unsupported or incomplete\n");
                }
            }
        }
    }
}
