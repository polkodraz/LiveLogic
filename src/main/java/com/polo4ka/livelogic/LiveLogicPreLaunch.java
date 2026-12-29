package com.polo4ka.livelogic;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public class LiveLogicPreLaunch implements PreLaunchEntrypoint {
    @Override
    public void onPreLaunch() {
        try {
            Path modsDir = FabricLoader.getInstance().getGameDir().resolve("mods");
            Path pf = modsDir.resolve(".livelogic_pending.txt");
            if (!Files.exists(pf)) return;

            for (String line : Files.readAllLines(pf, StandardCharsets.UTF_8)) {
                if (line.startsWith("DISABLE:")) {
                    String name = line.substring(8);
                    Path src = modsDir.resolve(name);
                    if (Files.exists(src)) {
                        Files.move(src, modsDir.resolve(name + ".disabled"), StandardCopyOption.REPLACE_EXISTING);
                    }
                } else if (line.startsWith("DELETE:")) {
                    String name = line.substring(7);
                    Files.deleteIfExists(modsDir.resolve(name));
                }
            }
            Files.deleteIfExists(pf);
        } catch (Exception ignored) {}
    }
}