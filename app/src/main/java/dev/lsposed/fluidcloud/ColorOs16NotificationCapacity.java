package dev.lsposed.fluidcloud;

import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Two older Seedling layouts split the limits between the view builder, capsules and cards. */
final class ColorOs16NotificationCapacity {
    private ColorOs16NotificationCapacity() { }

    static void install(NotificationCloudFeature feature, ClassLoader loader, Class<?> owner, Class<?> card,
                        ArrayList<XposedInterface.HookHandle> hooks) {
        boolean original = owner.getName().equals("a5.q");
        int start = hooks.size();
        try {
            var capsules = new Capsules(loader, original);
            var cards = new NativeNotificationCards(name -> Reflect.type(loader, name), card, false);
            if (!feature.module.deoptimize(capsules.caller))
                throw new IllegalStateException("Native capsule capacity is inlined");
            cards.install(feature, hooks);
            hooks.add(feature.module.hook(capsules.update).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        var input = (List<?>) chain.getArg(0);
                        if (feature.enabled() && input.size() > 4
                                && capsules.extend(chain.getThisObject(), input, key -> feature.store.get(key) != null))
                            return null;
                        return chain.proceed();
                    }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            while (hooks.size() > start) hooks.removeLast().unhook();
            feature.failure("Native notification capsule/card capacity unavailable", failure);
        }
        try {
            var builds = new Builds(loader, original);
            hooks.add(feature.module.hook(builds.changed).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        if (!feature.enabled()) return result;
                        Object entry = chain.getArg(0);
                        if (entry == builds.bar || entry == builds.panel)
                            builds.enqueue(chain.getThisObject(), entry, key -> feature.store.get(key) != null);
                        return result;
                    }));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            feature.failure("Extended notification build queue unavailable", failure);
        }
    }

    static final class Capsules {
        final Class<?> primary;
        final Method update, caller, accepts, index, apply, view, setAction;
        final Field list, force, action, key, controller, source, repository;
        final Object small;
        final Constructor<?> handler;
        final Comparator<Object> order;

        @SuppressWarnings("unchecked")
        Capsules(ClassLoader loader, boolean original) throws ReflectiveOperationException {
            String vm = original ? "a5." : "m4.";
            String api = original ? "p4." : "x3.";
            Class<?> owner = Reflect.type(loader, vm + "q");
            primary = Reflect.type(loader, vm + "v");
            Class<?> candidate = Reflect.type(loader, original ? "v4.a" : "h4.a");
            Class<?> repo = Reflect.type(loader, original ? "w4.e" : "i4.e");
            Class<?> wrapped = Reflect.type(loader, original ? "o5.j" : "a5.i");
            Class<?> size = Reflect.type(loader, api + "r");
            Class<?> wrapper = Reflect.type(loader, api + "i");
            Class<?> callback = Reflect.type(loader, api + "j");
            update = Reflect.method(owner, "a", void.class, ArrayList.class);
            caller = Reflect.method(primary, "a", void.class, ArrayList.class);
            if (!owner.isAssignableFrom(primary) || caller.getDeclaringClass() != primary
                    || update.getDeclaringClass() != owner) throw new NoSuchMethodException("Primary capsule list");
            accepts = Reflect.method(owner, "H", boolean.class, candidate);
            index = Reflect.method(owner, "n", int.class, List.class);
            apply = Reflect.method(owner, "f", void.class, int.class, boolean.class);
            list = Reflect.field(owner, "h", ArrayList.class);
            force = Reflect.field(owner, "y", boolean.class);
            action = Reflect.field(owner, "E", Reflect.type(loader, vm + "e"));
            key = Reflect.field(candidate, "a", String.class);
            controller = Reflect.field(candidate, "n", Reflect.type(loader, original ? "v4.d" : "h4.d"));
            source = Reflect.field(repo, "a", wrapped);
            repository = Reflect.field(repo, "b", Reflect.type(loader, original ? "w4.i" : "i4.i"));
            view = Reflect.method(wrapped, original ? "G" : "B", wrapper, size);
            setAction = Reflect.method(wrapper, original ? "m" : "j", void.class, callback);
            small = ColorOs16Plugin.state(size, "VIEW_SIZE_SM");
            handler = Reflect.type(loader, original ? "d5.d" : "p4.c")
                    .getDeclaredConstructor(repository.getType(), wrapped, action.getType());
            if (!callback.isAssignableFrom(handler.getDeclaringClass())) throw new NoSuchMethodException("Capsule action");
            Object priority = Reflect.type(loader, "t.g").getDeclaredConstructor(int.class).newInstance(5);
            var tie = Reflect.type(loader, original ? "r4.a" : "j4.e").getDeclaredConstructor(Comparator.class, int.class);
            order = (Comparator<Object>) tie.newInstance(tie.newInstance(priority, original ? 2 : 0), original ? 3 : 1);
        }

        boolean extend(Object owner, List<?> input, Predicate<String> converted) throws ReflectiveOperationException {
            if (!primary.isInstance(owner) || input.stream().noneMatch(it -> converted.test((String) Reflect.get(key, it))))
                return false;
            var next = select(input, it -> Boolean.TRUE.equals(Reflect.call(accepts, owner, it)), order);
            Object listener = Reflect.get(action, owner);
            for (Object item : next) {
                Object control = Reflect.get(controller, item);
                if (!source.getDeclaringClass().isInstance(control)) return false;
                Object model = Reflect.get(source, control);
                Object smallView = Reflect.call(view, model, small);
                if (smallView != null) Reflect.call(setAction, smallView, listener == null ? null
                        : handler.newInstance(Reflect.get(repository, control), model, listener));
            }
            list.set(owner, next);
            Reflect.call(apply, owner, Reflect.call(index, owner, next), force.getBoolean(owner));
            force.setBoolean(owner, false);
            return true;
        }
    }

    static <T> ArrayList<T> select(List<T> input, Predicate<T> accepts, Comparator<? super T> order) {
        ArrayList<T> selected = new ArrayList<>();
        for (T item : input) if (accepts.test(item)) selected.add(item);
        selected.sort(order);
        return selected;
    }

    interface Submit<T> {
        void submit(T model, int position) throws ReflectiveOperationException;
    }
    static <T> void extendQueue(List<T> data, Map<?, ?> pending, Predicate<T> converted, Predicate<T> built,
                                Submit<T> submit) throws ReflectiveOperationException {
        var snapshot = List.copyOf(data);
        for (int i = 20; i < snapshot.size(); i++) {
            T model = snapshot.get(i);
            if (!pending.containsKey(model) && converted.test(model) && !built.test(model)) submit.submit(model, i);
        }
    }

    // On these layouts the factory is inlined into the interactor. Submit only
    // missing converted models to the same queue with the same listener and executor.
    static final class Builds {
        final Object bar, panel;
        final Field candidates, scheduler, executor, target, priority;
        final Method changed, key, views, pending, attach, listen, submit;
        final Constructor<?> task, action, listener;

        Builds(ClassLoader loader, boolean original) throws ReflectiveOperationException {
            Class<?> repository = Reflect.type(loader, original ? "o5.i" : "a5.h");
            Class<?> entry = Reflect.type(loader, original ? "p4.a" : "x3.a");
            Class<?> model = Reflect.type(loader, original ? "o5.j" : "a5.i");
            Class<?> queue = Reflect.type(loader, original ? "q5.e" : "c5.d");
            String engine = original ? "u5." : "g5.";
            Class<?> job = Reflect.type(loader, engine + "x");
            bar = ColorOs16Plugin.state(entry, "ENTRY_STATUS_BAR");
            panel = ColorOs16Plugin.state(entry, "ENTRY_NOTIFICATION");
            candidates = Reflect.field(repository, "f", Map.class);
            scheduler = Reflect.field(repository, "l", queue);
            executor = Reflect.field(queue, "d", Reflect.type(loader, engine + "y"));
            target = Reflect.field(job, original ? "E" : "D", executor.getType());
            priority = Reflect.field(job, original ? "F" : "E", int.class);
            changed = Reflect.method(repository, "c", void.class, entry, boolean.class);
            key = Reflect.method(model, "getKey", String.class);
            views = Reflect.method(model, "j", List.class);
            pending = Reflect.method(queue, "a", Map.class, entry);
            task = job.getDeclaredConstructor(String.class);
            action = Reflect.type(loader, original ? "q5.d" : "c5.c").getDeclaredConstructor(job, queue, model, String.class);
            listener = Reflect.type(loader, original ? "q5.a" : "c5.a").getDeclaredConstructor(queue, entry);
            attach = Reflect.method(job, "s", Reflect.type(loader, engine + "e0"), Reflect.type(loader, engine + "n"));
            listen = Reflect.method(job, "h", boolean.class, Reflect.type(loader, engine + "j"));
            submit = job.getMethod(original ? "b" : "c", Object.class);
            if (!attach.getParameterTypes()[0].isAssignableFrom(action.getDeclaringClass())
                    || !listen.getParameterTypes()[0].isAssignableFrom(listener.getDeclaringClass()))
                throw new NoSuchMethodException("Native view build task");
        }

        @SuppressWarnings("unchecked")
        void enqueue(Object owner, Object entry, Predicate<String> converted) throws ReflectiveOperationException {
            Object value = ((Map<?, ?>) Reflect.get(candidates, owner)).get(entry);
            if (!(value instanceof List<?> data) || data.size() <= 20) return;
            Object queue = Reflect.get(scheduler, owner);
            Map<Object, Object> tasks = (Map<Object, Object>) Reflect.call(pending, queue, entry);
            extendQueue(data, tasks, model -> converted.test((String) Reflect.call(key, model)),
                    model -> Reflect.call(views, model) instanceof List<?> built && !built.isEmpty(), (model, i) -> {
                Object job = task.newInstance("Notification view");
                Reflect.call(attach, job, action.newInstance(job, queue, model, "Build notification view"));
                Reflect.call(listen, job, listener.newInstance(queue, entry));
                priority.setInt(job, i);
                target.set(job, Reflect.get(executor, queue));
                tasks.put(model, job);
                try { Reflect.call(submit, job, model); }
                catch (RuntimeException | LinkageError failure) {
                    tasks.remove(model, job);
                    throw failure;
                }
            });
        }
    }
}
