package io.github.hyperpriv;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** Optional SystemUI callback. Only subscribe while the native-launcher memory badge is visible. */
final class RecentsTaskObserver {
    private static final String TYPE = "com.android.systemui.shared.system.TaskStackChangeListener";
    private final Object registry, listener;
    private final Method register, unregister;
    private boolean subscribed;

    RecentsTaskObserver(ClassLoader loader, Runnable changed) throws ReflectiveOperationException {
        Class<?> callback = Class.forName(TYPE, false, loader);
        Class<?> owner = Class.forName(TYPE + "s", false, loader);
        if (!callback.isInterface()) throw new NoSuchMethodException(TYPE);
        callback.getMethod("onTaskStackChanged");
        for (Method method : callback.getMethods())
            if (method.getReturnType() != void.class) throw new NoSuchMethodException(method.getName());
        register = owner.getMethod("registerTaskStackListener", callback);
        unregister = owner.getMethod("unregisterTaskStackListener", callback);
        registry = owner.getField("INSTANCE").get(null);
        listener = Proxy.newProxyInstance(loader, new Class<?>[]{callback}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "equals": return proxy == args[0];
                case "hashCode": return System.identityHashCode(proxy);
                case "toString": return "HyperPrivRecentsTaskObserver";
                case "onTaskMovedToFront":
                case "onTaskStackChanged":
                    changed.run();
                    break;
            }
            return null;
        });
    }

    void setSubscribed(boolean enabled) throws ReflectiveOperationException {
        if (enabled == subscribed) return;
        (enabled ? register : unregister).invoke(registry, listener);
        subscribed = enabled;
    }
}
