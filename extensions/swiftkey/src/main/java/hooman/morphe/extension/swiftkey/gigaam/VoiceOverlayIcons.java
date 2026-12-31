package hooman.morphe.extension.swiftkey.gigaam;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Unified crisp 2dp monochrome vector icons shared between {@link GigaAmVoiceOverlay}
 * and {@link VoiceOverlayEditor}. Avoids tiny font-dependent Unicode glyphs and colored emoji.
 */
final class VoiceOverlayIcons {
    static final int ICON_NONE = 0;
    static final int ICON_ENTER = 1;
    static final int ICON_BACKSPACE = 2;
    static final int ICON_SPARKLE = 3;
    static final int ICON_SEND = 4;
    static final int ICON_UNDO = 5;
    static final int ICON_GEAR = 6;
    static final int ICON_EDIT = 7;
    static final int ICON_CLOSE = 8;
    static final int ICON_PLUS = 9;
    static final int ICON_CHEVRON_LEFT = 10;
    static final int ICON_CHEVRON_RIGHT = 11;
    static final int ICON_CHEVRON_DOWN = 12;
    static final int ICON_CHEVRON_UP = 13;
    static final int ICON_TRASH = 14;
    static final int ICON_ARROW_LEFT = 15;
    static final int ICON_CHECK = 16;
    static final int ICON_CIRCLE = 17;
    static final int ICON_EXPAND = 18;
    static final int ICON_RESIZE_V = 19;
    static final int ICON_COPY = 20;
    static final int ICON_PASTE = 21;
    static final int ICON_ERASER = 22;
    static final int ICON_SELECT_ALL = 23;
    static final int ICON_GLOBE = 24;
    static final int ICON_SPACE = 25;

    private VoiceOverlayIcons() {}

    static int iconForAction(String actionId) {
        if (VoiceOverlayLayout.ACT_NEWLINE.equals(actionId)) return ICON_ENTER;
        if (VoiceOverlayLayout.ACT_BACKSPACE_WORD.equals(actionId)) return ICON_BACKSPACE;
        if (VoiceOverlayLayout.ACT_AI.equals(actionId)) return ICON_SPARKLE;
        if (VoiceOverlayLayout.ACT_SEND.equals(actionId)) return ICON_SEND;
        if (VoiceOverlayLayout.ACT_UNDO.equals(actionId)) return ICON_UNDO;
        if (VoiceOverlayLayout.ACT_SETTINGS.equals(actionId)) return ICON_GEAR;
        if (VoiceOverlayLayout.ACT_CLEAR_ALL.equals(actionId)) return ICON_TRASH;
        return ICON_NONE;
    }

    /** Full monochrome vector icon mapping used when action buttons render in Icons or tight Auto mode. */
    static int actionButtonIcon(String actionId) {
        int base = iconForAction(actionId);
        if (base != ICON_NONE) return base;
        if (VoiceOverlayLayout.ACT_COPY.equals(actionId)) return ICON_COPY;
        if (VoiceOverlayLayout.ACT_PASTE.equals(actionId)) return ICON_PASTE;
        if (VoiceOverlayLayout.ACT_CLEAR.equals(actionId)) return ICON_ERASER;
        if (VoiceOverlayLayout.ACT_SELECT.equals(actionId)) return ICON_SELECT_ALL;
        if (VoiceOverlayLayout.ACT_CANCEL.equals(actionId)) return ICON_CLOSE;
        if (VoiceOverlayLayout.ACT_DONE.equals(actionId)) return ICON_CHECK;
        if (VoiceOverlayLayout.ACT_MULTI_LANG.equals(actionId)) return ICON_GLOBE;
        if (VoiceOverlayLayout.ACT_SPACE.equals(actionId)) return ICON_SPACE;
        if (VoiceOverlayLayout.ACT_ONE_HAND.equals(actionId)) return ICON_EXPAND;
        return ICON_NONE;
    }

    static boolean isIconOnlyAction(String actionId) {
        return VoiceOverlayLayout.ACT_NEWLINE.equals(actionId)
                || VoiceOverlayLayout.ACT_BACKSPACE_WORD.equals(actionId)
                || VoiceOverlayLayout.ACT_SEND.equals(actionId)
                || VoiceOverlayLayout.ACT_UNDO.equals(actionId)
                || VoiceOverlayLayout.ACT_SETTINGS.equals(actionId);
    }

    static Drawable drawable(Context ctx, int iconId, int widthDp, int heightDp, int color) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int wPx = Math.max(1, Math.round(widthDp * d));
        int hPx = Math.max(1, Math.round(heightDp * d));
        VectorIconDrawable dr = new VectorIconDrawable(iconId, wPx, hPx, d, color);
        dr.setBounds(0, 0, wPx, hPx);
        return dr;
    }

    static View iconView(Context ctx, int iconId, int widthDp, int heightDp, int color) {
        return new VectorIconView(ctx, iconId, widthDp, heightDp, color);
    }

    static FrameLayout makeIconButton(
            Context ctx,
            int iconId,
            int iconWdp,
            int iconHdp,
            int fill,
            int stroke,
            int iconColor,
            int ripple,
            float d,
            int radiusDp,
            int strokeDp) {
        FrameLayout box = new FrameLayout(ctx);
        box.setBackground(VoiceOverlayEditor.makePressBg(
                fill, stroke, ripple, Math.round(radiusDp * d), Math.round(strokeDp * d)));
        View iv = iconView(ctx, iconId, iconWdp, iconHdp, iconColor);
        box.addView(iv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return box;
    }

    static void setStartIcon(TextView tv, int iconId, int sizeDp, int color, int padDp) {
        if (tv == null) return;
        float d = tv.getResources().getDisplayMetrics().density;
        if (iconId == ICON_NONE) {
            tv.setCompoundDrawables(null, null, null, null);
            return;
        }
        int wDp = (iconId == ICON_BACKSPACE || iconId == ICON_ENTER) ? Math.round(sizeDp * 1.28f) : sizeDp;
        Drawable dr = drawable(tv.getContext(), iconId, wDp, sizeDp, color);
        tv.setCompoundDrawables(dr, null, null, null);
        tv.setCompoundDrawablePadding(Math.round(padDp * d));
        tv.setGravity(Gravity.CENTER);
    }

    static void setEndIcon(TextView tv, int iconId, int sizeDp, int color, int padDp) {
        if (tv == null) return;
        float d = tv.getResources().getDisplayMetrics().density;
        if (iconId == ICON_NONE) {
            tv.setCompoundDrawables(null, null, null, null);
            return;
        }
        Drawable dr = drawable(tv.getContext(), iconId, sizeDp, sizeDp, color);
        tv.setCompoundDrawables(null, null, dr, null);
        tv.setCompoundDrawablePadding(Math.round(padDp * d));
        tv.setGravity(Gravity.CENTER);
    }

    private static void drawIcon(Canvas canvas, int iconId, float cx, float cy, float boxW, float boxH, float d, Paint paint, Path path, RectF arc) {
        float strokeBase = Math.max(1.8f, Math.min(boxW, boxH) * 0.125f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(strokeBase);
        path.reset();

        switch (iconId) {
            case ICON_ENTER: {
                float iw = boxW * 0.86f;
                float ih = boxH * 0.78f;
                float left = cx - iw / 2f;
                float right = cx + iw / 2f;
                float top = cy - ih / 2f;
                float midY = cy + ih * 0.20f;
                float head = ih * 0.36f;
                path.moveTo(right, top);
                path.lineTo(right, midY);
                path.lineTo(left, midY);
                path.moveTo(left + head, midY - head);
                path.lineTo(left, midY);
                path.lineTo(left + head, midY + head);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_BACKSPACE: {
                float iw = boxW * 0.90f;
                float ih = boxH * 0.82f;
                float left = cx - iw / 2f;
                float right = cx + iw / 2f;
                float top = cy - ih / 2f;
                float bottom = cy + ih / 2f;
                float tipX = left + iw * 0.28f;
                path.moveTo(left, cy);
                path.lineTo(tipX, top);
                path.lineTo(right, top);
                path.lineTo(right, bottom);
                path.lineTo(tipX, bottom);
                path.close();
                float xCx = cx + iw * 0.11f;
                float xR = ih * 0.22f;
                path.moveTo(xCx - xR, cy - xR);
                path.lineTo(xCx + xR, cy + xR);
                path.moveTo(xCx + xR, cy - xR);
                path.lineTo(xCx - xR, cy + xR);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_SPARKLE: {
                paint.setStrokeWidth(Math.max(1.5f, Math.min(boxW, boxH) * 0.11f));
                float s = Math.min(boxW, boxH) * 0.44f;
                float scx = cx - s * 0.08f;
                float scy = cy + s * 0.05f;
                float inner = s * 0.25f;
                path.moveTo(scx, scy - s);
                path.lineTo(scx + inner, scy - inner);
                path.lineTo(scx + s, scy);
                path.lineTo(scx + inner, scy + inner);
                path.lineTo(scx, scy + s);
                path.lineTo(scx - inner, scy + inner);
                path.lineTo(scx - s, scy);
                path.lineTo(scx - inner, scy - inner);
                path.close();
                // Tiny accent star top-right
                float tx = cx + s * 0.72f;
                float ty = cy - s * 0.68f;
                float tr = s * 0.24f;
                path.moveTo(tx, ty - tr);
                path.lineTo(tx, ty + tr);
                path.moveTo(tx - tr, ty);
                path.lineTo(tx + tr, ty);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_SEND: {
                float iw = boxW * 0.84f;
                float ih = boxH * 0.80f;
                path.moveTo(cx - iw / 2f, cy - ih / 2f);
                path.lineTo(cx + iw / 2f, cy);
                path.lineTo(cx - iw / 2f, cy + ih / 2f);
                path.lineTo(cx - iw * 0.24f, cy);
                path.close();
                path.moveTo(cx - iw * 0.24f, cy);
                path.lineTo(cx + iw * 0.24f, cy);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_UNDO: {
                float r = Math.min(boxW, boxH) * 0.34f;
                float topY = cy - r * 0.45f;
                float leftX = cx - r * 1.05f;
                path.moveTo(leftX + r * 0.60f, topY - r * 0.56f);
                path.lineTo(leftX, topY);
                path.lineTo(leftX + r * 0.60f, topY + r * 0.56f);
                path.moveTo(leftX, topY);
                path.lineTo(cx + r * 0.35f, topY);
                arc.set(cx - r * 0.25f, topY, cx + r * 1.1f, topY + r * 1.55f);
                path.arcTo(arc, -90f, 180f, false);
                path.lineTo(cx - r * 0.25f, topY + r * 1.55f);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_GEAR: {
                float s = Math.min(boxW, boxH);
                paint.setStrokeWidth(Math.max(1.4f, s * 0.105f));
                // Connected 8-tooth cog outline (reads unambiguously as Settings, never like a sun)
                int teeth = 8;
                float rOuter = s * 0.46f;
                float rInner = s * 0.335f;
                double step = (Math.PI * 2.0) / teeth;
                for (int i = 0; i < teeth; i++) {
                    double a0 = i * step - step * 0.28;
                    double a1 = i * step - step * 0.16;
                    double a2 = i * step + step * 0.16;
                    double a3 = i * step + step * 0.28;
                    float x0 = cx + (float) Math.cos(a0) * rInner;
                    float y0 = cy + (float) Math.sin(a0) * rInner;
                    float x1 = cx + (float) Math.cos(a1) * rOuter;
                    float y1 = cy + (float) Math.sin(a1) * rOuter;
                    float x2 = cx + (float) Math.cos(a2) * rOuter;
                    float y2 = cy + (float) Math.sin(a2) * rOuter;
                    float x3 = cx + (float) Math.cos(a3) * rInner;
                    float y3 = cy + (float) Math.sin(a3) * rInner;
                    if (i == 0) path.moveTo(x0, y0);
                    else path.lineTo(x0, y0);
                    path.lineTo(x1, y1);
                    path.lineTo(x2, y2);
                    path.lineTo(x3, y3);
                }
                path.close();
                canvas.drawPath(path, paint);
                canvas.drawCircle(cx, cy, s * 0.155f, paint);
                break;
            }
            case ICON_EDIT: {
                float s = Math.min(boxW, boxH) * 0.44f;
                path.moveTo(cx - s * 0.85f, cy + s * 0.85f);
                path.lineTo(cx - s * 0.55f, cy + s * 0.15f);
                path.lineTo(cx + s * 0.45f, cy - s * 0.85f);
                path.lineTo(cx + s * 0.85f, cy - s * 0.45f);
                path.lineTo(cx - s * 0.15f, cy + s * 0.55f);
                path.close();
                path.moveTo(cx + s * 0.15f, cy - s * 0.55f);
                path.lineTo(cx + s * 0.55f, cy - s * 0.15f);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_CLOSE: {
                float r = Math.min(boxW, boxH) * 0.34f;
                path.moveTo(cx - r, cy - r);
                path.lineTo(cx + r, cy + r);
                path.moveTo(cx + r, cy - r);
                path.lineTo(cx - r, cy + r);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_PLUS: {
                paint.setStrokeWidth(Math.max(2f, Math.min(boxW, boxH) * 0.14f));
                float r = Math.min(boxW, boxH) * 0.36f;
                path.moveTo(cx - r, cy);
                path.lineTo(cx + r, cy);
                path.moveTo(cx, cy - r);
                path.lineTo(cx, cy + r);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_CHEVRON_LEFT: {
                float rx = boxW * 0.18f;
                float ry = boxH * 0.32f;
                path.moveTo(cx + rx, cy - ry);
                path.lineTo(cx - rx, cy);
                path.lineTo(cx + rx, cy + ry);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_CHEVRON_RIGHT: {
                float rx = boxW * 0.18f;
                float ry = boxH * 0.32f;
                path.moveTo(cx - rx, cy - ry);
                path.lineTo(cx + rx, cy);
                path.lineTo(cx - rx, cy + ry);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_CHEVRON_DOWN: {
                float rx = boxW * 0.30f;
                float ry = boxH * 0.18f;
                path.moveTo(cx - rx, cy - ry);
                path.lineTo(cx, cy + ry);
                path.lineTo(cx + rx, cy - ry);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_CHEVRON_UP: {
                float rx = boxW * 0.30f;
                float ry = boxH * 0.18f;
                path.moveTo(cx - rx, cy + ry);
                path.lineTo(cx, cy - ry);
                path.lineTo(cx + rx, cy + ry);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_TRASH: {
                float s = Math.min(boxW, boxH) * 0.42f;
                // Lid
                path.moveTo(cx - s * 0.92f, cy - s * 0.50f);
                path.lineTo(cx + s * 0.92f, cy - s * 0.50f);
                // Handle
                path.moveTo(cx - s * 0.36f, cy - s * 0.50f);
                path.lineTo(cx - s * 0.30f, cy - s * 0.86f);
                path.lineTo(cx + s * 0.30f, cy - s * 0.86f);
                path.lineTo(cx + s * 0.36f, cy - s * 0.50f);
                // Body
                path.moveTo(cx - s * 0.70f, cy - s * 0.50f);
                path.lineTo(cx - s * 0.58f, cy + s * 0.88f);
                path.lineTo(cx + s * 0.58f, cy + s * 0.88f);
                path.lineTo(cx + s * 0.70f, cy - s * 0.50f);
                // Inner ribs
                path.moveTo(cx - s * 0.22f, cy - s * 0.12f);
                path.lineTo(cx - s * 0.19f, cy + s * 0.56f);
                path.moveTo(cx + s * 0.22f, cy - s * 0.12f);
                path.lineTo(cx + s * 0.19f, cy + s * 0.56f);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_ARROW_LEFT: {
                float s = Math.min(boxW, boxH) * 0.38f;
                path.moveTo(cx + s, cy);
                path.lineTo(cx - s, cy);
                path.moveTo(cx - s * 0.15f, cy - s * 0.78f);
                path.lineTo(cx - s, cy);
                path.lineTo(cx - s * 0.15f, cy + s * 0.78f);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_CHECK: {
                paint.setStrokeWidth(Math.max(1.9f, Math.min(boxW, boxH) * 0.145f));
                float s = Math.min(boxW, boxH) * 0.38f;
                path.moveTo(cx - s * 0.90f, cy + s * 0.05f);
                path.lineTo(cx - s * 0.18f, cy + s * 0.75f);
                path.lineTo(cx + s * 0.95f, cy - s * 0.65f);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_CIRCLE: {
                paint.setStrokeWidth(Math.max(1.5f, Math.min(boxW, boxH) * 0.125f));
                float r = Math.min(boxW, boxH) * 0.34f;
                canvas.drawCircle(cx, cy, r, paint);
                break;
            }
            case ICON_EXPAND: {
                paint.setStrokeWidth(Math.max(1.8f, Math.min(boxW, boxH) * 0.135f));
                float hw = boxW * 0.42f;
                float hh = boxH * 0.28f;
                canvas.drawLine(cx - hw, cy, cx + hw, cy, paint);
                path.moveTo(cx - hw + hh, cy - hh);
                path.lineTo(cx - hw, cy);
                path.lineTo(cx - hw + hh, cy + hh);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(cx + hw - hh, cy - hh);
                path.lineTo(cx + hw, cy);
                path.lineTo(cx + hw - hh, cy + hh);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_RESIZE_V: {
                paint.setStrokeWidth(Math.max(1.8f, Math.min(boxW, boxH) * 0.135f));
                float hh = boxH * 0.42f;
                float hw = boxW * 0.28f;
                canvas.drawLine(cx, cy - hh, cx, cy + hh, paint);
                path.moveTo(cx - hw, cy - hh + hw);
                path.lineTo(cx, cy - hh);
                path.lineTo(cx + hw, cy - hh + hw);
                canvas.drawPath(path, paint);
                path.reset();
                path.moveTo(cx - hw, cy + hh - hw);
                path.lineTo(cx, cy + hh);
                path.lineTo(cx + hw, cy + hh - hw);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_COPY: {
                float s = Math.min(boxW, boxH);
                float rw = s * 0.54f;
                float rh = s * 0.66f;
                float off = s * 0.14f;
                float cr = s * 0.12f;
                arc.set(cx - rw / 2f - off, cy - rh / 2f - off, cx + rw / 2f - off, cy + rh / 2f - off);
                canvas.drawRoundRect(arc, cr, cr, paint);
                arc.set(cx - rw / 2f + off, cy - rh / 2f + off, cx + rw / 2f + off, cy + rh / 2f + off);
                canvas.drawRoundRect(arc, cr, cr, paint);
                break;
            }
            case ICON_PASTE: {
                float s = Math.min(boxW, boxH);
                float rw = s * 0.66f;
                float rh = s * 0.74f;
                float cr = s * 0.12f;
                arc.set(cx - rw / 2f, cy - rh / 2f + s * 0.08f, cx + rw / 2f, cy + rh / 2f + s * 0.08f);
                canvas.drawRoundRect(arc, cr, cr, paint);
                arc.set(cx - s * 0.19f, cy - rh / 2f - s * 0.06f, cx + s * 0.19f, cy - rh / 2f + s * 0.16f);
                canvas.drawRoundRect(arc, s * 0.07f, s * 0.07f, paint);
                break;
            }
            case ICON_ERASER: {
                // Distinct slanted eraser for ACT_CLEAR so it never duplicates trash can (ACT_CLEAR_ALL)
                float s = Math.min(boxW, boxH) * 0.44f;
                path.moveTo(cx - s * 0.34f, cy + s * 0.80f);
                path.lineTo(cx - s * 0.96f, cy + s * 0.18f);
                path.lineTo(cx + s * 0.20f, cy - s * 0.90f);
                path.lineTo(cx + s * 0.92f, cy - s * 0.18f);
                path.lineTo(cx - s * 0.08f, cy + s * 0.80f);
                // Mid band divider
                path.moveTo(cx - s * 0.52f, cy - s * 0.24f);
                path.lineTo(cx + s * 0.20f, cy + s * 0.48f);
                // Baseline
                path.moveTo(cx - s * 0.74f, cy + s * 0.80f);
                path.lineTo(cx + s * 0.96f, cy + s * 0.80f);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_SELECT_ALL: {
                float s = Math.min(boxW, boxH) * 0.42f;
                float c = s * 0.46f;
                // 4 corner brackets
                path.moveTo(cx - s, cy - s + c); path.lineTo(cx - s, cy - s); path.lineTo(cx - s + c, cy - s);
                path.moveTo(cx + s - c, cy - s); path.lineTo(cx + s, cy - s); path.lineTo(cx + s, cy - s + c);
                path.moveTo(cx - s, cy + s - c); path.lineTo(cx - s, cy + s); path.lineTo(cx - s + c, cy + s);
                path.moveTo(cx + s - c, cy + s); path.lineTo(cx + s, cy + s); path.lineTo(cx + s, cy + s - c);
                // Inner lines representing text
                path.moveTo(cx - s * 0.46f, cy - s * 0.25f); path.lineTo(cx + s * 0.46f, cy - s * 0.25f);
                path.moveTo(cx - s * 0.46f, cy + s * 0.25f); path.lineTo(cx + s * 0.24f, cy + s * 0.25f);
                canvas.drawPath(path, paint);
                break;
            }
            case ICON_GLOBE: {
                float r = Math.min(boxW, boxH) * 0.42f;
                paint.setStrokeWidth(Math.max(1.4f, Math.min(boxW, boxH) * 0.105f));
                canvas.drawCircle(cx, cy, r, paint);
                arc.set(cx - r * 0.45f, cy - r, cx + r * 0.45f, cy + r);
                canvas.drawOval(arc, paint);
                canvas.drawLine(cx - r, cy, cx + r, cy, paint);
                break;
            }
            case ICON_SPACE: {
                float hw = boxW * 0.40f;
                float hh = boxH * 0.18f;
                float baseY = cy + hh * 0.6f;
                path.moveTo(cx - hw, baseY - hh * 1.6f);
                path.lineTo(cx - hw, baseY);
                path.lineTo(cx + hw, baseY);
                path.lineTo(cx + hw, baseY - hh * 1.6f);
                canvas.drawPath(path, paint);
                break;
            }
            default:
                break;
        }
    }

    private static final class VectorIconDrawable extends Drawable {
        private final int iconId;
        private final int widthPx;
        private final int heightPx;
        private final float d;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF arc = new RectF();

        VectorIconDrawable(int iconId, int widthPx, int heightPx, float d, int color) {
            this.iconId = iconId;
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.d = d;
            this.paint.setColor(color);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            drawIcon(canvas, iconId, b.exactCenterX(), b.exactCenterY(), b.width(), b.height(), d, paint, path, arc);
        }

        @Override
        public int getIntrinsicWidth() {
            return widthPx;
        }

        @Override
        public int getIntrinsicHeight() {
            return heightPx;
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private static final class VectorIconView extends View {
        private final int iconId;
        private final float iconWdp;
        private final float iconHdp;
        private final float d;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF arc = new RectF();

        VectorIconView(Context ctx, int iconId, int widthDp, int heightDp, int color) {
            super(ctx);
            this.iconId = iconId;
            this.iconWdp = widthDp;
            this.iconHdp = heightDp;
            this.d = ctx.getResources().getDisplayMetrics().density;
            this.paint.setColor(color);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float drawW = Math.min(w * 0.86f, iconWdp * d);
            float drawH = Math.min(h * 0.86f, iconHdp * d);
            drawIcon(canvas, iconId, w / 2f, h / 2f, drawW, drawH, d, paint, path, arc);
        }
    }
}
