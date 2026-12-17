package com.android.systemui.shared.system;

public interface TaskStackChangeListener {
    void onTaskStackChanged();
    void onTaskMovedToFront();
    void onTaskStackChangedBackground();
}
