package gw;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.*;
import net.minecraft.item.*;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import java.util.*;

// Real Minecraft entities that exist only on your own client. The winner is drawn first.
public class Games {
    static final String[] NAMES = {"Elytra Race", "Horse Race", "Boat Race", "Zombie Infection",
        "TNT Tag", "Lava Rising", "Spleef", "Star Picker", "Sky Drop"};

    static class Actor {
        Entity body, tile;
        String name;
        double outAt, s, f, u;
        boolean out;
    }

    static final List<Actor> actors = new ArrayList<>();
    static ClientWorld world;
    static Entity hunter;
    static Vec3d origin;
    static double yaw;
    static int game, nextId = -5000, left;
    static long begin, length;
    static String news = "";

    static void start(MinecraftClient c, int g, List<String> players, long ms) {
        clear();
        if (c.world == null || c.player == null) return;
        world = c.world;
        game = g;
        length = ms;
        begin = System.currentTimeMillis();
        news = NAMES[g] + " - go!";
        yaw = Math.toRadians(c.player.getYaw());
        origin = new Vec3d(c.player.getX() - Math.sin(yaw) * 12, c.player.getY(), c.player.getZ() + Math.cos(yaw) * 12);
        int shown = Math.min(players.size(), g < 3 ? 8 : 24);
        for (int i = 0; i < shown; i++) {
            Actor a = new Actor();
            a.name = players.get(i); // index 0 is the winner
            a.outAt = i == 0 ? 2 : 0.95 * (shown - i) / Math.max(1, shown - 1);
            if (g < 3) {
                int lane = (i * 3 + Math.floorMod(players.get(0).hashCode(), 8)) % 8;
                a.s = -12;
                a.f = lane * 2;
                a.u = g == 0 ? 4 : 0;
            } else {
                a.s = (i % 6 - 2.5) * 2.4;
                a.f = (i / 6) * 2.4;
                a.u = (i / 6) * 1.1 + 1;
            }
            EntityType<?> type = g == 0 ? EntityType.ARMOR_STAND : g == 1 ? EntityType.HORSE
                : g == 2 ? EntityType.OAK_BOAT : EntityType.VILLAGER;
            a.body = spawn(type, a.name, a.s, a.f, a.u);
            if (g == 0) {
                wear(a.body, EquipmentSlot.HEAD, Items.PLAYER_HEAD);
                wear(a.body, EquipmentSlot.CHEST, Items.ELYTRA);
            }
            if (g > 3) {
                Item block = g == 4 ? Items.TNT : g == 5 ? Items.MAGMA_BLOCK : g == 6 ? Items.SNOW_BLOCK
                    : g == 7 ? Items.SEA_LANTERN : Items.GLASS;
                a.tile = spawn(EntityType.ARMOR_STAND, null, a.s, a.f, a.u - 2);
                if (a.tile != null) a.tile.setInvisible(true);
                wear(a.tile, EquipmentSlot.HEAD, block);
            }
            actors.add(a);
        }
        if (g == 3) hunter = spawn(EntityType.ZOMBIE, "Patient Zero", -10, 0, 1);
    }

    static Entity spawn(EntityType<?> type, String name, double s, double f, double u) {
        Entity e = type.create(world, SpawnReason.LOAD);
        if (e == null) return null;
        e.setId(nextId--);
        e.setNoGravity(true);
        e.setSilent(true);
        if (name != null) {
            e.setCustomName(Text.literal(name));
            e.setCustomNameVisible(true);
        }
        Vec3d p = at(s, f, u);
        e.refreshPositionAndAngles(p.x, p.y, p.z, (float) Math.toDegrees(yaw) + 180, 0);
        world.addEntity(e);
        return e;
    }

    static void wear(Entity e, EquipmentSlot slot, Item item) {
        if (e instanceof LivingEntity living) living.equipStack(slot, new ItemStack(item));
    }

    // s = sideways, f = away from you, u = up
    static Vec3d at(double s, double f, double u) {
        return origin.add(-Math.cos(yaw) * s - Math.sin(yaw) * f, u, -Math.sin(yaw) * s + Math.cos(yaw) * f);
    }

    static void move(Entity e, double s, double f, double u) {
        if (e == null) return;
        double x = e.getX(), y = e.getY(), z = e.getZ();
        Vec3d p = at(s, f, u);
        e.setPosition(p.x, p.y, p.z);
        e.lastX = e.lastRenderX = x;
        e.lastY = e.lastRenderY = y;
        e.lastZ = e.lastRenderZ = z;
        if (Math.hypot(p.x - x, p.z - z) > 0.02) {
            float turn = (float) Math.toDegrees(Math.atan2(x - p.x, p.z - z));
            e.setYaw(turn);
            e.setBodyYaw(turn);
            e.setHeadYaw(turn);
        }
    }

    static void remove(Entity e) {
        if (e != null && world != null) world.removeEntity(e.getId(), Entity.RemovalReason.DISCARDED);
    }

    static void clear() {
        for (Actor a : actors) {
            remove(a.body);
            remove(a.tile);
        }
        remove(hunter);
        hunter = null;
        actors.clear();
    }

    static void tick(MinecraftClient c) {
        if (actors.isEmpty()) return;
        long t = System.currentTimeMillis() - begin;
        if (c.world != world || t > length + 6000) { clear(); return; }
        double p = Math.min(1, t / (double) length);
        left = 0;
        Actor target = null;
        for (int i = 0; i < actors.size(); i++) {
            Actor a = actors.get(i);
            if (game < 3) {
                double speed = i == 0 ? p : p * (0.72 + 0.03 * ((i * 5) % 8));
                double s = -12 + 24 * Math.max(0, Math.min(1, speed + Math.sin(t / 700.0 + i * 2.1) * 0.08 * (1 - p)));
                move(a.body, s, a.f, a.u + (game == 0 ? Math.sin(t / 300.0 + i) * 0.5 : 0));
                continue;
            }
            if (!a.out && p >= a.outAt) {
                a.out = true;
                news = a.name + " is out!";
                if (a.body != null && game == 3) {
                    news = a.name + " got infected!";
                    remove(a.body);
                    a.body = spawn(EntityType.ZOMBIE, a.name, a.s, a.f, a.u);
                }
                if (a.body != null && game == 4) {
                    world.addParticleClient(ParticleTypes.EXPLOSION_EMITTER, a.body.getX(), a.body.getY() + 1, a.body.getZ(), 0, 0, 0);
                    remove(a.body);
                }
                if (game == 6 || game == 8) { news = a.name + (game == 6 ? " got spleefed!" : " fell!"); remove(a.tile); }
                if (game == 7) remove(a.body);
            }
            if (!a.out) {
                left++;
                if (target == null || a.outAt < target.outAt) target = a;
                move(a.body, a.s + Math.sin(t / 400.0 + i) * 0.6, a.f + Math.cos(t / 500.0 + i) * 0.6, a.u);
            } else if (game == 5 || game == 6 || game == 8) {
                double fall = Math.max(-6, a.u - (p - a.outAt) * length / 250.0);
                move(a.body, a.s, a.f, fall);
                if (game == 5 && a.body != null && t % 3 == 0)
                    world.addParticleClient(ParticleTypes.LAVA, a.body.getX(), a.body.getY(), a.body.getZ(), 0, 0, 0);
            }
        }
        // infected zombies and patient zero run at the next victim
        if (game == 3 && target != null) {
            chase(hunter, target, t, 0);
            for (int i = 0; i < actors.size(); i++)
                if (actors.get(i).out) chase(actors.get(i).body, target, t, i + 1);
        }
    }

    static void chase(Entity z, Actor target, long t, int i) {
        if (z == null || target.body == null) return;
        Vec3d d = z.getEntityPos().subtract(origin);
        double s = -Math.cos(yaw) * d.x - Math.sin(yaw) * d.z, f = -Math.sin(yaw) * d.x + Math.cos(yaw) * d.z;
        double goalS = target.s + Math.sin(i * 2.0) * 1.2, goalF = target.f - 1 + Math.cos(i * 2.0);
        move(z, s + (goalS - s) * 0.08, f + (goalF - f) * 0.08, target.u);
    }
}
