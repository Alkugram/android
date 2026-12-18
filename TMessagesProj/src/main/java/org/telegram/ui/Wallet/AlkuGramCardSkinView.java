package org.telegram.ui.Wallet;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;

import org.telegram.messenger.LiteMode;

import java.nio.charset.StandardCharsets;

/**
 * AlkuGram: draws a skin over the card face. The artwork breathes with MyTonWallet's liquid wave
 * (still for the Kurumi design and with Reduce Motion), a tilt sends a 0.9 s shine across the face,
 * and a conic highlight runs along the edge with the card's reflection. Sizes follow a 370-unit card;
 * the outline is the face's own (Android's card corners differ from iOS's 20 units).
 */
public final class AlkuGramCardSkinView extends View {

    private static final int MESH_COLUMNS = 1;

    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint legibilityPaint = new Paint();
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final Path edgePath = new Path();
    private final RectF edgeRect = new RectF();
    private final Rect artSource = new Rect();
    private final RectF artTarget = new RectF();
    private final Matrix sheenMatrix = new Matrix();
    private final Matrix edgeMatrix = new Matrix();
    private final LinearGradient sheenGradient;
    private SweepGradient edgeGradient;
    private float[] meshVertices;
    private int meshRows;

    private AlkuGramCardSkin skin = AlkuGramCardSkin.STANDARD;
    private Bitmap art;
    private boolean artOwned;
    private int edgeColor = 0x8cffffff;
    private boolean legibilityVisible;
    private String motionKey = "";
    private double motionSeed;

    private boolean running;
    private long lastFrameMillis;
    private double clock;
    private double motionTime;
    private double meshTime = -1;
    private double tiltX;
    private double tiltY;
    private double reflectionRotation;
    private double previousTiltX;
    private double tiltTravel;
    private float shinePosition = 1f;
    private float shineProgress;
    private float shineDirection = 1f;
    private boolean shineAnimating;
    private int requestId;

    public AlkuGramCardSkinView(Context context) {
        super(context);
        legibilityPaint.setColor(0x3d000000);
        sheenGradient = new LinearGradient(0, 0, 1, 1, new int[]{0x00ffffff, 0x00ffffff, 0x52ffffff, 0x00ffffff, 0x00ffffff}, new float[]{0f, 0.38f, 0.5f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        sheenPaint.setShader(sheenGradient);
        if (Build.VERSION.SDK_INT >= 29) {
            sheenPaint.setBlendMode(BlendMode.OVERLAY);
        } else if (Build.VERSION.SDK_INT >= 28) {
            sheenPaint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.OVERLAY));
        } else {
            sheenPaint.setAlpha(150);
        }
        edgePaint.setStyle(Paint.Style.STROKE);
        setVisibility(GONE);
    }

    /** The skin outline: the card face's own rounded rectangle, so no part of Telegram's face shows past it. */
    public static void skinOutline(Path path, float width, float height) {
        WalletCardGeometry.setFacePath(path, width, height);
    }

    /** Reduce Motion: animations off in the system, or Telegram's power saving. */
    public static boolean isReduceMotionEnabled(Context context) {
        if (LiteMode.isPowerSaverApplied()) {
            return true;
        }
        if (Build.VERSION.SDK_INT >= 26) {
            return !ValueAnimator.areAnimatorsEnabled();
        }
        try {
            return Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f;
        } catch (Exception e) {
            return false;
        }
    }

    public AlkuGramCardSkin getSkin() {
        return skin;
    }

    public boolean isShowingSkin() {
        return getVisibility() == VISIBLE;
    }

    /**
     * Shows {@code skin}. For a MyTonWallet card {@code nftArt} is its painted face; null loads the
     * selected card's face from {@link AlkuGramCardSkinStore} (a picker previewing another card passes
     * {@link AlkuGramMtwCardArtwork#image}).
     */
    public void setSkin(AlkuGramCardSkin skin, Bitmap nftArt) {
        final boolean changed = !skin.equals(this.skin);
        this.skin = skin;
        requestId++;
        switch (skin.kind) {
            case DESIGN: {
                final AlkuGramCardDesign design = AlkuGramCardDesign.with(skin.designId);
                if (design == null) {
                    hide();
                    return;
                }
                if (changed || art == null || !artOwned) {
                    releaseArt();
                    art = null;
                    rebuildDesignArt(design);
                }
                legibilityVisible = false;
                edgeColor = AlkuGramCardDesign.withAlpha(design.accent, 0.7f);
                motionKey = design.id;
                break;
            }
            case MTW_CARD: {
                releaseArt();
                art = nftArt;
                artOwned = false;
                if (nftArt == null) {
                    final int request = requestId;
                    AlkuGramCardSkinStore.getInstance().loadNftArt(bitmap -> {
                        if (request == requestId && bitmap != null) {
                            art = bitmap;
                            artOwned = false;
                            meshTime = -1;
                            invalidate();
                        }
                    });
                }
                legibilityVisible = false;
                edgeColor = mtwEdgeColor(skin.cardType);
                motionKey = skin.nftAddress == null ? "" : skin.nftAddress;
                break;
            }
            default:
                hide();
                return;
        }
        motionSeed = motionSeed(motionKey);
        meshTime = -1;
        setVisibility(VISIBLE);
        rebuildEdge();
        invalidate();
    }

    private void hide() {
        releaseArt();
        art = null;
        setVisibility(GONE);
    }

    private static int mtwEdgeColor(String cardType) {
        switch (cardType == null ? "" : cardType) {
            case "gold":
                return 0xffffd67a;
            case "platinum":
                return 0xffe8eef7;
            case "silver":
                return 0xfff5f5f5;
            case "black":
                return 0xff9aa3b2;
            case "radioactive":
                return 0xff5ce850;
            default:
                return 0x99ffffff;
        }
    }

    private void releaseArt() {
        if (art != null && artOwned) {
            art.recycle();
        }
        artOwned = false;
    }

    private void rebuildDesignArt(AlkuGramCardDesign design) {
        if (getWidth() > 0 && getHeight() > 0) {
            art = design.image(getContext(), getWidth(), getHeight());
            artOwned = art != null;
        }
    }

    private void rebuildEdge() {
        final int width = getWidth();
        final int height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        final float unit = width / 370f;
        final int clear = edgeColor & 0x00ffffff;
        edgeGradient = new SweepGradient(width / 2f, height / 2f, new int[]{clear, edgeColor, clear, clear, edgeColor, clear, clear}, new float[]{0f, 0.12f, 0.25f, 0.5f, 0.62f, 0.75f, 1f});
        edgePaint.setShader(edgeGradient);
        edgePaint.setStrokeWidth(1.5f * unit);
        WalletCardGeometry.setFacePath(edgePath, width - 1.5f * unit, height - 1.5f * unit);
        edgePath.offset(0.75f * unit, 0.75f * unit);
        skinOutline(outline, width, height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (skin.kind == AlkuGramCardSkin.Kind.DESIGN) {
            final AlkuGramCardDesign design = AlkuGramCardDesign.with(skin.designId);
            if (design != null) {
                releaseArt();
                art = null;
                rebuildDesignArt(design);
            }
        }
        meshRows = Math.min(180, Math.max(96, (int) Math.ceil(h / getResources().getDisplayMetrics().density)));
        meshVertices = new float[(MESH_COLUMNS + 1) * (meshRows + 1) * 2];
        meshTime = -1;
        rebuildEdge();
    }

    /** Card rotation in degrees, as the 2D card has it. */
    public void setCardRotation(float rotationX, float rotationY) {
        tiltX = Math.toRadians(rotationX);
        tiltY = Math.toRadians(rotationY);
        reflectionRotation = Math.toRadians(2f * rotationY - 1.25f * rotationX);
        invalidate();
    }

    /** Starts or stops the skin's clock (the card does this when it becomes visible or hidden). */
    public void setRunning(boolean running) {
        this.running = running;
        lastFrameMillis = 0;
    }

    /** Advances the wave and the shine by one frame; called from the card's frame loop. */
    public void advance() {
        if (getVisibility() != VISIBLE || !running) {
            return;
        }
        final long now = SystemClock.uptimeMillis();
        final double dt = lastFrameMillis == 0 ? 0 : Math.min(0.05, Math.max(0, (now - lastFrameMillis) / 1000.0));
        lastFrameMillis = now;
        clock += dt;
        motionTime = isReduceMotionEnabled(getContext()) ? 0 : clock * 1.55;
        final boolean still = skin.kind == AlkuGramCardSkin.Kind.DESIGN && "kurumi".equals(skin.designId);
        if (motionTime == 0 || art == null || still) {
            if (skin.kind == AlkuGramCardSkin.Kind.MTW_CARD && motionTime != 0) {
                advanceShine(dt);
            }
        } else {
            advanceShine(dt);
        }
        invalidate();
    }

    private void advanceShine(double dt) {
        final double delta = tiltX - previousTiltX;
        previousTiltX = tiltX;
        if (shineAnimating) {
            shineProgress += (float) (dt / 0.9);
            if (shineProgress >= 1f) {
                shinePosition = -shineDirection;
                shineAnimating = false;
                tiltTravel = 0;
            } else {
                shinePosition = shineDirection * (1f - 2f * smoothstep(shineProgress));
            }
            return;
        }
        tiltTravel += delta;
        if (Math.abs(tiltTravel) <= 0.12) {
            return;
        }
        shineDirection = tiltTravel > 0 ? 1f : -1f;
        shinePosition = shineDirection;
        shineProgress = 0f;
        shineAnimating = true;
        tiltTravel = 0;
    }

    private static float smoothstep(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    private static double motionSeed(String text) {
        int hash = 0x811c9dc5;
        for (byte b : text.getBytes(StandardCharsets.UTF_8)) {
            hash ^= b & 0xff;
            hash *= 16777619;
        }
        return ((hash & 0xffffffffL) % 65536) / 65536.0;
    }

    private boolean motionVisible() {
        final boolean still = skin.kind == AlkuGramCardSkin.Kind.DESIGN && "kurumi".equals(skin.designId);
        return motionTime != 0 && art != null && !still && meshVertices != null;
    }

    /** The liquid wave: art rows shift sideways and vertically, strongest mid-card, none at the edges. */
    private void updateMesh(float width, float height) {
        if (Math.abs(motionTime - meshTime) < 1.0 / 30.0) {
            return;
        }
        meshTime = motionTime;
        final double phase = motionSeed * 2.0 * Math.PI;
        final float amount = 15f * width / 400f;
        // The wave shifts each row by up to 2 * amount; the art is drawn that much larger so a shifted
        // row never uncovers its edge.
        final float overscan = amount * 2f + 1f;
        final float artWidth = width + overscan * 2f;
        final float artHeight = height + overscan * 2f;
        final double waveY = Math.sin(motionTime * 0.53 + 2.0 + phase) - Math.sin(2.0 + phase);
        int index = 0;
        for (int row = 0; row <= meshRows; row++) {
            final float baseY = -overscan + artHeight * row / meshRows;
            final double uvY = Math.max(0f, Math.min(1f, baseY / height));
            final double envelope = Math.sin(Math.PI * uvY);
            final double waveX = Math.sin(motionTime * 0.7 + uvY * 5.0 + phase) - Math.sin(uvY * 5.0 + phase);
            final float dx = (float) (waveX * envelope) * amount;
            final float dy = (float) (waveY * envelope) * amount;
            for (int column = 0; column <= MESH_COLUMNS; column++) {
                meshVertices[index++] = -overscan + artWidth * column / MESH_COLUMNS + dx;
                meshVertices[index++] = baseY + dy;
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final float width = getWidth();
        final float height = getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        final int save = canvas.save();
        canvas.clipPath(outline);
        final Bitmap bitmap = art;
        if (bitmap != null && !bitmap.isRecycled()) {
            // Aspect fill: the MyTonWallet face is 400 x 232, the card is a little taller.
            final float scale = Math.max(width / bitmap.getWidth(), height / bitmap.getHeight());
            final float sourceWidth = width / scale;
            final float sourceHeight = height / scale;
            artSource.set(Math.round((bitmap.getWidth() - sourceWidth) / 2f), Math.round((bitmap.getHeight() - sourceHeight) / 2f), Math.round((bitmap.getWidth() + sourceWidth) / 2f), Math.round((bitmap.getHeight() + sourceHeight) / 2f));
            artTarget.set(0, 0, width, height);
            canvas.drawBitmap(bitmap, artSource, artTarget, artPaint);
            if (motionVisible()) {
                updateMesh(width, height);
                canvas.drawBitmapMesh(bitmap, MESH_COLUMNS, meshRows, meshVertices, 0, null, 0, artPaint);
            }
        }
        if (legibilityVisible) {
            canvas.drawRect(0, 0, width, height, legibilityPaint);
        }

        final float travel = shineAnimating ? shinePosition : (float) (tiltY / 0.3);
        final float offsetX = travel * width * 0.7f;
        final float offsetY = (shineAnimating ? shinePosition * 0.35f : (float) (tiltX / 0.2)) * height * 0.6f;
        sheenMatrix.setScale(width * 2f, height * 2f);
        sheenMatrix.postTranslate(-width * 0.5f + offsetX, -height * 0.5f + offsetY);
        sheenGradient.setLocalMatrix(sheenMatrix);
        canvas.drawRect(0, 0, width, height, sheenPaint);

        if (edgeGradient != null) {
            final double angle = Math.toDegrees(Math.atan2(Math.sin(reflectionRotation) * height, Math.cos(reflectionRotation) * width));
            edgeMatrix.setRotate((float) angle, width / 2f, height / 2f);
            edgeGradient.setLocalMatrix(edgeMatrix);
            canvas.drawPath(edgePath, edgePaint);
        }
        canvas.restoreToCount(save);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        running = false;
    }
}
