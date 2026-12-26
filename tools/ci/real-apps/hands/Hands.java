package com.dewijones92.totum.hands;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Bundle;
import android.util.Log;
import android.util.SparseArray;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Reads what every app shows and presses what it is told to, on every screen of the device. Android's own
 * `uiautomator dump` first waits for a second in which nothing moves, which a playing app never gives it.
 *
 * One request a connection, on the abstract socket totum-hands: "look", or "press", a tab, the app, a tab, a pattern,
 * or "further", a tab, the app: scrolls its page on by one screen.
 */
public final class Hands extends Instrumentation {
    private static final String SOCKET = "totum-hands";
    private UiAutomation ui;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        AccessibilityServiceInfo info = ui.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        ui.setServiceInfo(info);
        try (LocalServerSocket server = new LocalServerSocket(SOCKET)) {
            while (true) {
                try (LocalSocket caller = server.accept()) {
                    BufferedReader asked =
                            new BufferedReader(new InputStreamReader(caller.getInputStream(), StandardCharsets.UTF_8));
                    String answer = answer(asked.readLine());
                    caller.getOutputStream().write(answer.getBytes(StandardCharsets.UTF_8));
                } catch (Exception e) {
                    Log.w("totum-hands", "one request failed", e);
                }
            }
        } catch (java.io.IOException e) {
            Log.e("totum-hands", "no socket", e);
        }
    }

    private String answer(String asked) throws JSONException {
        ui.clearCache();
        String[] parts = asked == null ? new String[0] : asked.split("\t");
        if (parts.length == 3 && parts[0].equals("press")) {
            return press(parts[1], Pattern.compile(parts[2]));
        }
        if (parts.length == 2 && parts[0].equals("further")) {
            return further(parts[1]);
        }
        return look().toString();
    }

    private JSONArray look() throws JSONException {
        JSONArray windows = new JSONArray();
        SparseArray<List<AccessibilityWindowInfo>> screens = ui.getWindowsOnAllDisplays();
        for (int i = 0; i < screens.size(); i++) {
            for (AccessibilityWindowInfo window : screens.valueAt(i)) {
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null) continue;
                JSONArray nodes = new JSONArray();
                collect(root, nodes);
                Rect place = new Rect();
                window.getBoundsInScreen(place);
                windows.put(new JSONObject()
                        .put("app", String.valueOf(root.getPackageName()))
                        .put("screen", screens.keyAt(i))
                        .put("place", place.flattenToString())
                        .put("nodes", nodes));
            }
        }
        return windows;
    }

    private void collect(AccessibilityNodeInfo node, JSONArray into) throws JSONException {
        AccessibilityNodeInfo.RangeInfo range = node.getRangeInfo();
        if (node.getText() != null || node.getContentDescription() != null || range != null) {
            Rect place = new Rect();
            node.getBoundsInScreen(place);
            JSONObject said = new JSONObject()
                    .put("text", said(node))
                    .put("kind", String.valueOf(node.getClassName()))
                    .put("place", place.flattenToString());
            if (range != null) {
                said.put("at", range.getCurrent()).put("of", range.getMax());
            }
            into.put(said);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) collect(child, into);
        }
    }

    private String press(String app, Pattern wanted) {
        String answer = "absent";
        SparseArray<List<AccessibilityWindowInfo>> screens = ui.getWindowsOnAllDisplays();
        for (int i = 0; i < screens.size(); i++) {
            for (AccessibilityWindowInfo window : screens.valueAt(i)) {
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null || !app.contentEquals(String.valueOf(root.getPackageName()))) continue;
                AccessibilityNodeInfo found = find(root, wanted);
                if (found != null) answer = "mute";
                while (found != null && !found.isClickable()) found = found.getParent();
                if (found != null) {
                    return found.performAction(AccessibilityNodeInfo.ACTION_CLICK) ? "pressed" : "refused";
                }
            }
        }
        return answer;
    }

    private String further(String app) {
        SparseArray<List<AccessibilityWindowInfo>> screens = ui.getWindowsOnAllDisplays();
        for (int i = 0; i < screens.size(); i++) {
            for (AccessibilityWindowInfo window : screens.valueAt(i)) {
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null || !app.contentEquals(String.valueOf(root.getPackageName()))) continue;
                if (scrolled(root)) return "scrolled";
            }
        }
        return "at the end";
    }

    private boolean scrolled(AccessibilityNodeInfo node) {
        if (node.isScrollable() && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null && scrolled(child)) return true;
        }
        return false;
    }

    private AccessibilityNodeInfo find(AccessibilityNodeInfo node, Pattern wanted) {
        String said = said(node);
        if (said != null && node.isEnabled() && node.isVisibleToUser() && wanted.matcher(said).find()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            AccessibilityNodeInfo found = child == null ? null : find(child, wanted);
            if (found != null) return found;
        }
        return null;
    }

    private static String said(AccessibilityNodeInfo node) {
        CharSequence said = node.getText() != null ? node.getText() : node.getContentDescription();
        return said == null ? null : said.toString();
    }
}
