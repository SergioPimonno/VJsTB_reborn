package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.ContentSection;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.ListSelectionModel;

/**
 * «Руководство» — единое место для пояснений, как пользоваться приложением.
 * Текст разделов — общая справочная данные (Task #135/v2.0): синхронизируется с
 * сервера как часть {@link com.vjstb.ledscheme.model.Library} (см.
 * AppModel.applyLibrarySyncItems, кейс GUIDE_TEXT), редактируется только через
 * отдельную админ-консоль (ledscheme-admin) — здесь только просмотр. Если для выбранного языка нет серверного текста — показывается встроенный текст по
 * умолчанию ({@link #defaultSections()}).
 * <p>Список тем слева + панель содержимого справа (классический вид программы
 * «Справка»), а не {@code JTabbedPane} — раньше каждый раздел был отдельной
 * вкладкой, и при разросшемся числе разделов (17) полоса вкладок либо не
 * помещалась в разумную ширину окна, либо переносилась на несколько рядов
 * (баг-репорт «руководство неудобно листать»). Содержимое — {@link JEditorPane}
 * с {@code text/html}, а не {@link javax.swing.JLabel}: он сам переносит текст
 * по фактической ширине панели при изменении размера окна, без ручной
 * перепривязки через {@link UiKit#bindHtmlWrapWidth}, которая существует именно
 * потому, что у {@code JLabel} такого поведения нет.
 */
public class GuideDialog extends JDialog {

    private static final List<String> TOPICS = List.of(
            "components", "saving", "equipmentChecklist", "agentApi", "agentCursors", "appearance", "chains", "controllers", "networks",
            "radialMenu", "screenGroups", "diagram", "graphml", "diagramPorts", "portWiring", "cards",
            "libraries", "load", "receivers", "novaLct", "rigging", "masks", "documentation",
            "transport", "planner", "projection", "scene3d", "content", "cloud", "preferences", "ground");

    private final List<ContentSection> sections;
    private final DefaultListModel<String> topicListModel = new DefaultListModel<>();
    private final JList<String> topicList = new JList<>(topicListModel);
    private final JEditorPane content = new JEditorPane();

    public GuideDialog(Window owner, AppModel model) {
        super(owner, UiText.get("helpUi", "guide.title"), ModalityType.MODELESS);
        sections = sectionsFor(model.getWorkspace().getLibrary().getGuideSections());

        topicList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        topicList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                showSelectedTopic();
            }
        });

        content.setContentType("text/html");
        // space between paragraphs and a calm heading: the sections are long, and without them the text reads as one block
        var styles = ((javax.swing.text.html.HTMLEditorKit) content.getEditorKit()).getStyleSheet();
        styles.addRule("p { margin-top: 0; margin-bottom: 10px; }");
        styles.addRule("h2 { margin-top: 0; margin-bottom: 12px; }");
        styles.addRule("b { font-weight: bold; }");
        content.setEditable(false);
        content.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));

        rebuildTopics();

        JScrollPane listScroll = new JScrollPane(topicList);
        listScroll.setPreferredSize(new Dimension(260, 480));
        JScrollPane contentScroll = new JScrollPane(content);
        contentScroll.getVerticalScrollBar().setUnitIncrement(16);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, listScroll, contentScroll);
        split.setDividerLocation(260);
        split.setResizeWeight(0);

        JPanel root = new JPanel(new BorderLayout());
        root.add(split, BorderLayout.CENTER);
        JPanel bottom = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT));
        JButton scenarios = new JButton(UiText.get("helpUi", "scenarios.title"));
        scenarios.addActionListener(e ->
                ScenarioListDialog.show(owner, model.getWorkspace().getLibrary().getInteractiveScenarios()));
        JButton close = new JButton(UiText.get("helpUi", "close"));
        close.addActionListener(e -> dispose());
        JButton academyText = new JButton(UiText.get("helpUi", "academy.text"));
        academyText.addActionListener(e -> AcademyLinks.open(this, selectedTopicId(), false));
        JButton academyVideo = new JButton(UiText.get("helpUi", "academy.video"));
        academyVideo.addActionListener(e -> AcademyLinks.open(this, selectedTopicId(), true));
        bottom.add(academyText);
        bottom.add(academyVideo);
        bottom.add(scenarios);
        bottom.add(close);
        root.add(bottom, BorderLayout.SOUTH);

        setContentPane(root);
        setSize(860, 560);
        setLocationRelativeTo(owner);
    }

    static List<ContentSection> sectionsFor(List<ContentSection> synced) {
        List<ContentSection> matching = HelpSections.inCurrentLanguage(synced);
        return matching.isEmpty() ? defaultSections() : matching;
    }

    private void rebuildTopics() {
        String previousTitle = topicList.getSelectedValue();
        topicListModel.clear();
        for (ContentSection s : sections) {
            topicListModel.addElement(s.getTitle());
        }
        int idx = previousTitle != null ? topicListModel.indexOf(previousTitle) : -1;
        topicList.setSelectedIndex(idx >= 0 ? idx : (topicListModel.isEmpty() ? -1 : 0));
        showSelectedTopic();
    }

    private String selectedTopicId() {
        String title = topicList.getSelectedValue();
        for (String topic : TOPICS) {
            if (UiText.get("guide", topic + ".title").equals(title)) return topic;
        }
        return null;
    }

    private void showSelectedTopic() {
        int idx = topicList.getSelectedIndex();
        content.setText(idx >= 0 && idx < sections.size()
                ? GuideFormatter.page(sections.get(idx).getTitle(), resolveGuideImages(sections.get(idx).getBodyHtml())) : "");
        content.setCaretPosition(0);
    }

    /** Схема адресов картинок в тексте руководства: {@code src="guide:файл.png"} — файл из ресурсов приложения. */
    static final String IMAGE_SCHEME = "guide:";

    /**
     * Подставляет вместо {@code guide:файл.png} настоящий адрес ресурса {@code /guide/файл.png} внутри приложения.
     * Картинки лежат в jar, а текст руководства может прийти с сервера (синглтон {@code GUIDE_TEXT}), поэтому в тексте
     * хранится только короткая ссылка, одинаково работающая в тексте по умолчанию и в серверном.
     */
    static String resolveGuideImages(String html) {
        if (html == null || !html.contains(IMAGE_SCHEME)) {
            return html;
        }
        java.net.URL base = GuideDialog.class.getResource("/guide/");
        if (base == null) {
            return html;
        }
        String prefix = base.toExternalForm();
        return html.replace("src=\"" + IMAGE_SCHEME, "src=\"" + prefix).replace("src='" + IMAGE_SCHEME, "src='" + prefix);
    }

    /** Встроенный текст руководства (для проверки в тестах: ссылки на картинки, заголовки). */
    static List<ContentSection> defaultSections() {
        return TOPICS.stream()
                .map(topic -> new ContentSection(UiText.get("guide", topic + ".title"), UiText.get("guide", topic + ".body")))
                .toList();
    }
}
