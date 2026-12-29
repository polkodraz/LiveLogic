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

public class ProblemDetailScreen extends Screen {
    private final Screen parent;
    private final String modName;
    private final List problems;
    private final List fixes;
    private final List dupeFiles;

    public ProblemDetailScreen(Screen parent, String modName, List problems, List fixes, List dupeFiles) {
        super(Lang.lit("\u00a7c\u0414\u0438\u0430\u0433\u043d\u043e\u0441\u0442\u0438\u043a\u0430: \u00a7e" + modName));
        this.parent = parent;
        this.modName = modName;
        this.problems = problems;
        this.fixes = fixes;
        this.dupeFiles = dupeFiles;
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        if (dupeFiles != null && dupeFiles.size() > 1) {
            int btnY = this.height - 32 - (dupeFiles.size() * 24);
            for (int i = 0; i < dupeFiles.size(); i++) {
                String targetName = (String) dupeFiles.get(i);
                String shortLabel = targetName.length() > 34 ? targetName.substring(0, 31) + "..." : targetName;
                this.addRenderableWidget(Button.builder(Lang.lit("\u00a7c\u0423\u0434\u0430\u043b\u0438\u0442\u044c: \u00a7f" + shortLabel), btn -> {
                    deleteFileSafe(targetName);
                    if (this.minecraft != null) this.minecraft.setScreen(parent);
                }).bounds(cx - 150, btnY + i * 24, 300, 20).build());
            }
        } else {
            this.addRenderableWidget(Button.builder(Lang.lit("\u00a7c\u0423\u0434\u0430\u043b\u0438\u0442\u044c " + modName), btn -> {
                deleteFileSafe(modName);
                if (this.minecraft != null) this.minecraft.setScreen(parent);
            }).bounds(cx - 150, this.height - 56, 300, 20).build());
        }

        this.addRenderableWidget(Button.builder(Lang.lit("\u041d\u0430\u0437\u0430\u0434 \u043a \u0441\u043f\u0438\u0441\u043a\u0443"), btn -> {
            if (this.minecraft != null) this.minecraft.setScreen(parent);
        }).bounds(cx - 75, this.height - 30, 150, 20).build());
    }

    private void deleteFileSafe(String fileName) {
        Path mods = FabricLoader.getInstance().getGameDir().resolve("mods");
        for (Path p : List.of(mods.resolve(fileName), mods.resolve("hot_test").resolve(fileName), mods.resolve("quarantine").resolve(fileName)) ) {
            if (!Files.exists(p)) continue;
            try {
                Files.deleteIfExists(p);
            } catch (Exception e) {
                try {
                    Path pf = mods.resolve(".livelogic_pending.txt");
                    List lines = Files.exists(pf) ? new ArrayList(Files.readAllLines(pf, StandardCharsets.UTF_8)) : new ArrayList();
                    if (!lines.contains("DELETE:" + fileName)) lines.add("DELETE:" + fileName);
                    Files.write(pf, lines, StandardCharsets.UTF_8);
                } catch (Exception ignored) {}
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        super.render(g, mx, my, delta);
        int cx = this.width / 2;
        g.drawCenteredString(this.font, this.title, cx, 14, 0xFFFFFFFF);
        int y = 38, maxW = Math.min(380, this.width - 40);
        for (int i = 0; i < problems.size(); i++) {
            for (FormattedCharSequence line : this.font.split(Lang.lit("\u00a7c\u2716 \u041f\u0440\u043e\u0431\u043b\u0435\u043c\u0430: \u00a7f" + problems.get(i)), maxW)) {
                g.drawString(this.font, line, cx - maxW / 2, y, 0xFFFFFFFF); y += 12;
            }
            y += 3;
            if (i < fixes.size()) {
                for (FormattedCharSequence line : this.font.split(Lang.lit("\u00a7a\u2714 \u041a\u0430\u043a \u0438\u0441\u043f\u0440\u0430\u0432\u0438\u0442\u044c: \u00a7f" + fixes.get(i)), maxW)) {
                    g.drawString(this.font, line, cx - maxW / 2, y, 0xFFFFFFFF); y += 12;
                }
            }
            y += 8;
        }
    }
}
