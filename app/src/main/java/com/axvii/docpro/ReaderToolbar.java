package com.axvii.docpro;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Compact glass-style PDF navigation and tools; the document remains unobscured. */
final class ReaderToolbar extends LinearLayout {
    interface PageChange { void select(int index); }
    private final boolean dark;
    private final int ink, muted, accent;
    private final PageChange selectPage;
    private final TextView pageLabel, previous, next, smaller, larger, lock, night;
    private final SeekBar slider;
    private int currentPage, pageCount;
    private boolean dragging;

    ReaderToolbar(Context context, boolean dark, int ink, int muted, int accent,
                  PageChange selectPage, Runnable jump, Runnable zoomOut, Runnable zoomIn,
                  Runnable fit, Runnable toggleLock, Runnable toggleNight) {
        super(context);
        this.dark = dark;
        this.ink = ink;
        this.muted = muted;
        this.accent = accent;
        this.selectPage = selectPage;
        setOrientation(VERTICAL);
        setPadding(dp(8), dp(2), dp(8), dp(5));
        setBackground(glass());
        setElevation(dp(5));

        LinearLayout navigation = row();
        previous = button("prev", "", "Previous page", () -> selectPage.select(currentPage - 1));
        navigation.addView(previous, new LayoutParams(dp(48), dp(48)));

        LinearLayout center = new LinearLayout(context);
        center.setOrientation(VERTICAL);
        center.setGravity(Gravity.CENTER);
        pageLabel = new TextView(context);
        pageLabel.setGravity(Gravity.CENTER);
        pageLabel.setTextColor(ink);
        pageLabel.setTextSize(14);
        pageLabel.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        pageLabel.setSingleLine(true);
        pageLabel.setEllipsize(TextUtils.TruncateAt.END);
        pageLabel.setBackground(touchBackground(false));
        pageLabel.setOnClickListener(v -> jump.run());
        pageLabel.setFocusable(true);
        center.addView(pageLabel, new LayoutParams(-1, dp(32)));

        slider = new SeekBar(context);
        slider.setContentDescription("Page navigation");
        slider.setProgressTintList(ColorStateList.valueOf(accent));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0x559daed7 : 0x447285be));
        slider.setThumbTintList(ColorStateList.valueOf(accent));
        slider.setPadding(dp(12), 0, dp(12), 0);
        slider.setSplitTrack(false);
        center.addView(slider, new LayoutParams(-1, dp(30)));
        LayoutParams centerParams = new LayoutParams(0, -2, 1);
        centerParams.setMargins(dp(4), 0, dp(4), 0);
        navigation.addView(center, centerParams);

        next = button("next", "", "Next page", () -> selectPage.select(currentPage + 1));
        navigation.addView(next, new LayoutParams(dp(48), dp(48)));
        addView(navigation, new LayoutParams(-1, -2));

        View divider = new View(context);
        divider.setBackgroundColor(dark ? 0x26d0d9f5 : 0x22738ab8);
        LayoutParams line = new LayoutParams(-1, dp(1));
        line.setMargins(dp(8), 0, dp(8), dp(4));
        addView(divider, line);

        LinearLayout tools = row();
        smaller = button("out", "Zoom −", "Zoom out", zoomOut);
        larger = button("in", "Zoom +", "Zoom in", zoomIn);
        addTool(tools, smaller);
        addTool(tools, larger);
        addTool(tools, button("fit", "Fit", "Fit page", fit));
        lock = button("unlock", "Lock", "Lock zoom", toggleLock);
        night = button("night", "Night", "Enable night reading mode", toggleNight);
        addTool(tools, lock);
        addTool(tools, night);
        addView(tools, new LayoutParams(-1, dp(49)));

        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser || pageCount < 1) return;
                if (dragging) displayPage(progress);
                else selectPage.select(progress); // Keyboard and accessibility navigation.
            }
            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                if (pageCount > 0) selectPage.select(bar.getProgress());
            }
        });
        setPage(0, 0);
    }

    void setPage(int index, int count) {
        currentPage = index;
        pageCount = count;
        dragging = false;
        slider.setMax(Math.max(1, count - 1));
        slider.setProgress(Math.max(0, index));
        slider.setEnabled(count > 1);
        pageLabel.setEnabled(count > 0);
        previous.setEnabled(count > 0 && index > 0);
        next.setEnabled(count > 0 && index < count - 1);
        previous.setAlpha(previous.isEnabled() ? 1f : .36f);
        next.setAlpha(next.isEnabled() ? 1f : .36f);
        displayPage(index);
    }

    private void displayPage(int index) {
        pageLabel.setText(pageCount == 0 ? "Opening…" : (index + 1) + " / " + pageCount + "  ·  Go to");
        pageLabel.setContentDescription(pageCount == 0 ? "Opening PDF" :
            "Page " + (index + 1) + " of " + pageCount + ". Tap to go to page.");
    }

    void setModes(boolean locked, boolean nightMode) {
        style(lock, locked ? "lock" : "unlock", locked ? "Locked" : "Lock", locked);
        lock.setContentDescription(locked ? "Unlock zoom" : "Lock zoom");
        lock.setTooltipText(locked ? "Unlock zoom" : "Lock zoom");
        style(night, "night", "Night", nightMode);
        night.setContentDescription(nightMode ? "Disable night reading mode" : "Enable night reading mode");
        night.setTooltipText(nightMode ? "Disable night reading mode" : "Enable night reading mode");
        smaller.setEnabled(!locked);
        larger.setEnabled(!locked);
        smaller.setAlpha(locked ? .38f : 1f);
        larger.setAlpha(locked ? .38f : 1f);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private int dp(float value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private GradientDrawable glass() {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
            dark ? new int[]{0xd94a536b, 0xe22b3144, 0xf01b2031}
                 : new int[]{0xfaffffff, 0xeaf0f5ff, 0xe0dce5fa});
        d.setCornerRadius(dp(23));
        d.setStroke(dp(1), dark ? 0x66b5c5ed : 0x9cffffff);
        return d;
    }

    private Drawable touchBackground(boolean selected) {
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            selected ? (dark ? new int[]{0x807d8eea, 0x506175d5} : new int[]{0x38a8baff, 0x30a8baff})
                     : new int[]{0x00000000, 0x00000000});
        fill.setCornerRadius(dp(13));
        if (selected) fill.setStroke(dp(1), dark ? 0x668fa4ff : 0x55768beb);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(13));
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x33e0e5ff : 0x337b91d9), fill, mask);
    }

    private TextView button(String icon, String label, String description, Runnable action) {
        TextView button = new TextView(getContext());
        button.setGravity(Gravity.CENTER);
        button.setTextSize(10);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setIncludeFontPadding(false);
        button.setPadding(dp(2), dp(4), dp(2), dp(4));
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setOnClickListener(v -> action.run());
        button.setFocusable(true);
        style(button, icon, label, false);
        return button;
    }

    private void style(TextView button, String icon, String label, boolean selected) {
        int color = selected ? accent : ink;
        Icon drawable = new Icon(icon, color);
        int size = dp(label.isEmpty() ? 26 : 22);
        drawable.setBounds(0, 0, size, size);
        button.setText(label);
        button.setTextColor(selected ? accent : muted);
        if (label.isEmpty()) {
            // A single centered arrow, independent of text layout.
            button.setCompoundDrawables(null, drawable, null, null);
            button.setPadding(dp(2), dp(11), dp(2), dp(11));
        } else {
            button.setCompoundDrawables(null, drawable, null, null);
            button.setCompoundDrawablePadding(dp(3));
        }
        button.setSelected(selected);
        button.setBackground(touchBackground(selected));
    }

    private void addTool(LinearLayout row, TextView button) {
        LayoutParams p = new LayoutParams(0, -1, 1);
        p.setMargins(dp(2), 0, dp(2), 0);
        row.addView(button, p);
    }

    /** Resolution-independent, consistent line icons with no external assets. */
    private static final class Icon extends Drawable {
        private final String name;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        Icon(String name, int color) {
            this.name = name;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.7f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }
        private void line(Canvas c, float x1, float y1, float x2, float y2) {
            c.drawLine(x1, y1, x2, y2, paint);
        }
        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            c.save();
            c.translate(b.left, b.top);
            c.scale(b.width() / 24f, b.height() / 24f);
            switch (name) {
                case "prev":
                    line(c, 14, 5, 7, 12); line(c, 7, 12, 14, 19); break;
                case "next":
                    line(c, 10, 5, 17, 12); line(c, 17, 12, 10, 19); break;
                case "out": case "in":
                    c.drawCircle(10, 10, 6.5f, paint);
                    line(c, 14.7f, 14.7f, 20, 20);
                    line(c, 7, 10, 13, 10);
                    if (name.equals("in")) line(c, 10, 7, 10, 13);
                    break;
                case "fit":
                    line(c, 3, 8, 3, 3); line(c, 3, 3, 8, 3);
                    line(c, 16, 3, 21, 3); line(c, 21, 3, 21, 8);
                    line(c, 21, 16, 21, 21); line(c, 21, 21, 16, 21);
                    line(c, 8, 21, 3, 21); line(c, 3, 21, 3, 16);
                    c.drawRoundRect(8, 6, 16, 18, 1, 1, paint); break;
                case "lock": case "unlock":
                    c.drawRoundRect(5, 10, 19, 21, 2.5f, 2.5f, paint);
                    if (name.equals("lock")) {
                        c.drawArc(8, 2, 16, 10, 180, 180, false, paint);
                        line(c, 8, 6, 8, 10); line(c, 16, 6, 16, 10);
                    } else {
                        c.drawArc(8, 2, 16, 10, 180, 180, false, paint);
                        line(c, 8, 6, 8, 10);
                    }
                    line(c, 12, 14, 12, 17); break;
                case "night":
                    Path moon = new Path();
                    moon.moveTo(13, 3);
                    moon.cubicTo(6, 2, 2, 8, 4, 15);
                    moon.cubicTo(6, 22, 16, 23, 20, 15);
                    moon.cubicTo(12, 18, 7, 10, 13, 3);
                    moon.close(); c.drawPath(moon, paint); break;
            }
            c.restore();
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
