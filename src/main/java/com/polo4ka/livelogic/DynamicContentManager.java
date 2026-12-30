package com.polo4ka.livelogic;

import com.google.gson.*;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.crafting.*;
import net.minecraft.nbt.CompoundTag;

import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarFile;

public class DynamicContentManager {
    private static Path dynamicDir;
    private static Path recipesDir;
    private static Path hotDir;
    private static long lastStamp = 0L;

    public static final Map<String, JsonObject> customItems = new ConcurrentHashMap<>();
    public static final Map<String, JsonObject> customBlocks = new ConcurrentHashMap<>();
    public static final Map<String, JsonObject> customMobs = new ConcurrentHashMap<>();
    public static int loadedRecipesCount = 0;

    public static void init(Path configBase, Path hotTestDir) {
        dynamicDir = configBase.resolve("livelogic").resolve("dynamic");
        recipesDir = configBase.resolve("livelogic").resolve("recipes");
        hotDir = hotTestDir;
        try {
            Files.createDirectories(dynamicDir);
            Files.createDirectories(recipesDir);
            Path example = dynamicDir.resolve("example_content.json");
            if (!Files.exists(example)) {
                String sample = "{\n  \"items\": {\n    \"lightning_wand\": { \"base\": \"minecraft:blaze_rod\", \"name\": \"\\u00a7e\\u00a7lЖезл Молнии\", \"model_data\": 1001, \"command\": \"summon minecraft:lightning_bolt ~ ~ ~5\" }\n  },\n  \"blocks\": {\n    \"minecraft:crying_obsidian\": { \"drop_item\": \"minecraft:diamond\", \"command\": \"say Блок активирован!\" }\n  },\n  \"mobs\": {\n    \"boss_zombie\": { \"entity\": \"minecraft:zombie\", \"name\": \"\\u00a7c\\u00a7lСтраж LiveLogic\", \"health\": 100.0, \"speed\": 0.35 }\n  }\n}\n";
                Files.writeString(example, sample, StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}

        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack st = player.getItemInHand(hand);
            if (!world.isClientSide() && player instanceof ServerPlayer sp && st.has(DataComponents.CUSTOM_DATA)) {
                CompoundTag tag = st.get(DataComponents.CUSTOM_DATA).copyTag();
                if (tag.contains("livelogic_item")) {
                    String id = tag.getString("livelogic_item").orElse("");
                    JsonObject def = customItems.get(id);
                    if (def != null && def.has("command")) {
                        runServerCmd(sp.level().getServer(), sp, def.get("command").getAsString());
                        return InteractionResult.SUCCESS;
                    }
                }
            }
            return InteractionResult.PASS;
        });

        PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, be) -> {
            if (world instanceof ServerLevel sl && player instanceof ServerPlayer sp) {
                String bid = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
                JsonObject def = customBlocks.get(bid);
                if (def != null) {
                    if (def.has("command")) runServerCmd(sl.getServer(), sp, def.get("command").getAsString());
                    if (def.has("drop_item")) {
                        Item it = BuiltInRegistries.ITEM.getValue(Identifier.parse(def.get("drop_item").getAsString()));
                        if (it != Items.AIR) net.minecraft.world.level.block.Block.popResource(sl, pos, new ItemStack(it));
                    }
                }
            }
        });
    }
    public static String summary() {
        return "R:" + loadedRecipesCount + " I:" + customItems.size() + " B:" + customBlocks.size() + " M:" + customMobs.size();
    }

    public static void registerSubcommands(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("give").then(Commands.argument("id", StringArgumentType.word()).executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            String id = StringArgumentType.getString(ctx, "id");
            ItemStack st = createCustomItem(id);
            if (st.isEmpty()) { ctx.getSource().sendFailure(Lang.lit("\u00a7c[LL] \u041f\u0440\u0435\u0434\u043c\u0435\u0442 \u043d\u0435 \u043d\u0430\u0439\u0434\u0435\u043d: " + id)); return 0; }
            sp.getInventory().add(st);
            ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7a[LL] \u0412\u044b\u0434\u0430\u043d \u043f\u0440\u0435\u0434\u043c\u0435\u0442: \u00a7f" + id), false);
            return 1;
        })));
        root.then(Commands.literal("spawn").then(Commands.argument("id", StringArgumentType.word()).executes(ctx -> {
            ServerPlayer sp = ctx.getSource().getPlayerOrException();
            String id = StringArgumentType.getString(ctx, "id");
            if (!spawnCustomMob(sp.level(), sp.getX(), sp.getY(), sp.getZ(), id)) {
                ctx.getSource().sendFailure(Lang.lit("\u00a7c[LL] \u041c\u043e\u0431 \u043d\u0435 \u043d\u0430\u0439\u0434\u0435\u043d: " + id)); return 0;
            }
            ctx.getSource().sendSuccess(() -> Lang.lit("\u00a7a[LL] \u041f\u0440\u0438\u0437\u0432\u0430\u043d \u043c\u043e\u0431: \u00a7f" + id), false);
            return 1;
        })));
    }

    public static void checkAutoReload(MinecraftServer server) {
        long maxTs = Math.max(getLatestTimestamp(dynamicDir), getLatestTimestamp(recipesDir));
        if (maxTs > lastStamp) { lastStamp = maxTs; reloadAll(server, true); }
    }

    private static long getLatestTimestamp(Path dir) {
        if (dir == null || !Files.exists(dir)) return 0L;
        long m = 0L;
        try (var s = Files.walk(dir)) {
            for (Path p : s.filter(x -> !Files.isDirectory(x) && x.toString().endsWith(".json")).toList()) {
                long t = Files.getLastModifiedTime(p).toMillis();
                if (t > m) m = t;
            }
        } catch (Exception ignored) {}
        return m;
    }

    public static void reloadAll(MinecraftServer server, boolean notify) {
        customItems.clear(); customBlocks.clear(); customMobs.clear();
        try {
            if (dynamicDir != null && Files.exists(dynamicDir)) {
                try (var s = Files.walk(dynamicDir)) {
                    for (Path f : s.filter(x -> !Files.isDirectory(x) && x.toString().endsWith(".json")).toList()) {
                        try {
                            JsonObject obj = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
                            if (obj.has("items")) obj.getAsJsonObject("items").entrySet().forEach(e -> customItems.put(e.getKey(), e.getValue().getAsJsonObject()));
                            if (obj.has("blocks")) obj.getAsJsonObject("blocks").entrySet().forEach(e -> customBlocks.put(e.getKey(), e.getValue().getAsJsonObject()));
                            if (obj.has("mobs")) obj.getAsJsonObject("mobs").entrySet().forEach(e -> customMobs.put(e.getKey(), e.getValue().getAsJsonObject()));
                        } catch (Exception fe) {
                            if (server != null) LiveLogicMod.broadcast(server, "\u00a7c[LL] \u041e\u0448\u0438\u0431\u043a\u0430 \u0432 " + f.getFileName() + ": " + fe.getMessage());
                        }
                    }
                }
            }
            if (server != null) reloadRecipes(server);
            lastStamp = Math.max(getLatestTimestamp(dynamicDir), getLatestTimestamp(recipesDir));
            if (notify && server != null) LiveLogicMod.broadcast(server, "\u00a7b[LL] \u041a\u043e\u043d\u0442\u0435\u043d\u0442 \u043e\u0431\u043d\u043e\u0432\u043b\u0451\u043d: \u00a7f" + summary());
        } catch (Exception e) {
            if (server != null) LiveLogicMod.broadcast(server, "\u00a7c[LL] \u041e\u0448\u0438\u0431\u043a\u0430 \u043a\u043e\u043d\u0442\u0435\u043d\u0442\u0430: " + e.getMessage());
        }
    }
    public static ItemStack createCustomItem(String id) {
        JsonObject def = customItems.get(id);
        if (def == null) return ItemStack.EMPTY;
        String baseId = def.has("base") ? def.get("base").getAsString() : "minecraft:stick";
        Item baseItem = BuiltInRegistries.ITEM.getValue(Identifier.parse(baseId));
        if (baseItem == Items.AIR) baseItem = Items.STICK;
        ItemStack st = new ItemStack(baseItem);
        if (def.has("name")) st.set(DataComponents.CUSTOM_NAME, Component.literal(def.get("name").getAsString()));
        if (def.has("model_data")) st.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of((float) def.get("model_data").getAsInt()), List.of(), List.of(), List.of()));
        CompoundTag tag = new CompoundTag();
        tag.putString("livelogic_item", id);
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return st;
    }

    public static boolean spawnCustomMob(ServerLevel level, double x, double y, double z, String id) {
        JsonObject def = customMobs.get(id);
        if (def == null) return false;
        String entId = def.has("entity") ? def.get("entity").getAsString() : "minecraft:zombie";
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(entId));
        var ent = type.create(level, EntitySpawnReason.COMMAND);
        if (ent == null) return false;
        ent.setPos(x, y, z);
        if (def.has("name")) { ent.setCustomName(Component.literal(def.get("name").getAsString())); ent.setCustomNameVisible(true); }
        if (ent instanceof LivingEntity le) {
            if (def.has("health") && le.getAttribute(Attributes.MAX_HEALTH) != null) {
                double hp = def.get("health").getAsDouble();
                le.getAttribute(Attributes.MAX_HEALTH).setBaseValue(hp);
                le.setHealth((float) hp);
            }
            if (def.has("speed") && le.getAttribute(Attributes.MOVEMENT_SPEED) != null)
                le.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(def.get("speed").getAsDouble());
        }
        level.addFreshEntity(ent);
        return true;
    }

    private static void reloadRecipes(MinecraftServer server) throws Exception {
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        Map<ResourceKey<Recipe<?>>, RecipeHolder<?>> parsed = new HashMap<>();
        if (recipesDir != null && Files.exists(recipesDir)) {
            try (var s = Files.walk(recipesDir)) {
                for (Path f : s.filter(x -> !Files.isDirectory(x) && x.toString().endsWith(".json")).toList()) {
                    String fn = f.getFileName().toString();
                    String cleanName = fn.substring(0, fn.length() - 5).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
                    JsonObject json = JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject();
                    String idStr = json.has("id") ? json.get("id").getAsString() : ("livelogic:" + cleanName);
                    json.remove("id");
                    var res = Recipe.CODEC.parse(ops, json);
                    if (res.error().isPresent()) { LiveLogicMod.broadcast(server, "\u00a7c[LL] \u0420\u0435\u0446\u0435\u043f\u0442 " + fn + ": " + res.error().get().message()); } if (res.result().isPresent()) {
                        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Identifier.parse(idStr));
                        parsed.put(key, new RecipeHolder<>(key, res.result().get()));
                    }
                }
            }
        }
        if (hotDir != null && Files.exists(hotDir)) {
            try (var jars = Files.list(hotDir)) {
                for (Path jp : jars.filter(p -> !Files.isDirectory(p) && p.toString().endsWith(".jar")).toList()) {
                    try (var jf = new JarFile(jp.toFile())) {
                        var en = jf.entries();
                        while (en.hasMoreElements()) {
                            var je = en.nextElement();
                            String enName = je.getName();
                            if (enName.startsWith("data/") && (enName.contains("/recipe/") || enName.contains("/recipes/")) && enName.endsWith(".json")) {
                                String[] pts = enName.split("/");
                                if (pts.length >= 4) {
                                    String pth = String.join("/", Arrays.copyOfRange(pts, 3, pts.length));
                                    pth = pth.substring(0, pth.length() - 5);
                                    JsonObject json = JsonParser.parseReader(new InputStreamReader(jf.getInputStream(je), StandardCharsets.UTF_8)).getAsJsonObject();
                                    var res = Recipe.CODEC.parse(ops, json);
                                    if (res.error().isPresent()) { LiveLogicMod.broadcast(server, "\u00a7c[LL] \u0420\u0435\u0446\u0435\u043f\u0442 " + je.getName() + ": " + res.error().get().message()); } if (res.result().isPresent()) {
                                        ResourceKey<Recipe<?>> key = ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath(pts[1], pth));
                                        parsed.put(key, new RecipeHolder<>(key, res.result().get()));
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }
        }
        loadedRecipesCount = parsed.size();
        if (!parsed.isEmpty()) {
            RecipeManager rm = server.getRecipeManager();
            for (Field f : RecipeManager.class.getDeclaredFields()) {
                if (RecipeMap.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    RecipeMap old = (RecipeMap) f.get(rm);
                    List<RecipeHolder<?>> all = new ArrayList<>();
                    if (old != null) for (RecipeHolder<?> h : old.values()) if (!parsed.containsKey(h.id())) all.add(h);
                    all.addAll(parsed.values());
                    f.set(rm, RecipeMap.create(all)); try { rm.finalizeRecipeLoading(server.getWorldData().enabledFeatures()); } catch (Throwable ignored) {}
                    break;
                }
            }
        }
    }

    private static void runServerCmd(MinecraftServer srv, ServerPlayer sp, String cmd) {
        if (srv != null) srv.getCommands().performPrefixedCommand(sp.createCommandSourceStack().withSuppressedOutput(), cmd);
    }
}
