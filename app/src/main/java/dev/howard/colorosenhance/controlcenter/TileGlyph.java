package dev.howard.colorosenhance.controlcenter;

import android.content.Context;
import androidx.annotation.StringRes;
import dev.howard.colorosenhance.R;

/** Foreground masks from the Control Center set. Each atlas starts with off/on,
 * followed by the two independently sampled 30 fps tracks. */
public enum TileGlyph {
    Appearance("深色模式", R.string.glyph_dark, "darkmode", 0xffffffff, 0xffffffff, 61, 54),
    Bluetooth("蓝牙", R.string.glyph_bluetooth, "bt", 0xff0088ff, 0xff0091ff, 0, 0),
    Calculator("计算器", R.string.glyph_calculator, "calculator", 0xffffffff, 0xffffffff, 0, 0),
    Flashlight("手电筒", R.string.glyph_torch, "flashlight", 0xff6155f5, 0xff6d7cff, 0, 0),
    FocusUI("专注模式", R.string.glyph_focus, "dnd", 0xff6155f5, 0xff6d7cff, 0, 0),
    LowPower("低电量模式", R.string.glyph_power, "battery", 0xffffcc00, 0xffffcc00, 55, 15),
    QRCode("扫码器", R.string.glyph_scan, "qr_code_scanner", 0xffffffff, 0xffffffff, 0, 0),
    QuickNote("快速备忘录", R.string.glyph_note, "notes", 0xffffffff, 0xffffffff, 0, 0),
    Wallet("钱包", R.string.glyph_wallet, "wallet", 0xffffffff, 0xffffffff, 0, 0),
    WiFi("Wi-Fi", 0, "wifi", 0xff0088ff, 0xff0091ff, 0, 0),
    Airplane("飞行模式", R.string.glyph_airplane, "airplane", 0xffff8d28, 0xffff9230, 0, 0),
    Hotspot("个人热点", R.string.glyph_hotspot, "hotspot", 0xff34c759, 0xff30d158, 0, 0),
    CellularData("蜂窝数据", R.string.glyph_mobile, "cell", 0xff34c759, 0xff30d158, 0, 0),
    AccessibilityHeadphoneLevelsControlCenter("耳机音量监测", R.string.glyph_headphone_level, "", 0xffffffff, 0xffffffff, 0, 0),
    AccessibilityLiveListenControlCenter("实时收听", R.string.glyph_listen, "", 0xffff383c, 0xffff4245, 0, 0),
    AccessibilityMotionCuesControlCenter("车辆运动提示", R.string.glyph_motion, "", 0xff0088ff, 0xff0091ff, 0, 0),
    AccessibilityNoiseLevelsControlCenter("环境音量监测", R.string.glyph_noise, "", 0xffffffff, 0xffffffff, 0, 0),
    AccessibilityShorcuts("辅助功能快捷键", R.string.glyph_accessibility, "", 0xff0088ff, 0xff0091ff, 0, 0),
    AccessibilitySoundDetectionControlCenter("声音识别", R.string.glyph_recognition, "", 0xffff2d55, 0xffff375f, 0, 0),
    AccessibilityTextSize("文字大小", R.string.glyph_text, "", 0xffffffff, 0xffffffff, 0, 0),
    AirDrop("隔空投送", R.string.glyph_airdrop, "", 0xff0088ff, 0xff0091ff, 0, 0),
    AirPlayMirroring("屏幕镜像", R.string.glyph_mirroring, "", 0xff007aff, 0xff007aff, 84, 17),
    Alarm("闹钟", R.string.glyph_alarm, "", 0xffffffff, 0xffffffff, 0, 0),
    AudioConferenceControlCenter("麦克风模式", R.string.glyph_mic, "", 0xffff8d28, 0xffff9230, 0, 0),
    BackgroundSoundsCC("背景音", R.string.glyph_background, "", 0xff0088ff, 0xff0091ff, 0, 0),
    Camera("相机", R.string.glyph_camera, "", 0xffffffff, 0xffffffff, 0, 0),
    ContinuousExpose("台前调度", R.string.glyph_stage, "", 0xff0088ff, 0xff0091ff, 0, 0),
    DMCRRTSControlCenter("设备归还服务", R.string.glyph_return, "", 0xff0088ff, 0xff0091ff, 0, 0),
    FeedbackAssistant("反馈助理", R.string.glyph_feedback, "", 0xffffffff, 0xffffffff, 0, 0),
    HeadphoneAccommodationsCC("耳机调节", R.string.glyph_accommodations, "", 0xffffffff, 0xffffffff, 0, 0),
    HearingAids("听觉", R.string.glyph_hearing, "", 0xff0088ff, 0xff0091ff, 0, 0),
    HearingDevicesCC("助听设备", R.string.glyph_aids, "", 0xffffffff, 0xffffffff, 0, 0),
    KeyboardBrightness("键盘亮度", R.string.glyph_keyboard, "", 0xff0088ff, 0xff0091ff, 0, 0),
    Magnifier("放大器", R.string.glyph_magnifier, "", 0xffffffff, 0xffffffff, 0, 0),
    Mute("静音", R.string.glyph_silent, "", 0xfffe6064, 0xfffe6064, 34, 65),
    NFCControlCenter("NFC 读取器", R.string.glyph_nfc, "nfc", 0xffffffff, 0xffffffff, 0, 0),
    OrientationLock("方向锁定", R.string.glyph_orientation, "rotation", 0xffff6064, 0xffff6064, 55, 46),
    PerformanceTrace("性能跟踪", R.string.glyph_performance, "", 0xff0088ff, 0xff0091ff, 0, 0),
    PingMyWatchControlCenterUI("查找手表", R.string.glyph_watch, "", 0xffff8d28, 0xffff9230, 0, 0),
    ReplayKit("屏幕录制", R.string.glyph_record, "screenrecord", 0xffff3b30, 0xffff3b30, 30, 24),
    Satellite("卫星连接", R.string.glyph_satellite, "", 0xff34c759, 0xff30d158, 0, 0),
    Shazam("音乐识别", R.string.glyph_music, "", 0xff1d8aff, 0xff1d8aff, 32, 0),
    SilenceCallsCCWidget("未知来电静音", R.string.glyph_unknown, "", 0xffff5656, 0xffff5656, 0, 0),
    SpokenNotifications("播报通知", R.string.glyph_announce, "", 0xffff0000, 0xffff0000, 46, 0),
    Stopwatch("秒表", R.string.glyph_stopwatch, "", 0xffffffff, 0xffffffff, 0, 0),
    SystemQuickNote("系统快速备忘录", R.string.glyph_system_note, "", 0xffffffff, 0xffffffff, 0, 0),
    Timer("计时器", R.string.glyph_timer, "", 0xffff9500, 0xffff9500, 120, 20),
    TVRemote("遥控器", R.string.glyph_remote, "", 0xffffffff, 0xffffffff, 0, 0),
    VoiceMemos("语音备忘录", R.string.glyph_voice, "", 0xffffffff, 0xffffffff, 0, 0),
    VPN("VPN", 0, "", 0xff0088ff, 0xff0091ff, 0, 0),
    NightShift("夜览", R.string.glyph_night, "", 0xffff8d28, 0xffff9230, 0, 0),
    TrueTone("原彩显示", R.string.glyph_tone, "autoscreentemperature", 0xff0088ff, 0xff0091ff, 0, 0);

    public final String title, spec;
    public final int light, dark, forward, reverse;

    private final @StringRes int titleId;

    public String displayTitle(Context context) { return titleId == 0 ? title : context.getString(titleId); }

    TileGlyph(String title, @StringRes int titleId, String spec, int light, int dark, int forward, int reverse) {
        this.title = title;
        this.titleId = titleId;
        this.spec = spec;
        this.light = light;
        this.dark = dark;
        this.forward = forward;
        this.reverse = reverse;
    }

    public static TileGlyph match(String spec) {
        if (spec == null || spec.isEmpty()) return null;
        for (var glyph : values()) if (spec.equals(glyph.spec)) return glyph;
        // Never alias services by label or a package substring. Preserve the original spec as the rule key.
        return switch (spec) {
            case "custom(com.oplus.eyeprotect/.services.EyeProtectTileService)",
                 "custom(com.oplus.eyeprotect/com.oplus.eyeprotect.services.EyeProtectTileService)" -> NightShift;
            case "custom(com.oplus.linker/.synergy.service.TVTileService)",
                 "custom(com.oplus.linker/com.oplus.linker.synergy.service.TVTileService)" -> AirPlayMirroring;
            case "custom(com.oplus.screenrecorder/.floatwindow.services.QuickPanelService)",
                 "custom(com.oplus.screenrecorder/com.oplus.screenrecorder.floatwindow.services.QuickPanelService)" -> ReplayKit;
            default -> null;
        };
    }

    int signalFrames() { return this == WiFi ? 3 : this == CellularData ? 4 : 0; }

    int signalLevel(String id, boolean active, int level) {
        int bands = signalFrames();
        if (bands == 0 || level < 0 || level > bands || !spec.equals(id) || this == WiFi && !active) return -1;
        return level;
    }

    public boolean selected(String spec, boolean active) {
        return this == OrientationLock && "rotation".equals(spec) ? !active : active;
    }

    public int frames(boolean active) { return active ? forward : reverse; }

    public boolean sameShape() {
        return forward + reverse == 0 && switch (this) {
            case AudioConferenceControlCenter, Bluetooth, Flashlight, Satellite, WiFi, Hotspot -> false;
            default -> true;
        };
    }

    public int frame(boolean active, float progress) {
        int count = frames(active);
        if (count == 0 || progress >= 1f) return active ? 1 : 0;
        return 2 + (active ? 0 : forward) + (int)(Math.max(0, progress) * count);
    }

    public int color(boolean active, boolean night) {
        if (!active) return this == Appearance ? 0xff000000 : 0xffffffff;
        return night ? dark : light;
    }
}
