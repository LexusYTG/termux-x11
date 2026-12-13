#!/usr/bin/env python3
"""Agrega el mando virtual a Termux:X11. Uso: python gamepad.py [ruta_del_repo]"""
import pathlib, sys

repo = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else "~/termux-x11").expanduser()
base = repo / "lorie/src/main/java/com/termux/x11"
MAIN, VIEW, KEYS = base / "MainActivity.java", base / "LorieView.java", base / "utils/TermuxX11ExtraKeys.java"
files = {p: p.read_text() for p in (MAIN, VIEW, KEYS)}

if "toggleGamepad" in files[MAIN]:
    sys.exit("El mando ya estaba aplicado, no toco nada.")

def patch(path, anchor, new, where="after"):
    text = files[path]
    if text.count(anchor) != 1:
        sys.exit(f"No pude ubicar en {path.name}: {anchor!r}\nNo se modificó ningún archivo.")
    repl = {"after": anchor + new, "before": new + anchor, "replace": new}[where]
    files[path] = text.replace(anchor, repl)

patch(MAIN, "public void setImeHeight(int height) {", """
        // Con el mando abierto, su espacio queda fijo aunque el teclado se oculte.
        if (gamepad != null)
            return;
""")

patch(MAIN, "public void toggleKeyboardVisibility() {", """
        if (gamepad != null) {
            closeGamepad();
            return;
        }
""")

patch(MAIN, "    private int imeHeight = 0;\n", """    private GamepadView gamepad;

    public void toggleGamepad() {
        if (gamepad != null) {
            closeGamepad();
            return;
        }
        if (imeHeight == 0)
            imeHeight = Math.round(frm.getHeight() * 0.4f);

        LorieView view = getLorieView();
        gamepad = new GamepadView(this, view);
        view.keyboardBlocked = true;
        view.setKeyboardVisible(false);
        ((ViewGroup) frm.getParent()).addView(gamepad,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, imeHeight, Gravity.BOTTOM));
        setTerminalToolbarViewLayout();
    }

    private void closeGamepad() {
        if (gamepad == null)
            return;
        gamepad.releaseAll();
        ((ViewGroup) gamepad.getParent()).removeView(gamepad);
        gamepad = null;
        getLorieView().keyboardBlocked = false;
        getLorieView().setKeyboardVisible(true);
    }

""", "before")

patch(MAIN, "if (newConfig.orientation != orientation)\n            getLorieView().setKeyboardVisible(false);",
      """if (newConfig.orientation != orientation) {
            closeGamepad();
            getLorieView().setKeyboardVisible(false);
        }""", "replace")

patch(MAIN, "this.isInPictureInPictureMode = isInPictureInPictureMode;", """
        if (isInPictureInPictureMode)
            closeGamepad();""")

patch(MAIN, "super.onWindowFocusChanged(hasFocus);", """
        if (!hasFocus && gamepad != null)
            gamepad.releaseAll();""")

patch(MAIN, "findViewById(R.id.stub).setVisibility(connected?View.INVISIBLE:View.VISIBLE);", """
            if (!connected)
                closeGamepad();""")

patch(VIEW, "public void setKeyboardVisible(boolean visible) {", """
        if (visible && keyboardBlocked)
            return;""")

patch(VIEW, "    public void toggleKeyboardVisible() {", """    /** true mientras el mando virtual ocupa el lugar del teclado. */
    boolean keyboardBlocked;

""", "before")

patch(KEYS, "String extrakeys = mActivity.prefs.extra_keys_config.get();", """
            if (!extrakeys.contains("GAMEPAD"))
                extrakeys = extrakeys.replaceFirst("\\\\]\\\\s*\\\\]\\\\s*$", ",{key:'GAMEPAD',display:'\\uD83C\\uDFAE'}]]");""")

patch(KEYS, 'if ("KEYBOARD".equals(key))', '''if ("GAMEPAD".equals(key))
            mActivity.toggleGamepad();
        else ''', "before")

GAMEPAD = r'''package com.termux.x11;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import com.termux.x11.input.InputStub;

/** Mando virtual: stick WASD, stick de mouse, A/B, rueda y espacio. */
@SuppressLint("ViewConstructor")
public class GamepadView extends View {
    private static final int NONE = -1, MOVE = 0, LOOK = 1, A = 2, B = 3, WHEEL = 4, SPACE = 5;
    private static final int[] KEYS = {KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D};

    private final LorieView x;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] owner = new int[32];
    private final boolean[] held = new boolean[6];
    private final boolean[] keyDown = new boolean[4];
    private float moveX, moveY, lookX, lookY, wheelY;
    private boolean ticking;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!held[LOOK]) {
                ticking = false;
                return;
            }
            float len = (float) Math.hypot(lookX, lookY);
            if (len > 0.12f) // zona muerta; la curva da precisión cerca del centro
                x.sendMouseEvent(lookX * len * 18, lookY * len * 18, 0, false, true);
            postDelayed(this, 16);
        }
    };

    public GamepadView(Context context, LorieView view) {
        super(context);
        x = view;
        java.util.Arrays.fill(owner, NONE);
        setBackgroundColor(Color.BLACK);
    }

    // Posiciones relativas al tamaño del panel: {centro x, centro y, radio}
    private float[] spot(int c) {
        float w = getWidth(), h = getHeight(), u = Math.min(w, h * 1.5f);
        switch (c) {
            case MOVE:  return new float[]{w * .20f, h * .38f, u * .16f};
            case LOOK:  return new float[]{w * .80f, h * .64f, u * .16f};
            case A:     return new float[]{w * .70f, h * .20f, u * .075f};
            case B:     return new float[]{w * .88f, h * .20f, u * .075f};
            case WHEEL: return new float[]{w * .50f, h * .42f, u * .08f};
            default:    return new float[]{w * .27f, h * .83f, u * .09f};
        }
    }

    private boolean hit(int c, float px, float py) {
        float[] s = spot(c);
        float rx = c == SPACE ? s[2] * 2.6f : s[2] * 1.2f;
        float ry = c == WHEEL ? s[2] * 2.4f : s[2] * 1.2f;
        return Math.abs(px - s[0]) <= rx && Math.abs(py - s[1]) <= ry;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        for (int c = MOVE; c <= SPACE; c++) {
            float[] s = spot(c);
            float cx = s[0], cy = s[1], r = s[2];
            paint.setColor(held[c] ? 0xFF8A0A93 : 0xFF262A38);
            if (c == SPACE)
                canvas.drawRoundRect(cx - r * 2.5f, cy - r * .8f, cx + r * 2.5f, cy + r * .8f, r * .5f, r * .5f, paint);
            else if (c == WHEEL)
                canvas.drawRoundRect(cx - r, cy - r * 2.2f, cx + r, cy + r * 2.2f, r, r, paint);
            else
                canvas.drawCircle(cx, cy, r, paint);

            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(r * .7f);
            if (c == MOVE || c == LOOK) {
                float dx = c == MOVE ? moveX : lookX, dy = c == MOVE ? moveY : lookY;
                paint.setAlpha(150);
                canvas.drawCircle(cx + dx * r * .6f, cy + dy * r * .6f, r * .42f, paint);
                paint.setAlpha(255);
                paint.setTextSize(r * .22f);
                canvas.drawText(c == MOVE ? "WASD" : "mouse", cx, cy - r * .7f, paint);
            } else {
                String label = c == A ? "A" : c == B ? "B" : c == WHEEL ? "↕" : "espacio";
                canvas.drawText(label, cx, cy + paint.getTextSize() * .35f, paint);
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked(), i = e.getActionIndex();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            for (int c = MOVE; c <= SPACE; c++) {
                if (!held[c] && hit(c, e.getX(i), e.getY(i))) {
                    owner[e.getPointerId(i)] = c;
                    press(c, true);
                    if (c == WHEEL)
                        wheelY = e.getY(i);
                    else
                        drag(c, e.getX(i), e.getY(i));
                    break;
                }
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int p = 0; p < e.getPointerCount(); p++)
                drag(owner[e.getPointerId(p)], e.getX(p), e.getY(p));
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) {
            int id = e.getPointerId(i);
            if (owner[id] != NONE)
                press(owner[id], false);
            owner[id] = NONE;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            releaseAll();
        }
        invalidate();
        return true;
    }

    private void press(int c, boolean down) {
        held[c] = down;
        if (c == A)
            x.sendMouseEvent(0, 0, InputStub.BUTTON_RIGHT, down, true);
        else if (c == B)
            x.sendMouseEvent(0, 0, InputStub.BUTTON_LEFT, down, true);
        else if (c == SPACE)
            x.sendKeyEvent(0, KeyEvent.KEYCODE_SPACE, down);
        else if (c == MOVE && !down) {
            moveX = moveY = 0;
            wasd();
        } else if (c == LOOK) {
            if (!down)
                lookX = lookY = 0;
            else if (!ticking) {
                ticking = true;
                post(tick);
            }
        }
    }

    private void drag(int c, float px, float py) {
        if (c == WHEEL) {
            // 100 equivale a un paso de rueda, cada 24dp de arrastre
            x.sendMouseWheelEvent(0, (py - wheelY) * 100 / (24 * getResources().getDisplayMetrics().density));
            wheelY = py;
            return;
        }
        if (c != MOVE && c != LOOK)
            return;
        float[] s = spot(c);
        float dx = (px - s[0]) / s[2], dy = (py - s[1]) / s[2];
        float len = Math.max(1f, (float) Math.hypot(dx, dy));
        if (c == MOVE) {
            moveX = dx / len;
            moveY = dy / len;
            wasd();
        } else {
            lookX = dx / len;
            lookY = dy / len;
        }
    }

    private void wasd() {
        boolean[] want = {moveY < -.35f, moveX < -.35f, moveY > .35f, moveX > .35f};
        for (int k = 0; k < 4; k++) {
            if (want[k] != keyDown[k]) {
                keyDown[k] = want[k];
                x.sendKeyEvent(0, KEYS[k], want[k]);
            }
        }
    }

    /** Suelta todo para que no quede ninguna tecla o botón trabado. */
    public void releaseAll() {
        for (int c = MOVE; c <= SPACE; c++)
            if (held[c])
                press(c, false);
        for (int id = 0; id < owner.length; id++)
            owner[id] = NONE;
        invalidate();
    }
}
'''

for path, text in files.items():
    path.write_text(text)
(base / "GamepadView.java").write_text(GAMEPAD)
print("Mando aplicado. Ahora compilá.")
