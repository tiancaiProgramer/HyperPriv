package com.android.systemui.shared.system;

import java.util.ArrayList;

public final class TaskStackChangeListeners {
    public static final TaskStackChangeListeners INSTANCE = new TaskStackChangeListeners();
    public final ArrayList<TaskStackChangeListener> listeners = new ArrayList<>();

    public void registerTaskStackListener(TaskStackChangeListener listener) { listeners.add(listener); }
    public void unregisterTaskStackListener(TaskStackChangeListener listener) {
        if (!listeners.remove(listener)) throw new AssertionError("listener was not registered");
    }
}
