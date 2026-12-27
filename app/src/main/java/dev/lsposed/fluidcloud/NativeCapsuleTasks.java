package dev.lsposed.fluidcloud;

import java.lang.reflect.Field;
import java.util.List;
import java.util.function.Predicate;

/** Keyguard uses the filtered slide only. Notification timeouts may also request the stock blank slot. */
final class NativeCapsuleTasks {
    record Task(String key, String service) { }
    private final NativeCapsuleCycle cycle;
    private final Field owner, state, selected, id, service;
    private final Object normal;

    NativeCapsuleTasks(NativeCapsuleAppearance.Lookup lookup, NativeCapsuleCycle cycle, boolean legacy) throws ReflectiveOperationException {
        this.cycle = cycle;
        Class<?> type = lookup.load(NativeCapsuleAppearance.VIEWS + "CapsuleContainer");
        var contract = CapsulePluginContract.resolve(type,legacy,lookup);
        owner = contract.owner();
        state = contract.state();
        normal = ColorOs16Plugin.state(state.getType(), "NORMAL");
        Class<?> vm = owner.getType();
        selected = cycle.selectionField(vm);
        var templates = ColorOs16Plugin.templates(type);
        Class<?> item = lookup.load(CapsulePluginContract.flattened(type) ? CapsulePluginContract.FLATTENED + "el"
                : templates != null ? templates.data + "a" : legacy ? "v4.a"
                : "com.oplus.systemui.plugins.seedling.capsule.data.model.a");
        id = Reflect.field(item, "a", String.class);
        service = Reflect.field(item, "v", String.class);
    }

    private Task task(Object item) {
        if (!id.getDeclaringClass().isInstance(item)) return null;
        String name = (String) Reflect.get(id,item);
        String type = (String) Reflect.get(service,item);
        return name == null || name.isBlank() || type == null || type.isBlank() ? null : new Task(name,type);
    }

    String swipeTarget(Object helper, int index) {
        return key(cycle.candidate(helper, index));
    }

    // The persistent empty slot deliberately has no service ID.
    private String key(Object item) {
        return id.getDeclaringClass().isInstance(item) ? (String) Reflect.get(id, item) : null;
    }

    boolean yieldNotification(NativeCapsuleSelection.Pill pill, Predicate<String> yielded) {
        if (!pill.current() || Reflect.get(state, pill.view().getParent()) != normal) return false;
        Object model = Reflect.get(owner, pill.view().getParent());
        if (model == null || !pill.key().equals(Reflect.get(selected, model))) return false;
        Object helper = cycle.helper(model);
        if (helper == null) return false;
        var tasks = cycle.candidates(model).stream().map(this::key).toList();
        int from = -1, empty = -1, next = -1;
        for (int i = 0; i < tasks.size(); i++) {
            String candidate = tasks.get(i);
            if (candidate == null || candidate.isBlank()) return false;
            if (pill.key().equals(candidate)) from = i;
            else if (NativePersistentCapsule.KEY.equals(candidate)) empty = i;
            else if (next < 0 && !yielded.test(candidate)) next = i;
        }
        if (from < 0 || !pill.current()) return false;
        if (next < 0) next = empty;
        if (next < 0) {
            Reflect.call(cycle.hide, helper, from, tasks.size(), 0, 0);
            return true;
        }
        Reflect.call(cycle.slide, helper, from, next, 0, 0);
        return tasks.get(next).equals(Reflect.get(selected, model));
    }

    Task current(NativeCapsuleSelection.Pill pill) {
        try {
            Object model = Reflect.get(owner,pill.view().getParent());
            if (model == null || !pill.key().equals(Reflect.get(selected,model))) return null;
            for (Object item : cycle.candidates(model)) {
                Task task = task(item);
                if (task != null && pill.key().equals(task.key())) return task;
            }
        } catch (RuntimeException | LinkageError unavailable) { /* Unsupported candidate layout. */ }
        return null;
    }

    static int target(List<Task> tasks, int from, int gesture, Predicate<Task> allowed) {
        if (from < 0 || from >= tasks.size() || tasks.get(from) == null || !allowed.test(tasks.get(from))) return -1;
        int index = from;
        for (int i=1; i<tasks.size(); i++) {
            index = NativeCapsuleCycle.target(tasks.size(),index,gesture);
            if (index < 0) return -1;
            Task candidate = tasks.get(index);
            if (candidate != null && !candidate.key().equals(tasks.get(from).key()) && allowed.test(candidate)) return index;
        }
        return -1;
    }

    boolean hasAlternative(NativeCapsuleSelection.Pill pill, Predicate<Task> allowed) {
        Object container = pill.view().getParent();
        Object model = Reflect.get(owner,container);
        if (model == null || !pill.key().equals(Reflect.get(selected,model))) return false;
        for (Object item : cycle.candidates(model)) {
            Task task = task(item);
            if (task != null && !pill.key().equals(task.key()) && allowed.test(task)) return true;
        }
        return false;
    }

    Task slide(NativeCapsuleSelection.Pill pill, int gesture, Predicate<Task> allowed) {
        if (!pill.current()) return null;
        Object container = pill.view().getParent();
        if (Reflect.get(state,container) != normal) return null;
        Object model = Reflect.get(owner,container);
        if (model == null || !pill.key().equals(Reflect.get(selected,model))) return null;
        Object helper = cycle.helper(model);
        if (helper == null) return null;
        List<Task> tasks = cycle.candidates(model).stream().map(this::task).toList();
        int from = -1;
        for (int i=0; i<tasks.size(); i++) if (tasks.get(i) != null && pill.key().equals(tasks.get(i).key())) {
            if (from >= 0) return null;
            from = i;
        }
        int to = target(tasks,from,gesture,allowed);
        if (to < 0 || !pill.current() || Reflect.get(owner,container) != model
                || !pill.key().equals(Reflect.get(selected,model))
                || !tasks.equals(cycle.candidates(model).stream().map(this::task).toList())) return null;
        Reflect.call(cycle.slide, helper, from, to, gesture, gesture);
        return tasks.get(to).key().equals(Reflect.get(selected,model)) ? tasks.get(to) : null;
    }
}
