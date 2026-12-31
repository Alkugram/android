package org.telegram.ui.Components.glass;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.dpf2;
import static org.telegram.messenger.AndroidUtilities.lerp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.RawRes;
import androidx.annotation.StringRes;
import androidx.core.graphics.ColorUtils;
import androidx.core.math.MathUtils;

import org.telegram.messenger.AlkuGramIosDesign;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DocumentObject;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.PremiumGradient;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.MainTabsLayout;

import me.vkryl.android.AnimatorUtils;
import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

public class GlassTabView extends FrameLayout implements MainTabsLayout.Tab, FactorAnimator.Target, Theme.Colorable {
    private final TextView textView;
    private final RLottieImageView imageView;
    private BackupImageView backupImageView;
    private Theme.ResourcesProvider resourcesProvider;
    private final Paint paintCounterBackground = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final AnimatedTextView.AnimatedTextDrawable counter;

    private static final int ANIMATOR_ID_IS_SELECTED = 0;
    private static final int ANIMATOR_ID_COUNTER_VISIBLE = 1;
    private static final int ANIMATOR_ID_COUNTER_ERROR = 2;

    private final BoolAnimator isSelectedAnimator = new BoolAnimator(ANIMATOR_ID_IS_SELECTED, this, AnimatorUtils.DECELERATE_INTERPOLATOR, 320);
    private final BoolAnimator isHasCounterAnimator = new BoolAnimator(ANIMATOR_ID_COUNTER_VISIBLE, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);
    private final BoolAnimator isHasCounterErrorAnimator = new BoolAnimator(ANIMATOR_ID_COUNTER_ERROR, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380);
    private int colorSelected;
    private int colorSelectedText;
    private int colorDefault;
    private boolean usePremiumCounter;

    private TabAnimation tabAnimation;
    private TLGen_AttachMenuBot tabAnimationBot;

    private final TextPaint defaultTextPaint;

    public GlassTabView(@NonNull Context context) {
        super(context);
        imageView = new RLottieImageView(context);
        addView(imageView, LayoutHelper.createFrame(44, 44, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, -6, 0, 0));

        imageView.setColorFilter(new PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN));

        textView = new TextView(context);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f);
        textView.setSingleLine();
        textView.setLines(1);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        textView.setTypeface(AndroidUtilities.bold());
        textView.setGravity(Gravity.CENTER);

        defaultTextPaint = new TextPaint(textView.getPaint());
        addView(textView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 28.33f, 0, 0));

        counter = new AnimatedTextView.AnimatedTextDrawable();
        counter.setTypeface(AndroidUtilities.bold());
        counter.setCallback(this);
        counter.setGravity(Gravity.CENTER);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(dp(10));
    }

    private boolean hasVisualWidth;
    private float visualWidth;
    public void setVisualWidth(float width) {
        hasVisualWidth = true;
        if (visualWidth != width) {
            visualWidth = width;
            checkVisualWidth();
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        checkVisualWidth();
    }

    private void checkVisualWidth() {
        if (hasVisualWidth) {
            final float offset = (visualWidth - getMeasuredWidth()) / 2f;
            imageView.setTranslationX(offset);
            textView.setTranslationX(offset);
            if (skinIcon != null) {
                skinIcon.setTranslationX(offset);
            }
        }
    }

    private static final RectF tmpRectF = new RectF();

    private boolean hasGestureSelectedOverride;
    private float gestureSelectedOverride;
    private boolean skipDrawSelector;

    public void setGestureSelectedOverride(float gestureSelectedOverride, boolean allow) {
        this.gestureSelectedOverride = gestureSelectedOverride;
        this.hasGestureSelectedOverride = allow;
        invalidate();
    }

    public void setSkipDrawSelector(boolean skipDrawSelector) {
        if (this.skipDrawSelector != skipDrawSelector) {
            this.skipDrawSelector = skipDrawSelector;
            invalidate();
        }
    }

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        final float viewWidth = hasVisualWidth ? visualWidth : getWidth();
        final float selectedFactor = hasGestureSelectedOverride ? gestureSelectedOverride : isSelectedAnimator.getFloatValue();
        if (selectedFactor > 0 && !skipDrawSelector) {
            final float alpha = AnimatorUtils.DECELERATE_INTERPOLATOR.getInterpolation(selectedFactor);

            paintCounterBackground.setColor(iosBar ? Theme.multAlpha(iosSelectionColor(), alpha) : Theme.multAlpha(colorSelected, 0.09f * alpha));
            tmpRectF.set(0, 0, viewWidth, getHeight());
            final float r = Math.min(tmpRectF.width(), tmpRectF.height()) / 2f;
            final float s = lerp(0.6f, 1, selectedFactor) * MathUtils.clamp(attachScale, 0, 1);
            canvas.save();
            canvas.scale(s, s, tmpRectF.centerX(), tmpRectF.centerY());
            canvas.drawRoundRect(tmpRectF, r, r, paintCounterBackground);
            canvas.restore();
        }

        final float hasCounter = (usePremiumCounter ? 1f : isHasCounterAnimator.getFloatValue()) * attachScale;
        final boolean saveLayer = hasCounter > 0 && !iosBar; // iOS's badge has no gap cut around it
        if (saveLayer) {
            canvas.saveLayer(0, 0, viewWidth, getHeight(), null);
        }

        super.dispatchDraw(canvas);

        if (hasCounter > 0) {
            canvas.save();

            final float gap = dpf2(1.33f);
            final float height = dpf2(iosBar ? 18.33f : 16);
            final float width = Math.max(height, counter.getCurrentWidth() + dp(8));
            // iOS: the left edge stays 5 inside the icon's right one, 2 below the item's top
            final float cx = viewWidth / 2f + (iosBar ? dpf2(backupImageView != null ? 10.5f : 11.5f) + width / 2f : dpf2(11));
            final float cy = iosBar ? dpf2(2) + height / 2f : dpf2(10);
            final float rOuter = dpf2(9.333f);
            final float rInner = iosBar ? height / 2f : dpf2(8f);
            tmpRectF.set(
                    cx - width / 2f - gap,
                    cy - height / 2f - gap,
                    cx + width / 2f + gap,
                    cy + height / 2f + gap
            );

            canvas.scale(hasCounter, hasCounter, cx, cy);
            if (!iosBar) {
                canvas.drawRoundRect(tmpRectF, rOuter, rOuter, Theme.PAINT_CLEAR);
            }
            tmpRectF.inset(gap, gap);

            if (usePremiumCounter) {
                if (premiumStarDrawable == null) {
                    premiumStarDrawable = getContext().getResources().getDrawable(R.drawable.star).mutate();
                }

                PremiumGradient.getInstance().updateMainGradientMatrix(0, 0, dp(96), dp(16), 0, 0);
                canvas.drawRoundRect(tmpRectF, rInner, rInner, PremiumGradient.getInstance().getMainGradientPaint());
                int x = (int)(cx - dpf2(7f));
                int y = (int)(cy - dpf2(7f));
                premiumStarDrawable.setBounds(x, y, x + dp(14), y + dp(14));
                premiumStarDrawable.draw(canvas);
            } else {
                paintCounterBackground.setColor(ColorUtils.blendARGB(iosBar ? (iosDark(resourcesProvider) ? 0xFFFF4245 : 0xFFFF383C) : org.telegram.ui.AlkuGram.AlkuGramSkinRow.active() ? 0xffff3b30 : Theme.getColor(Theme.key_telegram_color), Theme.getColor(Theme.key_fill_RedNormal), isHasCounterErrorAnimator.getFloatValue()));
                canvas.drawRoundRect(tmpRectF, rInner, rInner, paintCounterBackground);
                counter.setBounds(tmpRectF);
                counter.draw(canvas);
            }
            canvas.restore();
        }

        if (saveLayer) {
            canvas.restore();
        }
    }

    private Drawable premiumStarDrawable;

    public void setCounter(String text, boolean isError, boolean animated) {
        counter.setText(text, animated);
        isHasCounterAnimator.setValue(!TextUtils.isEmpty(text), animated);
        isHasCounterErrorAnimator.setValue(isError, animated);
    }

    public void setPremiumBadge(boolean usePremiumBadge) {
        usePremiumCounter = usePremiumBadge;
    }

    public void setSelected(boolean selected, boolean animated) {
        isSelectedAnimator.setValue(selected, animated);
        checkPlayAnimation(animated);

        if (iosBar) {
            textView.setTypeface(selected ? AlkuGramIosDesign.semibold() : AlkuGramIosDesign.medium());
            return;
        }
        textView.setTypeface(selected ? AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_EXTRA_BOLD) : AndroidUtilities.bold());
    }

    public boolean isTabSelected() {
        return isSelectedAnimator.getValue();
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_IS_SELECTED) {
            applyColors();
        }
        invalidate();
    }

    private boolean needUpdateBackupViewColor;

    private void applyColors() {
        final int color = ColorUtils.blendARGB(colorDefault, colorSelected, isSelectedAnimator.getFloatValue());
        final int colorText = ColorUtils.blendARGB(colorDefault, colorSelectedText, isSelectedAnimator.getFloatValue());

        final PorterDuffColorFilter filter = new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN);
        if (backupImageView != null && needUpdateBackupViewColor) {
            backupImageView.setColorFilter(filter);
            backupImageView.invalidate();
        }
        imageView.setColorFilter(filter);
        if (skinIcon != null) {
            skinIcon.setColorFilter(skinIconTinted ? filter : null);
        }
        textView.setTextColor(colorText);
    }

    @Override
    public void updateColors() {
        // every theme frame: applyColors allocates a color filter, so only when a color changed
        if (colorDefault != unselectedColor() ||
            colorSelected != selectedColor(Theme.key_glass_tabSelected) ||
            colorSelectedText != selectedColor(Theme.key_glass_tabSelectedText)) {
            updateColorsLottie();
        }
    }

    @Override
    public void addColorKeys(java.util.HashSet<Integer> colors) {
        colors.add(Theme.key_glass_tabUnselected);
        colors.add(Theme.key_glass_tabSelected);
        colors.add(Theme.key_glass_tabSelectedText);
    }

    private int iosTintSelection;
    private float iosTintAmount;

    /** Over a page of a profile's colour (`amount` of 1) the selected tab is white on a capsule of `selection`. */
    public void setIosTint(int selection, float amount) {
        if (!iosBar || iosTintSelection == selection && iosTintAmount == amount) {
            return;
        }
        iosTintSelection = selection;
        iosTintAmount = amount;
        updateColors();
        invalidate();
    }

    private int iosSelectionColor() {
        return ColorUtils.blendARGB(iosSelectionColor(resourcesProvider), iosTintSelection, iosTintAmount);
    }

    private int selectedColor(int key) {
        final int color = Theme.getColor(key, resourcesProvider);
        return iosBar && iosTintAmount > 0 ? ColorUtils.blendARGB(color, Color.WHITE, iosTintAmount) : color;
    }

    private int unselectedColor() {
        return iosBar ? iosUnselectedColor(resourcesProvider) : Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
    }

    public void updateColorsLottie() {
        colorDefault = unselectedColor();
        colorSelected = selectedColor(Theme.key_glass_tabSelected);
        colorSelectedText = selectedColor(Theme.key_glass_tabSelectedText);
        applyColors();
        invalidate();
    }


    private boolean lastIsSelected;
    private int lastIconAnimationRaw;
    private long lastBotIconId;
    /**
     * The attach strip's tabs (views that are rebound and re-attached): a state set without an animation shows its
     * final frame at once and never plays, also when the view is attached again.
     */
    private boolean iconJumpsWithoutAnimation;
    /** The icon rests at the final frame of the selected state {@code restingSelected} (see showIconStateNow). */
    private boolean iconAtRest;
    private boolean restingSelected;

    private void checkPlayAnimation(boolean animated) {
        final boolean isSelected = isSelectedAnimator.getValue();

        if (tabAnimationBot !=  null) {
            boolean animatedIcon = true;
            TLGen_AttachMenuBotIcon icon = MediaDataController.getAnimatedAttachMenuBotIcon(tabAnimationBot, isSelected);
            if (icon == null) {
                icon = MediaDataController.getStaticAttachMenuBotIcon(tabAnimationBot);
                animatedIcon = false;
            }
            if (icon != null && icon.icon != null) {
                TLRPC.Document iconDoc = icon.icon;
                if (lastBotIconId != icon.icon.id) {
                    String filter = "24_24" + (animatedIcon && !animated || true ? "_lastframe" : "");
                    backupImageView.setImage(
                        ImageLocation.getForDocument(iconDoc), filter,
                        ImageLocation.getForDocument(iconDoc), filter,
                        animatedIcon ? null : DocumentObject.getSvgThumb(iconDoc, Theme.key_windowBackgroundGray, 1f),
                        tabAnimationBot
                    );
                    lastBotIconId = iconDoc.id;
                }
            } else {
                backupImageView.clearImage();
            }
            applyColors();
            return;
        }

        if (tabAnimation == null) {
            return;
        }

        if (tabAnimation.iconStatic != -1) {
            imageView.setImageResource(tabAnimation.iconStatic);
            applyColors();
            return;
        }

        if (iosBar && tabAnimation.iconToFilled == tabAnimation.iconToOutline && tabAnimation.endFrameMid == -1) {
            playIosIcon(isSelected, animated);
            return;
        }

        if (!animated && iconJumpsWithoutAnimation) {
            showIconStateNow(isSelected);
            return;
        }
        iconAtRest = false;

        final int animationToSet = isSelected ?
            tabAnimation.iconToFilled : tabAnimation.iconToOutline;

        if (tabAnimation.endFrameMid != -1) {
            boolean update = lastIsSelected != isSelected;
            if (lastIconAnimationRaw != animationToSet) {
                lastIconAnimationRaw = animationToSet;
                imageView.setAnimation(animationToSet, iconSize, iconSize);
                update = true;
            }

            if (update) {
                final RLottieDrawable drawable = imageView.getAnimatedDrawable();
                if (drawable == null) {
                    return;
                }

                if (isSelected) {
                    drawable.setCustomEndFrame(tabAnimation.endFrameMid);
                    if (drawable.getCurrentFrame() >= tabAnimation.endFrameEnd - 2) {
                        drawable.setCurrentFrame(0, false);
                    }
                    if (drawable.getCurrentFrame() <= tabAnimation.endFrameMid) {
                        drawable.start();
                    } else {
                        drawable.setCurrentFrame(tabAnimation.endFrameMid);
                    }
                } else {
                    if (drawable.getCurrentFrame() >= tabAnimation.endFrameMid - 1) {
                        drawable.setCustomEndFrame(tabAnimation.endFrameEnd - 1);
                        drawable.start();
                    } else {
                        drawable.setCustomEndFrame(0);
                        drawable.setCurrentFrame(0);
                    }
                }
            }
            lastIsSelected = isSelected;
            return;
        }

        if (tabAnimation.iconToFilled != tabAnimation.iconToOutline) {
            if (lastIconAnimationRaw != animationToSet) {
                lastIconAnimationRaw = animationToSet;

                imageView.setAnimation(animationToSet, iconSize, iconSize);
                imageView.getAnimatedDrawable().setPlayInDirectionOfCustomEndFrame(false);
                if (animated) {
                    imageView.getAnimatedDrawable().setCurrentFrame(0);
                    imageView.playAnimation();
                } else {
                    imageView.getAnimatedDrawable().setProgress(0.99f);
                }
            }
            return;
        }

        if (imageView.getAnimatedDrawable() == null) {
            imageView.setAnimation(tabAnimation.iconToFilled, iconSize, iconSize);
        }

        final RLottieDrawable drawable = imageView.getAnimatedDrawable();
        if (drawable == null) {
            return;
        }

        if (lastIsSelected != isSelected) {
            lastIsSelected = isSelected;
            if (isSelected) {
                drawable.setPlayInDirectionOfCustomEndFrame(false);
                drawable.setCurrentFrame(0);
                drawable.setCustomEndFrame(drawable.getFramesCount());
            } else {
                drawable.setPlayInDirectionOfCustomEndFrame(true);
                drawable.setCurrentFrame(drawable.getFramesCount());
                drawable.setCustomEndFrame(0);
            }
            imageView.playAnimation();
        }
    }

    /**
     * The icon at the final frame of {@code selected}'s state, at once: a running animation stops, nothing plays (also
     * not when the view is attached again). Only the state shown decides the frame, never what the view showed before.
     */
    private void showIconStateNow(boolean selected) {
        final RLottieDrawable shown = imageView.getAnimatedDrawable();
        if (iconAtRest && restingSelected == selected && shown != null && !shown.isRunning()) {
            imageView.stopAnimation();
            return;
        }
        final int res = selected ? tabAnimation.iconToFilled : tabAnimation.iconToOutline;
        // a new drawable: no frame of an animation that ran on the old one can land after this
        imageView.clearAnimationDrawable();
        imageView.setAnimation(res, iconSize, iconSize);
        imageView.stopAnimation();
        final RLottieDrawable drawable = imageView.getAnimatedDrawable();
        if (drawable != null) {
            final int end = (int) (drawable.getFramesCount() * 0.99f);
            final int frame;
            if (tabAnimation.endFrameMid != -1) {
                frame = selected ? tabAnimation.endFrameMid : 0;
            } else if (tabAnimation.iconToFilled != tabAnimation.iconToOutline) {
                // each file ends at its state
                frame = end;
            } else {
                frame = selected ? end : 0;
            }
            drawable.setPlayInDirectionOfCustomEndFrame(false);
            drawable.setCustomEndFrame(frame);
            if (frame > 0) {
                drawable.setCurrentFrame(frame, false);
            }
        }
        lastIconAnimationRaw = res;
        lastIsSelected = selected;
        iconAtRest = true;
        restingSelected = selected;
        applyColors();
    }

    /** iOS: the icon rests at its last, filled frame whether selected or not, and plays once when its tab gets selected. */
    private void playIosIcon(boolean selected, boolean animated) {
        RLottieDrawable drawable = imageView.getAnimatedDrawable();
        final boolean created = drawable == null;
        if (created) {
            imageView.setAnimation(tabAnimation.iconToFilled, iconSize, iconSize);
            drawable = imageView.getAnimatedDrawable();
            if (drawable == null) {
                return;
            }
        }
        drawable.setPlayInDirectionOfCustomEndFrame(false);
        if (selected && !lastIsSelected && animated) {
            drawable.setCustomEndFrame(drawable.getFramesCount());
            drawable.setCurrentFrame(0);
            imageView.playAnimation();
        } else if (created) {
            final int end = Math.max(0, drawable.getFramesCount() - 1);
            drawable.setCustomEndFrame(end);
            drawable.setCurrentFrame(end, false);
        }
        lastIsSelected = selected;
    }

    /** AlkuGram: a tab of the iOS design's bottom bar, with the metrics of TabBarComponent.swift's 54pt system item. */
    private boolean iosBar;
    private int iconSize = 24;
    private String peerTitle;

    private static final float IOS_TEXT_SIZE = 10f;
    private static final float IOS_MIN_TEXT_WIDTH = 42f; // a 54 wide item less its 12 of padding
    private static final float IOS_MIN_TEXT_SCALE = 0.8f;

    private static boolean iosDark(Theme.ResourcesProvider resourcesProvider) {
        return resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
    }

    /** iOS: plain white or black, whatever the theme's text color. */
    public static int iosUnselectedColor(Theme.ResourcesProvider resourcesProvider) {
        return iosDark(resourcesProvider) ? Color.WHITE : Color.BLACK;
    }

    /** The fill of the selected tab's capsule: iOS darkens the glass there (LiquidLensView's resting color matrix). */
    public static int iosSelectionColor(Theme.ResourcesProvider resourcesProvider) {
        return iosDark(resourcesProvider) ? 0x80000000 : 0x13000000;
    }

    public GlassTabView setIosBar() {
        iosBar = true;
        iconSize = 28;
        final boolean selected = isSelectedAnimator.getValue();

        textView.setIncludeFontPadding(false);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, IOS_TEXT_SIZE);
        textView.setTypeface(selected ? AlkuGramIosDesign.semibold() : AlkuGramIosDesign.medium());
        textView.setLayoutParams(LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 35, 0, 0));
        // measured at the wider selected weight, so selecting a tab never cuts its name
        defaultTextPaint.setTypeface(AlkuGramIosDesign.semibold());
        defaultTextPaint.setTextSize(dpf2(IOS_TEXT_SIZE));
        if (peerTitle != null) {
            textView.setText(alkuFittedTitle(peerTitle, defaultTextPaint, dp(68)));
        }

        counter.setTypeface(AlkuGramIosDesign.medium());
        counter.setTextSize(dp(12));

        // icons are centered 20 below the item's top
        if (backupImageView != null) {
            backupImageView.setLayoutParams(LayoutHelper.createFrame(25, 25, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 7.5f, 0, 0));
            backupImageView.setRoundRadius(dp(12.5f));
        } else {
            imageView.setLayoutParams(LayoutHelper.createFrame(iconSize, iconSize, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 6, 0, 0));
        }
        if (tabAnimation != null) {
            lastIconAnimationRaw = 0;
            imageView.clearAnimationDrawable();
            checkPlayAnimation(false);
        }
        updateColorsLottie();
        return this;
    }

    private ImageView skinIcon;
    private boolean skinIconTinted;

    /** AlkuGram: a skin's own picture instead of the tab's icon; {@code tinted} draws it in the bar's colors. */
    public void setSkinIcon(android.graphics.Bitmap icon, boolean tinted) {
        if (icon == null) {
            return;
        }
        if (skinIcon == null) {
            skinIcon = new ImageView(getContext());
            skinIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(skinIcon, LayoutHelper.createFrame(iosBar ? 28 : 24, iosBar ? 28 : 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, iosBar ? 6 : 4, 0, 0));
        }
        skinIcon.setImageBitmap(icon);
        skinIconTinted = tinted;
        imageView.setVisibility(GONE);
        if (backupImageView != null) {
            backupImageView.setVisibility(GONE);
        }
        checkVisualWidth();
        applyColors();
    }

    /** Many tabs: a name wider than its tab is narrowed a little before it is cut. */
    private void fitIosText(int width) {
        final float textWidth = defaultTextPaint.measureText(textView.getText().toString());
        final float scale = width > 0 && textWidth > width - dp(2) ? Math.max(IOS_MIN_TEXT_SCALE, (width - dp(2)) / textWidth) : 1f;
        if (Math.abs(textView.getTextScaleX() - scale) > 0.005f) {
            textView.setTextScaleX(scale);
        }
    }

    public static GlassTabView createMainTab(Context context, Theme.ResourcesProvider resourcesProvider, TabAnimation tabAnimation, @StringRes int stringRes) {
        GlassTabView tab = new GlassTabView(context);
        tab.resourcesProvider = resourcesProvider;
        tab.tabAnimation = tabAnimation;
        tab.textView.setText(LocaleController.getString(stringRes));
        tab.checkPlayAnimation(false);
        tab.imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    /** AlkuGram 13.2 beta port: switches a main tab between Contacts and News. */
    public void setMainTab(TabAnimation animation, CharSequence text) {
        tabAnimation = animation;
        lastIconAnimationRaw = 0;
        textView.setText(text);
        if (animation.iconToFilled == animation.iconToOutline && animation.endFrameMid == -1) {
            // single-file animations keep their drawable: load the new one at the frame of the current state
            imageView.setAnimation(animation.iconToFilled, iconSize, iconSize);
            final RLottieDrawable drawable = imageView.getAnimatedDrawable();
            if (drawable != null) {
                final boolean selected = isSelectedAnimator.getValue();
                drawable.setCurrentFrame(selected || iosBar ? drawable.getFramesCount() - 1 : 0, false);
                lastIsSelected = selected;
            }
            updateColors();
        }
        checkPlayAnimation(false);
    }

    public static GlassTabView createAvatar(Context context, Theme.ResourcesProvider resourcesProvider, int currentAccount, @StringRes int stringRes) {
        GlassTabView tab = new GlassTabView(context);
        tab.textView.setText(LocaleController.getString(stringRes));
        tab.imageView.setVisibility(GONE);

        TLGen_User user = MessagesController.getInstance(currentAccount).getUser(UserConfig.getInstance(currentAccount).getClientUserId());
        AvatarDrawable avatarDrawable = new AvatarDrawable(user);

        BackupImageView backupImageView = new BackupImageView(context);
        backupImageView.setForUserOrChat(user, avatarDrawable);
        backupImageView.setRoundRadius(dp(11));
        tab.backupImageView = backupImageView;

        tab.addView(backupImageView, LayoutHelper.createFrame(22, 22, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 5, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    /** AlkuGram (iOS 13.2): a chat kept as a bottom-bar tab — its round avatar over its name. */
    /**
     * AlkuGram (iOS 30d36a9276): a chat's long name on the tab bar is cut to the whole words that fit {@code maxWidth}
     * (trailing punctuation and short prepositions dropped), or to characters with "…" when even the first word is too
     * long, so every tab stays about as wide as the system ones.
     */
    static String alkuFittedTitle(String title, android.graphics.Paint paint, float maxWidth) {
        if (title == null) {
            return "";
        }
        title = title.trim();
        if (paint.measureText(title) <= maxWidth) {
            return title;
        }
        final String trim = ",.;:|/-–—·•()[] ";
        final String[] words = title.split("\\s+");
        final java.util.ArrayList<String> fitted = new java.util.ArrayList<>();
        for (String word : words) {
            if (word.isEmpty()) continue;
            fitted.add(word);
            if (paint.measureText(alkuTrim(android.text.TextUtils.join(" ", fitted), trim)) > maxWidth) {
                fitted.remove(fitted.size() - 1);
                break;
            }
        }
        // A cut title does not end on a preposition or conjunction ("Скачать из" → "Скачать").
        while (fitted.size() > 1 && alkuTrim(fitted.get(fitted.size() - 1), trim).length() <= 2) {
            fitted.remove(fitted.size() - 1);
        }
        final String result = alkuTrim(android.text.TextUtils.join(" ", fitted), trim);
        if (!result.isEmpty()) {
            return result;
        }
        final StringBuilder characters = new StringBuilder();
        for (int i = 0; i < title.length(); ) {
            final int cp = title.codePointAt(i);
            final String next = characters + new String(Character.toChars(cp));
            if (paint.measureText(next + "…") > maxWidth) break;
            characters.setLength(0);
            characters.append(next);
            i += Character.charCount(cp);
        }
        return alkuTrim(characters.toString(), trim) + "…";
    }

    private static String alkuTrim(String s, String chars) {
        int start = 0, end = s.length();
        while (start < end && chars.indexOf(s.charAt(start)) >= 0) start++;
        while (end > start && chars.indexOf(s.charAt(end - 1)) >= 0) end--;
        return s.substring(start, end);
    }

    public static GlassTabView createPeerTab(Context context, Theme.ResourcesProvider resourcesProvider, int currentAccount, long dialogId) {
        GlassTabView tab = new GlassTabView(context);
        tab.imageView.setVisibility(GONE);
        final MessagesController controller = MessagesController.getInstance(currentAccount);
        final org.telegram.tgnet.TLObject peer = dialogId >= 0 ? controller.getUser(dialogId) : controller.getChat(-dialogId);
        final AvatarDrawable avatarDrawable = new AvatarDrawable();
        String title = "";
        if (peer instanceof TLGen_User) {
            avatarDrawable.setInfo(currentAccount, (TLGen_User) peer);
            title = ((TLGen_User) peer).first_name;
            if (UserObject.isUserSelf((TLGen_User) peer)) {
                avatarDrawable.setAvatarType(AvatarDrawable.AVATAR_TYPE_SAVED);
                title = LocaleController.getString(R.string.SavedMessages);
            }
        } else if (peer instanceof TLGen_Chat) {
            avatarDrawable.setInfo(currentAccount, (TLGen_Chat) peer);
            title = ((TLGen_Chat) peer).title;
        }
        tab.peerTitle = title == null ? "" : title;
        tab.textView.setText(alkuFittedTitle(title, tab.textView.getPaint(), dp(68)));
        BackupImageView backupImageView = new BackupImageView(context);
        if (peer instanceof TLGen_User && UserObject.isUserSelf((TLGen_User) peer)) {
            backupImageView.setImageDrawable(avatarDrawable);
        } else {
            backupImageView.setForUserOrChat(peer, avatarDrawable);
        }
        backupImageView.setRoundRadius(dp(11));
        tab.backupImageView = backupImageView;
        tab.addView(backupImageView, LayoutHelper.createFrame(22, 22, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 5, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.updateColors();
        return tab;
    }

    public void updateUserAvatar(int currentAccount) {
        TLGen_User user = MessagesController.getInstance(currentAccount).getUser(UserConfig.getInstance(currentAccount).getClientUserId());
        AvatarDrawable avatarDrawable = new AvatarDrawable(user);
        backupImageView.setForUserOrChat(user, avatarDrawable);
    }

    public static GlassTabView createAttachTab(Context context, Theme.ResourcesProvider resourcesProvider) {
        GlassTabView tab = new GlassTabView(context);
        tab.resourcesProvider = resourcesProvider;
        tab.iconJumpsWithoutAnimation = true;
        tab.selfMeasure = true;
        tab.textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        tab.textView.setPadding(dp(8), 0, dp(8), 0);
        tab.checkPlayAnimation(false);
        tab.imageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    public static GlassTabView createAttachBotTab(Context context, Theme.ResourcesProvider resourcesProvider) {
        GlassTabView tab = new GlassTabView(context);
        tab.resourcesProvider = resourcesProvider;
        tab.selfMeasure = true;
        tab.textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        tab.textView.setPadding(dp(8), 0, dp(8), 0);
        tab.imageView.setVisibility(GONE);
        tab.checkPlayAnimation(false);
        tab.backupImageView = new BackupImageView(context);
        tab.addView(tab.backupImageView, LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        tab.colorDefault = Theme.getColor(Theme.key_glass_tabUnselected, resourcesProvider);
        tab.colorSelected = Theme.getColor(Theme.key_glass_tabSelected, resourcesProvider);
        tab.colorSelectedText = Theme.getColor(Theme.key_glass_tabSelectedText, resourcesProvider);
        tab.applyColors();
        return tab;
    }

    public BackupImageView getBackupImageView() {
        return backupImageView;
    }

    private boolean selfMeasure;
    private int additionalWidth;

    public void setAdditionalWidth(int additionalWidth) {
        this.additionalWidth = additionalWidth;
        this.selfMeasure = true;
    }

    public float measureAttachTabWidth() {
        final float textWidth = measureTextWidth();
        final float padding = lerp(dpf2(16), dp(8), MathUtils.clamp((textWidth - dp(40)) / dp(16), 0, 1));
        return Math.min(dp(84), (int) (textWidth + padding * 2));
    }

    public float attachScale = 1;
    public void setAttachScale(float scale) {
        textView.setScaleX(scale);
        textView.setScaleY(scale);
        imageView.setScaleX(scale);
        imageView.setScaleY(scale);
        if (backupImageView != null) {
            backupImageView.setScaleX(scale);
            backupImageView.setScaleY(scale);
        }
        attachScale = scale;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (selfMeasure) {
            final int width = (int) (measureAttachTabWidth()) + additionalWidth;
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec);
        } else {
            if (iosBar) {
                fitIosText(MeasureSpec.getSize(widthMeasureSpec));
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    @Override
    public float measureTextWidth() {
        if (iosBar) {
            return Math.max(dpf2(IOS_MIN_TEXT_WIDTH), defaultTextPaint.measureText(textView.getText().toString()));
        }
        return defaultTextPaint.measureText(textView.getText().toString());
    }

    private TextPaint scaledTextPaint;

    @Override
    public float measureTextWidth(float textSizeDp) {
        if (iosBar) {
            return measureTextWidth(); // one text size on iOS, whatever pass the bar tries
        }
        if (scaledTextPaint == null) {
            scaledTextPaint = new TextPaint(defaultTextPaint);
        }
        scaledTextPaint.setTextSize(dp(textSizeDp));
        return scaledTextPaint.measureText(textView.getText().toString());
    }

    @Override
    public void setTextSizeDp(float textSizeDp) {
        if (iosBar) {
            return;
        }
        final float px = dp(textSizeDp);
        if (textView.getTextSize() != px) {
            textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, textSizeDp);
            defaultTextPaint.setTextSize(px);
        }
    }

    private enum TabAnimationType {
        LOTTIE,
        STATIC
    }

    public enum TabAnimation {
        CONTACTS(R.raw.tab_contacts),
        NEWS(R.raw.tab_news),
        CALLS(R.raw.tab_calls),
        CHATS(R.raw.tab_chats),
        SETTINGS(R.raw.tab_settings),

        CHECKLIST(R.raw.tab_checklist, R.raw.tab_checklist_reverse),
        COLORS(R.raw.tab_colors, R.raw.tab_colors_reverse),
        FILES(R.raw.tab_files, R.raw.tab_files_reverse),
        GALLERY(R.raw.tab_gallery, R.raw.tab_gallery_reverse),
        GIFT(R.raw.tab_gift, R.raw.tab_gift_reverse),
        LOCATION(R.raw.tab_location, R.raw.tab_location_reverse),
        STICKER(R.raw.tab_sticker, R.raw.tab_sticker_reverse),
        EMOJI(R.raw.tab_emoji, R.raw.tab_emoji_reverse),
        MODELS(R.raw.tab_models, R.raw.tab_models_reverse),
        MUSIC(R.raw.tab_music, R.raw.tab_music_reverse),
        POLL(R.raw.tab_poll, R.raw.tab_poll_reverse),
        SYMBOLS(R.raw.tab_symbols, R.raw.tab_symbols_reverse),
        REPLIES(R.raw.tab_reply, R.raw.tab_reply_reverse),
        WALLET(R.raw.tab_wallet, R.raw.tab_wallet_reverse),
        LINK(TabAnimationType.STATIC, R.drawable.tabs_link_24),
        ARTICLE(R.raw.tab_article, R.raw.tab_article_reverse),
        GRAM(R.raw.gram, R.raw.gram_reverse),

        BOOSTS(R.raw.boosts, 25, 49),
        MONETIZATION(R.raw.monetize, 19, 45),
        STORIES_SAVED(R.raw.msg_stories_saved, 20, 40),
        STORIES_ARCHIVE(R.raw.msg_stories_archive);

        public final @RawRes int iconToFilled;
        public final @RawRes int iconToOutline;
        public final @DrawableRes int iconStatic;
        public final int endFrameMid, endFrameEnd;

        TabAnimation(int iconRes, int endFrameMid, int endFrameEnd) {
            this.iconToFilled = iconRes;
            this.iconToOutline = iconRes;
            this.endFrameMid = endFrameMid;
            this.endFrameEnd = endFrameEnd;
            this.iconStatic = -1;
        }

        TabAnimation(TabAnimationType type, int icon) {
            if (type == TabAnimationType.LOTTIE) {
                this.iconToFilled = icon;
                this.iconToOutline = icon;
                this.iconStatic = -1;
            } else {
                this.iconStatic = icon;
                this.iconToFilled = -1;
                this.iconToOutline = -1;
            }
            this.endFrameMid = -1;
            this.endFrameEnd = -1;
        }

        TabAnimation(int iconRes) {
            this.iconToFilled = iconRes;
            this.iconToOutline = iconRes;
            this.endFrameMid = -1;
            this.endFrameEnd = -1;
            this.iconStatic = -1;
        }

        TabAnimation(int iconToFilled, int iconToOutline) {
            this.iconToFilled = iconToFilled;
            this.iconToOutline = iconToOutline;
            this.endFrameMid = -1;
            this.endFrameEnd = -1;
            this.iconStatic = -1;
        }
    }

    public void setTabAnimation(TabAnimation animation) {
        tabAnimation = animation;
        tabAnimationBot = null;
        lastIconAnimationRaw = 0;
        lastBotIconId = 0;
        iconAtRest = false;
        imageView.clearAnimationDrawable();
        checkPlayAnimation(false);
    }

    public void setText(CharSequence text) {
        textView.setText(text);
    }


    private AvatarDrawable avatarDrawable;

    public void setAttachBot(TLGen_User user, TLGen_AttachMenuBot bot, int currentAccount) {
        if (user == null || bot == null) {
            return;
        }
        tabAnimation = null;
        tabAnimationBot = bot;
        lastIconAnimationRaw = 0;
        lastBotIconId = 0;
        textView.setText(bot.short_name);

        backupImageView.setRoundRadius(0);
        backupImageView.setSize(dp(24), dp(24));
        backupImageView.setLayoutParams(LayoutHelper.createFrame(24, 24, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 4, 0, 0));
        needUpdateBackupViewColor = true;
        checkPlayAnimation(false);
        applyColors();
        invalidate();
    }

    public void setAttachBotUser(TLGen_User user, int currentAccount) {
        if (user == null) {
            return;
        }
        tabAnimation = null;
        tabAnimationBot = null;
        lastIconAnimationRaw = 0;
        lastBotIconId = 0;

        textView.setText(ContactsController.formatName(user.first_name, user.last_name));
        if (avatarDrawable == null) {
            avatarDrawable = new AvatarDrawable();
        }
        avatarDrawable.setInfo(currentAccount, user);
        backupImageView.setForUserOrChat(user, avatarDrawable);
        backupImageView.setSize(-1, -1);
        backupImageView.setRoundRadius(dp(11.33f));
        backupImageView.setLayoutParams(LayoutHelper.createFrame(22, 22, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 5, 0, 0));
        backupImageView.setColorFilter(null);
        needUpdateBackupViewColor = false;
        invalidate();
    }

    public void onPreBind() {

    }
}