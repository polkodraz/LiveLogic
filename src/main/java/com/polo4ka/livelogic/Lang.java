package com.polo4ka.livelogic;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class Lang {
    private static Boolean isRussian = null;
    private static final Map<String, String> RAW = new LinkedHashMap<>();
    private static final List<Map.Entry<String, String>> SORTED = new ArrayList<>();

    static {
        RAW.put("[LiveLogic Защита] Отброшенные моды", "[LiveLogic Guard] Rejected mods");
        RAW.put("[LiveLogic Защита] Обнаружены проблемные моды", "[LiveLogic Guard] Problematic mods detected");
        RAW.put("LiveLogic: Менеджер модов", "LiveLogic: Mod Manager");
        RAW.put("LiveLogic: Моды", "LiveLogic: Mods");
        RAW.put("Менеджер модов", "Mod Manager");
        RAW.put("Нажми '? Инфо' у проблемного мода", "Click '? Info' on a problematic mod");
        RAW.put("Нажми 'Точно?' ещё раз!", "Click 'Sure?' again!");
        RAW.put("Требуется перезапуск Minecraft!", "Minecraft restart required!");
        RAW.put("Требуется перезапуск", "Restart required");
        RAW.put("Выйти из игры", "Quit Game");
        RAW.put("Закрыть Minecraft", "Close Minecraft");
        RAW.put("Закрыть и играть", "Close & Play");
        RAW.put("Удалить эти моды", "Delete these mods");
        RAW.put("Игра спасена от вылета — эти моды перенесены в mods/quarantine:", "Game saved from crash — these mods were moved to mods/quarantine:");
        RAW.put("Назад к списку", "Back to list");
        RAW.put("Диагностика:", "Diagnostics:");
        RAW.put("Неисправные", "Broken");
        RAW.put("Выкл. все", "Disable all");
        RAW.put("Вкл. все", "Enable all");
        RAW.put("Уд. дубль", "Del. dup");
        RAW.put("Дубликат удалён!", "Duplicate deleted!");
        RAW.put("Удалится после выхода!", "Will be deleted after exit!");
        RAW.put("Дубликат (удалить):", "Duplicate (delete):");
        RAW.put("? Инфо", "? Info");
        RAW.put("Инфо", "Info");
        RAW.put("Ждёт", "Wait");
        RAW.put("Отмена", "Cancel");
        RAW.put("Точно?", "Sure?");
        RAW.put("Удалить:", "Delete:");
        RAW.put("Удалить все", "Delete all");
        RAW.put("Удалить", "Delete");
        RAW.put("Готово", "Done");
        RAW.put("Закрыть", "Close");
        RAW.put("Назад", "Back");
        RAW.put("Все (", "All (");
        RAW.put("Вкл", "On");
        RAW.put("Выкл", "Off");
        RAW.put("ВКЛ", "ON");
        RAW.put("ВЫКЛ", "OFF");
        RAW.put("Вызвал вылет игры (Crash Report) и перемещён в карантин.", "Caused a game crash (Crash Report) and was moved to quarantine.");
        RAW.put("Удали или замени этот мод.", "Remove or replace this mod.");
        RAW.put("Мод упал при запуске.", "The mod crashed during startup.");
        RAW.put("Удали файл или обнови под", "Delete the file or update for");
        RAW.put("Это мод для Forge/NeoForge (у тебя Fabric).", "This is a Forge/NeoForge mod (you are running Fabric).");
        RAW.put("Это мод для Forge/NeoForge (нужна Fabric-версия).", "This is a Forge/NeoForge mod (Fabric version required).");
        RAW.put("Мод для Forge/NeoForge (нужен Fabric).", "Forge/NeoForge mod (Fabric required).");
        RAW.put("Нет fabric.mod.json (не Fabric-мод).", "Missing fabric.mod.json (not a Fabric mod).");
        RAW.put("Нет fabric.mod.json (не является Fabric-модом).", "Missing fabric.mod.json (not a Fabric mod).");
        RAW.put("Скачай Fabric-версию или удали файл.", "Download the Fabric version or remove the file.");
        RAW.put("Удали повреждённый/лишний архив.", "Remove the corrupted/extra archive.");
        RAW.put("Дубликат мода:", "Duplicate mod:");
        RAW.put("Лишний дубликат мода '", "Extra duplicate of mod '");
        RAW.put("Найден дубликат мода '", "Duplicate mod found '");
        RAW.put("' (оставлен правильный:", "' (kept valid:");
        RAW.put(") — удали один из них!", ") — remove one of them!");
        RAW.put("Удали этот лишний файл, правильный уже в игре.", "Delete this extra file, the valid one is already active.");
        RAW.put("Удали старую копию, оставь один файл.", "Delete the old copy, keep only one file.");
        RAW.put("Мод работает, но в файле указана версия Minecraft", "Mod works, but metadata specifies Minecraft version");
        RAW.put("Отключать не нужно — он успешно запустился.", "No need to disable — it launched successfully.");
        RAW.put("Мод для другой версии Minecraft:", "Mod is for a different Minecraft version:");
        RAW.put(" (сейчас 1.21.11).", " (current is 1.21.11).");
        RAW.put(" (сейчас", " (current");
        RAW.put("Скачай версию мода под 1.21.11.", "Download the mod version for 1.21.11.");
        RAW.put("Скачай версию мода под", "Download the mod version for");
        RAW.put("Скачай версию под", "Download the version for");
        RAW.put("Мод под старую версию игры (требует fabric-api", "Mod is for an older game version (requires fabric-api");
        RAW.put("Мод под старую версию игры (требует", "Mod is for an older game version (requires");
        RAW.put("Нет библиотеки '", "Missing library '");
        RAW.put("Не хватает библиотеки '", "Missing dependency '");
        RAW.put("Установи '", "Install '");
        RAW.put("' в папку mods.", "' into the mods folder.");
        RAW.put("' в mods.", "' into mods.");
        RAW.put("Не та версия '", "Wrong version of '");
        RAW.put("' (нужна", "' (requires");
        RAW.put("Обнови '", "Update '");
        RAW.put("Конфликт с '", "Conflict with '");
        RAW.put("Конфликтует с модом '", "Conflicts with mod '");
        RAW.put("' (версия", "' (version");
        RAW.put(", запрещена", ", forbidden");
        RAW.put("Удали один из модов.", "Remove one of the mods.");
        RAW.put("Архив повреждён:", "Archive is corrupted:");
        RAW.put("Архив повреждён.", "Archive is corrupted.");
        RAW.put("Перекачай файл.", "Re-download the file.");
        RAW.put("Использует Mixin (работает только в mods с перезапуском).", "Uses Mixin (works only in mods folder with a restart).");
        RAW.put("Активных модулей нет.", "No active modules.");
        RAW.put("Активны:", "Active:");
        RAW.put("перезагрузок:", "reloads:");
        RAW.put("Правил:", "Rules:");
        RAW.put("Остановлен", "Stopped");
        RAW.put("Дубликат '", "Duplicate '");
        RAW.put("(отключён/упал)", "(disabled/crashed)");
        RAW.put("Детали:", "Details:");
        RAW.put("Проверка модов...", "Checking mods...");
        RAW.put("Дубликат мода", "Duplicate mod");
        RAW.put("найдено", "found");
        RAW.put("файла (", "files (");
        RAW.put("Оставь только одну версию и удали лишнюю.", "Keep only one version and delete the extra.");
        RAW.put("Упал при запуске", "Crashed on startup");
        RAW.put("Заблокирован в hot_test", "Blocked in hot_test");
        RAW.put("(в папке", "(in folder");
        RAW.put("Все моды в порядке!", "All mods are fine!");
        RAW.put("Найдено проблем:", "Issues found:");
        RAW.put("Мод НЕ подошёл:", "Mod incompatible:");
        RAW.put("Проблема:", "Issue:");
        RAW.put("Как исправить:", "How to fix:");
        RAW.put("Причина:", "Reason:");
        RAW.put("Патч применён (", "Patch applied (");
        RAW.put("кл.):", "cls):");
        RAW.put("Класс ещё не открывался", "Class not loaded yet");
        RAW.put("Загружен:", "Loaded:");
        RAW.put("Сбой", "Error");
        RAW.put("Ошибка JSON:", "JSON Error:");
        RAW.put("Ошибка", "Error");
        RAW.put("Логика обновлена без перезапуска!", "Logic updated without restart!");

        SORTED.addAll(RAW.entrySet());
        SORTED.sort((a, b) -> Integer.compare(b.getKey().length(), a.getKey().length()));
    }

    private static Path getLangFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("livelogic_lang.txt");
    }

    public static boolean isRu() {
        if (isRussian == null) {
            try {
                Path f = getLangFile();
                if (Files.exists(f)) {
                    String saved = Files.readString(f, StandardCharsets.UTF_8).trim().toLowerCase();
                    isRussian = saved.startsWith("ru");
                } else {
                    String sys = Locale.getDefault().getLanguage().toLowerCase();
                    isRussian = sys.equals("ru") || sys.equals("uk") || sys.equals("be");
                }
            } catch (Exception e) {
                isRussian = true;
            }
        }
        return isRussian;
    }

    public static void toggle() {
        isRussian = !isRu();
        try {
            Files.createDirectories(getLangFile().getParent());
            Files.writeString(getLangFile(), isRussian ? "ru" : "en", StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
    }

    public static String tr(String ru, String en) {
        return isRu() ? ru : en;
    }

    public static String auto(String text) {
        if (text == null || isRu()) return text;
        String res = text;
        for (Map.Entry<String, String> e : SORTED) {
            if (res.contains(e.getKey())) {
                res = res.replace(e.getKey(), e.getValue());
            }
        }
        return res;
    }

    public static MutableComponent lit(String text) {
        return Component.literal(auto(text));
    }
}