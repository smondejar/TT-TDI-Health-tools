package uk.ttdiag;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The building blocks of the phone screen. */
final class Views {
    private Views() {
    }

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    static TextView label(Context c, String text, int size, int colour, boolean bold) {
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(colour);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** A rounded panel added to the bottom of the page. */
    static LinearLayout card(LinearLayout page) {
        Context c = page.getContext();
        LinearLayout card = column(c);
        card.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        GradientDrawable background = new GradientDrawable();
        int colour = Look.tile(c);
        // see-through over a photo, so that it shows between and behind the text
        background.setColor(Look.photo(c) == null ? colour : colour & 0x00FFFFFF | 0xD8000000);
        background.setCornerRadius(dp(c, 18));
        card.setBackground(background);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(c, 12);
        page.addView(card, p);
        return card;
    }

    /** A "name ........ value" line; returns the value to update. */
    static TextView pair(LinearLayout parent, String name) {
        Context c = parent.getContext();
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 4), 0, dp(c, 4));
        r.addView(label(c, name, 16, Tiles.MUTE, false), weighted());
        TextView value = label(c, "--", 20, Tiles.INK, true);
        r.addView(value);
        parent.addView(r);
        return value;
    }

    /** A round 0-100 gauge. */
    static final class Gauge extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String name;
        private Integer score;

        Gauge(Context context, String name) {
            super(context);
            this.name = name;
        }

        void set(Integer value) {
            score = value;
            setContentDescription(name + " score " + (value == null ? "not measured" : value + " of 100"));
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), dp(getContext(), 160));
        }

        @Override
        protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float x = getWidth() / 2f, y = 66 * d, r = Math.min(56 * d, x - 8 * d);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(12 * d);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(0xFF2A3542);
            c.drawCircle(x, y, r, paint);
            if (score != null) {
                paint.setColor(Tiles.colour(score));
                c.drawArc(x - r, y - r, x + r, y + r, -90, 3.6f * score, false, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setColor(score == null ? Tiles.MUTE : Tiles.INK);
            paint.setTextSize(38 * d);
            c.drawText(score == null ? "--" : String.valueOf(score), x, y + 13 * d, paint);
            paint.setTypeface(Typeface.DEFAULT);
            paint.setColor(Tiles.INK);
            paint.setTextSize(16 * d);
            c.drawText(name, x, 152 * d, paint);
        }
    }

    /** Blue bar for the actual EGR position, white mark for the position asked for. */
    static final class EgrBar extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String name;
        private String[] values = { "--", "--" };

        EgrBar(Context context, String name) {
            super(context);
            this.name = name;
        }

        void set(String[] askedActual) {
            values = askedActual;
            setContentDescription(name + " asked " + values[0] + " percent, actual " + values[1] + " percent");
            invalidate();
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), dp(getContext(), 56));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), d = getResources().getDisplayMetrics().density;
            paint.setTextSize(15 * d);
            paint.setColor(Tiles.INK);
            paint.setTextAlign(Paint.Align.LEFT);
            c.drawText(name, 0, 18 * d, paint);
            paint.setTextAlign(Paint.Align.RIGHT);
            paint.setColor(Tiles.BLUE);
            c.drawText("asked " + values[0] + " %  ·  actual " + values[1] + " %", w, 18 * d, paint);
            paint.setColor(0xFF2A3542);
            c.drawRoundRect(0, 30 * d, w, 44 * d, 7 * d, 7 * d, paint);
            if (!"--".equals(values[1])) {
                paint.setColor(Tiles.BLUE);
                c.drawRoundRect(0, 30 * d, w * fraction(values[1]), 44 * d, 7 * d, 7 * d, paint);
            }
            if (!"--".equals(values[0])) {
                float x = Math.min(w - 3 * d, w * fraction(values[0]));
                paint.setColor(Tiles.INK);
                c.drawRect(x, 26 * d, x + 3 * d, 48 * d, paint);
            }
        }

        private static float fraction(String percent) {
            return Math.max(0, Math.min(100, Float.parseFloat(percent))) / 100f;
        }
    }
}
