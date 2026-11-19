package com.vjstb.ledscheme.ui;

import static com.vjstb.ledscheme.ui.LibraryText.libraryText;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vjstb.ledscheme.settings.SettingsManager;
import com.vjstb.ledscheme.sync.LibrarySyncClient;
import com.vjstb.ledscheme.sync.ProposalClient;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingWorker;

/**
 * «Предложить…» — отправляет элемент библиотеки как предложение на сервер (см.
 * {@link ProposalClient}): новый локальный элемент (кабинет/контроллер/пресет/
 * кабель/интерфейс), либо правку уже синхронизированного общего элемента, если
 * вызвано с {@code targetItemId != null} (см. перегрузку и {@code LibrariesStagePanel} —
 * там же построение отредактированного черновика без изменения локальной копии).
 * Требует вход в аккаунт (см. {@link AccountDialog}) — если токена нет, диалог
 * даже не открывается.
 */
public class ProposeDialog extends JDialog {

    /** Предложение нового элемента ({@code targetItemId=null}). */
    public static void show(Window owner, SettingsManager settings, String libraryItemKind, String itemName,
                             Object item) {
        show(owner, settings, libraryItemKind, itemName, item, null);
    }

    /** {@code targetItemId != null} — предложение правки уже существующего на
     *  сервере элемента с этим id, вместо предложения нового. */
    public static void show(Window owner, SettingsManager settings, String libraryItemKind, String itemName,
                             Object item, String targetItemId) {
        if (settings.getSettings().getAuthToken() == null) {
            JOptionPane.showMessageDialog(owner,
                    libraryText("signInFirstUnderSettingsAccount"),
                    libraryText("signInRequired2"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        new ProposeDialog(owner, settings, libraryItemKind, itemName, item, targetItemId).setVisible(true);
    }

    private ProposeDialog(Window owner, SettingsManager settings, String libraryItemKind, String itemName,
                           Object item, String targetItemId) {
        super(owner, targetItemId != null ? libraryText("proposeAChangeToTheSharedLibrary") : libraryText("proposeASharedLibraryItem"),
                ModalityType.APPLICATION_MODAL);

        JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        content.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));

        JLabel name = new JLabel(libraryText(targetItemId != null ? "proposal.edit" : "proposal.item", itemName));
        name.setAlignmentX(LEFT_ALIGNMENT);
        content.add(name);
        content.add(Box.createVerticalStrut(10));

        content.add(UiKit.muted(libraryText("proposal.reason")));
        JTextArea justification = new JTextArea(4, 30);
        justification.setLineWrap(true);
        justification.setWrapStyleWord(true);
        JScrollPane justificationScroll = new JScrollPane(justification);
        justificationScroll.setAlignmentX(LEFT_ALIGNMENT);
        content.add(justificationScroll);
        content.add(Box.createVerticalStrut(10));

        JLabel status = new JLabel(" ");
        status.setForeground(Palette.MUTED);
        status.setAlignmentX(LEFT_ALIGNMENT);
        content.add(status);
        content.add(Box.createVerticalStrut(6));

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton cancel = new JButton(libraryText("cancel"));
        cancel.addActionListener(e -> dispose());
        JButton submit = new JButton(libraryText("send"));
        submit.addActionListener(e -> {
            String justificationText = justification.getText().trim();
            if (justificationText.isEmpty()) {
                status.setText(libraryText("enterAReasonForTheProposal"));
                return;
            }
            submit.setEnabled(false);
            status.setText(libraryText("sending"));
            submitProposal(settings, libraryItemKind, targetItemId, item, justificationText, status, submit);
        });
        buttons.add(cancel);
        buttons.add(submit);
        content.add(buttons);

        setContentPane(content);
        pack();
        setLocationRelativeTo(owner);
    }

    private void submitProposal(SettingsManager settings, String libraryItemKind, String targetItemId, Object item,
                                 String justification, JLabel status, JButton submit) {
        String token = settings.getSettings().getAuthToken();
        new SwingWorker<ProposalClient.ProposalDto, Void>() {
            @Override
            protected ProposalClient.ProposalDto doInBackground() throws Exception {
                String draftJson = new ObjectMapper().writeValueAsString(item);
                return new ProposalClient(LibrarySyncClient.resolveBaseUrl(settings))
                        .submit(token, libraryItemKind, targetItemId, draftJson, justification);
            }

            @Override
            protected void done() {
                try {
                    get();
                    status.setText(libraryText("sentForReview"));
                    submit.setEnabled(false);
                } catch (Exception ex) {
                    submit.setEnabled(true);
                    status.setText(UiKit.errorMessage(ex));
                }
            }
        }.execute();
    }
}
