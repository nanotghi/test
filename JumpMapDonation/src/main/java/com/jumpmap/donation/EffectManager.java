package com.jumpmap.donation;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionData;
import org.bukkit.potion.PotionType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

public class EffectManager {

    private final JavaPlugin plugin;
    private final Random random = new Random();

    // 구속된 플레이어의 고정 좌표
    private final Map<UUID, Location> rootedAnchors = new HashMap<>();
    // 조작키 반전이 적용 중인 플레이어
    private final Map<UUID, Boolean> reversedPlayers = new HashMap<>();
    // 해제용 타이머 (효과가 겹치면 더 늦게 끝나는 쪽으로 갱신)
    private final Map<UUID, BukkitTask> rootTasks = new HashMap<>();
    private final Map<UUID, Long> rootEnds = new HashMap<>();
    private final Map<UUID, BukkitTask> reverseTasks = new HashMap<>();
    private final Map<UUID, Long> reverseEnds = new HashMap<>();
    // 진행 중인 '불운의 1분' 예약 작업
    private final Map<UUID, List<BukkitTask>> badLuckTasks = new HashMap<>();
    // 제자리 걸음(복귀 텔레포트) 예약 작업
    private final Map<UUID, BukkitTask> walkTasks = new HashMap<>();

    // '디버프 제거' 로 지워지는 나쁜 포션 효과 (신/구 이름 모두)
    private static final Set<String> HARMFUL_EFFECTS = new HashSet<>(Arrays.asList(
            "SLOW", "SLOWNESS", "SLOW_DIGGING", "MINING_FATIGUE", "CONFUSION", "NAUSEA",
            "BLINDNESS", "HUNGER", "WEAKNESS", "POISON", "WITHER", "LEVITATION",
            "UNLUCK", "BAD_LUCK", "DARKNESS", "BAD_OMEN", "HARM", "INSTANT_DAMAGE",
            "INFESTED", "OOZING", "WEAVING", "WIND_CHARGED", "RAID_OMEN", "TRIAL_OMEN"));

    public EffectManager(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /** 한 번 정해진 효과. 같은 효과를 여러 플레이어에게 적용할 때 씁니다. */
    public static final class Plan {
        private final String name;
        private final Consumer<Player> action;

        Plan(String name, Consumer<Player> action) {
            this.name = name;
            this.action = action;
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
                return planItemGive();
            case BAD_LUCK_MINUTE:
                return planBadLuckMinute();
            case WALK_IN_PLACE:
                return planWalkInPlace();
            case DEBUFF: {
                DebuffType type = DebuffType.pickRandom(enabledDebuffs(), random);
                if (type == null) {
                    plugin.getLogger().warning("settings.debuffs 에서 켜져 있는 디버프가 없습니다.");
                    return null;
                }
                Roll roll = rollDebuff(type);
                return new Plan("디버프: " + roll.label, roll.action);
            }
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

    /** 한 번 뽑힌 디버프(필요하면 지속시간 포함). 모든 플레이어에게 똑같이 적용하려고 미리 정해 둡니다. */
    private static final class Roll {
        final String label;
        final Consumer<Player> action;

        Roll(String label, Consumer<Player> action) {
            this.label = label;
            this.action = action;
        }
    }

    private Roll rollDebuff(DebuffType type) {
        switch (type) {
            case HEALTH_DOWN:
                // 체력 1칸 = 2 HP
                return new Roll(type.getDisplayName(),
                        p -> p.setHealth(Math.max(0.0, p.getHealth() - 1.0)));
            case BIND: {
                int seconds = plugin.getConfig().getInt("settings.bind.duration-seconds", 5);
                return new Roll(type.getDisplayName(), p -> bind(p, seconds));
            }
            case POISON:
                return new Roll(type.getDisplayName(), p -> p.addPotionEffect(new PotionEffect(PotionEffectType.POISON,
                        plugin.getConfig().getInt("settings.poison.duration-seconds", 8) * 20,
                        plugin.getConfig().getInt("settings.poison.amplifier", 1))));
            case BLINDNESS:
                return new Roll(type.getDisplayName(), p -> p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS,
                        plugin.getConfig().getInt("settings.blindness.duration-seconds", 10) * 20, 0)));
            case HUNGER_DOWN:
                // 배고픔 1칸 = 2 food point
                return new Roll(type.getDisplayName(), p -> p.setFoodLevel(Math.max(0, p.getFoodLevel() - 1)));
            case REVERSE_CONTROLS:
                return new Roll(type.getDisplayName(), this::reverseControls);
            default:
                return new Roll(type.getDisplayName(), p -> { });
        }
    }

    // 불운의 1분: 10초 간격 6회, 매번 (켜져 있는 디버프 + 밀치기) 중 랜덤. 전원이 같은 순서로 받습니다.
    private Plan planBadLuckMinute() {
        List<DebuffType> types = enabledDebuffs();
        boolean withKnockback = plugin.getConfig().getBoolean("settings.bad-luck-minute.include-knockback", true);
        if (types.isEmpty() && !withKnockback) {
            plugin.getLogger().warning("불운의 1분: 적용할 수 있는 디버프가 없습니다.");
            return null;
        }

        int count = Math.max(1, plugin.getConfig().getInt("settings.bad-luck-minute.count", 6));
        long intervalTicks = Math.max(1, plugin.getConfig().getInt("settings.bad-luck-minute.interval-seconds", 10)) * 20L;

        List<Roll> rolls = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int pick = random.nextInt(types.size() + (withKnockback ? 1 : 0));
            if (pick < types.size()) {
                rolls.add(rollDebuff(types.get(pick)));
            } else {
                rolls.add(new Roll("밀치기", this::knockback));
            }
        }

        return new Plan("불운의 1분", player -> {
            UUID id = player.getUniqueId();
            cancelBadLuck(id);
            List<BukkitTask> tasks = new ArrayList<>();
            for (int i = 0; i < rolls.size(); i++) {
                Roll roll = rolls.get(i);
                Runnable run = () -> {
                    if (player.isOnline() && !player.isDead()) {
                        roll.action.accept(player);
                    }
                };
                if (i == 0) {
                    run.run(); // 첫 회차는 바로
                } else {
                    tasks.add(plugin.getServer().getScheduler().runTaskLater(plugin, run, intervalTicks * i));
                }
            }
            badLuckTasks.put(id, tasks);
        });
    }

    // 제자리 걸음: 후원을 받은 순간의 위치를 기억해 두었다가, 3~30초 랜덤 뒤에 그 위치로 텔레포트
    private Plan planWalkInPlace() {
        int min = Math.max(1, plugin.getConfig().getInt("settings.walk-in-place.min-seconds", 3));
        int max = Math.max(min, plugin.getConfig().getInt("settings.walk-in-place.max-seconds", 30));
        int seconds = min + random.nextInt(max - min + 1);

        return new Plan("제자리 걸음 " + seconds + "초", player -> {
            UUID id = player.getUniqueId();
            Location saved = player.getLocation().clone();
            cancelWalkInPlace(id);
            walkTasks.put(id, plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                walkTasks.remove(id);
                if (player.isOnline() && !player.isDead()) {
                    player.teleport(saved);
                    player.setFallDistance(0f);
                }
            }, seconds * 20L));
        });
    }

    private void cancelWalkInPlace(UUID id) {
        BukkitTask t = walkTasks.remove(id);
        if (t != null) {
            t.cancel();
        }
    }

    private void cancelBadLuck(UUID id) {
        List<BukkitTask> tasks = badLuckTasks.remove(id);
        if (tasks != null) {
            for (BukkitTask t : tasks) {
                t.cancel();
            }
        }
    }

    // 아이템 지급: 아래 5가지 중 랜덤으로 1개 (포션은 효과가 아니라 물약 아이템으로 지급)
    // 낚시대(내구도 1), 화염저항 물약, 느린낙하 물약, 엔더진주, 네더라이트 갑옷(내구도 1)
    private static final int ITEM_GIVE_KINDS = 5;

    private Plan planItemGive() {
        int pick = random.nextInt(ITEM_GIVE_KINDS); // 전원이 같은 아이템을 받도록 한 번만 뽑음
        String name;
        switch (pick) {
            case 0: name = "낚시대"; break;
            case 1: name = "화염저항 물약"; break;
            case 2: name = "느린낙하 물약"; break;
            case 3: name = "엔더진주"; break;
            default: name = "네더라이트 갑옷"; break;
        }
        return new Plan("아이템 지급: " + name, player -> giveItem(player, pick));
    }

    @SuppressWarnings("deprecation")
    private void giveItem(Player player, int pick) {
        PlayerInventory inv = player.getInventory();
        switch (pick) {
            case 0:
                giveStack(player, durabilityOne(Material.FISHING_ROD));
                break;
            case 1:
                giveStack(player, potion(PotionType.FIRE_RESISTANCE));
                break;
            case 2:
                giveStack(player, potion(PotionType.SLOW_FALLING));
                break;
            case 3:
                giveStack(player, new ItemStack(Material.ENDER_PEARL, 1));
                break;
            default: {
                // 갑옷 한 세트: 비어 있는 칸에는 바로 착용, 이미 입고 있으면 인벤토리로
                ItemStack helmet = durabilityOne(Material.NETHERITE_HELMET);
                ItemStack chest = durabilityOne(Material.NETHERITE_CHESTPLATE);
                ItemStack legs = durabilityOne(Material.NETHERITE_LEGGINGS);
                ItemStack boots = durabilityOne(Material.NETHERITE_BOOTS);
                if (isEmpty(inv.getHelmet())) inv.setHelmet(helmet); else giveStack(player, helmet);
                if (isEmpty(inv.getChestplate())) inv.setChestplate(chest); else giveStack(player, chest);
                if (isEmpty(inv.getLeggings())) inv.setLeggings(legs); else giveStack(player, legs);
                if (isEmpty(inv.getBoots())) inv.setBoots(boots); else giveStack(player, boots);
                break;
            }
        }
    }

    @SuppressWarnings("deprecation")
    private static ItemStack potion(PotionType type) {
        ItemStack stack = new ItemStack(Material.POTION, 1);
        PotionMeta meta = (PotionMeta) stack.getItemMeta();
        meta.setBasePotionData(new PotionData(type));
        stack.setItemMeta(meta);
        return stack;
    }

    private static boolean isEmpty(ItemStack stack) {
        return stack == null || stack.getType() == Material.AIR;
    }

    /** 내구도가 딱 1 남은 아이템 (최대 내구도 - 1 만큼 손상). */
    private static ItemStack durabilityOne(Material material) {
        ItemStack stack = new ItemStack(material, 1);
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof Damageable) {
            ((Damageable) meta).setDamage(Math.max(0, material.getMaxDurability() - 1));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** 인벤토리가 가득 차면 발밑에 떨어뜨립니다. */
    private void giveStack(Player player, ItemStack stack) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
        for (ItemStack rest : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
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

    // 디버프 제거: 나쁜 포션 효과 전부 + 구속/제자리 걸음/조작키 반전 + 진행 중인 불운의 1분 해제
    // (화염저항, 느린낙하 같은 좋은 효과는 그대로 둡니다)
    private void clearDebuffs(Player player) {
        UUID id = player.getUniqueId();

        for (PotionEffect effect : new ArrayList<>(player.getActivePotionEffects())) {
            @SuppressWarnings("deprecation")
            String name = effect.getType().getName();
            if (name != null && HARMFUL_EFFECTS.contains(name.toUpperCase())) {
                player.removePotionEffect(effect.getType());
            }
        }

        cancelBadLuck(id);
        cancelWalkInPlace(id);
        release(id, rootTasks, rootEnds);
        rootedAnchors.remove(id);
        release(id, reverseTasks, reverseEnds);
        reversedPlayers.remove(id);
    }

    private static void release(UUID id, Map<UUID, BukkitTask> tasks, Map<UUID, Long> ends) {
        BukkitTask t = tasks.remove(id);
        if (t != null) {
            t.cancel();
        }
        ends.remove(id);
    }

    private void knockback(Player player) {
        double strength = plugin.getConfig().getDouble("settings.knockback.strength", 1.5);
        Vector direction = player.getLocation().getDirection().setY(0);
        if (direction.lengthSquared() < 1.0E-6) {
            // 정확히 위/아래를 보고 있으면 방향이 없으니 임의의 수평 방향
            double angle = random.nextDouble() * Math.PI * 2;
            direction = new Vector(Math.cos(angle), 0, Math.sin(angle));
        }
        direction = direction.normalize().multiply(-strength);
        direction.setY(0.5);
        player.setVelocity(direction);
    }

    // 구속: 일정 시간 위치 고정 (시야 회전은 허용). 겹치면 더 늦게 끝나는 쪽 기준.
    private void bind(Player player, int seconds) {
        UUID id = player.getUniqueId();
        long end = System.currentTimeMillis() + seconds * 1000L;

        if (!rootedAnchors.containsKey(id)) {
            rootedAnchors.put(id, player.getLocation().clone());
        }
        Long prevEnd = rootEnds.get(id);
        if (prevEnd != null && prevEnd > end) {
            return;
        }
        release(id, rootTasks, rootEnds);
        rootEnds.put(id, end);
        rootTasks.put(id, plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            rootedAnchors.remove(id);
            rootTasks.remove(id);
            rootEnds.remove(id);
        }, seconds * 20L));
    }

    // 조작키 반전: 수평 이동 방향 반전
    private void reverseControls(Player player) {
        UUID id = player.getUniqueId();
        int seconds = plugin.getConfig().getInt("settings.reverse-controls.duration-seconds", 8);
        long end = System.currentTimeMillis() + seconds * 1000L;

        reversedPlayers.put(id, true);
        Long prevEnd = reverseEnds.get(id);
        if (prevEnd != null && prevEnd > end) {
            return;
        }
        release(id, reverseTasks, reverseEnds);
        reverseEnds.put(id, end);
        reverseTasks.put(id, plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            reversedPlayers.remove(id);
            reverseTasks.remove(id);
            reverseEnds.remove(id);
        }, seconds * 20L));
    }

    public boolean isRooted(UUID id) {
        return rootedAnchors.containsKey(id);
    }

    public Location getAnchor(UUID id) {
        return rootedAnchors.get(id);
    }

    public boolean isReversed(UUID id) {
        return reversedPlayers.containsKey(id);
    }
}
