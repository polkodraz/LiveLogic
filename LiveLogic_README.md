# LiveLogic — Умный менеджер модов, защита от вылетов и Hot-Reload (Fabric)

**LiveLogic** — мод-защитник и менеджер модов для Fabric с горячей подгрузкой без перезапуска игры.

### ⚡ Что умеет:
* **Защита от крашей (`mods/quarantine`)**: до запуска игры сам отлавливает сломанные, дублирующиеся и несовместимые моды, убирает их в карантин и показывает отчёт после логотипа Mojang.
* **Менеджер в игре (`Esc -> LiveLogic: Моды`)**: поиск, фильтры, вкл/выкл и удаление модов, диагностика ошибок (`? Инфо`) и смена языка (**RU / EN**).
* **Горячая загрузка (`mods/hot_test`)**: закидывай `[HOT]`-модули прямо во время игры — они подгрузятся сами без перезапуска.
* **Режим разработчика (`Java Agent`)**: с флагом `-javaagent:путь/к/livelogic.jar` обновляет код внутри уже загруженных классов (включая Mixin) на лету.

### 💬 Команды:
* `/live status` — статус правил, `[HOT]`-модулей и агента.
* `/live reload` — перезагрузка конфига `livelogic.json`.
* `/live checkmods` / `/live badmods` — проверка `mods` на ошибки и дубликаты.
* `/live hot list` / `/live hot reload` — список и перезагрузка модулей из `mods/hot_test`.
* `/live run <action>` — запуск своего действия из конфига.

### 🚀 Как использовать на полную:
1. Кинь `.jar` мода в `mods` (требуется **Fabric API** под вашу версию игры) — рабочие папки создадутся сами.
2. Управляй модами через `Esc -> LiveLogic: Моды`, а новые модули кидай в `mods/hot_test` прямо в игре.
3. *(Для разработчиков)* Добавь `-javaagent:путь/к/mods/livelogic.jar` в аргументы JVM лаунчера, чтобы менять код модов в реальном времени.

---

# LiveLogic — Smart Mod Manager, Crash Guard & Hot-Reload (Fabric)

**LiveLogic** is a Fabric crash-guard utility and in-game mod manager with live hot-reloading without restarting Minecraft.

### ⚡ Key Features:
* **Pre-Launch Crash Guard (`mods/quarantine`)**: Catches corrupted, duplicate, or incompatible mods before startup, isolates them into `mods/quarantine`, and opens an interactive report right after the Mojang screen.
* **In-Game Mod Manager (`Esc -> LiveLogic: Mods`)**: Search bar, status filters, enable/disable/delete controls, issue diagnostics (`? Info`), and built-in **RU / EN** language switcher.
* **Hot-Reloading (`mods/hot_test`)**: Drop `[HOT]` modules while playing — they load automatically without a restart.
* **Developer Mode (`Java Agent`)**: With `-javaagent:path/to/livelogic.jar`, redefines method bodies of already loaded classes (including Mixins) on the fly.

### 💬 Commands:
* `/live status` — Active rules, `[HOT]` modules, and agent status.
* `/live reload` — Reloads `config/livelogic.json`.
* `/live checkmods` / `/live badmods` — Checks `mods` for issues and duplicates.
* `/live hot list` / `/live hot reload` — Lists and reloads modules in `mods/hot_test`.
* `/live run <action>` — Executes a custom action from config.

### 🚀 How to Use:
1. Place the mod `.jar` into `mods` (**Fabric API** for your game version required) — directories are created automatically.
2. Manage mods via `Esc -> LiveLogic: Mods` and drop new modules into `mods/hot_test` in real time.
3. *(For developers)* Add `-javaagent:path/to/mods/livelogic.jar` to your launcher's JVM arguments for live code updates.