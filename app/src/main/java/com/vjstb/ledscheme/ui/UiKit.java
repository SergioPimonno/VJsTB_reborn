package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.settings.SettingsManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Desktop;
import java.awt.Dimension;
import java.net.URI;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;

/** Мелкие переиспользуемые построители панелей для страниц этапов. */
public final class UiKit {

    private UiKit() {
    }

    /** SwingWorker.get wraps the operation's own diagnostic in an ExecutionException. */
    static String errorMessage(Throwable error) {
        while (error.getCause() != null
                && (error instanceof ExecutionException || error.getMessage() == null)) {
            error = error.getCause();
        }
        return error.getMessage() != null ? error.getMessage() : error.getClass().getSimpleName();
    }

    /** Открывает {@code url} в системном браузере по умолчанию — вынесено сюда из
     *  {@code MainMenuBar.openUrl} (был единственным местом с этим кодом), чтобы
     *  использовать и там, и в новых местах (например, «Открыть веб-интерфейс»
     *  устройства в Сетевом менеджере), не дублируя один и тот же try/catch. */
    public static void openUrl(Component owner, String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(owner, UiText.get("cabinetControls", "link.failed", url),
                    UiText.get("cabinetControls", "error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Предупреждает, что настройка вступит в силу только после перезапуска
     *  приложения, и предлагает перезапустить сразу — используется вместо
     *  «живого» применения там, где живое применение ненадёжно (баг-репорт про
     *  смену темы — см. {@code MainMenuBar#applyTheme}/{@code
     *  PersonalizationDialog#buildStylePanel}: холсты с собственной отрисовкой
     *  «залипают» на цветах старой темы, т.к. один раз захватывают {@code
     *  Palette}-цвет в конструкторе через {@code setBackground} и не перечитывают
     *  его на каждой перерисовке). {@code reasonSentence} — законченное
     *  предложение, поясняющее ЧТО изменится (без "перезапустите..." — это
     *  добавляется здесь). Если автоперезапуск недоступен (не Windows, либо
     *  приложение запущено не из jar-а — см. {@code UpdateManager.supportsAutoApply})
     *  — просто информирует, без кнопки «Перезапустить». */
    public static void promptRestartRequired(Component owner, String reasonSentence) {
        String message = UiText.get("appearanceDialog", "restart.notice", reasonSentence);
        if (com.vjstb.ledscheme.update.UpdateManager.supportsAutoApply()) {
            int choice = JOptionPane.showConfirmDialog(owner, UiText.get("appearanceDialog", "restart.now", message),
                    UiText.get("appearanceDialog", "restart.title"), JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
            if (choice == JOptionPane.YES_OPTION) {
                try {
                    com.vjstb.ledscheme.update.UpdateManager.restartCurrentJar();
                    System.exit(0);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(owner,
                            UiText.get("appearanceDialog", "restart.failed"),
                            UiText.get("appearanceDialog", "restart.error"), JOptionPane.ERROR_MESSAGE);
                }
            }
        } else {
            JOptionPane.showMessageDialog(owner, message, UiText.get("appearanceDialog", "restart.title"), JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /** Диалог выбора цвета с вкладкой «Недавние», ОБЩЕЙ для всех вызовов (см.
     *  {@link RecentColorsChooserPanel}) — заменяет прямые вызовы {@code
     *  JColorChooser.showDialog(...)} везде, где выбирается цвет «линии» схемы
     *  (цепочки питания/сигнала, связи общей схемы, связи сетевого менеджера):
     *  баг-репорт: "вкладка recent должна быть общей для всех линий схемы, а не
     *  только для текущей выбранной — тяжело из-за количества оттенков". Список
     *  «недавних» персистентен между запусками приложения (баг-репорт: "палитру
     *  нужно сохранять между перезапусками" — утилита для назначения цвета
     *  одинаковым типам линий, не для типов кабинетов) — {@code settings} нужен
     *  ИМЕННО для этого, подгружает/дописывает {@code UserProfile
     *  .getRecentLineColors()}. Возвращает выбранный цвет, или {@code null}, если
     *  диалог закрыт без подтверждения (Отмена/крестик) — та же семантика, что и
     *  у {@code JColorChooser.showDialog}. */
    public static java.awt.Color showColorChooser(Component owner, String title, java.awt.Color initial,
            com.vjstb.ledscheme.settings.SettingsManager settings) {
        return showColorChooser(owner, title, initial, settings, RecentColorsChooserPanel.Channel.LINES);
    }

    /** Тот же диалог, но с указанным каналом памяти «недавних» цветов (2026-09-30, запрос
     *  пользователя: «механизм палитры из общих схем, но память цветов масок — отдельная»):
     *  {@link RecentColorsChooserPanel.Channel#MASKS} — для цветов шахматки масок, свой
     *  список в памяти и в профиле ({@code UserProfile.getRecentMaskColors()}). Перегрузка
     *  без канала остаётся на {@link RecentColorsChooserPanel.Channel#LINES}, все прежние
     *  вызовы (цвета линий) работают без изменений. */
    public static java.awt.Color showColorChooser(Component owner, String title, java.awt.Color initial,
            com.vjstb.ledscheme.settings.SettingsManager settings, RecentColorsChooserPanel.Channel channel) {
        return showColorChooser(owner, title, initial, settings, channel, true);
    }

    /** A document editor opens colour swatches immediately, even before any recent colour exists.
     * Existing line/mask dialogs retain their established recent-first order. */
    public static java.awt.Color showColorChooser(Component owner, String title, java.awt.Color initial,
            com.vjstb.ledscheme.settings.SettingsManager settings, RecentColorsChooserPanel.Channel channel,
            boolean recentFirst) {
        RecentColorsChooserPanel.loadPersisted(settings, channel);
        javax.swing.JColorChooser chooser = new javax.swing.JColorChooser(
                initial != null ? initial : java.awt.Color.WHITE);
        javax.swing.colorchooser.AbstractColorChooserPanel[] existing = chooser.getChooserPanels();
        javax.swing.colorchooser.AbstractColorChooserPanel[] withRecent =
                new javax.swing.colorchooser.AbstractColorChooserPanel[existing.length + 1];
        withRecent[0] = new RecentColorsChooserPanel(channel);
        System.arraycopy(existing, 0, withRecent, 1, existing.length);
        if (!recentFirst && existing.length > 0) {
            withRecent[1] = withRecent[0]; withRecent[0] = existing[0];
        }
        chooser.setChooserPanels(withRecent);
        final java.awt.Color[] result = {null};
        javax.swing.JDialog dialog = javax.swing.JColorChooser.createDialog(owner, title, true, chooser,
                e -> result[0] = chooser.getColor(), null);
        dialog.setVisible(true);
        RecentColorsChooserPanel.remember(result[0], settings, channel);
        return result[0];
    }

    /** Привязывает Delete/Backspace на компоненте к действию — списки/панели с
     *  кнопкой «✕»/«Удалить» получают тот же эффект по горячей клавише, пока сам
     *  компонент в фокусе (WHEN_FOCUSED — не перехватывает клавишу нигде за
     *  пределами этого конкретного списка/панели, поэтому не конфликтует с другими
     *  хоткеями на Delete, например TOGGLE_HIDDEN в редакторе кабинетов). action
     *  сам решает, есть ли сейчас что удалять (например, ничего не делает, если
     *  в списке нет выделения) — вызывается безусловно по нажатию клавиши. */
    public static void bindDeleteKey(JComponent comp, Runnable action) {
        javax.swing.InputMap im = comp.getInputMap(JComponent.WHEN_FOCUSED);
        javax.swing.ActionMap am = comp.getActionMap();
        Object key = "ledScheme.delete";
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_DELETE, 0), key);
        im.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_BACK_SPACE, 0), key);
        am.put(key, new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                action.run();
            }
        });
    }

    /** Включает перетаскивание строк {@code list} мышью для смены порядка —
     *  урезанная версия паттерна из {@code AssembleCardsDialog.CardTransferHandler}
     *  (там — ДВА списка, копирование ИЗ библиотеки + перемещение ВНУТРИ состава;
     *  тут всегда один список и всегда перемещение). {@code onReorder} получает
     *  (fromIndex, dropIndex) — dropIndex ещё БЕЗ поправки на то, что элемент
     *  fromIndex физически покинет список (та же договорённость, что в
     *  {@code CardTransferHandler.importData}): вызывающая сторона решает сама, что
     *  физически переставить (обычно — делегирует в доменный метод AppModel,
     *  который заодно пересчитывает всё, что зависит от порядка, например сквозную
     *  нумерацию портов). Список не меняется этим методом сам по себе — модель
     *  списка ({@code DefaultListModel}) ожидается синхронизированной снаружи
     *  (обычно уже происходит по {@code AppModel}-слушателю, см. вызывающий код). */
    public static void enableListReorder(javax.swing.JList<?> list,
                                          java.util.function.BiConsumer<Integer, Integer> onReorder) {
        list.setDragEnabled(true);
        list.setDropMode(javax.swing.DropMode.INSERT);
        list.setTransferHandler(new javax.swing.TransferHandler() {
            private int dragIndex = -1;

            @Override
            public int getSourceActions(JComponent c) {
                return MOVE;
            }

            @Override
            protected java.awt.datatransfer.Transferable createTransferable(JComponent c) {
                dragIndex = list.getSelectedIndex();
                return new java.awt.datatransfer.StringSelection(String.valueOf(dragIndex));
            }

            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDrop() && dragIndex >= 0;
            }

            @Override
            public boolean importData(TransferSupport support) {
                if (!(support.getDropLocation() instanceof javax.swing.JList.DropLocation dl)) {
                    return false;
                }
                int dropIndex = dl.getIndex();
                int from = dragIndex;
                dragIndex = -1;
                if (from >= 0 && dropIndex != from) {
                    onReorder.accept(from, dropIndex);
                    return true;
                }
                return false;
            }

            @Override
            protected void exportDone(JComponent source, java.awt.datatransfer.Transferable data, int action) {
                dragIndex = -1;
            }
        });
    }

    public static JPanel vbox() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    /**
     * Вертикальный бокс с ПРИНУДИТЕЛЬНО фиксированной шириной (высота остаётся
     * динамической — считается живьём через super.getPreferredSize()). Нужен для
     * боковых панелей: без этого ширина «плывёт» от самого широкого потомка
     * (например, сетки кнопок), раздувая всю колонку за пределы окна.
     */
    public static JPanel vboxFixedWidth(int width) {
        JPanel p = new JPanel() {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(width, d.height);
            }
        };
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        return p;
    }

    public static Component vgap() {
        return Box.createVerticalStrut(6);
    }

    public static Component vgap(int px) {
        return Box.createVerticalStrut(px);
    }

    /** Toolbar whose wrapped height follows the actual viewport width. */
    public static JPanel wrappingRow(int align, int hgap, int vgap) {
        JPanel row = new JPanel(new WrapLayout(align, hgap, vgap)) {
            @Override public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
            @Override public void setBounds(int x, int y, int w, int h) {
                boolean widthChanged = w != getWidth();
                super.setBounds(x, y, w, h);
                if (widthChanged) javax.swing.SwingUtilities.invokeLater(this::revalidate);
            }
        };
        row.putClientProperty(ThemeElementCatalog.PLAIN_ROW, Boolean.TRUE);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        return row;
    }

    /**
     * Секция с заголовком для СТАТИЧНОГО содержимого (формы, кнопки, текст),
     * которое больше не меняется после вызова. Максимальная высота фиксируется
     * сразу: JViewport растягивает непрокручиваемый контент, который меньше
     * видимой области, поэтому без явного предела BoxLayout отдаёт лишнее место
     * первой попавшейся секции (GridLayout/BorderLayout по умолчанию не ограничены
     * по высоте) вместо завершающего glue.
     *
     * Для содержимого, наполняемого ПОСЛЕ первой сборки (списки, зависящие от
     * данных) используйте {@link #dynamicSection} и вызывайте {@link #recapHeight}
     * после каждого обновления.
     */
    public static JComponent section(String title, JComponent body) {
        JPanel p = sectionPanel(title, body);
        recapHeight(p);
        return p;
    }

    /** Секция для содержимого, которое наполняется позже — высоту нужно пересчитывать явно. */
    public static JComponent dynamicSection(String title, JComponent body) {
        return sectionPanel(title, body);
    }

    /** Заново фиксирует maximumSize секции по текущему preferredSize — вызывать после смены содержимого. */
    public static void recapHeight(JComponent section) {
        section.setMaximumSize(new Dimension(Integer.MAX_VALUE, section.getPreferredSize().height));
    }

    private static JPanel sectionPanel(String title, JComponent body) {
        JPanel p = new JPanel(new BorderLayout());
        p.setAlignmentX(Component.LEFT_ALIGNMENT);
        p.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createTitledBorder(title),
                BorderFactory.createEmptyBorder(4, 4, 6, 4)));
        p.add(body, BorderLayout.CENTER);
        return p;
    }

    /**
     * Строка формы «подпись сверху, поле снизу» вместо GridLayout(0,2) «подпись
     * слева, поле справа». GridLayout заставляет ОБЕ колонки иметь одинаковую
     * ширину — равную самому широкому потомку по ВСЕЙ сетке (включая длинные
     * подписи вроде «Заметки по подвесу» или «Способ монтажа»), и не умеет её
     * уменьшать при сужении окна — превышающая ширина просто обрезается. Подпись
     * сверху занимает всего одну колонку, поле — растягивается на всю доступную
     * ширину узкой боковой панели без переполнения.
     */
    public static JPanel formRow(String label, JComponent field) {
        JPanel row = new JPanel();
        row.setLayout(new BoxLayout(row, BoxLayout.Y_AXIS));
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel l = muted(label);
        row.add(l);
        row.add(Box.createVerticalStrut(2));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, field.getPreferredSize().height));
        row.add(field);
        // Высота фиксируется ПОСЛЕ добавления обоих потомков — иначе preferredSize
        // считался бы по ещё пустой панели (нулевая высота), пряча содержимое.
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    /**
     * Окно прокрутки, чьё содержимое всегда ровно по ширине окна (без горизонтальной полосы): поля и подписи формы
     * сжимаются вместе с окном, а не вылезают за край (To-Do v3.0, пп. 19–22: текст в редакторах не сворачивался и
     * обрезался). Содержимое прижато к верху; вертикальная прокрутка — как обычно.
     */
    public static JScrollPane widthTrackingScroll(JComponent content) {
        class TrackingPanel extends JPanel implements javax.swing.Scrollable {
            TrackingPanel() {
                super(new BorderLayout());
            }

            @Override
            public Dimension getPreferredScrollableViewportSize() {
                return getPreferredSize();
            }

            @Override
            public int getScrollableUnitIncrement(java.awt.Rectangle r, int orientation, int direction) {
                return 16;
            }

            @Override
            public int getScrollableBlockIncrement(java.awt.Rectangle r, int orientation, int direction) {
                return orientation == javax.swing.SwingConstants.VERTICAL ? r.height - 16 : r.width - 16;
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
        TrackingPanel holder = new TrackingPanel();
        holder.add(content, BorderLayout.NORTH);
        JScrollPane sp = new JScrollPane(holder, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(null);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        return sp;
    }

    /** Preserve saved theme placements when adding scrolling around existing stage controls. */
    public static JScrollPane scrollExistingPanel(JComponent content) {
        JScrollPane scroll = widthTrackingScroll(content);
        scroll.putClientProperty(ThemeElementCatalog.ORIGINAL_CONTENT, content);
        JComponent holder = (JComponent) scroll.getViewport().getView();
        holder.putClientProperty(ThemeElementCatalog.PLAIN_ROW, Boolean.TRUE);
        return scroll;
    }

    /** HTML-подпись ячейки списка/дерева, переносимая по ширине {@code widthPx} (минимум 80 px); текст экранируется. */
    public static String wrappedCellHtml(String text, int widthPx) {
        String esc = text == null ? "" : text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<html><div style='width:" + Math.max(80, widthPx) + "px'>" + esc + "</div></html>";
    }

    /** Ширина (px), на которую переносятся длинные HTML-подсказки в muted(...).
     *  Отслеживание ФАКТИЧЕСКОЙ ширины колонки живьём через getParent().getWidth()
     *  не работает надёжно: на первом проходе раскладки родитель ещё не знает свою
     *  ширину (или знает устаревшую с прошлого прохода), а другого пересчёта без
     *  явного ресайза не происходит — подсказка остаётся неперенесённой. Фиксированная
     *  ширина в стиле HTML не зависит от этой гонки: рендерер переносит текст по
     *  словам сразу, детерминированно, и с запасом умещается в любую разумно узкую
     *  боковую колонку (у самой узкой — «Библиотеки»/«Питание» — не меньше ~260px). */
    private static final int HINT_WRAP_PX = 220;

    /** Оборачивает HTML-текст (вида "&lt;html&gt;...&lt;/html&gt;") в div с
     *  фиксированной шириной переноса — см. {@link #HINT_WRAP_PX}. Не-HTML текст
     *  возвращается как есть. Используется и в {@link #muted}, и напрямую там, где
     *  текст подсказки задаётся через setText(...) на уже созданной JLabel. */
    public static String wrapHtml(String text) {
        if (text != null && text.regionMatches(true, 0, "<html>", 0, 6) && text.length() >= 6) {
            return "<html><div style='width:" + HINT_WRAP_PX + "px'>" + text.substring(6);
        }
        return text;
    }

    public static JLabel muted(String text) {
        JLabel l = new JLabel(wrapHtml(text));
        l.setForeground(Palette.MUTED);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        // JLabel с HTML-содержимым отдаёт getMaximumSize().width == Integer.MAX_VALUE
        // (блочный HTML-контент теоретически может занять любую ширину) — в
        // BoxLayout.Y_AXIS (см. LibrariesStagePanel) это ломает расчёт горизонтальной
        // раскладки СОСЕДНИХ детей контейнера: список (JScrollPane) над этой подсказкой
        // получает заметно МЕНЬШЕ положенной ширины вместо всей доступной — отсюда
        // разный видимый отступ у секций библиотеки в зависимости от того, есть ли у
        // них такая подсказка снизу (баг-репорт "оффсет окошка библиотеки кабинетов",
        // подтверждено диагностикой: без этой подсказки список ложится ровно, с ней —
        // нет). Ограничиваем максимум конечным (но заведомо большим) значением, как у
        // остальных "растягивающихся" компонентов этих панелей (JPanel по умолчанию
        // отдаёт Short.MAX_VALUE, а не Integer.MAX_VALUE, и с ними бага нет).
        Dimension max = l.getMaximumSize();
        l.setMaximumSize(new Dimension(Short.MAX_VALUE, max.height));
        return l;
    }

    /** Перевязывает HTML-содержимое {@code label} к ТЕКУЩЕЙ ширине {@code widthSource}
     *  при каждом изменении размера — в отличие от {@link #wrapHtml} (годится только
     *  для узких боковых колонок фиксированной ширины), это для body-текста в
     *  РЕСАЙЗИМЫХ диалогах: захардкоженная «width: Npx» подгонка под ширину только НА
     *  МОМЕНТ создания диалога — при ресайзе пользователем текст либо обрезается/
     *  вылезает за границу (диалог уже, чем Npx), либо остаётся немотивированно узким
     *  посреди широкого диалога (баг-репорт: текст шага сценария вылезал за край окна
     *  после ресайза). {@code rawHtmlSupplier} отдаёт HTML БЕЗ внешней обёртки
     *  <html><body> — оборачивание берёт на себя этот метод. {@code widthSource} —
     *  компонент, чья РЕАЛЬНО доступная ширина важна (например, JScrollPane/вьюпорт,
     *  в котором лежит label), а не сам label — его собственная ширина следует за
     *  (растущим) preferred size, а не за фактически выделенным местом.
     *  <p>Возвращает сам rewrap-{@code Runnable} — вызывающий код дёргает его вручную
     *  при смене содержимого (например, переход на другой шаг сценария/другую секцию
     *  руководства), а не только при ресайзе. */
    public static Runnable bindHtmlWrapWidth(JLabel label, JComponent widthSource,
            java.util.function.Supplier<String> rawHtmlSupplier) {
        Runnable rewrap = () -> {
            int w = widthSource.getWidth();
            if (w <= 0) {
                return;
            }
            int wrapPx = Math.max(100, w - 24);
            label.setText("<html><body style='width:" + wrapPx + "px'>" + rawHtmlSupplier.get() + "</body></html>");
        };
        widthSource.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                rewrap.run();
            }
        });
        SwingUtilities.invokeLater(rewrap);
        return rewrap;
    }

    /** То же, что {@link #bindHtmlWrapWidth(JLabel, JComponent, java.util.function.Supplier)},
     *  но дополнительно подгоняет ВЫСОТУ {@code heightTarget} под фактическую высоту
     *  перенесённого текста (в пределах {@code minHeight}..{@code maxHeight}) — вместо
     *  того чтобы прятать лишние строки за скроллбаром внутри тесной фиксированной
     *  области (баг-репорт: подпись шага сценария нечитаема — «скроллбар не пойдёт,
     *  нужен перенос по ширине окна»). Скролл внутри {@code heightTarget} (если это
     *  {@link javax.swing.JScrollPane}) остаётся как аварийный запас на случай текста
     *  длиннее {@code maxHeight} — в норме, для разумно коротких подписей, не нужен. */
    public static Runnable bindHtmlWrapWidthAndHeight(JLabel label, JComponent widthSource, JComponent heightTarget,
            int minHeight, int maxHeight, java.util.function.Supplier<String> rawHtmlSupplier) {
        Runnable rewrap = () -> {
            int w = widthSource.getWidth();
            if (w <= 0) {
                return;
            }
            int wrapPx = Math.max(100, w - 24);
            label.setText("<html><body style='width:" + wrapPx + "px'>" + rawHtmlSupplier.get() + "</body></html>");
            int textHeight = label.getPreferredSize().height;
            int h = Math.max(minHeight, Math.min(maxHeight, textHeight + 16));
            java.awt.Dimension current = heightTarget.getPreferredSize();
            if (current.height != h) {
                heightTarget.setPreferredSize(new Dimension(current.width, h));
                Container parent = heightTarget.getParent();
                if (parent != null) {
                    parent.revalidate();
                }
            }
        };
        widthSource.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                rewrap.run();
            }
        });
        SwingUtilities.invokeLater(rewrap);
        return rewrap;
    }

    public static String fmt(double v) {
        if (v == Math.rint(v)) {
            return String.valueOf((long) v);
        }
        return String.format("%.1f", v);
    }

    /** Мощность/нагрузка с единицей — {@code watts} всегда в ваттах (внутреннее хранение/
     *  расчёт этого не меняет, см. {@code CabinetType#powerConsumptionW}), {@code kw}
     *  выбирает отображение (см. {@code UserProfile#isPowerUnitKw}) — единая точка
     *  форматирования для ВСЕХ мест, где мощность показывается пользователю, чтобы
     *  переключатель единиц в «Персонализация → Предпочтения» действовал одинаково
     *  везде, а не только там, где кто-то не забыл его учесть. кВт — 2 знака после
     *  запятой (иначе {@link #fmt}'s один знак стирал бы разницу вроде 1200 Вт vs
     *  1290 Вт, обе стали бы "1.2 кВт" или "1.3 кВт" в зависимости от округления). */
    public static String fmtPower(double watts, boolean kw) {
        if (UiText.hasExportLanguage()) return displayPower(watts, kw);
        return powerValue(watts, kw) + (kw ? " кВт" : " Вт");
    }

    /** Unit labels in the interactive panels follow the interface language. */
    public static String displayPower(double watts, boolean kw) {
        return UiText.get("stageDetails", kw ? "unit.kilowatt" : "unit.watt", powerValue(watts, kw));
    }

    private static String powerValue(double watts, boolean kw) {
        if (!kw) return fmt(watts);
        double kilowatts = watts / 1000.0;
        return kilowatts == Math.rint(kilowatts)
                ? String.valueOf((long) kilowatts)
                : String.format("%.2f", kilowatts);
    }

    /**
     * Делает позицию разделителя JSplitPane персонализируемой: восстанавливает долю,
     * сохранённую в активном профиле пользователя (или defaultProportion, если ещё
     * не сохранялась), и запоминает новую долю при перетаскивании — так раскладка
     * окон этапа переживает перезапуск приложения (см. меню «Персонализация»).
     * key должен быть уникален в пределах приложения (например, "setup.library").
     *
     * Сохранение подписано на mouseReleased самого «рычажка» разделителя, а НЕ на
     * DIVIDER_LOCATION_PROPERTY вообще: этот property меняется и от программных
     * setDividerLocation(...) — в частности, от setSectionVisible при скрытии/показе
     * секций (JSplitPane сам схлопывает скрытого потомка в 0 и раздувает видимого
     * почти на всю высоту). Если сохранять КАЖДОЕ такое изменение, испорченная
     * пропорция (например, 0.99 от автоматического раздутия) записывается в профиль
     * и потом воспроизводится setSectionVisible на следующий показ секции — раздел
     * так и остаётся видимым, но нулевой высоты. Реальное намерение пользователя
     * фиксируем только по факту отпускания мыши после руч ного перетаскивания.
     */
    public static void persistentDivider(SettingsManager settings, String key, JSplitPane sp,
                                          double defaultProportion) {
        double initial = settings.getLayoutProportion(key, defaultProportion);
        setInitialDividerOnShow(sp, initial);
        Runnable save = () -> {
            int total = sp.getOrientation() == JSplitPane.VERTICAL_SPLIT ? sp.getHeight() : sp.getWidth();
            if (total <= 0) {
                return;
            }
            double proportion = sp.getDividerLocation() / (double) total;
            if (proportion > 0 && proportion < 1) {
                settings.setLayoutProportion(key, proportion);
            }
        };
        if (sp.getUI() instanceof javax.swing.plaf.basic.BasicSplitPaneUI ui && ui.getDivider() != null) {
            ui.getDivider().addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseReleased(java.awt.event.MouseEvent e) {
                    save.run();
                }
            });
        }
    }

    /**
     * Показывает/скрывает секцию — потомка {@link JSplitPane} (например, «Сцены»,
     * видимую только при выбранном проекте). JSplitPane, когда один из потомков
     * скрывается через setVisible(false), схлопывает его долю разделителя в 0 —
     * а при последующем повторном показе САМ эту долю не восстанавливает (в отличие
     * от resizeWeight-логики при обычном ресайзе окна). Из-за этого ранее скрытая
     * секция технически становится «видимой», но нулевой высоты — то есть просто не
     * появляется на экране, пока пользователь не потянет разделитель руками. Явно
     * переустанавливаем долю (из профиля или дефолтную) при каждом переходе
     * скрыта→видима.
     */
    public static void setSectionVisible(JComponent section, boolean visible, JSplitPane sp,
                                          SettingsManager settings, String key, double defaultProportion) {
        boolean wasVisible = section.isVisible();
        section.setVisible(visible);
        if (visible && !wasVisible) {
            restoreDividerProportion(sp, settings, key, defaultProportion);
        }
    }

    /**
     * Восстанавливает долю разделителя (из профиля или дефолтную) на СЛЕДУЮЩЕМ
     * цикле EDT, а не сразу: другие секции того же вызова doRebuild() могли
     * только что поменять видимость выше по дереву, и sp.getHeight() здесь ещё
     * вернёт устаревший размер до завершения layout-прохода.
     *
     * ВАЖНО: если ОБА потомка одного и того же JSplitPane переключают видимость
     * в одном doRebuild() (например, «Экраны» и «Параметры экрана» оба становятся
     * видимы в один и тот же проход — leftSplit3), нужен ОДИН вызов на общий
     * разделитель, а не по одному на каждый потомок: два независимых invokeLater,
     * каждый со своим setDividerLocation, гонятся с внутренним resize-weight-
     * пересчётом JSplitPane при промежуточных изменениях размера и в сумме дают
     * абсурдный результат (например, «Экраны» разрастаются на 99% высоты, а
     * «Параметры» схлопываются почти в 0) — вызывающий код должен сам определить,
     * произошёл ли ХОТЯ БЫ ОДИН переход скрыта→видима, и вызвать это ОДИН раз.
     */
    public static void restoreDividerProportion(JSplitPane sp, SettingsManager settings, String key,
                                                 double defaultProportion) {
        SwingUtilities.invokeLater(() -> {
            boolean vertical = sp.getOrientation() == JSplitPane.VERTICAL_SPLIT;
            int total = vertical ? sp.getHeight() : sp.getWidth();
            if (total > 0) {
                double proportion = settings.getLayoutProportion(key, defaultProportion);
                sp.setDividerLocation((int) Math.round(proportion * total));
            }
        });
    }

    /** Ставит начальное положение разделителя один раз, когда компонент реально
     *  впервые отображается (до этого момента у него ещё нет корректного размера).
     *  Позиция зажимается между минимальными размерами обеих сторон — так секция
     *  с сохранённой (например, из предыдущей узкой раскладки) слишком маленькой
     *  долей всё равно показывает хотя бы одну позицию списка при первом открытии,
     *  а не требует ручной растяжки; дальнейший рост — уже перетаскиванием или
     *  когда содержимого в принципе больше, чем помещается.
     *
     * Само измерение (sp.getHeight()/getWidth()) откладывается на СЛЕДУЮЩИЙ цикл
     * EDT после события SHOWING_CHANGED, а не читается синхронно внутри колбэка:
     * при вложенных JSplitPane (Проекты > Сцены > Экраны > Параметры) все уровни
     * становятся «showing» практически одновременно в рамках одного и того же
     * прохода, и внутренние сплиты в этот самый момент ещё видят РАЗМЕР РОДИТЕЛЯ
     * ДО того, как тот сам получит свою финальную высоту от вышестоящих уровней —
     * пропорция фиксируется по переходному, а не окончательному размеру (тот же
     * класс бага, что и в setSectionVisible). Один лишний invokeLater даёт всей
     * цепочке родителей дозавершить раскладку. */
    public static void setInitialDividerOnShow(JSplitPane sp, double proportion) {
        sp.addHierarchyListener(new java.awt.event.HierarchyListener() {
            @Override
            public void hierarchyChanged(java.awt.event.HierarchyEvent e) {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && sp.isShowing()) {
                    sp.removeHierarchyListener(this);
                    javax.swing.SwingUtilities.invokeLater(() -> applyInitialDivider(sp, proportion));
                }
            }
        });
    }

    /** Оборачивает {@code view} так, чтобы внутри {@link javax.swing.JScrollPane} он
     *  растягивался на всю высоту/ширину видимой области, а не садился на свой
     *  preferred size, как обычный компонент — {@link JSplitPane} сам НЕ реализует
     *  {@link javax.swing.Scrollable}, поэтому без этой обёртки JScrollPane даёт ему
     *  только preferred-размер (сумму preferred-высот его потомков), а не реальную
     *  высоту окна приложения. Из-за этого {@link #setInitialDividerOnShow} читал
     *  заниженный {@code sp.getHeight()} при первом показе и «схлопывал» один из
     *  потомков почти в 0 — баг-репорт: секция «Форма экрана» пропадала целиком и
     *  появлялась крошечной только после того, как пользователь вручную тянул
     *  соседний разделитель (это пересчитывало layout и попутно фиксировало
     *  испорченную, близкую к 0, пропорцию). */
    public static JComponent stretchToViewport(JComponent view) {
        return new ViewportStretchPanel(view);
    }

    private static final class ViewportStretchPanel extends JPanel implements javax.swing.Scrollable {
        ViewportStretchPanel(JComponent view) {
            super(new BorderLayout());
            setOpaque(false);
            add(view, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
            return 64;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return true;
        }
    }

    private static void applyInitialDivider(JSplitPane sp, double proportion) {
        boolean vertical = sp.getOrientation() == JSplitPane.VERTICAL_SPLIT;
        int total = vertical ? sp.getHeight() : sp.getWidth();
        int loc = (int) Math.round(proportion * total);
        Component first = vertical ? sp.getTopComponent() : sp.getLeftComponent();
        Component second = vertical ? sp.getBottomComponent() : sp.getRightComponent();
        int minFirst = first != null ? (vertical ? first.getMinimumSize().height : first.getMinimumSize().width) : 0;
        int minSecond = second != null ? (vertical ? second.getMinimumSize().height : second.getMinimumSize().width) : 0;
        loc = Math.max(loc, minFirst);
        if (total > 0) {
            loc = Math.min(loc, Math.max(minFirst, total - minSecond - sp.getDividerSize()));
        }
        sp.setDividerLocation(loc);
        sp.revalidate();
        sp.repaint();
    }
}
