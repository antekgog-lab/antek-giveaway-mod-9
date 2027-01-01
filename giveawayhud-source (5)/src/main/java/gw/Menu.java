package gw;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import java.util.function.IntConsumer;

public class Menu extends Screen {
    private final GiveawayHud g;
    private TextFieldWidget prize, min, max;
    private ButtonWidget main;

    Menu(GiveawayHud g) {
        super(Text.literal("Giveaway Menu"));
        this.g = g;
    }

    private int left() { return width / 2 - 150; }
    private int top() { return height / 2 - 115; }

    @Override
    protected void init() {
        int x = left(), y = top();
        button(x + 8, y + 22, 20, "<", () -> g.game = (g.game + 8) % 9);
        button(x + 272, y + 22, 20, ">", () -> g.game = (g.game + 1) % 9);
        slider(x + 8, y + 48, "Entry time", "s", 10, 600, g.entrySecs, v -> g.entrySecs = v);
        slider(x + 104, y + 48, "Game", "s", 5, 60, g.gameSecs, v -> g.gameSecs = v);
        slider(x + 200, y + 48, "Max", "", 1, 200, g.limit, v -> g.limit = v);
        prize = box(x + 48, y + 74, 130, "200M");
        min = box(x + 48, y + 98, 60, "1k");
        max = box(x + 118, y + 98, 60, "50k");
        button(x + 186, y + 97, 106, "Start auction", () -> {
            long lo = number(min), hi = number(max);
            if (lo < 1 || hi < lo) g.say("Check the min and max");
            else if (g.mode != GiveawayHud.Mode.NONE) g.say("Stop the current one first");
            else { g.min = lo; g.max = hi; g.start(GiveawayHud.Mode.AUCTION, g.entrySecs); close(); }
        });
        main = button(x + 8, y + 122, 284, "START GIVEAWAY", () -> {
            if (g.mode != GiveawayHud.Mode.NONE) { g.paused = false; g.left = 0; close(); }
            else if (number(prize) < 1) g.say("Type a prize");
            else { g.prize = number(prize); g.start(GiveawayHud.Mode.GIVEAWAY, g.entrySecs); close(); }
        });
        button(x + 8, y + 148, 92, "+30 seconds", () -> g.time(30));
        button(x + 104, y + 148, 92, "-30 seconds", () -> g.time(-30));
        button(x + 200, y + 148, 92, "Test +10", g::addBots);
        button(x + 8, y + 172, 92, "Pause", () -> g.paused = !g.paused);
        button(x + 104, y + 172, 92, "\u00a7cCancel", g::stop);
        button(x + 200, y + 172, 92, "Redo", () -> {
            if (g.last != GiveawayHud.Mode.NONE) g.start(g.last, g.duration);
        });
        button(x + 8, y + 196, 284, "Copy last winner", () -> {
            if (!g.winner.isEmpty()) {
                client.keyboard.setClipboard(g.winner);
                g.say("Copied " + g.winner);
            }
        });
    }

    private ButtonWidget button(int x, int y, int w, String label, Runnable action) {
        return addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> action.run())
            .dimensions(x, y, w, 20).build());
    }

    private TextFieldWidget box(int x, int y, int w, String value) {
        var field = new TextFieldWidget(textRenderer, x, y, w, 18, Text.literal(value));
        field.setText(value);
        return addDrawableChild(field);
    }

    private void slider(int x, int y, String label, String unit, int lo, int hi, int now, IntConsumer set) {
        addDrawableChild(new SliderWidget(x, y, 92, 20, Text.literal(label + ": " + now + unit), (now - lo) / (double) (hi - lo)) {
            private int current() { return lo + (int) Math.round(value * (hi - lo)); }
            @Override
            protected void updateMessage() { setMessage(Text.literal(label + ": " + current() + unit)); }
            @Override
            protected void applyValue() { set.accept(current()); }
        });
    }

    private long number(TextFieldWidget field) {
        String s = field.getText().trim().toLowerCase().replace(",", "").replace("$", "");
        double unit = s.endsWith("k") ? 1e3 : s.endsWith("m") ? 1e6 : s.endsWith("b") ? 1e9 : 1;
        if (unit > 1) s = s.substring(0, s.length() - 1);
        try {
            return (long) (Double.parseDouble(s) * unit);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        int x = left(), y = top();
        ctx.fill(x - 2, y - 2, x + 302, y + 224, 0xFF000000);
        ctx.fill(x, y, x + 300, y + 222, 0xFF3A3A3A);
        ctx.fill(x + 32, y + 22, x + 268, y + 42, 0xFF151515);
        ctx.fill(x + 186, y + 72, x + 292, y + 94, 0xFF151515);
        main.setMessage(Text.literal(g.mode == GiveawayHud.Mode.NONE ? "\u00a7eSTART GIVEAWAY"
            : "\u00a7eEND ENTRIES NOW (" + g.paid.size() + " joined)"));
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawTextWithShadow(textRenderer, "Antek's Giveaways", x + 8, y + 8, 0xFFFFD700);
        ctx.drawCenteredTextWithShadow(textRenderer, Games.NAMES[g.game], width / 2, y + 28, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, "Prize", x + 8, y + 79, 0xFFFFAA00);
        ctx.drawTextWithShadow(textRenderer, "Bids", x + 8, y + 103, 0xFFFFAA00);
        ctx.drawTextWithShadow(textRenderer, "Given: " + GiveawayHud.money(g.given), x + 192, y + 79, 0xFF55FF55);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
