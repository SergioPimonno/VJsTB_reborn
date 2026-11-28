package com.vjstb.ledscheme.ui;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.vjstb.ledscheme.AppInfo;
import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ContentSection;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * Приветственный тур при первом запуске — коротко знакомит с темой оформления и
 * тем, где искать остальную персонализацию (цвета/предпочтения/горячие клавиши).
 * Доступен повторно через Настройки → «Показать приветствие снова» (см.
 * MainMenuBar) — тогда не трогает флаг «показан один раз» дополнительным разом,
 * это уже не первый показ.
 */
public class OnboardingDialog extends JDialog {

    /** «whatsnew» — страница «Что нового» после обновления, «scenarios» — последний
     *  шаг с переходом к интерактивным сценариям (запрос 2026-10-01: человек сам их
     *  вряд ли найдёт, поэтому тур заканчивается открытием списка сценариев). */
    private static final String[] STEPS = {"welcome", "whatsnew", "workflow", "theme", "personalization",
            "scenarios"};

    /** Шаги «welcome»/«workflow»/«personalization» — текст (заголовок+тело), общая
     *  справочная данные (Task #135/v2.0), редактируется только через отдельную
     *  админ-консоль (ledscheme-admin), см. GuideDialog. Шаг «theme» с переключателями
     *  темы оформления остаётся функциональным/не редактируемым как текст. */
    static List<ContentSection> defaultSections() {
        if (com.vjstb.ledscheme.ProductIdentity.isManager()) return List.of(
                new ContentSection(com.vjstb.ledscheme.ProductIdentity.name() + " v" + AppInfo.VERSION,
                        UiText.get("managerWorkplace", "welcome.body")),
                new ContentSection(UiText.get("welcome", "workflow.title"), UiText.get("managerWorkplace", "workflow.body")),
                new ContentSection(UiText.get("welcome", "personalization.title"), UiText.get("welcome", "personalization.body")));
        return List.of(
                new ContentSection(UiText.get("welcome", "welcome.title", AppInfo.VERSION), UiText.get("welcome", "welcome.body")),
                new ContentSection(UiText.get("welcome", "workflow.title"), UiText.get("welcome", "workflow.body")),
                new ContentSection(UiText.get("welcome", "personalization.title"), UiText.get("welcome", "personalization.body")));
    }

    private final CardLayout cards = new CardLayout();
    private final JPanel cardsPanel = new JPanel(cards);
    private final JButton back = new JButton(UiText.get("helpUi", "back"));
    private final JButton next = new JButton(UiText.get("helpUi", "next"));
    private final JButton finish = new JButton(UiText.get("helpUi", "welcome.finish"));
    private final AppModel model;
    private final SettingsManager settings;
    private javax.swing.JScrollPane welcomePanel;
    private javax.swing.JScrollPane workflowPanel;
    private javax.swing.JScrollPane personalizationPanel;
    private int step = 0;

    public OnboardingDialog(Window owner, AppModel model, SettingsManager settings) {
        super(owner, UiText.get("helpUi", "welcome.title"), ModalityType.APPLICATION_MODAL);
        this.model = model;
        this.settings = settings;

        rebuildTextSteps();
        cardsPanel.add(scrollWrap(buildWhatsNewStep()), STEPS[1]);
        cardsPanel.add(scrollWrap(buildThemeStep(owner)), STEPS[3]);
        cardsPanel.add(scrollWrap(buildScenariosStep()), STEPS[5]);

        JPanel content = new JPanel(new BorderLayout());
        content.add(cardsPanel, BorderLayout.CENTER);

        JPanel nav = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        JButton skip = new JButton(UiText.get("helpUi", "skip"));
        skip.addActionListener(e -> {
            settings.markOnboardingDone(AppInfo.VERSION);
            dispose();
        });
        back.addActionListener(e -> goTo(step - 1));
        next.addActionListener(e -> goTo(step + 1));
        // «Принудительный» переход (запрос 2026-10-01): последняя кнопка тура не просто
        // закрывает окно, а сразу открывает список интерактивных сценариев.
        finish.addActionListener(e -> {
            settings.markOnboardingDone(AppInfo.VERSION);
            dispose();
            ScenarioListDialog.show(owner, model.getWorkspace().getLibrary().getInteractiveScenarios());
        });
        nav.add(skip);
        nav.add(back);
        nav.add(next);
        nav.add(finish);
        content.add(nav, BorderLayout.SOUTH);

        setContentPane(content);
        setSize(520, 440);
        setLocationRelativeTo(owner);
        goTo(0);
    }

    static List<ContentSection> sectionsFor(List<ContentSection> synced) {
        if (com.vjstb.ledscheme.ProductIdentity.isManager()) return defaultSections();
        List<ContentSection> matching = HelpSections.inCurrentLanguage(synced);
        // The three editable cards correspond to fixed positions in the tour.
        return matching.size() == 3 ? matching : defaultSections();
    }

    /** Пересобирает ТОЛЬКО текстовые шаги (welcome/workflow/personalization) — «theme»
     *  с переключателями темы строится один раз в конструкторе и не трогается при
     *  редактировании текста. CardLayout.add с уже занятым именем не убирает
     *  СТАРЫЙ компонент из контейнера сам — убираем его явно, иначе он остаётся
     *  осиротевшим потомком cardsPanel при каждом повторном редактировании. */
    private void rebuildTextSteps() {
        List<ContentSection> s = sectionsFor(model.getWorkspace().getLibrary().getOnboardingSections());
        if (welcomePanel != null) {
            cardsPanel.remove(welcomePanel);
        }
        welcomePanel = scrollWrap(step(s.get(0).getTitle(), s.get(0).getBodyHtml()));
        cardsPanel.add(welcomePanel, STEPS[0]);

        if (workflowPanel != null) {
            cardsPanel.remove(workflowPanel);
        }
        workflowPanel = scrollWrap(step(s.get(1).getTitle(), s.get(1).getBodyHtml()));
        cardsPanel.add(workflowPanel, STEPS[2]);

        if (personalizationPanel != null) {
            cardsPanel.remove(personalizationPanel);
        }
        personalizationPanel = scrollWrap(step(s.get(2).getTitle(), s.get(2).getBodyHtml()));
        cardsPanel.add(personalizationPanel, STEPS[4]);
    }

    private void goTo(int newStep) {
        step = Math.max(0, Math.min(STEPS.length - 1, newStep));
        cards.show(cardsPanel, STEPS[step]);
        back.setEnabled(step > 0);
        boolean last = step == STEPS.length - 1;
        next.setVisible(!last);
        finish.setVisible(last);
    }

    /** Без ширины в CSS у HTML-label preferredSize получается ПОЧТИ
     *  неограниченным (естественная ширина в одну строку, проверено эмпирически:
     *  ~1100px на реальном тексте) — со шириной, наоборот, JLabel.getPreferredSize()
     *  её игнорирует (см. {@link NamedRenderer} этой кодовой базы) и снова
     *  отчитывается "естественной" шириной, а рисуется уже по навязанной, более
     *  узкой — середина длинных строк молча пропадает без переноса. Оба пути
     *  ломают отображение в диалоге фиксированного размера (баг-репорт:
     *  обрезанный текст в приветствии). Правильный путь — не бороться с
     *  preferredSize вообще, а сделать саму панель шага {@link Scrollable} с
     *  {@code getScrollableTracksViewportWidth()==true}: тогда JViewport задаёт
     *  ей РЕАЛЬНУЮ ширину вьюпорта (не её собственный preferredSize), HTML
     *  переносится по словам по этой настоящей ширине при обычной раскладке/
     *  отрисовке (без единого ручного View.setSize/setPreferredSize трюка), а
     *  высота остаётся свободной под скролл. */
    private static final class WidthTrackingPanel extends JPanel implements Scrollable {
        WidthTrackingPanel(java.awt.LayoutManager layout) {
            super(layout);
        }

        @Override
        public java.awt.Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 100;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private JPanel step(String title, String html) {
        JPanel p = new WidthTrackingPanel(new BorderLayout());
        p.setBorder(BorderFactory.createEmptyBorder(20, 24, 10, 24));
        JLabel body = new JLabel("<html><body>"
                + "<div style='font-size:16px;font-weight:bold;margin-bottom:10px;'>" + title + "</div>"
                + html + "</body></html>");
        p.add(body, BorderLayout.NORTH);
        return p;
    }

    /** Оборачивает шаг в {@link javax.swing.JScrollPane} перед добавлением в
     *  {@code cardsPanel} — шаг «Остальная персонализация» (несколько абзацев +
     *  список) при фиксированном размере диалога {@code setSize(480, 360)}
     *  обрезался снизу без скролла (баг-репорт: обрезанный текст в приветствии).
     *  Отдельным шагом от {@link #step}, чтобы {@link #buildThemeStep}
     *  по-прежнему мог дозаполнять возвращённую {@link JPanel} (радиокнопки темы)
     *  до оборачивания. */
    private javax.swing.JScrollPane scrollWrap(JPanel p) {
        javax.swing.JScrollPane scroll = new javax.swing.JScrollPane(p);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        return scroll;
    }

    /** Страница «Что нового в vX» — текст лежит в ресурсе {@code whats-new.html} (его надо
     *  обновлять при каждом релизе, см. {@code WhatsNewResourceTest}); внизу — ссылка на
     *  полный журнал изменений. */
    private JPanel buildWhatsNewStep() {
        JPanel p = step(UiText.get("helpUi", "release.title", AppInfo.VERSION), loadWhatsNewHtml());
        JButton full = new JButton(UiText.get("helpUi", "release.openLog"));
        full.addActionListener(e -> {
            try {
                java.awt.Desktop.getDesktop().browse(java.net.URI.create(AppInfo.REPOSITORY_URL
                        + "/blob/master/CHANGELOG.md"));
            } catch (Exception ex) {
                javax.swing.JOptionPane.showMessageDialog(this, AppInfo.REPOSITORY_URL
                        + "/blob/master/CHANGELOG.md", UiText.get("helpUi", "release.log"), javax.swing.JOptionPane.INFORMATION_MESSAGE);
            }
        });
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        row.add(full);
        p.add(row, BorderLayout.CENTER);
        return p;
    }

    /** Текст страницы «Что нового» из ресурса; без ресурса — короткая заглушка, чтобы
     *  тур не падал из-за отсутствующего файла. */
    static String loadWhatsNewHtml() {
        String resource = UiText.en() ? "/whats-new.en.html" : "/whats-new.html";
        try (java.io.InputStream in = OnboardingDialog.class.getResourceAsStream(resource)) {
            if (in != null) {
                return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (java.io.IOException ignored) {
            // ниже вернём заглушку
        }
        return UiText.get("helpUi", "release.fallback");
    }

    private JPanel buildScenariosStep() {
        return step(UiText.get("helpUi", "welcome.scenarios.title"), UiText.get("helpUi", "welcome.scenarios.body"));
    }

    private JPanel buildThemeStep(Window owner) {
        JPanel p = step(UiText.get("helpUi", "theme.title"), UiText.get("helpUi", "theme.body"));
        JPanel radios = new JPanel();
        radios.setLayout(new BoxLayout(radios, BoxLayout.Y_AXIS));
        radios.setAlignmentX(Component.LEFT_ALIGNMENT);
        JRadioButton dark = new JRadioButton(UiText.get("helpUi", "theme.dark"), true);
        JRadioButton light = new JRadioButton(UiText.get("helpUi", "theme.light"), false);
        dark.setAlignmentX(Component.LEFT_ALIGNMENT);
        light.setAlignmentX(Component.LEFT_ALIGNMENT);
        ButtonGroup group = new ButtonGroup();
        group.add(dark);
        group.add(light);
        dark.addActionListener(e -> applyTheme(owner, new FlatDarkLaf()));
        light.addActionListener(e -> applyTheme(owner, new FlatLightLaf()));
        radios.add(dark);
        radios.add(light);
        JPanel radiosWrap = new JPanel(new BorderLayout());
        radiosWrap.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        radiosWrap.add(radios, BorderLayout.NORTH);
        p.add(radiosWrap, BorderLayout.CENTER);
        return p;
    }

    private void applyTheme(Window owner, javax.swing.LookAndFeel laf) {
        try {
            UIManager.setLookAndFeel(laf);
            SwingUtilities.updateComponentTreeUI(owner);
            SwingUtilities.updateComponentTreeUI(this);
        } catch (Exception ignored) {
            // не критично — останется текущая тема
        }
    }

}
