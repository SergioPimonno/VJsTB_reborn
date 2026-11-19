package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.sync.ClientBackupSync;
import com.vjstb.ledscheme.sync.LibrarySync;
import com.vjstb.ledscheme.sync.LibrarySyncClient;
import java.awt.FlowLayout;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingWorker;

/**
 * «Синхронизировать библиотеку…» — тянет дельту общей библиотеки с сервера (см.
 * {@link LibrarySyncClient}) и применяет её через {@link AppModel#applyLibrarySyncItems}.
 * Только чтение: анонимный запрос, без логина (это первый, минимальный шаг
 * синхронизации — отправка предложений будет отдельной фичей). Структура — по
 * образцу {@link UpdateDialog} (JDialog + SwingWorker, авто-запуск при открытии).
 *
 * <p><b>Не единственный путь синхронизации</b> — {@code App.syncLibraryInBackground}
 * делает ТО ЖЕ САМОЕ (та же пара {@code fetchChanges}/{@code applyLibrarySyncItems})
 * автоматически при КАЖДОМ запуске приложения, тихо и без диалога (баг-репорт:
 * "при запуске приложения как будто не происходит автоматической синхронизации с
 * сервером, только по нажатии кнопки" — раньше это было ровно так, автозапуска не
 * было вовсе). Этот диалог остаётся для СЛУЧАЕВ, когда пользователь хочет явное
 * подтверждение результата (прогресс-бар, итоговое сообщение) или явную ошибку,
 * если сервер недоступен — тихий автозапуск при старте такой обратной связи
 * сознательно не даёт.
 */
public class LibrarySyncDialog extends JDialog {

    private final JLabel status = new JLabel(libraryText("synchronizing"));
    private final JProgressBar progress = new JProgressBar();

    public static void show(Window owner, AppModel model, SettingsManager settings) {
        new LibrarySyncDialog(owner, model, settings).setVisible(true);
    }

    private LibrarySyncDialog(Window owner, AppModel model, SettingsManager settings) {
        super(owner, libraryText("librarySync"), ModalityType.APPLICATION_MODAL);

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));

        status.setAlignmentX(LEFT_ALIGNMENT);
        content.add(status);
        content.add(Box.createVerticalStrut(10));

        progress.setIndeterminate(true);
        progress.setAlignmentX(LEFT_ALIGNMENT);
        content.add(progress);
        content.add(Box.createVerticalStrut(10));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton close = new JButton(libraryText("close"));
        close.addActionListener(e -> dispose());
        buttons.add(close);
        content.add(buttons);

        setContentPane(content);
        setSize(380, 160);
        setLocationRelativeTo(owner);

        runSync(model, settings);
    }

    private void runSync(AppModel model, SettingsManager settings) {
        new SwingWorker<LibrarySyncClient.ChangesResult, Void>() {
            @Override
            protected LibrarySyncClient.ChangesResult doInBackground() throws Exception {
                return LibrarySync.fetch(settings);
            }

            @Override
            protected void done() {
                progress.setIndeterminate(false);
                progress.setValue(100);
                try {
                    LibrarySyncClient.ChangesResult result = get();
                    AppModel.LibrarySyncSummary summary = model.applyLibrarySyncItems(result.items());
                    LibrarySync.remember(settings, result);
                    if (summary.added() == 0 && summary.updated() == 0 && summary.deleted() == 0) {
                        status.setText(libraryText("yourLibraryIsUpToDate"));
                    } else {
                        String deletedPart = summary.deleted() > 0 ? libraryText("sync.deleted", summary.deleted()) : "";
                        status.setText(libraryText("sync.changed", summary.added(), summary.updated(), deletedPart));
                    }
                } catch (Exception ex) {
                    status.setText(libraryText("sync.failed", UiKit.errorMessage(ex)));
                }
                ClientBackupSync.runInBackground(model, settings);
            }
        }.execute();
    }
}
