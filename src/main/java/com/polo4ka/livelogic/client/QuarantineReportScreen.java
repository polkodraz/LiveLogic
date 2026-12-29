package com.polo4ka.livelogic.client;
import com.polo4ka.livelogic.Lang;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class QuarantineReportScreen extends Screen {
    private final Screen nextScreen;
    private final List items = new ArrayList();

    public QuarantineReportScreen(Screen nextScreen, List reportLines) {
        super(Lang.lit("\u00a7c\u00a7l[LiveLogic \u0417\u0430\u0449\u0438\u0442\u0430] \u041e\u0442\u0431\u0440\u043e\u0448\u0435\u043d\u043d\u044b\u0435 \u043c\u043e\u0434\u044b"));
        this.nextScreen = nextScreen;
        for (Object obj : reportLines) {
            String[] parts = ((String) obj).split("\\|", 3);
            if (parts.length == 3) items.add(parts);
        }
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = this.height - 32;

        this.addRenderableWidget(Button.builder(Lang.lit("\u00a7c\u0423\u0434\u0430\u043b\u0438\u0442\u044c \u044d\u0442\u0438 \u043c\u043e\u0434\u044b"), btn -> {
            deleteQuarantined();
            clearReportAndClose();
        }).bounds(cx - 185, y, 118, 20).build());

        this.addRenderableWidget(Button.builder(Lang.lit("\u00a7a\u0417\u0430\u043a\u0440\u044b\u0442\u044c \u0438 \u0438\u0433\u0440\u0430\u0442\u044c"), btn -> {
            clearReportAndClose();
        }).bounds(cx - 60, y, 120, 20).build());

        this.addRenderableWidget(Button.builder(Lang.lit("\u00a7e\u0417\u0430\u043a\u0440\u044b\u0442\u044c Minecraft"), btn -> {
            clearReportFileOnly();
            if (this.minecraft != null) this.minecraft.stop();
        }).bounds(cx + 67, y, 118, 20).build());
    }

    private Path getQuarDir() {
        return FabricLoader.getInstance().getGameDir().resolve("mods").resolve("quarantine");
    }

    private void deleteQuarantined() {
        try {
            Path qd = getQuarDir();
            for (Object obj : items) {
                String[] p = (String[]) obj;
                Files.deleteIfExists(qd.resolve(p[0]));
            }
        } catch (Exception ignored) {}
    }

    private void clearReportFileOnly() {
        try { Files.deleteIfExists(getQuarDir().resolve("last_report.txt")); } catch (Exception ignored) {}
    }

    private void clearReportAndClose() {
        clearReportFileOnly();
        if (this.minecraft != null) this.minecraft.setScreen(nextScreen);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        int cx = this.width / 2;
        g.drawCenteredString(this.font, this.title, cx, 12, 0xFFFFFFFF);
        g.drawCenteredString(this.font, Lang.lit("\u00a77\u0418\u0433\u0440\u0430 \u0441\u043f\u0430\u0441\u0435\u043d\u0430 \u043e\u0442 \u0432\u044b\u043b\u0435\u0442\u0430 \u2014 \u044d\u0442\u0438 \u043c\u043e\u0434\u044b \u043f\u0435\u0440\u0435\u043d\u0435\u0441\u0435\u043d\u044b \u0432 mods/quarantine:"), cx, 26, 0xFFFFFFFF);

        int y = 46;
        int maxW = Math.min(390, this.width - 30);

        for (Object obj : items) {
            if (y > this.height - 65) break;
            String[] p = (String[]) obj;
            g.drawString(this.font, Lang.lit("\u00a7e\u25cf " + p[0]), cx - maxW / 2, y, 0xFFFFFFFF);
            y += 12;
            for (FormattedCharSequence line : this.font.split(Lang.lit("  \u00a7c\u041f\u0440\u0438\u0447\u0438\u043d\u0430: \u00a7f" + p[1]), maxW)) {
                g.drawString(this.font, line, cx - maxW / 2, y, 0xFFFFFFFF);
                y += 11;
            }
            for (FormattedCharSequence line : this.font.split(Lang.lit("  \u00a7a\u041a\u0430\u043a \u0438\u0441\u043f\u0440\u0430\u0432\u0438\u0442\u044c: \u00a7f" + p[2]), maxW)) {
                g.drawString(this.font, line, cx - maxW / 2, y, 0xFFFFFFFF);
                y += 11;
            }
            y += 8;
        }
    }
}
