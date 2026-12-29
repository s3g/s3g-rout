package com.s3g.midixy;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

public final class InsertMenuCheck extends Instrumentation {
    private GestureActivity activity;
    private String from = "OFF";

    @Override public void onCreate(Bundle arguments) { super.onCreate(arguments); start(); }

    private void ui(Callable<Void> work) throws Exception {
        FutureTask<Void> action = new FutureTask<>(work);
        runOnMainSync(action);
        action.get();
    }

    private Object field(String key) throws Exception {
        Field field = GestureActivity.class.getDeclaredField(key);
        field.setAccessible(true);
        return field.get(activity);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void page(String method, String enumType, String value) throws Exception {
        Class type = Class.forName(GestureActivity.class.getName() + "$" + enumType);
        Method entry = GestureActivity.class.getDeclaredMethod(method, type);
        entry.setAccessible(true);
        entry.invoke(activity, Enum.valueOf(type, value));
    }

    private View find(View v, Class<?> type, String text) {
        if (type.isInstance(v) && (text == null ||
                text.equalsIgnoreCase(((TextView)v).getText().toString()))) return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup)v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View found = find(g.getChildAt(i), type, text);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void click(String text) throws Exception {
        View button = find((View)field("upperPanel"), Button.class, text);
        if (button == null || !button.performClick()) throw new AssertionError("Missing button " + text + " from " + from);
    }

    private void checkPage(String next, String address) throws Exception {
        View panel = (View)field("upperPanel");
        if ("OFF".equals(next)) {
            if (find(panel, Button.class, "OFF") == null || find(panel, Button.class, "Type") != null)
                throw new AssertionError("Missing strip overview");
        } else {
            if (find(panel, TextView.class, address + "  /  " + next) == null)
                throw new AssertionError("Wrong title after " + from + " → " + next);
            for (RoutPercussionMix.Parameter p : RoutInsert.Type.valueOf(next.replace(' ', '_')).fields)
                if (find(panel, TextView.class, p.label) == null) throw new AssertionError("Missing " + next + " " + p.label);
        }
    }

    private void select(String next, String address) throws Exception {
        ui(() -> { click("OFF".equals(from) ? "OFF" : "Type"); return null; });
        ui(() -> {
            for (View root : WindowInspector.getGlobalWindowViews()) {
                ListView list = (ListView)find(root, ListView.class, null);
                if (list == null || list.getAdapter() == null) continue;
                for (int i = 0; i < list.getCount(); i++) {
                    if (!next.equals(list.getItemAtPosition(i))) continue;
                    list.performItemClick(list.getAdapter().getView(i, null, list), i, list.getItemIdAtPosition(i));
                    checkPage(next, address);
                    return null;
                }
            }
            throw new AssertionError("Missing chooser for " + next);
        });
        from = next;
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Intent open = new Intent(getTargetContext(),GestureActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity = (GestureActivity)startActivitySync(open);
            for (String bank : new String[]{"PERC", "SAMPLE", "SYNTH"}) {
                ui(() -> {
                    page("setBankInstrument", "BankInstrument", bank);
                    page("showNotePage","PercPage","INSERTS");
                    return null;
                });
                String address = bank.equals("SYNTH") ? "A:P1" : "A:N1";
                for (RoutInsert.Type origin : RoutInsert.TYPES) {
                    for (RoutInsert.Type target : RoutInsert.TYPES) {
                        if (origin == target) continue;
                        if (!from.equals(origin.label())) select(origin.label(), address);
                        select(target.label(), address);
                        if (target != RoutInsert.Type.OFF) ui(() -> {
                            click("Bypass");
                            click("Bypass");
                            checkPage(target.label(), address);
                            return null;
                        });
                    }
                }
                if (!from.equals("OFF")) select("OFF", address);
                // Paste and undo can replace settings without passing through the Type chooser.
                select("ROTARY", address);
                ui(() -> {
                    GestureEngine engine = (GestureEngine)field("engine");
                    RoutInsert[] slots = engine.synthMode() ? engine.synth.inserts : engine.percussion.inserts;
                    Method publish = GestureActivity.class.getDeclaredMethod("publishInserts", long.class);
                    publish.setAccessible(true);
                    for (RoutInsert.Type replacement : new RoutInsert.Type[]{RoutInsert.Type.PHASER, RoutInsert.Type.OFF}) {
                        slots[0] = RoutInsert.select(replacement);
                        publish.invoke(activity, android.os.SystemClock.uptimeMillis());
                        checkPage(replacement.name(), address);
                    }
                    return null;
                });
                from = "OFF";
            }
            result.putString("result","PASS: all directed type changes in PERC, SAMPLE and SYNTH; bypass twice per effect; every new field present.");
            finish(Activity.RESULT_OK,result);
        } catch (Throwable t) {
            result.putString("error",android.util.Log.getStackTraceString(t));
            finish(Activity.RESULT_CANCELED,result);
        }
    }
}
