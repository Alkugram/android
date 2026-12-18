package org.telegram.ui.Wallet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import android.util.SparseArray;
import android.view.Display;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;

import org.telegram.messenger.AlkuGramConfig;

import java.util.ArrayList;
import java.util.Random;

/**
 * AlkuGram (iOS {@code AlkuGramGramCoinsView.swift}): blue GRAM coins lying in the wallet card's plane, clipped to the
 * card. They run their own 2D physics: gravity is the device's gravity projected on the screen (so they roll where the
 * phone leans), they bounce off the card's edges and off each other and roll as they move. A pile for the balance
 * pours in when the card appears with a balance, an increase of the balance pours its own share, a decrease takes the
 * oldest coins away.
 *
 * The physics runs in card units, the card being {@link #CARD_UNIT_HEIGHT} high (as the iOS prototype), and is scaled
 * to pixels when drawn. Only the account's own card on the wallet screen shows coins ({@link #setAllowed}).
 */
public final class AlkuGramGramCoinsView extends View implements SensorEventListener {

    private static final double CARD_UNIT_HEIGHT = 4.12;
    private static final double RADIUS = 0.34;
    private static final int MAX_COINS = 24;
    private static final double GRAVITY_STRENGTH = 14.0;
    private static final double WALL_RESTITUTION = 0.35;
    private static final double COIN_RESTITUTION = 0.3;
    private static final double SPAWN_INTERVAL = 0.11;
    private static final double LEAN_STRENGTH = 2.2;
    private static final long APPEAR_MS = 150;
    private static final long DISAPPEAR_MS = 250;

    /** Coins for an amount of GRAM: the pile on open shows the balance, a deposit pours its own share. */
    static int coins(long nano) {
        final double a = nano / 1_000_000_000.0;
        if (a <= 0.0) return 0;
        if (a < 1.0) return 1;
        if (a < 5.0) return 3;
        if (a < 10.0) return 5;
        if (a < 50.0) return 8;
        if (a < 200.0) return 12;
        return 16;
    }

    /** The card appearance screen's switch; on by default, as on iOS. */
    public static boolean isSettingEnabled() {
        AlkuGramConfig.load();
        return AlkuGramConfig.walletGramCoins;
    }

    private static final class Coin {
        final int id;
        double x, y;
        double vx, vy;
        double roll;
        boolean removing;
        long appearedAt;
        long removedAt;

        Coin(int id) {
            this.id = id;
        }
    }

    private final ArrayList<Coin> coins = new ArrayList<>();
    private final Random random = new Random();
    private int pending;
    private int nextId;
    private double spawnTimer;
    private double time;
    private long lastFrameNanos;
    private double downX = 0, downY = 1;

    private double unitWidth = 370.0 / 220.0 * CARD_UNIT_HEIGHT;
    private double unitHeight = CARD_UNIT_HEIGHT;
    private float pixelsPerUnit = 1f;
    private float coinSide;
    private CoinArt art;

    private Long knownBalance;
    private boolean allowed;
    private boolean enabled;
    private boolean attached;
    private boolean running;
    private boolean listening;

    private final SensorManager sensorManager;
    private final Sensor gravitySensor;
    private boolean hasGravity;
    private double gravityX, gravityY;
    private double leanX, leanY;

    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF rect = new RectF();

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            step();
            if (running) postOnAnimation(this);
        }
    };

    public AlkuGramGramCoinsView(Context context) {
        super(context);
        setWillNotDraw(false);
        setVisibility(GONE);
        sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        Sensor sensor = sensorManager == null ? null : sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY);
        if (sensor == null && sensorManager != null) {
            sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        }
        gravitySensor = sensor;
    }

    /** iOS {@code alkuGramCoinsAllowed}: only the own card on the wallet screen carries coins. */
    public void setAllowed(boolean allowed) {
        if (this.allowed == allowed) return;
        this.allowed = allowed;
        updateEnabled();
    }

    /** Re-reads the setting (the appearance screen's switch or the AlkuGram settings). */
    public void updateEnabled() {
        final boolean value = allowed && isSettingEnabled();
        if (enabled == value) return;
        enabled = value;
        if (!enabled) {
            coins.clear();
            pending = 0;
            knownBalance = null;
        }
        setVisibility(enabled ? VISIBLE : GONE);
        updateRunning();
        invalidate();
    }

    /** How far the card leans from a drag on it, -1…1 per axis in screen axes: the coins roll that way. */
    public void setCardLean(float x, float y) {
        leanX = Math.max(-1f, Math.min(1f, x));
        leanY = Math.max(-1f, Math.min(1f, y));
    }

    /** The wallet's balance in nanoGRAM as the card shows it. */
    public void updateBalance(long balance) {
        if (!enabled) return;
        if (knownBalance == null) {
            knownBalance = balance;
            final int count = coins(balance);
            if (reduceMotion()) {
                addSettledPile(count);
            } else {
                pending = Math.max(0, count - liveCount());
            }
            updateRunning();
            return;
        }
        final long known = knownBalance;
        knownBalance = balance;
        if (balance > known) {
            pour(coins(balance - known));
        } else if (balance < known) {
            final int keep = coins(balance);
            pending = 0;
            int live = liveCount();
            for (int i = 0; i < coins.size() && live > keep; i++) {
                final Coin coin = coins.get(i);
                if (!coin.removing) {
                    remove(coin);
                    live--;
                }
            }
            updateRunning();
        }
    }

    private void pour(int count) {
        if (!enabled || count <= 0) return;
        if (reduceMotion()) {
            addSettledPile(count);
        } else {
            pending += count;
            updateRunning();
        }
    }

    private boolean reduceMotion() {
        return AlkuGramCardSkinView.isReduceMotionEnabled(getContext());
    }

    private int liveCount() {
        int count = 0;
        for (int i = 0; i < coins.size(); i++) {
            if (!coins.get(i).removing) count++;
        }
        return count;
    }

    // region lifecycle

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        updateRunning();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        updateRunning();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateRunning();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateRunning();
    }

    private void updateRunning() {
        final boolean shown = attached && enabled && isShown() && getWindowVisibility() == VISIBLE;
        final boolean listen = shown && !reduceMotion() && gravitySensor != null;
        if (listen != listening) {
            listening = listen;
            if (listen) {
                sensorManager.registerListener(this, gravitySensor, SensorManager.SENSOR_DELAY_GAME);
            } else {
                sensorManager.unregisterListener(this);
                hasGravity = false;
            }
        }
        final boolean run = shown && !reduceMotion() && (!coins.isEmpty() || pending > 0);
        if (run == running) return;
        running = run;
        removeCallbacks(frame);
        lastFrameNanos = 0;
        if (run) postOnAnimation(frame);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        // Device axes: x right, y up. The reaction to gravity points up, so the pull is its opposite; screen y is down.
        double x = -event.values[0] / SensorManager.GRAVITY_EARTH;
        double y = event.values[1] / SensorManager.GRAVITY_EARTH;
        final int rotation = displayRotation();
        double sx = x, sy = y;
        if (rotation == Surface.ROTATION_90) {
            sx = -y; sy = x;
        } else if (rotation == Surface.ROTATION_180) {
            sx = -x; sy = -y;
        } else if (rotation == Surface.ROTATION_270) {
            sx = y; sy = -x;
        }
        final double length = Math.hypot(sx, sy);
        if (length > 1.0) {
            sx /= length;
            sy /= length;
        }
        gravityX = sx;
        gravityY = sy;
        hasGravity = true;
    }

    private int displayRotation() {
        try {
            final WindowManager manager = (WindowManager) getContext().getSystemService(Context.WINDOW_SERVICE);
            final Display display = manager == null ? null : manager.getDefaultDisplay();
            return display == null ? Surface.ROTATION_0 : display.getRotation();
        } catch (Exception e) {
            return Surface.ROTATION_0;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    // endregion

    // region simulation

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 1 || h <= 1) return;
        unitHeight = CARD_UNIT_HEIGHT;
        unitWidth = CARD_UNIT_HEIGHT * w / (double) h;
        pixelsPerUnit = (float) (h / CARD_UNIT_HEIGHT);
        coinSide = (float) (2.0 * RADIUS * 1.04) * pixelsPerUnit;
        // iOS sizes the shadow for a 220-high card: scale it with this card's height in pixels.
        final float k = pixelsPerUnit / (float) (220.0 / CARD_UNIT_HEIGHT);
        art = CoinArt.get((int) Math.ceil(coinSide), Math.max(1f, k * 3f), k * 2f);
    }

    private double currentGravityX() {
        return (hasGravity ? gravityX : 0.0) + leanX * LEAN_STRENGTH;
    }

    private double currentGravityY() {
        // No motion data (Reduce Motion, no sensor): the coins lie at the bottom of the card.
        return (hasGravity ? gravityY : 0.8) + leanY * LEAN_STRENGTH;
    }

    private void step() {
        final long now = System.nanoTime();
        final double frameDuration = lastFrameNanos == 0 ? 1.0 / 60.0 : (now - lastFrameNanos) / 1e9;
        lastFrameNanos = now;
        final double dt = Math.min(Math.max(frameDuration, 1.0 / 120.0), 0.05);
        time += dt;
        spawnTimer += dt;
        final double gx = currentGravityX(), gy = currentGravityY();
        if (pending > 0 && spawnTimer >= SPAWN_INTERVAL) {
            spawnTimer = 0;
            pending--;
            spawn(gx, gy, true);
        }
        final double substep = Math.min(dt, 0.04) / 2.0;
        simulate(substep, gx, gy);
        simulate(substep, gx, gy);
        // Faded-out coins leave the list.
        final long uptime = SystemClock.uptimeMillis();
        for (int i = coins.size() - 1; i >= 0; i--) {
            final Coin coin = coins.get(i);
            if (coin.removing && uptime - coin.removedAt >= DISAPPEAR_MS) {
                coins.remove(i);
            }
        }
        invalidate();
        if (coins.isEmpty() && pending == 0) {
            updateRunning();
        }
    }

    private void simulate(double d, double gx, double gy) {
        final double r = RADIUS;
        final double highX = unitWidth - r, highY = unitHeight - r;
        final double ax = gx * GRAVITY_STRENGTH, ay = gy * GRAVITY_STRENGTH;
        final double damping = Math.max(0.0, 1.0 - 0.8 * d);
        final double gravityLength = Math.hypot(gx, gy);
        if (gravityLength > 0.05) {
            downX = gx / gravityLength;
            downY = gy / gravityLength;
        }
        for (int i = 0; i < coins.size(); i++) {
            final Coin coin = coins.get(i);
            if (coin.removing) continue;
            double vx = (coin.vx + ax * d) * damping;
            double vy = (coin.vy + ay * d) * damping;
            double x = coin.x + vx * d;
            double y = coin.y + vy * d;
            if (x < r || x > highX) {
                x = Math.min(Math.max(x, r), highX);
                vx = -vx * WALL_RESTITUTION;
            }
            if (y < r || y > highY) {
                y = Math.min(Math.max(y, r), highY);
                vy = -vy * WALL_RESTITUTION;
            }
            coin.x = x;
            coin.y = y;
            coin.vx = vx;
            coin.vy = vy;
            // Rolling on the surface that gravity presses it against.
            coin.roll += (vx * downY - vy * downX) / r * d;
        }
        // Pairwise: push overlapping coins apart and cancel the speed with which they approach each other.
        final double minDistance = 2.0 * r;
        for (int i = 0; i < coins.size(); i++) {
            final Coin a = coins.get(i);
            if (a.removing) continue;
            for (int j = i + 1; j < coins.size(); j++) {
                final Coin b = coins.get(j);
                if (b.removing) continue;
                double dx = a.x - b.x, dy = a.y - b.y;
                double distance = Math.hypot(dx, dy);
                if (distance >= minDistance) continue;
                if (distance < 0.0001) {
                    dx = ((a.id * 7919) % 13) - 6.0;
                    dy = 1.0;
                    distance = Math.hypot(dx, dy);
                }
                final double nx = dx / distance, ny = dy / distance;
                final double overlap = minDistance - distance;
                a.x += nx * overlap * 0.5;
                a.y += ny * overlap * 0.5;
                b.x -= nx * overlap * 0.5;
                b.y -= ny * overlap * 0.5;
                final double approach = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny;
                if (approach < 0.0) {
                    final double impulse = -(1.0 + COIN_RESTITUTION) * approach * 0.5;
                    a.vx += nx * impulse;
                    a.vy += ny * impulse;
                    b.vx -= nx * impulse;
                    b.vy -= ny * impulse;
                }
            }
        }
        for (int i = 0; i < coins.size(); i++) {
            final Coin coin = coins.get(i);
            if (coin.removing) continue;
            coin.x = Math.min(Math.max(coin.x, r), highX);
            coin.y = Math.min(Math.max(coin.y, r), highY);
        }
    }

    private void spawn(double gx, double gy, boolean animated) {
        final double r = RADIUS;
        final double length = Math.hypot(gx, gy);
        final double dx = length > 0.05 ? gx / length : downX;
        final double dy = length > 0.05 ? gy / length : downY;
        // From the edge opposite to gravity (the top of the card while the phone is held upright), across its width.
        final double sideX = -dy, sideY = dx;
        final double centerX = unitWidth * 0.5, centerY = unitHeight * 0.5;
        final double reach = Math.abs(sideX) * (unitWidth * 0.5 - r) + Math.abs(sideY) * (unitHeight * 0.5 - r);
        final double depth = Math.abs(dx) * (unitWidth * 0.5 - r) + Math.abs(dy) * (unitHeight * 0.5 - r);
        final double spread = (random.nextDouble() * 2.0 - 1.0) * reach;
        final Coin coin = new Coin(nextId++);
        coin.x = Math.min(Math.max(centerX - dx * depth + sideX * spread, r), unitWidth - r);
        coin.y = Math.min(Math.max(centerY - dy * depth + sideY * spread, r), unitHeight - r);
        final double sideSpeed = random.nextDouble() * 3.0 - 1.5;
        coin.vx = dx * 2.0 + sideX * sideSpeed;
        coin.vy = dy * 2.0 + sideY * sideSpeed;
        coin.roll = random.nextDouble() * 2.0 * Math.PI;
        coin.appearedAt = animated ? SystemClock.uptimeMillis() : 0;
        coins.add(coin);
        int live = liveCount();
        for (int i = 0; i < coins.size() && live > MAX_COINS; i++) {
            final Coin oldest = coins.get(i);
            if (!oldest.removing) {
                remove(oldest);
                live--;
            }
        }
    }

    /** Reduce Motion: the coins appear where they would have come to rest, and nothing moves afterwards. */
    private void addSettledPile(int count) {
        if (count <= 0) return;
        for (int c = 0; c < count; c++) {
            spawn(0, 1, false);
            for (int i = 0; i < 12; i++) simulate(1.0 / 120.0, 0, 1);
        }
        for (int i = 0; i < 360; i++) simulate(1.0 / 120.0, 0, 1);
        for (int i = 0; i < coins.size(); i++) {
            coins.get(i).vx = 0;
            coins.get(i).vy = 0;
        }
        // Without the frame loop, removed coins leave at once.
        for (int i = coins.size() - 1; i >= 0; i--) {
            if (coins.get(i).removing) coins.remove(i);
        }
        invalidate();
    }

    private void remove(Coin coin) {
        if (coin.removing) return;
        coin.removing = true;
        coin.removedAt = SystemClock.uptimeMillis();
        if (!running) coins.remove(coin);
    }

    // endregion

    // region drawing

    @Override
    protected void onDraw(Canvas canvas) {
        if (!enabled || coins.isEmpty() || art == null) return;
        final long uptime = SystemClock.uptimeMillis();
        final float side = coinSide;
        final float half = side / 2f;
        final boolean still = reduceMotion();
        for (int i = 0; i < coins.size(); i++) {
            final Coin coin = coins.get(i);
            float alpha = 1f;
            if (coin.removing) {
                alpha = 1f - Math.min(1f, (uptime - coin.removedAt) / (float) DISAPPEAR_MS);
            } else if (coin.appearedAt != 0) {
                alpha = Math.min(1f, (uptime - coin.appearedAt) / (float) APPEAR_MS);
            }
            if (alpha <= 0f) continue;
            final float cx = (float) coin.x * pixelsPerUnit;
            final float cy = (float) coin.y * pixelsPerUnit;
            // A slow idle turn around the vertical axis (±22°): the face narrows and the darker edge slides out
            // from under it, so the coin reads as a thick disc.
            final double angle = still ? 0 : Math.sin(time * 0.8 + coin.id * 1.7) * Math.toRadians(22);
            final float squeeze = (float) Math.cos(angle);
            bitmapPaint.setAlpha((int) (255 * alpha));

            rect.set(cx - art.shadowPad - half, cy - art.shadowPad - half + art.shadowOffset, cx + half + art.shadowPad, cy + half + art.shadowPad + art.shadowOffset);
            canvas.drawBitmap(art.shadow, null, rect, bitmapPaint);

            final int save = canvas.save();
            canvas.translate(cx, cy);
            canvas.scale(squeeze, 1f);
            final float edgeX = (float) Math.sin(angle) * side * 0.09f;
            rect.set(edgeX - half, side * 0.05f - half, edgeX + half, side * 0.05f + half);
            canvas.drawBitmap(art.edge, null, rect, bitmapPaint);
            rect.set(-half, -half, half, half);
            canvas.drawBitmap(art.face, null, rect, bitmapPaint);
            canvas.rotate((float) Math.toDegrees(coin.roll));
            canvas.drawBitmap(art.mark, null, rect, bitmapPaint);
            canvas.restoreToCount(save);
        }
        bitmapPaint.setAlpha(255);
    }

    /**
     * The coin's images, drawn in 0…100 SVG-style coordinates: the darker edge disc (offset under the face to fake
     * thickness), the domed face with its rim and highlight (stays upright), the white gem with the sparkle (turns as
     * the coin rolls), and the soft shadow under it.
     */
    private static final class CoinArt {
        private static final SparseArray<CoinArt> cache = new SparseArray<>();

        Bitmap edge, face, mark, shadow;
        float shadowPad, shadowOffset;

        static synchronized CoinArt get(int pixelSide, float shadowRadius, float shadowOffset) {
            pixelSide = Math.max(4, pixelSide);
            final int key = pixelSide * 1000 + Math.round(shadowRadius * 10);
            CoinArt art = cache.get(key);
            if (art == null) {
                art = new CoinArt();
                final float s = pixelSide / 100f;
                art.edge = render(pixelSide, (c, p) -> linear(c, p, circle(49, s), new int[]{0xff2f7fd6, 0xff0b3f86}, null, 0, 0, 100 * s, 100 * s));
                art.face = render(pixelSide, (c, p) -> drawFace(c, p, s));
                final float pixelScale = pixelSide / 192f;
                art.mark = render(pixelSide, (c, p) -> drawMark(c, p, s, pixelScale));
                art.shadowPad = shadowRadius * 2f;
                final int shadowSide = (int) Math.ceil(pixelSide + art.shadowPad * 2);
                art.shadow = Bitmap.createBitmap(shadowSide, shadowSide, Bitmap.Config.ARGB_8888);
                final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
                paint.setColor(0x5906264f); // 0x06264f at 0.35
                paint.setMaskFilter(new BlurMaskFilter(Math.max(0.5f, shadowRadius), BlurMaskFilter.Blur.NORMAL));
                final float inset = pixelSide * 0.02f;
                new Canvas(art.shadow).drawOval(art.shadowPad + inset, art.shadowPad + inset, art.shadowPad + pixelSide - inset, art.shadowPad + pixelSide - inset, paint);
                cache.put(key, art);
            }
            art.shadowOffset = shadowOffset;
            return art;
        }

        interface Drawer {
            void draw(Canvas canvas, Paint paint);
        }

        private static Bitmap render(int side, Drawer drawer) {
            final Bitmap bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            drawer.draw(new Canvas(bitmap), paint);
            return bitmap;
        }

        private static Path circle(float r, float s) {
            final Path path = new Path();
            path.addCircle(50 * s, 50 * s, r * s, Path.Direction.CW);
            return path;
        }

        private static void linear(Canvas canvas, Paint paint, Path clip, int[] colors, float[] positions, float x0, float y0, float x1, float y1) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new LinearGradient(x0, y0, x1, y1, colors, positions, Shader.TileMode.CLAMP));
            canvas.drawPath(clip, paint);
            paint.setShader(null);
        }

        private static void radial(Canvas canvas, Paint paint, Path clip, int[] colors, float[] positions, float cx, float cy, float radius) {
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, radius, colors, positions, Shader.TileMode.CLAMP));
            canvas.drawPath(clip, paint);
            paint.setShader(null);
        }

        private static void drawFace(Canvas canvas, Paint paint, float s) {
            linear(canvas, paint, circle(49, s), new int[]{0xffa8dcff, 0xff4aa6f5, 0xff0f55ad}, new float[]{0f, 0.5f, 1f}, 50 * s, 0, 50 * s, 100 * s);
            radial(canvas, paint, circle(43, s), new int[]{0xff6fc6ff, 0xff2b8ff0, 0xff1663c4}, new float[]{0f, 0.55f, 1f}, 38 * s, 32 * s, 70 * s);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * s);
            paint.setColor(0x38ffffff); // white at 0.22
            canvas.drawCircle(50 * s, 50 * s, 39.5f * s, paint);
            paint.setStyle(Paint.Style.FILL);
            // The highlight fades out inside the face; the radial gradient is transparent past its radius.
            final Path clip = circle(43, s);
            canvas.save();
            canvas.clipPath(clip);
            paint.setShader(new RadialGradient(32 * s, 24 * s, 34 * s, 0x80ffffff, 0x00ffffff, Shader.TileMode.CLAMP));
            canvas.drawPath(clip, paint);
            paint.setShader(null);
            canvas.restore();
        }

        private static void drawMark(Canvas canvas, Paint paint, float s, float pixelScale) {
            final Path gem = new Path();
            gem.moveTo(38 * s, 30 * s);
            gem.lineTo(62 * s, 30 * s);
            gem.quadTo(65 * s, 30 * s, 67 * s, 32 * s);
            gem.lineTo(75 * s, 40 * s);
            gem.quadTo(77 * s, 43 * s, 75 * s, 46 * s);
            gem.lineTo(52.5f * s, 74 * s);
            gem.quadTo(50 * s, 77 * s, 47.5f * s, 74 * s);
            gem.lineTo(25 * s, 46 * s);
            gem.quadTo(23 * s, 43 * s, 25 * s, 40 * s);
            gem.lineTo(33 * s, 32 * s);
            gem.quadTo(35 * s, 30 * s, 38 * s, 30 * s);
            gem.close();
            // Shadow offset and blur are in pixels; the prototype drew at 192 px.
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xffffffff);
            paint.setShadowLayer(Math.max(0.5f, 2f * pixelScale), 0, 1.2f * pixelScale, 0x7306315f);
            canvas.drawPath(gem, paint);
            paint.clearShadowLayer();
            final Path star = new Path();
            star.moveTo(59 * s, 37 * s);
            star.quadTo(60.5f * s, 44.5f * s, 68 * s, 46 * s);
            star.quadTo(60.5f * s, 47.5f * s, 59 * s, 55 * s);
            star.quadTo(57.5f * s, 47.5f * s, 50 * s, 46 * s);
            star.quadTo(57.5f * s, 44.5f * s, 59 * s, 37 * s);
            star.close();
            paint.setColor(0xff2b8ff0);
            canvas.drawPath(star, paint);
        }
    }

    // endregion
}
