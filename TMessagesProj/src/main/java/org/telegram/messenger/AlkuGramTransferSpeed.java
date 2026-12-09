package org.telegram.messenger;

import android.os.SystemClock;

/**
 * AlkuGram: how hard uploads and downloads push, chosen in AlkuGram settings ("Transfer Speed"): 0 — Normal, as in
 * Telegram; 1 — Fast, the default; 2 — Maximum. Port of iOS {@code AlkuGramTransferProfile}: more parts of one file in
 * flight and more files of a queue at once. A plain FLOOD_WAIT on a file part means the parallel transfer pushes too
 * hard, so the speed steps down one level (at most once a minute); FLOOD_PREMIUM_WAIT is Telegram's cap without
 * Premium and has nothing to do with parallelism.
 */
public final class AlkuGramTransferSpeed {

    private AlkuGramTransferSpeed() {
    }

    public static int level() {
        AlkuGramConfig.load();
        return Math.max(0, Math.min(2, AlkuGramConfig.transferSpeed));
    }

    /** Parts of one file downloading at once (Telegram: 4, or 8 with big chunks; iOS 8 / 12 / 16). */
    public static int downloadRequests(int telegramValue) {
        switch (level()) {
            case 0: return telegramValue;
            case 2: return telegramValue * 2;
            default: return telegramValue * 3 / 2;
        }
    }

    /** Bytes of one file uploading at once, in KB (Telegram: 2048; iOS 3 / 6 / 10 parts). */
    public static int uploadingKBytes(int telegramValue) {
        switch (level()) {
            case 0: return telegramValue;
            case 2: return telegramValue * 10 / 3;
            default: return telegramValue * 2;
        }
    }

    /** Files of a download queue fetched at once (iOS 1 / 2 / 3 per chat). */
    public static int queueActiveOperations(int telegramValue) {
        switch (level()) {
            case 0: return telegramValue;
            case 2: return telegramValue + 2;
            default: return telegramValue + 1;
        }
    }

    private static long lastStepDown;

    /** Called for a flood-wait error on a file part. */
    public static void reportFloodWait(String error) {
        if (error == null || !error.startsWith("FLOOD_WAIT")) {
            return;
        }
        final int current = level();
        if (current <= 0) {
            return;
        }
        synchronized (AlkuGramTransferSpeed.class) {
            final long now = SystemClock.elapsedRealtime();
            if (lastStepDown != 0 && now - lastStepDown < 60_000) {
                return;
            }
            lastStepDown = now;
        }
        final int lowered = current - 1;
        FileLog.d("AlkuGram: transfer speed lowered to " + lowered + " after " + error);
        AndroidUtilities.runOnUIThread(() -> {
            AlkuGramConfig.setInt(AlkuGramConfig.KEY_TRANSFER_SPEED, lowered);
            final String levelTitle = lowered == 0 ? AlkuGramLang.alkuL("«Обычная»", "Normal", "普通", "عادي") : AlkuGramLang.alkuL("«Быстрая»", "Fast", "快速", "سريع");
            try {
                org.telegram.ui.Components.BulletinFactory.global().createSimpleBulletin(R.raw.chats_infotip,
                    AlkuGramLang.alkuL("Скорость снижена", "Speed Lowered", "速度已降低", "تم خفض السرعة"),
                    AlkuGramLang.alkuL("Telegram ограничил скорость загрузки (FLOOD_WAIT). Скорость снижена до " + levelTitle + " — изменить можно в настройках AlkuGram.",
                        "Telegram limited transfer speed (FLOOD_WAIT). Speed lowered to " + levelTitle + " — you can change it in AlkuGram settings.",
                        "Telegram 限制了传输速度 (FLOOD_WAIT)。速度已降到 " + levelTitle + " — 可在 AlkuGram 设置中更改。",
                        "قيّد Telegram سرعة النقل (FLOOD_WAIT). خُفّضت السرعة إلى " + levelTitle + " — يمكنك تغييرها في إعدادات AlkuGram.")).show();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }
}
