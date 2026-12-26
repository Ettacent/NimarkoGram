/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Business;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.nimarkogram.messenger.utils.ProfileAppearanceMotion;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.ClickableAnimatedTextView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.BitSet;
import java.util.Calendar;
import java.util.Locale;
import java.util.SimpleTimeZone;
import java.util.TimeZone;

public class ProfileHoursCell extends LinearLayout {

    private final Theme.ResourcesProvider resourcesProvider;

    private TextView textView;
    private TextView labelTimeText[] = new TextView[2];
    private ImageView arrowView;
    private FrameLayout todayTimeContainer;
    private final ViewGroup[] lines = new ViewGroup[7];
    private final TextView[] labelText = new TextView[7];
    private final TextView[][] timeText = new TextView[7][];
    private ClickableAnimatedTextView switchText;
    private final HoursColumn[] columns = new HoursColumn[7];
    private LinearLayout todayTimeTextContainer2;
    private static final int DAY = 24 * 60;
    private static final int WEEK = DAY * 7;
    private final String[] dayNames = new String[7];
    private int localDay;
    private int deviceDay;

    public ProfileHoursCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;

        setOrientation(VERTICAL);

        for (int i = 0; i < 7; ++i) {
            if (i == 0) {
                FrameLayout line = new FrameLayout(context) {
                    @Override
                    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                        if (timezoneProgress > 0f && timezoneProgress < 1f) {
                            int minHeight = Math.max(getMinimumHeight(), Math.max(heightWithMargins(textView), heightWithMargins(labelText[0])));
                            int inset = heightWithMargins(todayTimeContainer) - columns[0].getMeasuredHeight();
                            float local = Math.max(minHeight, inset + columns[0].heightAt(0));
                            float device = Math.max(minHeight, inset + columns[0].heightAt(1));
                            int height = Math.round(local + (device - local) * timezoneProgress);
                            setMeasuredDimension(getMeasuredWidth(), resolveSize(height, heightMeasureSpec));
                        }
                    }
                };
                line.setMinimumHeight(dp(60));

                textView = new TextView(context);
                textView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
                textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
                line.addView(textView, LayoutHelper.createFrameRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.START, 0, 9.33f, 0, 0));

                labelText[i] = new TextView(context);
                labelText[i].setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
                labelText[i].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                ThemeBind.textColor(labelText[i], Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
                line.addView(labelText[i], LayoutHelper.createFrameRelatively(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.START | Gravity.TOP, 0, 33, 0, 10));

                todayTimeTextContainer2 = new LinearLayout(context);
                todayTimeTextContainer2.setOrientation(VERTICAL);

                HoursColumn todayTimeTextContainer = columns[i] = new HoursColumn(context, i);
                timeText[i] = new TextView[2];
                for (int a = 0; a < 2; ++a) {
                    timeText[i][a] = new TextView(context);
                    timeText[i][a].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                    ThemeBind.textColor(timeText[i][a], Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
                    timeText[i][a].setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
                    todayTimeTextContainer.addView(timeText[i][a], LayoutHelper.createFrameRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 0, 0, 20, 0));
                }

                for (int a = 0; a < 2; ++a) {
                    labelTimeText[a] = new TextView(context);
                    labelTimeText[a].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                    ThemeBind.textColor(labelTimeText[a], Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
                    labelTimeText[a].setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
                    todayTimeTextContainer.addView(labelTimeText[a], LayoutHelper.createFrameRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 0, 0, 20, 0));
                }

                arrowView = new ImageView(context);
                arrowView.setScaleType(ImageView.ScaleType.CENTER);
                arrowView.setScaleX(0.6f);
                arrowView.setScaleY(0.6f);
                arrowView.setImageResource(R.drawable.arrow_more);
                ThemeBind.colorFilter(arrowView, Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider, PorterDuff.Mode.SRC_IN);
                todayTimeTextContainer.addView(arrowView, LayoutHelper.createFrameRelatively(20, 20, Gravity.CENTER_VERTICAL | Gravity.END));

                todayTimeTextContainer2.addView(todayTimeTextContainer, LayoutHelper.createLinearRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.FILL_HORIZONTAL));
                switchText = new ClickableAnimatedTextView(context);
                switchText.setTextSize(dp(13));
                switchText.setPadding(dp(6), 0, dp(6), 0);
                switchText.setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
                switchText.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(8), Theme.multAlpha(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider)), .10f), Theme.multAlpha(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider)), .22f)));
                switchText.setTextColor(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider)));
                switchText.setVisibility(View.GONE);
                todayTimeTextContainer2.addView(switchText, LayoutHelper.createLinearRelatively(LayoutHelper.MATCH_PARENT, 17, Gravity.END, 0, 4, 20 - 2, 0));

                todayTimeContainer = new FrameLayout(context);
                todayTimeContainer.addView(todayTimeTextContainer2, LayoutHelper.createFrameRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.END | Gravity.BOTTOM, 0, 0, 0, 0));
                line.addView(todayTimeContainer, LayoutHelper.createFrameRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.END | Gravity.BOTTOM, 0, 0, 0, 12));

                addView(lines[i] = line, LayoutHelper.createLinearRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT, 18, 0, 8, 0));
            } else {
                LinearLayout line = new LinearLayout(context);
                line.setOrientation(HORIZONTAL);

                labelText[i] = new TextView(context);
                labelText[i].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                ThemeBind.textColor(labelText[i], Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
                labelText[i].setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);

                HoursColumn timeTextContainer = columns[i] = new HoursColumn(context, i);
                timeText[i] = new TextView[2];
                for (int a = 0; a < 2; ++a) {
                    timeText[i][a] = new TextView(context);
                    timeText[i][a].setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                    ThemeBind.textColor(timeText[i][a], Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
                    timeText[i][a].setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
                    timeTextContainer.addView(timeText[i][a], LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
                }

                if (LocaleController.isRTL) {
                    line.addView(timeTextContainer, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.TOP));
                    line.addView(labelText[i], LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.RIGHT | Gravity.TOP));
                } else {
                    line.addView(labelText[i], LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.LEFT | Gravity.TOP));
                    line.addView(timeTextContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.RIGHT | Gravity.TOP));
                }

                addView(lines[i] = line, LayoutHelper.createLinearRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT, 18, i == 1 ? 1f : 11.66f, 18 + 10, i == 6 ? 16.66f : 0));
            }
        }

        setWillNotDraw(false);
    }

    private static int heightWithMargins(View child) {
        MarginLayoutParams lp = (MarginLayoutParams) child.getLayoutParams();
        return lp.topMargin + child.getMeasuredHeight() + lp.bottomMargin;
    }

    private class HoursColumn extends FrameLayout {
        private final int row;

        HoursColumn(Context context, int row) {
            super(context);
            this.row = row;
        }

        private float heightAt(int zone) {
            int height = timeText[row][zone].getMeasuredHeight();
            if (row > 0) return height;
            int compact = labelTimeText[zone].getMeasuredHeight();
            return Math.max(dp(20), compact + (height - compact) * expansion);
        }

        int visibleHeight() {
            float local = heightAt(0);
            return Math.round(local + (heightAt(1) - local) * timezoneProgress);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            setMeasuredDimension(getMeasuredWidth(), resolveSize(visibleHeight(), heightMeasureSpec));
        }
    }

    protected int processColor(int color) {
        return color;
    }

    public void updateColors() {
        switchText.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(8), Theme.multAlpha(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider)), .10f), Theme.multAlpha(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider)), .22f)));
        switchText.setTextColor(processColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider)));
    }

    public void setOnTimezoneSwitchClick(View.OnClickListener onClickListener) {
        if (switchText != null) {
            switchText.setOnClickListener(onClickListener);
        }
    }

    private BitSet openMinutes;
    private boolean needDivider;
    private boolean expanded;
    private boolean showMine;
    private float expansion;
    private float timezoneProgress;
    private ValueAnimator transition;

    private void stopTransition() {
        if (transition != null) {
            transition.cancel();
            transition = null;
        }
    }

    private void showState(float reveal, float zone) {
        boolean resize = expansion != reveal;
        boolean changeZone = timezoneProgress != zone;
        expansion = reveal;
        timezoneProgress = zone;
        if (resize || changeZone) {
            int count = changeZone ? columns.length : 1;
            for (int i = 0; i < count; i++) {
                HoursColumn column = columns[i];
                if (column.visibleHeight() != column.getMeasuredHeight()
                        || i == 0 && changeZone && column.heightAt(0) != column.heightAt(1)) {
                    column.requestLayout();
                }
            }
            if (resize) requestLayout();
        }
        arrowView.setRotation(180f * reveal);

        int selected = zone >= .5f ? 1 : 0;
        float zoneAlpha = Math.abs(2f * zone - 1f);
        boolean details = reveal >= .5f;
        float headerAlpha = TextUtils.equals(labelTimeText[selected].getText(), timeText[0][selected].getText())
                ? 1f : Math.abs(2f * reveal - 1f);
        if (!details && !TextUtils.equals(labelTimeText[0].getText(), labelTimeText[1].getText())) {
            headerAlpha *= zoneAlpha;
        }
        for (int a = 0; a < 2; a++) {
            labelTimeText[a].setAlpha(!details && selected == a ? headerAlpha : 0f);
        }
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                lines[i].setVisibility(reveal > 0f ? VISIBLE : INVISIBLE);
                String name = dayNames[((selected == 1 ? deviceDay : localDay) + i) % 7];
                if (!TextUtils.equals(labelText[i].getText(), name)) labelText[i].setText(name);
                labelText[i].setAlpha(deviceDay == localDay ? 1f : zoneAlpha);
            }
            float alpha = TextUtils.equals(timeText[i][0].getText(), timeText[i][1].getText()) ? 1f : zoneAlpha;
            if (i == 0) alpha *= details ? headerAlpha : 0f;
            timeText[i][0].setAlpha(selected == 0 ? alpha : 0f);
            timeText[i][1].setAlpha(selected == 1 ? alpha : 0f);
        }
        if (switchText.getVisibility() == VISIBLE) {
            CharSequence caption = getString(selected == 1 ? R.string.BusinessHoursProfileSwitchMy : R.string.BusinessHoursProfileSwitchLocal);
            if (!TextUtils.equals(switchText.getText(), caption)) switchText.setText(caption, false);
            switchText.setAlpha(zoneAlpha);
        }
    }

    private void setState(boolean open, boolean mine, boolean animated) {
        boolean changed = expanded != open || showMine != mine;
        expanded = open;
        showMine = mine;
        if (animated && !changed && transition != null) {
            showState(expansion, timezoneProgress);
            return;
        }
        stopTransition();
        float from = expansion, to = open ? 1f : 0f;
        float fromZone = timezoneProgress, toZone = mine ? 1f : 0f;
        if (!animated || from == to && fromZone == toZone) {
            showState(to, toZone);
            return;
        }
        transition = ValueAnimator.ofFloat(0f, 1f);
        transition.setInterpolator(CubicBezierInterpolator.DEFAULT);
        transition.setDuration(Math.max(80, Math.round(Math.max(300f * Math.abs(to - from), 200f * Math.abs(toZone - fromZone)))));
        transition.addUpdateListener(animator -> {
            if (animator != transition) return;
            float t = animator.getAnimatedFraction();
            if (t >= 1f) {
                transition = null;
                showState(to, toZone);
            } else {
                showState(from + (to - from) * t, fromZone + (toZone - fromZone) * t);
            }
        });
        transition.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (transition != null) setState(expanded, showMine, false);
        super.onDetachedFromWindow();
    }

    public boolean isChangingHours() {
        return transition != null;
    }

    public boolean canExpand() {
        return openMinutes != null && openMinutes.nextClearBit(0) < WEEK;
    }

    private static BitSet openMinutes(TL_account.TL_businessWorkHours hours) {
        BitSet minutes = new BitSet(WEEK);
        for (TL_account.TL_businessWeeklyOpen interval : hours.weekly_open) {
            if (interval == null || interval.start_minute < 0 || interval.end_minute < interval.start_minute) continue;
            int start = interval.start_minute % WEEK;
            int length = Math.min(interval.end_minute - interval.start_minute, WEEK - 1) + 1;
            minutes.set(start, Math.min(start + length, WEEK));
            if (start + length > WEEK) minutes.set(0, start + length - WEEK);
        }
        return minutes;
    }

    private static TimeZone businessTimeZone(String id) {
        TimeZone zone = TimeZone.getTimeZone(id != null ? id : "GMT");
        if (id == null || !zone.getID().equals("GMT") || id.equals("GMT")) return zone;
        TLRPC.TL_timezone info = TimezonesController.getInstance(UserConfig.selectedAccount).findTimezone(id);
        return info != null ? new SimpleTimeZone(info.utc_offset * 1000, id) : zone;
    }

    private static final class DisplayWeek {
        final BitSet device = new BitSet(WEEK);
        final int deviceDay;
        final int localMinute;
        boolean differentZones;
        int opensIn = -1;

        DisplayWeek(BitSet local, TimeZone business, Calendar clock) {
            TimeZone phone = clock.getTimeZone();
            long now = clock.getTimeInMillis();
            deviceDay = (clock.get(Calendar.DAY_OF_WEEK) + 5) % 7;
            int wallMinute = deviceDay * DAY + clock.get(Calendar.HOUR_OF_DAY) * 60 + clock.get(Calendar.MINUTE);
            int utcMinute = wallMinute - phone.getOffset(now) / 60000;
            localMinute = Math.floorMod(utcMinute + business.getOffset(now) / 60000, WEEK);
            for (int delta = -2 * DAY; delta < 2 * WEEK + DAY; ) {
                if (delta >= WEEK + DAY && (opensIn >= 0 || local.isEmpty())) break;
                long start = now + delta * 60000L;
                int sourceOffset = business.getOffset(start);
                int targetOffset = phone.getOffset(start);
                int src = Math.floorMod(utcMinute + delta + sourceOffset / 60000, WEEK);
                int dst = utcMinute + delta + targetOffset / 60000 - deviceDay * DAY;
                int length = Math.min(DAY / 2, WEEK - src);
                while (length > 1) {
                    long end = start + (length - 1) * 60000L;
                    if (business.getOffset(end) == sourceOffset && phone.getOffset(end) == targetOffset) break;
                    length /= 2;
                }
                if (dst < WEEK && dst + length > 0 && sourceOffset != targetOffset) differentZones = true;
                int open = local.nextSetBit(src);
                while (open >= 0 && open < src + length) {
                    int close = Math.min(local.nextClearBit(open), src + length);
                    int from = Math.max(0, dst + open - src);
                    int to = Math.min(WEEK, dst + close - src);
                    if (from < to) device.set(from, to);
                    if (opensIn < 0 && delta + close > src) opensIn = Math.max(0, delta + open - src);
                    open = local.nextSetBit(close);
                }
                delta += length;
            }
        }
    }

    private static String nextOpening(int wait) {
        if (wait < 0) return getString(R.string.BusinessHoursProfileClose);
        if (wait < 60) return formatPluralString("BusinessHoursProfileOpensInMinutes", wait);
        if (wait < DAY) return formatPluralString("BusinessHoursProfileOpensInHours", (wait + 59) / 60);
        return formatPluralString("BusinessHoursProfileOpensInDays", (wait + DAY - 1) / DAY);
    }

    private static String dayHours(BitSet minutes, int day) {
        int from = day * DAY, to = from + DAY;
        if (minutes.nextClearBit(from) >= to) return getString(R.string.BusinessHoursProfileOpen);
        int start = minutes.nextSetBit(from);
        if (start < 0 || start >= to) return getString(R.string.BusinessHoursProfileClose);
        StringBuilder text = new StringBuilder();
        while (start >= 0 && start < to) {
            int end = Math.min(minutes.nextClearBit(start), to) - 1;
            if (text.length() > 0) text.append('\n');
            text.append(OpeningHoursActivity.Period.timeToString(start - from));
            if (start != end) text.append(" - ").append(OpeningHoursActivity.Period.timeToString(end - from));
            start = minutes.nextSetBit(end + 1);
        }
        return text.toString();
    }

    public void set(TL_account.TL_businessWorkHours value, boolean expanded, boolean showInMyTimezone, boolean divider) {
        if (needDivider != divider) requestLayout();
        needDivider = divider;
        invalidate();
        if (value == null) {
            openMinutes = null;
            setState(false, false, false);
            arrowView.setVisibility(GONE);
            switchText.setVisibility(GONE);
            textView.setText(null);
            setOnTimezoneSwitchClick(null);
            for (TextView label : labelTimeText) label.setText(null);
            for (TextView label : labelText) label.setText(null);
            for (TextView[] times : timeText) for (TextView time : times) time.setText(null);
            return;
        }

        BitSet local = openMinutes(value);
        boolean sameTarget = transition != null && this.expanded == expanded && showMine == showInMyTimezone;
        boolean animated = (sameTarget || local.equals(openMinutes)) && isAttachedToWindow()
                && isLaidOut() && ProfileAppearanceMotion.isEnabled();
        openMinutes = local;
        boolean alwaysOpen = !canExpand();
        DisplayWeek week = new DisplayWeek(local, businessTimeZone(value.timezone_id), Calendar.getInstance());
        deviceDay = week.deviceDay;
        localDay = week.localMinute / DAY;
        boolean openNow = local.get(week.localMinute);
        boolean canSwitch = week.differentZones && !alwaysOpen;

        arrowView.setVisibility(alwaysOpen ? GONE : VISIBLE);
        todayTimeTextContainer2.setTranslationX(alwaysOpen ? dp(LocaleController.isRTL ? -11 : 11) : 0);
        switchText.setVisibility(canSwitch ? VISIBLE : GONE);
        textView.setText(getString(openNow ? R.string.BusinessHoursProfileNowOpen : R.string.BusinessHoursProfileNowClosed));
        ThemeBind.textColor(textView, openNow ? Theme.key_avatar_nameInMessageGreen : Theme.key_text_RedRegular, resourcesProvider);
        labelText[0].setText(getString(R.string.BusinessHoursProfile));
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        String next = openNow ? null : nextOpening(week.opensIn);
        boolean multiple = false;
        for (DayOfWeek day : DayOfWeek.values()) {
            String name = day.getDisplayName(TextStyle.FULL, locale);
            dayNames[day.ordinal()] = name.substring(0, 1).toUpperCase(locale) + name.substring(1);
        }
        for (int i = 0; i < lines.length; i++) {
            String localText = alwaysOpen ? getString(R.string.BusinessHoursProfileFullOpen) : dayHours(local, (localDay + i) % 7);
            String deviceText = canSwitch ? dayHours(week.device, i) : localText;
            timeText[i][0].setText(localText);
            timeText[i][1].setText(deviceText);
            if (i == 0) {
                labelTimeText[0].setText(openNow ? localText : next);
                labelTimeText[1].setText(openNow ? deviceText : next);
                multiple = localText.indexOf('\n') >= 0 || deviceText.indexOf('\n') >= 0;
            }
        }

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) todayTimeContainer.getLayoutParams();
        int captionWidth = (int) Math.ceil(Math.max(textView.getPaint().measureText(textView.getText().toString()),
                labelText[0].getPaint().measureText(labelText[0].getText().toString()))) + dp(6);
        lp.leftMargin = LocaleController.isRTL ? 0 : captionWidth;
        lp.rightMargin = LocaleController.isRTL ? captionWidth : 0;
        lp.topMargin = lp.bottomMargin = dp(multiple || canSwitch ? 6 : 12);
        lp.gravity = (multiple || canSwitch ? Gravity.CENTER_VERTICAL : Gravity.BOTTOM) | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT);
        todayTimeContainer.setLayoutParams(lp);
        setState(expanded && !alwaysOpen, showInMyTimezone && canSwitch, animated && !alwaysOpen);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (needDivider) {
            Paint dividerPaint = Theme.getThemePaint(Theme.key_paint_divider, resourcesProvider);
            if (dividerPaint == null) dividerPaint = Theme.dividerPaint;
            canvas.drawRect(dp(LocaleController.isRTL ? 0 : 21.33f), getMeasuredHeight() - 1, getWidth() - dp(LocaleController.isRTL ? 21.33f : 0), getMeasuredHeight(), dividerPaint);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int header = lines[0].getMeasuredHeight();
        int height = header + Math.round((getMeasuredHeight() - header) * expansion) + (needDivider ? 1 : 0);
        setMeasuredDimension(getMeasuredWidth(), resolveSize(height, heightMeasureSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int edge = getHeight() - (needDivider ? 1 : 0);
        for (int i = 1; i < lines.length; i++) {
            float visible = (edge - lines[i].getTop() - dp(4)) / (float) dp(16);
            lines[i].setAlpha(Math.max(0f, Math.min(1f, visible)));
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int save = canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight() - (needDivider ? 1 : 0));
        super.dispatchDraw(canvas);
        canvas.restoreToCount(save);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (switchText != null && switchText.getVisibility() == View.VISIBLE) {
            final float x = event.getX() - lines[0].getX() - todayTimeContainer.getX() - todayTimeTextContainer2.getX() - switchText.getX();
            final float y = event.getY() - lines[0].getY() - todayTimeContainer.getY() - todayTimeTextContainer2.getY() - switchText.getY();
            return x >= 0f && y >= 0f && switchText.getClickBounds().contains((int) x, (int) y);
        }
        return super.onTouchEvent(event);
    }

    public static final class Factory extends UItem.UItemFactory<ProfileHoursCell> {
        static { setup(new Factory()); }

        @Override
        public ProfileHoursCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new ProfileHoursCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            final ProfileHoursCell cell = (ProfileHoursCell) view;
            cell.setId(item.id);
            cell.setOnTimezoneSwitchClick(item.clickCallback);
            cell.set(
                (TL_account.TL_businessWorkHours) item.object,
                item.locked, item.accent,
                divider
            );
        }

        public static UItem of(int id, TL_account.TL_businessWorkHours value, boolean expanded, boolean showInMyTimezone, View.OnClickListener onTimezoneClick) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.id = id;
            item.object = value;
            item.locked = expanded;
            item.accent = showInMyTimezone;
            item.clickCallback = onTimezoneClick;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return a.accent == b.accent && a.locked == b.locked;
        }
    }
}
