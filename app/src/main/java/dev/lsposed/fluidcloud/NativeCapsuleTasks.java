package dev.lsposed.fluidcloud;

import java.lang.reflect.Field;
import java.util.function.Predicate;

/** Select another native task or the blank slot when a notification yields. */
final class NativeCapsuleTasks {
    private final NativeCapsuleCycle cycle;
    private final Field owner, state, selected, id;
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
        Class<?> item = lookup.load(CapsulePluginContract.flattened(type) ? CapsulePluginContract.FLATTENED + "el"
                : ColorOs16Plugin.capsule(type) ? "h4.a" : legacy ? "v4.a"
                : "com.oplus.systemui.plugins.seedling.capsule.data.model.a");
        id = Reflect.field(item, "a", String.class);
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
}
