package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.service.Modules;
import com.vjstb.ledscheme.theme.VisualTheme.Workspace;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.util.List;
import javax.swing.JPanel;

/** Оболочки главного окна: классическая, «Маршрут» и «Рабочие столы» (см. {@link UiShell}, {@link UiShellKind}). */
final class UiShells {

    private UiShells() {
    }

    /** {@code hideSwitcher} — тестовая сборка варианта управления Сетапом ({@link SetupVariant}): полоса этапов скрыта. */
    static UiShell create(UiShellKind kind, boolean hideSwitcher, StageNavigation navigation) {
        return create(kind, hideSwitcher, navigation, null);
    }

    static UiShell create(UiShellKind kind, boolean hideSwitcher, StageNavigation navigation, Workspace workspace) {
        return switch (kind) {
            case GUIDE -> new Guide(navigation, workspace);
            case WORKSPACES -> new Workspaces(navigation, workspace);
            default -> new Classic(hideSwitcher, navigation, hideSwitcher ? null : workspace);
        };
    }

    private abstract static class Shell implements UiShell {
        final StageNavigation navigation;
        Context ctx;

        Shell(StageNavigation navigation) {
            this.navigation = navigation;
        }

        List<String> stageIds() {
            return navigation.ordered(ctx.panels().stream().map(StagePanel::stageId).toList());
        }
    }

    /** Карточки этапов в центре окна: общая часть классической оболочки и «Маршрута». */
    private static final class Cards {
        private final CardLayout layout = new CardLayout();
        private final JPanel content = new JPanel(layout);

        void install(UiShell.Context ctx) {
            for (StagePanel p : ctx.panels()) {
                content.add(p.component(), p.stageId());
            }
        }

        void show(String stage) {
            layout.show(content, stage);
        }

        /** Добавляет карточки панелей, появившихся после включения модуля (убранные просто становятся недостижимы). */
        void sync(UiShell.Context ctx) {
            java.util.Set<java.awt.Component> have = new java.util.HashSet<>(java.util.Arrays.asList(content.getComponents()));
            for (StagePanel p : ctx.panels()) {
                if (!have.contains(p.component())) {
                    content.add(p.component(), p.stageId());
                }
            }
            content.revalidate();
        }
    }

    private static final class Classic extends Shell {
        private final boolean hideSwitcher;
        private final Cards cards = new Cards();
        private String current = StageSwitcher.SETUP;
        private StageSwitcher switcher;

        private final Workspace workspace;
        private ThemeWorkspaceGrid grid;

        Classic(boolean hideSwitcher, StageNavigation navigation, Workspace workspace) {
            super(navigation);
            this.hideSwitcher = hideSwitcher;
            this.workspace = workspace;
        }

        @Override
        public void install(UiShell.Context ctx) {
            this.ctx = ctx;
            boolean vertical = workspace == null ? navigation.vertical()
                    : workspace.regions().stages().h() > workspace.regions().stages().w();
            switcher = new StageSwitcher(this::showStage, stageIds(), vertical);
            switcher.setVisible(!hideSwitcher);
            cards.install(ctx);
            if (workspace != null) {
                grid = new ThemeWorkspaceGrid(workspace, switcher, cards.content, ctx::availableThemeAction);
                ctx.hideTopBar();
                ctx.frame().add(grid, BorderLayout.CENTER);
            } else if (navigation.edge == null || hideSwitcher) {
                ctx.topBar().add(switcher, BorderLayout.CENTER);
                ctx.frame().add(cards.content, BorderLayout.CENTER);
            } else {
                ctx.frame().add(navigation.around(cards.content, switcher), BorderLayout.CENTER);
            }
        }

        @Override
        public void showStage(String stage) {
            boolean available = ctx.panels().stream().anyMatch(panel -> panel.stageId().equals(stage)
                    && (panel.requiredModule() == null || Modules.isEnabled(panel.requiredModule())));
            if (!available) {
                switcher.select(current);
                return;
            }
            current = stage;
            ctx.activate(stage);
            cards.show(stage);
            switcher.select(stage);
        }

        @Override
        public void modulesChanged() {
            cards.sync(ctx);
            if (grid != null) grid.refreshActions();
            List<String> ids = stageIds();
            switcher.rebuild(ids);
            showStage(ids.contains(current) ? current : StageSwitcher.SETUP);
        }
    }

    private static final class Guide extends Shell {
        private final Cards cards = new Cards();
        private GuideShell guide;
        private final Workspace workspace;
        private ThemeWorkspaceGrid grid;

        Guide(StageNavigation navigation, Workspace workspace) {
            super(navigation);
            this.workspace = workspace;
        }

        private List<String> steps() {
            return stageIds().stream().filter(s -> !StageSwitcher.LIBRARIES.equals(s)).toList();
        }

        @Override
        public void install(UiShell.Context ctx) {
            this.ctx = ctx;
            for (StagePanel p : ctx.panels()) {
                p.adaptForShell(UiShellKind.GUIDE);
            }
            cards.install(ctx);
            String edge = navigation.edge;
            if (workspace != null) {
                var rail = workspace.regions().stages();
                edge = rail.h() > rail.w() ? BorderLayout.WEST : BorderLayout.NORTH;
            }
            guide = new GuideShell(steps(), this::showStage, ctx.settings().activeProfile().isGuideSimple(),
                    ctx.settings()::setGuideSimple, edge);
            // готовность по проекту: экраны есть, цепочки построены; остальные этапы отмечаются по посещению
            com.vjstb.ledscheme.service.AppModel model = ctx.model();
            guide.setCompletion(stage -> {
                com.vjstb.ledscheme.model.Scene scene = model.getCurrentScene();
                if (scene == null) {
                    return StageSwitcher.SETUP.equals(stage) ? Boolean.FALSE : null;
                }
                if (StageSwitcher.SETUP.equals(stage)) {
                    return !scene.getScreens().isEmpty();
                }
                if (StageSwitcher.POWER.equals(stage)) {
                    return !scene.getScreens().isEmpty() && !scene.getPowerChains().isEmpty();
                }
                if (StageSwitcher.SIGNAL.equals(stage)) {
                    return !scene.getScreens().isEmpty() && !scene.getSignalChains().isEmpty();
                }
                return null;
            });
            model.addListener(() -> javax.swing.SwingUtilities.invokeLater(() -> {
                guide.refresh();
                if (guide.current() != null) {
                    guide.setCurrent(guide.current());
                }
            }));
            ctx.hideTopBar(); // шапку рисует сама оболочка
            if (workspace == null) ctx.frame().add(guide.build(cards.content, ctx), BorderLayout.CENTER);
            else {
                grid = guide.buildGrid(cards.content, ctx, workspace);
                ctx.frame().add(grid, BorderLayout.CENTER);
            }
            guide.setCurrent(StageSwitcher.SETUP);
        }

        @Override
        public void showStage(String stage) {
            if (!stageIds().contains(stage)) return;
            ctx.activate(stage);
            cards.show(stage);
            guide.setCurrent(stage);
        }

        @Override
        public void modulesChanged() {
            cards.sync(ctx);
            guide.setSteps(steps());
            if (grid != null) grid.refreshActions();
            showStage(stageIds().contains(guide.current()) ? guide.current() : StageSwitcher.SETUP);
        }
    }

    private static final class Workspaces extends Shell {
        private WorkspaceShell shell;
        private StageSwitcher switcher;
        private final Workspace workspace;
        private ThemeWorkspaceGrid grid;

        Workspaces(StageNavigation navigation, Workspace workspace) {
            super(navigation);
            this.workspace = workspace;
        }

        @Override
        public void install(UiShell.Context ctx) {
            this.ctx = ctx;
            List<String> ids = stageIds();
            boolean vertical = workspace == null ? navigation.vertical()
                    : workspace.regions().stages().h() > workspace.regions().stages().w();
            if (navigation.edge != null) switcher = new StageSwitcher(this::showStage, ids, vertical);
            for (StagePanel p : ctx.panels()) {
                p.adaptForShell(UiShellKind.WORKSPACES);
            }
            // панели этапов переезжают в панели столов; текущая панель — сфокусированная
            shell = new WorkspaceShell(ctx.panels(), ids, WorkspaceDesks.parse(ctx.settings().activeProfile().getWorkspaceDesks()),
                    desks -> ctx.settings().setWorkspaceDesks(WorkspaceDesks.serialize(desks)), panel -> {
                        if (switcher != null) switcher.select(panel.stageId());
                        ctx.activatePanel(panel);
                    },
                    ctx::createExtra, ctx.model());
            ctx.hideTopBar(); // свою верхнюю строку рисует оболочка
            if (workspace != null) {
                JPanel tabs = new JPanel(new BorderLayout());
                tabs.add(shell.navigationForGrid(vertical));
                if (switcher != null) tabs.add(switcher, BorderLayout.SOUTH);
                var tools = workspace.regions().tools();
                grid = new ThemeWorkspaceGrid(workspace, tabs, shell.view(),
                        new DesksTopBar(ctx, tools.h() > tools.w()), ctx::availableThemeAction);
                ctx.frame().add(grid, BorderLayout.CENTER);
                return;
            }
            JPanel root = new JPanel(new BorderLayout());
            root.add(new DesksTopBar(ctx), BorderLayout.NORTH);
            root.add(switcher == null ? shell.view() : navigation.around(shell.view(), switcher), BorderLayout.CENTER);
            ctx.frame().add(root, BorderLayout.CENTER);
        }

        @Override
        public void showStage(String stage) {
            shell.showStage(stage); // сама сообщит окну о смене этапа через фокус панели
        }

        @Override
        public void modulesChanged() {
            List<String> ids = stageIds();
            if (switcher != null) switcher.rebuild(ids);
            if (grid != null) grid.refreshActions();
            shell.updateAvailable(ctx.panels(), ids, WorkspaceDesks.parse(ctx.settings().activeProfile().getWorkspaceDesks()));
        }
    }
}
