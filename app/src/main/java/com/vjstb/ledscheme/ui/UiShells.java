package com.vjstb.ledscheme.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JPanel;

/** Оболочки главного окна: классическая, «Маршрут» и «Рабочие столы» (см. {@link UiShell}, {@link UiShellKind}). */
final class UiShells {

    private UiShells() {
    }

    /** {@code hideSwitcher} — тестовая сборка варианта управления Сетапом ({@link SetupVariant}): полоса этапов скрыта. */
    static UiShell create(UiShellKind kind, boolean hideSwitcher) {
        return switch (kind) {
            case GUIDE -> new Guide();
            case WORKSPACES -> new Workspaces();
            default -> new Classic(hideSwitcher);
        };
    }

    /** Карточки этапов в центре окна: общая часть классической оболочки и «Маршрута». */
    private static final class Cards {
        private final CardLayout layout = new CardLayout();
        private final JPanel content = new JPanel(layout);

        void install(UiShell.Context ctx) {
            for (StagePanel p : ctx.panels()) {
                content.add(p.component(), p.stageId());
            }
            ctx.frame().add(content, BorderLayout.CENTER);
        }

        void show(String stage) {
            layout.show(content, stage);
        }
    }

    private static final class Classic implements UiShell {
        private final boolean hideSwitcher;
        private final Cards cards = new Cards();
        private UiShell.Context ctx;

        Classic(boolean hideSwitcher) {
            this.hideSwitcher = hideSwitcher;
        }

        @Override
        public void install(UiShell.Context ctx) {
            this.ctx = ctx;
            StageSwitcher switcher = new StageSwitcher(this::showStage);
            switcher.setVisible(!hideSwitcher);
            ctx.topBar().add(switcher, BorderLayout.CENTER);
            cards.install(ctx);
        }

        @Override
        public void showStage(String stage) {
            ctx.activate(stage);
            cards.show(stage);
        }
    }

    private static final class Guide implements UiShell {
        private final Cards cards = new Cards();
        private UiShell.Context ctx;
        private GuideShell guide;

        @Override
        public void install(UiShell.Context ctx) {
            this.ctx = ctx;
            List<String> ids = new ArrayList<>();
            for (StagePanel p : ctx.panels()) {
                ids.add(p.stageId());
            }
            cards.install(ctx);
            guide = new GuideShell(ids, this::showStage, ctx.settings().activeProfile().isGuideSimple(),
                    ctx.settings()::setGuideSimple);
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
            ctx.frame().add(guide.stepper(), BorderLayout.WEST);
            ctx.southBar().add(guide.navBar(), BorderLayout.NORTH);
            guide.setCurrent(StageSwitcher.SETUP);
        }

        @Override
        public void showStage(String stage) {
            ctx.activate(stage);
            cards.show(stage);
            guide.setCurrent(stage);
        }
    }

    private static final class Workspaces implements UiShell {
        private WorkspaceShell shell;

        @Override
        public void install(UiShell.Context ctx) {
            List<String> ids = new ArrayList<>();
            for (StagePanel p : ctx.panels()) {
                ids.add(p.stageId());
            }
            // панели этапов переезжают в панели столов; текущая панель — сфокусированная
            shell = new WorkspaceShell(ctx.panels(), ids, WorkspaceDesks.parse(ctx.settings().activeProfile().getWorkspaceDesks()),
                    desks -> ctx.settings().setWorkspaceDesks(WorkspaceDesks.serialize(desks)), ctx::activatePanel,
                    ctx::createExtra, ctx.model());
            ctx.frame().add(shell.view(), BorderLayout.CENTER);
        }

        @Override
        public void showStage(String stage) {
            shell.showStage(stage); // сама сообщит окну о смене этапа через фокус панели
        }
    }
}
