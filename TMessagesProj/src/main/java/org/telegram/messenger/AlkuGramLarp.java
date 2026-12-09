/*
 * AlkuGram for Android — "LARP": purely visual changes to your own profile on this device (badges and phone number).
 * Mirrors iOS alkuGramApplyLarp: only the own profile screen and the settings header use the altered copy.
 */

package org.telegram.messenger;

import android.text.TextUtils;

import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;

public class AlkuGramLarp {

    public static boolean isActive() {
        return AlkuGramConfig.larpOfficialBadge || AlkuGramConfig.larpBotBadgeFileId != 0 || AlkuGramConfig.larpPhoneMode != 0;
    }

    /** A copy of {@code user} with the LARP changes when it is the account's own user; otherwise {@code user} itself. */
    public static TLRPC.User apply(int account, TLRPC.User user) {
        if (user == null || !isActive() || user.id != UserConfig.getInstance(account).getClientUserId()) {
            return user;
        }
        TLRPC.User copy = copy(user);
        if (copy == null) {
            return user;
        }
        if (AlkuGramConfig.larpOfficialBadge) {
            copy.verified = true;
        }
        if (AlkuGramConfig.larpBotBadgeFileId != 0) {
            copy.bot_verification_icon = AlkuGramConfig.larpBotBadgeFileId;
        }
        switch (AlkuGramConfig.larpPhoneMode) {
            case 1:
                copy.phone = null;
                break;
            case 2:
                String digits = AlkuGramConfig.larpPhone == null ? "" : AlkuGramConfig.larpPhone.replaceAll("[^0-9]", "");
                copy.phone = TextUtils.isEmpty(digits) ? null : digits;
                break;
        }
        return copy;
    }

    /** "This user was verified by the organization …" footer for the organization badge, or null. */
    public static String organizationDescription() {
        if (AlkuGramConfig.larpBotBadgeFileId == 0) {
            return null;
        }
        String organization = TextUtils.isEmpty(AlkuGramConfig.larpBotBadgeOrganization) ? "AlkuGram" : AlkuGramConfig.larpBotBadgeOrganization;
        return "This user was verified by the organization \"" + organization + "\".";
    }

    private static TLRPC.User copy(TLRPC.User user) {
        try {
            SerializedData out = new SerializedData(user.getObjectSize());
            user.serializeToStream(out);
            byte[] bytes = out.toByteArray();
            out.cleanup();
            SerializedData in = new SerializedData(bytes);
            TLRPC.User copy = TLRPC.User.TLdeserialize(in, in.readInt32(false), false);
            in.cleanup();
            return copy;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }
}
