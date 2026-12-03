package com.jumpmap.donation.chzzk;

import java.util.Map;

/** 치지직 후원 이벤트. */
public final class DonationEvent {

    private final String donatorNickname;
    private final long payAmount;
    private final String message;
    private final String donationType;
    private final String channelId;

    public DonationEvent(String donatorNickname, long payAmount, String message, String donationType, String channelId) {
        this.donatorNickname = (donatorNickname == null || donatorNickname.isEmpty()) ? "익명" : donatorNickname;
        this.payAmount = payAmount;
        this.message = message == null ? "" : message;
        this.donationType = donationType == null ? "" : donationType;
        this.channelId = channelId == null ? "" : channelId;
    }

    /** DONATION 이벤트 본문에서 만듭니다. payAmount 는 문서상 문자열이지만 실제로는 숫자라, 둘 다 받습니다. */
    public static DonationEvent fromPayload(Map<String, Object> m) {
        Long amount = MiniJson.toLong(m.get("payAmount"));
        return new DonationEvent(
                MiniJson.getString(m, "donatorNickname"),
                amount == null ? 0L : amount,
                MiniJson.getString(m, "donationText"),
                MiniJson.getString(m, "donationType"),
                MiniJson.getString(m, "channelId"));
    }

    public String getDonatorNickname() {
        return donatorNickname;
    }

    public long getPayAmount() {
        return payAmount;
    }

    public String getMessage() {
        return message;
    }

    public String getDonationType() {
        return donationType;
    }

    public String getChannelId() {
        return channelId;
    }
}
