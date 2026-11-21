package com.vjstb.ledscheme.ui;

import java.util.List;

/**
 * What the old interface let a person do, as a checklist for a theme: every stage and every window command. The designer
 * compares a network with it: a function is <em>in the theme</em> when the network places it (a stage panel with a way to
 * switch to it, a button with the command), <em>only in the window menu</em> when the theme leaves it to the menu bar
 * (the menu is not part of a theme and is always there), and <em>missing</em> when a person could not get to it.
 */
final class FunctionCatalog {
    enum Kind { STAGE, COMMAND }

    /** {@code ref}: stage id ("power") or command id ("app:undo"). */
    record Function(String id, String ru, String en, Kind kind, String ref) {
        boolean stage() {
            return kind == Kind.STAGE;
        }
    }

    static final List<Function> ALL = List.of(
            stage("setup", "Сетап: проекты, экраны, кабинеты", "Setup: projects, screens, cabinets"),
            stage("power", "Питание: цепи и расключение", "Power: circuits and wiring"),
            stage("signal", "Сигнал: цепочки и порты", "Signal: chains and ports"),
            stage("masks", "Генерация масок", "Mask generation"),
            stage("scene3d", "3D-сцена", "3D scene"),
            stage("output", "Вывод: пакеты и экспорт", "Output: packages and export"),
            stage("libraries", "Библиотеки", "Libraries"),
            command("undo", "Отменить / история отмены", "Undo / undo history"),
            command("guide", "Руководство", "User guide"),
            command("shortcuts", "Справка по горячим клавишам", "Shortcut help"),
            command("hotkeys", "Горячие клавиши (настройка)", "Hotkeys (settings)"),
            command("settings", "Настройки", "Settings"),
            command("modules", "Модули", "Modules"),
            command("look", "Внешний вид", "Appearance"),
            command("planner", "Планер пультовой", "Control room planner"),
            command("vehicle", "Калькулятор транспорта", "Transport calculator"),
            command("vtiming", "Калькулятор видеотайминга", "Video timing calculator"),
            command("cloud", "Облачные проекты", "Cloud projects"),
            command("sync", "Синхронизация библиотеки", "Library sync"),
            command("archive", "Архив проектов", "Project archive"),
            command("novalct", "Экспорт для NovaLCT", "NovaLCT export"),
            command("cabcfg", "Конфиги кабинетов", "Cabinet configs"));

    private FunctionCatalog() {}

    private static Function stage(String id, String ru, String en) {
        return new Function("stage." + id, ru, en, Kind.STAGE, id);
    }

    private static Function command(String id, String ru, String en) {
        return new Function("cmd." + id, ru, en, Kind.COMMAND, "app:" + id);
    }

    /**
     * The named scenarios of the check: what a person does, and which functions it needs. A scenario passes when every
     * function it needs can be reached (placed in the theme or left to the window menu).
     */
    record Scenario(String ru, String en, String group, List<String> needs) {}

    static final List<Scenario> SCENARIOS = List.of(
            new Scenario("Создать проект, сцену и экран", "Create a project, a scene and a screen", "Сетап", List.of("stage.setup")),
            new Scenario("Конструктор кабинетов и конструктива (Сетап → Конструктив)", "Cabinet and structure designer (Setup → Structure)", "Сетап", List.of("stage.setup")),
            new Scenario("Автораспределение питания по фазам", "Automatic power distribution", "Питание", List.of("stage.power")),
            new Scenario("Общая схема питания: блок и связь", "Power overview: block and link", "Питание", List.of("stage.power")),
            new Scenario("Построить цепочки сигнала и порты", "Build signal chains and ports", "Сигнал", List.of("stage.signal")),
            new Scenario("Приёмные карты и блоки питания модулей", "Receiver cards and module power supplies", "Сигнал", List.of("stage.signal")),
            new Scenario("Сгенерировать маску и экспортировать PNG", "Generate a mask and export PNG", "Маски", List.of("stage.masks")),
            new Scenario("3D-сцена: расставить экраны, сохранить ракурс", "3D scene: place screens, save a view", "3D", List.of("stage.scene3d")),
            new Scenario("Собрать пакет вывода и спецификацию", "Build an output package and a specification", "Вывод", List.of("stage.output")),
            new Scenario("Отменить действие и вернуть его", "Undo and redo an action", "Окно", List.of("cmd.undo")),
            new Scenario("Планер пультовой: раскладка и экспорт", "Control room planner: layout and export", "Инструменты", List.of("cmd.planner")),
            new Scenario("Транспорт: подобрать машину и кофры", "Transport: pick a vehicle and cases", "Инструменты", List.of("cmd.vehicle")),
            new Scenario("Библиотеки оборудования", "Equipment libraries", "Библиотеки", List.of("stage.libraries")));
}
