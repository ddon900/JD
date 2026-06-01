package com.github.tvbox.osc.util;

import android.os.Build;
import android.text.TextUtils;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;

import com.github.tvbox.osc.bean.IJKCode;

import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;

import tv.danmaku.ijk.media.player.IjkMediaCodecInfo;
import tv.danmaku.ijk.media.player.IjkMediaPlayer;

public final class HardwareDecodeCompat {

    private static final String IJK_MEDIACODEC_OPTION = IjkMediaPlayer.OPT_CATEGORY_PLAYER + "|mediacodec";
    private static final String TAG = "IJK-HWDecode";
    private static final String[] IJK_VIDEO_MIME_TYPES = {
            "video/avc",
            "video/hevc",
            "video/x-vnd.on2.vp9",
            "video/x-vnd.on2.vp8",
            "video/av01",
            "video/dolby-vision",
            "video/mpeg2",
            "video/mp4v-es"
    };

    private static boolean sLoggedAvailableDecoders;

    private HardwareDecodeCompat() {
    }

    public static boolean isIJKHardwareDecode(IJKCode codec) {
        if (codec == null || codec.getOption() == null) {
            return false;
        }
        LinkedHashMap<String, String> options = codec.getOption();
        for (String key : options.keySet()) {
            if (IJK_MEDIACODEC_OPTION.equalsIgnoreCase(key)) {
                return isEnabled(options.get(key));
            }
        }
        return false;
    }

    public static boolean shouldPreferSurfaceForIJK(IJKCode codec) {
        return isIJKHardwareDecode(codec) && isTclFamilyDevice();
    }

    public static void applyIJKHardwareOptions(IjkMediaPlayer player, IJKCode codec) {
        if (player == null || !isIJKHardwareDecode(codec)) {
            return;
        }
        setPlayerOption(player, "mediacodec", 1);
        setPlayerOption(player, "mediacodec-auto-rotate", 1);
        setPlayerOption(player, "mediacodec-handle-resolution-change", 1);
        setPlayerOption(player, "mediacodec-hevc", 1);
        setPlayerOption(player, "mediacodec-avc", 1);
        setPlayerOption(player, "mediacodec-all-videos", 1);
        setPlayerOption(player, "mediacodec-mpeg2", 1);
        setPlayerOption(player, "mediacodec-mpeg4", 1);

        if (isTclFamilyDevice()) {
            setPlayerOption(player, "framedrop", 1);
        }
        LOG.i(TAG, "IJK hardware decode options enabled: codec=" + codec.getName()
                + ", tclFamily=" + isTclFamilyDevice()
                + ", preferSurface=" + shouldPreferSurfaceForIJK(codec)
                + ", device=" + getDeviceSummary());
        logAvailableDecodersOnce(codec);
    }

    public static String onIJKMediaCodecSelect(IJKCode codec, String mimeType, int profile, int level, String selectedCodec) {
        if (!isIJKHardwareDecode(codec)) {
            return selectedCodec;
        }
        if (TextUtils.isEmpty(selectedCodec)) {
            LOG.i(TAG, "IJK MediaCodec not selected: mime=" + mimeType
                    + ", profile=" + profile
                    + ", level=" + level
                    + ", device=" + getDeviceSummary());
            return selectedCodec;
        }
        LOG.i(TAG, "IJK MediaCodec selected: codec=" + selectedCodec
                + ", mime=" + mimeType
                + ", profile=" + profile
                + ", level=" + level
                + ", device=" + getDeviceSummary());
        return selectedCodec;
    }

    public static boolean isTclFamilyDevice() {
        return containsAny(Build.MANUFACTURER, "tcl", "ffalcon", "ifalcon", "thunderbird")
                || containsAny(Build.BRAND, "tcl", "ffalcon", "ifalcon", "thunderbird")
                || containsAny(Build.PRODUCT, "tcl", "ffalcon", "ifalcon", "thunderbird")
                || containsAny(Build.DEVICE, "tcl", "ffalcon", "ifalcon", "thunderbird")
                || containsAny(Build.MODEL, "tcl", "ffalcon", "ifalcon", "thunderbird");
    }

    private static String getDeviceSummary() {
        return "manufacturer=" + Build.MANUFACTURER
                + ", brand=" + Build.BRAND
                + ", product=" + Build.PRODUCT
                + ", device=" + Build.DEVICE
                + ", model=" + Build.MODEL
                + ", sdk=" + Build.VERSION.SDK_INT;
    }

    private static synchronized void logAvailableDecodersOnce(IJKCode codec) {
        if (sLoggedAvailableDecoders) {
            return;
        }
        sLoggedAvailableDecoders = true;

        int candidateCount = 0;
        LOG.i(TAG, "Available IJK hardware decoder candidates: codec="
                + (codec == null ? "" : codec.getName())
                + ", device=" + getDeviceSummary());

        try {
            int codecCount = MediaCodecList.getCodecCount();
            for (int i = 0; i < codecCount; i++) {
                MediaCodecInfo codecInfo = MediaCodecList.getCodecInfoAt(i);
                if (codecInfo == null || codecInfo.isEncoder()) {
                    continue;
                }
                Set<String> matchedTypes = getMatchedVideoTypes(codecInfo);
                if (matchedTypes.isEmpty()) {
                    continue;
                }
                candidateCount++;
                LOG.i(TAG, "candidate codec=" + codecInfo.getName()
                        + ", types=" + matchedTypes
                        + ", rank=" + getBestRank(codecInfo, matchedTypes)
                        + ", hw=" + isHardwareAccelerated(codecInfo)
                        + ", sw=" + isSoftwareOnly(codecInfo));
            }
        } catch (Throwable t) {
            LOG.i(TAG, "candidate codec enumerate failed: "
                    + t.getClass().getSimpleName() + ": " + t.getMessage());
        }

        if (candidateCount == 0) {
            LOG.i(TAG, "candidate codec=none");
        }
    }

    private static Set<String> getMatchedVideoTypes(MediaCodecInfo codecInfo) {
        Set<String> matchedTypes = new LinkedHashSet<>();
        String[] supportedTypes = codecInfo.getSupportedTypes();
        if (supportedTypes == null) {
            return matchedTypes;
        }
        for (String type : supportedTypes) {
            if (isIJKVideoMimeType(type)) {
                matchedTypes.add(type.toLowerCase(Locale.US));
            }
        }
        return matchedTypes;
    }

    private static boolean isIJKVideoMimeType(String type) {
        if (TextUtils.isEmpty(type)) {
            return false;
        }
        for (String mimeType : IJK_VIDEO_MIME_TYPES) {
            if (mimeType.equalsIgnoreCase(type)) {
                return true;
            }
        }
        return false;
    }

    private static int getBestRank(MediaCodecInfo codecInfo, Set<String> matchedTypes) {
        int bestRank = IjkMediaCodecInfo.RANK_NO_SENSE;
        for (String type : matchedTypes) {
            IjkMediaCodecInfo candidate = IjkMediaCodecInfo.setupCandidate(codecInfo, type);
            if (candidate != null && candidate.mRank > bestRank) {
                bestRank = candidate.mRank;
            }
        }
        return bestRank;
    }

    private static boolean isHardwareAccelerated(MediaCodecInfo codecInfo) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && codecInfo.isHardwareAccelerated();
    }

    private static boolean isSoftwareOnly(MediaCodecInfo codecInfo) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && codecInfo.isSoftwareOnly();
    }

    private static void setPlayerOption(IjkMediaPlayer player, String name, long value) {
        player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, name, value);
    }

    private static boolean isEnabled(String value) {
        if (TextUtils.isEmpty(value)) {
            return false;
        }
        return !"0".equals(value.trim());
    }

    private static boolean containsAny(String value, String... needles) {
        if (TextUtils.isEmpty(value)) {
            return false;
        }
        String lower = value.toLowerCase(Locale.US);
        for (String needle : needles) {
            if (lower.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
