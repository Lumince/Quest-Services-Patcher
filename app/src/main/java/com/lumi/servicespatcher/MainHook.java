package com.lumi.servicespatcher;

import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam;

/**
 * Bypasses protected-package and protected-permission-prefix checks in system_server
 * (services.jar / PackageManagerService + ProtectedPermissionPrefixList).
 *
 * Patch 1 – ProtectedPermissionPrefixList.isInProtectedPrefix(String)
 *   Always returns false so no permission string is ever blocked for having a protected prefix.
 *
 * Patch 2 – ProtectedPackages.isPackageStateProtected(int, String)
 *   Always returns false so PackageManagerService never throws SecurityException when
 *   disabling a package it considers "protected" (covers every call-site in system_server,
 *   not just setEnabledSettings).
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String TAG = "ServicesPatcher";

    private static final String PROTECTED_PREFIX_LIST_CLASS =
            "com.android.server.pm.permission.ProtectedPermissionPrefixList";
    private static final String PROTECTED_PACKAGES_CLASS =
            "com.android.server.pm.ProtectedPackages";

    /**
     * Written by system_server after the hooks are installed, so the app can show whether they
     * loaded without depending on logcat (whose buffer rolls over long before most people open
     * the app). The pid ties it to this system_server run: after a soft reboot without the
     * module, the old file's pid no longer matches and the app knows it is stale.
     */
    static final String STATUS_FILE = "/data/system/servicespatcher_status";

    @Override
    public void handleLoadPackage(final LoadPackageParam lpparam) {
        if (!"android".equals(lpparam.packageName)) return;

        Log.i(TAG, "Loaded into system_server (pid=" + android.os.Process.myPid() + ")");

        boolean prefixOk = hookProtectedPermissionPrefixList(lpparam);
        boolean packagesOk = hookProtectedPackages(lpparam);
        writeStatus(prefixOk, packagesOk);
    }

    /** Best effort only: a failure here must never affect system_server */
    private static void writeStatus(boolean prefixOk, boolean packagesOk) {
        if (android.os.Process.myUid() != android.os.Process.SYSTEM_UID) return;
        try {
            String body = "pid=" + android.os.Process.myPid() + "\n"
                    + "prefix=" + (prefixOk ? "hooked" : "failed") + "\n"
                    + "packages=" + (packagesOk ? "hooked" : "failed") + "\n";
            File tmp = new File(STATUS_FILE + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(body.getBytes(StandardCharsets.UTF_8));
            }
            if (!tmp.renameTo(new File(STATUS_FILE))) {
                Log.w(TAG, "Couldn't write " + STATUS_FILE);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Couldn't write " + STATUS_FILE, t);
        }
    }

    /**
     * ProtectedPermissionPrefixList.isInProtectedPrefix(String) -> false
     *
     * Original iterates mPrefixes and returns true if the given permission starts with
     * any protected prefix. Replaced entirely to always return false, allowing apps to
     * declare or use permissions with otherwise-protected prefixes.
     */
    private boolean hookProtectedPermissionPrefixList(final LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(
                    PROTECTED_PREFIX_LIST_CLASS,
                    lpparam.classLoader,
                    "isInProtectedPrefix",
                    String.class,
                    new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(MethodHookParam param) {
                            Log.d(TAG, "isInProtectedPrefix(\"" + param.args[0] + "\") -> false");
                            return false;
                        }
                    });
            Log.i(TAG, "Hooked " + PROTECTED_PREFIX_LIST_CLASS + ".isInProtectedPrefix");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook " + PROTECTED_PREFIX_LIST_CLASS + ".isInProtectedPrefix", t);
            return false;
        }
    }

    /**
     * ProtectedPackages.isPackageStateProtected(int userId, String packageName) -> false
     *
     * Original checks whether a package is in the protected-packages list for a given user.
     * PackageManagerService.setEnabledSettings() calls this and throws SecurityException
     * ("Cannot disable a protected package: ...") when it returns true. Replaced entirely
     * to always return false, letting any package be disabled regardless of protected status.
     *
     * Hooking at this level rather than inside setEnabledSettings covers every call-site
     * across system_server, making the patch version-agnostic.
     */
    private boolean hookProtectedPackages(final LoadPackageParam lpparam) {
        try {
            XposedHelpers.findAndHookMethod(
                    PROTECTED_PACKAGES_CLASS,
                    lpparam.classLoader,
                    "isPackageStateProtected",
                    int.class,
                    String.class,
                    new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(MethodHookParam param) {
                            Log.d(TAG, "isPackageStateProtected(userId=" + param.args[0]
                                    + ", pkg=\"" + param.args[1] + "\") -> false");
                            return false;
                        }
                    });
            Log.i(TAG, "Hooked " + PROTECTED_PACKAGES_CLASS + ".isPackageStateProtected");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to hook " + PROTECTED_PACKAGES_CLASS + ".isPackageStateProtected", t);
            return false;
        }
    }
}
