package com.jumpmap.donation;

/**
 * 후원 항목 8종. 가격은 config.yml 의 path 위치에 저장됩니다.
 * DEBUFF 는 발동 시 DebuffType 중 하나가 랜덤으로 적용됩니다.
 */
public enum DonationItem {

    INSTANT_DEATH("prices.instant-death", "즉사"),
    DEBUFF("prices.debuff", "디버프(랜덤)"),
    KNOCKBACK("prices.knockback", "밀치기"),
    RESET("prices.reset", "태초"),
    DEBUFF_REMOVE("prices.debuff-remove", "디버프 제거"),
    ITEM_GIVE("prices.item-give", "아이템 지급"),
    BAD_LUCK_MINUTE("prices.bad-luck-minute", "불운의 1분"),
    WALK_IN_PLACE("prices.walk-in-place", "제자리 걸음");

    private final String path;
    private final String displayName;

    DonationItem(String path, String displayName) {
        this.path = path;
        this.displayName = displayName;
    }

    public String getPath() {
        return path;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** 관리자 명령어에서 쓰는 key. 예: DEBUFF_REMOVE -> "debuff-remove" */
    public String getKey() {
        return path.substring(path.lastIndexOf('.') + 1);
    }

    public static DonationItem fromKey(String key) {
        for (DonationItem item : values()) {
            if (item.getKey().equalsIgnoreCase(key)) {
                return item;
            }
        }
        return null;
    }
}
