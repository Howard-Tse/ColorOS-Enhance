package dev.howard.colorosenhance.controlcenter;

import java.util.IdentityHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** The existing native holder owns the one QSTile callback. Its updates can arrive
 * on a worker thread while the UI is exchanging slots or recycling holders. */
final class FreeTileUpdates {
    private record Binding(Object tile,Object view) {}
    private final IdentityHashMap<Object,Binding> targets=new IdentityHashMap<>();
    private final Function<Object,Object> current;
    private final BiConsumer<Object,Object> forward;

    FreeTileUpdates(Function<Object,Object> current,BiConsumer<Object,Object> forward) {
        this.current=current;
        this.forward=forward;
    }

    synchronized void bind(FreeTileCards.Source source,Object view,Runnable seed) {
        Object holder=source.holder();
        if (targets.containsKey(holder) || source.tile()!=current.apply(holder))
            throw new IllegalStateException("Changed QS holder");
        seed.run();
        targets.put(holder,new Binding(source.tile(),view));
    }

    synchronized boolean deliver(Object holder,Object state) {
        Binding binding=targets.get(holder);
        if (binding==null || state==null || binding.tile!=current.apply(holder)) return false;
        // Native onStateChanged copies the state synchronously and posts its own
        // UI work. Keep that enqueue inside the lease, before the recycle barrier.
        forward.accept(binding.view,state);
        return true;
    }

    synchronized boolean release(FreeTileCards.Source source,Object view) {
        Binding binding=targets.get(source.holder());
        if (binding==null || binding.view!=view || binding.tile!=source.tile()) return false;
        targets.remove(source.holder());
        return true;
    }
}
