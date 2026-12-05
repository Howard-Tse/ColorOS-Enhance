package com.howard.simpinautounlock.hook;

import android.content.Context;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.os.UserManager;
import com.howard.simpinautounlock.core.StartupSimQueries;
import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.function.Predicate;

/** Observes the original asynchronous modem request, without sending an extra SIM command. */
final class SimStartupRadioHooks {
    private static final String TELEPHONY = "com.android.internal.telephony.";
    private static final StartupSimQueries<Message> QUERIES = new StartupSimQueries<>();
    private static final ThreadLocal<Read> SENDING = new ThreadLocal<>();
    private static final ThreadLocal<Integer> RECEIVING = new ThreadLocal<>();
    private record Read(Handler controller, int phone) { }

    private SimStartupRadioHooks() { }

    // These members are resolved in the injected phone process, under LSPosed.
    @android.annotation.SuppressLint("BlockedPrivateApi")
    static void install(XposedModule module, ClassLoader loader, Predicate<Context> isFirstBootProcess) {
        long processStarted = SystemClock.elapsedRealtime();
        var hooks = new ArrayList<HookHandle>();
        try {
            var controller = Class.forName(TELEPHONY + "uicc.UiccController", false, loader);
            var ril = Class.forName(TELEPHONY + "RIL", false, loader);
            var handle = controller.getDeclaredMethod("handleMessage", Message.class);
            var read = ril.getDeclaredMethod("getIccCardStatus", Message.class);
            var eventName = controller.getDeclaredMethod("eventToString", int.class);
            var phoneId = controller.getDeclaredMethod("getCiIndex", Message.class);
            var context = controller.getDeclaredField("mContext");
            eventName.setAccessible(true);
            phoneId.setAccessible(true);
            context.setAccessible(true);

            hooks.add(module.hook(read).intercept(chain -> {
                Read sending = SENDING.get();
                if (sending != null && chain.getArg(0) instanceof Message reply
                        && reply.getTarget() == sending.controller
                        && reply.obj instanceof Integer phone && phone == sending.phone
                        && QUERIES.record(reply, phone, SystemClock.elapsedRealtime())) {
                    SafeLog.pinStateBoundary(phone, "STARTUP_RADIO_QUERY");
                }
                return chain.proceed();
            }));
            hooks.add(module.hook(handle).intercept(chain -> {
                Message message = (Message) chain.getArg(0);
                Handler owner = (Handler) chain.getThisObject();
                Integer receiving = null;
                Read sending = null;
                try {
                    String event = (String) eventName.invoke(null, message.what);
                    int phone = (int) phoneId.invoke(owner, message);
                    long now = SystemClock.elapsedRealtime();
                    if ("GET_ICC_STATUS_DONE".equals(event)) {
                        if (QUERIES.take(message, phone, now) && beforeFirstUserUnlock((Context) context.get(owner))) {
                            receiving = phone;
                            SafeLog.pinStateBoundary(phone, "STARTUP_RADIO_REPLY");
                        }
                    } else if ("RADIO_AVAILABLE".equals(event) || "RADIO_ON".equals(event)) {
                        if (QUERIES.firstRadioRead(phone, now)) sending = new Read(owner, phone);
                    } else if ("ICC_STATUS_CHANGED".equals(event)
                            && AndroidBootEnvironment.phase() == AndroidBootEnvironment.Phase.STARTING) {
                        sending = new Read(owner, phone);
                    } else if ("RADIO_UNAVAILABLE".equals(event)) {
                        QUERIES.radioLost(phone);
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    SafeLog.failure("SIM_STARTUP_RADIO_EVENT_UNAVAILABLE");
                }
                SENDING.set(sending);
                RECEIVING.set(receiving);
                try {
                    return chain.proceed();
                } finally {
                    RECEIVING.remove();
                    SENDING.remove();
                }
            }));
            hooks.add(module.hook(makeMethod(controller)).intercept(chain -> {
                try {
                    if (isFirstBootProcess.test((Context) chain.getArg(0))) QUERIES.start(processStarted);
                } catch (RuntimeException | LinkageError unavailable) {
                    SafeLog.failure("SIM_STARTUP_RADIO_SESSION_UNAVAILABLE");
                }
                return chain.proceed();
            }));
            SafeLog.hookInstalled("startup-radio-query");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            hooks.forEach(HookHandle::unhook);
            SafeLog.failure("SIM_STARTUP_RADIO_HOOK_UNAVAILABLE");
        }
    }

    static boolean receivesStartupCard(int phone) {
        Integer receiving = RECEIVING.get();
        return receiving != null && receiving == phone;
    }

    private static boolean beforeFirstUserUnlock(Context context) {
        UserManager users = context == null ? null : context.getSystemService(UserManager.class);
        return users != null && !users.isUserUnlocked();
    }

    private static Method makeMethod(Class<?> controller) throws NoSuchMethodException {
        Method match = null;
        for (Method method : controller.getDeclaredMethods()) {
            if (!method.getName().equals("make") || !Modifier.isStatic(method.getModifiers())
                    || method.getReturnType() != controller || method.getParameterCount() == 0
                    || method.getParameterTypes()[0] != Context.class) continue;
            if (match != null) throw new NoSuchMethodException("Ambiguous UiccController.make");
            match = method;
        }
        if (match == null) throw new NoSuchMethodException("UiccController.make");
        return match;
    }
}
