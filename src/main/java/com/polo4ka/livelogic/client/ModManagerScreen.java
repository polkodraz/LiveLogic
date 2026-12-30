package com.polo4ka.livelogic.client;
import com.polo4ka.livelogic.Lang;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;

public class ModManagerScreen extends Screen {
    private final Screen parent;
    private final List allEntries = new ArrayList();
    private final List shownEntries = new ArrayList();
    private final Set pendingDisable = new HashSet();
    private final Set pendingDelete = new HashSet();
    private int scrollOffset = 0;
    private String confirmDeleteName = "";
    private boolean restartRequired = false;
    private int filterMode = 0;
    private int badTotalCount = 0; private int hotTotalCount = 0;
    private String statusMsg = "\u00a77\u041d\u0430\u0436\u043c\u0438 '? \u0418\u043d\u0444\u043e' \u0443 \u043f\u0440\u043e\u0431\u043b\u0435\u043c\u043d\u043e\u0433\u043e \u043c\u043e\u0434\u0430";

    public ModManagerScreen(Screen parent) {
        super(Lang.lit("LiveLogic: \u041c\u0435\u043d\u0435\u0434\u0436\u0435\u0440 \u043c\u043e\u0434\u043e\u0432"));
        this.parent = parent;
    }

    @Override
    protected void init() {
 loadPending(); refreshList(); rebuildWidgets(); }

    private Path getPendingFile() { return FabricLoader.getInstance().getGameDir().resolve("mods").resolve(".livelogic_pending.txt"); }

    private void loadPending() {
        pendingDisable.clear(); pendingDelete.clear();
        try {
            Path pf = getPendingFile();
            if (!Files.exists(pf)) return;
            for (String line : Files.readAllLines(pf, StandardCharsets.UTF_8)) {
                if (line.startsWith("DISABLE:")) pendingDisable.add(line.substring(8));
                if (line.startsWith("DELETE:")) pendingDelete.add(line.substring(7));
            }
            if (!pendingDisable.isEmpty() || !pendingDelete.isEmpty()) restartRequired = true;
        } catch (Exception ignored) {}
    }

    private void scheduleWindowsCleanup() {
        try {
            Path modsDir = FabricLoader.getInstance().getGameDir().resolve("mods");
            Path bat = modsDir.resolve(".livelogic_apply.bat");
            List cmds = new ArrayList();
            cmds.add("@echo off"); cmds.add(":waitloop");
            cmds.add("tasklist /FI \"IMAGENAME eq javaw.exe\" 2>NUL | find /I \"javaw.exe\" >NUL");
            cmds.add("if \"%ERRORLEVEL%\"==\"0\" (timeout /t 1 /nobreak >nul & goto waitloop)");
            for (Object s : pendingDisable) cmds.add("if exist \"" + s + "\" move /y \"" + s + "\" \"" + s + ".disabled\" >nul");
            for (Object s : pendingDelete) cmds.add("if exist \"" + s + "\" del /f /q \"" + s + "\" >nul");
            cmds.add("if exist \".livelogic_pending.txt\" del /f /q \".livelogic_pending.txt\" >nul");
            cmds.add("del \"%~f0\"");
            Files.write(bat, cmds, StandardCharsets.UTF_8);
            new ProcessBuilder("cmd.exe", "/c", "start", "/min", "", bat.toAbsolutePath().toString()).directory(modsDir.toFile()).start();
        } catch (Exception ignored) {}
    }

    private void savePending() {
        try {
            List lines = new ArrayList();
            for (Object s : pendingDisable) lines.add("DISABLE:" + s);
            for (Object s : pendingDelete) lines.add("DELETE:" + s);
            Files.write(getPendingFile(), lines, StandardCharsets.UTF_8);
            if (!pendingDisable.isEmpty() || !pendingDelete.isEmpty()) { restartRequired = true; scheduleWindowsCleanup(); }
            else restartRequired = false;
        } catch (Exception ignored) {}
    }
    private void refreshList() {
        allEntries.clear(); badTotalCount = 0; hotTotalCount = 0;
        Path modsDir = FabricLoader.getInstance().getGameDir().resolve("mods");
        Map idCounts = new HashMap();
        if (Files.exists(modsDir)) {
            try (var st = Files.list(modsDir)) {
                for (var p : st.toList()) {
                    if (!p.toString().endsWith(".jar")) continue;
                    try (var jar = new JarFile(p.toFile()) ) {
                        var e = jar.getJarEntry("fabric.mod.json");
                        if (e != null) {
                            var j = JsonParser.parseReader(new InputStreamReader(jar.getInputStream(e), StandardCharsets.UTF_8)).getAsJsonObject();
                            if (j.has("id")) ((List) idCounts.computeIfAbsent(j.get("id").getAsString(), k -> new ArrayList())).add(p.getFileName().toString());
                        }
                    } catch (Exception ignored) {}
                }
            } catch (Exception ignored) {}
        }
        scanDir(modsDir.resolve("quarantine"), false, idCounts); scanDir(modsDir.resolve("hot_test"), true, idCounts);
        scanDir(modsDir, false, idCounts);
        // РЎРєР»РµРёРІР°РµРј РґСѓР±Р»РёРєР°С‚С‹: РїСЂР°РІРёР»СЊРЅС‹Р№ РјРѕРґ РѕСЃС‚Р°С‘С‚СЃСЏ СЃРІРµСЂС…Сѓ, Р° Р»РёС€РЅРёР№ РґСѓР±Р»РёРєР°С‚ СѓС…РѕРґРёС‚ РїРѕРґ РЅРµРіРѕ РјРµР»РєРёРј С€СЂРёС„С‚РѕРј
        List merged = new ArrayList();
        Set hiddenDupes = new HashSet();
        for (Object o1 : allEntries) {
            ModEntry mainE = (ModEntry) o1;
            if (hiddenDupes.contains(mainE.name)) continue;
            if (mainE.dupeFiles.size() > 1 && mainE.problems.size() == 1) {
                for (Object o2 : allEntries) {
                    ModEntry otherE = (ModEntry) o2;
                    if (otherE != mainE && mainE.dupeFiles.contains(otherE.name)) {
                        mainE.badDupeName = otherE.name;
                        mainE.badDupePath = otherE.path;
                        hiddenDupes.add(otherE.name);
                        break;
                    }
                }
            }
            merged.add(mainE);
        }
        allEntries.clear();
        allEntries.addAll(merged);

        allEntries.sort((a, b) -> {
            ModEntry ea = (ModEntry) a, eb = (ModEntry) b;
            if (!ea.problems.isEmpty() && eb.problems.isEmpty()) return -1;
            if (ea.problems.isEmpty() && !eb.problems.isEmpty()) return 1;
            return ea.name.compareToIgnoreCase(eb.name);
        });
        shownEntries.clear();
        for (Object o : allEntries) { ModEntry e = (ModEntry) o; if (filterMode == 0 || (filterMode == 1 && !e.problems.isEmpty() && !e.isVersionWarn) || (filterMode == 2 && e.isHot)) shownEntries.add(e); }
        scrollOffset = 0;
    }

    private void scanDir(Path dir, boolean isHot, Map idCounts) {
        if (!Files.exists(dir)) return;
        String mc = FabricLoader.getInstance().getModContainer("minecraft").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("1.21.11");
        try (var st = Files.list(dir)) {
            for (var p : st.toList()) {
                if (Files.isDirectory(p)) continue;
                String name = p.getFileName().toString();
                if (name.endsWith(".jar") || name.endsWith(".jar.disabled") || name.endsWith(".jar.crashed")) {
                    ModEntry entry = new ModEntry(p, name, isHot);
                    analyzeMod(entry, mc, idCounts);
                    if (!entry.problems.isEmpty() && !entry.isVersionWarn) badTotalCount++; if (isHot) hotTotalCount++;
                    allEntries.add(entry);
                }
            }
        } catch (Exception ignored) {}
    }

    private void analyzeMod(ModEntry entry, String mc, Map idCounts) {
        if (entry.name.endsWith(".jar.crashed")) { entry.problems.add("\u041c\u043e\u0434 \u0443\u043f\u0430\u043b \u043f\u0440\u0438 \u0437\u0430\u043f\u0443\u0441\u043a\u0435."); entry.fixes.add("\u0423\u0434\u0430\u043b\u0438 \u0444\u0430\u0439\u043b \u0438\u043b\u0438 \u043e\u0431\u043d\u043e\u0432\u0438 \u043f\u043e\u0434 " + mc); }
        try (var jar = new JarFile(entry.path.toFile()) ) {
            var fe = jar.getJarEntry("fabric.mod.json");
            if (fe == null) {
                boolean isForge = jar.getJarEntry("META-INF/mods.toml") != null || jar.getJarEntry("META-INF/neoforge.mods.toml") != null;
                entry.problems.add(isForge ? "\u042d\u0442\u043e \u043c\u043e\u0434 \u0434\u043b\u044f Forge/NeoForge (\u0443 \u0442\u0435\u0431\u044f Fabric)." : "\u041d\u0435\u0442 fabric.mod.json (\u043d\u0435 Fabric-\u043c\u043e\u0434).");
                entry.fixes.add(isForge ? "\u0421\u043a\u0430\u0447\u0430\u0439 Fabric-\u0432\u0435\u0440\u0441\u0438\u044e \u0438\u043b\u0438 \u0443\u0434\u0430\u043b\u0438 \u0444\u0430\u0439\u043b." : "\u0423\u0434\u0430\u043b\u0438 \u043f\u043e\u0432\u0440\u0435\u0436\u0434\u0451\u043d\u043d\u044b\u0439/\u043b\u0438\u0448\u043d\u0438\u0439 \u0430\u0440\u0445\u0438\u0432.");
                return;
            }
            var mj = JsonParser.parseReader(new InputStreamReader(jar.getInputStream(fe), StandardCharsets.UTF_8)).getAsJsonObject();
            if (mj.has("id") && entry.name.endsWith(".jar")) {
                List dupes = (List) idCounts.get(mj.get("id").getAsString());
                String mid = mj.get("id").getAsString(); if (!mid.equals("midnightlib") && !mid.equals("placeholder-api") && dupes != null && dupes.size() > 1) { entry.dupeFiles.addAll(dupes); entry.problems.add("\u0414\u0443\u0431\u043b\u0438\u043a\u0430\u0442 \u043c\u043e\u0434\u0430: " + String.join(", ", dupes)); entry.fixes.add("\u0423\u0434\u0430\u043b\u0438 \u0441\u0442\u0430\u0440\u0443\u044e \u043a\u043e\u043f\u0438\u044e, \u043e\u0441\u0442\u0430\u0432\u044c \u043e\u0434\u0438\u043d \u0444\u0430\u0439\u043b."); }
            }
            if (mj.has("depends") && mj.get("depends").isJsonObject()) {
                var depsObj = mj.getAsJsonObject("depends");
                boolean wrongMc = false;
                if (depsObj.has("minecraft")) {
                    String v = depsObj.get("minecraft").toString().replace("\"", "");
                    if (!isVer(mc, v)) {
                        String mid = mj.has("id") ? mj.get("id").getAsString() : "";
                        boolean loaded = !mid.isEmpty() && FabricLoader.getInstance().isModLoaded(mid);
                        if (loaded && entry.problems.isEmpty()) {
                            entry.isVersionWarn = true;
                            entry.problems.add("\u00a7a\u041c\u043e\u0434 \u0440\u0430\u0431\u043e\u0442\u0430\u0435\u0442, \u043d\u043e \u0432 \u0444\u0430\u0439\u043b\u0435 \u0443\u043a\u0430\u0437\u0430\u043d\u0430 \u0432\u0435\u0440\u0441\u0438\u044f Minecraft " + v + " (\u0441\u0435\u0439\u0447\u0430\u0441 " + mc + ").");
                            entry.fixes.add("\u041e\u0442\u043a\u043b\u044e\u0447\u0430\u0442\u044c \u043d\u0435 \u043d\u0443\u0436\u043d\u043e \u2014 \u043e\u043d \u0443\u0441\u043f\u0435\u0448\u043d\u043e \u0437\u0430\u043f\u0443\u0441\u0442\u0438\u043b\u0441\u044f.");
                        } else {
                            wrongMc = true;
                            entry.isVersionWarn = false;
                            entry.problems.add("\u041c\u043e\u0434 \u0434\u043b\u044f \u0434\u0440\u0443\u0433\u043e\u0439 \u0432\u0435\u0440\u0441\u0438\u0438 Minecraft: " + v + " (\u0441\u0435\u0439\u0447\u0430\u0441 " + mc + ").");
                            entry.fixes.add("\u0421\u043a\u0430\u0447\u0430\u0439 \u0432\u0435\u0440\u0441\u0438\u044e \u043f\u043e\u0434 " + mc + ".");
                        }
                    }
                }
                if (!wrongMc) {
                    for (var dep : depsObj.entrySet()) {
                        String k = dep.getKey(), v = dep.getValue().toString().replace("\"", "");
                        if (k.equals("minecraft") || k.equals("java") || k.equals("fabricloader")) continue;
                        var depMod = FabricLoader.getInstance().getModContainer(k);
                        if (depMod.isEmpty()) {
                            entry.problems.add("\u041d\u0435\u0442 \u0431\u0438\u0431\u043b\u0438\u043e\u0442\u0435\u043a\u0438 '" + k + "' (" + v + ").");
                            entry.fixes.add("\u0423\u0441\u0442\u0430\u043d\u043e\u0432\u0438 '" + k + "' \u0432 mods.");
                        } else if (!isVer(depMod.get().getMetadata().getVersion().getFriendlyString(), v)) {
                            if (k.equals("fabric-api") || k.startsWith("fabric-")) {
                                entry.problems.add("\u041c\u043e\u0434 \u043f\u043e\u0434 \u0441\u0442\u0430\u0440\u0443\u044e \u0432\u0435\u0440\u0441\u0438\u044e \u0438\u0433\u0440\u044b (\u0442\u0440\u0435\u0431\u0443\u0435\u0442 " + k + " " + v + ").");
                                entry.fixes.add("\u0421\u043a\u0430\u0447\u0430\u0439 \u0432\u0435\u0440\u0441\u0438\u044e \u043c\u043e\u0434\u0430 \u043f\u043e\u0434 " + mc + ".");
                            } else {
                                entry.problems.add("\u041d\u0435 \u0442\u0430 \u0432\u0435\u0440\u0441\u0438\u044f '" + k + "' (\u043d\u0443\u0436\u043d\u0430 " + v + ").");
                                entry.fixes.add("\u041e\u0431\u043d\u043e\u0432\u0438 '" + k + "' \u0432 mods.");
                            }
                        }
                    }
                }
            }
            if (mj.has("breaks") && mj.get("breaks").isJsonObject()) {
                for (var br : mj.getAsJsonObject("breaks").entrySet()) {
                    var lm = FabricLoader.getInstance().getModContainer(br.getKey());
                    if (lm.isPresent() && isVer(lm.get().getMetadata().getVersion().getFriendlyString(), br.getValue().toString().replace("\"", ""))) { entry.problems.add("\u041a\u043e\u043d\u0444\u043b\u0438\u043a\u0442 \u0441 '" + br.getKey() + "'."); entry.fixes.add("\u0423\u0434\u0430\u043b\u0438 \u043e\u0434\u0438\u043d \u0438\u0437 \u043c\u043e\u0434\u043e\u0432."); }
                }
            }
        } catch (Exception e) { entry.problems.add("\u0410\u0440\u0445\u0438\u0432 \u043f\u043e\u0432\u0440\u0435\u0436\u0434\u0451\u043d."); entry.fixes.add("\u041f\u0435\u0440\u0435\u043a\u0430\u0447\u0430\u0439 \u0444\u0430\u0439\u043b."); }
    }

    private static boolean isVer(String cur, String req) {
        try {
            Version v = Version.parse(cur);
            for (String p : req.replace("[", "").replace("]", "").split(",")) if (!p.trim().isEmpty() && VersionPredicate.parse(p.trim()).test(v)) return true;
            return false;
        } catch (Exception e) { return req.equals("*") || req.contains(cur); }
    }
    @Override
    protected void rebuildWidgets() {
        this.clearWidgets();
        int cx = this.width / 2, topY = restartRequired ? 38 : 24;
        String eng = com.polo4ka.livelogic.LiveLogicMod.modEnabled ? "\u00a7a\u00a7lLiveLogic: \u0412\u041a\u041b" : "\u00a7c\u00a7lLiveLogic: \u0412\u042b\u041a\u041b";
        this.addRenderableWidget(Button.builder(Lang.lit(eng), b -> { com.polo4ka.livelogic.LiveLogicMod.modEnabled = !com.polo4ka.livelogic.LiveLogicMod.modEnabled; rebuildWidgets(); }).bounds(cx - 185, topY, 120, 20).build());

        String flt = filterMode == 1 ? "\u00a7c\u041d\u0435\u0438\u0441\u043f\u0440\u0430\u0432\u043d\u044b\u0435 (" + badTotalCount + ")" : (filterMode == 2 ? "\u00a7d\u00a7l[HOT] (" + hotTotalCount + ")" : "\u00a7f\u0412\u0441\u0435 (" + allEntries.size() + ") \u00a77| \u00a7dHOT:" + hotTotalCount); this.addRenderableWidget(Button.builder(Lang.lit(flt), b -> { filterMode = (filterMode + 1) % 3; shownEntries.clear(); for (Object o : allEntries) { ModEntry e = (ModEntry) o; if (filterMode == 0 || (filterMode == 1 && !e.problems.isEmpty() && !e.isVersionWarn) || (filterMode == 2 && e.isHot)) shownEntries.add(e); } scrollOffset = 0; rebuildWidgets(); }).bounds(cx - 60, topY, 130, 20).build());

        this.addRenderableWidget(Button.builder(Lang.lit("\u00a7e\u0412\u044b\u043a\u043b. \u0432\u0441\u0435"), b -> toggleAll(false)).bounds(cx + 75, topY, 53, 20).build());
        this.addRenderableWidget(Button.builder(Lang.lit("\u00a7a\u0412\u043a\u043b. \u0432\u0441\u0435"), b -> toggleAll(true)).bounds(cx + 132, topY, 53, 20).build());

        int listStart = topY + 28, rows = Math.max(1, (this.height - listStart - 45) / 24);
        if (scrollOffset > Math.max(0, shownEntries.size() - rows)) scrollOffset = Math.max(0, shownEntries.size() - rows);

        for (int i = 0; i < rows && (i + scrollOffset) < shownEntries.size(); i++) {
            ModEntry e = (ModEntry) shownEntries.get(i + scrollOffset);
            int rowY = listStart + i * 24;

            if (!e.badDupeName.isEmpty() && e.badDupePath != null) {
                this.addRenderableWidget(Button.builder(Lang.lit("\u00a7c\u0423\u0434. \u0434\u0443\u0431\u043b\u044c"), b -> {
                    try { Files.deleteIfExists(e.badDupePath); statusMsg = "\u00a7a\u0414\u0443\u0431\u043b\u0438\u043a\u0430\u0442 \u0443\u0434\u0430\u043b\u0451\u043d!"; refreshList(); rebuildWidgets(); }
                    catch (Exception ex) { pendingDelete.add(e.badDupeName); savePending(); statusMsg = "\u00a7e\u0423\u0434\u0430\u043b\u0438\u0442\u0441\u044f \u043f\u043e\u0441\u043b\u0435 \u0432\u044b\u0445\u043e\u0434\u0430!"; rebuildWidgets(); }
                }).bounds(cx + 18, rowY, 56, 20).build());
            } else if (!e.problems.isEmpty()) {
                this.addRenderableWidget(Button.builder(Lang.lit("\u00a7e? \u0418\u043d\u0444\u043e"), b -> {
                    if (this.minecraft != null) this.minecraft.setScreen(new ProblemDetailScreen(this, e.name, e.problems, e.fixes, e.dupeFiles));
                }).bounds(cx + 28, rowY, 46, 20).build());
            }

            if (!e.name.startsWith("livelogic-") && !e.name.startsWith("fabric-api-")) {
                boolean isPendDis = pendingDisable.contains(e.name);
                boolean isEn = e.name.endsWith(".jar") && !isPendDis;
                String stTxt = isPendDis ? "\u00a7e\u0416\u0434\u0451\u0442" : (isEn ? "\u00a7a\u0412\u043a\u043b" : "\u00a77\u0412\u044b\u043a\u043b");
                this.addRenderableWidget(Button.builder(Lang.lit(stTxt), b -> toggleOne(e)).bounds(cx + 78, rowY, 48, 20).build());

                boolean isPendDel = pendingDelete.contains(e.name);
                boolean isConf = confirmDeleteName.equals(e.name);
                String delTxt = isPendDel ? "\u00a7e\u041e\u0442\u043c\u0435\u043d\u0430" : (isConf ? "\u00a7c\u0422\u043e\u0447\u043d\u043e?" : "\u00a7c\u0423\u0434\u0430\u043b\u0438\u0442\u044c");
                this.addRenderableWidget(Button.builder(Lang.lit(delTxt), b -> deleteOne(e)).bounds(cx + 130, rowY, 55, 20).build());
            }
        }

        if (restartRequired) {
            this.addRenderableWidget(Button.builder(Lang.lit(Lang.tr("\u0413\u043e\u0442\u043e\u0432\u043e", "Done")), b -> { if (this.minecraft != null) this.minecraft.setScreen(parent); }).bounds(cx - 135, this.height - 28, 125, 20).build());
        this.addRenderableWidget(Button.builder(Lang.lit(Lang.tr("\u042f\u0437\u044b\u043a: RU", "Lang: EN")), b -> { Lang.toggle(); this.rebuildWidgets(); }).bounds(this.width - 78, 8, 68, 16).build());
            this.addRenderableWidget(Button.builder(Lang.lit("\u00a7c\u0412\u044b\u0439\u0442\u0438 \u0438\u0437 \u0438\u0433\u0440\u044b"), b -> { if (this.minecraft != null) this.minecraft.stop(); }).bounds(cx + 10, this.height - 28, 125, 20).build());
        } else {
            this.addRenderableWidget(Button.builder(Lang.lit(Lang.tr("\u0413\u043e\u0442\u043e\u0432\u043e", "Done")), b -> { if (this.minecraft != null) this.minecraft.setScreen(parent); }).bounds(cx - 50, this.height - 28, 100, 20).build());
        this.addRenderableWidget(Button.builder(Lang.lit(Lang.tr("\u042f\u0437\u044b\u043a: RU", "Lang: EN")), b -> { Lang.toggle(); this.rebuildWidgets(); }).bounds(this.width - 78, 8, 68, 16).build());
        }
    }

    private void toggleOne(ModEntry e) {
        var srv = net.minecraft.client.Minecraft.getInstance().getSingleplayerServer();
        if (e.isHot && e.name.endsWith(".jar")) {
            if (srv != null) srv.execute(() -> com.polo4ka.livelogic.LiveLogicMod.unloadHotJar(srv, e.name));
            else { com.polo4ka.livelogic.LiveLogicMod.unloadHotJar(e.name); if (this.minecraft != null && this.minecraft.player != null) this.minecraft.player.displayClientMessage(Lang.lit("\u00a7d[LL] [HOT] \u00a7c\u041c\u043e\u0434 \u043e\u0442\u043a\u043b\u044e\u0447\u0451\u043d: \u00a7f" + e.name), false); }
        }
        try {
            String nn = e.name.endsWith(".jar") ? e.name + ".disabled" : (e.name.endsWith(".jar.disabled") ? e.name.substring(0, e.name.length() - 9) : e.name.substring(0, e.name.length() - 8));
            Path targetPath = e.path.getParent().resolve(nn);
            Files.move(e.path, targetPath, StandardCopyOption.REPLACE_EXISTING);
            if (e.isHot && nn.endsWith(".jar")) {
                if (srv != null) srv.execute(() -> com.polo4ka.livelogic.LiveLogicMod.reloadHotNow(srv, targetPath));
                else { com.polo4ka.livelogic.LiveLogicMod.reloadHotNow(null, targetPath); if (this.minecraft != null && this.minecraft.player != null) this.minecraft.player.displayClientMessage(Lang.lit("\u00a7d[LL] [HOT] \u00a7a\u041c\u043e\u0434 \u0432\u043a\u043b\u044e\u0447\u0451\u043d: \u00a7f" + targetPath.getFileName()), false); }
            }
            pendingDisable.remove(e.name); savePending(); if (!e.isHot) restartRequired = true; refreshList();
        } catch (Exception ex) {
            if (pendingDisable.contains(e.name)) pendingDisable.remove(e.name); else pendingDisable.add(e.name);
            savePending();
        }
        confirmDeleteName = ""; rebuildWidgets();
    }

    private void toggleAll(boolean en) {
        if (en) pendingDisable.clear();
        for (Object o : new ArrayList(allEntries)) {
            ModEntry e = (ModEntry) o;
            if (e.name.startsWith("livelogic-") || e.name.startsWith("fabric-api-")) continue;
            try {
                if (en && e.name.endsWith(".jar.disabled")) { Files.move(e.path, e.path.getParent().resolve(e.name.substring(0, e.name.length() - 9)), StandardCopyOption.REPLACE_EXISTING); if (!e.isHot) restartRequired = true; }
                else if (!en && e.name.endsWith(".jar")) { try { Files.move(e.path, e.path.getParent().resolve(e.name + ".disabled"), StandardCopyOption.REPLACE_EXISTING); if (!e.isHot) restartRequired = true; } catch (Exception ex) { pendingDisable.add(e.name); } }
            } catch (Exception ignored) {}
        }
        savePending(); refreshList(); rebuildWidgets();
    }

    private void deleteOne(ModEntry e) { if (e.isHot) { var srv = net.minecraft.client.Minecraft.getInstance().getSingleplayerServer(); if (srv != null) srv.execute(() -> com.polo4ka.livelogic.LiveLogicMod.unloadHotJar(srv, e.name)); else { com.polo4ka.livelogic.LiveLogicMod.unloadHotJar(e.name); if (this.minecraft != null && this.minecraft.player != null) this.minecraft.player.displayClientMessage(Lang.lit("\u00a7d[LL] [HOT] \u00a7c\u041c\u043e\u0434 \u043e\u0442\u043a\u043b\u044e\u0447\u0451\u043d: \u00a7f" + e.name), false); } }
        if (pendingDelete.contains(e.name)) { pendingDelete.remove(e.name); savePending(); rebuildWidgets(); return; }
        if (!confirmDeleteName.equals(e.name)) { confirmDeleteName = e.name; statusMsg = "\u00a7c\u041d\u0430\u0436\u043c\u0438 '\u0422\u043e\u0447\u043d\u043e?' \u0435\u0449\u0451 \u0440\u0430\u0437!"; rebuildWidgets(); return; }
        try { Files.deleteIfExists(e.path); refreshList(); } catch (Exception ex) { pendingDelete.add(e.name); savePending(); }
        confirmDeleteName = ""; rebuildWidgets();
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int rows = Math.max(1, (this.height - (restartRequired ? 66 : 52) - 45) / 24), max = Math.max(0, shownEntries.size() - rows);
        if (sy < 0 && scrollOffset < max) { scrollOffset++; rebuildWidgets(); return true; }
        if (sy > 0 && scrollOffset > 0) { scrollOffset--; rebuildWidgets(); return true; }
        return super.mouseScrolled(mx, my, sx, sy);

    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float d) {
        super.render(g, mx, my, d);
        int cx = this.width / 2, topY = restartRequired ? 38 : 24, listStart = topY + 28, rows = Math.max(1, (this.height - listStart - 45) / 24);
        g.drawCenteredString(this.font, this.title, cx, 8, 0xFFFFFFFF);
        if (restartRequired) g.drawCenteredString(this.font, Lang.lit("\u00a7c\u00a7l\u26a0 \u0422\u0440\u0435\u0431\u0443\u0435\u0442\u0441\u044f \u043f\u0435\u0440\u0435\u0437\u0430\u043f\u0443\u0441\u043a Minecraft!"), cx, 22, 0xFFFFFFFF);
        for (int i = 0; i < rows && (i + scrollOffset) < shownEntries.size(); i++) {
            ModEntry e = (ModEntry) shownEntries.get(i + scrollOffset);
            int rowY = listStart + i * 24;
            boolean hasSub = !e.badDupeName.isEmpty();
            String col = (!e.problems.isEmpty() && !e.isVersionWarn) ? "\u00a7c" : (e.isVersionWarn ? "\u00a7e" : (pendingDisable.contains(e.name) ? "\u00a7e" : (e.name.endsWith(".jar") ? "\u00a7f" : "\u00a77")));
            if (hasSub) col = "\u00a7a";
            String sn = e.name.length() > 30 ? e.name.substring(0, 27) + "..." : e.name;
            g.drawString(this.font, Lang.lit((e.isHot ? "\u00a7d\u00a7l[HOT] " + (e.name.endsWith(".jar") ? "\u00a7f" : "\u00a77") : col) + sn), cx - 185, rowY + (hasSub ? 1 : 6), 0xFFFFFFFF);

            if (hasSub) {
                String subShort = e.badDupeName.length() > 36 ? e.badDupeName.substring(0, 33) + "..." : e.badDupeName;
                g.pose().pushMatrix();
                g.pose().scale(0.75f, 0.75f);
                g.drawString(this.font, Lang.lit("\u00a7c  \u21b3 \u0414\u0443\u0431\u043b\u0438\u043a\u0430\u0442 (\u0443\u0434\u0430\u043b\u0438\u0442\u044c): " + subShort), (int)((cx - 185) / 0.75f), (int)((rowY + 12) / 0.75f), 0xFFFFFFFF);
                g.pose().popMatrix();
            }
        }
        g.drawCenteredString(this.font, Lang.lit(statusMsg), cx, this.height - 42, 0xFFFFFFFF);
    }

    private static class ModEntry {
        final Path path; final String name; final boolean isHot; boolean isVersionWarn = false; final List problems = new ArrayList(); final List fixes = new ArrayList(); final List dupeFiles = new ArrayList(); String badDupeName = ""; Path badDupePath = null;
        ModEntry(Path p, String n, boolean h) { path = p; name = n; isHot = h; }
    }
}
