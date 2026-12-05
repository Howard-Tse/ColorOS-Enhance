package com.howard.simpinautounlock.hook;

import android.content.Context;
import com.howard.simpinautounlock.core.BootEnvironment.StartupCard;
import com.howard.simpinautounlock.core.BootSimCards;
import com.howard.simpinautounlock.core.BootSimCards.Port;
import com.howard.simpinautounlock.core.BootSimCards.Presence;
import com.howard.simpinautounlock.storage.PhoneCredentialStorage;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** Observes the native radio reports before UiccProfile can request an automatic PIN. */
final class SimBootLifecycle {
    private static final String UICC = "com.android.internal.telephony.uicc.";
    private static final BootSimCards CARDS = new BootSimCards();
    private static final AtomicBoolean failureLogged = new AtomicBoolean();
    private static volatile boolean installed;
    private static boolean sessionChecked, firstProcess;

    private SimBootLifecycle() { }

    static synchronized void install(XposedModule module, ClassLoader loader) {
        if (installed) return;
        AndroidBootEnvironment.Phase phase = AndroidBootEnvironment.phase();
        if (phase == AndroidBootEnvironment.Phase.UNAVAILABLE) {
            fail();
            return;
        }
        if (phase == AndroidBootEnvironment.Phase.COMPLETED) {
            installed = true;
            return;
        }
        var hooks = new ArrayList<HookHandle>();
        try {
            Class<?> slot = Class.forName(UICC + "UiccSlot", false, loader);
            Class<?> cardStatus = Class.forName(UICC + "IccCardStatus", false, loader);
            Class<?> slotStatus = Class.forName(UICC + "IccSlotStatus", false, loader);
            Class<?> commands = Class.forName("com.android.internal.telephony.CommandsInterface", false, loader);
            Field context = field(slot, "mContext");
            Field cardState = field(cardStatus, "mCardState");
            Field cardId = field(cardStatus, "iccid");
            Field mapping = field(cardStatus, "mSlotPortMapping");
            Field cardPort = field(mapping.getType(), "mPortIndex");
            Field slotState = field(slotStatus, "cardState");
            Field portList = field(slotStatus, "mSimPortInfos");
            Class<?> portType = portList.getType().getComponentType();
            Field portActive = field(portType, "mPortActive");
            Field logical = field(portType, "mLogicalSlotIndex");
            Field portCardId = field(portType, "mIccId");

            var slotUpdate = slot.getDeclaredMethod("update", commands.arrayType(), slotStatus, int.class);
            var cardUpdate = slot.getDeclaredMethod("update", commands, cardStatus, int.class, int.class);
            var radioLost = slot.getDeclaredMethod("onRadioStateUnavailable", int.class);
            hooks.add(module.hook(slotUpdate).intercept(chain -> {
                try {
                    int physical = (int) chain.getArg(2);
                    Object status = chain.getArg(1);
                    var ports = new ArrayList<Port>();
                    Object reported = portList.get(status);
                    if (reported != null) {
                        for (int index = 0; index < Array.getLength(reported); index++) {
                            Object port = Array.get(reported, index);
                            if (port != null && portActive.getBoolean(port))
                                ports.add(new Port(index, logical.getInt(port), (String) portCardId.get(port)));
                        }
                    }
                    CARDS.observeSlot(physical, ports, presence(slotState.get(status)),
                            canEnroll((Context) context.get(chain.getThisObject())));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { fail(); }
                return chain.proceed();
            }));
            hooks.add(module.hook(cardUpdate).intercept(chain -> {
                try {
                    int phone = (int) chain.getArg(2);
                    int physical = (int) chain.getArg(3);
                    Object status = chain.getArg(1);
                    Object mapped = mapping.get(status);
                    Presence state = presence(cardState.get(status));
                    if (state == Presence.ABSENT) CARDS.close(phone);
                    if (mapped != null) {
                        boolean startup = SimStartupRadioHooks.receivesStartupCard(phone)
                                || canEnroll((Context) context.get(chain.getThisObject()));
                        CARDS.observePort(physical, new Port(cardPort.getInt(mapped), phone, (String) cardId.get(status)),
                                state, startup);
                    } else CARDS.interrupt(phone);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) { fail(); }
                return chain.proceed();
            }));
            hooks.add(module.hook(radioLost).intercept(chain -> {
                CARDS.interrupt((int) chain.getArg(0));
                return chain.proceed();
            }));
            installed = true;
            SafeLog.hookInstalled("boot-sim-lifecycle");
            SimStartupRadioHooks.install(module, loader, SimBootLifecycle::claimBootSession);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hooks.forEach(HookHandle::unhook);
            fail();
        }
    }

    private static boolean canEnroll(Context context) {
        return switch (AndroidBootEnvironment.phase()) {
            case COMPLETED -> false;
            case UNAVAILABLE -> {
                fail();
                yield false;
            }
            case STARTING -> claimBootSession(context);
        };
    }

    private static synchronized boolean claimBootSession(Context context) {
        if (sessionChecked) return firstProcess;
        sessionChecked = true;
        Context storage = context.createDeviceProtectedStorageContext();
        int boot = new AndroidBootEnvironment(storage).bootCount();
        if (boot < 0) {
            fail();
            return false;
        }
        var preferences = storage.getSharedPreferences(PhoneCredentialStorage.BOOT_OBSERVATION, Context.MODE_PRIVATE);
        // A restarted phone process cannot treat its own initial radio callbacks as a new boot.
        if (preferences.getInt("boot_count", -1) != boot) {
            firstProcess = preferences.edit().putInt("boot_count", boot).commit();
            if (!firstProcess) fail();
        }
        return firstProcess;
    }

    static StartupCard claim(int phone, String iccid) {
        return installed ? CARDS.claim(phone, iccid) : StartupCard.UNAVAILABLE;
    }

    static void finishRequest(int phone, String iccid, boolean nativePin) { CARDS.finishRequest(phone, iccid, nativePin); }

    static void observeProfileState(int phone, String state) {
        switch (state) {
            case "ABSENT", "READY", "LOADED", "PUK_REQUIRED", "PERM_DISABLED",
                    "CARD_IO_ERROR", "CARD_RESTRICTED" -> CARDS.close(phone);
        }
    }

    private static Presence presence(Object state) {
        return switch (state instanceof Enum<?> value ? value.name() : "") {
            case "CARDSTATE_PRESENT" -> Presence.PRESENT;
            case "CARDSTATE_ABSENT" -> Presence.ABSENT;
            default -> Presence.UNKNOWN;
        };
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void fail() {
        CARDS.unavailable();
        if (failureLogged.compareAndSet(false, true)) SafeLog.failure("SIM_BOOT_LIFECYCLE_UNAVAILABLE");
    }
}
