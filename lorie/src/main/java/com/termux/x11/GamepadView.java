package com.termux.x11;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import com.termux.x11.input.InputStub;

import java.util.ArrayList;

/** Mando virtual editable: botones, cruceta, stick, touchpad y rueda. */
@SuppressLint("ViewConstructor")
public class GamepadView extends View {
    private static final int BUTTON = 0, DPAD = 1, STICK = 2, PAD = 3, WHEEL = 4;
    private static final String[] TYPES = {"Botón", "Cruceta", "Stick", "Touchpad", "Rueda"};
    private static final String[] NAMES = {"clic izq", "clic der", "clic medio", "E", "Esc", "espacio", "Shift", "Ctrl", "Enter", "Tab", "Q", "R", "F", "C", "1", "2", "3"};
    private static final int[] CODES = {-1, -3, -2, KeyEvent.KEYCODE_E, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_Q, KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_C,
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3};
    private static final int[][] DIRS = {
            {KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D},
            {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT}};

    private static class Control {
        int type, code;
        float x, y, s;
        float dx, dy;
        final boolean[] down = new boolean[4];
        Control(int type, int code, float x, float y, float s) {
            this.type = type; this.code = code; this.x = x; this.y = y; this.s = s;
        }
    }

    private final MainActivity activity;
    private final LorieView x;
    private final SharedPreferences store;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ArrayList<Control> controls = new ArrayList<>();
    private final Control[] owner = new Control[32];
    private final int[] part = new int[32];
    private final float[] lastX = new float[32], lastY = new float[32];
    private Boolean land;
    private boolean editing, moved;
    private Control dragged;

    public GamepadView(MainActivity context, LorieView view) {
        super(context);
        activity = context;
        x = view;
        store = context.getSharedPreferences("gamepad", 0);
    }

    /** Cuánto se ensancha la imagen en horizontal. */
    public float stretch() {
        return store.getFloat("stretch", 1.3f);
    }

    private String key() {
        return land ? "land" : "port";
    }

    private void load() {
        View root = (View) getParent();
        boolean now = root.getWidth() > root.getHeight();
        if (land != null && land == now)
            return;
        releaseAll();
        land = now;
        controls.clear();
        String saved = store.getString(key(), null);
        if (saved == null)
            saved = land ? "2,0,.10,.42,1;0,62,.10,.83,1;0,33,.845,.13,1;0,111,.95,.13,1;3,0,.897,.50,1;4,0,.897,.84,1"
                    : "2,0,.20,.38,1;0,62,.27,.83,1;0,33,.70,.18,1;0,111,.88,.18,1;3,0,.78,.66,1;4,0,.50,.45,1";
        for (String item : saved.split(";")) {
            String[] f = item.split(",");
            if (f.length == 5)
                controls.add(new Control(Integer.parseInt(f[0]), Integer.parseInt(f[1]),
                        Float.parseFloat(f[2]), Float.parseFloat(f[3]), Float.parseFloat(f[4])));
        }
    }

    private void save() {
        StringBuilder b = new StringBuilder();
        for (Control c : controls)
            b.append(c.type).append(',').append(c.code).append(',').append(c.x).append(',').append(c.y).append(',').append(c.s).append(';');
        store.edit().putString(key(), b.toString()).apply();
    }

    // {centro x, centro y, medio ancho, medio alto}
    private float[] box(Control c) {
        float u = Math.min(getWidth(), getHeight()) * c.s;
        float w, h;
        if (c.type == BUTTON) {
            h = u * .08f;
            w = c.code == KeyEvent.KEYCODE_SPACE ? h * 2.2f : h;
        } else if (c.type == PAD) {
            w = u * .19f;
            h = u * .18f;
        } else if (c.type == WHEEL) {
            w = u * .065f;
            h = w * 1.8f;
        } else
            w = h = u * .16f;
        return new float[]{c.x * getWidth(), c.y * getHeight(), w, h};
    }

    private float[] gear() {
        float r = Math.min(getWidth(), getHeight()) * .045f;
        return new float[]{land ? r * 1.2f : getWidth() * .5f, r * 1.2f, r, r};
    }

    private static boolean inside(float[] b, float px, float py) {
        return Math.abs(px - b[0]) <= b[2] && Math.abs(py - b[1]) <= b[3];
    }

    private static String name(int code) {
        for (int i = 0; i < CODES.length; i++)
            if (CODES[i] == code)
                return NAMES[i];
        return "?";
    }

    private void rect(Canvas canvas, float[] b, int color, float round) {
        paint.setColor(color);
        canvas.drawRoundRect(b[0] - b[2], b[1] - b[3], b[0] + b[2], b[1] + b[3], round, round, paint);
    }

    private void text(Canvas canvas, String s, float cx, float cy, float size) {
        paint.setColor(Color.WHITE);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(size);
        canvas.drawText(s, cx, cy + size * .35f, paint);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        load();
        for (Control c : controls) {
            float[] b = box(c);
            boolean held = false;
            for (int id = 0; id < owner.length; id++)
                held |= owner[id] == c && (c.type != PAD || part[id] == 0);
            float small = Math.min(b[2], b[3]) * .4f;
            rect(canvas, b, held ? 0xFF8A0A93 : 0xFF262A38, c.type == PAD ? small : Math.min(b[2], b[3]));
            if (c.type == BUTTON)
                text(canvas, name(c.code), b[0], b[1], b[3] * .65f);
            else if (c.type == PAD) {
                text(canvas, "touchpad", b[0], b[1] - b[3] * .25f, small * .7f);
                for (int side = -1; side <= 1; side += 2) {
                    float[] bar = {b[0] + side * b[2] * .5f, b[1] + b[3] * .72f, b[2] * .47f, b[3] * .25f};
                    rect(canvas, bar, 0xFF3A4055, 8);
                    text(canvas, side < 0 ? "izq" : "der", bar[0], bar[1], bar[3]);
                }
            } else if (c.type == WHEEL)
                text(canvas, "↕", b[0], b[1], b[2]);
            else if (c.type == DPAD) {
                String[] arrows = {"▲", "◀", "▼", "▶"};
                for (int i = 0; i < 4; i++)
                    text(canvas, arrows[i], b[0] + (i == 1 ? -.65f : i == 3 ? .65f : 0) * b[2],
                            b[1] + (i == 0 ? -.65f : i == 2 ? .65f : 0) * b[3], b[2] * .28f);
            } else {
                rect(canvas, new float[]{b[0] + c.dx * b[2] * .6f, b[1] + c.dy * b[3] * .6f, b[2] * .42f, b[3] * .42f}, 0x96FFFFFF, b[2]);
                text(canvas, c.code == 0 ? "WASD" : "flechas", b[0], b[1] - b[3] * .75f, b[2] * .2f);
            }
        }
        float[] g = gear();
        rect(canvas, g, editing ? 0xFF2E7D32 : 0xFF262A38, g[2]);
        text(canvas, editing ? "✔" : "⚙", g[0], g[1], g[2]);
    }

    private void send(int code, boolean down) {
        if (code < 0)
            x.sendMouseEvent(0, 0, code == -1 ? InputStub.BUTTON_LEFT : code == -2 ? InputStub.BUTTON_MIDDLE : InputStub.BUTTON_RIGHT, down, true);
        else
            x.sendKeyEvent(0, code, down);
    }

    private void steer(Control c, float nx, float ny) {
        float len = Math.max(1f, (float) Math.hypot(nx, ny));
        c.dx = nx / len;
        c.dy = ny / len;
        boolean[] want = {c.dy < -.35f, c.dx < -.35f, c.dy > .35f, c.dx > .35f};
        for (int i = 0; i < 4; i++)
            if (want[i] != c.down[i]) {
                c.down[i] = want[i];
                send(DIRS[c.code == 1 ? 1 : 0][i], want[i]);
            }
    }

    private void start(int id, Control c, float px, float py) {
        float[] b = box(c);
        owner[id] = c;
        lastX[id] = px;
        lastY[id] = py;
        part[id] = c.type == PAD && py > b[1] + b[3] * .45f ? (px < b[0] ? 1 : 2) : 0;
        if (c.type == BUTTON)
            send(c.code, true);
        else if (part[id] != 0)
            send(part[id] == 1 ? -1 : -3, true);
        else if (c.type == DPAD || c.type == STICK)
            steer(c, (px - b[0]) / b[2], (py - b[1]) / b[3]);
    }

    private void move(int id, float px, float py) {
        Control c = owner[id];
        if (c == null || part[id] != 0)
            return;
        if (c.type == PAD)
            x.sendMouseEvent((px - lastX[id]) * 1.6f, (py - lastY[id]) * 1.6f, 0, false, true);
        else if (c.type == WHEEL)
            x.sendMouseWheelEvent(0, (py - lastY[id]) * 100 / (24 * getResources().getDisplayMetrics().density));
        else if (c.type == DPAD || c.type == STICK) {
            float[] b = box(c);
            steer(c, (px - b[0]) / b[2], (py - b[1]) / b[3]);
        }
        lastX[id] = px;
        lastY[id] = py;
    }

    private void stop(int id) {
        Control c = owner[id];
        if (c == null)
            return;
        owner[id] = null;
        if (c.type == BUTTON)
            send(c.code, false);
        else if (part[id] != 0)
            send(part[id] == 1 ? -1 : -3, false);
        else if (c.type == DPAD || c.type == STICK)
            steer(c, 0, 0);
    }

    /** Suelta todo para que no quede ninguna tecla o botón trabado. */
    public void releaseAll() {
        for (int id = 0; id < owner.length; id++)
            stop(id);
        invalidate();
    }

    private void choose(String title, String[] items, java.util.function.IntConsumer pick) {
        new AlertDialog.Builder(activity).setTitle(title)
                .setItems(items, (d, i) -> pick.accept(i)).show();
    }

    private void menu() {
        choose("Controles", new String[]{"Mover y editar", "Agregar control", "Ancho de imagen", "Restaurar"}, i -> {
            if (i == 0)
                editing = true;
            else if (i == 1)
                choose("Agregar", TYPES, type -> {
                    Control c = new Control(type, type == BUTTON ? KeyEvent.KEYCODE_E : 0, land ? .1f : .5f, .6f, 1);
                    controls.add(c);
                    editing = true;
                    save();
                    invalidate();
                    if (type == BUTTON)
                        pickKey(c);
                });
            else if (i == 2)
                choose("Estirar por lado", new String[]{"0%", "10%", "15%", "20%"}, n -> {
                    store.edit().putFloat("stretch", new float[]{1f, 1.2f, 1.3f, 1.4f}[n]).apply();
                    activity.layoutGamepad();
                });
            else {
                store.edit().remove(key()).apply();
                land = null;
            }
            invalidate();
        });
    }

    private void pickKey(Control c) {
        choose("Tecla", NAMES, i -> {
            c.code = CODES[i];
            save();
            invalidate();
        });
    }

    private void edit(Control c) {
        String first = c.type == BUTTON ? "Cambiar tecla" : "WASD / flechas";
        choose(TYPES[c.type], new String[]{first, "Más grande", "Más chico", "Borrar"}, i -> {
            if (i == 0 && c.type == BUTTON)
                pickKey(c);
            else if (i == 0 && (c.type == DPAD || c.type == STICK))
                c.code = c.code == 0 ? 1 : 0;
            else if (i == 1)
                c.s = Math.min(2f, c.s * 1.15f);
            else if (i == 2)
                c.s = Math.max(.5f, c.s / 1.15f);
            else if (i == 3)
                controls.remove(c);
            save();
            invalidate();
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        load();
        int action = e.getActionMasked(), i = e.getActionIndex(), id = e.getPointerId(i);
        float px = e.getX(i), py = e.getY(i);
        boolean used = true;
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            Control hit = null;
            for (Control c : controls)
                if (inside(box(c), px, py))
                    hit = c;
            if (inside(gear(), px, py)) {
                releaseAll();
                if (editing) {
                    editing = false;
                    save();
                } else
                    menu();
            } else if (hit == null)
                used = false;
            else if (editing) {
                dragged = hit;
                moved = false;
                lastX[id] = px;
                lastY[id] = py;
            } else
                start(id, hit, px, py);
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (editing && dragged != null) {
                int first = e.getPointerId(0);
                if (moved || Math.hypot(e.getX(0) - lastX[first], e.getY(0) - lastY[first]) > 20) {
                    moved = true;
                    dragged.x = Math.max(0, Math.min(1, e.getX(0) / getWidth()));
                    dragged.y = Math.max(0, Math.min(1, e.getY(0) / getHeight()));
                }
            } else
                for (int p = 0; p < e.getPointerCount(); p++)
                    move(e.getPointerId(p), e.getX(p), e.getY(p));
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            if (editing && dragged != null) {
                if (moved)
                    save();
                else
                    edit(dragged);
                dragged = null;
            }
            stop(id);
        } else if (action == MotionEvent.ACTION_CANCEL) {
            dragged = null;
            releaseAll();
        }
        invalidate();
        return used;
    }
}
