/*
 * AlkuGram "Дизайн iOS": the right side of the chat list header, as NavigationBarComponent lays it out: the menu items
 * in one glass capsule, the "compose" button in a circle of its own in the accent colour.
 */

package org.telegram.ui.AlkuGram;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.graphics.PathParser;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.Theme;

public class AlkuGramHeaderButtons {

    /** A button of the bar is 44pt wide and high (NavigationButtonComponent). */
    public static final int BUTTON = 44;
    /** Between the capsule and the circle (navigationBarInterSectionSpacing). */
    public static final int GAP = 12;

    // Telegram-iOS "Chat List/ComposeIcon" and "Chat List/AddStoryIcon", converted from the 30x30 PDFs.
    private static final String COMPOSE =
        "M18.5,6.335C18.867,6.335 19.165,6.633 19.165,7C19.165,7.367 18.867,7.665 18.5,7.665L9,7.665C8.263,7.665 7.665,8.263 7.665,9L7.665,21C7.665,2"
        + "1.737 8.263,22.335 9,22.335L21,22.335C21.737,22.335 22.335,21.737 22.335,21L22.335,11.5C22.335,11.133 22.633,10.835 23,10.835C23.367,10.835 "
        + "23.665,11.133 23.665,11.5L23.665,21C23.665,22.472 22.472,23.665 21,23.665L9,23.665C7.528,23.665 6.335,22.472 6.335,21L6.335,9C6.335,7.528 7."
        + "528,6.335 9,6.335L18.5,6.335ZM23.559,5.574L23.611,5.611L24.389,6.389C24.451,6.451 24.464,6.545 24.426,6.62L24.389,6.672L14.53,16.53C14.361,1"
        + "6.7 13.821,16.973 12.91,17.351C12.861,17.371 12.806,17.371 12.757,17.351C12.672,17.316 12.624,17.229 12.635,17.142L12.649,17.09C12.998,16.24"
        + "9 13.257,15.724 13.429,15.515L13.47,15.47L23.328,5.611C23.391,5.549 23.484,5.536 23.559,5.574L23.559,5.574ZM25.53,4.47C25.797,4.736 25.821,5"
        + ".153 25.603,5.446L25.53,5.53L25.142,5.919C25.08,5.981 24.986,5.994 24.911,5.956L24.859,5.919L24.08,5.143C24.017,5.08 24.005,4.986 24.042,4.9"
        + "11L24.08,4.86L24.47,4.47C24.763,4.177 25.237,4.177 25.53,4.47Z";
    private static final String STORY =
        "M14.785,6.668C14.856,6.666 14.928,6.665 15,6.665C15.37,6.665 15.733,6.689 16.089,6.735C16.454,6.783 16.787,6.526 16.835,6.162C16.882,5.798 1"
        + "6.626,5.464 16.261,5.417C15.848,5.363 15.427,5.335 15,5.335C12.414,5.335 10.066,6.35 8.332,8.004C8.205,8.125 8.081,8.249 7.961,8.377C6.333,1"
        + "0.107 5.335,12.437 5.335,15C5.335,17.502 6.286,19.782 7.846,21.498C8.138,21.82 8.452,22.123 8.786,22.403C10.377,23.74 12.406,24.573 14.626,2"
        + "4.658C14.75,24.663 14.875,24.665 15,24.665C15.427,24.665 15.848,24.637 16.261,24.583C16.626,24.536 16.882,24.202 16.835,23.838C16.787,23.474"
        + " 16.454,23.217 16.089,23.264C15.733,23.311 15.37,23.335 15,23.335C14.865,23.335 14.731,23.332 14.598,23.325C12.598,23.23 10.783,22.431 9.396"
        + ",21.17C9.174,20.968 8.962,20.754 8.763,20.53C7.502,19.108 6.719,17.252 6.668,15.215C6.666,15.144 6.665,15.072 6.665,15C6.665,14.907 6.666,14"
        + ".815 6.669,14.722C6.739,12.602 7.6,10.683 8.967,9.249C9.071,9.139 9.179,9.032 9.29,8.928C10.733,7.57 12.66,6.722 14.785,6.668ZM20.884,7.332C"
        + "20.593,7.108 20.176,7.163 19.952,7.454C19.728,7.745 19.783,8.163 20.074,8.387C20.651,8.831 21.169,9.348 21.613,9.926C21.837,10.217 22.255,10"
        + ".272 22.546,10.048C22.837,9.824 22.892,9.407 22.668,9.116C22.154,8.446 21.554,7.846 20.884,7.332ZM24.583,13.738C24.536,13.374 24.202,13.118 "
        + "23.838,13.165C23.474,13.213 23.217,13.546 23.264,13.91C23.311,14.267 23.335,14.63 23.335,15C23.335,15.37 23.311,15.733 23.264,16.089C23.217,"
        + "16.454 23.474,16.787 23.838,16.835C24.202,16.882 24.536,16.626 24.583,16.261C24.637,15.848 24.665,15.427 24.665,15C24.665,14.573 24.637,14.1"
        + "52 24.583,13.738ZM22.668,20.884C22.892,20.593 22.837,20.176 22.546,19.952C22.255,19.728 21.837,19.783 21.613,20.074C21.169,20.651 20.651,21."
        + "169 20.074,21.613C19.783,21.837 19.728,22.255 19.952,22.546C20.176,22.837 20.593,22.892 20.884,22.668C21.554,22.154 22.154,21.554 22.668,20."
        + "884ZM15,10.335C15.367,10.335 15.665,10.633 15.665,11L15.665,14.335L19,14.335C19.367,14.335 19.665,14.633 19.665,15C19.665,15.367 19.367,15.6"
        + "65 19,15.665L15.665,15.665L15.665,19C15.665,19.367 15.367,19.665 15,19.665C14.633,19.665 14.335,19.367 14.335,19L14.335,15.665L11,15.665C10."
        + "633,15.665 10.335,15.367 10.335,15C10.335,14.633 10.633,14.335 11,14.335L14.335,14.335L14.335,11C14.335,10.633 14.633,10.335 15,10.335Z";

    /** The capsule behind every visible item of the menu but the compose one; the menu's background. */
    public static class Capsule extends Drawable {
        private final ViewGroup menu;
        private final View compose;
        private final AlkuGramGlassDrawable glass = new AlkuGramGlassDrawable();

        public Capsule(ViewGroup menu, View compose) {
            this.menu = menu;
            this.compose = compose;
            glass.setCallback(menu);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE;
            float alpha = 0;
            for (int i = 0, count = menu.getChildCount(); i < count; i++) {
                final View child = menu.getChildAt(i);
                if (child == compose || !(child instanceof ActionBarMenuItem) || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                left = Math.min(left, child.getLeft());
                right = Math.max(right, child.getRight());
                alpha = Math.max(alpha, child.getAlpha());
            }
            if (right <= left || alpha <= 0) {
                return;
            }
            final Rect b = getBounds();
            final int height = Math.min(dp(BUTTON), b.height() - dp(12));
            final int top = b.centerY() - height / 2;
            glass.setBounds(left, top, right, top + height);
            if (alpha < 1) {
                // The glass sets its own colours in draw(), so it can only fade as a layer.
                final int save = canvas.saveLayerAlpha(b.left, b.top, b.right, b.bottom, (int) (0xFF * alpha));
                glass.draw(canvas);
                canvas.restoreToCount(save);
            } else {
                glass.draw(canvas);
            }
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** The add-story glyph (tinted by the menu), or the compose glyph on its accent circle (colours of its own). */
    public static class Icon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path;
        private final boolean circle;
        private int alpha = 0xFF;

        public static Icon addStory() {
            final Icon icon = new Icon(STORY, false);
            icon.path.setFillType(Path.FillType.EVEN_ODD);
            return icon;
        }

        public static Icon compose() {
            return new Icon(COMPOSE, true);
        }

        private Icon(String data, boolean circle) {
            this.path = PathParser.createPathFromPathData(data);
            this.circle = circle;
            paint.setColor(Color.WHITE);
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            final Rect b = getBounds();
            if (circle) {
                // Swift: itemCheckColors.fillColor / foregroundColor; the glyph is black on a light accent in dark themes.
                final int fill = Theme.getColor(Theme.key_featuredStickers_addButton);
                paint.setColor(fill);
                paint.setAlpha(alpha);
                final float r = Math.min(b.width(), Math.min(dp(BUTTON), menuHeight() - dp(12))) / 2f;
                canvas.drawCircle(b.exactCenterX(), b.exactCenterY(), r, paint);
                final float lightness = (0.2126f * Color.red(fill) + 0.7152f * Color.green(fill) + 0.0722f * Color.blue(fill)) / 255f;
                paint.setColor(Theme.isCurrentThemeDark() && lightness > 0.7f ? Color.BLACK : Color.WHITE);
            }
            paint.setAlpha(alpha);
            canvas.save();
            canvas.translate(b.exactCenterX(), b.exactCenterY());
            canvas.scale(AndroidUtilities.density, AndroidUtilities.density);
            canvas.translate(-15, -15);
            canvas.drawPath(path, paint);
            canvas.restore();
        }

        private static int menuHeight() {
            return org.telegram.ui.ActionBar.ActionBar.getCurrentActionBarHeight();
        }

        @Override
        public int getIntrinsicWidth() {
            return dp(circle ? BUTTON : 30);
        }

        @Override
        public int getIntrinsicHeight() {
            return dp(circle ? BUTTON : 30);
        }

        @Override
        public void setAlpha(int alpha) {
            this.alpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            if (!circle) {
                paint.setColorFilter(colorFilter);
                invalidateSelf();
            }
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
