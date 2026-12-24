package com.instrumentalist.krs.utils.render;


import java.lang.reflect.Method;

public final class IrisCompat {
    private static boolean lookedUp;
    private static Object api;
    private static Method shaderPackInUse;

    private IrisCompat() {
    }

    private static void lookUp() {
        if (lookedUp)
            return;
        lookedUp = true;
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            api = apiClass.getMethod("getInstance").invoke(null);
            shaderPackInUse = apiClass.getMethod("isShaderPackInUse");
        } catch (ReflectiveOperationException | LinkageError ignored) {
            api = null;
        }
    }

    public static boolean isShaderPackInUse() {
        lookUp();
        return call(api, shaderPackInUse);
    }

    private static boolean call(Object target, Method method) {
        if (target == null || method == null)
            return false;
        try {
            return (Boolean) method.invoke(target);
        } catch (ReflectiveOperationException | ClassCastException ignored) {
            return false;
        }
    }
}
