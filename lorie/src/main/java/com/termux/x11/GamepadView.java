package com.termux.x11;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import com.termux.x11.input.InputStub;

/** Mando virtual: stick WASD, touchpad, A/B, rueda y espacio. */
@SuppressLint("ViewConstructor")
public class GamepadView extends View {
    private static final int NONE = -1, MOVE = 0, LOOK = 1, A = 2, B = 3, WHEEL = 4, SPACE = 5;
    private static final int[] KEYS = {KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_D};

    private final LorieView x;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] owner = new int[32];
    private final boolean[] held = new boolean[6];
    private final boolean[] keyDown = new boolean[4];
    private float moveX, moveY, lastX, lastY, wheelY;

    public GamepadView(Context context, LorieView view) {
        super(context);
        x = view;
        java.util.Arrays.fill(owner, NONE);
    }

    private boolean land() {
        View root = (View) getParent();
        return root != null && root.getWidth() > root.getHeight();
    }

    // {centro x, centro y, radio}
    private float[] spot(int c) {
        float w = getWidth(), h = getHeight();
        if (land()) {
            float p = (w - Math.min(h, w / 2)) / 2, u = Math.min(p * 2, h * 1.3f), r = w - p;
            switch (c) {
                case MOVE:  return new float[]{p * .50f, h * .42f, u * .16f};
                case LOOK:  return new float[]{r + p * .50f, h * .46f, u * .16f};
                case A:     return new float[]{r + p * .28f, h * .14f, u * .075f};
                case B:     return new float[]{r + p * .72f, h * .14f, u * .075f};
                case WHEEL: return new float[]{r + p * .50f, h * .83f, u * .065f};
                default:    return new float[]{p * .50f, h * .82f, u * .09f};
            }
        }
        float u = Math.min(w, h * 1.5f);
        switch (c) {
            case MOVE:  return new float[]{w * .20f, h * .38f, u * .16f};
            case LOOK:  return new float[]{w * .80f, h * .64f, u * .16f};
            case A:     return new float[]{w * .70f, h * .20f, u * .075f};
            case B:     return new float[]{w * .88f, h * .20f, u * .075f};
            case WHEEL: return new float[]{w * .50f, h * .42f, u * .08f};
            default:    return new float[]{w * .27f, h * .83f, u * .09f};
        }
    }

    // Medio ancho y medio alto del touchpad
    private float[] pad() {
        float w = getWidth(), h = getHeight();
        return land() ? new float[]{(w - Math.min(h, w / 2)) * .22f, h * .17f} : new float[]{w * .18f, h * .24f};
    }

    private boolean hit(int c, float px, float py) {
        float[] s = spot(c);
        if (c == LOOK)
            return Math.abs(px - s[0]) <= pad()[0] && Math.abs(py - s[1]) <= pad()[1];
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
            else if (c == LOOK)
                canvas.drawRoundRect(cx - pad()[0], cy - pad()[1], cx + pad()[0], cy + pad()[1], r * .2f, r * .2f, paint);
            else
                canvas.drawCircle(cx, cy, r, paint);

            paint.setColor(Color.WHITE);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(r * .7f);
            if (c == LOOK) {
                paint.setTextSize(r * .22f);
                canvas.drawText("touchpad", cx, cy, paint);
            } else if (c == MOVE) {
                paint.setAlpha(150);
                canvas.drawCircle(cx + moveX * r * .6f, cy + moveY * r * .6f, r * .42f, paint);
                paint.setAlpha(255);
                paint.setTextSize(r * .22f);
                canvas.drawText("WASD", cx, cy - r * .7f, paint);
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
                    lastX = e.getX(i);
                    lastY = e.getY(i);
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
        // Lo que no toca un control pasa a la pantalla o a la barra de abajo.
        return action != MotionEvent.ACTION_DOWN || owner[e.getPointerId(i)] != NONE;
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
        }
    }

    private void drag(int c, float px, float py) {
        if (c == WHEEL) {
            // 100 equivale a un paso de rueda, cada 24dp de arrastre
            x.sendMouseWheelEvent(0, (py - wheelY) * 100 / (24 * getResources().getDisplayMetrics().density));
            wheelY = py;
            return;
        }
        if (c == LOOK) {
            // Relativo, como un touchpad: el mouse se mueve lo que se desliza el dedo.
            x.sendMouseEvent((px - lastX) * 1.6f, (py - lastY) * 1.6f, 0, false, true);
            lastX = px;
            lastY = py;
            return;
        }
        if (c != MOVE)
            return;
        float[] s = spot(c);
        float dx = (px - s[0]) / s[2], dy = (py - s[1]) / s[2];
        float len = Math.max(1f, (float) Math.hypot(dx, dy));
        moveX = dx / len;
        moveY = dy / len;
        wasd();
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
