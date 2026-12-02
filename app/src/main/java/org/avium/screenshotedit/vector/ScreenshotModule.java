package org.avium.screenshotedit.vector;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Looper;
import android.os.UserHandle;
import android.util.Log;
import android.view.SurfaceControl;
import android.view.View;
import android.view.Window;

import androidx.annotation.NonNull;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import io.github.libxposed.api.XposedModule;
import org.avium.screenshotedit.BuildConfig;
import org.avium.screenshotedit.EditorContract;

public final class ScreenshotModule extends XposedModule {
    private static final String TAG = "ScreenshotEdit";
    private static final String SYSTEM_UI = "com.android.systemui";
    private static final String SCREENSHOT_PROCESS = SYSTEM_UI + ":screenshot";
    private static final String SYSTEM_SCREENSHOT = SYSTEM_UI + ".screenshot.";
    private static final ComponentName EDITOR =
            new ComponentName(BuildConfig.APPLICATION_ID, "org.avium.screenshotedit.MainActivity");

    private boolean screenshotProcess;
    private boolean loggedPreviewFailure;
    private boolean loggedEditorFailure;

    @Override
    public void onModuleLoaded(@NonNull ModuleLoadedParam param) {
        screenshotProcess = SCREENSHOT_PROCESS.equals(param.getProcessName());
    }

    @Override
    public void onPackageReady(@NonNull PackageReadyParam param) {
        if (!screenshotProcess || !SYSTEM_UI.equals(param.getPackageName())) {
            return;
        }
        if (Build.VERSION.SDK_INT != 37) {
            log(Log.WARN, TAG, "Screenshot hooks require the Android 17 SystemUI");
            return;
        }
        ClassLoader loader = param.getClassLoader();
        installPreviewHook(loader);
        installEditorHook(loader);
    }

    private void installPreviewHook(ClassLoader loader) {
        try {
            Class<?> executor = loader.loadClass(SYSTEM_SCREENSHOT + "TakeScreenshotExecutorImpl");
            Class<?> controller = loader.loadClass(SYSTEM_SCREENSHOT + "ScreenshotController");
            Class<?> windowClass = loader.loadClass(SYSTEM_SCREENSHOT + "ScreenshotWindow");
            Class<?> data = loader.loadClass(SYSTEM_SCREENSHOT + "ScreenshotData");
            Method dispatch = findScreenshotDispatch(executor, controller, data);
            Field controllerWindow = field(controller, "window");
            Field phoneWindow = field(windowClass, "window");
            Field viewProxy = field(controller, "viewProxy");
            Method removeWindow = windowClass.getMethod("removeWindow");
            Method stopInputListening = viewProxy.getType().getDeclaredMethod("stopInputListening");
            stopInputListening.setAccessible(true);
            Method getViewRoot = View.class.getMethod("getViewRootImpl");
            Method getSurface = getViewRoot.getReturnType().getMethod("getSurfaceControl");
            Method apply = SurfaceControl.Transaction.class.getMethod("apply", boolean.class);

            hook(dispatch).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object handlerInstance = chain.getArg(0);
                if (Looper.getMainLooper().isCurrentThread() && controller.isInstance(handlerInstance)) {
                    try {
                        Object screenshotWindow = controllerWindow.get(handlerInstance);
                        Window window = (Window) phoneWindow.get(screenshotWindow);
                        View decor = window.peekDecorView();
                        if (decor != null && decor.isAttachedToWindow()) {
                            try {
                                SurfaceControl surface = (SurfaceControl) getSurface.invoke(getViewRoot.invoke(decor));
                                if (surface != null && surface.isValid()) {
                                    // Commit the hide before the system starts capturing on its worker thread.
                                    try (SurfaceControl.Transaction transaction = new SurfaceControl.Transaction()) {
                                        transaction.setVisibility(surface, false);
                                        apply.invoke(transaction, true);
                                    }
                                }
                            } finally {
                                // Keep the controller and its save callbacks alive for the next preview.
                                removeWindow.invoke(screenshotWindow);
                                stopInputListening.invoke(viewProxy.get(handlerInstance));
                            }
                        }
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                        if (!loggedPreviewFailure) {
                            loggedPreviewFailure = true;
                            log(Log.WARN, TAG, "Could not dismiss the previous screenshot window", failure);
                        }
                    }
                }
                return chain.proceed();
            });
            log(Log.INFO, TAG, "Installed screenshot preview hook");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            log(Log.WARN, TAG, "Preview hook unavailable in this SystemUI build", failure);
        }
    }

    private void installEditorHook(ClassLoader loader) {
        try {
            Class<?> executor = loader.loadClass(SYSTEM_SCREENSHOT + "ActionExecutor");
            Method startTransition = executor.getMethod("startSharedTransition",
                    Intent.class, UserHandle.class, boolean.class);
            Field windowField = field(executor, "window");
            Method contextAsUser = Context.class.getMethod("createContextAsUser", UserHandle.class, int.class);
            hook(startTransition).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Intent original = (Intent) chain.getArg(0);
                UserHandle owner = (UserHandle) chain.getArg(1);
                if (isScreenshotEdit(original)) {
                    Intent replacement = null;
                    try {
                        Window window = (Window) windowField.get(chain.getThisObject());
                        Context ownerContext = (Context) contextAsUser.invoke(window.getContext(), owner, 0);
                        ActivityInfo activity = ownerContext.getPackageManager().getActivityInfo(
                                EDITOR, PackageManager.ComponentInfoFlags.of(0));
                        if (activity.exported && activity.enabled && activity.applicationInfo.enabled) {
                            replacement = new Intent(original).setAction(Intent.ACTION_EDIT).setComponent(EDITOR);
                        } else {
                            logEditorUnavailable(null);
                        }
                    } catch (ReflectiveOperationException | PackageManager.NameNotFoundException
                            | RuntimeException | LinkageError failure) {
                        logEditorUnavailable(failure);
                    }
                    if (replacement != null) {
                        return chain.proceed(new Object[] {replacement, owner, chain.getArg(2)});
                    }
                }
                return chain.proceed();
            });
            log(Log.INFO, TAG, "Installed screenshot editor hook");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            log(Log.WARN, TAG, "Editor hook unavailable in this SystemUI build", failure);
        }
    }

    private static Method findScreenshotDispatch(Class<?> executor, Class<?> controller, Class<?> data)
            throws NoSuchMethodException {
        for (Method method : executor.getDeclaredMethods()) {
            if (!"dispatchToController".equals(method.getName()) || method.getParameterCount() != 5) {
                continue;
            }
            Class<?>[] parameters = method.getParameterTypes();
            // R8 replaces the handler, callback and continuation interfaces with concrete classes.
            if (parameters[0].isAssignableFrom(controller) && parameters[1] == data) {
                return method;
            }
        }
        throw new NoSuchMethodException(executor.getName() + ".dispatchToController");
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static boolean isScreenshotEdit(Intent intent) {
        return (Intent.ACTION_EDIT.equals(intent.getAction()) || Intent.ACTION_VIEW.equals(intent.getAction()))
                && intent.getData() != null
                && ContentResolver.SCHEME_CONTENT.equals(intent.getData().getScheme())
                && "image/png".equals(intent.getType())
                && EditorContract.SCREENSHOT.equals(intent.getStringExtra(EditorContract.EDIT_SOURCE));
    }

    private void logEditorUnavailable(Throwable failure) {
        if (!loggedEditorFailure) {
            loggedEditorFailure = true;
            log(Log.WARN, TAG, "Screenshot editor unavailable in the screenshot owner's profile", failure);
        }
    }
}
