package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.sync.ProjectArchiveClient;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;

/**
 * «История версий…» одного облачного проекта — кто и когда сохранял (см.
 * {@code GET /api/projects/{id}/versions}, доступно ВСЕМ, не только автору — по
 * прямому запросу пользователя: "каждый должен иметь доступ к этой истории").
 * Два действия на выбранной версии: скачать её содержимое как отдельную локальную
 * копию (для просмотра/переноса правок вручную — сама эта копия ПОМНИТ, что она из
 * СТАРОЙ ревизии, поэтому попытка сохранить её в облако корректно упрётся в
 * конфликт версий, а не тихо откатит чужие более новые правки), либо восстановить
 * эту версию как новую ТЕКУЩУЮ (см. {@code POST .../restore/{revision}} — история
 * не переписывается, откат сам становится новой записью в истории).
 */
public class ProjectHistoryDialog extends JDialog {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final ProjectArchiveClient client;
    private final String token;
    private final String cloudProjectId;
    private final AppModel model;
    private final Runnable onChanged;

    private final DefaultListModel<ProjectArchiveClient.VersionSummaryDto> listModel = new DefaultListModel<>();
    private final JList<ProjectArchiveClient.VersionSummaryDto> list = new JList<>(listModel);
    private final JLabel status = new JLabel(" ");

    ProjectHistoryDialog(Window owner, ProjectArchiveClient client, String token, String cloudProjectId,
                          String projectName, AppModel model, Runnable onChanged) {
        super(owner, libraryText("history.title", projectName), ModalityType.APPLICATION_MODAL);
        this.client = client;
        this.token = token;
        this.cloudProjectId = cloudProjectId;
        this.model = model;
        this.onChanged = onChanged;

        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new NamedRenderer<ProjectArchiveClient.VersionSummaryDto>(
                d -> libraryText("history.revision", d.revision()),
                d -> libraryText("history.savedBy", d.savedByUsername(), d.savedAt())));
        JScrollPane listScroll = new JScrollPane(list);
        listScroll.setPreferredSize(new Dimension(420, 260));
        content.add(listScroll, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        status.setForeground(Palette.MUTED);
        bottom.add(status, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        JButton downloadVersion = new JButton(libraryText("downloadAsACopy"));
        downloadVersion.addActionListener(e -> downloadSelected());
        buttons.add(downloadVersion);
        JButton restore = new JButton(libraryText("restoreAsCurrent"));
        restore.addActionListener(e -> restoreSelected());
        buttons.add(restore);
        JButton close = new JButton(libraryText("close"));
        close.addActionListener(e -> dispose());
        buttons.add(close);
        bottom.add(buttons, BorderLayout.EAST);
        content.add(bottom, BorderLayout.SOUTH);

        setContentPane(content);
        pack();
        setLocationRelativeTo(owner);

        load();
    }

    private void load() {
        status.setText(libraryText("loading"));
        new SwingWorker<List<ProjectArchiveClient.VersionSummaryDto>, Void>() {
            @Override
            protected List<ProjectArchiveClient.VersionSummaryDto> doInBackground() throws Exception {
                return client.versions(token, cloudProjectId);
            }

            @Override
            protected void done() {
                try {
                    List<ProjectArchiveClient.VersionSummaryDto> items = get();
                    listModel.clear();
                    items.forEach(listModel::addElement);
                    status.setText(items.isEmpty() ? libraryText("noVersionHistoryYet") : " ");
                } catch (Exception ex) {
                    status.setText(UiKit.errorMessage(ex));
                }
            }
        }.execute();
    }

    /** Копия ПОМНИТ, из какой (не обязательно последней) ревизии она скачана — см.
     *  class-javadoc: попытка сохранить её поверх более новой облачной версии
     *  корректно уйдёт в конфликт, а не тихо откатит чужие правки. */
    private void downloadSelected() {
        ProjectArchiveClient.VersionSummaryDto selected = list.getSelectedValue();
        if (selected == null) {
            status.setText(libraryText("selectAVersionFromTheList"));
            return;
        }
        status.setText(libraryText("downloading"));
        new SwingWorker<Project, Void>() {
            @Override
            protected Project doInBackground() throws Exception {
                ProjectArchiveClient.VersionDto dto = client.getVersion(token, cloudProjectId, selected.revision());
                Project p = MAPPER.readValue(dto.projectJson(), Project.class);
                p.setCloudId(cloudProjectId);
                p.setCloudRevision(dto.revision());
                return p;
            }

            @Override
            protected void done() {
                try {
                    Project imported = model.importProject(get());
                    status.setText(libraryText("history.downloaded", imported.getName(), selected.revision()));
                } catch (Exception ex) {
                    status.setText(UiKit.errorMessage(ex));
                }
            }
        }.execute();
    }

    private void restoreSelected() {
        ProjectArchiveClient.VersionSummaryDto selected = list.getSelectedValue();
        if (selected == null) {
            status.setText(libraryText("selectAVersionFromTheList"));
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(this,
                libraryText("history.restore", selected.revision()),
                libraryText("restoreVersion"), JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        status.setText(libraryText("restoring"));
        new SwingWorker<ProjectArchiveClient.ProjectDto, Void>() {
            @Override
            protected ProjectArchiveClient.ProjectDto doInBackground() throws Exception {
                return client.restore(token, cloudProjectId, selected.revision());
            }

            @Override
            protected void done() {
                try {
                    ProjectArchiveClient.ProjectDto restored = get();
                    status.setText(libraryText("history.restored", restored.revision()));
                    onChanged.run();
                    load();
                } catch (Exception ex) {
                    status.setText(UiKit.errorMessage(ex));
                }
            }
        }.execute();
    }
}
