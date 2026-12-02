package com.exteragram.messenger.arni;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.exteragram.messenger.badges.BadgesController;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.ActionBar.SimpleTextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ARNiProfileEffects {

    private static final ExecutorService mediaExecutor = Executors.newCachedThreadPool();
    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final ConcurrentHashMap<Long, Long> lastFetchTime = new ConcurrentHashMap<>();
    private static final long CACHE_TTL_MS = 120_000L; // автообновление раз в 2 минуты

    private static final int[] RAINBOW_COLORS = {
            0xFFFF3B30, 0xFFFF9500, 0xFFFFCC00, 0xFF34C759, 0xFF007AFF, 0xFFAF52DE
    };
    private static final WeakHashMap<SimpleTextView, ValueAnimator> nameAnimators = new WeakHashMap<>();

    private static boolean shouldFetch(long id) {
        if (id == 0) return false;
        long now = System.currentTimeMillis();
        Long last = lastFetchTime.get(id);
        if (last != null && now - last < CACHE_TTL_MS) {
            return false;
        }
        lastFetchTime.put(id, now);
        return true;
    }

    /**
     * Мгновенно сбрасывает таймер кэша и перерисовывает UI (вызывать при изменениях в ARNiCustomizationActivity).
     */
    public static void forceRefresh() {
        lastFetchTime.clear();
        mainHandler.post(() -> {
            BadgesController.INSTANCE.notifyBadgesChanged();
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.mainUserInfoChanged);
        });
    }

    /**
     * Контейнер для шапки профиля/канала/группы:
     * фото-баннер / видео-баннер / анимированный градиент + частицы.
     */
    public static class BannerOverlayView extends FrameLayout {
        private ImageView photoView;
        private TextureView videoView;
        private MediaPlayer mediaPlayer;
        private Surface videoSurface;
        private ParticlesView particlesView;
        private long boundTargetId = 0;
        private String lastAppliedKey = null;

        public BannerOverlayView(Context context) {
            super(context);
            setClickable(false);
            setFocusable(false);
        }

        public void bindUser(long targetId) {
            if (targetId == 0) return;
            boundTargetId = targetId;
            applyCached(targetId);

            if (shouldFetch(targetId)) {
                ARNiManager.fetchUsersCosmetics(Collections.singletonList(targetId), () ->
                        mainHandler.post(() -> {
                            if (boundTargetId == targetId) {
                                applyCached(targetId);
                            }
                        })
                );
            }
        }

        private void applyCached(long targetId) {
            String videoUrl = ARNiManager.getEquippedValue(targetId, "banner_video");
            String photoUrl = ARNiManager.getEquippedValue(targetId, "banner_photo");
            String bannerGrad = ARNiManager.getEquippedValue(targetId, "banner_gradient");
            String particles = ARNiManager.getEquippedValue(targetId, "profile_particles");

            String currentKey = (videoUrl != null ? videoUrl : "") + "|" +
                    (photoUrl != null ? photoUrl : "") + "|" +
                    (bannerGrad != null ? bannerGrad : "") + "|" +
                    (particles != null ? particles : "");

            if (currentKey.equals(lastAppliedKey)) {
                return;
            }
            lastAppliedKey = currentKey;

            releaseVideo();
            removeAllViews();

            boolean hasBanner = false;
            if (videoUrl != null && !videoUrl.isEmpty()) {
                setupVideoBanner(videoUrl);
                hasBanner = true;
            } else if (photoUrl != null && !photoUrl.isEmpty()) {
                setupPhotoBanner(photoUrl);
                hasBanner = true;
            } else if (bannerGrad != null && !bannerGrad.isEmpty()) {
                int[] colors = parseColors(bannerGrad);
                if (colors != null && colors.length >= 2) {
                    addView(new AnimatedGradientView(getContext(), colors),
                            new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                    hasBanner = true;
                }
            }

            if (hasBanner) {
                View scrim = new View(getContext());
                scrim.setBackgroundColor(0x33000000);
                addView(scrim, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }

            if (particles != null && !particles.isEmpty()) {
                particlesView = new ParticlesView(getContext(), particles);
                addView(particlesView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            }
        }

        private void setupPhotoBanner(String urlStr) {
            photoView = new ImageView(getContext());
            photoView.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(photoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            downloadToCache(urlStr, ".img", file -> {
                if (file == null || photoView == null) return;
                Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (bmp != null) {
                    mainHandler.post(() -> {
                        if (photoView != null) photoView.setImageBitmap(bmp);
                    });
                } else {
                    file.delete();
                }
            });
        }

        private void setupVideoBanner(String urlStr) {
            videoView = new TextureView(getContext());
            addView(videoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            downloadToCache(urlStr, ".mp4", file -> {
                if (file == null) return;
                mainHandler.post(() -> startVideoOnTexture(file));
            });
        }

        private void startVideoOnTexture(File videoFile) {
            if (videoView == null) return;
            TextureView.SurfaceTextureListener listener = new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
                    playFile(videoFile, new Surface(surface));
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {}

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
                    releaseVideo();
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
            };

            videoView.setSurfaceTextureListener(listener);
            if (videoView.isAvailable() && videoView.getSurfaceTexture() != null) {
                playFile(videoFile, new Surface(videoView.getSurfaceTexture()));
            }
        }

        private void playFile(File videoFile, Surface surface) {
            releaseVideo();
            videoSurface = surface;
            try (FileInputStream fis = new FileInputStream(videoFile)) {
                mediaPlayer = new MediaPlayer();
                mediaPlayer.setDataSource(fis.getFD());
                mediaPlayer.setSurface(videoSurface);
                mediaPlayer.setLooping(true);
                mediaPlayer.setVolume(0f, 0f);
                mediaPlayer.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
                mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                    videoFile.delete();
                    return true;
                });
                mediaPlayer.setOnPreparedListener(MediaPlayer::start);
                mediaPlayer.prepareAsync();
            } catch (Exception ignored) {
                videoFile.delete();
            }
        }

        public void releaseVideo() {
            if (mediaPlayer != null) {
                try {
                    mediaPlayer.stop();
                    mediaPlayer.release();
                } catch (Exception ignored) {}
                mediaPlayer = null;
            }
            if (videoSurface != null) {
                try {
                    videoSurface.release();
                } catch (Exception ignored) {}
                videoSurface = null;
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            releaseVideo();
        }
    }

    /**
     * Градиент + свечение (name_glow) для SimpleTextView (профиль, шапка чата/канала).
     */
    public static void applyNameGradient(SimpleTextView nameView, long dialogId) {
        if (nameView == null || dialogId == 0) return;

        if (shouldFetch(dialogId)) {
            ARNiManager.fetchUsersCosmetics(Collections.singletonList(dialogId), () ->
                    mainHandler.post(() -> applyNameGradient(nameView, dialogId))
            );
        }

        String gradVal = ARNiManager.getEquippedValue(dialogId, "name_gradient");
        String glowVal = ARNiManager.getEquippedValue(dialogId, "name_glow");

        ValueAnimator oldAnim = nameAnimators.remove(nameView);
        if (oldAnim != null) {
            oldAnim.cancel();
        }

        int[] colors = isValidGradient(gradVal) ? parseColors(gradVal) : null;
        if (colors != null && colors.length >= 2) {
            float width = Math.max(nameView.getTextWidth(), AndroidUtilities.dp(120));
            LinearGradient shader = new LinearGradient(0, 0, width, 0, colors, null, Shader.TileMode.MIRROR);
            Matrix matrix = new Matrix();
            nameView.getPaint().setShader(shader);

            ValueAnimator anim = ValueAnimator.ofFloat(0f, width * 2f);
            anim.setDuration(2600);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(a -> {
                if (!nameView.isAttachedToWindow()) {
                    a.cancel();
                    return;
                }
                matrix.setTranslate((float) a.getAnimatedValue(), 0f);
                shader.setLocalMatrix(matrix);
                nameView.invalidate();
            });
            anim.start();
            nameAnimators.put(nameView, anim);
        } else {
            nameView.getPaint().setShader(null);
        }

        if (glowVal != null && !glowVal.trim().isEmpty()) {
            try {
                int glowColor = Color.parseColor(glowVal.trim());
                nameView.getPaint().setShadowLayer(AndroidUtilities.dp(6), 0, 0, glowColor);
            } catch (Exception e) {
                nameView.getPaint().clearShadowLayer();
            }
        } else {
            nameView.getPaint().clearShadowLayer();
        }
        nameView.invalidate();
    }

    /**
     * Градиент + свечение для Paint (список чатов DialogCell, имена в сообщениях).
     */
    public static boolean applyPaintGradient(Paint paint, long dialogId, float width) {
        if (paint == null || dialogId == 0) return false;

        paint.clearShadowLayer();

        if (shouldFetch(dialogId)) {
            ARNiManager.fetchUsersCosmetics(Collections.singletonList(dialogId), () ->
                    mainHandler.post(BadgesController.INSTANCE::notifyBadgesChanged)
            );
        }

        String value = ARNiManager.getEquippedValue(dialogId, "name_gradient");
        String glowVal = ARNiManager.getEquippedValue(dialogId, "name_glow");

        boolean applied = false;
        if (isValidGradient(value)) {
            Shader shader = createGradientShader(value, Math.max(width, AndroidUtilities.dp(80)));
            if (shader != null) {
                paint.setShader(shader);
                applied = true;
            }
        }
        if (glowVal != null && !glowVal.trim().isEmpty()) {
            try {
                paint.setShadowLayer(AndroidUtilities.dp(5), 0, 0, Color.parseColor(glowVal.trim()));
                applied = true;
            } catch (Exception ignored) {}
        }
        return applied;
    }

    /**
     * Рисует цветную или градиентную рамку вокруг пузыря сообщения (msg_border).
     */
    public static void drawMessageBorder(Canvas canvas, RectF rect, float radius, long senderId) {
        if (canvas == null || rect == null || senderId == 0) return;

        if (shouldFetch(senderId)) {
            ARNiManager.fetchUsersCosmetics(Collections.singletonList(senderId), () ->
                    mainHandler.post(BadgesController.INSTANCE::notifyBadgesChanged)
            );
        }

        String raw = ARNiManager.getEquippedValue(senderId, "msg_border");
        if (raw == null || raw.trim().isEmpty()) return;

        int[] colors = parseColors(raw);
        if (colors == null || colors.length == 0) return;

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(AndroidUtilities.dp(2.2f));
        if (colors.length >= 2) {
            p.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom, colors, null, Shader.TileMode.CLAMP));
        } else {
            p.setColor(colors[0]);
        }
        canvas.drawRoundRect(rect, radius, radius, p);
    }

    private static boolean isValidGradient(String value) {
        if (value == null) return false;
        String v = value.trim();
        return v.equalsIgnoreCase("rainbow") || v.contains(",");
    }

    private static int[] parseColors(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.isEmpty()) return null;
        if (trimmed.equalsIgnoreCase("rainbow")) {
            return RAINBOW_COLORS;
        }
        try {
            String[] parts = trimmed.split(",");
            ArrayList<Integer> list = new ArrayList<>();
            for (String p : parts) {
                String c = p.trim();
                if (!c.isEmpty()) list.add(Color.parseColor(c));
            }
            if (list.isEmpty()) return null;
            int[] res = new int[list.size()];
            for (int i = 0; i < list.size(); i++) res[i] = list.get(i);
            return res;
        } catch (Exception e) {
            return null;
        }
    }

    private static Shader createGradientShader(String value, float width) {
        int[] colors = parseColors(value);
        if (colors == null || colors.length < 2) return null;
        return new LinearGradient(0, 0, width, 0, colors, null, Shader.TileMode.CLAMP);
    }

    /**
     * Рамка аватара (avatar_frame): поддерживает цвет, градиент, rainbow и свечение.
     */
    public static void applyAvatarFrame(View avatarContainer, long userId) {
        if (avatarContainer == null || userId == 0) return;
        String raw = ARNiManager.getEquippedValue(userId, "avatar_frame");
        if (raw == null || raw.trim().isEmpty()) {
            avatarContainer.setForeground(null);
            return;
        }

        int[] strokeColors = null;
        int glowColor = 0;
        String[] segments = raw.split("\\|");
        for (String seg : segments) {
            String s = seg.trim();
            if (s.toLowerCase().startsWith("glow:")) {
                try {
                    glowColor = Color.parseColor(s.substring(5).trim());
                } catch (Exception ignored) {}
            } else {
                int[] parsed = parseColors(s);
                if (parsed != null) strokeColors = parsed;
            }
        }

        if (strokeColors == null && glowColor == 0) {
            avatarContainer.setForeground(null);
            return;
        }
        avatarContainer.setForeground(new AvatarFrameDrawable(strokeColors, glowColor));
    }

    /**
     * Создаёт цветную плашку-тег (например "OWNER|#FF007F").
     */
    public static TextView createCustomTagView(Context context, long userId) {
        String raw = ARNiManager.getEquippedValue(userId, "custom_tag");
        if (raw == null || raw.trim().isEmpty()) return null;

        String[] parts = raw.split("\\|");
        String text = parts[0].trim();
        if (text.isEmpty()) return null;

        int bgColor = 0xFF7B61FF;
        if (parts.length > 1) {
            try {
                bgColor = Color.parseColor(parts[1].trim());
            } catch (Exception ignored) {}
        }

        TextView tag = new TextView(context);
        tag.setText(text);
        tag.setTextColor(Color.WHITE);
        tag.setTypeface(Typeface.DEFAULT_BOLD);
        tag.setTextSize(11);
        int ph = AndroidUtilities.dp(8);
        int pv = AndroidUtilities.dp(3);
        tag.setPadding(ph, pv, ph, pv);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(AndroidUtilities.dp(8));
        bg.setStroke(AndroidUtilities.dp(1), 0x44FFFFFF);
        tag.setBackground(bg);
        return tag;
    }

    private interface FileCallback {
        void onReady(File file);
    }

    private static void downloadToCache(String urlStr, String ext, FileCallback cb) {
        mediaExecutor.execute(() -> {
            File tmp = null;
            try {
                File dir = new File(ApplicationLoader.getFilesDirFixed(), "arni_media");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, "m_" + Math.abs(urlStr.hashCode()) + ext);
                if (out.exists() && out.length() > 100) {
                    cb.onReady(out);
                    return;
                }

                HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) ARNiGram/1.0");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);

                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    cb.onReady(null);
                    return;
                }

                tmp = new File(dir, "tmp_" + Math.abs(urlStr.hashCode()) + ext);
                try (InputStream is = conn.getInputStream(); FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[8192];
                    int len;
                    while ((len = is.read(buf)) != -1) {
                        fos.write(buf, 0, len);
                    }
                }

                if (tmp.length() > 100 && tmp.renameTo(out)) {
                    cb.onReady(out);
                } else {
                    tmp.delete();
                    cb.onReady(null);
                }
            } catch (Exception e) {
                if (tmp != null) tmp.delete();
                cb.onReady(null);
            }
        });
    }

    /**
     * Кастомная рамка аватарки с поддержкой кругового градиента и неонового свечения.
     */
    private static class AvatarFrameDrawable extends Drawable {
        private final int[] strokeColors;
        private final int glowColor;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        AvatarFrameDrawable(int[] strokeColors, int glowColor) {
            this.strokeColors = strokeColors;
            this.glowColor = glowColor;

            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(AndroidUtilities.dp(2.5f));

            glowPaint.setStyle(Paint.Style.STROKE);
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float cx = b.centerX();
            float cy = b.centerY();
            float r = Math.min(b.width(), b.height()) / 2f - AndroidUtilities.dp(1.2f);

            if (glowColor != 0) {
                int baseRgb = glowColor & 0x00FFFFFF;
                glowPaint.setColor(0x22000000 | baseRgb);
                glowPaint.setStrokeWidth(AndroidUtilities.dp(8f));
                canvas.drawCircle(cx, cy, r - AndroidUtilities.dp(1.5f), glowPaint);

                glowPaint.setColor(0x44000000 | baseRgb);
                glowPaint.setStrokeWidth(AndroidUtilities.dp(5f));
                canvas.drawCircle(cx, cy, r - AndroidUtilities.dp(0.8f), glowPaint);

                glowPaint.setColor(0x77000000 | baseRgb);
                glowPaint.setStrokeWidth(AndroidUtilities.dp(3f));
                canvas.drawCircle(cx, cy, r, glowPaint);
            }

            if (strokeColors != null && strokeColors.length > 0) {
                if (strokeColors.length >= 2) {
                    int[] loop = new int[strokeColors.length + 1];
                    System.arraycopy(strokeColors, 0, loop, 0, strokeColors.length);
                    loop[strokeColors.length] = strokeColors[0];
                    strokePaint.setShader(new SweepGradient(cx, cy, loop, null));
                } else {
                    strokePaint.setShader(null);
                    strokePaint.setColor(strokeColors[0]);
                }
                canvas.drawCircle(cx, cy, r, strokePaint);
            }
        }

        @Override public void setAlpha(int alpha) { strokePaint.setAlpha(alpha); glowPaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { strokePaint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /**
     * Переливающийся анимированный градиент для шапки профиля (banner_gradient).
     */
    private static class AnimatedGradientView extends View {
        private final int[] colors;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix matrix = new Matrix();
        private LinearGradient shader;
        private float shift = 0f;

        AnimatedGradientView(Context context, int[] colors) {
            super(context);
            this.colors = colors;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && h > 0) {
                shader = new LinearGradient(0, 0, w * 1.5f, h, colors, null, Shader.TileMode.MIRROR);
                paint.setShader(shader);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (shader == null) return;
            shift += AndroidUtilities.dp(1.2f);
            if (shift > getWidth() * 3f) shift = 0f;
            matrix.setTranslate(shift, 0);
            shader.setLocalMatrix(matrix);
            canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
            postInvalidateOnAnimation();
        }
    }

    /**
     * Слой частиц: snow, stars, hearts, sakura, fire, rain, matrix, sparkles.
     */
    private static class ParticlesView extends View {
        private final String mode;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();
        private final float[] px = new float[32];
        private final float[] py = new float[32];
        private final float[] speed = new float[32];
        private final float[] size = new float[32];
        private final float[] phase = new float[32];
        private boolean inited = false;

        ParticlesView(Context context, String mode) {
            super(context);
            this.mode = mode.toLowerCase().trim();
            paint.setTextAlign(Paint.Align.CENTER);
        }

        private void initParticles(int w, int h) {
            for (int i = 0; i < px.length; i++) {
                px[i] = rnd.nextFloat() * w;
                py[i] = rnd.nextFloat() * h;
                speed[i] = AndroidUtilities.dp(0.9f) + rnd.nextFloat() * AndroidUtilities.dp(2.0f);
                size[i] = AndroidUtilities.dp(4) + rnd.nextFloat() * AndroidUtilities.dp(8);
                phase[i] = rnd.nextFloat() * 6.28f;
            }
            inited = true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth();
            int h = getHeight();
            if (w == 0 || h == 0) return;
            if (!inited) initParticles(w, h);

            boolean isFire = "fire".equals(mode);
            boolean isRain = "rain".equals(mode);

            for (int i = 0; i < px.length; i++) {
                if (isFire) {
                    py[i] -= speed[i] * 1.1f;
                    px[i] += (float) Math.sin(py[i] * 0.04f + phase[i]) * 0.8f;
                    if (py[i] < -size[i]) {
                        py[i] = h + size[i];
                        px[i] = rnd.nextFloat() * w;
                    }
                } else {
                    py[i] += isRain ? speed[i] * 3.2f : speed[i];
                    if ("sakura".equals(mode)) {
                        px[i] += (float) Math.sin(py[i] * 0.03f + phase[i]) * 1.2f;
                    }
                    if (py[i] > h + size[i]) {
                        py[i] = -size[i];
                        px[i] = rnd.nextFloat() * w;
                    }
                }

                switch (mode) {
                    case "hearts":
                        paint.setColor(0xCCFF4081);
                        paint.setTextSize(size[i] * 1.6f);
                        canvas.drawText("♥", px[i], py[i], paint);
                        break;
                    case "stars":
                        paint.setColor(0xDDFFD54F);
                        paint.setTextSize(size[i] * 1.6f);
                        canvas.drawText("✦", px[i], py[i], paint);
                        break;
                    case "sakura":
                        paint.setColor(0xDDFFB7C5);
                        paint.setTextSize(size[i] * 1.7f);
                        canvas.drawText("❀", px[i], py[i], paint);
                        break;
                    case "fire":
                        paint.setColor(i % 2 == 0 ? 0xDDFF6D00 : 0xDDFF3D00);
                        canvas.drawCircle(px[i], py[i], size[i] * 0.32f, paint);
                        break;
                    case "rain":
                        paint.setColor(0x9980D8FF);
                        paint.setStrokeWidth(AndroidUtilities.dp(1.2f));
                        canvas.drawLine(px[i], py[i], px[i] - AndroidUtilities.dp(2), py[i] + size[i] * 1.8f, paint);
                        break;
                    case "matrix":
                        paint.setColor(0xCC00E676);
                        paint.setTextSize(size[i] * 1.5f);
                        canvas.drawText((i % 2 == 0) ? "1" : "0", px[i], py[i], paint);
                        break;
                    case "sparkles":
                        paint.setColor(0xEEFFFFFF);
                        paint.setTextSize(size[i] * 1.5f);
                        canvas.drawText("✧", px[i], py[i], paint);
                        break;
                    default:
                        paint.setColor(0xCCFFFFFF);
                        canvas.drawCircle(px[i], py[i], size[i] * 0.35f, paint);
                        break;
                }
            }
            postInvalidateOnAnimation();
        }
    }

    /**
     * Заменяет текст «В сети» на кастомный статус (custom_status), если он установлен.
     */
    public static void applyCustomStatus(SimpleTextView onlineView, long userId) {
        if (onlineView == null || userId == 0) return;
        String status = ARNiManager.getEquippedValue(userId, "custom_status");
        if (status == null || status.trim().isEmpty()) return;
        String clean = status.trim();
        if (clean.length() > 40) clean = clean.substring(0, 40);
        CharSequence current = onlineView.getText();
        if (current == null || !clean.contentEquals(current)) {
            onlineView.setText(clean);
        }
    }

    /**
     * Слой для взрыва частиц при тапе на аватарку (tap_particles).
     */
    public static class TapParticlesOverlay extends View {
        private static class BurstParticle {
            float x, y, vx, vy, size, alpha;
            int color;
            String symbol;
        }

        private final ArrayList<BurstParticle> list = new ArrayList<>();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random rnd = new Random();

        public TapParticlesOverlay(Context context) {
            super(context);
            setClickable(false);
            setFocusable(false);
            paint.setTextAlign(Paint.Align.CENTER);
        }

        public void burst(float cx, float cy, long userId) {
            String mode = ARNiManager.getEquippedValue(userId, "tap_particles");
            if (mode == null || mode.trim().isEmpty()) return;
            mode = mode.trim().toLowerCase();

            for (int i = 0; i < 18; i++) {
                BurstParticle p = new BurstParticle();
                double angle = rnd.nextDouble() * Math.PI * 2;
                float spd = AndroidUtilities.dp(2.5f) + rnd.nextFloat() * AndroidUtilities.dp(5.5f);
                p.x = cx;
                p.y = cy;
                p.vx = (float) Math.cos(angle) * spd;
                p.vy = (float) Math.sin(angle) * spd - AndroidUtilities.dp(1.5f);
                p.size = AndroidUtilities.dp(12) + rnd.nextFloat() * AndroidUtilities.dp(8);
                p.alpha = 1f;

                switch (mode) {
                    case "stars":
                        p.symbol = "✦";
                        p.color = 0xFFFFD54F;
                        break;
                    case "sparkles":
                        p.symbol = "✧";
                        p.color = 0xFFFFFFFF;
                        break;
                    case "fire":
                        p.symbol = "🔥";
                        p.color = 0xFFFF6D00;
                        break;
                    case "sakura":
                        p.symbol = "❀";
                        p.color = 0xFFFFB7C5;
                        break;
                    default: // hearts
                        p.symbol = "♥";
                        p.color = 0xFFFF4081;
                        break;
                }
                list.add(p);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (list.isEmpty()) return;

            for (int i = list.size() - 1; i >= 0; i--) {
                BurstParticle p = list.get(i);
                p.x += p.vx;
                p.y += p.vy;
                p.vy += AndroidUtilities.dp(0.18f);
                p.alpha -= 0.032f;

                if (p.alpha <= 0f) {
                    list.remove(i);
                    continue;
                }

                paint.setColor(p.color);
                paint.setAlpha((int) (255 * p.alpha));
                paint.setTextSize(p.size);
                canvas.drawText(p.symbol, p.x, p.y, paint);
            }

            if (!list.isEmpty()) {
                postInvalidateOnAnimation();
            }
        }
    }
}
