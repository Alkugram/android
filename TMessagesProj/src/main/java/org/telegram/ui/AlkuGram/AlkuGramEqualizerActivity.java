/*
 * AlkuGram for Android — "Эквалайзер" (iOS AlkuGramEqualizerController): a 10-band equalizer for music and videos,
 * presets, and RNNoise noise suppression for voice messages.
 */

package org.telegram.ui.AlkuGram;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AlkuGramConfig;
import org.telegram.messenger.AlkuGramEqualizer;
import org.telegram.messenger.AlkuGramLang;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import java.util.ArrayList;

public class AlkuGramEqualizerActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int BUTTON_ENABLED = 1;
    private static final int BUTTON_PRESET = 2;
    private static final int BUTTON_RESET = 3;
    private static final int BUTTON_DENOISE_RECORD = 4;
    private static final int BUTTON_DENOISE_PLAYBACK = 5;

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
        actionBar.setTitle(AlkuGramLang.alkuL("Эквалайзер", "Equalizer", "均衡器", "المعادل"));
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

    private static String gainText(int v) {
        return (v > 0 ? "+" : "") + v + AlkuGramLang.alkuL(" дБ", " dB", " dB", " dB");
    }

    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        final boolean enabled = AlkuGramEqualizer.isEnabled();
        items.add(UItem.asHeader(AlkuGramLang.alkuL("Музыка и видео", "Music and videos", "音乐和视频", "الموسيقى والفيديو")));
        items.add(UItem.asCheck(BUTTON_ENABLED, AlkuGramLang.alkuL("Эквалайзер", "Equalizer", "均衡器", "المعادل")).setChecked(enabled));
        items.add(UItem.asButton(BUTTON_PRESET, AlkuGramLang.alkuL("Пресет", "Preset", "预设", "إعداد مسبق"), AlkuGramEqualizer.presetTitle()).setEnabled(enabled));
        items.add(UItem.asShadow(AlkuGramLang.alkuL("Работает в плеере музыки и при просмотре видео. Голосовые и кружки звучат как в Telegram.", "Applies to the music player and videos. Voice and video messages sound as in Telegram.", "适用于音乐播放器和视频。语音消息和视频消息听起来与 Telegram 中一样。", "ينطبق على مشغّل الموسيقى والفيديو. رسائل الصوت والفيديو تُسمع كما في Telegram.")));

        if (enabled) {
            final float[] gains = AlkuGramEqualizer.getGains();
            for (int i = 0; i < gains.length; i++) {
                final int band = i;
                final String hz = AlkuGramEqualizer.frequencyLabel(i) + AlkuGramLang.alkuL(" Гц", " Hz", " 赫兹", " هرتز");
                items.add(UItem.asHeader(hz));
                items.add(UItem.asIntSlideView(1, (int) AlkuGramEqualizer.MIN_GAIN, Math.round(gains[i]), (int) AlkuGramEqualizer.MAX_GAIN,
                    AlkuGramEqualizerActivity::gainText,
                    v -> AlkuGramEqualizer.setGain(band, v)));
            }
            items.add(UItem.asButton(BUTTON_RESET, AlkuGramLang.alkuL("Сбросить полосы", "Reset Bands", "重置频段", "إعادة ضبط النطاقات"), ""));
            items.add(UItem.asShadow(null));
        }

        items.add(UItem.asHeader(AlkuGramLang.alkuL("Шумодав (RNNoise)", "Noise Suppression (RNNoise)", "降噪（RNNoise）", "كبت الضوضاء (RNNoise)")));
        items.add(UItem.asCheck(BUTTON_DENOISE_RECORD, AlkuGramLang.alkuL("При записи голосовых", "When Recording Voice", "录制语音时", "عند تسجيل الصوت")).setChecked(AlkuGramConfig.voiceDenoiseRecord));
        items.add(UItem.asCheck(BUTTON_DENOISE_PLAYBACK, AlkuGramLang.alkuL("При прослушивании", "When Listening", "收听时", "عند الاستماع")).setChecked(AlkuGramConfig.voiceDenoisePlayback));
        items.add(UItem.asShadow(AlkuGramLang.alkuL("Запись: собеседник получит голосовое без фонового шума. Прослушивание: входящие голосовые и кружки очищаются только на этом устройстве.", "Recording: the voice message is sent without background noise. Listening: incoming voice and video messages are cleaned on this device only.", "录制：发出的语音消息不含背景噪音。收听：收到的语音消息和视频消息仅在此设备上被清理。", "التسجيل: تُرسل الرسالة الصوتية دون ضوضاء خلفية. الاستماع: تُنظَّف رسائل الصوت والفيديو الواردة على هذا الجهاز فقط.")));
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        switch (item.id) {
            case BUTTON_ENABLED:
                AlkuGramEqualizer.setEnabled(!AlkuGramEqualizer.isEnabled());
                listView.adapter.update(true);
                break;
            case BUTTON_PRESET:
                if (!AlkuGramEqualizer.isEnabled()) break;
                showPresetPicker();
                break;
            case BUTTON_RESET:
                AlkuGramEqualizer.applyPreset(AlkuGramEqualizer.PRESETS[0]);
                listView.adapter.update(true);
                break;
            case BUTTON_DENOISE_RECORD:
                AlkuGramConfig.toggle(AlkuGramConfig.KEY_VOICE_DENOISE_RECORD);
                break;
            case BUTTON_DENOISE_PLAYBACK:
                AlkuGramConfig.toggle(AlkuGramConfig.KEY_VOICE_DENOISE_PLAYBACK);
                break;
        }
    }

    private void showPresetPicker() {
        showDialog(buildPresetPicker(getParentActivity(), () -> {
            if (listView != null) listView.adapter.update(true);
        }));
    }

    /** The preset list; also used from the music player's menu. */
    public static AlertDialog buildPresetPicker(Context context, Runnable onChosen) {
        final AlkuGramEqualizer.Preset[] presets = AlkuGramEqualizer.PRESETS;
        final CharSequence[] titles = new CharSequence[presets.length];
        final String current = AlkuGramEqualizer.getPresetId();
        for (int i = 0; i < presets.length; i++) {
            titles[i] = (presets[i].id.equals(current) ? "✓ " : "") + presets[i].title();
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context);
        builder.setTitle(AlkuGramLang.alkuL("Пресет", "Preset", "预设", "إعداد مسبق"));
        builder.setItems(titles, (d, which) -> {
            AlkuGramEqualizer.applyPreset(presets[which]);
            if (!AlkuGramEqualizer.isEnabled()) {
                AlkuGramEqualizer.setEnabled(true);
            }
            if (onChosen != null) onChosen.run();
        });
        return builder.create();
    }
}
