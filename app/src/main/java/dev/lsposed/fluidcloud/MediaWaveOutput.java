package dev.lsposed.fluidcloud;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import java.util.function.IntUnaryOperator;

/** Uses the selected track's routed ports, or the system's media routing policy when absent. */
enum MediaWaveOutput {
    UNKNOWN, OTHER, SPEAKER, WIRED, BLUETOOTH;

    static MediaWaveOutput resolve(int[] portIds, IntUnaryOperator typeForPort) {
        MediaWaveOutput selected = UNKNOWN;
        if (portIds == null) return selected;
        for (int port : portIds) {
            selected = preferred(selected, typeForPort.applyAsInt(port));
        }
        return selected;
    }

    static boolean isSingleA2dp(int[] portIds, IntUnaryOperator typeForPort) {
        return portIds != null && portIds.length == 1
                && typeForPort.applyAsInt(portIds[0]) == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP;
    }

    static MediaWaveOutput mediaPolicy(AudioManager manager) {
        try {
            MediaWaveOutput selected = UNKNOWN;
            AudioAttributes media = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build();
            for (AudioDeviceInfo device : manager.getAudioDevicesForAttributes(media)) {
                if (device.isSink()) selected = preferred(selected, device.getType());
            }
            return selected;
        } catch (RuntimeException | LinkageError unavailable) {
            return UNKNOWN;
        }
    }

    private static MediaWaveOutput preferred(MediaWaveOutput selected, int type) {
        MediaWaveOutput candidate = switch (type) {
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
                    AudioDeviceInfo.TYPE_BLE_BROADCAST, AudioDeviceInfo.TYPE_HEARING_AID -> BLUETOOTH;
            case AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_LINE_ANALOG,
                    AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE -> WIRED;
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> SPEAKER;
            case AudioDeviceInfo.TYPE_UNKNOWN -> UNKNOWN;
            default -> OTHER;
        };
        // With simultaneous outputs, prefer the external route most likely to lag.
        return candidate.ordinal() > selected.ordinal() ? candidate : selected;
    }
}
