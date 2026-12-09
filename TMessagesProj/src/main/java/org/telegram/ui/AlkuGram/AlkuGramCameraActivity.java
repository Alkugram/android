/*
 * AlkuGram for Android — "Управление камерой" (iOS AlkuGram camera settings): resolution and frame rate per camera for
 * story / video recording, round video quality, and starting round videos with the back camera.
 */

package org.telegram.ui.AlkuGram;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class AlkuGramCameraActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int BACK_RES = 100;
    private static final int BACK_FPS = 200;
    private static final int FRONT_RES = 300;
    private static final int FRONT_FPS = 400;
    private static final int ROUND = 500;
    private static final int ROUND_START_BACK = 600;

    private static final String[] RESOLUTIONS = { "4K", "1080p", "720p" };

    private UniversalRecyclerView listView;

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.alkuGramSettingsChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.alkuGramSettingsChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.alkuGramSettingsChanged && listView != null) {
            listView.adapter.update(true);
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(t("Управление камерой", "Camera Control", "相机控制", "التحكم بالكاميرا"));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });
        FrameLayout contentView = new FrameLayout(context);
        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, null);
        listView.setSections();
        listView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray, resourceProvider));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        actionBar.setAdaptiveBackground(listView);
        return fragmentView = contentView;
    }

    private static String t(String ru, String en) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en);
    }

    private static String t(String ru, String en, String zh, String ar) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en, zh, ar);
    }

    private void addCamera(ArrayList<UItem> items, String title, int resBase, int fpsBase, int resolution, int fps) {
        items.add(UItem.asHeader(title));
        for (int i = 0; i < RESOLUTIONS.length; i++) {
            items.add(UItem.asRadio(resBase + i, RESOLUTIONS[i]).setChecked(resolution == i));
        }
        items.add(UItem.asShadow(null));
        items.add(UItem.asHeader(t("Частота кадров", "Frame rate", "帧率", "معدل الإطارات")));
        items.add(UItem.asRadio(fpsBase + 30, "30 fps").setChecked(fps < 60));
        items.add(UItem.asRadio(fpsBase + 60, "60 fps").setChecked(fps >= 60));
        items.add(UItem.asShadow(null));
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        addCamera(items, t("Основная камера", "Back camera", "后置相机", "الكاميرا الخلفية"), BACK_RES, BACK_FPS, AlkuGramConfig.cameraBackResolution, AlkuGramConfig.cameraBackFps);
        addCamera(items, t("Фронтальная камера", "Front camera", "前置相机", "الكاميرا الأمامية"), FRONT_RES, FRONT_FPS, AlkuGramConfig.cameraFrontResolution, AlkuGramConfig.cameraFrontFps);
        items.add(UItem.asShadow(t("Разрешение и частота кадров для съёмки видео в истории. Если камера не поддерживает выбранное, берётся ближайшее доступное.", "Resolution and frame rate for story video. If the camera does not support the choice, the closest available one is used.", "故事视频的分辨率和帧率。如果相机不支持所选值，会用最接近的可用值。", "الدقة ومعدل الإطارات لفيديو القصة. إذا لم تدعم الكاميرا الاختيار، يُستخدم الأقرب المتاح.")));

        items.add(UItem.asCheck(ROUND_START_BACK, t("Кружки с задней камеры", "Video Messages from Back Camera", "后置摄像头视频消息", "رسائل فيديو من الكاميرا الخلفية")).setChecked(AlkuGramConfig.roundVideoStartBack));
        items.add(UItem.asShadow(t("Запись кружка сразу начинается с задней камеры. Переключить камеру во время записи можно как обычно.", "Video message recording starts with the back camera. You can still switch cameras while recording.", "视频消息录制默认从后置摄像头开始。录制中仍可照常切换摄像头。", "يبدأ تسجيل رسالة الفيديو بالكاميرا الخلفية. يمكنك تبديل الكاميرا أثناء التسجيل كالمعتاد.")));

        items.add(UItem.asHeader(t("Качество кружков", "Round video quality", "圆形视频质量", "جودة الفيديو الدائري")));
        final int q = AlkuGramConfig.roundVideoQuality;
        items.add(UItem.asRadio(ROUND, t("Как в Telegram", "As in Telegram", "与 Telegram 相同", "كما في Telegram"), "400 px").setChecked(q == 0));
        items.add(UItem.asRadio(ROUND + 1, t("Среднее · до 27 с", "Medium · up to 27 s", "中等 · 最长 27 秒", "متوسط · حتى 27 ث"), "512 px").setChecked(q == 1));
        items.add(UItem.asRadio(ROUND + 2, t("Высокое · до 14 с", "High · up to 14 s", "高 · 最长 14 秒", "عالٍ · حتى 14 ث"), "640 px").setChecked(q == 2));
        items.add(UItem.asShadow(t("Длинные кружки высокого качества сервер присылает обычным видео, поэтому запись ограничена по времени.", "Longer high-quality round videos arrive as regular videos, so recording is time-limited.", "较长的高质量圆形视频会被服务器当成普通视频，所以录制有时间限制。", "الفيديوهات الدائرية الطويلة عالية الجودة تصل كفيديو عادي، لذلك التسجيل محدود بوقت.")));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        final int id = item.id;
        if (id >= BACK_RES && id < BACK_RES + 3) {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_CAMERA_BACK_RESOLUTION, id - BACK_RES);
        } else if (id == BACK_FPS + 30 || id == BACK_FPS + 60) {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_CAMERA_BACK_FPS, id - BACK_FPS);
        } else if (id >= FRONT_RES && id < FRONT_RES + 3) {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_CAMERA_FRONT_RESOLUTION, id - FRONT_RES);
        } else if (id == FRONT_FPS + 30 || id == FRONT_FPS + 60) {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_CAMERA_FRONT_FPS, id - FRONT_FPS);
        } else if (id == ROUND_START_BACK) {
            AlkuGramConfig.toggle(AlkuGramConfig.KEY_ROUND_VIDEO_START_BACK);
        } else if (id >= ROUND && id < ROUND + 3) {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_ROUND_VIDEO_QUALITY, id - ROUND);
        }
    }
}
