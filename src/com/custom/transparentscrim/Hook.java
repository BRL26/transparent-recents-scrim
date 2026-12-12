package com.custom.transparentscrim;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * Removes the overview scrim behind recents completely, including the
 * fade-in that happens while the recents transition is running.
 *
 * The launcher animates a ScrimColors pair (background + foreground) from
 * the current state to the target state. Hooking the final setBackgroundColor
 * write is not enough: the target color itself is the gray overviewScrimColor,
 * and the tiny final setter can be inlined by ART. So the color sources are
 * forced to ScrimColors(0, 0) instead, and a draw-time safety net clears any
 * color that still manages to reach the ScrimView.
 */
public class Hook implements IXposedHookLoadPackage {
    private static final String LAUNCHER = "com.google.android.apps.nexuslauncher";
    private static final String TAG = "transparentscrim: ";
    private static final String SCRIM_COLORS_CLASS = "com.android.launcher3.views.ScrimColors";

    private static Constructor<?> sScrimColorsCtor;
    private static boolean sLoggedBypass;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!LAUNCHER.equals(lpparam.packageName)) {
            return;
        }
        XposedBridge.log(TAG + "loaded in " + lpparam.packageName);
        ClassLoader cl = lpparam.classLoader;

        Class<?> scrimColors = classIfExists(SCRIM_COLORS_CLASS, cl);
        if (scrimColors != null) {
            try {
                sScrimColorsCtor = scrimColors.getConstructor(int.class, int.class);
            } catch (Throwable t) {
                XposedBridge.log(TAG + "ScrimColors constructor missing: " + t);
            }
        }

        int neutralized = 0;
        // RecentsActivity state animations (fallback recents provider).
        neutralized += hookTransparentScrim("com.android.quickstep.fallback.RecentsState", "getScrimColor", cl);
        // The settle animation to a gesture end target.
        neutralized += hookTransparentScrim("com.android.quickstep.FallbackActivityInterface", "getOverviewScrimColorForState", cl);
        // Pixel Launcher workspace states (not used while another launcher is home).
        neutralized += hookTransparentScrim("com.android.quickstep.LauncherActivityInterface", "getOverviewScrimColorForState", cl);
        // Desktop/windowed recents.
        neutralized += hookTransparentScrim("com.android.quickstep.FallbackWindowInterface", "getOverviewScrimColorForState", cl);
        XposedBridge.log(TAG + "scrim color sources neutralized=" + neutralized);

        final XC_MethodHook zeroColor = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                Object[] args = param.args;
                if (args != null && args.length > 0 && args[0] instanceof Integer) {
                    int original = (Integer) args[0];
                    if (original != 0 && !sLoggedBypass) {
                        sLoggedBypass = true;
                        XposedBridge.log(TAG + "direct scrim color 0x" + Integer.toHexString(original) + " -> 0");
                    }
                    args[0] = 0;
                }
            }
        };

        Class<?> scrimView = classIfExists("com.android.launcher3.views.ScrimView", cl);
        int hooked = 0;
        if (scrimView != null) {
            for (Method method : scrimView.getDeclaredMethods()) {
                String name = method.getName();
                if (name.equals("setScrimColor") || name.equals("setBackgroundColor")) {
                    XposedBridge.hookMethod(method, zeroColor);
                    hooked++;
                }
            }
            // Safety net: if a color write bypassed the hooks (for example an
            // inlined final setter), make sure it never reaches the screen.
            for (Method method : scrimView.getDeclaredMethods()) {
                if (!method.getName().equals("onDraw") || method.getParameterTypes().length != 1) {
                    continue;
                }
                if (!method.getParameterTypes()[0].getName().equals("android.graphics.Canvas")) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (!(param.thisObject instanceof View)) {
                            return;
                        }
                        View view = (View) param.thisObject;
                        clearColor(view.getBackground());
                        clearColor(view.getForeground());
                    }
                });
            }
        }
        XposedBridge.log(TAG + "ScrimView methods hooked=" + hooked);

        // The recents window itself must not flash its theme background.
        Class<?> recentsActivity = classIfExists("com.android.quickstep.RecentsActivity", cl);
        if (recentsActivity != null) {
            for (Method method : recentsActivity.getDeclaredMethods()) {
                if (!method.getName().equals("onCreate")) {
                    continue;
                }
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.thisObject instanceof Activity) {
                            ((Activity) param.thisObject).getWindow()
                                    .setBackgroundDrawable(new ColorDrawable(0));
                        }
                    }
                });
            }
        }
        XposedBridge.log(TAG + "RecentsActivity window cleared");
    }

    private static int hookTransparentScrim(String className, String methodName, ClassLoader cl) {
        if (sScrimColorsCtor == null) {
            return 0;
        }
        Class<?> target = classIfExists(className, cl);
        if (target == null) {
            return 0;
        }
        int hooked = 0;
        for (Method method : target.getDeclaredMethods()) {
            if (!method.getName().equals(methodName)) {
                continue;
            }
            if (!SCRIM_COLORS_CLASS.equals(method.getReturnType().getName())) {
                continue;
            }
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    try {
                        param.setResult(sScrimColorsCtor.newInstance(0, 0));
                    } catch (Throwable t) {
                        XposedBridge.log(TAG + "transparent scrim failed: " + t);
                    }
                }
            });
            hooked++;
        }
        return hooked;
    }

    private static void clearColor(Drawable drawable) {
        if (!(drawable instanceof ColorDrawable)) {
            return;
        }
        ColorDrawable colorDrawable = (ColorDrawable) drawable;
        if (colorDrawable.getColor() != 0) {
            if (!sLoggedBypass) {
                sLoggedBypass = true;
                XposedBridge.log(TAG + "draw-time bypass 0x"
                        + Integer.toHexString(colorDrawable.getColor()) + " cleared");
            }
            colorDrawable.setColor(0);
        }
    }

    private static Class<?> classIfExists(String name, ClassLoader cl) {
        try {
            return Class.forName(name, false, cl);
        } catch (Throwable t) {
            return null;
        }
    }
}
