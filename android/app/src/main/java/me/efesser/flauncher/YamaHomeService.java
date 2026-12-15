/*
 * YaMa Launcher (based on FLauncher)
 * Copyright (C) 2026
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package me.efesser.flauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Makes YaMa the launcher the Home button opens, the way Projectivy does on
 * Fire TV (Fire OS doesn't let you pick another home app).
 *
 * The Home button press itself is caught and opens YaMa, so the Fire TV home
 * screen never shows and its Settings (which open inside that same screen)
 * are never touched. Holding Home opens the Fire TV home screen instead.
 * At startup, the first Fire TV home screen is also replaced by YaMa.
 *
 * Switched on once with ADB:
 * adb shell settings put secure enabled_accessibility_services app.yama.launcher/me.efesser.flauncher.YamaHomeService
 * adb shell settings put secure accessibility_enabled 1
 */
public class YamaHomeService extends AccessibilityService {
    static final String PREFS = "yama_home_button";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_PAUSE_UNTIL = "pause_until";

    private static final String TAG = "YamaHome";
    private static final long LONG_PRESS_MS = 700;
    private static final long STARTUP_WINDOW_MS = 3 * 60_000;

    private long homeDownAt = -1;
    private long connectedAt = 0;
    private boolean startupHandled = false;

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Whether the person switched the service on in the system (with ADB). */
    static boolean isServiceOn(Context context) {
        String services = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return services != null && services.contains(context.getPackageName() + "/" + YamaHomeService.class.getName());
    }

    private boolean active() {
        SharedPreferences prefs = prefs(this);
        return prefs.getBoolean(KEY_ENABLED, true) && System.currentTimeMillis() >= prefs.getLong(KEY_PAUSE_UNTIL, 0);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        connectedAt = SystemClock.elapsedRealtime();
        Log.i(TAG, "Home button helper started");
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) return false;
        if (!active()) {
            homeDownAt = -1;
            return false;   // let Fire TV handle Home as usual
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() == 0) homeDownAt = event.getEventTime();
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            long held = homeDownAt < 0 ? 0 : event.getEventTime() - homeDownAt;
            homeDownAt = -1;
            if (held >= LONG_PRESS_MS) {
                Log.i(TAG, "Home held: opening the Fire TV home screen");
                openFireTvHome(this);
            } else {
                Log.i(TAG, "Home pressed: opening YaMa");
                openYama();
            }
            return true;
        }
        return true;
    }

    /** At startup, replace the first Fire TV home screen with YaMa. */
    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (startupHandled || event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (SystemClock.elapsedRealtime() - connectedAt > STARTUP_WINDOW_MS) {
            startupHandled = true;
            return;
        }
        CharSequence pkg = event.getPackageName();
        CharSequence cls = event.getClassName();
        if (pkg == null || cls == null) return;
        if (pkg.toString().equals("com.amazon.tv.launcher") && cls.toString().contains("HomeActivity") && active()) {
            startupHandled = true;
            Log.i(TAG, "Startup: replacing the Fire TV home screen with YaMa");
            openYama();
        } else if (pkg.toString().equals(getPackageName())) {
            startupHandled = true;
        }
    }

    private void openYama() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setAction(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try {
            startActivity(intent);
        } catch (Exception e) {
            Log.w(TAG, "Couldn't open YaMa", e);
        }
    }

    /** Opens the Fire TV home screen and leaves Home alone for a minute. */
    static boolean openFireTvHome(Context context) {
        prefs(context).edit().putLong(KEY_PAUSE_UNTIL, System.currentTimeMillis() + 60_000).apply();
        Intent home = new Intent(Intent.ACTION_MAIN);
        home.addCategory(Intent.CATEGORY_HOME);
        home.setPackage("com.amazon.tv.launcher");
        home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(home);
            return true;
        } catch (Exception e) {
            try {
                Intent fallback = context.getPackageManager().getLaunchIntentForPackage("com.amazon.tv.launcher");
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(fallback);
                    return true;
                }
            } catch (Exception ignored) {
            }
            return false;
        }
    }

    @Override
    public void onInterrupt() {
    }
}
