package io.github.hyperpriv;

import com.android.systemui.shared.system.TaskStackChangeListener;
import com.android.systemui.shared.system.TaskStackChangeListeners;
import java.util.List;

public final class RecentsTaskObserverCheck {
    public static void main(String[] args) throws Exception {
        List<TaskStackChangeListener> listeners=TaskStackChangeListeners.INSTANCE.listeners;
        int[] callbacks={0};
        RecentsTaskObserver observer=new RecentsTaskObserver(
                RecentsTaskObserverCheck.class.getClassLoader(), () -> callbacks[0]++);
        for (int i=1; i<=3; i++) {
            observer.setSubscribed(true);
            observer.setSubscribed(true);
            if (listeners.size()!=1) throw new AssertionError("duplicate subscription");
            listeners.get(0).onTaskStackChangedBackground();
            listeners.get(0).onTaskStackChanged();
            listeners.get(0).onTaskMovedToFront();
            if (callbacks[0]!=i*2) throw new AssertionError("incorrect callback routing");
            observer.setSubscribed(false);
            observer.setSubscribed(false);
            if (!listeners.isEmpty()) throw new AssertionError("listener leak");
        }
        System.out.println("OS4 recents task observer callbacks and repeated registration/removal passed");
    }
}
