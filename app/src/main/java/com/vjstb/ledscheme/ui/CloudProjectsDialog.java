package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.model.Project;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.sync.LibrarySyncClient;
import com.vjstb.ledscheme.sync.ProjectArchiveClient;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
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
 * «Облачные проекты…» — общее командное хранилище (см. {@code ProjectArchiveController}):
 * любой вошедший инженер/менеджер видит и правит ЛЮБОЙ проект, не только свои.
 * Обязательный контроль версий — сохранение отклоняется (без тихой перезаписи), если
 * кто-то уже сохранил более новую версию с тех пор, как открыта локальная копия; см.
 * {@link Project#getCloudRevision()} и {@link ProjectArchiveClient.ProjectConflictException}.
 *
 * <p>Два списка рядом: слева локальные проекты этого компьютера, справа — все проекты
 * команды в облаке. «Сохранить в облако» создаёт новую запись (если у локального
 * проекта ещё нет привязки) или обновляет существующую по ПРИВЯЗАННОЙ ревизии;
 * «Скачать копию» кладёт выбранный облачный проект в локальный список под новым
 * локальным id, но с привязкой к тому же облачному id/ревизии. «История версий…»
 * показывает, кто и когда сохранял, с возможностью открыть/восстановить старую версию.
 */
public class CloudProjectsDialog extends JDialog {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    private final AppModel model;
    private final SettingsManager settings;
    private final ProjectArchiveClient client;

    private final DefaultListModel<Project> localModel = new DefaultListModel<>();
    private final JList<Project> localList = new JList<>(localModel);
    private final DefaultListModel<ProjectArchiveClient.ProjectSummaryDto> cloudModel = new DefaultListModel<>();
    private final JList<ProjectArchiveClient.ProjectSummaryDto> cloudList = new JList<>(cloudModel);
    private final JLabel status = new JLabel(" ");

    /** id облачного проекта -> его сводка из последнего refreshCloud() — чтобы
     *  подсветить локальные копии, отставшие от актуальной ревизии в команде. */
    private final Map<String, ProjectArchiveClient.ProjectSummaryDto> cloudById = new HashMap<>();

    public static void show(Window owner, AppModel model, SettingsManager settings) {
        if (settings.getSettings().getAuthToken() == null) {
            JOptionPane.showMessageDialog(owner,
                    libraryText("signInUnderSettingsAccountToAccess"),
                    libraryText("signInRequired"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new CloudProjectsDialog(owner, model, settings).setVisible(true);
    }

    private CloudProjectsDialog(Window owner, AppModel model, SettingsManager settings) {
        super(owner, libraryText("cloudProjects"), ModalityType.APPLICATION_MODAL);
        this.model = model;
        this.settings = settings;
        this.client = new ProjectArchiveClient(LibrarySyncClient.resolveBaseUrl(settings));

        JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));

        JPanel left = new JPanel(new BorderLayout(4, 4));
        left.add(new JLabel(libraryText("localProjects")), BorderLayout.NORTH);
        localList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        localList.setCellRenderer(new NamedRenderer<Project>(this::localTitle, this::localMeta));
        for (Project p : model.getProjects()) {
            localModel.addElement(p);
        }
        JScrollPane localScroll = new JScrollPane(localList);
        localScroll.setPreferredSize(new Dimension(260, 260));
        left.add(localScroll, BorderLayout.CENTER);

        JPanel right = new JPanel(new BorderLayout(4, 4));
        right.add(new JLabel(libraryText("teamProjects")), BorderLayout.NORTH);
        cloudList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        cloudList.setCellRenderer(new NamedRenderer<ProjectArchiveClient.ProjectSummaryDto>(
                d -> libraryText("cloud.revision", d.name(), d.revision()),
                d -> libraryText("cloud.by", d.ownerUsername(), d.updatedAt())));
        JScrollPane cloudScroll = new JScrollPane(cloudList);
        cloudScroll.setPreferredSize(new Dimension(260, 260));
        right.add(cloudScroll, BorderLayout.CENTER);
        JPanel rightButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        JButton refreshCloud = new JButton(libraryText("refreshList"));
        refreshCloud.addActionListener(e -> refreshCloud());
        rightButtons.add(refreshCloud);
        JButton history = new JButton(libraryText("versionHistory"));
        history.addActionListener(e -> showHistory());
        rightButtons.add(history);
        right.add(rightButtons, BorderLayout.SOUTH);

        JPanel mid = new JPanel();
        mid.setLayout(new BoxLayout(mid, BoxLayout.Y_AXIS));
        mid.add(Box.createVerticalGlue());
        JButton upload = new JButton(libraryText("saveToCloud"));
        upload.setToolTipText(libraryText("uploadANewProjectOrUpdateIts"));
        upload.addActionListener(e -> upload());
        mid.add(upload);
        mid.add(Box.createVerticalStrut(8));
        JButton download = new JButton(libraryText("downloadACopy"));
        download.addActionListener(e -> download());
        mid.add(download);
        mid.add(Box.createVerticalGlue());

        JPanel lists = new JPanel(new GridLayout(1, 3, 8, 0));
        lists.add(left);
        lists.add(mid);
        lists.add(right);
        content.add(lists, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout());
        status.setForeground(Palette.MUTED);
        bottom.add(status, BorderLayout.WEST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton deleteCloud = new JButton(libraryText("deleteFromCloud"));
        deleteCloud.addActionListener(e -> deleteCloud());
        JButton close = new JButton(libraryText("close"));
        close.addActionListener(e -> dispose());
        buttons.add(deleteCloud);
        buttons.add(close);
        bottom.add(buttons, BorderLayout.EAST);
        content.add(bottom, BorderLayout.SOUTH);

        setContentPane(content);
        pack();
        setLocationRelativeTo(owner);

        refreshCloud();
    }

    private String token() {
        return settings.getSettings().getAuthToken();
    }

    private String localTitle(Project p) {
        return p.getName();
    }

    private String localMeta(Project p) {
        String base = libraryText("cloud.scenes", p.getScenes().size());
        if (p.getCloudId() == null) {
            return libraryText("cloud.local", base);
        }
        ProjectArchiveClient.ProjectSummaryDto cloud = cloudById.get(p.getCloudId());
        if (cloud != null && p.getCloudRevision() != null && cloud.revision() > p.getCloudRevision()) {
            return libraryText("cloud.newVersion", base, cloud.revision());
        }
        return libraryText("cloud.current", base, p.getCloudRevision());
    }

    private void refreshCloud() {
        status.setText(libraryText("loadingProjects"));
        new SwingWorker<List<ProjectArchiveClient.ProjectSummaryDto>, Void>() {
            @Override
            protected List<ProjectArchiveClient.ProjectSummaryDto> doInBackground() throws Exception {
                return client.list(token());
            }

            @Override
            protected void done() {
                try {
                    List<ProjectArchiveClient.ProjectSummaryDto> items = get();
                    cloudModel.clear();
                    cloudById.clear();
                    for (ProjectArchiveClient.ProjectSummaryDto d : items) {
                        cloudModel.addElement(d);
                        cloudById.put(d.id(), d);
                    }
                    status.setText(items.isEmpty() ? libraryText("thereAreNoProjectsInTheCloud") : " ");
                    localList.repaint();
                } catch (Exception ex) {
                    status.setText(UiKit.errorMessage(ex));
                }
            }
        }.execute();
    }

    private void upload() {
        Project selected = localList.getSelectedValue();
        if (selected == null) {
            status.setText(libraryText("selectTheLocalProjectOnTheLeft"));
            return;
        }
        String json;
        try {
            json = com.vjstb.ledscheme.sync.CloudProjectJson.write(selected, model.getWorkspace(), MAPPER);
        } catch (Exception ex) {
            status.setText(libraryText("cloud.serialize", UiKit.errorMessage(ex)));
            return;
        }
        boolean isUpdate = selected.getCloudId() != null;
        String name = selected.getName();
        status.setText(isUpdate ? libraryText("saving") : libraryText("loading"));
        new SwingWorker<ProjectArchiveClient.ProjectDto, Void>() {
            @Override
            protected ProjectArchiveClient.ProjectDto doInBackground() throws Exception {
                return isUpdate
                        ? client.update(token(), selected.getCloudId(), selected.getCloudRevision(), name, json)
                        : client.create(token(), name, json);
            }

            @Override
            protected void done() {
                try {
                    ProjectArchiveClient.ProjectDto saved = get();
                    if (isUpdate) {
                        model.updateProjectCloudRevision(selected, saved.revision());
                    } else {
                        model.linkProjectToCloud(selected, saved.id(), saved.revision());
                    }
                    status.setText(libraryText("cloud.saved", saved.revision()));
                    localList.repaint();
                    refreshCloud();
                } catch (Exception ex) {
                    if (unwrapConflict(ex) instanceof ProjectArchiveClient.ProjectConflictException conflict) {
                        handleConflict(selected, conflict);
                    } else {
                        status.setText(UiKit.errorMessage(ex));
                    }
                }
            }
        }.execute();
    }

    /** Принудительный контроль версий: единственный выход из конфликта — скачать
     *  актуальную версию как ОТДЕЛЬНУЮ копию и вручную перенести свои правки. Кнопки
     *  "всё равно перезаписать" намеренно нет — иначе контроль версий не был бы
     *  принудительным. */
    private void handleConflict(Project local, ProjectArchiveClient.ProjectConflictException conflict) {
        status.setText(libraryText("cloud.conflict", conflict.currentRevision()));
        int choice = JOptionPane.showConfirmDialog(this,
                libraryText("cloud.conflictPrompt", local.getName(), conflict.currentRevision()),
                libraryText("versionConflict"), JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice == JOptionPane.YES_OPTION) {
            downloadById(local.getCloudId());
        }
    }

    private void download() {
        ProjectArchiveClient.ProjectSummaryDto selected = cloudList.getSelectedValue();
        if (selected == null) {
            status.setText(libraryText("selectACloudProjectOnTheRight"));
            return;
        }
        downloadById(selected.id());
    }

    private void downloadById(String cloudId) {
        status.setText(libraryText("downloading"));
        new SwingWorker<Project, Void>() {
            @Override
            protected Project doInBackground() throws Exception {
                ProjectArchiveClient.ProjectDto dto = client.get(token(), cloudId);
                Project p = MAPPER.readValue(dto.projectJson(), Project.class);
                p.setCloudId(dto.id());
                p.setCloudRevision(dto.revision());
                return p;
            }

            @Override
            protected void done() {
                try {
                    Project imported = model.importProject(get());
                    localModel.addElement(imported);
                    status.setText(libraryText("cloud.downloaded", imported.getName()));
                } catch (Exception ex) {
                    status.setText(UiKit.errorMessage(ex));
                }
            }
        }.execute();
    }

    private void showHistory() {
        ProjectArchiveClient.ProjectSummaryDto selected = cloudList.getSelectedValue();
        if (selected == null) {
            status.setText(libraryText("selectACloudProjectOnTheRight"));
            return;
        }
        new ProjectHistoryDialog(this, client, token(), selected.id(), selected.name(), model,
                this::refreshCloud).setVisible(true);
    }

    private void deleteCloud() {
        ProjectArchiveClient.ProjectSummaryDto selected = cloudList.getSelectedValue();
        if (selected == null) {
            status.setText(libraryText("selectACloudProjectOnTheRight"));
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(this,
                libraryText("cloud.remove", selected.name()),
                libraryText("confirm"), JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) {
            return;
        }
        status.setText(libraryText("deleting"));
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                client.delete(token(), selected.id());
                return null;
            }

            @Override
            protected void done() {
                try {
                    get();
                    status.setText(libraryText("deletedFromCloud"));
                    refreshCloud();
                } catch (Exception ex) {
                    status.setText(UiKit.errorMessage(ex));
                }
            }
        }.execute();
    }

    private static Throwable unwrapConflict(Throwable ex) {
        Throwable t = ex;
        while (t != null) {
            if (t instanceof ProjectArchiveClient.ProjectConflictException) {
                return t;
            }
            t = t.getCause();
        }
        return ex;
    }
}
