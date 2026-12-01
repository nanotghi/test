package com.jumpmap.donation;

import java.util.List;
import java.util.Random;

/** '디버프' 후원이 발동될 때 랜덤으로 뽑히는 디버프 종류. */
public enum DebuffType {

    HEALTH_DOWN("health-down", "체력 1칸 제거"),
    BIND("bind", "구속"),
    POISON("poison", "독"),
    BLINDNESS("blindness", "실명"),
    HUNGER_DOWN("hunger-down", "배고픔 1칸 제거"),
    REVERSE_CONTROLS("reverse-controls", "조작키 반전"),
    KNOCKBACK("knockback", "밀치기");

    private final String key;
    private final String displayName;

    DebuffType(String key, String displayName) {
        this.key = key;
        this.displayName = displayName;
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** config 에서 켜고 끄는 위치 */
    public String getTogglePath() {
        return "settings.debuffs." + key;
    }

    /** 후보 목록에서 균등 확률로 하나를 뽑습니다. 후보가 비어 있으면 null. */
    public static DebuffType pickRandom(List<DebuffType> candidates, Random random) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        return candidates.get(random.nextInt(candidates.size()));
    }
}
