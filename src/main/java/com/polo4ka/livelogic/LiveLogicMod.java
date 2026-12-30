package com.polo4ka.livelogic;
import com.polo4ka.livelogic.Lang;

import com.google.gson.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionResult;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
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
import java.util.jar.JarFile;

public class LiveLogicMod implements ModInitializer {
    private static Path configPath;
    private static Path modsDir;
    private static Path hotTestDir;
    private static Path shadowDir;
    private static long lastModified = 0L;
    private static JsonObject rootConfig = new JsonObject();
    public static boolean modEnabled = true;
    private static boolean isBusy = false;
    private static int tickCounter = 0;

    private static final Map knownJars = new HashMap();
    private static final Map activeHotInstances = new HashMap();
    private static final Map activeLoaders = new HashMap();
    private static final Map hotErrorCounts = new HashMap();
    private static final Map hotReloadCounts = new HashMap();

    @Override
    public void onInitialize() {
        LiveLogicEarlyGuard.ensureAgentAttached();
        configPath = FabricLoader.getInstance().getConfigDir().resolve("livelogic.json");
        modsDir = FabricLoader.getInstance().getGameDir().resolve("mods");
        hotTestDir = modsDir.resolve("hot_test");
        shadowDir = hotTestDir.resolve(".cache");
        try {
            Files.createDirectories(hotTestDir);
            Files.createDirectories(shadowDir);
            try (var oldCache = Files.list(shadowDir)) { for (var f : oldCache.toList()) Files.deleteIfExists(f); } catch (Exception ignored) {}
        } catch (Exception ignored) {}

        reloadConfig(null, false);
        scanModsFolder(null, false, false);

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("live")
                .then(Commands.literal("reload").executes(ctx -> {
                    reloadConfig(ctx.getSource().getServer(), true);
                    scanModsFolder(ctx.getSource().getServer(), true, false);
                    return 1;
                }))
                .then(Commands.literal("checkmods").executes(ctx -> {
                    scanModsFolder(ctx.getSource().getServer(), true, false);
                    return 1;
                }))
                .then(Commands.literal("badmods").executes(ctx -> {
                    showBadMods(ctx.getSource().getServer());
                    return 1;
                }))
                .then(Commands.literal("problems").executes(ctx -> {
                    showBadMods(ctx.getSource().getServer());
                    return 1;
                }))
                .then(Commands.literal("hot")
                    .then(Commands.literal("list").executes(ctx -> {
                        if (activeHotInstances.isEmpty()) {
                            ctx.getSource().sendSuccess(() -> Lang.lit("\u00a77[LL] [HOT] \u0410\u043a\u0442\u0438\u0432\u043d\u044b\u0445 \u043c\u043e\u0434\u0443\u043b\u0435\u0439 \u043d\u0435\u0442."), false);
                        } else {
                            ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7d[LL] [HOT] \u0410\u043a\u0442\u0438\u0432\u043d\u044b:"), false);
                            for (var k : activeHotInstances.keySet()) {
                                int rel = (int) hotReloadCounts.getOrDefault(k, 1);
                                ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7a \u2022 \u00a7e" + k + " \u00a77(\u043f\u0435\u0440\u0435\u0437\u0430\u0433\u0440\u0443\u0437\u043e\u043a: " + rel + ")"), false);
                            }
                        }
                        return 1;
                    }))
                    .then(Commands.literal("reload").executes(ctx -> {
                        knownJars.clear();
                        scanModsFolder(ctx.getSource().getServer(), true, false);
                        return 1;
                    }))
                )
                .then(Commands.literal("status").executes(ctx -> {
                    int rules = rootConfig.has("block_rules") ? rootConfig.getAsJsonArray("block_rules").size() : 0;
                    ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7b[LL] \u041f\u0440\u0430\u0432\u0438\u043b: " + rules + " | HOT: " + activeHotInstances.size() + (LiveLogicEarlyGuard.getInst() != null ? " | \u00a7aAgent: \u0412\u041a\u041b" : " | \u00a77Agent: \u0412\u042b\u041a\u041b")), false);
                    return 1;
                }))
                .then(Commands.literal("run").then(Commands.argument("action", StringArgumentType.word()).executes(ctx -> {
                    String actionName = StringArgumentType.getString(ctx, "action");
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player != null) executeCustomAction(ctx.getSource().getServer(), player, actionName);
                    return 1;
                })))
            );
        });

                ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (modEnabled) {
                server.execute(() -> showBadModsAlertOnly(server));
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            tickCounter++;
            if (tickCounter % 20 == 0) {
                checkAutoReload(server);
                scanModsFolder(server, false, false);
            }
            if (modEnabled && tickCounter % 5 == 0) processTickRules(server);
            for (Object entryObj : new ArrayList(activeHotInstances.entrySet()) ) {
                Map.Entry entry = (Map.Entry) entryObj;
                String modFile = (String) entry.getKey();
                Object inst = entry.getValue();
                try {
                    Method m = inst.getClass().getMethod("onServerTick", MinecraftServer.class);
m.invoke(inst, server);
                    hotErrorCounts.put(modFile, 0);
                } catch (NoSuchMethodException ignored) {
                } catch (Throwable t) {
                    Throwable root = t.getCause() != null ? t.getCause() : t;
                    int errs = ((int) hotErrorCounts.getOrDefault(modFile, 0)) + 1;
                    hotErrorCounts.put(modFile, errs);
                    if (errs >= 3) {
                        unloadHotJar(modFile);
                        try { Files.move(hotTestDir.resolve(modFile), hotTestDir.resolve(modFile + ".crashed"), StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
                        String loc = root.getStackTrace().length > 0 ? " (" + root.getStackTrace()[0].getFileName() + ":" + root.getStackTrace()[0].getLineNumber() + ")" : "";
                        broadcast(server, "\u00a7c[LL] \u041e\u0441\u0442\u0430\u043d\u043e\u0432\u043b\u0435\u043d \u00a7e" + modFile + "\u00a7c: \u00a7f" + root.getClass().getSimpleName() + loc);
                    }
                }
            }
        });

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (modEnabled && !world.isClientSide() && player instanceof ServerPlayer sp && world instanceof ServerLevel sl) {
                dispatchHotEvent(sl.getServer(), "onEntityHit", new Class[]{ServerPlayer.class, net.minecraft.world.entity.Entity.class}, new Object[]{sp, entity});
            }
            return InteractionResult.PASS;
        });

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (modEnabled && !world.isClientSide() && player instanceof ServerPlayer sp && world instanceof ServerLevel sl) {
                dispatchHotEvent(sl.getServer(), "onItemUse", new Class[]{ServerPlayer.class, ItemStack.class}, new Object[]{sp, player.getItemInHand(hand)});
            }
            return InteractionResult.PASS;
        });

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
            if (!modEnabled || isBusy || world.isClientSide()) return;
            if (world instanceof ServerLevel sl && player instanceof ServerPlayer spPlayer) {
                dispatchHotEvent(sl.getServer(), "onBlockBreak", new Class[]{ServerPlayer.class, BlockPos.class, BlockState.class}, new Object[]{spPlayer, pos, state});
            }
            if (!(world instanceof ServerLevel level) || !(player instanceof ServerPlayer sp)) return;
            if (!rootConfig.has("block_rules")) return;

            for (var el : rootConfig.getAsJsonArray("block_rules")) {
                var rule = el.getAsJsonObject();
                if (!rule.has("enabled") || !rule.get("enabled").getAsBoolean()) continue;
                if (rule.has("require_shift") && rule.get("require_shift").getAsBoolean() && !sp.isShiftKeyDown()) continue;
                if (!matchesBlock(state, rule.get("match").getAsString())) continue;

                int veinLimit = rule.has("vein_limit") ? rule.get("vein_limit").getAsInt() : 1;
                int dropMult = rule.has("drop_multiplier") ? rule.get("drop_multiplier").getAsInt() : 1;
                String msg = rule.has("message") ? rule.get("message").getAsString() : "";

                isBusy = true;
                try {
                    ItemStack tool = sp.getMainHandItem();
                    if (dropMult > 1 && !sp.isCreative()) {
                        for (int i = 1; i < dropMult; i++) Block.dropResources(state, level, pos, blockEntity, sp, tool);
                    }
                    int extra = veinLimit > 1 ? mineChain(level, sp, pos, state.getBlock(), tool, veinLimit - 1, dropMult) : 0;
                    if (!msg.isEmpty()) sp.displayClientMessage(Lang.lit(msg.replace("{count}", String.valueOf(extra + 1))), true);
                } finally { isBusy = false; }
                break;
            }
        });
    }
    private static Map collectModIds() {
        var map = new HashMap();
        if (!Files.exists(modsDir)) return map;
        try (var files = Files.list(modsDir)) {
            for (var p : files.toList()) {
                if (!p.toString().endsWith(".jar")) continue;
                try (var jar = new JarFile(p.toFile()) ) {
                    var entry = jar.getJarEntry("fabric.mod.json");
                    if (entry != null) {
                        var json = JsonParser.parseReader(new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)).getAsJsonObject();
                        if (json.has("id")) {
                            String id = json.get("id").getAsString();
                            List list = (List) map.computeIfAbsent(id, k -> new ArrayList());
                            list.add(p.getFileName().toString());
                        }
                    }
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return map;
    }

        private static void showBadModsAlertOnly(MinecraftServer server) {
        if (server == null) return;
        String currentMc = getMcVersion();
        var modIdsMap = collectModIds();
        var badList = new ArrayList();

        for (Object objEntry : modIdsMap.entrySet()) {
            Map.Entry entry = (Map.Entry) objEntry;
            List files = (List) entry.getValue();
            if (!"midnightlib".equals(entry.getKey()) && !"placeholder-api".equals(entry.getKey()) && files.size() > 1) {
                badList.add("\u0414\u0443\u0431\u043b\u0438\u043a\u0430\u0442 '" + entry.getKey() + "' (" + String.join(", ", files) + ")");
            }
        }

        for (var dir : List.of(modsDir, hotTestDir)) {
            if (!Files.exists(dir)) continue;
            try (var files = Files.list(dir)) {
                for (var p : files.toList()) {
                    if (Files.isDirectory(p)) continue;
                    String name = p.getFileName().toString();
                    if (name.endsWith(".jar.disabled") || name.endsWith(".jar.crashed")) {
                        badList.add(name + " (\u043e\u0442\u043a\u043b\u044e\u0447\u0451\u043d/\u0443\u043f\u0430\u043b)");
                    } else if (name.endsWith(".jar")) {
                        var probs = analyzeJarProblems(p, currentMc, dir.equals(hotTestDir));
                        if (!probs.isEmpty()) {
                            badList.add(name + " \u2014 " + probs.get(0));
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        if (!badList.isEmpty()) {
            broadcast(server, "\u00a7c\u00a7l[LiveLogic \u0417\u0430\u0449\u0438\u0442\u0430] \u041e\u0431\u043d\u0430\u0440\u0443\u0436\u0435\u043d\u044b \u043f\u0440\u043e\u0431\u043b\u0435\u043c\u043d\u044b\u0435 \u043c\u043e\u0434\u044b (" + badList.size() + "):");
            for (Object item : badList) {
                broadcast(server, "\u00a7c \u2022 \u00a7e" + item);
            }
            broadcast(server, "\u00a77\u0414\u0435\u0442\u0430\u043b\u0438: \u00a7eEsc -> LiveLogic: \u041c\u043e\u0434\u044b");
        }
    }
    private static void showBadMods(MinecraftServer server) {
        if (server == null) return;
        String currentMc = getMcVersion();
        int badCount = 0;
        var modIdsMap = collectModIds();

        broadcast(server, "\u00a76[LL] \u041f\u0440\u043e\u0432\u0435\u0440\u043a\u0430 \u043c\u043e\u0434\u043e\u0432...");

        for (Object objEntry : modIdsMap.entrySet()) { Map.Entry entry = (Map.Entry) objEntry;
            String modId = (String) entry.getKey();
            List files = (List) entry.getValue();
            if (!"midnightlib".equals(entry.getKey()) && !"placeholder-api".equals(entry.getKey()) && files.size() > 1) {
                badCount++;
                broadcast(server, "\u00a7c \u2022 \u0414\u0443\u0431\u043b\u0438\u043a\u0430\u0442 \u043c\u043e\u0434\u0430 \u00a7e'" + modId + "'\u00a7c: \u043d\u0430\u0439\u0434\u0435\u043d\u043e " + files.size() + " \u0444\u0430\u0439\u043b\u0430 (" + String.join(", ", files) + ")");
                broadcast(server, "   \u00a7a-> \u041e\u0441\u0442\u0430\u0432\u044c \u0442\u043e\u043b\u044c\u043a\u043e \u043e\u0434\u043d\u0443 \u0432\u0435\u0440\u0441\u0438\u044e \u0438 \u0443\u0434\u0430\u043b\u0438 \u043b\u0438\u0448\u043d\u044e\u044e.");
            }
        }

        for (var dir : List.of(modsDir, hotTestDir)) {
            if (!Files.exists(dir)) continue;
            try (var files = Files.list(dir)) {
                for (var p : files.toList()) {
                    if (Files.isDirectory(p)) continue;
                    String name = p.getFileName().toString();
                    if (name.endsWith(".jar.disabled") || name.endsWith(".jar.crashed")) {
                        badCount++;
                        String tag = name.endsWith(".crashed") ? "\u0423\u043f\u0430\u043b \u043f\u0440\u0438 \u0437\u0430\u043f\u0443\u0441\u043a\u0435" : "\u0417\u0430\u0431\u043b\u043e\u043a\u0438\u0440\u043e\u0432\u0430\u043d \u0432 hot_test";
                        broadcast(server, "\u00a7c \u2022 \u00a7e" + name + " \u00a77(" + tag + ")");
                        for (var pr : analyzeJarProblems(p, currentMc, true)) broadcast(server, "   \u00a7c-> " + pr);
                    } else if (name.endsWith(".jar")) {
                        var probs = analyzeJarProblems(p, currentMc, dir.equals(hotTestDir));
                        if (!probs.isEmpty()) {
                            badCount++;
                            String folder = dir.equals(hotTestDir) ? "mods/hot_test" : "mods";
                            broadcast(server, "\u00a7c \u2022 \u00a7e" + name + " \u00a77(\u0432 \u043f\u0430\u043f\u043a\u0435 " + folder + ")");
                            for (var pr : probs) broadcast(server, "   \u00a7c-> " + pr);
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        if (badCount == 0) {
            broadcast(server, "\u00a7a[LL] \u0412\u0441\u0435 \u043c\u043e\u0434\u044b \u0432 \u043f\u043e\u0440\u044f\u0434\u043a\u0435!");
        } else {
            broadcast(server, "\u00a7e[LL] \u041d\u0430\u0439\u0434\u0435\u043d\u043e \u043f\u0440\u043e\u0431\u043b\u0435\u043c: \u00a7c" + badCount);
        }
    }
        private static List analyzeJarProblems(Path jarPath, String currentMc, boolean isHot) {
        var problems = new ArrayList();
        try (var jar = new JarFile(jarPath.toFile()) ) {
            var fabricEntry = jar.getJarEntry("fabric.mod.json");
            var forgeEntry = jar.getJarEntry("META-INF/mods.toml");
            var neoEntry = jar.getJarEntry("META-INF/neoforge.mods.toml");

            if (fabricEntry == null) {
                if (neoEntry != null || forgeEntry != null) {
                    problems.add("\u042d\u0442\u043e \u043c\u043e\u0434 \u0434\u043b\u044f Forge/NeoForge (\u043d\u0443\u0436\u043d\u0430 Fabric-\u0432\u0435\u0440\u0441\u0438\u044f).");
                } else {
                    problems.add("\u041d\u0435\u0442 fabric.mod.json (\u043d\u0435 \u044f\u0432\u043b\u044f\u0435\u0442\u0441\u044f Fabric-\u043c\u043e\u0434\u043e\u043c).");
                }
                return problems;
            }

                        var modJson = JsonParser.parseReader(new InputStreamReader(jar.getInputStream(fabricEntry), StandardCharsets.UTF_8)).getAsJsonObject();

            if (modJson.has("id")) {
                String id = modJson.get("id").getAsString();
                if (!id.equals("midnightlib") && !id.equals("placeholder-api")) {
                    List dupes = (List) collectModIds().get(id);
                    if (dupes != null && dupes.size() > 1) {
                        problems.add("\u041d\u0430\u0439\u0434\u0435\u043d \u0434\u0443\u0431\u043b\u0438\u043a\u0430\u0442 \u043c\u043e\u0434\u0430 '" + id + "' (" + String.join(", ", dupes) + ") \u2014 \u0443\u0434\u0430\u043b\u0438 \u043e\u0434\u0438\u043d \u0438\u0437 \u043d\u0438\u0445!");
                    }
                }
            }

            if (modJson.has("depends") && modJson.get("depends").isJsonObject()) {
                var depsObj = modJson.getAsJsonObject("depends");
                boolean wrongMc = false;
                if (depsObj.has("minecraft")) {
                    String reqVer = depsObj.get("minecraft").toString().replace("\"", "");
                    if (!isMcVersionCompatible(currentMc, reqVer)) {
                        String mid = modJson.has("id") ? modJson.get("id").getAsString() : "";
                        boolean isLoaded = !mid.isEmpty() && FabricLoader.getInstance().isModLoaded(mid);
                        if (!isLoaded) {
                            wrongMc = true;
                            problems.add("\u041c\u043e\u0434 \u0434\u043b\u044f \u0434\u0440\u0443\u0433\u043e\u0439 \u0432\u0435\u0440\u0441\u0438\u0438 Minecraft: " + reqVer + " (\u0441\u0435\u0439\u0447\u0430\u0441 " + currentMc + ").");
                        }
                    }
                }
                if (!wrongMc) {
                    for (var dep : depsObj.entrySet()) {
                        String depId = dep.getKey();
                        String reqVer = dep.getValue().toString().replace("\"", "");
                        if (depId.equals("minecraft") || depId.equals("java") || depId.equals("fabricloader")) continue;
                        var depMod = FabricLoader.getInstance().getModContainer(depId);
                        if (depMod.isEmpty()) {
                            problems.add("\u041d\u0435 \u0445\u0432\u0430\u0442\u0430\u0435\u0442 \u0431\u0438\u0431\u043b\u0438\u043e\u0442\u0435\u043a\u0438 '" + depId + "' (" + reqVer + ").");
                        } else if (!isMcVersionCompatible(depMod.get().getMetadata().getVersion().getFriendlyString(), reqVer)) {
                            if (depId.equals("fabric-api") || depId.startsWith("fabric-")) {
                                problems.add("\u041c\u043e\u0434 \u043f\u043e\u0434 \u0441\u0442\u0430\u0440\u0443\u044e \u0432\u0435\u0440\u0441\u0438\u044e \u0438\u0433\u0440\u044b (\u0442\u0440\u0435\u0431\u0443\u0435\u0442 " + depId + " " + reqVer + ").");
                            } else {
                                problems.add("\u041d\u0435 \u0442\u0430 \u0432\u0435\u0440\u0441\u0438\u044f '" + depId + "' (\u043d\u0443\u0436\u043d\u0430 " + reqVer + ").");
                            }
                        }
                    }
                }
            }

            if (modJson.has("breaks") && modJson.get("breaks").isJsonObject()) {
                for (var br : modJson.getAsJsonObject("breaks").entrySet()) {
                    String conflictId = br.getKey();
                    String badVer = br.getValue().toString().replace("\"", "");
                    var loadedMod = FabricLoader.getInstance().getModContainer(conflictId);
                    if (loadedMod.isPresent()) {
                        String installedVer = loadedMod.get().getMetadata().getVersion().getFriendlyString();
                        if (isMcVersionCompatible(installedVer, badVer)) {
                            problems.add("\u041a\u043e\u043d\u0444\u043b\u0438\u043a\u0442\u0443\u0435\u0442 \u0441 \u043c\u043e\u0434\u043e\u043c '" + conflictId + "' (\u0432\u0435\u0440\u0441\u0438\u044f " + installedVer + ", \u0437\u0430\u043f\u0440\u0435\u0449\u0435\u043d\u0430 " + badVer + ").");
                        }
                    }
                }
            }

                        if (isHot && LiveLogicEarlyGuard.getInst() == null && modJson.has("mixins") && modJson.getAsJsonArray("mixins").size() > 0) {
                problems.add("\u0418\u0441\u043f\u043e\u043b\u044c\u0437\u0443\u0435\u0442 Mixin (\u0440\u0430\u0431\u043e\u0442\u0430\u0435\u0442 \u0442\u043e\u043b\u044c\u043a\u043e \u0432 mods \u0441 \u043f\u0435\u0440\u0435\u0437\u0430\u043f\u0443\u0441\u043a\u043e\u043c).");
            }
        } catch (Exception e) {
            problems.add("\u0410\u0440\u0445\u0438\u0432 \u043f\u043e\u0432\u0440\u0435\u0436\u0434\u0451\u043d: " + e.getClass().getSimpleName());
        }
        return problems;
    }

    private static String getMcVersion() {
        return FabricLoader.getInstance().getModContainer("minecraft")
            .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("1.21.11");
    }
    private static void scanModsFolder(MinecraftServer server, boolean reportAll, boolean onlyBad) {
        String currentMc = getMcVersion();
        for (var dir : List.of(modsDir, hotTestDir)) {
            if (!Files.exists(dir)) continue;
            try (var files = Files.list(dir)) {
                for (var jarPath : files.toList()) {
                    if (Files.isDirectory(jarPath) || !jarPath.toString().endsWith(".jar")) continue;
                    try {
                        long modTime = Files.getLastModifiedTime(jarPath).toMillis();
                        String key = jarPath.toAbsolutePath().toString();
                        boolean isNewOrUpdated = !knownJars.containsKey(key) || ((Long) knownJars.get(key)) != modTime;
                        knownJars.put(key, modTime);
                        if (!isNewOrUpdated && !reportAll) continue;
                        inspectAndGuardJar(server, jarPath, currentMc, dir.equals(hotTestDir), server != null, onlyBad);
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
        }
    }

    private static void inspectAndGuardJar(MinecraftServer server, Path jarPath, String currentMc, boolean tryHotRun, boolean notify, boolean onlyBad) {
        String fileName = jarPath.getFileName().toString();
        var problems = analyzeJarProblems(jarPath, currentMc, tryHotRun);

        if (!problems.isEmpty()) {
            if (tryHotRun) {
                try {
                    Files.move(jarPath, hotTestDir.resolve(fileName + ".disabled"), StandardCopyOption.REPLACE_EXISTING);
                    knownJars.remove(jarPath.toAbsolutePath().toString());
                } catch (Exception ignored) {}
            }
            if (notify && server != null) {
                broadcast(server, "\u00a7c\u00a7l[LL] \u2716 \u041c\u043e\u0434 \u041d\u0415 \u043f\u043e\u0434\u043e\u0448\u0451\u043b: \u00a7e" + fileName);
                for (var p : problems) broadcast(server, "\u00a7c \u2022 \u041f\u0440\u043e\u0431\u043b\u0435\u043c\u0430: \u00a7f" + p);
                broadcast(server, "\u00a7b\u041f\u043e\u0434\u0441\u043a\u0430\u0437\u043a\u0430: \u00a7f\u0437\u0430\u0439\u0434\u0438 \u0432 \u00a7eEsc -> LiveLogic: \u041c\u043e\u0434\u044b -> \u041f\u0440\u043e\u0431\u043b\u0435\u043c\u043d\u044b\u0435 -> ? \u0418\u043d\u0444\u043e \u00a7f(\u0438\u043b\u0438 ModMenu -> LiveLogic), \u0447\u0442\u043e\u0431\u044b \u0443\u0432\u0438\u0434\u0435\u0442\u044c \u043a\u0430\u043a \u0438\u0441\u043f\u0440\u0430\u0432\u0438\u0442\u044c!");
            }
            return;
        }

        if (tryHotRun) {
            try (var jar = new JarFile(jarPath.toFile()) ) {
                var fabricEntry = jar.getJarEntry("fabric.mod.json");
                if (fabricEntry != null) {
                                var modJson = JsonParser.parseReader(new InputStreamReader(jar.getInputStream(fabricEntry), StandardCharsets.UTF_8)).getAsJsonObject();

            if (modJson.has("id")) {
                String id = modJson.get("id").getAsString();
                if (!id.equals("midnightlib") && !id.equals("placeholder-api")) {
                    List dupes = (List) collectModIds().get(id);
                    if (dupes != null && dupes.size() > 1) {
                        problems.add("\u041d\u0430\u0439\u0434\u0435\u043d \u0434\u0443\u0431\u043b\u0438\u043a\u0430\u0442 \u043c\u043e\u0434\u0430 '" + id + "' (" + String.join(", ", dupes) + ") \u2014 \u0443\u0434\u0430\u043b\u0438 \u043e\u0434\u0438\u043d \u0438\u0437 \u043d\u0438\u0445!");
                    }
                }
            }
                    runHotJarSafely(server, jarPath, modJson, fileName);
                }
            } catch (Exception ignored) {}
        } else if (notify && server != null && !onlyBad) {
            broadcast(server, "\u00a7a[LL] \u2714 \u041e\u041a: \u00a7f" + fileName);
        }
    }

    private static final Object HOT_LOCK = new Object();
    private static final Map<String, List<URLClassLoader>> allHotLoaders = new HashMap<>();

    private static void runHotJarSafely(MinecraftServer server, Path jarPath, JsonObject modJson, String fileName) {
        synchronized (HOT_LOCK) {
            if (!Files.exists(jarPath) || !jarPath.toString().endsWith(".jar")) return;
            try {
                unloadHotJar(null, fileName);
                Path shadowCopy = shadowDir.resolve(System.currentTimeMillis() + "_" + fileName);
                Files.copy(jarPath, shadowCopy, StandardCopyOption.REPLACE_EXISTING);
                LiveLogicEarlyGuard.ensureAgentAttached();
                boolean hasMain = modJson.has("entrypoints") && modJson.getAsJsonObject("entrypoints").has("main");
                if (LiveLogicEarlyGuard.getInst() != null && !hasMain) {
                    int red = LiveLogicEarlyGuard.redefineClassesFromJar(jarPath);
                    if (server != null) broadcast(server, red > 0 ? "\u00a7b[LL] [Agent] \u041f\u0430\u0442\u0447 \u043f\u0440\u0438\u043c\u0435\u043d\u0451\u043d (" + red + " \u043a\u043b.): \u00a7f" + fileName : "\u00a7e[LL] [Agent] \u041a\u043b\u0430\u0441\u0441 \u0435\u0449\u0451 \u043d\u0435 \u043e\u0442\u043a\u0440\u044b\u0432\u0430\u043b\u0441\u044f");
                    return;
                }
                if (!hasMain) return;
                var epEl = modJson.getAsJsonObject("entrypoints").getAsJsonArray("main").get(0);
                String entryClass = epEl.isJsonObject() ? epEl.getAsJsonObject().get("value").getAsString() : epEl.getAsString();
                URL[] urls = new URL[]{ shadowCopy.toUri().toURL() };
                var loader = new URLClassLoader(urls, LiveLogicMod.class.getClassLoader());
                Object instance = Class.forName(entryClass, true, loader).getDeclaredConstructor().newInstance();
                if (instance instanceof ModInitializer init) init.onInitialize();
                activeHotInstances.put(fileName, instance);
                hotErrorCounts.put(fileName, 0);
                int relCount = ((int) hotReloadCounts.getOrDefault(fileName, 0)) + 1;
                hotReloadCounts.put(fileName, relCount);
                if (server != null) { try { instance.getClass().getMethod("onLoad", MinecraftServer.class).invoke(instance, server); } catch (Exception ignored) {} }
                activeLoaders.put(fileName, loader);
                allHotLoaders.computeIfAbsent(fileName, k -> new ArrayList<>()).add(loader);
                if (server != null) broadcast(server, "\u00a7d[LL] [HOT] \u00a7a\u041c\u043e\u0434 \u0432\u043a\u043b\u044e\u0447\u0451\u043d: \u00a7f" + fileName);
            } catch (Throwable t) {
                try { Files.move(jarPath, hotTestDir.resolve(fileName + ".crashed"), StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
            }
        }
    }

    public static void reloadHotNow(MinecraftServer server, Path jarPath) {
        synchronized (HOT_LOCK) {
            if (jarPath == null || !Files.exists(jarPath) || !jarPath.toString().endsWith(".jar")) return;
            try {
                knownJars.put(jarPath.toAbsolutePath().toString(), Files.getLastModifiedTime(jarPath).toMillis());
            } catch (Exception ignored) {}
            inspectAndGuardJar(server, jarPath, getMcVersion(), true, true, false);
        }
    }

    public static void unloadHotJar(String fileName) { unloadHotJar(null, fileName); }
    public static void unloadHotJar(MinecraftServer server, String fileName) {
        synchronized (HOT_LOCK) {
            String baseName = fileName.endsWith(".disabled") ? fileName.substring(0, fileName.length() - 9) : fileName;
            Object oldInst = activeHotInstances.remove(baseName);
            if (oldInst != null) { try { oldInst.getClass().getMethod("onUnload").invoke(oldInst); } catch (Exception ignored) {} }
            List<URLClassLoader> list = allHotLoaders.remove(baseName);
            if (list != null) {
                for (URLClassLoader cl : list) {
                    purgeClassLoaderEvents(cl);
                    try { cl.close(); } catch (Exception ignored) {}
                }
            }
            URLClassLoader single = (URLClassLoader) activeLoaders.remove(baseName);
            if (single != null) {
                purgeClassLoaderEvents(single);
                try { single.close(); } catch (Exception ignored) {}
            }
            if (server != null) broadcast(server, "\u00a7d[LL] [HOT] \u00a7c\u041c\u043e\u0434 \u043e\u0442\u043a\u043b\u044e\u0447\u0451\u043d: \u00a7f" + baseName);
        }
    }
    private static boolean belongsToLoader(Object obj, ClassLoader target) {
        if (obj == null) return false;
        if (obj.getClass().getClassLoader() == target) return true;
        Class<?> c = obj.getClass();
        while (c != null && c != Object.class) {
            for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                try {
                    f.setAccessible(true);
                    Object val = f.get(obj);
                    if (val != null && val.getClass().getClassLoader() == target) return true;
                } catch (Throwable ignored) {}
            }
            c = c.getSuperclass();
        }
        return false;
    }

    private static void cleanArrayField(Object holder, java.lang.reflect.Field f, ClassLoader targetLoader) {
        try {
            f.setAccessible(true);
            Object arrObj = f.get(holder);
            if (!(arrObj instanceof Object[] oldArr) || oldArr.length == 0) return;
            List<Object> kept = new ArrayList<>();
            boolean changed = false;
            for (Object h : oldArr) {
                if (belongsToLoader(h, targetLoader)) changed = true;
                else kept.add(h);
            }
            if (changed) {
                Object[] newArr = (Object[]) java.lang.reflect.Array.newInstance(oldArr.getClass().getComponentType(), kept.size());
                for (int i = 0; i < kept.size(); i++) newArr[i] = kept.get(i);
                f.set(holder, newArr);
            }
        } catch (Throwable ignored) {}
    }

    private static void purgeClassLoaderEvents(ClassLoader targetLoader) {
        if (targetLoader == null) return;
        String[] eventHolders = {
            "net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents|END_SERVER_TICK",
            "net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents|START_SERVER_TICK",
            "net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents|AFTER",
            "net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents|BEFORE",
            "net.fabricmc.fabric.api.event.player.UseItemCallback|EVENT",
            "net.fabricmc.fabric.api.event.player.UseBlockCallback|EVENT",
            "net.fabricmc.fabric.api.event.player.AttackBlockCallback|EVENT",
            "net.fabricmc.fabric.api.event.player.AttackEntityCallback|EVENT",
            "net.fabricmc.fabric.api.event.player.UseEntityCallback|EVENT",
            "net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback|EVENT"
        };
        for (String spec : eventHolders) {
            try {
                String[] parts = spec.split("\\|");
                Class<?> cls = Class.forName(parts[0]);
                Object eventObj = cls.getField(parts[1]).get(null);
                if (eventObj == null) continue;
                Class<?> c = eventObj.getClass();
                while (c != null && c != Object.class) {
                    for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                        f.setAccessible(true);
                        if (f.getType().isArray()) {
                            cleanArrayField(eventObj, f, targetLoader);
                        } else if (Map.class.isAssignableFrom(f.getType())) {
                            Object mapObj = f.get(eventObj);
                            if (mapObj instanceof Map<?, ?> map) {
                                for (Object phaseData : map.values()) {
                                    if (phaseData == null) continue;
                                    for (java.lang.reflect.Field pf : phaseData.getClass().getDeclaredFields()) {
                                        if (pf.getType().isArray()) {
                                            cleanArrayField(phaseData, pf, targetLoader);
                                        }
                                    }
                                }
                            }
                        }
                    }
                    c = c.getSuperclass();
                }
                for (Method m : eventObj.getClass().getDeclaredMethods()) {
                    if (m.getParameterCount() == 0 && (m.getName().equals("update") || m.getName().equals("rebuildInvoker"))) {
                        m.setAccessible(true);
                        m.invoke(eventObj);
                    }
                }
            } catch (Throwable ignored) {}
        }
    }
    private static boolean isMcVersionCompatible(String current, String req) {
        try {
            String clean = req.replace("[", "").replace("]", "");
            if (req.startsWith(">=") && !req.contains(current) && current.equals("1.21.11") && !req.contains("1.21")) return false; Version mcVer = Version.parse(current);
            for (String part : clean.split(",")) {
                part = part.trim();
                if (!part.isEmpty() && VersionPredicate.parse(part).test(mcVer)) return true;
            }
            return false;
        } catch (Exception e) { return req.equals("*") || req.contains(current); }
    }

    private static void dispatchHotEvent(MinecraftServer server, String methodName, Class[] paramTypes, Object[] args) {
        for (Object entryObj : new ArrayList(activeHotInstances.entrySet()) ) {
            Map.Entry entry = (Map.Entry) entryObj;
            String modFile = (String) entry.getKey();
            Object inst = entry.getValue();
            try {
                Method m = inst.getClass().getMethod(methodName, paramTypes);
m.invoke(inst, args);
            } catch (NoSuchMethodException ignored) {
            } catch (Throwable t) {
                Throwable root = t.getCause() != null ? t.getCause() : t;
                if (server != null) broadcast(server, "\u00a7c[LL] \u041e\u0448\u0438\u0431\u043a\u0430 " + modFile + " [" + methodName + "]: \u00a7f" + root.getClass().getSimpleName());
            }
        }
    }

    private static void broadcast(MinecraftServer server, String text) {
        server.getPlayerList().broadcastSystemMessage(Lang.lit(text), false);
    }

    private static void checkAutoReload(MinecraftServer server) {
        try {
            if (!Files.exists(configPath)) return;
            long cur = Files.getLastModifiedTime(configPath).toMillis();
            if (cur > lastModified) reloadConfig(server, true);
        } catch (Exception ignored) {}
    }

    private static void reloadConfig(MinecraftServer server, boolean notify) {
        try {
            if (!Files.exists(configPath)) Files.writeString(configPath, "{}", StandardCharsets.UTF_8);
            rootConfig = JsonParser.parseString(Files.readString(configPath, StandardCharsets.UTF_8)).getAsJsonObject();
            lastModified = Files.getLastModifiedTime(configPath).toMillis();
            if (notify && server != null) broadcast(server, "\u00a7a[LL] \u041b\u043e\u0433\u0438\u043a\u0430 \u043e\u0431\u043d\u043e\u0432\u043b\u0435\u043d\u0430 \u0431\u0435\u0437 \u043f\u0435\u0440\u0435\u0437\u0430\u043f\u0443\u0441\u043a\u0430!");
        } catch (Exception e) {
            if (notify && server != null) broadcast(server, "\u00a7c[LL] \u041e\u0448\u0438\u0431\u043a\u0430 JSON: " + e.getMessage());
        }
    }

    private static boolean matchesBlock(BlockState state, String pattern) {
        if (pattern.startsWith("#")) {
            Identifier id = Identifier.tryParse(pattern.substring(1));
            return id != null && state.is(TagKey.create(Registries.BLOCK, id));
        }
        Identifier id = Identifier.tryParse(pattern);
        return id != null && BuiltInRegistries.BLOCK.getOptional(id).map(state::is).orElse(false);
    }

    private static int mineChain(ServerLevel level, ServerPlayer player, BlockPos start, Block target, ItemStack tool, int limit, int dropMult) {
        var q = new ArrayDeque();
        var seen = new HashSet();
        q.add(start); seen.add(start);
        int count = 0;
        while (!q.isEmpty() && count < limit) {
            BlockPos cur = (BlockPos) q.poll();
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
                level.removeBlock(cur, false);
                count++;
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
var box = player.getBoundingBox().inflate(radius);
for (var item : sl.getEntitiesOfClass(ItemEntity.class, box)) {
if (!item.hasPickUpDelay()) item.setPos(player.getX(), player.getY() + 0.5, player.getZ());
}
}
}
}
private static void executeCustomAction(MinecraftServer server, ServerPlayer player, String name) {
if (!rootConfig.has("actions")) return;
var actions = rootConfig.getAsJsonObject("actions");
if (!actions.has(name)) return;
for (var c : actions.getAsJsonArray(name)) {
server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), c.getAsString().replace("{player}", player.getName().getString()));
}
}
}
