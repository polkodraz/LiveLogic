package com.polo4ka.livelogic;

import com.google.gson.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

public class LiveLogicMod implements ModInitializer {
    public static Path configPath, modsDir, hotTestDir, shadowDir;
    private static long lastModified = 0L;
    private static int tickCounter = 0;
    public static JsonObject rootConfig = new JsonObject();
    public static boolean modEnabled = true;

    public static final Map<String, Object> activeHotInstances = new ConcurrentHashMap<>();
    private static final Map<String, URLClassLoader> activeClassLoaders = new ConcurrentHashMap<>();
    private static final Map<String, Long> knownJars = new ConcurrentHashMap<>();
    private static final Map<String, Integer> hotReloadCounts = new ConcurrentHashMap<>();
    private static final List<String> lastScanProblems = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void onInitialize() {
        configPath = FabricLoader.getInstance().getConfigDir().resolve("livelogic.json");
        modsDir = FabricLoader.getInstance().getGameDir().resolve("mods");
        hotTestDir = modsDir.resolve("hot_test");
        shadowDir = hotTestDir.resolve(".cache");
        try {
            Files.createDirectories(hotTestDir);
            Files.createDirectories(shadowDir);
            try (var old = Files.list(shadowDir)) { for (var f : old.toList()) Files.deleteIfExists(f); } catch (Exception ignored) {}
        } catch (Exception ignored) {}

        reloadConfig(null, false);
        scanModsFolder(null, false, false);
        DynamicContentManager.init(configPath.getParent(), hotTestDir);

        ServerLifecycleEvents.SERVER_STARTED.register(srv -> {
            scanHotFolder(srv, false);
            DynamicContentManager.reloadAll(srv, false);
        });

        ServerTickEvents.END_SERVER_TICK.register(srv -> {
            if (!modEnabled) return;
            processTickRules(srv);
            if (++tickCounter >= 40) { tickCounter = 0; checkAutoReload(srv); }
        });

        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, be) -> {
            if (!modEnabled || !(world instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return true;
            if (!rootConfig.has("block_rules")) return true;
            String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
            for (var el : rootConfig.getAsJsonArray("block_rules")) {
                var rule = el.getAsJsonObject();
                if (rule.has("block") && rule.get("block").getAsString().equals(blockId)) {
                    if (rule.has("require_shift") && rule.get("require_shift").getAsBoolean() && !sp.isShiftKeyDown()) continue;
                    veinmine(sl, sp, pos, state.getBlock(), sp.getMainHandItem(),
                        rule.has("limit") ? rule.get("limit").getAsInt() : 32,
                        rule.has("drop_multiplier") ? rule.get("drop_multiplier").getAsInt() : 1);
                    break;
                }
            }
            return true;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, env) -> {
            var root = Commands.literal("live")
                .then(Commands.literal("reload").executes(ctx -> {
                    MinecraftServer srv = ctx.getSource().getServer();
                    reloadConfig(srv, true);
                    scanModsFolder(srv, true, false);
                    DynamicContentManager.reloadAll(srv, true);
                    return 1;
                }))
                .then(Commands.literal("checkmods").executes(ctx -> { scanModsFolder(ctx.getSource().getServer(), true, false); return 1; }))
                .then(Commands.literal("badmods").executes(ctx -> { showBadMods(ctx.getSource().getServer()); return 1; }))
                .then(Commands.literal("problems").executes(ctx -> { showBadMods(ctx.getSource().getServer()); return 1; }))
                .then(Commands.literal("hot")
                    .then(Commands.literal("list").executes(ctx -> {
                        if (activeHotInstances.isEmpty()) ctx.getSource().sendSuccess(() -> Lang.lit("\u00a77[LL] [HOT] \u0410\u043a\u0442\u0438\u0432\u043d\u044b\u0445 \u043c\u043e\u0434\u0443\u043b\u0435\u0439 \u043d\u0435\u0442."), false);
                        else activeHotInstances.keySet().forEach(k -> ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7a \u2022 \u00a7e" + k + " \u00a77(x" + hotReloadCounts.getOrDefault(k, 1) + ")"), false));
                        return 1;
                    }))
                    .then(Commands.literal("reload").executes(ctx -> {
                        MinecraftServer srv = ctx.getSource().getServer();
                        knownJars.clear();
                        scanHotFolder(srv, true);
                        DynamicContentManager.reloadAll(srv, true);
                        return 1;
                    }))
                )
                .then(Commands.literal("status").executes(ctx -> {
                    int rules = rootConfig.has("block_rules") ? rootConfig.getAsJsonArray("block_rules").size() : 0;
                    ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7b[LL] \u041f\u0440\u0430\u0432\u0438\u043b: " + rules + " | HOT: " + activeHotInstances.size() + " | Content: " + DynamicContentManager.summary()), false);
                    return 1;
                }))
                .then(Commands.literal("run").then(Commands.argument("action", StringArgumentType.word()).executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayer();
                    if (p != null) executeCustomAction(ctx.getSource().getServer(), p, StringArgumentType.getString(ctx, "action"));
                    return 1;
                })));
            DynamicContentManager.registerSubcommands(root);
            dispatcher.register(root);
        });
    }
    public static void reloadConfig(MinecraftServer server, boolean notify) {
        try {
            if (!Files.exists(configPath)) {
                Files.createDirectories(configPath.getParent());
                Files.writeString(configPath, "{\n  \"block_rules\": [],\n  \"actions\": {}\n}\n", StandardCharsets.UTF_8);
            }
            lastModified = Files.getLastModifiedTime(configPath).toMillis();
            rootConfig = JsonParser.parseString(Files.readString(configPath, StandardCharsets.UTF_8)).getAsJsonObject();
            if (notify && server != null) broadcast(server, "\u00a7a[LL] \u041b\u043e\u0433\u0438\u043a\u0430 \u043e\u0431\u043d\u043e\u0432\u043b\u0435\u043d\u0430 \u0431\u0435\u0437 \u043f\u0435\u0440\u0435\u0437\u0430\u043f\u0443\u0441\u043a\u0430!");
        } catch (Exception e) {
            if (server != null) broadcast(server, "\u00a7c[LL] \u041e\u0448\u0438\u0431\u043a\u0430 JSON: " + e.getMessage());
        }
    }

    private static void checkAutoReload(MinecraftServer server) {
        try {
            if (Files.exists(configPath) && Files.getLastModifiedTime(configPath).toMillis() > lastModified) reloadConfig(server, true);
            scanHotFolder(server, true);
            DynamicContentManager.checkAutoReload(server);
        } catch (Exception ignored) {}
    }

    public static void scanModsFolder(MinecraftServer server, boolean notify, boolean onlyBad) {
        lastScanProblems.clear();
        try {
            if (Files.exists(modsDir)) {
                try (var st = Files.list(modsDir)) {
                    for (var p : st.toList()) {
                        if (!Files.isDirectory(p) && p.getFileName().toString().endsWith(".jar.crashed"))
                            lastScanProblems.add(p.getFileName() + ": \u0432\u044b\u0437\u0432\u0430\u043b \u043a\u0440\u0430\u0448");
                    }
                }
            }
            scanHotFolder(server, notify);
            if (notify && server != null) {
                if (lastScanProblems.isEmpty()) broadcast(server, "\u00a7a[LL] \u0412\u0441\u0435 \u043c\u043e\u0434\u044b \u0432 \u043f\u043e\u0440\u044f\u0434\u043a\u0435!");
                else showBadMods(server);
            }
        } catch (Exception ignored) {}
    }

    public static void showBadMods(MinecraftServer server) {
        if (server == null) return;
        if (lastScanProblems.isEmpty()) broadcast(server, "\u00a7a[LL] \u041f\u0440\u043e\u0431\u043b\u0435\u043c\u043d\u044b\u0445 \u043c\u043e\u0434\u043e\u0432 \u043d\u0435 \u043e\u0431\u043d\u0430\u0440\u0443\u0436\u0435\u043d\u043e.");
        else for (String p : lastScanProblems) broadcast(server, "\u00a7c[LL] " + p);
    }

    private static void scanHotFolder(MinecraftServer server, boolean notify) {
        if (hotTestDir == null || !Files.exists(hotTestDir)) return;
        try (var st = Files.list(hotTestDir)) {
            for (var p : st.toList()) {
                if (Files.isDirectory(p) || !p.toString().endsWith(".jar")) continue;
                String name = p.getFileName().toString();
                long mt = Files.getLastModifiedTime(p).toMillis();
                Long prev = knownJars.get(name);
                if (prev == null || mt > prev) { knownJars.put(name, mt); reloadHotNow(server, p); }
            }
        } catch (Exception ignored) {}
    }

    public static void unloadHotJar(String jarName) { unloadHotJar(null, jarName); }

    public static void unloadHotJar(MinecraftServer server, String jarName) {
        Object inst = activeHotInstances.remove(jarName);
        if (inst != null) { try { inst.getClass().getMethod("onUnload").invoke(inst); } catch (Exception ignored) {} }
        URLClassLoader cl = activeClassLoaders.remove(jarName);
        if (cl != null) { try { cl.close(); } catch (Exception ignored) {} }
        knownJars.remove(jarName);
        if (server != null) broadcast(server, "\u00a7d[LL] [HOT] \u00a7c\u041c\u043e\u0434 \u0432\u044b\u0433\u0440\u0443\u0436\u0435\u043d: \u00a7f" + jarName);
    }

    public static void reloadHotNow(MinecraftServer server, Path jarPath) {
        if (jarPath == null || !Files.exists(jarPath)) return;
        String name = jarPath.getFileName().toString();
        unloadHotJar(null, name);
        try {
            knownJars.put(name, Files.getLastModifiedTime(jarPath).toMillis());
            int patched = LiveLogicEarlyGuard.redefineClassesFromJar(jarPath);
            if (patched > 0 && server != null) broadcast(server, "\u00a7b[LL] [Agent] \u041f\u0430\u0442\u0447 (" + patched + " \u043a\u043b.): \u00a7f" + name);
            Files.createDirectories(shadowDir);
            Path shadowJar = shadowDir.resolve(System.currentTimeMillis() + "_" + name);
            Files.copy(jarPath, shadowJar, StandardCopyOption.REPLACE_EXISTING);

            String entryClass = null;
            try (var jf = new JarFile(shadowJar.toFile())) {
                var fe = jf.getJarEntry("fabric.mod.json");
                if (fe != null) {
                    var mj = JsonParser.parseReader(new InputStreamReader(jf.getInputStream(fe), StandardCharsets.UTF_8)).getAsJsonObject();
                    if (mj.has("entrypoints") && mj.getAsJsonObject("entrypoints").has("main"))
                        entryClass = mj.getAsJsonObject("entrypoints").getAsJsonArray("main").get(0).getAsString();
                }
            }
            URLClassLoader cl = new URLClassLoader(new URL[]{shadowJar.toUri().toURL()}, LiveLogicMod.class.getClassLoader());
            activeClassLoaders.put(name, cl);
            if (entryClass != null) {
                Class<?> cls = cl.loadClass(entryClass);
                Object instance = cls.getDeclaredConstructor().newInstance();
                activeHotInstances.put(name, instance);
                hotReloadCounts.put(name, hotReloadCounts.getOrDefault(name, 0) + 1);
                try { cls.getMethod("onInitialize").invoke(instance); } catch (NoSuchMethodException ignored) {}
            }
            if (server != null) broadcast(server, "\u00a7d[LL] [HOT] \u00a7a\u041c\u043e\u0434 \u0437\u0430\u0433\u0440\u0443\u0436\u0435\u043d \u043d\u0430 \u043b\u0435\u0442\u0443: \u00a7f" + name);
        } catch (Exception e) {
            if (server != null) broadcast(server, "\u00a7c[LL] [HOT] \u041e\u0448\u0438\u0431\u043a\u0430 " + name + ": " + e.getMessage());
        }
    }

    private static int veinmine(ServerLevel level, ServerPlayer player, BlockPos start, Block target, ItemStack tool, int limit, int dropMult) {
        var q = new ArrayDeque<BlockPos>(); var seen = new HashSet<BlockPos>();
        q.add(start); seen.add(start); int count = 0;
        while (!q.isEmpty() && count < limit) {
            BlockPos cur = q.poll();
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dy == 0 && dz == 0) continue;
                BlockPos next = cur.offset(dx, dy, dz);
                if (seen.add(next) && level.getBlockState(next).is(target)) q.add(next);
            }
            if (cur.equals(start)) continue;
            if (!player.isCreative() && tool.isDamageableItem() && tool.getDamageValue() >= tool.getMaxDamage() - 1) break;
            BlockState st = level.getBlockState(cur);
            if (st.is(target)) {
                if (!player.isCreative()) {
                    for (int i = 0; i < dropMult; i++) Block.dropResources(st, level, cur, level.getBlockEntity(cur), player, tool);
                    if (!tool.isEmpty() && tool.isDamageableItem()) tool.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
                }
                level.removeBlock(cur, false); count++;
            }
        }
        return count;
    }

    private static void processTickRules(MinecraftServer server) {
        if (!rootConfig.has("aura")) return;
        var aura = rootConfig.getAsJsonObject("aura");
        if (!aura.has("enabled") || !aura.get("enabled").getAsBoolean()) return;
        double radius = aura.has("magnet_radius") ? aura.get("magnet_radius").getAsDouble() : 0;
        boolean onlyShift = aura.has("require_shift") && aura.get("require_shift").getAsBoolean();
        for (var player : server.getPlayerList().getPlayers()) {
            if (onlyShift && !player.isShiftKeyDown()) continue;
            if (radius > 0 && player.level() instanceof ServerLevel sl) {
                for (var item : sl.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(radius)))
                    if (!item.hasPickUpDelay()) item.setPos(player.getX(), player.getY() + 0.5, player.getZ());
            }
        }
    }

    private static void executeCustomAction(MinecraftServer server, ServerPlayer player, String name) {
        if (!rootConfig.has("actions") || !rootConfig.getAsJsonObject("actions").has(name)) return;
        for (var c : rootConfig.getAsJsonObject("actions").getAsJsonArray(name))
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), c.getAsString().replace("{player}", player.getName().getString()));
    }

    public static void broadcast(MinecraftServer server, String text) {
        if (server != null) server.getPlayerList().broadcastSystemMessage(Component.literal(text), false);
    }
}
