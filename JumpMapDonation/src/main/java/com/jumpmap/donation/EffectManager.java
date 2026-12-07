package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public class EffectManager {

    private static final float DEFAULT_WALK_SPEED = 0.2f;

    private final JavaPlugin plugin;
    private final PermanentLossManager loss;
    private final Random random = new Random();

    // 구속된 플레이어의 고정 좌표
    private final Map<UUID, Location> rootedAnchors = new HashMap<>();
    // 조작키 반전 중인 플레이어 / 해제 타이머
    private final Set<UUID> reversed = new HashSet<>();
    private final Map<UUID, BukkitTask> reverseTasks = new HashMap<>();
    // 부드러운 조작키 반전(SMOOTH) 상태: 매 틱 입력을 읽어 반대 방향 속도를 주는 작업 / 원래 걷기 속도 / 직전 틱 높이
    private final Map<UUID, BukkitTask> smoothTasks = new HashMap<>();
    private final Map<UUID, Float> savedWalkSpeed = new HashMap<>();
    private final Map<UUID, Double> lastY = new HashMap<>();
    private final Map<UUID, Double> savedJump = new HashMap<>();
    // 제자리 걸음 대기 중인 플레이어
    private final Map<UUID, BukkitTask> walkTasks = new HashMap<>();

    public EffectManager(JavaPlugin plugin, PermanentLossManager loss) {
        this.plugin = plugin;
        this.loss = loss;
    }

    /** 한 번 정해진 효과. 같은 효과를 여러 플레이어에게 적용할 때 씁니다. */
    public static final class Plan {
        private final String name;
        private final Consumer<Player> action;
        private final List<String> rouletteNames;
        private final String resultLabel;

        Plan(String name, Consumer<Player> action) {
            this(name, action, null, null);
        }

        Plan(String name, Consumer<Player> action, List<String> rouletteNames, String resultLabel) {
            this.name = name;
            this.action = action;
            this.rouletteNames = rouletteNames;
            this.resultLabel = resultLabel;
        }

        /** 룰렛에 올릴 후보 이름들. 룰렛이 없는 효과(디버프 외 전부)면 null. */
        public List<String> getRouletteNames() {
            return rouletteNames;
        }

        /** 룰렛이 멈출 결과 이름 (예: "독"). */
        public String getResultLabel() {
            return resultLabel;
        }

        /** 방송 메시지에 쓸 이름. 예: "디버프: 독" */
        public String getName() {
            return name;
        }

        public void applyTo(Player player) {
            action.accept(player);
        }
    }

    /**
     * 후원 항목에 해당하는 효과를 정합니다. 디버프는 여기서 한 번만 랜덤으로 뽑습니다.
     * 적용할 수 없으면 null (예: 켜져 있는 디버프가 하나도 없음).
     */
    public Plan plan(DonationItem item) {
        switch (item) {
            case INSTANT_DEATH:
                return new Plan(item.getDisplayName(), p -> p.setHealth(0.0));
            case RESET:
                return new Plan(item.getDisplayName(), this::resetToSpawn);
            case DEBUFF_REMOVE:
                return new Plan(item.getDisplayName(), this::clearDebuffs);
            case KNOCKBACK:
                return new Plan(item.getDisplayName(), this::knockback);
            case ITEM_GIVE:
                return planItemGive(item);
            case BAD_LUCK_MINUTE:
                return planBadLuck(item);
            case WALK_IN_PLACE:
                return planWalkInPlace(item);
            case DEBUFF:
                DebuffType type = DebuffType.pickRandom(enabledDebuffs(), random);
                if (type == null) {
                    plugin.getLogger().warning("settings.debuffs 에서 켜져 있는 디버프가 없습니다.");
                    return null;
                }
                List<String> names = new ArrayList<>();
                for (DebuffType t : enabledDebuffs()) {
                    names.add(t.getDisplayName());
                }
                return new Plan("디버프: " + type.getDisplayName(), p -> applyDebuff(type, p), names, type.getDisplayName());
            default:
                plugin.getLogger().warning("처리되지 않은 DonationItem: " + item);
                return null;
        }
    }

    /** 한 명에게 바로 적용하고 적용된 효과 이름을 돌려줍니다. 적용할 수 없으면 null. */
    public String apply(DonationItem item, Player player) {
        Plan plan = plan(item);
        if (plan == null) {
            return null;
        }
        plan.applyTo(player);
        return plan.getName();
    }

    private List<DebuffType> enabledDebuffs() {
        List<DebuffType> list = new ArrayList<>();
        for (DebuffType type : DebuffType.values()) {
            if (plugin.getConfig().getBoolean(type.getTogglePath(), true)) {
                list.add(type);
            }
        }
        return list;
    }

    private void applyDebuff(DebuffType type, Player player) {
        switch (type) {
            case HEALTH_DOWN:
                if (loss.addHeartLoss(player)) {
                    player.sendMessage("§c체력 칸이 1칸 삭제되었습니다" + lossSuffix() + " (남은 체력 칸: " + loss.heartsLeft(player.getUniqueId()) + ")");
                } else {
                    player.sendMessage("§c체력 칸이 더 줄어들 수 없는 상태입니다.");
                }
                break;
            case BIND:
                bind(player);
                break;
            case POISON:
                player.addPotionEffect(new PotionEffect(PotionEffectType.POISON,
                        plugin.getConfig().getInt("settings.poison.duration-seconds", 8) * 20,
                        plugin.getConfig().getInt("settings.poison.amplifier", 1)));
                break;
            case BLINDNESS:
                player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,
                        plugin.getConfig().getInt("settings.blindness.duration-seconds", 10) * 20, 0));
                break;
            case HUNGER_DOWN:
                if (loss.addShankLoss(player)) {
                    player.sendMessage("§c배고픔 칸이 1칸 삭제되었습니다" + lossSuffix() + " (남은 배고픔 칸: " + loss.shanksLeft(player.getUniqueId()) + ")");
                } else {
                    player.sendMessage("§c배고픔 칸이 더 줄어들 수 없는 상태입니다.");
                }
                break;
            case REVERSE_CONTROLS:
                reverseControls(player);
                break;
        }
    }

    // ------------------------------------------------------------------ 아이템 지급

    private enum Gift {
        FISHING_ROD("낚시대"),
        FIRE_RESISTANCE("화염저항 물약"),
        SLOW_FALLING("느린낙하 물약"),
        ENDER_PEARL("엔더진주");

        final String name;

        Gift(String name) {
            this.name = name;
        }
    }

    /** 4종 중 1종을 한 번만 뽑아서, 대상 전원에게 같은 아이템을 줍니다. */
    private Plan planItemGive(DonationItem item) {
        Gift gift = Gift.values()[random.nextInt(Gift.values().length)];
        return new Plan(item.getDisplayName() + ": " + gift.name, p -> giveGift(gift, p));
    }

    private void giveGift(Gift gift, Player player) {
        List<ItemStack> items = new ArrayList<>();
        switch (gift) {
            case FISHING_ROD:
                items.add(fishingRodWithOneUse());
                break;
            case FIRE_RESISTANCE:
                items.add(potion("§6화염 저항 물약", Color.ORANGE, PotionEffectType.FIRE_RESISTANCE, 180));
                break;
            case SLOW_FALLING:
                items.add(potion("§f느린 낙하 물약", Color.WHITE, PotionEffectType.SLOW_FALLING, 90));
                break;
            case ENDER_PEARL:
                items.add(new ItemStack(Material.ENDER_PEARL));
                break;
        }
        // 인벤토리가 가득 차면 발밑에 떨어뜨립니다.
        for (ItemStack stack : items) {
            for (ItemStack left : player.getInventory().addItem(stack).values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), left);
            }
        }
        player.sendMessage("§a아이템을 받았습니다: " + gift.name);
    }

    /** 내구도가 1 남은 낚시대 (한 번 쓰면 부서짐). */
    private ItemStack fishingRodWithOneUse() {
        ItemStack rod = new ItemStack(Material.FISHING_ROD);
        ItemMeta meta = rod.getItemMeta();
        if (meta instanceof Damageable) {
            ((Damageable) meta).setDamage(Material.FISHING_ROD.getMaxDurability() - 1);
            rod.setItemMeta(meta);
        }
        return rod;
    }

    private ItemStack potion(String name, Color color, PotionEffectType type, int seconds) {
        ItemStack stack = new ItemStack(Material.POTION);
        PotionMeta meta = (PotionMeta) stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            meta.setColor(color);
            meta.addCustomEffect(new PotionEffect(type, seconds * 20, 0), true);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    // ------------------------------------------------------------------ 불운의 1분

    /**
     * count 회, interval-seconds 간격(첫 회는 즉시)으로 "켜져 있는 디버프 + 밀치기" 중 랜덤.
     * 각 회차의 효과는 여기서 미리 한 번만 뽑아 두므로, 대상 전원이 같은 순서로 같은 효과를 받습니다.
     */
    private Plan planBadLuck(DonationItem item) {
        int count = Math.max(1, plugin.getConfig().getInt("settings.bad-luck-minute.count", 6));
        int interval = Math.max(1, plugin.getConfig().getInt("settings.bad-luck-minute.interval-seconds", 10));
        boolean knockbackToo = plugin.getConfig().getBoolean("settings.bad-luck-minute.include-knockback", true);

        List<DebuffType> pool = enabledDebuffs();
        if (pool.isEmpty() && !knockbackToo) {
            plugin.getLogger().warning("불운의 1분: 뽑을 수 있는 효과가 없습니다 (settings.debuffs 모두 꺼짐).");
            return null;
        }
        // null = 밀치기
        List<DebuffType> rolls = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int n = pool.size() + (knockbackToo ? 1 : 0);
            int r = random.nextInt(n);
            rolls.add(r < pool.size() ? pool.get(r) : null);
        }

        return new Plan(item.getDisplayName(), player -> {
            UUID id = player.getUniqueId();
            new BukkitRunnable() {
                int round = 0;

                @Override
                public void run() {
                    Player p = Bukkit.getPlayer(id);
                    if (p == null || round >= rolls.size()) {
                        cancel();
                        return;
                    }
                    if (!p.isDead()) {
                        DebuffType t = rolls.get(round);
                        if (t == null) {
                            knockback(p);
                        } else {
                            applyDebuff(t, p);
                        }
                    }
                    round++;
                    if (round >= rolls.size()) {
                        cancel();
                    }
                }
            }.runTaskTimer(plugin, 0L, interval * 20L);
        });
    }

    // ------------------------------------------------------------------ 제자리 걸음

    /** 받은 순간의 위치를 기억했다가 min~max 초 랜덤(한 번만 뽑음) 뒤에 그 위치로 텔레포트. */
    private Plan planWalkInPlace(DonationItem item) {
        int min = Math.max(1, plugin.getConfig().getInt("settings.walk-in-place.min-seconds", 3));
        int max = Math.max(min, plugin.getConfig().getInt("settings.walk-in-place.max-seconds", 30));
        int delay = min + random.nextInt(max - min + 1);

        return new Plan(item.getDisplayName(), player -> {
            UUID id = player.getUniqueId();
            Location saved = player.getLocation().clone();
            BukkitTask old = walkTasks.remove(id);
            if (old != null) {
                old.cancel();
            }
            BukkitTask task = new BukkitRunnable() {
                @Override
                public void run() {
                    walkTasks.remove(id);
                    Player p = Bukkit.getPlayer(id);
                    if (p != null && !p.isDead()) {
                        p.teleport(saved);
                        p.sendMessage("§e제자리 걸음! 처음 위치로 되돌아왔습니다.");
                    }
                }
            }.runTaskLater(plugin, delay * 20L);
            walkTasks.put(id, task);
        });
    }

    private String lossSuffix() {
        int sec = loss.durationSeconds();
        return sec > 0 ? " (" + sec + "초 뒤 복구)." : " (영구).";
    }

    // 태초: 점프맵 시작 지점으로 텔레포트
    private void resetToSpawn(Player player) {
        String worldName = plugin.getConfig().getString("settings.reset.world", "world");
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            plugin.getLogger().warning("리셋 위치의 월드를 찾을 수 없습니다: " + worldName);
            return;
        }
        Location loc = new Location(world,
                plugin.getConfig().getDouble("settings.reset.x"),
                plugin.getConfig().getDouble("settings.reset.y"),
                plugin.getConfig().getDouble("settings.reset.z"),
                (float) plugin.getConfig().getDouble("settings.reset.yaw"),
                (float) plugin.getConfig().getDouble("settings.reset.pitch"));
        player.teleport(loc);
    }

    // 디버프 제거: 포션 효과 + 구속/조작키 반전 해제 (+ 설정하면 영구 삭제된 칸도 복구)
    private void clearDebuffs(Player player) {
        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            player.removePotionEffect(effect.getType());
        }
        rootedAnchors.remove(player.getUniqueId());
        releaseReverse(player.getUniqueId(), player);
        if (plugin.getConfig().getBoolean("settings.permanent-loss.restore-on-debuff-remove", false)) {
            loss.restore(player);
        }
    }

    private void knockback(Player player) {
        double strength = plugin.getConfig().getDouble("settings.knockback.strength", 1.5);
        Vector direction = player.getLocation().getDirection().setY(0).normalize().multiply(-strength);
        direction.setY(0.5);
        player.setVelocity(direction);
    }

    // 구속: 일정 시간 위치 고정 (시야 회전은 허용)
    private void bind(Player player) {
        UUID id = player.getUniqueId();
        int seconds = plugin.getConfig().getInt("settings.bind.duration-seconds", 5);

        rootedAnchors.put(id, player.getLocation().clone());

        new BukkitRunnable() {
            @Override
            public void run() {
                rootedAnchors.remove(id);
            }
        }.runTaskLater(plugin, seconds * 20L);
    }

    /**
     * 조작키 반전: 일정 시간 동안 플레이어가 누른 방향의 "반대 방향"으로 움직이게 합니다.
     * 실제 반전은 PlayerStateListener.onMove 에서 이동 변위(수평)를 뒤집어서 처리하므로
     * 땅 위, 점프 중(공중), 달리기 모두 똑같이 반대로 갑니다.
     */
    private void reverseControls(Player player) {
        UUID id = player.getUniqueId();
        int seconds = plugin.getConfig().getInt("settings.reverse-controls.duration-seconds", 8);

        BukkitTask old = reverseTasks.remove(id);
        if (old != null) {
            old.cancel();
        }
        // 이미 SMOOTH 로 반전 중이었다면 저장된 원래 속도를 지키려고 먼저 정리 (안 그러면 0 이 '원래 속도'로 저장됨)
        releaseSmooth(id, player);
        // 예전 버전이 남긴 음수/0 걷기 속도가 있으면 바로잡음
        fixLeftoverSpeed(player);

        String mode = plugin.getConfig().getString("settings.reverse-controls.mode", "LEGACY").trim().toUpperCase();
        if ("SMOOTH".equals(mode) && InputReader.supported()) {
            startSmooth(player);
        } else {
            if ("SMOOTH".equals(mode)) {
                plugin.getLogger().warning("SMOOTH 조작키 반전은 Paper 1.21.3 이상이 필요합니다. LEGACY 방식으로 적용합니다.");
            }
            reversed.add(id);
        }

        BukkitTask task = new BukkitRunnable() {
            @Override
            public void run() {
                reverseTasks.remove(id);
                releaseReverse(id, Bukkit.getPlayer(id));
            }
        }.runTaskLater(plugin, seconds * 20L);
        reverseTasks.put(id, task);
    }

    // ------------------------------------------------------------------ 부드러운 조작키 반전 (SMOOTH)

    /**
     * 클라이언트가 스스로 앞으로 가는 힘을 없애려고 걷기 속도를 0 으로 만들고,
     * 매 틱 플레이어가 누른 키(W/A/S/D)를 읽어서 그 "반대 방향" 속도를 직접 줍니다.
     * 수직 속도는 직전 틱 높이 변화로 추정해서 중력/점프가 깨지지 않게 합니다.
     */
    private void startSmooth(Player player) {
        UUID id = player.getUniqueId();
        savedWalkSpeed.put(id, player.getWalkSpeed() > 0f ? player.getWalkSpeed() : DEFAULT_WALK_SPEED);
        player.setWalkSpeed(0f);
        lastY.put(id, player.getLocation().getY());

        // 점프 ↔ 웅크리기 바꾸기: 점프력을 0 으로 만들어 스페이스 점프를 막고, Shift 입력을 점프로 바꿔 줍니다.
        final boolean swap = plugin.getConfig().getBoolean("settings.reverse-controls.swap-jump-sneak", true)
                && InputReader.supported();
        if (swap) {
            org.bukkit.attribute.AttributeInstance ji = jumpAttribute(player);
            if (ji != null) {
                savedJump.put(id, ji.getBaseValue() > 0 ? ji.getBaseValue() : DEFAULT_JUMP_STRENGTH);
                ji.setBaseValue(0.0);
            }
        }
        final int[] jumpCooldown = {0};

        final double walk = plugin.getConfig().getDouble("settings.reverse-controls.smooth.walk-speed", 0.216);
        final double sprint = plugin.getConfig().getDouble("settings.reverse-controls.smooth.sprint-speed", 0.28);
        final double sneak = plugin.getConfig().getDouble("settings.reverse-controls.smooth.sneak-speed", 0.065);

        BukkitTask t = new BukkitRunnable() {
            @Override
            public void run() {
                Player p = Bukkit.getPlayer(id);
                if (p == null || !p.isOnline()) {
                    cancel();
                    return;
                }
                if (p.isDead() || p.isInsideVehicle() || p.isFlying() || p.isGliding() || isRooted(id)) {
                    lastY.put(id, p.getLocation().getY());
                    return;
                }
                // 다른 효과/리스폰 등으로 걷기 속도가 바뀌었으면 다시 0 으로
                if (p.getWalkSpeed() != 0f) {
                    p.setWalkSpeed(0f);
                }
                boolean[] in = InputReader.read(p); // forward, backward, left, right, sneak, sprint, jump
                if (swap && savedJump.containsKey(id)) {
                    org.bukkit.attribute.AttributeInstance ji = jumpAttribute(p);
                    if (ji != null && ji.getBaseValue() != 0.0) {
                        ji.setBaseValue(0.0); // 리스폰 등으로 초기화됐으면 다시 0 으로
                    }
                }
                double y = p.getLocation().getY();
                double dy = y - lastY.getOrDefault(id, y);
                lastY.put(id, y);
                double vy = (dy - 0.08) * 0.98;

                double f = (in[0] ? 1 : 0) - (in[1] ? 1 : 0);
                double s = (in[3] ? 1 : 0) - (in[2] ? 1 : 0); // 오른쪽 +
                double yaw = Math.toRadians(p.getLocation().getYaw());
                double fx = -Math.sin(yaw), fz = Math.cos(yaw);   // 앞
                double rx = -Math.cos(yaw), rz = -Math.sin(yaw);  // 오른쪽
                double mx = f * fx + s * rx;
                double mz = f * fz + s * rz;
                double len = Math.sqrt(mx * mx + mz * mz);
                // swap 이면: 스페이스 = 웅크리기(느리게), Shift = 점프
                boolean wantSneak = swap ? in[6] : in[4];
                double speed = wantSneak ? sneak : (in[5] ? sprint : walk);
                if (swap && in[6] != p.isSneaking() && !in[4]) {
                    p.setSneaking(in[6]); // 다른 플레이어에게 웅크린 자세로 보이게
                }
                if (jumpCooldown[0] > 0) {
                    jumpCooldown[0]--;
                }
                boolean jumpNow = false;
                if (swap && in[4] && jumpCooldown[0] == 0 && Math.abs(dy) < 0.0001 && p.isOnGround()) {
                    jumpNow = true;
                    jumpCooldown[0] = 10;
                    vy = 0.42;
                }
                double vx = 0, vz = 0;
                if (len > 0.0001) {
                    // 반대 방향: 부호를 뒤집습니다
                    vx = -(mx / len) * speed;
                    vz = -(mz / len) * speed;
                }
                // 입력이 없고 땅 위이면 속도를 건드리지 않아 가만히 서 있게 둡니다
                if (len <= 0.0001 && !jumpNow && Math.abs(dy) < 0.0001) {
                    return;
                }
                p.setVelocity(new Vector(vx, vy, vz));
            }
        }.runTaskTimer(plugin, 0L, 1L);
        smoothTasks.put(id, t);
    }

    /** SMOOTH 상태 정리: 작업 취소 + 원래 걷기 속도로 복구. */
    private void releaseSmooth(UUID id, Player p) {
        BukkitTask t = smoothTasks.remove(id);
        if (t != null) {
            t.cancel();
        }
        lastY.remove(id);
        Float saved = savedWalkSpeed.remove(id);
        if (saved != null && p != null) {
            p.setWalkSpeed(saved);
        }
        Double jump = savedJump.remove(id);
        if (jump != null && p != null) {
            org.bukkit.attribute.AttributeInstance ji = jumpAttribute(p);
            if (ji != null) {
                ji.setBaseValue(jump);
            }
            if (p.isSneaking()) {
                p.setSneaking(false);
            }
        }
    }

    private static final double DEFAULT_JUMP_STRENGTH = 0.42;

    /** 점프력 속성 (Paper 1.21.3 이상: jump_strength). 없으면 null. 리플렉션이라 낮은 API 로도 컴파일됩니다. */
    private static org.bukkit.attribute.AttributeInstance jumpAttribute(Player p) {
        try {
            Object registry = Class.forName("org.bukkit.Registry").getField("ATTRIBUTE").get(null);
            Object attr = Class.forName("org.bukkit.Registry").getMethod("get", org.bukkit.NamespacedKey.class)
                    .invoke(registry, org.bukkit.NamespacedKey.minecraft("jump_strength"));
            if (attr instanceof org.bukkit.attribute.Attribute) {
                return p.getAttribute((org.bukkit.attribute.Attribute) attr);
            }
        } catch (ReflectiveOperationException | LinkageError e) {
            // 지원하지 않음
        }
        return null;
    }

    /** Paper 1.21.3 이상의 Player#getCurrentInput() 을 리플렉션으로 읽습니다 (빌드 API 가 낮아도 컴파일되도록). */
    private static final class InputReader {
        private static java.lang.reflect.Method get;
        private static java.lang.reflect.Method[] keys;
        private static boolean checked;

        static boolean supported() {
            if (!checked) {
                checked = true;
                try {
                    get = Player.class.getMethod("getCurrentInput");
                    Class<?> input = Class.forName("org.bukkit.Input");
                    String[] names = {"isForward", "isBackward", "isLeft", "isRight", "isSneak", "isSprint", "isJump"};
                    keys = new java.lang.reflect.Method[names.length];
                    for (int i = 0; i < names.length; i++) {
                        keys[i] = input.getMethod(names[i]);
                    }
                } catch (ReflectiveOperationException | LinkageError e) {
                    get = null;
                }
            }
            return get != null;
        }

        static boolean[] read(Player p) {
            boolean[] out = new boolean[7];
            try {
                Object input = get.invoke(p);
                for (int i = 0; i < keys.length; i++) {
                    out[i] = (Boolean) keys[i].invoke(input);
                }
            } catch (ReflectiveOperationException e) {
                // 읽지 못하면 입력 없음으로 처리
            }
            return out;
        }
    }

    /** 조작키 반전을 풀니다. (p 는 예전 호출 형태와 맞추기 위한 값으로, 접속 중이 아니면 null) */
    public void releaseReverse(UUID id, Player p) {
        BukkitTask t = reverseTasks.remove(id);
        if (t != null) {
            t.cancel();
        }
        reversed.remove(id);
        releaseSmooth(id, p);
    }

    /** 접속할 때: 예전 버전/비정상 종료 등으로 걷기 속도가 음수로 남았으면 바로잡습니다. */
    public void fixLeftoverSpeed(Player p) {
        if (!savedJump.containsKey(p.getUniqueId())) {
            org.bukkit.attribute.AttributeInstance ji = jumpAttribute(p);
            if (ji != null && ji.getBaseValue() == 0.0) {
                ji.setBaseValue(DEFAULT_JUMP_STRENGTH); // 비정상 종료로 점프력이 0 으로 남았으면 복구
            }
        }
        if (p.getWalkSpeed() <= 0f && !savedWalkSpeed.containsKey(p.getUniqueId())) {
            p.setWalkSpeed(DEFAULT_WALK_SPEED);
        }
    }

    /** 플러그인을 끌 때: 반전 중인 효과를 모두 해제합니다. */
    public void releaseAll() {
        Set<UUID> all = new HashSet<>(reversed);
        all.addAll(smoothTasks.keySet());
        all.addAll(savedWalkSpeed.keySet());
        all.addAll(savedJump.keySet());
        for (UUID id : all) {
            releaseReverse(id, Bukkit.getPlayer(id));
        }
        rootedAnchors.clear();
    }

    public boolean isRooted(UUID id) {
        return rootedAnchors.containsKey(id);
    }

    public Location getAnchor(UUID id) {
        return rootedAnchors.get(id);
    }

    public boolean isReversed(UUID id) {
        return reversed.contains(id);
    }
}
