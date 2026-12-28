package com.mario.myuienhance.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Apple iOS 风格纯原生自绘 UI 控件库（零第三方依赖，支持浅色 / 深色自动适配）
 * 包含: IosTheme, IosSwitch, IosSlider, IosSegmented, IosIconBadge, InsetGroup 布局工具
 * 作者: Mario
 */
public final class IosUi {

    private IosUi() {}

    public static final class IosTheme {
        public final boolean dark;
        public final int bg;
        public final int card;
        public final int cardElevated;
        public final int sep;
        public final int stroke;
        public final int fg;
        public final int sub;
        public final int muted;
        public final int accent;
        public final int green;
        public final int red;
        public final int orange;
        public final int segBg;
        public final int segThumb;
        public final int switchOff;
        public final int navBg;
        public final int pillSecondaryBg;

        public IosTheme(boolean dark) {
            this.dark = dark;
            if (dark) {
                bg = 0xFF000000;
                card = 0xFF1C1C1E;
                cardElevated = 0xFF2C2C2E;
                sep = 0x66545458;
                stroke = 0x16FFFFFF;
                fg = 0xFFFFFFFF;
                sub = 0x9EEBEBF5;
                muted = 0x66EBEBF5;
                accent = 0xFF0A84FF;
                green = 0xFF30D158;
                red = 0xFFFF453A;
                orange = 0xFFFF9F0A;
                segBg = 0x3D767680;
                segThumb = 0xFF636366;
                switchOff = 0xFF39393D;
                navBg = 0xF20C0C0E;
                pillSecondaryBg = 0xFF2C2C2E;
            } else {
                bg = 0xFFF2F2F7;
                card = 0xFFFFFFFF;
                cardElevated = 0xFFF6F6FA;
                sep = 0x243C3C43;
                stroke = 0x0F000000;
                fg = 0xFF000000;
                sub = 0x9E3C3C43;
                muted = 0x6B3C3C43;
                accent = 0xFF007AFF;
                green = 0xFF34C759;
                red = 0xFFFF3B30;
                orange = 0xFFFF9500;
                segBg = 0x1F767680;
                segThumb = 0xFFFFFFFF;
                switchOff = 0xFFE9E9EB;
                navBg = 0xF5F2F2F7;
                pillSecondaryBg = 0xFFE5E5EA;
            }
        }

        public static IosTheme from(Context ctx) {
            boolean night = (ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            return new IosTheme(night);
        }
    }

    public static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public static float dpf(Context ctx, float v) {
        return v * ctx.getResources().getDisplayMetrics().density;
    }

    // ==================== 1. 自绘 iOS 苹果绿圆角弹簧开关 ====================
    public static final class IosSwitch extends View {
        public interface OnCheckedListener {
            void onCheckedChanged(IosSwitch sw, boolean isChecked);
        }

        private final IosTheme theme;
        private final boolean compact;
        private boolean checked;
        private float progress;
        private ValueAnimator anim;
        private OnCheckedListener listener;

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();

        public IosSwitch(Context ctx, IosTheme theme, boolean compact) {
            super(ctx);
            this.theme = theme;
            this.compact = compact;
            setClickable(true);
            setFocusable(true);
            thumbPaint.setColor(0xFFFFFFFF);
            shadowPaint.setColor(0x28000000);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggle();
                }
            });
        }

        public void setOnCheckedListener(OnCheckedListener l) {
            this.listener = l;
        }

        public boolean isChecked() {
            return checked;
        }

        public void setCheckedSilent(boolean val) {
            this.checked = val;
            if (anim != null) anim.cancel();
            this.progress = val ? 1f : 0f;
            invalidate();
        }

        public void setChecked(boolean val) {
            if (this.checked == val) return;
            this.checked = val;
            animateTo(val ? 1f : 0f);
            if (listener != null) listener.onCheckedChanged(this, val);
        }

        public void toggle() {
            setChecked(!checked);
        }

        private void animateTo(float target) {
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(progress, target);
            anim.setDuration(210L);
            anim.setInterpolator(new DecelerateInterpolator(1.6f));
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    progress = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = dp(getContext(), compact ? 42f : 50f);
            int h = dp(getContext(), compact ? 25f : 30f);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;
            trackRect.set(0f, 0f, w, h);
            trackPaint.setColor(blendColor(theme.switchOff, theme.green, progress));
            canvas.drawRoundRect(trackRect, r, r, trackPaint);

            float pad = dpf(getContext(), 2.2f);
            float thumbR = r - pad;
            float cx = r + progress * (w - h);
            float cy = r;
            // Subtle iOS thumb drop shadow
            canvas.drawCircle(cx, cy + dpf(getContext(), 1.1f), thumbR + dpf(getContext(), 0.3f), shadowPaint);
            canvas.drawCircle(cx, cy, thumbR, thumbPaint);
        }
    }

    // ==================== 2. 自绘 iOS 细轨白圆头滑块 ====================
    public static final class IosSlider extends View {
        public interface OnSlideListener {
            void onSlide(int value, boolean fromUser);
        }

        private final IosTheme theme;
        private int min;
        private int max;
        private int value;
        private OnSlideListener listener;

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();

        public IosSlider(Context ctx, IosTheme theme, int min, int max, int cur) {
            super(ctx);
            this.theme = theme;
            this.min = min;
            this.max = Math.max(min + 1, max);
            this.value = Math.max(min, Math.min(this.max, cur));
            bgPaint.setColor(theme.dark ? 0xFF3A3A3C : 0xFFE2E2E7);
            fillPaint.setColor(theme.accent);
            thumbPaint.setColor(0xFFFFFFFF);
            shadowPaint.setColor(0x32000000);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(dpf(ctx, 0.6f));
            rimPaint.setColor(0x18000000);
        }

        public void setOnSlideListener(OnSlideListener l) {
            this.listener = l;
        }

        public void setValue(int v) {
            int nv = Math.max(min, Math.min(max, v));
            if (nv != value) {
                value = nv;
                invalidate();
            }
        }

        public int getValue() {
            return value;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            int h = dp(getContext(), 34f);
            setMeasuredDimension(w, h);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int act = event.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN || act == MotionEvent.ACTION_MOVE) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                float pad = dpf(getContext(), 13f);
                float usable = Math.max(1f, getWidth() - pad * 2f);
                float frac = Math.max(0f, Math.min(1f, (event.getX() - pad) / usable));
                int nv = min + Math.round(frac * (max - min));
                if (nv != value) {
                    value = nv;
                    invalidate();
                    if (listener != null) listener.onSlide(value, true);
                }
                return true;
            }
            if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float cy = h * 0.5f;
            float thumbR = dpf(getContext(), 11.5f);
            float pad = thumbR + dpf(getContext(), 2f);
            float trackH = dpf(getContext(), 4f);
            float trackR = trackH * 0.5f;

            float frac = (float) (value - min) / (float) Math.max(1, max - min);
            float cx = pad + frac * Math.max(1f, w - pad * 2f);

            trackRect.set(pad, cy - trackR, w - pad, cy + trackR);
            canvas.drawRoundRect(trackRect, trackR, trackR, bgPaint);

            trackRect.set(pad, cy - trackR, cx, cy + trackR);
            canvas.drawRoundRect(trackRect, trackR, trackR, fillPaint);

            canvas.drawCircle(cx, cy + dpf(getContext(), 1.5f), thumbR + dpf(getContext(), 0.6f), shadowPaint);
            canvas.drawCircle(cx, cy, thumbR, thumbPaint);
            canvas.drawCircle(cx, cy, thumbR, rimPaint);
        }
    }

    // ==================== 3. 自绘 Apple SF 风格渐变圆角图标徽章 ====================
    public static final int ICON_CAMSTAB = 0;
    public static final int ICON_ISLAND = 1;
    public static final int ICON_PIN = 2;
    public static final int ICON_LIVECAM = 3;
    public static final int ICON_TRIP = 4;
    public static final int ICON_NOTES = 5;
    public static final int ICON_PUSH = 6;
    public static final int ICON_SHOT = 7;
    public static final int ICON_CALLREC = 8;
    public static final int ICON_CHECK = 9;

    public static final class IosIconBadge extends View {
        private final int iconType;
        private final int startColor;
        private final int endColor;
        private final int sizeDp;
        private final float radiusRatio;

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();

        public IosIconBadge(Context ctx, int iconType, int startColor, int endColor, int sizeDp) {
            super(ctx);
            this.iconType = iconType;
            this.startColor = startColor;
            this.endColor = endColor;
            this.sizeDp = sizeDp;
            this.radiusRatio = 0.27f;
            fgPaint.setColor(0xFFFFFFFF);
            strokePaint.setColor(0xFFFFFFFF);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int s = dp(getContext(), sizeDp);
            setMeasuredDimension(s, s);
        }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            float r = s * radiusRatio;
            rect.set(0f, 0f, s, s);
            bgPaint.setShader(new LinearGradient(0f, 0f, s, s, startColor, endColor, Shader.TileMode.CLAMP));
            c.drawRoundRect(rect, r, r, bgPaint);

            float cx = s * 0.5f;
            float cy = s * 0.5f;
            strokePaint.setStrokeWidth(s * 0.075f);

            switch (iconType) {
                case ICON_CAMSTAB: {
                    // 稳手准星圆环 + 中心点 + 四个稳态括号
                    c.drawCircle(cx, cy, s * 0.22f, strokePaint);
                    c.drawCircle(cx, cy, s * 0.08f, fgPaint);
                    float o = s * 0.34f, len = s * 0.10f;
                    // top-left, top-right, bot-left, bot-right ticks
                    c.drawLine(cx - o, cy - o + len, cx - o, cy - o, strokePaint);
                    c.drawLine(cx - o, cy - o, cx - o + len, cy - o, strokePaint);
                    c.drawLine(cx + o - len, cy - o, cx + o, cy - o, strokePaint);
                    c.drawLine(cx + o, cy - o, cx + o, cy - o + len, strokePaint);
                    c.drawLine(cx - o, cy + o - len, cx - o, cy + o, strokePaint);
                    c.drawLine(cx - o, cy + o, cx - o + len, cy + o, strokePaint);
                    c.drawLine(cx + o - len, cy + o, cx + o, cy + o, strokePaint);
                    c.drawLine(cx + o, cy + o - len, cx + o, cy + o, strokePaint);
                    break;
                }
                case ICON_ISLAND: {
                    // 灵动岛胶囊 + 内部镜头小圆
                    rect.set(s * 0.18f, s * 0.37f, s * 0.82f, s * 0.63f);
                    c.drawRoundRect(rect, s * 0.13f, s * 0.13f, fgPaint);
                    Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                    dot.setColor(endColor);
                    c.drawCircle(s * 0.34f, cy, s * 0.065f, dot);
                    dot.setColor(0xFF34C759);
                    c.drawCircle(s * 0.68f, cy, s * 0.05f, dot);
                    break;
                }
                case ICON_PIN: {
                    // 苹果风小锁头
                    rect.set(s * 0.30f, s * 0.48f, s * 0.70f, s * 0.76f);
                    c.drawRoundRect(rect, s * 0.08f, s * 0.08f, fgPaint);
                    rect.set(s * 0.37f, s * 0.26f, s * 0.63f, s * 0.56f);
                    c.drawArc(rect, 180f, 180f, false, strokePaint);
                    break;
                }
                case ICON_LIVECAM: {
                    // 苹果实况 Live Photo 同心圆环
                    c.drawCircle(cx, cy, s * 0.30f, strokePaint);
                    c.drawCircle(cx, cy, s * 0.18f, strokePaint);
                    c.drawCircle(cx, cy, s * 0.07f, fgPaint);
                    break;
                }
                case ICON_TRIP: {
                    // 纸飞机 / 行程箭头
                    path.reset();
                    path.moveTo(s * 0.76f, s * 0.24f);
                    path.lineTo(s * 0.22f, s * 0.48f);
                    path.lineTo(s * 0.48f, s * 0.54f);
                    path.lineTo(s * 0.54f, s * 0.78f);
                    path.close();
                    c.drawPath(path, fgPaint);
                    break;
                }
                case ICON_NOTES: {
                    // 清爽清单卡片线条
                    rect.set(s * 0.27f, s * 0.22f, s * 0.73f, s * 0.78f);
                    c.drawRoundRect(rect, s * 0.09f, s * 0.09f, strokePaint);
                    c.drawLine(s * 0.38f, s * 0.40f, s * 0.62f, s * 0.40f, strokePaint);
                    c.drawLine(s * 0.38f, s * 0.53f, s * 0.62f, s * 0.53f, strokePaint);
                    c.drawLine(s * 0.38f, s * 0.66f, s * 0.54f, s * 0.66f, strokePaint);
                    break;
                }
                case ICON_PUSH: {
                    // 极速闪电推送
                    path.reset();
                    path.moveTo(s * 0.56f, s * 0.19f);
                    path.lineTo(s * 0.29f, s * 0.54f);
                    path.lineTo(s * 0.49f, s * 0.54f);
                    path.lineTo(s * 0.43f, s * 0.81f);
                    path.lineTo(s * 0.71f, s * 0.46f);
                    path.lineTo(s * 0.51f, s * 0.46f);
                    path.close();
                    c.drawPath(path, fgPaint);
                    break;
                }
                case ICON_SHOT: {
                    // 截屏取景四角框 + 下拉三线
                    float o = s * 0.28f, l = s * 0.13f;
                    c.drawLine(cx - o, cy - o + l, cx - o, cy - o, strokePaint);
                    c.drawLine(cx - o, cy - o, cx - o + l, cy - o, strokePaint);
                    c.drawLine(cx + o - l, cy - o, cx + o, cy - o, strokePaint);
                    c.drawLine(cx + o, cy - o, cx + o, cy - o + l, strokePaint);
                    c.drawLine(cx - o, cy + o - l, cx - o, cy + o, strokePaint);
                    c.drawLine(cx - o, cy + o, cx - o + l, cy + o, strokePaint);
                    c.drawLine(cx + o - l, cy + o, cx + o, cy + o, strokePaint);
                    c.drawLine(cx + o, cy + o - l, cx + o, cy + o, strokePaint);
                    c.drawLine(cx - s * 0.10f, cy - s * 0.08f, cx - s * 0.10f, cy + s * 0.10f, strokePaint);
                    c.drawLine(cx, cy - s * 0.12f, cx, cy + s * 0.12f, strokePaint);
                    c.drawLine(cx + s * 0.10f, cy - s * 0.08f, cx + s * 0.10f, cy + s * 0.10f, strokePaint);
                    break;
                }
                case ICON_CALLREC: {
                    // 麦克风图标
                    rect.set(s * 0.39f, s * 0.22f, s * 0.61f, s * 0.56f);
                    c.drawRoundRect(rect, s * 0.11f, s * 0.11f, fgPaint);
                    rect.set(s * 0.30f, s * 0.34f, s * 0.70f, s * 0.66f);
                    c.drawArc(rect, 0f, 180f, false, strokePaint);
                    c.drawLine(cx, s * 0.66f, cx, s * 0.78f, strokePaint);
                    c.drawLine(s * 0.39f, s * 0.78f, s * 0.61f, s * 0.78f, strokePaint);
                    break;
                }
                case ICON_CHECK:
                default: {
                    path.reset();
                    path.moveTo(s * 0.28f, s * 0.52f);
                    path.lineTo(s * 0.44f, s * 0.68f);
                    path.lineTo(s * 0.74f, s * 0.34f);
                    c.drawPath(path, strokePaint);
                    break;
                }
            }
        }
    }

    // ==================== 4. Apple 风格圆角卡片 & 分段器工具 ====================
    public static GradientDrawable cardDrawable(Context ctx, IosTheme theme, int bgColor, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dpf(ctx, radiusDp));
        gd.setColor(bgColor);
        gd.setStroke(Math.max(1, dp(ctx, 0.5f)), theme.stroke);
        return gd;
    }

    public static LinearLayout makeIosCard(Context ctx, IosTheme theme) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14));
        ll.setBackground(cardDrawable(ctx, theme, theme.card, 18f));
        if (!theme.dark) {
            ll.setElevation(dpf(ctx, 1.5f));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(ctx, 12);
        ll.setLayoutParams(lp);
        return ll;
    }

    public static View makeHairline(Context ctx, IosTheme theme, int leftMarginDp) {
        View v = new View(ctx);
        v.setBackgroundColor(theme.sep);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.5f)));
        lp.leftMargin = dp(ctx, leftMarginDp);
        lp.topMargin = dp(ctx, 4);
        lp.bottomMargin = dp(ctx, 4);
        v.setLayoutParams(lp);
        return v;
    }

    public static TextView makePillBtn(Context ctx, String label, int bgColor, int fgColor, View.OnClickListener l) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(fgColor);
        tv.setTextSize(13.5f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(ctx, 14), dp(ctx, 11), dp(ctx, 14), dp(ctx, 11));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dpf(ctx, 13f));
        gd.setColor(bgColor);
        tv.setBackground(gd);
        tv.setOnClickListener(l);
        return tv;
    }

    public static void styleSegmentedRow(Context ctx, IosTheme theme, LinearLayout container, TextView[] items, int selectedIdx) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dpf(ctx, 11f));
        bg.setColor(theme.segBg);
        container.setBackground(bg);
        container.setPadding(dp(ctx, 3), dp(ctx, 3), dp(ctx, 3), dp(ctx, 3));
        for (int i = 0; i < items.length; i++) {
            if (items[i] == null) continue;
            boolean sel = (i == selectedIdx);
            GradientDrawable ibg = new GradientDrawable();
            ibg.setCornerRadius(dpf(ctx, 8.5f));
            ibg.setColor(sel ? theme.segThumb : 0x00000000);
            items[i].setBackground(ibg);
            items[i].setTextColor(sel ? theme.fg : theme.sub);
            items[i].setElevation(sel && !theme.dark ? dpf(ctx, 1.5f) : 0f);
        }
    }

    public static int blendColor(int c0, int c1, float t) {
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * t);
        int r = Math.round(r0 + (r1 - r0) * t);
        int g = Math.round(g0 + (g1 - g0) * t);
        int b = Math.round(b0 + (b1 - b0) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
