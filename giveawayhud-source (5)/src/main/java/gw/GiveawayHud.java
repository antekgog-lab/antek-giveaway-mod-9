package gw;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import java.util.*;
import java.util.regex.*;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class GiveawayHud implements ClientModInitializer {
    static final int MAX = 200;
    static final Pattern PAY = Pattern.compile("^(\\.?\\w{1,16}) paid you \\$\\h*([\\d,.]+)([KMBkmb]?)\\.?$");

    enum Mode { NONE, GIVEAWAY, AUCTION }
    Mode mode = Mode.NONE, last = Mode.NONE;
    boolean paused, openMenu;
    long left, lastTime, prize, min, max, animStart;
    int duration;
    String winner = "";
    int game, entrySecs = 60, gameSecs = 15, limit = 200;
    long given;
    boolean playGame;
    final Map<String, Long> joinedAt = new HashMap<>();
    List<String> rolling = new ArrayList<>();
    final Map<String, Long> paid = new LinkedHashMap<>();   // entrants or bidders
    final Map<String, Long> refunds = new LinkedHashMap<>(); // money to send back
    final Random random = new Random();

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onMessage(message.getString().replaceAll("§.", "").trim());
        });
        ClientTickEvents.END_CLIENT_TICK.register(c -> {
            tick();
            Games.tick(c);
            if (c.currentScreen == null && c.player != null
                    && (openMenu || InputUtil.isKeyPressed(c.getWindow(), GLFW.GLFW_KEY_G))) {
                openMenu = false;
                c.setScreen(new Menu(this));
            }
        });
        HudElementRegistry.addLast(Identifier.of("giveawayhud", "hud"), (ctx, t) -> render(ctx));

        ClientCommandRegistrationCallback.EVENT.register((d, a) -> {
            d.register(literal("gw")
                .then(literal("menu").executes(c -> { openMenu = true; return 1; }))
                .then(literal("start").then(argument("prize", LongArgumentType.longArg(1))
                    .then(argument("seconds", IntegerArgumentType.integer(5)).executes(c -> {
                        if (mode != Mode.NONE) return say("Stop the current one first");
                        prize = LongArgumentType.getLong(c, "prize");
                        return start(Mode.GIVEAWAY, IntegerArgumentType.getInteger(c, "seconds"));
                    }))))
                .then(literal("pause").executes(c -> { paused = !paused; return say(paused ? "Paused" : "Resumed"); }))
                .then(literal("stop").executes(c -> stop()))
                .then(literal("add").then(argument("s", IntegerArgumentType.integer(1))
                    .executes(c -> time(IntegerArgumentType.getInteger(c, "s")))))
                .then(literal("sub").then(argument("s", IntegerArgumentType.integer(1))
                    .executes(c -> time(-IntegerArgumentType.getInteger(c, "s")))))
                .then(literal("redo").executes(c -> last == Mode.NONE ? say("Nothing to redo") : start(last, duration)))
                .then(literal("copy").executes(c -> {
                    if (winner.isEmpty()) return say("No winner yet");
                    MinecraftClient.getInstance().keyboard.setClipboard(winner);
                    return say("Copied " + winner);
                }))
                .then(literal("refunds").executes(c -> {
                    refunds.forEach((n, v) -> say("/pay " + n + " " + v));
                    return say(refunds.size() + " to refund");
                })));

            d.register(literal("auction")
                .then(argument("min", LongArgumentType.longArg(1))
                .then(argument("max", LongArgumentType.longArg(1))
                .then(argument("seconds", IntegerArgumentType.integer(5)).executes(c -> {
                    long lo = LongArgumentType.getLong(c, "min"), hi = LongArgumentType.getLong(c, "max");
                    if (hi < lo) return say("Max must be at least min");
                    if (mode != Mode.NONE) return say("Stop the current one first");
                    min = lo; max = hi;
                    return start(Mode.AUCTION, IntegerArgumentType.getInteger(c, "seconds"));
                })))));
        });
    }

    int say(String s) {
        var p = MinecraftClient.getInstance().player;
        if (p != null) p.sendMessage(Text.literal("[GW] " + s), false);
        return 1;
    }

    int start(Mode m, int seconds) {
        if (mode != Mode.NONE) return say("Stop the current one first");
        if (!refunds.isEmpty()) say("Old refunds still listed:");
        refunds.forEach((n, v) -> say("/pay " + n + " " + v));
        mode = last = m;
        duration = seconds;
        left = seconds * 1000L;
        lastTime = System.currentTimeMillis();
        paused = false;
        winner = "";
        animStart = 0;
        paid.clear();
        Games.clear();
        refunds.clear();
        return say("Started");
    }

    int stop() {
        Games.clear();
        animStart = 0;
        if (mode == Mode.NONE) return say("Nothing running");
        paid.forEach((n, v) -> { if (v > 0) refunds.merge(n, v, Long::sum); });
        mode = Mode.NONE;
        return say("Stopped. Use /gw refunds to see who to pay back");
    }

    int time(int s) {
        left = Math.max(1000, left + s * 1000L);
        return say("Time changed");
    }

    void onMessage(String msg) {
        Matcher m = PAY.matcher(msg);
        if (mode == Mode.NONE || !m.matches()) return;
        String name = m.group(1);
        double n = Double.parseDouble(m.group(2).replace(",", ""));
        String unit = m.group(3).toUpperCase();
        n *= unit.equals("K") ? 1e3 : unit.equals("M") ? 1e6 : unit.equals("B") ? 1e9 : 1;
        long amount = (long) n;
        if (amount < 1) return;

        if (paused) { refunds.merge(name, amount, Long::sum); return; }
        if (mode == Mode.GIVEAWAY) {
            if (paid.containsKey(name) || paid.size() >= limit) refunds.merge(name, amount, Long::sum);
            else join(name, amount);
        } else {
            long total = paid.merge(name, amount, Long::sum); // paying again raises your bid
            if (total >= max) finish();
        }
    }

    void join(String name, long amount) {
        paid.put(name, amount);
        joinedAt.put(name, System.currentTimeMillis());
    }

    void addBots() {
        if (mode != Mode.GIVEAWAY) { say("Start a giveaway first"); return; }
        for (int i = 0, n = paid.size(); i < 10 && paid.size() < limit; i++) join("*Bot" + (n + i + 1), 0);
    }

    static String money(long v) {
        if (v >= 1_000_000_000) return v / 100_000_000 / 10.0 + "B";
        if (v >= 1_000_000) return v / 100_000 / 10.0 + "M";
        return v >= 1000 ? v / 100 / 10.0 + "K" : "" + v;
    }

    String leader() {
        String best = "";
        long high = min - 1;
        for (var e : paid.entrySet())
            if (e.getValue() > high) { best = e.getKey(); high = e.getValue(); }
        return best;
    }

    void tick() {
        long now = System.currentTimeMillis();
        if (mode != Mode.NONE && !paused) {
            left -= now - lastTime;
            if (left <= 0) finish();
        }
        lastTime = now;
    }

    void finish() {
        rolling = new ArrayList<>(paid.keySet());
        if (mode == Mode.GIVEAWAY) {
            winner = rolling.isEmpty() ? "" : rolling.get(random.nextInt(rolling.size()));
        } else {
            winner = leader();
            paid.forEach((n, v) -> { if (!n.equals(winner)) refunds.merge(n, v, Long::sum); });
        }
        playGame = mode == Mode.GIVEAWAY;
        if (playGame && !winner.isEmpty()) {
            rolling.remove(winner);
            Collections.shuffle(rolling);
            rolling.add(0, winner);
            if (!winner.startsWith("*")) given += prize;
        }
        mode = Mode.NONE;
        if (winner.isEmpty()) say("No winner");
        else {
            animStart = System.currentTimeMillis();
            if (playGame) Games.start(MinecraftClient.getInstance(), game, rolling, winner, gameSecs * 1000L);
        }
    }

    void render(DrawContext ctx) {
        var client = MinecraftClient.getInstance();
        var font = client.textRenderer;
        int w = ctx.getScaledWindowWidth(), h = ctx.getScaledWindowHeight();

        boolean give = mode == Mode.GIVEAWAY, on = mode != Mode.NONE;
        long sec = (left + 999) / 1000, now = System.currentTimeMillis();
        List<Map.Entry<String, Long>> list = new ArrayList<>(paid.entrySet());
        if (give) Collections.reverse(list);
        else list.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        int rows = on ? Math.min(8, list.size()) : 0, x = w - 154, bottom = on ? 96 + rows * 12 : 36;
        ctx.fill(x - 1, 3, w - 3, bottom + 1, 0xFFFFAA00);
        ctx.fillGradient(x, 4, w - 4, bottom, 0xF0201438, 0xF00C0C14);
        ctx.fillGradient(x, 4, w - 4, 19, 0xFFB8408A, 0xFF6A35C0);
        ctx.drawCenteredTextWithShadow(font, "Antek's Giveaways", x + 75, 8, 0xFFFFE066);
        if (!on) ctx.drawCenteredTextWithShadow(font, "Press G", x + 75, 24, 0xFFAAAAAA);
        else {
            var matrices = ctx.getMatrices();
            matrices.pushMatrix();
            matrices.translate(x + 6, 24);
            matrices.scale(2f, 2f);
            ctx.drawTextWithShadow(font, String.format("%d:%02d", sec / 60, sec % 60), 0, 0, paused ? 0xFFFF7777 : 0xFFFFFFFF);
            matrices.popMatrix();
            ctx.drawTextWithShadow(font, paused ? "PAUSED" : "LIVE", x + 102, 28, 0xFFFF5555);
            ctx.drawTextWithShadow(font, give ? "Prize $" + money(prize) : "Bid $" + money(min) + "-" + money(max), x + 6, 45, 0xFF55FF55);
            ctx.fill(x + 6, 56, x + 144, 59, 0xFF333333);
            ctx.fill(x + 6, 56, x + 6 + (int) (138 * Math.min(1, left / (duration * 1000.0))), 59, 0xFFFFAA00);
            ctx.drawTextWithShadow(font, give ? "WHO PAID " + paid.size() + "/" + limit : "TOP BIDS", x + 6, 64, 0xFFFFAA00);
            for (int i = 0; i < rows; i++) {
                var e = list.get(i);
                String info = "$" + money(e.getValue());
                if (i % 2 == 0) ctx.fill(x + 3, 75 + i * 12, x + 147, 87 + i * 12, 0x30FFFFFF);
                ctx.drawTextWithShadow(font, font.trimToWidth(e.getKey(), 100), x + 6, 77 + i * 12, 0xFFFFFFFF);
                ctx.drawTextWithShadow(font, info, x + 144 - font.getWidth(info), 77 + i * 12, 0xFF55FF55);
            }
            ctx.drawTextWithShadow(font, "Given away: $" + money(given), x + 6, 82 + rows * 12, 0xFFAAAAAA);
        }

        if (animStart == 0) return;
        long t = System.currentTimeMillis() - animStart - (playGame ? gameSecs * 1000L : 0);
        if (t > 6000) return;
        if (t < 0) {
            ctx.drawCenteredTextWithShadow(font, Games.NAMES[game] + (game < 3 ? "" : " - " + Games.left + " left"), w / 2, 12, 0xFFFFD700);
            ctx.drawCenteredTextWithShadow(font, Games.news, w / 2, 24, 0xFFFFFFFF);
            return;
        }
        ctx.fill(w / 2 - 90, h / 4 - 8, w / 2 + 90, h / 4 + 28, 0xE0101018);
        ctx.drawCenteredTextWithShadow(font, "WINNER!", w / 2, h / 4, 0xFFFFD700);
        ctx.drawCenteredTextWithShadow(font, winner, w / 2, h / 4 + 13, 0xFFFFFFFF);
        int[] colors = {0xFFFF5555, 0xFF55FF55, 0xFF5599FF, 0xFFFFFF55, 0xFFFF55FF};
        for (int i = 0; i < 100; i++) {
            int y = (int) ((t * (40 + i % 60) / 1000 + i * 13) % h);
            ctx.fill((i * 97) % w, y, (i * 97) % w + 3, y + 5, colors[i % 5]);
        }
    }
}
