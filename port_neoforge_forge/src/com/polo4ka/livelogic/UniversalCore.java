package com.polo4ka.livelogic;

import com.google.gson.*;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.polo4ka.livelogic.client.ModManagerScreen;
import com.polo4ka.livelogic.client.QuarantineReportScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

public class UniversalCore {
    public static boolean modEnabled = true;
    public static JsonObject rootConfig = new JsonObject();
    public static final Map<String, Object> activeHotInstances = new ConcurrentHashMap<>();
    private static boolean reportShown = false;

    public static void init() { LiveLogicEarlyGuard.runEarlyCheck(); reloadConfig(null, false); }

    public static void reloadConfig(MinecraftServer server, boolean notify) {
        try {
            Path cfg = Paths.get("config", "livelogic.json");
            if (!Files.exists(cfg)) {
                Files.createDirectories(cfg.getParent());
                Files.writeString(cfg, "{\n  \"block_rules\": [],\n  \"actions\": {}\n}\n", StandardCharsets.UTF_8);
            }
            rootConfig = JsonParser.parseString(Files.readString(cfg, StandardCharsets.UTF_8)).getAsJsonObject();
            if (notify && server != null) server.getPlayerList().broadcastSystemMessage(Lang.lit("\u00a7a[LL] \u041b\u043e\u0433\u0438\u043a\u0430 \u043e\u0431\u043d\u043e\u0432\u043b\u0435\u043d\u0430 \u0431\u0435\u0437 \u043f\u0435\u0440\u0435\u0437\u0430\u043f\u0443\u0441\u043a\u0430!"), false);
        } catch (Exception ignored) {}
    }

    public static void scanModsFolder(MinecraftServer server, boolean notify, boolean onlyBad) {
        LiveLogicEarlyGuard.runEarlyCheck();
        if (notify && server != null) server.getPlayerList().broadcastSystemMessage(Lang.lit("\u00a7a[LL] \u0412\u0441\u0435 \u043c\u043e\u0434\u044b \u0432 \u043f\u043e\u0440\u044f\u0434\u043a\u0435!"), false);
    }
    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("live")
            .then(Commands.literal("status").executes(ctx -> {
                int rules = rootConfig.has("block_rules") ? rootConfig.getAsJsonArray("block_rules").size() : 0;
                ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7b[LL] \u041f\u0440\u0430\u0432\u0438\u043b: " + rules + " | HOT: " + activeHotInstances.size() + (LiveLogicEarlyGuard.getInst() != null ? " | \u00a7aAgent: \u0412\u041a\u041b" : " | \u00a77Agent: \u0412\u042b\u041a\u041b")), false);
                return 1;
            }))
            .then(Commands.literal("reload").executes(ctx -> { reloadConfig(ctx.getSource().getServer(), true); return 1; }))
            .then(Commands.literal("checkmods").executes(ctx -> { scanModsFolder(ctx.getSource().getServer(), true, false); return 1; }))
            .then(Commands.literal("hot").then(Commands.literal("reload").executes(ctx -> {
                LiveLogicEarlyGuard.ensureAgentAttached();
                if (LiveLogicEarlyGuard.getInst() != null) {
                    try {
                        Path hotDir = Paths.get("mods", "hot_test");
                        if (Files.exists(hotDir)) {
                            try (var s = Files.list(hotDir)) {
                                for (Path p : s.filter(x -> x.toString().endsWith(".jar")).toList()) {
                                    int r = LiveLogicEarlyGuard.redefineClassesFromJar(p);
                                    ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7b[LL] [Agent] \u041f\u0430\u0442\u0447 \u043f\u0440\u0438\u043c\u0435\u043d\u0451\u043d (" + r + " \u043a\u043b.): \u00a7f" + p.getFileName()), false);
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }
                return 1;
            })))
            .then(Commands.literal("run").then(Commands.argument("action", StringArgumentType.word()).executes(ctx -> {
                String act = StringArgumentType.getString(ctx, "action");
                if (rootConfig.has("actions") && rootConfig.getAsJsonObject("actions").has(act)) {
                    for (JsonElement el : rootConfig.getAsJsonObject("actions").getAsJsonArray(act)) {
                        ctx.getSource().getServer().getCommands().performPrefixedCommand(ctx.getSource().getServer().createCommandSourceStack(), el.getAsString());
                    }
                }
                return 1;
            })))
        );
    }

    public static void onScreenInit(Screen screen) {
        if (!reportShown && screen instanceof TitleScreen) {
            reportShown = true;
            Path rep = Paths.get("mods", "quarantine", "last_report.txt");
            if (Files.exists(rep)) {
                try {
                    List<String[]> items = new ArrayList<>();
                    for (String line : Files.readAllLines(rep, StandardCharsets.UTF_8)) {
                        String[] p = line.split("\\|", 3);
                        if (p.length == 3) items.add(p);
                    }
                    Files.deleteIfExists(rep);
                    if (!items.isEmpty()) { Minecraft.getInstance().setScreen(new QuarantineReportScreen(screen, items)); return; }
                } catch (Exception ignored) {}
            }
        }
        if (screen instanceof PauseScreen || screen instanceof TitleScreen) {
            try {
                Button btn = Button.builder(Lang.lit("\u00a7bLiveLogic: \u041c\u043e\u0434\u044b"), b -> Minecraft.getInstance().setScreen(new ModManagerScreen(screen)))
                    .bounds(screen.width / 2 - 102, screen instanceof PauseScreen ? screen.height / 4 + 120 : screen.height / 4 + 132, 204, 20).build();
                for (Method m : Screen.class.getDeclaredMethods()) {
                    if (m.getParameterCount() == 1 && m.getParameterTypes()[0].isAssignableFrom(Button.class)) {
                        m.setAccessible(true); m.invoke(screen, btn); break;
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    @SuppressWarnings("unchecked")
    public static void hookEventBus(String busClassName, String screenEventClass, String cmdEventClass) {
        try {
            Class<?> busCls = Class.forName(busClassName);
            Object bus = busCls.getField("EVENT_BUS").get(null);
            Method addListener = null;
            for (Method m : bus.getClass().getMethods()) {
                if (m.getName().equals("addListener") && m.getParameterCount() == 2 && m.getParameterTypes()[0] == Class.class) { addListener = m; break; }
            }
            if (addListener == null) return;
            try {
                Class<?> scrEv = Class.forName(screenEventClass);
                Consumer<Object> scrCb = ev -> { try { onScreenInit((Screen) ev.getClass().getMethod("getScreen").invoke(ev)); } catch (Exception ignored) {} };
                addListener.invoke(bus, scrEv, scrCb);
            } catch (Throwable ignored) {}
            try {
                Class<?> cmdEv = Class.forName(cmdEventClass);
                Consumer<Object> cmdCb = ev -> { try { registerCommands((CommandDispatcher) ev.getClass().getMethod("getDispatcher").invoke(ev)); } catch (Exception ignored) {} };
                addListener.invoke(bus, cmdEv, cmdCb);
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }
}