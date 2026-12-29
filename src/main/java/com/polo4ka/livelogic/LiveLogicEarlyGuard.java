package com.polo4ka.livelogic;

import com.google.gson.*;
import net.fabricmc.loader.api.LanguageAdapter;
import net.fabricmc.loader.api.LanguageAdapterException;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;

import java.io.InputStreamReader;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.Instrumentation;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class LiveLogicEarlyGuard implements LanguageAdapter {
    private static boolean alreadyRan = false;
    public static Instrumentation instrumentation = null;
    

    public static void premain(String args, Instrumentation inst) { instrumentation = inst; System.getProperties().put("livelogic.inst", inst); runEarlyCheck(); }
    public static void agentmain(String args, Instrumentation inst) { instrumentation = inst; System.getProperties().put("livelogic.inst", inst); }
    static { runEarlyCheck(); }

    private static void registerModJson(JsonObject mj, Path p, Map availableIds) {
        if (mj.has("id")) ((List) availableIds.computeIfAbsent(mj.get("id").getAsString(), k -> new ArrayList())).add(p);
        if (mj.has("provides") && mj.get("provides").isJsonArray()) {
            for (var prov : mj.getAsJsonArray("provides")) ((List) availableIds.computeIfAbsent(prov.getAsString(), k -> new ArrayList())).add(p);
        }
    }

    private static void runEarlyCheck() {
        if (alreadyRan) return;
        alreadyRan = true;
        try {
            Path modsDir = Paths.get("mods").toAbsolutePath();
            if (!Files.exists(modsDir)) return;
            Path quarDir = modsDir.resolve("quarantine");
            Path reportFile = quarDir.resolve("last_report.txt");

            String currentMc = "1.21.11";
            Map availableIds = new HashMap();
            List jarFiles = new ArrayList();
            List reportLines = new ArrayList();

            // 0. Проверяем свежие краш-логи и отправляем виновный мод в карантин
            try {
                Path crashDir = modsDir.getParent().resolve("crash-reports");
                Path stampFile = quarDir.resolve(".last_crash_time");
                long lastChecked = Files.exists(stampFile) ? Long.parseLong(Files.readString(stampFile).trim()) : 0L;
                long maxTime = lastChecked;
                if (Files.exists(crashDir)) {
                    try (var cs = Files.list(crashDir)) {
                        for (var cf : cs.toList()) {
                            if (Files.isDirectory(cf) || !cf.toString().endsWith(".txt")) continue;
                            long mt = Files.getLastModifiedTime(cf).toMillis();
                            if (mt > lastChecked) {
                                if (mt > maxTime) maxTime = mt;
                                String crashTxt = Files.readString(cf, StandardCharsets.UTF_8);
                                try (var ms = Files.list(modsDir)) {
                                    for (var mp : ms.toList()) {
                                        if (Files.isDirectory(mp) || !mp.toString().endsWith(".jar")) continue;
                                        String mName = mp.getFileName().toString();
                                        if (mName.startsWith("livelogic-") || mName.startsWith("fabric-api-")) continue;
                                        boolean guilty = false;
                                        try (var jf = new JarFile(mp.toFile())) {
                                            var fe = jf.getJarEntry("fabric.mod.json");
                                            if (fe != null) {
                                                var mj = JsonParser.parseReader(new InputStreamReader(jf.getInputStream(fe), StandardCharsets.UTF_8)).getAsJsonObject();
                                                String mid = mj.has("id") ? mj.get("id").getAsString() : "";
                                                if (!mid.isEmpty() && mid.length() > 3 && (crashTxt.contains("$" + mid + "$") || crashTxt.contains("." + mid + "."))) guilty = true;
                                            }
                                            if (!guilty) {
                                                var en = jf.entries();
                                                while (en.hasMoreElements()) {
                                                    String entryName = en.nextElement().getName();
                                                    if (entryName.endsWith(".class") && !entryName.startsWith("META-INF")) {
                                                        String clsName = entryName.substring(0, entryName.length() - 6).replace('/', '.');
                                                        if (clsName.contains(".") && crashTxt.contains(clsName)) { guilty = true; break; }
                                                    }
                                                }
                                            }
                                        } catch (Exception ignored) {}
                                        if (guilty) {
                                            Files.createDirectories(quarDir);
                                            Files.move(mp, quarDir.resolve(mName), StandardCopyOption.REPLACE_EXISTING);
                                            reportLines.add(mName + "|\u0412\u044b\u0437\u0432\u0430\u043b \u0432\u044b\u043b\u0435\u0442 \u0438\u0433\u0440\u044b (Crash Report) \u0438 \u043f\u0435\u0440\u0435\u043c\u0435\u0449\u0451\u043d \u0432 \u043a\u0430\u0440\u0430\u043d\u0442\u0438\u043d.|\u0423\u0434\u0430\u043b\u0438 \u0438\u043b\u0438 \u0437\u0430\u043c\u0435\u043d\u0438 \u044d\u0442\u043e\u0442 \u043c\u043e\u0434.");
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (maxTime > lastChecked) {
                    Files.createDirectories(quarDir);
                    Files.writeString(stampFile, String.valueOf(maxTime), StandardCharsets.UTF_8);
                }
            } catch (Exception ignored) {}

            try (var st = Files.list(modsDir)) {
                for (var p : st.toList()) if (!Files.isDirectory(p) && p.toString().endsWith(".jar")) jarFiles.add(p);
            }

            for (Object obj : jarFiles) {
                Path p = (Path) obj;
                try (var jar = new JarFile(p.toFile())) {
                    var fe = jar.getJarEntry("fabric.mod.json");
                    if (fe != null) registerModJson(JsonParser.parseReader(new InputStreamReader(jar.getInputStream(fe), StandardCharsets.UTF_8)).getAsJsonObject(), p, availableIds);
                    var entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        var je = entries.nextElement();
                        if (je.getName().startsWith("META-INF/jars/") && je.getName().endsWith(".jar")) {
                            try (var zis = new ZipInputStream(jar.getInputStream(je))) {
                                ZipEntry inner;
                                while ((inner = zis.getNextEntry()) != null) {
                                    if (inner.getName().equals("fabric.mod.json")) {
                                        var imj = JsonParser.parseReader(new InputStreamReader(zis, StandardCharsets.UTF_8)).getAsJsonObject(); if (imj.has("id")) availableIds.putIfAbsent(imj.get("id").getAsString(), new ArrayList());
                                        break;
                                    }
                                }
                            } catch (Exception ignored) {}
                        }
                    }
                } catch (Exception ignored) {}
            }

            for (Object obj : jarFiles) {
                Path p = (Path) obj;
                String name = p.getFileName().toString();
                if (name.startsWith("livelogic-") || name.startsWith("fabric-api-")) continue;

                String problem = null, fix = null;
                try (var jar = new JarFile(p.toFile())) {
                    var fe = jar.getJarEntry("fabric.mod.json");
                    if (fe == null) {
                        if (jar.getJarEntry("META-INF/mods.toml") != null || jar.getJarEntry("META-INF/neoforge.mods.toml") != null) {
                            problem = "\u041c\u043e\u0434 \u0434\u043b\u044f Forge/NeoForge (\u043d\u0443\u0436\u0435\u043d Fabric).";
                            fix = "\u0421\u043a\u0430\u0447\u0430\u0439 Fabric-\u0432\u0435\u0440\u0441\u0438\u044e \u0438\u043b\u0438 \u0443\u0434\u0430\u043b\u0438 \u0444\u0430\u0439\u043b.";
                        }
                    } else {
                        var mj = JsonParser.parseReader(new InputStreamReader(jar.getInputStream(fe), StandardCharsets.UTF_8)).getAsJsonObject();
                        if (mj.has("id")) {
                            String id = mj.get("id").getAsString();
                            List sameId = (List) availableIds.get(id);
                            if (sameId != null && sameId.size() > 1) {
                                // Выбираем лучший файл (совместимый с currentMc и самый новый по дате)
                                Path best = (Path) sameId.get(0);
                                for (Object candObj : sameId) {
                                    Path cand = (Path) candObj;
                                    if (cand.getFileName().toString().contains(currentMc)) { best = cand; break; }
                                }
                                if (!best.equals(p)) {
                                    problem = "\u041b\u0438\u0448\u043d\u0438\u0439 \u0434\u0443\u0431\u043b\u0438\u043a\u0430\u0442 \u043c\u043e\u0434\u0430 '" + id + "' (\u043e\u0441\u0442\u0430\u0432\u043b\u0435\u043d \u043f\u0440\u0430\u0432\u0438\u043b\u044c\u043d\u044b\u0439: " + best.getFileName() + ").";
                                    fix = "\u0423\u0434\u0430\u043b\u0438 \u044d\u0442\u043e\u0442 \u043b\u0438\u0448\u043d\u0438\u0439 \u0444\u0430\u0439\u043b, \u043f\u0440\u0430\u0432\u0438\u043b\u044c\u043d\u044b\u0439 \u0443\u0436\u0435 \u0432 \u0438\u0433\u0440\u0435.";
                                }
                            }
                        }
                        if (problem == null && mj.has("depends") && mj.get("depends").isJsonObject()) {
                            for (var dep : mj.getAsJsonObject("depends").entrySet()) {
                                String k = dep.getKey(), v = dep.getValue().toString().replace("\"", "");
                                if (k.equals("minecraft")) {
                                    boolean okMc = isVerMatch("1.21.11", v) || isVerMatch("1.21.10", v) || isVerMatch("1.21.9", v);
                                    if (!okMc) {
                                        problem = "\u041c\u043e\u0434 \u0434\u043b\u044f \u0434\u0440\u0443\u0433\u043e\u0439 \u0432\u0435\u0440\u0441\u0438\u0438 Minecraft: " + v + " (\u0441\u0435\u0439\u0447\u0430\u0441 1.21.11).";
                                        fix = "\u0421\u043a\u0430\u0447\u0430\u0439 \u0432\u0435\u0440\u0441\u0438\u044e \u043c\u043e\u0434\u0430 \u043f\u043e\u0434 1.21.11.";
                                        break;
                                    }
                                } else if (k.equals("fabric-api") && !isVerMatch("0.141.7", v)) {
                                    problem = "\u041c\u043e\u0434 \u043f\u043e\u0434 \u0441\u0442\u0430\u0440\u0443\u044e \u0432\u0435\u0440\u0441\u0438\u044e \u0438\u0433\u0440\u044b (\u0442\u0440\u0435\u0431\u0443\u0435\u0442 fabric-api " + v + ").";
                                    fix = "\u0421\u043a\u0430\u0447\u0430\u0439 \u0432\u0435\u0440\u0441\u0438\u044e \u043c\u043e\u0434\u0430 \u043f\u043e\u0434 1.21.11.";
                                    break;
                                } else if (!k.equals("java") && !k.equals("fabricloader") && !k.equals("fabric") && !k.equals("fabric-api") && !k.startsWith("fabric-") && !k.equals("mixinextras") && !k.startsWith("minecraft-")) {
                                    if (!availableIds.containsKey(k)) { problem = "\u041d\u0435 \u0445\u0432\u0430\u0442\u0430\u0435\u0442 \u0431\u0438\u0431\u043b\u0438\u043e\u0442\u0435\u043a\u0438 '" + k + "' (" + v + ")."; fix = "\u0423\u0441\u0442\u0430\u043d\u043e\u0432\u0438 '" + k + "' \u0432 \u043f\u0430\u043f\u043a\u0443 mods."; break; }
                                }
                            }
                        }
                    }
                } catch (Exception e) { problem = "\u0410\u0440\u0445\u0438\u0432 \u043f\u043e\u0432\u0440\u0435\u0436\u0434\u0451\u043d."; fix = "\u041f\u0435\u0440\u0435\u043a\u0430\u0447\u0430\u0439 \u0444\u0430\u0439\u043b."; }

                if (problem != null) {
                    Files.createDirectories(quarDir);
                    Files.move(p, quarDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
                    reportLines.add(name + "|" + problem + "|" + fix);
                }
            }
            if (!reportLines.isEmpty()) { Files.createDirectories(quarDir); Files.write(reportFile, reportLines, StandardCharsets.UTF_8); }
        } catch (Exception ignored) {}
    }

    private static boolean isVerMatch(String cur, String req) {
        try {
            Version v = Version.parse(cur);
            for (String p : req.replace("[", "").replace("]", "").split(",")) if (!p.trim().isEmpty() && VersionPredicate.parse(p.trim()).test(v)) return true;
            return false;
        } catch (Exception e) { return req.equals("*") || req.contains(cur); }
    }

    public static void main(String[] args) throws Exception {
        if (args.length >= 2) {
            Class<?> vmClass = Class.forName("com.sun.tools.attach.VirtualMachine");
            Object vm = vmClass.getMethod("attach", String.class).invoke(null, args[0]);
            vmClass.getMethod("loadAgent", String.class).invoke(vm, args[1]);
            vmClass.getMethod("detach").invoke(vm);
        }
    }

    public static void ensureAgentAttached() {
        if (instrumentation != null) return;
        try {
            long pid = ProcessHandle.current().pid();
            Path agentJar = Paths.get(System.getProperty("user.home"), "AppData", "Roaming", ".minecraft", "livelogic-agent.jar");
            if (!Files.exists(agentJar)) {
                agentJar = Paths.get(LiveLogicEarlyGuard.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            }
            if (!agentJar.toString().endsWith(".jar")) return;

            String javaBin = Paths.get(System.getProperty("java.home"), "bin", "java.exe").toString();
            Process p = new ProcessBuilder(
                javaBin,
                "--add-modules", "jdk.attach",
                "-cp", agentJar.toAbsolutePath().toString(),
                "com.polo4ka.livelogic.LiveLogicEarlyGuard",
                String.valueOf(pid),
                agentJar.toAbsolutePath().toString()
            ).redirectErrorStream(true).start();
            p.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Throwable ignored) {}
    }

    public static Instrumentation getInst() { if (instrumentation == null) instrumentation = (Instrumentation) System.getProperties().get("livelogic.inst"); return instrumentation; } public static int redefineClassesFromJar(Path jarPath) throws Exception { getInst();
        ensureAgentAttached();
        if (instrumentation == null || !instrumentation.isRedefineClassesSupported()) return -1;
        Map<String, byte[]> newBytes = new HashMap<>();
        try (var jar = new JarFile(jarPath.toFile())) {
            var entries = jar.entries();
            while (entries.hasMoreElements()) {
                var je = entries.nextElement();
                if (je.getName().endsWith(".class") && !je.getName().startsWith("META-INF")) {
                    String clsName = je.getName().substring(0, je.getName().length() - 6).replace('/', '.');
                    newBytes.put(clsName, jar.getInputStream(je).readAllBytes());
                }
            }
        }
        if (newBytes.isEmpty()) return 0;
        List<ClassDefinition> defs = new ArrayList<>();
        for (Class<?> loaded : instrumentation.getAllLoadedClasses()) {
            byte[] bytes = newBytes.get(loaded.getName());
            if (bytes != null && instrumentation.isModifiableClass(loaded)) {
                defs.add(new ClassDefinition(loaded, bytes));
            }
        }
        if (!defs.isEmpty()) {
            instrumentation.redefineClasses(defs.toArray(new ClassDefinition[0]));
        }
        return defs.size();
    }

        @Override
    public Object create(ModContainer mod, String value, Class type) throws LanguageAdapterException {
        try { return type.getDeclaredConstructor().newInstance(); } catch (Exception e) { throw new LanguageAdapterException(e); }
    }
}