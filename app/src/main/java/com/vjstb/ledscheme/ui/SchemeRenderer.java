package com.vjstb.ledscheme.ui;

import com.vjstb.ledscheme.i18n.UiText;

import com.vjstb.ledscheme.model.CabinetInstance;
import com.vjstb.ledscheme.model.CabinetShape;
import com.vjstb.ledscheme.model.CabinetType;
import com.vjstb.ledscheme.model.PowerChain;
import com.vjstb.ledscheme.model.Screen;
import com.vjstb.ledscheme.model.SignalChain;
import com.vjstb.ledscheme.model.Workspace;
import com.vjstb.ledscheme.service.AppModel;
import com.vjstb.ledscheme.service.CableSpecCalc;
import com.vjstb.ledscheme.service.ChainLinks;
import com.vjstb.ledscheme.service.ScreenLogic;
import com.vjstb.ledscheme.service.ScreenStats;
import com.vjstb.ledscheme.service.TrussCalc;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;

/**
 * Отрисовка схемы экрана (сетка кабинетов + цепочки). Используется и на холсте,
 * и при экспорте в изображение. Активная (строящаяся) цепочка здесь не рисуется —
 * это транзиентное состояние редактирования.
 */
public final class SchemeRenderer {

    private SchemeRenderer() {
    }

    /** Цвет цепочки питания для отрисовки — свой (Task #4), если задан, иначе
     *  как раньше по фазе (см. Palette.phaseColor). */
    public static Color chainColor(PowerChain chain) {
        return chain.getColor() != null ? new Color(chain.getColor()) : Palette.phaseColor(chain.getPhase());
    }

    /** Compatibility entry for callers without controller context. The obsolete index is ignored;
     *  internal renderers use SignalChainColors with the complete scene controller list. */
    public static Color chainColor(SignalChain chain, int indexInList) {
        return SignalChainColors.color(chain, List.of());
    }

    /** Размер ячейки кабинета по соотношению сторон типа. */
    public static Dimension cellSize(CabinetType type, int base) {
        double ratio = type != null && type.getHeightMm() > 0 ? type.getWidthMm() / type.getHeightMm() : 1;
        int w = ratio >= 1 ? base : (int) Math.round(base * ratio);
        int h = ratio >= 1 ? (int) Math.round(base / ratio) : base;
        return new Dimension(Math.max(w, 24), Math.max(h, 24));
    }

    /** Экранная позиция ячейки (X/Y) — сеточная позиция (rowIndex/colIndex * размер
     *  ячейки) плюс свободное мм-смещение ячейки (см. CabinetInstance.getOffsetXMm/
     *  getOffsetYMm, Task #7/v1.6), переведённое в пиксели ТЕКУЩЕГО масштаба через
     *  {@link ScreenLogic#offsetPx} — единая точка правды для всех мест, что кладут
     *  ячейку на сетку (используется здесь ВЕЗДЕ вместо прямого offX + col*cellW,
     *  иначе часть отрисовки учитывала бы смещение, а часть — нет, и ячейка визуально
     *  «расползалась» бы между линией цепочки/подписью и своим же контуром).
     *  type может быть null (см. effectiveTypeOf) — тогда смещение не применяется. */
    private static int cabX(CabinetInstance cab, CabinetType type, double cellW, int offX) {
        double dx = type != null ? ScreenLogic.offsetPx(cab.getOffsetXMm(), cellW, type.getWidthMm()) : 0;
        return offX + (int) Math.round(cab.getColIndex() * cellW + dx);
    }

    private static int cabY(CabinetInstance cab, CabinetType type, double cellH, int offY) {
        double dy = type != null ? ScreenLogic.offsetPx(cab.getOffsetYMm(), cellH, type.getHeightMm()) : 0;
        return offY + (int) Math.round(cab.getRowIndex() * cellH + dy);
    }

    static int cabinetWidth(CabinetInstance cab, CabinetType type, double cellW, Workspace workspace) {
        double start = cab.getColIndex() * cellW
                + (type == null ? 0 : ScreenLogic.offsetPx(cab.getOffsetXMm(), cellW, type.getWidthMm()));
        double size = ScreenLogic.effectiveCellW(effectiveTypeOf(cab, type, workspace), type, cellW);
        return (int) (Math.round(start + size) - Math.round(start));
    }

    static int cabinetHeight(CabinetInstance cab, CabinetType type, double cellH, Workspace workspace) {
        double start = cab.getRowIndex() * cellH
                + (type == null ? 0 : ScreenLogic.offsetPx(cab.getOffsetYMm(), cellH, type.getHeightMm()));
        double size = ScreenLogic.effectiveCellH(effectiveTypeOf(cab, type, workspace), type, cellH);
        return (int) (Math.round(start + size) - Math.round(start));
    }

    /** Экранный прямоугольник ячейки кабинета целиком — та же геометрия, что cabX/cabY
     *  (см. их javadoc), но сразу прямоугольником, для мест, которым нужна вся ячейка,
     *  а не только угол (например, отметить кабинет-«гнездо» подключения на общей
     *  схеме — см. SchemaCanvasPanel). Размер — ФАКТИЧЕСКИЙ (см. {@link
     *  ScreenLogic#effectiveCellW}/{@link ScreenLogic#effectiveCellH}), а не
     *  номинальный {@code cellW}/{@code cellH} — иначе для кабинета с переопределённым
     *  типом другого физического размера гнездо подключения рисовалось/хваталось бы
     *  не там, где кабинет реально нарисован (баг-репорт: "привязки для уменьшенных
     *  кабинетов сломались" — та же причина, что и у {@code SceneCanvasPanel
     *  .cabinetAtPoint}/{@code locateCabinet}). {@code workspace} может быть
     *  {@code null} — тогда переопределение не резолвится, как и раньше. */
    public static java.awt.Rectangle cabinetScreenRect(CabinetInstance cab, CabinetType type, double cellW, double cellH,
            int offX, int offY, Workspace workspace) {
        int ew = cabinetWidth(cab, type, cellW, workspace);
        int eh = cabinetHeight(cab, type, cellH, workspace);
        return new java.awt.Rectangle(cabX(cab, type, cellW, offX), cabY(cab, type, cellH, offY), ew, eh);
    }

    /** То же, но с указанием workspace — тогда для ячеек с переопределённым типом
     *  метка формы (форма кабинета) рисуется по фактическому типу ячейки.
     *  powerChains/signalChains — цепочки ВСЕЙ СЦЕНЫ этого экрана (не только его
     *  собственные — цепочки хранятся на уровне сцены, см. Task #78, «независимый
     *  менеджер цепочек»): цепочка физически может продолжаться на другой экран той
     *  же сцены, а drawChain сам пропускает пары кабинетов, не найденные на ЭТОМ
     *  scr — поэтому передача сюда ПОЛНОГО списка сцены (а не отфильтрованного по
     *  экрану) автоматически рисует ровно тот кусок каждой цепочки, что физически
     *  относится к этому экрану, и даёт одинаковый цвет цепочки на всех экранах,
     *  которые она затрагивает (цвет = индекс в ОБЩЕМ списке сцены). Раньше экран,
     *  где цепочка не хранилась целиком, вообще не рисовал свою часть — приходилось
     *  дорисовывать её отдельным проходом в CanvasPanel/SceneCanvasPanel. */
    public static void paintScheme(Graphics2D g2, Screen scr, CabinetType type, boolean power,
                                   double cellW, double cellH, int offX, int offY, Workspace workspace,
                                   List<PowerChain> powerChains, List<SignalChain> signalChains) {
        paintScheme(g2, scr, type, power, cellW, cellH, offX, offY, workspace, powerChains, signalChains,
                List.of(), false);
    }

    /** {@code sceneControllers} — контроллеры ВСЕЙ сцены этого экрана (см. {@code
     *  AppModel.controllersInScene}), НЕ только {@code scr.getControllers()} —
     *  контроллеры физически хранятся под конкретным экраном, но используются как
     *  общий для сцены пул (см. {@code AppModel}'s комментарий у {@code
     *  controllersInScene}), поэтому метка порта цепочки должна резолвиться той же
     *  сценовой нумерацией, что и сайдбар прописи ({@code
     *  SignalStagePanel.portDisplayLabel}), а не только контроллерами ЭТОГО экрана
     *  — баг-репорт: "почему на расключении нумерация порта не совпадает с
     *  выбранным портом в контроллере" — контроллер, добавленный, пока был выбран
     *  ДРУГОЙ экран сцены, вообще не находился, и метка тихо откатывалась на сырой
     *  номер порта без резолва пула/карты (см. {@link #controllerForPort}).
     *  {@code powerUnitKw} — единица отображения мощности в подписи ячейки (см.
     *  {@code UserProfile#isPowerUnitKw}), только для {@code power == true}. Оставлен
     *  как перегрузка (не единственная сигнатура) — большинство вызывающих кодов вне
     *  Питание/Сигнал этапов не имеют под рукой SettingsManager и рисуют схему без
     *  учёта юнитов (сигнальный режим — там power всегда false, юнит не участвует). */
    public static void paintScheme(Graphics2D g2, Screen scr, CabinetType type, boolean power,
                                   double cellW, double cellH, int offX, int offY, Workspace workspace,
                                   List<PowerChain> powerChains, List<SignalChain> signalChains,
                                   List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                   boolean powerUnitKw) {
        paintScheme(g2, scr, type, power, cellW, cellH, offX, offY, workspace, powerChains, signalChains,
                sceneControllers, powerUnitKw, true);
    }

    /** {@code showCabinetIndexLabels} — подписи "строка,столбец" на кабинетах
     *  (см. {@link #drawCabinetIndexLabel}); {@code false} — для сводных картинок
     *  масштаба целой площадки, где эти подписи всё равно нечитаемы и не нужны
     *  (см. {@link #renderScreensOverviewImage}, баг-репорт: "нумерацию кабинетов
     *  уберём"). Остальные перегрузки всегда рисуют их (интерактивный холст
     *  прописи — привычный вид для клика по кабинетам). */
    public static void paintScheme(Graphics2D g2, Screen scr, CabinetType type, boolean power,
                                   double cellW, double cellH, int offX, int offY, Workspace workspace,
                                   List<PowerChain> powerChains, List<SignalChain> signalChains,
                                   List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                   boolean powerUnitKw, boolean showCabinetIndexLabels) {
        paintSchemeGrid(g2, scr, type, cellW, cellH, offX, offY, workspace, showCabinetIndexLabels);
        paintSchemeChains(g2, scr, power, cellW, cellH, offX, offY, type, workspace,
                powerChains, signalChains, sceneControllers);
    }

    /** Часть {@link #paintScheme} — только сетка кабинетов (контур ячейки + подпись
     *  "строка,столбец"), без линий цепочек. Вынесено отдельно, чтобы вызывающий код
     *  мог вставить свой оверлей МЕЖДУ сеткой и цепочками (см. {@link #paintSchemeChains}
     *  и {@code SceneCanvasPanel.drawCabinetOverrideMarks}) — баг-репорт 2026-09-16:
     *  подсветка переопределения типа/формы кабинета рисовалась одним проходом ПОСЛЕ
     *  всего {@code paintScheme} (в т.ч. после цепочек) и своей сплошной заливкой
     *  перекрывала уже нарисованную линию цепочки; правильный порядок — заливка ПОД
     *  цепочкой (между сеткой и цепочками), а не над ней. Обычные вызывающие коды
     *  (CanvasPanel, PortPickerPanel и т.п.), которым этот порядок безразличен,
     *  по-прежнему используют единый {@link #paintScheme}. */
    public static void paintSchemeGrid(Graphics2D g2, Screen scr, CabinetType type,
                                        double cellW, double cellH, int offX, int offY, Workspace workspace) {
        paintSchemeGrid(g2, scr, type, cellW, cellH, offX, offY, workspace, true);
    }

    /** {@code showCabinetIndexLabels} — см. javadoc {@link #paintScheme}'s перегрузка
     *  с тем же параметром ({@link #renderScreensOverviewImage} — единственный
     *  вызывающий код, которому нужен {@code false}; интерактивный холст прописи
     *  через {@link SceneCanvasPanel} по-прежнему зовёт 8-параметровую перегрузку
     *  выше, всегда получая подписи). */
    public static void paintSchemeGrid(Graphics2D g2, Screen scr, CabinetType type,
                                        double cellW, double cellH, int offX, int offY, Workspace workspace,
                                        boolean showCabinetIndexLabels) {
        for (CabinetInstance cab : scr.getCabinets()) {
            // Деактивированная (скрытая) ячейка — по определению "не считается, не
            // рисуется, не участвует в цепочках" (см. CabinetInstance.isHidden) —
            // раньше её контур всё равно рисовался (пустой прямоугольник без формы/
            // подписи), что визуально оставляло в сетке "экраны прописи" физически
            // не существующие кабинеты (Task #93/v1.5).
            if (cab.isHidden()) {
                continue;
            }
            int x = cabX(cab, type, cellW, offX);
            int y = cabY(cab, type, cellH, offY);

            CabinetType effective = effectiveTypeOf(cab, type, workspace);
            CabinetShape shape = cab.getShapeOverride() != null ? cab.getShapeOverride()
                    : (effective != null ? effective.getShape() : null);
            double rotationDeg = effectiveRotationDeg(cab, effective);
            // Ячейка с переопределённым типом другого физического размера рисуется
            // ПРОПОРЦИОНАЛЬНО этому размеру (см. ScreenLogic.effectiveCellW/H), а не
            // втискивается в номинальную cellW/cellH — иначе комбинация кабинетов
            // разных габаритов на одном экране визуально неотличима от однородной
            // сетки (баг-репорт про 500×1000мм кабинет в экране 500×500мм).
            int ew = cabinetWidth(cab, type, cellW, workspace);
            int eh = cabinetHeight(cab, type, cellH, workspace);

            g2.setColor(Palette.CELL_BORDER);
            outlineCabinetShape(g2, x, y, ew, eh, shape, rotationDeg);

            if (showCabinetIndexLabels) {
                drawCabinetIndexLabel(g2, cab, x, y, ew, eh);
            }
        }
    }

    /** Красная подсветка кабинетов, поверх которых наползает другой кабинет (см. {@link
     *  ScreenLogic#overlappedCabinetIds}: по реальным формам, не по габаритам) — общая
     *  для детального обзора сцены ({@code SceneCanvasPanel}) и основного холста
     *  расключения ({@code CanvasPanel}): случайный сдвиг кабинета в «Сетапе» нельзя
     *  пропустить и при расключении. Два прохода, как у {@code
     *  SceneCanvasPanel.drawCabinetOverrideMarks}: {@code fillPass=true} (заливка +
     *  подпись «строка,столбец», иначе заливка её перекрыла бы) кладётся МЕЖДУ
     *  {@link #paintSchemeGrid} и {@link #paintSchemeChains}, чтобы не закрашивать линию
     *  цепочки; {@code fillPass=false} (контур) — после цепочек. */
    public static void paintOverlapWarnings(Graphics2D g2, Screen scr, CabinetType type, double cellW, double cellH,
                                            int offX, int offY, Workspace workspace, boolean fillPass) {
        java.util.Set<String> covered = ScreenLogic.overlappedCabinetIds(scr, type, workspace);
        if (covered.isEmpty()) {
            return;
        }
        java.awt.Stroke prevStroke = g2.getStroke();
        for (CabinetInstance cab : scr.getCabinets()) {
            if (!covered.contains(cab.getId())) {
                continue;
            }
            int x = cabX(cab, type, cellW, offX);
            int y = cabY(cab, type, cellH, offY);
            CabinetType effective = effectiveTypeOf(cab, type, workspace);
            CabinetShape shape = cab.getShapeOverride() != null ? cab.getShapeOverride()
                    : (effective != null ? effective.getShape() : null);
            double rotationDeg = effectiveRotationDeg(cab, effective);
            int ew = cabinetWidth(cab, type, cellW, workspace);
            int eh = cabinetHeight(cab, type, cellH, workspace);
            if (fillPass) {
                g2.setColor(new java.awt.Color(0xE5, 0x39, 0x35, 170));
                fillCabinetShape(g2, x + 1, y + 1, ew - 2, eh - 2, shape, rotationDeg);
                drawCabinetIndexLabel(g2, cab, x, y, ew, eh);
            } else {
                g2.setStroke(new java.awt.BasicStroke(2f));
                g2.setColor(java.awt.Color.RED);
                outlineCabinetShape(g2, x + 1, y + 1, ew - 2, eh - 2, shape, rotationDeg);
            }
        }
        g2.setStroke(prevStroke);
    }

    /** Часть {@link #paintScheme} — только линии цепочек, см. javadoc {@link #paintSchemeGrid}. */
    public static void paintSchemeChains(Graphics2D g2, Screen scr, boolean power,
                                         double cellW, double cellH, int offX, int offY, CabinetType type,
                                         Workspace workspace, List<PowerChain> powerChains,
                                         List<SignalChain> signalChains,
                                         List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers) {
        // Модульный экран (трек D, D24/D25): серые модули и карты (сигнал) / области блоков (питание) ПОД линиями
        // цепочек. На экране без модулей ничего не рисуется — вывод прежний.
        UnitOverlayPainter.paint(g2, scr, power, cellW, cellH, offX, offY, type, workspace, powerChains, signalChains, sceneControllers);
        if (power) {
            for (PowerChain chain : powerChains) {
                // Метка фазы — только у НАЧАЛА цепочки: питание не закольцовывается
                // (в отличие от сигнала с резервным портом на другом конце), поэтому
                // дублировать фазу на последнем кабинете незачем.
                drawChain(g2, scr, chain.getCabinetInstanceIds(), chainColor(chain),
                        false, cellW, cellH, offX, offY, type, workspace, "L" + chain.getPhase(), null);
            }
        } else {
            for (int i = 0; i < signalChains.size(); i++) {
                SignalChain chain = signalChains.get(i);
                drawChain(g2, scr, chain.getCabinetInstanceIds(), SignalChainColors.color(chain, sceneControllers),
                        chain.isBackup(), cellW, cellH, offX, offY, type, workspace,
                        signalChainLabel(sceneControllers, chain, workspace),
                        signalChainEndLabel(sceneControllers, chain, workspace));
            }
        }
    }

    /** Подпись «строка,столбец» кабинета — общая точка правды для {@link #paintScheme}
     *  и для оверлеев поверх него (например, {@code SceneCanvasPanel.drawCabinetOverrideMarks},
     *  который красит ячейку сплошной заливкой ПОСЛЕ paintScheme — баг-репорт 2026-09-14
     *  «из-за заливки не видно порядкового номера кабинетов»: подпись рисовалась только
     *  один раз, здесь, и следующий проход её молча перекрывал; теперь оверлеи вызывают
     *  этот метод сами, чтобы подпись оставалась поверх любой заливки).
     *  <p>Не рисует ничего, если ячейка мельче {@code MIN_LABEL_CELL_PX} — иначе на сильном
     *  зум-ауте текст соседних кабинетов наезжает друг на друга и на линии цепочек,
     *  превращаясь в нечитаемое пятно. Размер шрифта пропорционален высоте ячейки
     *  ({@code eh * 0.28}, см. баг-репорт «подписи покрупнее раза в 2»), но дополнительно
     *  ужимается по ширине через {@link #fitFontToWidth} — раньше был жёсткий пол в 18пт
     *  БОЛЬШЕ порога видимости (16px), из-за чего подпись гарантированно вылезала за
     *  собственную ячейку на зуме около этого порога и не уменьшалась дальше при
     *  дальнейшем отдалении (баг-репорт «индексы кабинетов остаются постоянной высоты
     *  шрифта, при отдалении получается грязно») — теперь пол общий с порогом видимости,
     *  а верхняя граница нигде не зажата явно: и высота, и ширина ячейки одинаково
     *  ограничивают размер шрифта, так что подпись всегда вписывается в габариты кабинета. */
    private static final int MIN_LABEL_CELL_PX = 16;

    public static void drawCabinetIndexLabel(Graphics2D g2, CabinetInstance cab, int x, int y, int ew, int eh) {
        if (eh < MIN_LABEL_CELL_PX || ew < MIN_LABEL_CELL_PX) {
            return;
        }
        String text = cab.getDisplayRow() + "," + cab.getDisplayCol();
        float baseSize = Math.max(MIN_LABEL_CELL_PX / 2f, eh * 0.28f);
        float size = fitFontToWidth(g2, text, Font.PLAIN, baseSize, MIN_LABEL_CELL_PX / 2f, ew - 6);
        Font prevFont = g2.getFont();
        Color prevColor = g2.getColor();
        g2.setFont(g2.getFont().deriveFont(Font.PLAIN, size));
        g2.setColor(new Color(0xc0, 0xc8, 0xd0));
        g2.drawString(text, x + 4, y + g2.getFont().getSize() + 2);
        g2.setFont(prevFont);
        g2.setColor(prevColor);
    }

    /** Кабинет принадлежит цепочке под индексом chainIndex (для цвета — тот же
     *  индекс, что использует paintScheme/Palette.signalColor) на позиции seq
     *  (1-based, порядок физического подключения в цепочке). */
    private record ChainMembership(int chainIndex, int seq, Color color, Integer phase, Integer port) { }

    /** Pale cell fills retain chain identity while black labels survive colour and monochrome printing. */
    private static Color wiringFill(Color c) {
        return ExportRendering.isPrint() ? new Color((c.getRed() + 510) / 3,
                (c.getGreen() + 510) / 3, (c.getBlue() + 510) / 3) : c;
    }

    /** Членство звена в цепочке; для карты/блока (трек D) та же запись ставится каждому её модулю — «богатая» схема
     *  красит ячейки, а звеном модульного экрана является не ячейка, а карта/блок целиком. */
    private static void putMembership(Map<String, ChainMembership> byCab, Screen scr, String linkId,
                                      ChainMembership m) {
        byCab.put(linkId, m);
        if (ChainLinks.isUnit(scr, linkId)) {
            for (CabinetInstance c : ChainLinks.cabinetsOf(scr, linkId)) {
                byCab.put(c.getId(), m);
            }
        }
    }

    /** "Богатая" схема расключения экрана в духе профессиональных PDF-схем
     *  (сплошная заливка ячейки цветом её цепочки, кружок-разъём и стрелка между
     *  соседними кабинетами одной цепочки, многострочная подпись на кабинете —
     *  фаза/порт, порядковый номер в цепочке, разрешение или мощность) — задумана
     *  для встраиваемой миниатюры узла-экрана в общей схеме площадки (см.
     *  SchemaCanvasPanel), не для основного интерактивного холста прописи (там
     *  по-прежнему {@link #paintScheme} — привычный вид для клика по кабинетам). */
    public static void paintWiringDiagram(Graphics2D g2, Screen scr, CabinetType type, boolean power,
                                           double cellW, double cellH, int offX, int offY, Workspace workspace,
                                           List<PowerChain> powerChains, List<SignalChain> signalChains) {
        paintWiringDiagram(g2, scr, type, power, cellW, cellH, offX, offY, workspace, powerChains, signalChains,
                List.of(), false);
    }

    /** Помещается ли на ячейку многострочная подпись (порт/фаза, номер, разрешение) — тот же порог, по которому
     *  «богатая» схема решает, писать ли текст; по нему же миниатюра блока модульного экрана решает, рисовать ли
     *  отдельные модули или только карты/блоки. */
    public static boolean cellLabelsFit(double cellW, double cellH) {
        return cellH >= 34 && cellW >= 46;
    }

    /** {@code sceneControllers} — см. javadoc {@link #paintScheme}'s перегрузка с тем же
     *  параметром (нужны, чтобы метка порта на кабинете резолвилась сценовой, а не
     *  только пер-экранной нумерацией контроллеров). {@code powerUnitKw} — см. javadoc
     *  {@link #paintScheme}'s перегрузка с тем же параметром. */
    public static void paintWiringDiagram(Graphics2D g2, Screen scr, CabinetType type, boolean power,
                                           double cellW, double cellH, int offX, int offY, Workspace workspace,
                                           List<PowerChain> powerChains, List<SignalChain> signalChains,
                                           List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                           boolean powerUnitKw) {
        paintWiringDiagram(g2, scr, type, power, cellW, cellH, offX, offY, workspace, powerChains, signalChains,
                sceneControllers, powerUnitKw, false);
    }

    /** {@code unitsOnly} — на модульном экране отдельные модули не рисуются, вместо них — карты (сигнал) / блоки
     *  питания (питание) целиком: на мелкой миниатюре тысячи модулей — сплошная каша (баг-репорт), а звено цепочки
     *  всё равно карта/блок. Обычные кабинеты того же экрана рисуются как всегда. */
    public static void paintWiringDiagram(Graphics2D g2, Screen scr, CabinetType type, boolean power,
                                           double cellW, double cellH, int offX, int offY, Workspace workspace,
                                           List<PowerChain> powerChains, List<SignalChain> signalChains,
                                           List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                           boolean powerUnitKw, boolean unitsOnly) {
        Map<String, ChainMembership> byCab = new HashMap<>();
        if (power) {
            for (int ci = 0; ci < powerChains.size(); ci++) {
                PowerChain chain = powerChains.get(ci);
                Color color = ExportRendering.isPrint() && chain.getColor() == null ? Palette.signalColor(ci) : chainColor(chain);
                List<String> ids = chain.getCabinetInstanceIds();
                for (int i = 0; i < ids.size(); i++) {
                    putMembership(byCab, scr, ids.get(i), new ChainMembership(ci, i + 1, color, chain.getPhase(), null));
                }
            }
        } else {
            for (int ci = 0; ci < signalChains.size(); ci++) {
                SignalChain chain = signalChains.get(ci);
                Color color = SignalChainColors.color(chain, sceneControllers);
                List<String> ids = chain.getCabinetInstanceIds();
                for (int i = 0; i < ids.size(); i++) {
                    putMembership(byCab, scr, ids.get(i), new ChainMembership(ci, i + 1, color, null, chain.getPortNumber()));
                }
            }
        }

        // Многострочная подпись физически не помещается в мелкую ячейку (узел схемы
        // маленького размера) — тогда просто закрашиваем цветом цепочки без текста,
        // как обычная миниатюра, вместо нечитаемой мешанины из строк.
        boolean showLabels = cellLabelsFit(cellW, cellH);
        Font labelFont = showLabels
                ? g2.getFont().deriveFont(Font.PLAIN, (float) Math.max(8f, Math.min(cellH, cellW) * (ExportRendering.isPrint() ? 0.20f : 0.13f))) : null;

        for (CabinetInstance cab : scr.getCabinets()) {
            if (cab.isHidden()) {
                continue;
            }
            if (unitsOnly && ChainLinks.isModule(scr, workspace, cab.getId())) {
                continue;
            }
            int x = cabX(cab, type, cellW, offX);
            int y = cabY(cab, type, cellH, offY);
            ChainMembership m = byCab.get(cab.getId());
            CabinetType effective = effectiveTypeOf(cab, type, workspace);
            CabinetShape shape = cab.getShapeOverride() != null ? cab.getShapeOverride()
                    : (effective != null ? effective.getShape() : null);
            double rotationDeg = effectiveRotationDeg(cab, effective);
            int ew = cabinetWidth(cab, type, cellW, workspace);
            int eh = cabinetHeight(cab, type, cellH, workspace);

            g2.setColor(wiringFill(m != null ? m.color() : ExportRendering.isPrint() ? Color.WHITE : Palette.CELL_FILL));
            fillCabinetShape(g2, x, y, ew, eh, shape, rotationDeg);
            g2.setColor(Palette.CELL_BORDER);
            outlineCabinetShape(g2, x, y, ew, eh, shape, rotationDeg);

            if (m != null && showLabels) {
                List<String> lines = new ArrayList<>();
                if (ExportRendering.isPrint()) {
                    lines.add(power ? "L" + m.phase() : "P" + (m.port() == null ? "—" : m.port()));
                    lines.add("#" + m.seq());
                } else {
                lines.add(power ? "L" + m.phase()
                        : portLabel(sceneControllers, workspace, m.port() != null ? m.port() : 0, false));
                lines.add("#" + m.seq());
                if (effective != null) {
                    lines.add(power ? UiKit.displayPower(effective.getPowerConsumptionW(), powerUnitKw)
                            : effective.getResolutionWidth() + "×" + effective.getResolutionHeight());
                }
                }
                // Непрямоугольная ячейка закрашена не целиком (треугольник/круг —
                // часть прямоугольника ячейки остаётся фоном) — текст на фиксированной
                // позиции у верхнего левого угла может оказаться в НЕзакрашенной
                // части (например, вырезанный угол треугольника при 270°), выглядя
                // подписью "в воздухе" поверх пустоты. Обрезаем по контуру формы —
                // для прямоугольника это НИКАК не меняет результат (тот же
                // прямоугольник), для остальных форм подпись, не попавшая внутрь
                // формы, просто не рисуется, а не наезжает на пустой фон.
                Graphics2D gc = (Graphics2D) g2.create();
                gc.clip(cabinetShapeOutline(x, y, ew, eh, shape, rotationDeg));
                gc.setFont(labelFont);
                gc.setColor(Color.BLACK);
                java.awt.FontMetrics fm = gc.getFontMetrics();
                int lineH = fm.getHeight();
                int ty = ExportRendering.isPrint() ? y + eh - lineH - 5 : y + lineH;
                int maxTextW = ew - 6;
                if (ExportRendering.isPrint()) {
                    // Keep the labels beside the centre route, never under its vertical stroke.
                    maxTextW = Math.max(8, ew / 2 - 7);
                    float fit = labelFont.getSize2D();
                    for (String line : lines) fit = Math.min(fit, fitFontToWidth(gc, line, Font.PLAIN, fit, 8, maxTextW));
                    gc.setFont(labelFont.deriveFont(fit));
                    String chain = "C" + (m.chainIndex() + 1);
                    gc.drawString(chain, x + ew - gc.getFontMetrics().stringWidth(chain) - 4, y + gc.getFontMetrics().getAscent() + 4);
                }
                for (String line : lines) {
                    if (ty > y + eh - 2) {
                        break;
                    }
                    gc.drawString(clipToWidth(gc, line, maxTextW), x + 3, ty);
                    ty += lineH;
                }
                gc.dispose();
            }
        }

        if (unitsOnly) {
            for (com.vjstb.ledscheme.service.ChainUnits.Unit u : com.vjstb.ledscheme.service.ChainUnits
                    .of(scr, workspace).units(power ? com.vjstb.ledscheme.service.ChainUnits.Mode.POWER
                            : com.vjstb.ledscheme.service.ChainUnits.Mode.SIGNAL)) {
                if (u.kind() == com.vjstb.ledscheme.service.ChainUnits.Kind.CABINET || u.cabinets().isEmpty()) {
                    continue;
                }
                ChainMembership m = byCab.get(u.cabinets().get(0).getId());
                UnitOverlayPainter.paintArea(g2, u.cabinets(), type, cellW, cellH, offX, offY, workspace,
                        wiringFill(m != null ? m.color() : ExportRendering.isPrint() ? Color.WHITE : Palette.CELL_FILL), Palette.CELL_BORDER, 1.5f);
            }
        }

        // Подписи начал цепочек группируются ПО ПОЗИЦИИ первого кабинета и рисуются
        // ОДНИМ проходом после всех линий — резервная цепочка сигнала на практике
        // почти всегда физически идёт через ТЕ ЖЕ кабинеты, что и основная (второй
        // кабель на тот же ряд панелей), т.е. у обеих один и тот же первый кабинет;
        // рисовать подписи независимо, как раньше, означало, что вторая просто
        // затирала первую в том же самом месте — теперь обе подписи одной плашкой.
        Map<String, List<LabelLine>> startLabelsByCabinet = new LinkedHashMap<>();
        // Резервный порт (Task #32/#48): назначается ОДНИМ полем на цепочке
        // (backupPortNumber) — обычно физически это тот же ряд кабинетов, дальний
        // конец которого дополнительно заведён в резервный порт (loop-through), а не
        // отдельная цепочка с собственными кабинетами. Показывается на ПОСЛЕДНЕМ
        // кабинете цепочки — так же, как уже показывалось в интерактивном paintScheme
        // (см. signalChainEndLabel), только раньше этого не было в этом, "богатом",
        // виде схемы вовсе.
        Map<String, List<LabelLine>> endLabelsByCabinet = new LinkedHashMap<>();
        // Кружки-разъёмы и стрелки рисуются на каждом звене цепочки, как у обычных кабинетов (по ним пересчитывают
        // кабинеты и перепроверяются). На модульном экране звено — карта/блок, а не модуль, поэтому и размер знаков
        // берётся по типичной карте/блоку: от размера мелкого модуля они пропадали (баг-репорт: «воспринимается тяжелее»)
        int symbolMin = typicalUnitSide(scr, power, type, cellW, cellH, offX, offY, workspace);
        if (power) {
            for (PowerChain chain : powerChains) {
                drawChainWithDots(g2, scr, chain.getCabinetInstanceIds(), cellW, cellH, offX, offY, type, workspace, false,
                        symbolMin);
                addStartLabel(startLabelsByCabinet, chain.getCabinetInstanceIds(), new LabelLine("L" + chain.getPhase(), false));
            }
        } else {
            for (SignalChain chain : signalChains) {
                drawChainWithDots(g2, scr, chain.getCabinetInstanceIds(), cellW, cellH, offX, offY, type, workspace,
                        chain.isBackup(), symbolMin);
                if (chain.getPortNumber() != null || chain.getRoutedPort() != null) {
                    String lbl = chain.getRoutedPort() != null ? signalChainLabel(sceneControllers, chain, workspace)
                            : portLabel(sceneControllers, workspace, chain.getPortNumber(), false);
                    // Раньше резервная цепочка получала префикс "рез:" — на мелких
                    // ячейках плашки бейджа он не помещался и обрезался до нечитаемого
                    // "pe...". Различаем резерв ЦВЕТОМ текста (см. drawStartLabelBadge),
                    // а не текстом, который всё равно негде показать целиком.
                    addStartLabel(startLabelsByCabinet, chain.getCabinetInstanceIds(),
                            new LabelLine(lbl, chain.isBackup()));
                }
                if ((chain.getBackupPortNumber() != null || chain.getBackupRoutedPort() != null) && !chain.getCabinetInstanceIds().isEmpty()) {
                    String endLbl = chain.getBackupRoutedPort() != null ? signalChainEndLabel(sceneControllers, chain, workspace)
                            : portLabel(sceneControllers, workspace, chain.getBackupPortNumber(), false);
                    List<String> ids = chain.getCabinetInstanceIds();
                    endLabelsByCabinet.computeIfAbsent(ids.get(ids.size() - 1), k -> new ArrayList<>())
                            .add(new LabelLine(endLbl, true));
                }
            }
        }
        int minCellGlobal = (int) Math.round(Math.min(cellW, cellH));
        if (minCellGlobal >= 10) {
            for (var entry : startLabelsByCabinet.entrySet()) {
                CabinetInstance cab = ChainLinks.place(scr, entry.getKey());
                if (cab != null) {
                    drawStartLabelBadge(g2, cab, type, cellW, cellH, offX, offY, entry.getValue(), false);
                }
            }
            for (var entry : endLabelsByCabinet.entrySet()) {
                CabinetInstance cab = ChainLinks.place(scr, entry.getKey());
                if (cab != null) {
                    drawStartLabelBadge(g2, cab, type, cellW, cellH, offX, offY, entry.getValue(), true);
                }
            }
        }
    }

    /** Одна строка плашки-подписи: текст + признак «это резервный порт/цепочка» —
     *  раньше резерв отмечался префиксом "рез:" в самом тексте, но на мелких ячейках
     *  плашка обрезала его до нечитаемого "pe...". Различаем резерв ЦВЕТОМ строки
     *  (см. drawStartLabelBadge) вместо текста, которому всё равно негде поместиться. */
    private record LabelLine(String text, boolean backup) {
    }

    private static void addStartLabel(Map<String, List<LabelLine>> byCabinet, List<String> chainIds, LabelLine label) {
        if (chainIds.isEmpty()) {
            return;
        }
        byCabinet.computeIfAbsent(chainIds.get(0), k -> new ArrayList<>()).add(label);
    }

    /** Плашка с одной или несколькими подписями (основная цепочка + резерв(ы), если
     *  начинаются на том же кабинете) в углу ячейки — независимо от showLabels (тот
     *  отключается для мелких ячеек, но видеть, где начинается/заканчивается КАКАЯ
     *  линия, нужно всегда, пока ячейка вообще различима). bottomRight — рисовать в
     *  правом нижнем углу вместо левого верхнего (для подписи резервного порта на
     *  ПОСЛЕДНЕМ кабинете цепочки — не должна перекрывать подпись начала другой
     *  цепочки, если та начинается в этой же ячейке). */
    private static void drawStartLabelBadge(Graphics2D g2, CabinetInstance cab, CabinetType type, double cellW, double cellH,
                                             int offX, int offY, List<LabelLine> lines, boolean bottomRight) {
        int minCell = (int) Math.round(Math.min(cellW, cellH));
        int x = cabX(cab, type, cellW, offX);
        int y = cabY(cab, type, cellH, offY);
        Font f = g2.getFont().deriveFont(Font.BOLD, Math.max(7f, Math.min(minCell * 0.32f, ExportRendering.isPrint() ? 20f : 11f)));
        g2.setFont(f);
        java.awt.FontMetrics fm = g2.getFontMetrics();
        int pad = 2;
        int maxTextW = 0;
        for (LabelLine line : lines) {
            maxTextW = Math.max(maxTextW, fm.stringWidth(line.text()));
        }
        int tw = Math.min((int) Math.round(cellW) - 2, maxTextW + pad * 2);
        int lineH = fm.getHeight();
        int th = lineH * lines.size();
        int bx = bottomRight ? x + (int) Math.round(cellW) - tw - 1 : x + 1;
        int by = bottomRight ? y + (int) Math.round(cellH) - th - 1 : y + 1;
        g2.setColor(new Color(0, 0, 0, 190));
        g2.fillRoundRect(bx, by, tw, th, 4, 4);
        int ty = by + fm.getAscent();
        for (LabelLine line : lines) {
            g2.setColor(line.backup() ? Color.ORANGE : Color.WHITE);
            g2.drawString(clipToWidth(g2, line.text(), tw - pad * 2), bx + pad, ty);
            ty += lineH;
        }
    }

    /** Фактический тип кабинета конкретной ячейки (переопределение по ячейке, если
     *  задано и разрешимо через workspace, иначе тип экрана по умолчанию). */
    private static CabinetType effectiveTypeOf(CabinetInstance cab, CabinetType defaultType, Workspace workspace) {
        if (workspace != null && cab.getCabinetTypeId() != null) {
            CabinetType override = workspace.cabinetTypeById(cab.getCabinetTypeId());
            if (override != null) {
                return override;
            }
        }
        return defaultType;
    }

    /** Фактический угол непрямоугольной формы конкретной ячейки (Task #92/v1.5):
     *  переопределение по ячейке (CabinetInstance.rotationOverride), если задано,
     *  иначе угол эффективного типа кабинета. */
    public static double effectiveRotationDeg(CabinetInstance cab, CabinetType effectiveType) {
        if (cab.getRotationOverride() != null) {
            return cab.getRotationOverride();
        }
        return effectiveType != null ? effectiveType.getRotationDeg() : 0;
    }

    /** Точка привязки линии/точки коммутации в ячейке кабинета (Task #93/v1.5) —
     *  для непрямоугольной формы это НЕ геометрический центр прямоугольника ячейки
     *  (который может попасть в незакрашенный вырезанный угол — например, у
     *  треугольника при некоторых поворотах центр прямоугольника лежит СНАРУЖИ
     *  самого треугольника), а центр тяжести самой фигуры (для треугольника —
     *  среднее трёх вершин). Для прямоугольника/круга/угловой формы — как и раньше,
     *  геометрический центр ячейки (эти формы симметричны относительно него). */
    public static java.awt.Point cabinetConnectionAnchor(int x, int y, int w, int h, CabinetShape shape,
                                                           double rotationDeg) {
        if (shape == CabinetShape.TRIANGLE) {
            java.awt.Polygon p = trianglePolygon(x, y, w, h, rotationDeg);
            int cx = (p.xpoints[0] + p.xpoints[1] + p.xpoints[2]) / 3;
            int cy = (p.ypoints[0] + p.ypoints[1] + p.ypoints[2]) / 3;
            return new java.awt.Point(cx, cy);
        }
        return new java.awt.Point(x + w / 2, y + h / 2);
    }

    /** Точка привязки коммутации КОНКРЕТНОГО кабинета в системе координат сетки
     *  экрана — собирает координаты ячейки + её фактическую форму/угол и делегирует
     *  {@link #cabinetConnectionAnchor}. */
    private static java.awt.Point anchorFor(CabinetInstance cab, int offX, int offY, double cellW, double cellH,
                                             CabinetType type, Workspace workspace) {
        int x = cabX(cab, type, cellW, offX);
        int y = cabY(cab, type, cellH, offY);
        CabinetType effective = effectiveTypeOf(cab, type, workspace);
        CabinetShape shape = cab.getShapeOverride() != null ? cab.getShapeOverride()
                : (effective != null ? effective.getShape() : null);
        double rotationDeg = effectiveRotationDeg(cab, effective);
        int ew = cabinetWidth(cab, type, cellW, workspace);
        int eh = cabinetHeight(cab, type, cellH, workspace);
        return cabinetConnectionAnchor(x, y, ew, eh, shape, rotationDeg);
    }

    /**
     * Точка звена цепочки на холсте (трек D, docs/receiver-cards/PLAN.md, D24/D25): кабинет — точка привязки его
     * ячейки ({@link #anchorFor}, как раньше); приёмная карта — центр масс точек привязки её модулей (линия идёт по
     * центрам карт); блок питания — точка привязки его «места». {@code null} — звена на этом экране нет (цепочка
     * продолжается на другом): отрезок не рисуется, как и для не найденного кабинета.
     */
    static java.awt.Point linkAnchor(Screen scr, String id, int offX, int offY, double cellW, double cellH,
                                     CabinetType type, Workspace workspace) {
        CabinetInstance cab = ChainLinks.cabinet(scr, id);
        if (cab != null) {
            return anchorFor(cab, offX, offY, cellW, cellH, type, workspace);
        }
        if (scr.receiverCardById(id) != null) {
            long sx = 0;
            long sy = 0;
            int n = 0;
            for (CabinetInstance m : ChainLinks.cabinetsOf(scr, id)) {
                java.awt.Point p = anchorFor(m, offX, offY, cellW, cellH, type, workspace);
                sx += p.x;
                sy += p.y;
                n++;
            }
            return n == 0 ? null : new java.awt.Point((int) Math.round((double) sx / n), (int) Math.round((double) sy / n));
        }
        CabinetInstance place = scr.powerSupplyById(id) != null ? ChainLinks.place(scr, id) : null;
        return place != null ? anchorFor(place, offX, offY, cellW, cellH, type, workspace) : null;
    }

    /** Обрезает строку по ширине (с "…"), чтобы не наезжала на соседние ячейки при
     *  мелком шрифте миниатюры расключения. */
    private static String clipToWidth(Graphics2D g2, String text, int maxWidth) {
        java.awt.FontMetrics fm = g2.getFontMetrics();
        if (fm.stringWidth(text) <= maxWidth) {
            return text;
        }
        String s = text;
        while (s.length() > 1 && fm.stringWidth(s + "…") > maxWidth) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "…";
    }

    /** Размер шрифта для строки, которая должна поместиться по ширине {@code maxWidth} —
     *  {@code standardSize} (стандартный, ожидаемый размер в большинстве случаев), уменьшенный
     *  пропорционально, если ИМЕННО этот текст (длинное имя экрана, много цепочек в подписи)
     *  в него не влезает, но не ниже {@code minSize} (используется дальше как обычный шрифт —
     *  если не влезает и он, {@link #clipToWidth} по месту вызова не задействован здесь
     *  намеренно: заголовок схемы — не мелкая ячейка сетки, обрезание с "…" в нём выглядело бы
     *  хуже, чем чуть более мелкий, но полностью читаемый текст). Не меняет текущий шрифт/цвет
     *  {@code g2} — только измеряет, вызывающая сторона сама выставляет финальный шрифт. */
    private static float fitFontToWidth(Graphics2D g2, String text, int style, float standardSize, float minSize,
            int maxWidth) {
        java.awt.FontMetrics fm = g2.getFontMetrics(g2.getFont().deriveFont(style, standardSize));
        int textW = fm.stringWidth(text);
        if (textW <= maxWidth || maxWidth <= 0) {
            return standardSize;
        }
        return Math.max(minSize, standardSize * maxWidth / (float) textW);
    }

    /** Как {@link #drawChain}, но дополнительно рисует небольшой кружок-разъём в
     *  центре каждого кабинета цепочки (не только стрелку между соседними) — как в
     *  профессиональных схемах расключения, где виден сам физический разъём/точка
     *  подключения, а не только направление линии. */
    /** dashed — пунктирная линия вместо сплошной; используется для РЕЗЕРВНОЙ
     *  сигнальной цепочки, которая на практике почти всегда физически идёт через
     *  ТЕ ЖЕ кабинеты, что и основная (см. вызов из paintWiringDiagram) — без
     *  визуального различия основной и резервный путь были бы неотличимы, рисуясь
     *  друг поверх друга в одних и тех же точках. */
    /** Меньшая сторона ТИПИЧНОЙ (медианной) карты/блока модульного экрана в пикселях; для обычного экрана — меньшая
     *  сторона ячейки. От неё зависит, рисовать ли стрелки/кружки и какого они размера. */
    private static int typicalUnitSide(Screen scr, boolean power, CabinetType type, double cellW, double cellH, int offX,
                                       int offY, Workspace workspace) {
        int cell = (int) Math.round(Math.min(cellW, cellH));
        com.vjstb.ledscheme.service.ChainUnits cu = com.vjstb.ledscheme.service.ChainUnits.of(scr, workspace);
        if (!cu.isModular()) {
            return cell;
        }
        List<Integer> sides = new ArrayList<>();
        for (com.vjstb.ledscheme.service.ChainUnits.Unit u : cu.units(power
                ? com.vjstb.ledscheme.service.ChainUnits.Mode.POWER : com.vjstb.ledscheme.service.ChainUnits.Mode.SIGNAL)) {
            if (u.kind() == com.vjstb.ledscheme.service.ChainUnits.Kind.CABINET) {
                continue;
            }
            java.awt.Rectangle union = null;
            for (CabinetInstance c : u.cabinets()) {
                java.awt.Rectangle r = cabinetScreenRect(c, type, cellW, cellH, offX, offY, workspace);
                union = union == null ? r : union.union(r);
            }
            if (union != null) {
                sides.add(Math.min(union.width, union.height));
            }
        }
        if (sides.isEmpty()) {
            return cell;
        }
        java.util.Collections.sort(sides);
        return Math.max(cell, sides.get(sides.size() / 2));
    }

    private static void drawChainWithDots(Graphics2D g2, Screen scr, List<String> ids,
                                           double cellW, double cellH, int offX, int offY,
                                           CabinetType type, Workspace workspace, boolean dashed, int symbolMin) {
        int minCell = symbolMin;
        float strokeWidth = (float) Math.max(0.8, Math.min(2.5, minCell * 0.08));
        g2.setStroke(dashed
                ? new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0,
                        new float[]{Math.max(3f, minCell * 0.25f), Math.max(2f, minCell * 0.18f)}, 0)
                : new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        // ЧЁРНЫЙ, а не цвет цепочки — ячейки здесь залиты СПЛОШНЫМ цветом цепочки
        // (в отличие от обычного paintScheme), линия того же цвета была бы попросту
        // не видна поверх такой заливки. Цвет цепочки и так виден по заливке ячеек —
        // линии нужны только показать САМ путь/порядок подключения.
        Color lineColor = Color.BLACK;
        g2.setColor(lineColor);
        double arrowSize = Math.max(3.0, Math.min(minCell * 0.25, 9.0));
        boolean showArrowHeads = minCell >= 12;
        int dotR = Math.max(2, Math.min(minCell / 8, 5));
        for (int i = 0; i < ids.size() - 1; i++) {
            java.awt.Point pa = linkAnchor(scr, ids.get(i), offX, offY, cellW, cellH, type, workspace);
            java.awt.Point pb = linkAnchor(scr, ids.get(i + 1), offX, offY, cellW, cellH, type, workspace);
            if (pa == null || pb == null) {
                continue;
            }
            g2.drawLine(pa.x, pa.y, pb.x, pb.y);
            if (showArrowHeads) {
                drawArrowHead(g2, pa.x, pa.y, pb.x, pb.y, lineColor, arrowSize);
            }
        }
        if (minCell >= 18) {
            g2.setColor(Color.WHITE);
            for (String id : ids) {
                java.awt.Point pc = linkAnchor(scr, id, offX, offY, cellW, cellH, type, workspace);
                if (pc == null) {
                    continue;
                }
                g2.fillOval(pc.x - dotR, pc.y - dotR, dotR * 2, dotR * 2);
                g2.setColor(Color.BLACK);
                g2.drawOval(pc.x - dotR, pc.y - dotR, dotR * 2, dotR * 2);
                g2.setColor(Color.WHITE);
            }
        }
        if (ExportRendering.isPrint() && !ids.isEmpty() && minCell >= 18) {
            for (int end = 0; end < 2; end++) {
                java.awt.Point p = linkAnchor(scr, ids.get(end == 0 ? 0 : ids.size() - 1), offX, offY,
                        cellW, cellH, type, workspace);
                if (p == null) continue;
                int r = Math.max(4, dotR + 2);
                g2.setColor(end == 0 ? new Color(40, 150, 70) : new Color(195, 40, 40));
                if (end == 0) g2.fillOval(p.x - r, p.y - r, r * 2, r * 2);
                else g2.fillRect(p.x - r, p.y - r, r * 2, r * 2);
                g2.setColor(Color.BLACK);
                if (end == 0) g2.drawOval(p.x - r, p.y - r, r * 2, r * 2);
                else g2.drawRect(p.x - r, p.y - r, r * 2, r * 2);
            }
        }
        g2.setStroke(new BasicStroke(1f));
    }

    // Прежняя построчная полоса контроллеров под сеткой расключения сигнала (видна
    // только у экранов, владеющих контроллером напрямую — баг-репорт "для некоторых
    // экранов текст есть, для некоторых нет") убрана: вместо неё — общий перетаскиваемый
    // авто-блок «Легенда портов» на холсте (см. AppModel.addSignalPortLegendNode,
    // SchemaNode#isAutoPortLegend, SchemaCanvasPanel.drawPortLegendContent).

    /** Контроллер, которому принадлежит порт, ВМЕСТЕ с его смещением (порты
     *  нумеруются подряд по назначенным экрану контроллерам: 1..N1 — первый,
     *  N1+1..N1+N2 — второй и т.д.) — {@code controller == null}, если
     *  контроллеров нет (порты вручную) или порт вне диапазона; тогда
     *  {@code offset} не имеет смысла. */
    private record ControllerAndOffset(com.vjstb.ledscheme.model.ControllerInstance controller, int offset) {
    }

    /** Ищет владельца {@code port} СРЕДИ {@code sceneControllers} (контроллеров ВСЕЙ
     *  сцены — см. javadoc {@link #paintScheme}'s одноимённый параметр), НЕ только
     *  контроллеров одного экрана — та же сценовая нумерация/порядок обхода, что и
     *  {@code AppModel.controllerForPort}/{@code portOffsetOf}, которую использует
     *  сайдбар прописи. Раньше здесь принимался {@code Screen} и обходился только
     *  его собственный {@code scr.getControllers()} — контроллер, физически
     *  добавленный под ДРУГИМ экраном той же сцены, вообще не находился (см. баг-
     *  репорт у {@code paintScheme}). */
    private static ControllerAndOffset controllerForPort(
            List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers, Workspace workspace, int port) {
        if (workspace == null) {
            return new ControllerAndOffset(null, 0);
        }
        int offset = 0;
        for (com.vjstb.ledscheme.model.ControllerInstance ci : sceneControllers) {
            int count = ci.effectivePortCount();
            if (port > offset && port <= offset + count) {
                return new ControllerAndOffset(ci, offset);
            }
            offset += count;
        }
        return new ControllerAndOffset(null, 0);
    }

    /** Опознавательная подпись порта: номер порта, и — если в СЦЕНЕ назначено
     *  НЕСКОЛЬКО контроллеров (иначе принадлежность и так однозначна) — номер
     *  контроллера, которому этот порт принадлежит.
     *
     * <p>Номер порта — НЕ сырой сквозной {@code port} (тот считает подряд ВСЕ
     * выходные порты контроллера, включая fiber-группы — баг-репорт: "почему на
     * расключении нумерация порта не совпадает с выбранным портом в
     * контроллере" — сырой номер расходился с "Портом К1·N", который показывает
     * сайдбар {@code SignalStagePanel.portDisplayLabel}, ровно на число fiber-
     * портов, стоящих перед этим на той же карте), а РЕЗОЛВЛЕННЫЙ через {@link
     * com.vjstb.ledscheme.model.ControllerInstance#ethernetPoolLocalPort} — тот же
     * номер, который видит пользователь в сетке портов сайдбара. Для контроллера
     * с несколькими картами/пулами Ethernet-нумерации — тот же формат
     * "К{карта}·{порт}", что и в {@code portDisplayLabel}, иначе просто номер
     * порта в пределах ЕГО ethernet-пула (не сырой номер контроллера).
     *
     * <p>{@code sceneControllers} — контроллеры ВСЕЙ сцены (см. javadoc {@link
     * #paintScheme}), а не только {@code scr.getControllers()} — второй баг-репорт
     * на ту же тему: контроллер, добавленный, пока был выбран ДРУГОЙ экран сцены,
     * не находился вовсе, и метка тихо откатывалась на сырой номер порта. */
    static String portLabel(List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                             Workspace workspace, int port) {
        return portLabel(sceneControllers, workspace, port, true);
    }

    /** {@link #portLabel(List, Workspace, int)}; {@code includeController == false} — ТОЛЬКО номер порта
     *  («P3»): без «C{n}·» при нескольких контроллерах в сцене и без «К{карта}·» у контроллера с
     *  несколькими картами Ethernet (номер — в пределах своей карты, как в сайдбаре). Так подписан
     *  «богатый» вид расключения экрана в общей схеме ({@link #paintWiringDiagram}): там подпись
     *  обрезается по ширине ячейки, и при префиксе «C1·P3» в мелкой ячейке оставалось «C1·…» — номера
     *  порта не видно (обратная связь техников 2026-10-06, проект «Лемана»; затем то же для карт —
     *  «РК1·1» вместо «P1»). Конкретный контроллер и карту на общей схеме указывает инженер блоком
     *  контроллера, повторять их в каждой плашке незачем. */
    static String portLabel(List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                             Workspace workspace, int port, boolean includeController) {
        ControllerAndOffset co = controllerForPort(sceneControllers, workspace, port);
        com.vjstb.ledscheme.model.ControllerInstance ci = co.controller();
        String portPart = resolvedPortPart(ci, port - co.offset(), port, includeController);
        if (sceneControllers.size() <= 1 || !includeController) {
            return "P" + portPart;
        }
        int idx = ci != null ? sceneControllers.indexOf(ci) + 1 : 0;
        return (idx > 0 ? "C" + idx + "·" : "") + "P" + portPart;
    }

    /** Часть подписи ПОСЛЕ "P"/"C{n}·P" — резолвит {@code controllerLocalPort}
     *  (сырой, в пределах контроллера) через {@link com.vjstb.ledscheme.model
     *  .ControllerInstance#ethernetPoolLocalPort} в "К{карта}·{порт}" (несколько
     *  Ethernet-пулов) или просто номер порта В ПРЕДЕЛАХ его пула (один пул).
     *  {@code null} от {@code ethernetPoolLocalPort} (fiber-порт или контроллер
     *  не резолвился) — защитный откат на сырой глобальный {@code rawFallbackPort},
     *  не должен встречаться для реально сохранённой цепочки (та строится только
     *  на Ethernet-годных портах), но лучше показать хоть что-то, чем ничего. */
    private static String resolvedPortPart(com.vjstb.ledscheme.model.ControllerInstance t, int controllerLocalPort,
                                            int rawFallbackPort, boolean includeCard) {
        if (t == null) {
            return String.valueOf(rawFallbackPort);
        }
        int[] pool = t.ethernetPoolLocalPort(controllerLocalPort);
        if (pool == null) {
            return String.valueOf(rawFallbackPort);
        }
        return includeCard && t.ethernetPoolCount() > 1 ? "К" + (pool[0] + 1) + "·" + pool[1]
                : String.valueOf(pool[1]);
    }

    /** Метка НАЧАЛА сигнальной цепочки (первый кабинет) — основной порт.
     *  {@code sceneControllers} — см. javadoc {@link #portLabel}. */
    static String signalChainLabel(List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                    SignalChain chain, Workspace workspace) {
        if (chain.getRoutedPort() != null) return com.vjstb.ledscheme.service.OpticalRouting.label(workspace, chain.getRoutedPort());
        Integer port = chain.getPortNumber();
        return port == null ? null : portLabel(sceneControllers, workspace, port);
    }

    /** Метка КОНЦА сигнальной цепочки (последний кабинет): если у порта назначен
     *  резервный порт — это конец цепочки, где подключён резерв, поэтому метка
     *  показывает резервный порт, а не повторяет основной. */
    static String signalChainEndLabel(List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                       SignalChain chain, Workspace workspace) {
        if (chain.getBackupRoutedPort() != null) return com.vjstb.ledscheme.service.OpticalRouting.label(workspace, chain.getBackupRoutedPort());
        Integer backupPort = chain.getBackupPortNumber();
        return backupPort != null ? portLabel(sceneControllers, workspace, backupPort)
                : signalChainLabel(sceneControllers, chain, workspace);
    }

    /** Рисует одну цепочку линиями между центрами кабинетов со стрелками направления —
     *  без опознавательной метки на концах (для строящейся, ещё не сохранённой
     *  цепочки — ей рисовать метку рано, у неё пока нет фиксированного порта/фазы
     *  «на бумаге»). */
    public static void drawChain(Graphics2D g2, Screen scr, List<String> ids, Color color, boolean dashed,
                                 double cellW, double cellH, int offX, int offY, CabinetType type, Workspace workspace) {
        drawChain(g2, scr, ids, color, dashed, cellW, cellH, offX, offY, type, workspace, null);
    }

    /** То же самое, плюс опознавательный кружок с меткой (фаза L1/L2/L3 для питания;
     *  порт, и контроллер — если их несколько на экране, для сигнала) на первом и
     *  последнем кабинете цепочки — иначе на общей схеме с несколькими цепочками
     *  не видно, какая линия куда физически подключена, только цвет.
     *  Толщина линии и размер стрелки масштабируются вниз для мелких ячеек (мини-
     *  обзор сцены целиком) — иначе при сильном зум-ауте стрелка/линия крупнее
     *  самой ячейки и цепочка визуально накладывается на соседние кабинеты/подписи. */
    public static void drawChain(Graphics2D g2, Screen scr, List<String> ids, Color color, boolean dashed,
                                 double cellW, double cellH, int offX, int offY, CabinetType type, Workspace workspace,
                                 String label) {
        drawChain(g2, scr, ids, color, dashed, cellW, cellH, offX, offY, type, workspace, label, label);
    }

    /** То же самое, но с РАЗНЫМИ метками начала и конца — нужно для сигнальной
     *  цепочки с назначенным резервным портом: первый кабинет подписан основным
     *  портом, последний — резервным (это конец, куда физически приходит резерв),
     *  а не дублирует основной. type/workspace — чтобы правильно определить точку
     *  привязки линии для непрямоугольных кабинетов (см. cabinetConnectionAnchor,
     *  Task #93/v1.5) — центр ГЕОМЕТРИЧЕСКОЙ ячейки для треугольника мог попасть в
     *  незакрашенный вырезанный угол, линия визуально проходила "мимо" фигуры. */
    public static void drawChain(Graphics2D g2, Screen scr, List<String> ids, Color color, boolean dashed,
                                 double cellW, double cellH, int offX, int offY, CabinetType type, Workspace workspace,
                                 String startLabel, String endLabel) {
        int minCell = (int) Math.round(Math.min(cellW, cellH));
        float strokeWidth = (float) Math.max(0.8, Math.min(2.5, minCell * 0.08));
        g2.setStroke(dashed
                ? new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0, new float[]{6, 5}, 0)
                : new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g2.setColor(color);
        double arrowSize = Math.max(3.0, Math.min(minCell * 0.25, 9.0));
        boolean showArrowHeads = minCell >= 12;
        for (int i = 0; i < ids.size() - 1; i++) {
            java.awt.Point pa = linkAnchor(scr, ids.get(i), offX, offY, cellW, cellH, type, workspace);
            java.awt.Point pb = linkAnchor(scr, ids.get(i + 1), offX, offY, cellW, cellH, type, workspace);
            if (pa == null || pb == null) {
                continue;
            }
            g2.drawLine(pa.x, pa.y, pb.x, pb.y);
            if (showArrowHeads) {
                drawArrowHead(g2, pa.x, pa.y, pb.x, pb.y, color, arrowSize);
            }
        }
        g2.setStroke(new BasicStroke(1f));

        if (!ids.isEmpty() && minCell >= 22) {
            if (startLabel != null && !startLabel.isEmpty()) {
                drawChainEndpointLabel(g2, scr, ids.get(0), color, type, cellW, cellH, offX, offY, startLabel);
            }
            if (ids.size() > 1 && endLabel != null && !endLabel.isEmpty()) {
                drawChainEndpointLabel(g2, scr, ids.get(ids.size() - 1), color, type, cellW, cellH, offX, offY, endLabel);
            }
        }
    }

    /** Один отрезок цепочки МЕЖДУ ДВУМЯ ЭКРАНАМИ в общем обзоре сцены (сигнальная
     *  цепочка может физически продолжаться с одного экрана на другой) — обычная
     *  {@link #drawChain} привязана к одному {@link Screen} и не может перейти
     *  границу, поэтому здесь обе точки уже готовые АБСОЛЮТНЫЕ пиксельные координаты
     *  (экраны в обзоре сцены рисуются каждый в своих локальных ячейках). Пунктир —
     *  визуально отличить переход между экранами от обычного отрезка внутри одного. */
    public static void drawCrossScreenSegment(Graphics2D g2, int ax, int ay, int bx, int by, Color color, int minCell) {
        float strokeWidth = (float) Math.max(0.8, Math.min(2.5, minCell * 0.08));
        g2.setColor(color);
        g2.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 0, new float[]{7, 5}, 0));
        g2.drawLine(ax, ay, bx, by);
        if (minCell >= 12) {
            double arrowSize = Math.max(3.0, Math.min(minCell * 0.25, 9.0));
            drawArrowHead(g2, ax, ay, bx, by, color, arrowSize);
        }
        g2.setStroke(new BasicStroke(1f));
    }

    /** Кружок с меткой порта/фазы на кабинете — начало/конец цепочки. Round (баг-репорт:
     *  "обозначение портов и фаз предлагаю сделать как на блок-схемах — кружок на
     *  практически весь блок") — раньше это была тонкая пилюля до 20px в углу ячейки,
     *  почти незаметная на крупной сетке; теперь полноценный круг, центрированный в самой
     *  ячейке кабинета и занимающий большую часть её меньшей стороны (как круглые
     *  бейджи портов на общей блок-схеме площадки). Текст обрезается по ширине круга
     *  (см. {@link #clipToWidth}) — при длинных подписях (например "C12·P8") на мелкой
     *  сетке лучше усечь, чем вылезти за пределы кружка. */
    static void drawChainEndpointLabel(Graphics2D g2, Screen scr, String cabId, Color color, CabinetType type,
                                                double cellW, double cellH, int offX, int offY, String label) {
        CabinetInstance cab = scr.cabinetById(cabId);
        int cx;
        int cy;
        if (cab != null) {
            cx = cabX(cab, type, cellW, offX) + (int) Math.round(cellW / 2);
            cy = cabY(cab, type, cellH, offY) + (int) Math.round(cellH / 2);
        } else {
            // звено-карта/блок (трек D): кружок на точке звена, а не на ячейке
            java.awt.Point p = linkAnchor(scr, cabId, offX, offY, cellW, cellH, type, null);
            if (p == null) {
                return;
            }
            cx = p.x;
            cy = p.y;
        }
        int d = Math.max(16, (int) Math.round(Math.min(cellW, cellH) * 0.5));
        Font f = g2.getFont().deriveFont(Font.BOLD, Math.max(9f, d * 0.24f));
        g2.setFont(f);
        java.awt.FontMetrics fm = g2.getFontMetrics();
        String clipped = clipToWidth(g2, label, (int) Math.round(d * 0.8));
        int textW = fm.stringWidth(clipped);
        g2.setColor(color);
        g2.fillOval(cx - d / 2, cy - d / 2, d, d);
        g2.setColor(Color.BLACK);
        g2.setStroke(new BasicStroke(Math.max(1f, d * 0.03f)));
        g2.drawOval(cx - d / 2, cy - d / 2, d, d);
        g2.drawString(clipped, cx - textW / 2, cy + fm.getAscent() / 2 - 1);
    }

    /** Метка формы кабинета (треугольная/угловая/круглая) в углу ячейки — сама сетка
     *  остаётся прямоугольной, метка лишь сигнализирует физическую форму кабинета. */
    static void drawShapeMarker(Graphics2D g2, int x, int y, int w, int h, CabinetShape shape) {
        Color prev = g2.getColor();
        g2.setColor(Palette.ACCENT);
        int s = Math.max(8, Math.min(w, h) / 3);
        int mx = x + w - s - 3;
        int my = y + h - s - 3;
        switch (shape) {
            case TRIANGLE:
                g2.fillPolygon(new int[]{mx, mx + s, mx}, new int[]{my, my + s, my + s}, 3);
                break;
            case CORNER:
                g2.fillPolygon(new int[]{mx, mx + s, mx + s, mx + s / 2, mx + s / 2, mx},
                        new int[]{my, my, my + s, my + s, my + s / 2, my + s / 2}, 6);
                break;
            case ROUND:
                g2.fillOval(mx, my, s, s);
                break;
            default:
                break;
        }
        g2.setColor(prev);
    }

    /** Заполняет ячейку кабинета РЕАЛЬНОЙ физической формой (Task #91/v1.5) вместо
     *  всегда прямоугольника с декоративной меткой в углу: RECTANGLE — вся ячейка
     *  (уже вычисляется пропорционально физическим width/height, см. cellSize —
     *  прямоугольный кабинет и так рисуется с его настоящим соотношением сторон);
     *  TRIANGLE — настоящий прямоугольный треугольник (см. {@link #trianglePolygon});
     *  ROUND — вписанный эллипс. CORNER без изменений — форма "вырезанного угла" не
     *  уточнена пользователем, остаётся только декоративной меткой (см. ShapeEditorPanel/
     *  drawShapeMarker), полигон для неё не строится. null — как RECTANGLE (тип/форма
     *  неизвестны). */
    static void fillCabinetShape(Graphics2D g2, int x, int y, int w, int h, CabinetShape shape, double rotationDeg) {
        if (shape == CabinetShape.TRIANGLE) {
            g2.fillPolygon(trianglePolygon(x, y, w, h, rotationDeg));
        } else if (shape == CabinetShape.ROUND) {
            g2.fillOval(x, y, w, h);
        } else {
            g2.fillRect(x, y, w, h);
        }
    }

    /** Контур ячейки кабинета той же формой, что и {@link #fillCabinetShape}. */
    static void outlineCabinetShape(Graphics2D g2, int x, int y, int w, int h, CabinetShape shape, double rotationDeg) {
        if (shape == CabinetShape.TRIANGLE) {
            g2.drawPolygon(trianglePolygon(x, y, w, h, rotationDeg));
        } else if (shape == CabinetShape.ROUND) {
            g2.drawOval(x, y, w, h);
        } else {
            g2.drawRect(x, y, w, h);
        }
    }

    /** {@link java.awt.Shape} той же формы — для обрезки (clip) содержимого ячейки
     *  (например, подписи), чтобы оно не попадало в НЕзакрашенную часть ячейки у
     *  непрямоугольных форм (см. использование в paintWiringDiagram). */
    static java.awt.Shape cabinetShapeOutline(int x, int y, int w, int h, CabinetShape shape,
                                                        double rotationDeg) {
        if (shape == CabinetShape.TRIANGLE) {
            return trianglePolygon(x, y, w, h, rotationDeg);
        } else if (shape == CabinetShape.ROUND) {
            return new java.awt.geom.Ellipse2D.Float(x, y, w, h);
        } else {
            return new java.awt.Rectangle(x, y, w, h);
        }
    }

    /** Прямоугольный треугольник, вписанный в ячейку (x,y,w,h) — прямой угол стоит
     *  в одном из 4 углов ячейки по rotationDeg (см. CabinetType.getRotationDeg):
     *  0° — левый нижний, далее по часовой стрелке (90° — левый верхний, 180° —
     *  правый верхний, 270° — правый нижний). Угол округляется до ближайших 90° —
     *  физическая ориентация треугольного LED-кабинета в реальной инсталляции
     *  осмысленна только с шагом в четверть оборота (иное означало бы кабинет,
     *  висящий не по одной из 4 сторон своей ячейки). Вершины треугольника — это
     *  всегда 3 ИЗ 4 УГЛОВ САМОЙ ЯЧЕЙКИ (не геометрический поворот полигона), что
     *  сохраняет соотношение сторон ячейки даже для непрямоугольного (например,
     *  портретного) кабинета — геометрический поворот полигона на 90° исказил бы
     *  форму, поменяв местами эффективные ширину/высоту. */
    public static java.awt.Polygon trianglePolygon(int x, int y, int w, int h, double rotationDeg) {
        int quadrant = Math.floorMod(Math.round(rotationDeg / 90.0), 4);
        int[] xs;
        int[] ys;
        switch (quadrant) {
            case 1 -> { // 90°: прямой угол — левый верхний (омитим правый нижний)
                xs = new int[]{x, x + w, x};
                ys = new int[]{y + h, y, y};
            }
            case 2 -> { // 180°: прямой угол — правый верхний (омитим левый нижний)
                xs = new int[]{x, x + w, x + w};
                ys = new int[]{y, y, y + h};
            }
            case 3 -> { // 270°: прямой угол — правый нижний (омитим левый верхний)
                xs = new int[]{x + w, x, x + w};
                ys = new int[]{y, y + h, y + h};
            }
            default -> { // 0°: прямой угол — левый нижний (омитим правый верхний)
                xs = new int[]{x, x + w, x};
                ys = new int[]{y, y + h, y + h};
            }
        }
        return new java.awt.Polygon(xs, ys, 3);
    }

    /** Треугольная стрелка на середине отрезка a->b, указывающая направление цепочки. */
    private static void drawArrowHead(Graphics2D g2, int ax, int ay, int bx, int by, Color color, double size) {
        double dx = bx - ax;
        double dy = by - ay;
        double len = Math.hypot(dx, dy);
        if (len < 1) {
            return;
        }
        double ux = dx / len;
        double uy = dy / len;
        double midX = (ax + bx) / 2.0;
        double midY = (ay + by) / 2.0;
        double tipX = midX + ux * size * 0.6;
        double tipY = midY + uy * size * 0.6;
        double backX = midX - ux * size * 0.6;
        double backY = midY - uy * size * 0.6;
        double leftX = backX - uy * size * 0.55;
        double leftY = backY + ux * size * 0.55;
        double rightX = backX + uy * size * 0.55;
        double rightY = backY - ux * size * 0.55;

        int[] xs = {(int) Math.round(tipX), (int) Math.round(leftX), (int) Math.round(rightX)};
        int[] ys = {(int) Math.round(tipY), (int) Math.round(leftY), (int) Math.round(rightY)};
        Color prev = g2.getColor();
        g2.setColor(color);
        g2.fillPolygon(xs, ys, 3);
        g2.setColor(prev);
    }

    /** Рендерит схему экрана в изображение (с заголовком и характеристиками). */
    public static BufferedImage renderImage(Screen scr, CabinetType type, boolean power, int base) {
        return renderImage(scr, type, power, base, null, List.of(), List.of(), List.of(), false);
    }

    /** То же, но вес/мощность в заголовке учитывают переопределение типа кабинета по ячейкам.
     *  Цепочки хранятся на уровне сцены (Task #78) — вызывающая сторона передаёт сюда только те,
     *  что физически затрагивают ИМЕННО этот экран (например, {@code AppModel.powerChainsTouchingScreen}),
     *  т.к. изображение показывает один изолированный экран без контекста остальной сцены. */
    public static BufferedImage renderImage(Screen scr, CabinetType type, boolean power, int base,
                                             Workspace workspace, List<PowerChain> powerChains,
                                             List<SignalChain> signalChains) {
        return renderImage(scr, type, power, base, workspace, powerChains, signalChains, List.of(), false);
    }

    /** {@code powerUnitKw} — единица отображения мощности в заголовке/ячейках (см.
     *  {@code UserProfile#isPowerUnitKw}), см. javadoc {@link #paintScheme}'s перегрузка
     *  для того же параметра. */
    public static BufferedImage renderImage(Screen scr, CabinetType type, boolean power, int base,
                                             Workspace workspace, List<PowerChain> powerChains,
                                             List<SignalChain> signalChains, boolean powerUnitKw) {
        return renderImage(scr, type, power, base, workspace, powerChains, signalChains, List.of(), powerUnitKw);
    }

    /** {@code dpiScale} — множитель качества экспорта (см. {@code UserProfile#getDocExportDpi},
     *  1.0 = 72dpi = прежнее поведение) — весь рисунок (сетка, текст, линии) равномерно
     *  увеличивается через {@link Graphics2D#scale}, а не пересчётом внутренней геометрии,
     *  поэтому пропорции остаются ТЕМИ ЖЕ, что при 1.0, просто с бОльшим числом пикселей на
     *  тот же физический размер при печати (см. {@link #writeJpeg(BufferedImage, File, int)}
     *  — соответствующее DPI пишется в метаданные файла, иначе увеличенная картинка при
     *  печати просто вышла бы физически крупнее, а не резче). */
    public static BufferedImage renderImage(Screen scr, CabinetType type, boolean power, int base,
                                             Workspace workspace, List<PowerChain> powerChains,
                                             List<SignalChain> signalChains, boolean powerUnitKw, double dpiScale) {
        return renderImage(scr, type, power, base, workspace, powerChains, signalChains, List.of(), powerUnitKw,
                dpiScale);
    }

    /** {@code sceneControllers} — контроллеры ВСЕЙ сцены этого экрана (см. {@link
     *  #paintScheme}'s одноимённый параметр) — нужны, чтобы метки портов цепочек
     *  резолвились ТОЙ ЖЕ нумерацией, что и сайдбар прописи (см. баг-репорт у
     *  {@link #controllerForPort}). Пустой список — как раньше (сырой номер порта). */
    public static BufferedImage renderImage(Screen scr, CabinetType type, boolean power, int base,
                                             Workspace workspace, List<PowerChain> powerChains,
                                             List<SignalChain> signalChains,
                                             List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                             boolean powerUnitKw) {
        return renderImage(scr, type, power, base, workspace, powerChains, signalChains, sceneControllers,
                powerUnitKw, 1.0);
    }

    /** Полная сигнатура — см. javadoc у 8-параметрической перегрузки (sceneControllers)
     *  и у перегрузки с dpiScale выше. */
    public static BufferedImage renderImage(Screen scr, CabinetType type, boolean power, int base,
                                             Workspace workspace, List<PowerChain> powerChains,
                                             List<SignalChain> signalChains,
                                             List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                             boolean powerUnitKw, double dpiScale) {
        return renderImage(scr, type, power, base, workspace, powerChains, signalChains, sceneControllers, powerUnitKw, dpiScale, true);
    }

    static BufferedImage renderImage(Screen scr, CabinetType type, boolean power, int base,
                                     Workspace workspace, List<PowerChain> powerChains, List<SignalChain> signalChains,
                                     List<com.vjstb.ledscheme.model.ControllerInstance> sceneControllers,
                                     boolean powerUnitKw, double dpiScale, boolean includeLegend) {
        Dimension c = cellSize(type, base);
        int pad = 24;
        int gridW = scr.getCols() * c.width;
        int gridH = scr.getRows() * c.height;
        // Round (баг-репорт "перебор" — headerH=20% полной высоты на большой сетке разрослась
        // в аршинный шрифт, который вылезал за пределы картинки) -- вернулись к ФИКСИРОВАННОМУ
        // headerH, как до предыдущего раунда, просто вдвое больше (52 -> 104), не зависящему
        // от gridH. "Вариативность" — не в headerH, а в самом шрифте заголовка/подзаголовка
        // (см. ниже): стандартный размер — тоже ровно вдвое больше прежнего (16->32, 12->24),
        // но ужимается, если конкретное имя экрана в него не помещается по ширине.
        int headerH = 104;
        int w = gridW + pad * 2;
        int legendY = gridH + pad * 2 + headerH;
        var legend = includeLegend ? wiringLegend(gridW, power) : null;
        int h = legendY + (legend == null ? 0 : legend.height() + pad);

        BufferedImage img = new BufferedImage(Math.max(1, (int) Math.round(w * dpiScale)),
                Math.max(1, (int) Math.round(h * dpiScale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.scale(dpiScale, dpiScale);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        g2.setColor(Palette.BG);
        g2.fillRect(0, 0, w, h);

        // заголовок -- стандартный размер вдвое больше исходного (16/12 -> 32/24pt), но
        // ужимается (см. fitFontToWidth), если конкретный текст (длинное имя экрана/много
        // цепочек в подзаголовке) не помещается по ширине картинки — не обрезаем и не вылезаем
        // за кадр, а плавно уменьшаем шрифт под конкретный случай.
        ScreenStats stats = ScreenLogic.stats(scr, type, workspace);
        int availW = w - pad * 2;
        String title = UiText.get("exportDialogs", "scheme.title", scr.getName(),
                power ? UiText.get("exportDialogs", "scheme.power") : UiText.get("exportDialogs", "scheme.signal"));
        float titleSize = fitFontToWidth(g2, title, Font.BOLD, 32f, 16f, availW);
        g2.setColor(Palette.TEXT);
        g2.setFont(g2.getFont().deriveFont(Font.BOLD, titleSize));
        g2.drawString(title, pad, 48);
        double[] physicalMm = ScreenLogic.physicalSizeMm(scr, type, workspace);
        String sub = UiText.get("exportDialogs", "scheme.summary", scr.getCols(), scr.getRows(),
                String.valueOf(stats.resolutionWidthPx()), String.valueOf(stats.resolutionHeightPx()),
                trim(physicalMm[0]), trim(physicalMm[1]), UiKit.displayPower(stats.totalPowerW(), powerUnitKw),
                trim(stats.totalWeightKg()));
        float subSize = fitFontToWidth(g2, sub, Font.PLAIN, 24f, 11f, availW);
        g2.setColor(Palette.MUTED);
        g2.setFont(g2.getFont().deriveFont(Font.PLAIN, subSize));
        g2.drawString(sub, pad, 84);

        if (ExportRendering.isPrint()) {
            paintWiringDiagram(g2, scr, type, power, c.width, c.height, pad, pad + headerH, workspace,
                    powerChains, signalChains, sceneControllers, powerUnitKw);
        } else {
            paintScheme(g2, scr, type, power, c.width, c.height, pad, pad + headerH, workspace,
                    powerChains, signalChains, sceneControllers, powerUnitKw);
        }
        if (legend != null) legend.paint(g2, pad, legendY, Palette.TEXT);
        g2.dispose();
        return img;
    }

    private static DiagramLegend.Layout wiringLegend(int gridWidth, boolean power) {
        return DiagramLegend.layout(gridWidth, 14, ExportRendering.isPrint()
                ? List.of(UiText.get("exportDialogs", power ? "scheme.printPowerLegend" : "scheme.printSignalLegend"),
                        UiText.get("exportDialogs", "scheme.printDirectionLegend"))
                : List.of(DocumentText.get(power ? "legend.wiring.power" : "legend.wiring.signal")));
    }

    /** Natural export size including the key, used before allocating a bounded montage source. */
    public static Dimension wiringImageSize(Screen screen, CabinetType type, boolean power, int base) {
        return wiringImageSize(screen, type, power, base, true);
    }
    static Dimension wiringImageSize(Screen screen, CabinetType type, boolean power, int base, boolean includeLegend) {
        Dimension cell = cellSize(type, base);
        int gridWidth = screen.getCols() * cell.width;
        return new Dimension(gridWidth + 48,
                screen.getRows() * cell.height + 152 + (includeLegend ? wiringLegend(gridWidth, power).height() + 24 : 0));
    }

    /** Предел стороны картинки в формате JPEG (у ImageIO — 65500, с запасом от 65535). */
    static final int JPEG_MAX_DIMENSION = 65500;

    static BufferedImage downscale(BufferedImage src, double k) {
        int w = Math.max(1, Math.min(JPEG_MAX_DIMENSION, (int) Math.floor(src.getWidth() * k)));
        int h = Math.max(1, Math.min(JPEG_MAX_DIMENSION, (int) Math.floor(src.getHeight() * k)));
        BufferedImage dst = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return dst;
    }

    /** Сохраняет изображение в JPEG с высоким качеством и {@code dpi} в метаданных
     *  JFIF (иначе большинство просмотрщиков/принтеров считают файл 72dpi по
     *  умолчанию — см. {@link #renderImage(Screen, CabinetType, boolean, int, Workspace,
     *  List, List, boolean, double)} про парный параметр {@code dpiScale}: этот метод
     *  только подписывает уже отрисованные пиксели, размер картинки увеличивает ТОТ). */
    public static void writeJpeg(BufferedImage img, File file, int dpi) throws IOException {
        writeJpeg(img, file, dpi, 0.92f);
    }

    /** Как {@link #writeJpeg(BufferedImage, File, int)}, но с явным качеством сжатия
     *  0..1 (окно «Параметры экспорта», см. {@code SchemeImageWriter}). */
    public static void writeJpeg(BufferedImage img, File file, int dpi, float quality) throws IOException {
        // Баг-репорт: пакет документации на 300 DPI падал с «Maximum supported image
        // dimension is 65500 pixels» — это жёсткий предел самого формата JPEG (16 бит
        // на сторону), длинная общая схема/сцена при ×4.17 его перерастает. Ужимаем
        // такую картинку по месту и пропорционально снижаем DPI в метаданных — при
        // печати физический размер схемы остаётся тем же, теряется только плотность.
        int maxSide = Math.max(img.getWidth(), img.getHeight());
        if (maxSide > JPEG_MAX_DIMENSION) {
            double k = (double) JPEG_MAX_DIMENSION / maxSide;
            img = downscale(img, k);
            dpi = Math.max(1, (int) Math.floor(dpi * k));
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(file)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(ios);
            ImageTypeSpecifier typeSpecifier = ImageTypeSpecifier.createFromBufferedImageType(img.getType());
            IIOMetadata metadata = writer.getDefaultImageMetadata(typeSpecifier, param);
            setJfifDpi(metadata, dpi);
            writer.write(null, new IIOImage(img, null, metadata), param);
        } finally {
            writer.dispose();
        }
    }

    /** Отдельная картинка (PNG, см. {@code CurrentSchemeExporter#exportPng}) с той же
     *  таблицей "Экран/Main/Backup", что рисует авто-блок «Легенда портов» на холсте
     *  (см. {@code SchemaCanvasPanel#drawPortLegendContent}, {@link
     *  AppModel#signalPortLegendRows}) — но БЕЗ клипа по размеру блока (картинка ровно
     *  по размеру содержимого) и БЕЗ равного деления Main/Backup: тут место не
     *  ограничено, поэтому каждая колонка — по своему самому длинному значению, а не
     *  поровну между двумя, как в компактном блоке на холсте. {@code dpiScale} —
     *  тот же множитель качества, что у {@link #renderImage(Screen, CabinetType,
     *  boolean, int, Workspace, List, List, boolean, double)}. */
    public static BufferedImage renderPortLegendImage(String sceneName,
            List<AppModel.SignalPortLegendRow> rows, double dpiScale) {
        Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, 20);
        Font headerFont = new Font(Font.SANS_SERIF, Font.BOLD, 15);
        Font rowFont = new Font(Font.SANS_SERIF, Font.PLAIN, 15);

        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg = probe.createGraphics();
        pg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        String title = UiText.get("exportDialogs", "scheme.portLegend") + (sceneName != null && !sceneName.isEmpty() ? " — " + sceneName : "");
        pg.setFont(titleFont);
        int titleW = pg.getFontMetrics().stringWidth(title);
        int titleH = pg.getFontMetrics().getHeight();

        pg.setFont(headerFont);
        java.awt.FontMetrics headerFm = pg.getFontMetrics();
        int col1W = headerFm.stringWidth(UiText.get("exportDialogs", "scheme.screen"));
        int col2W = headerFm.stringWidth("Main");
        int col3W = headerFm.stringWidth("Backup");
        int headerH = headerFm.getHeight();

        pg.setFont(rowFont);
        java.awt.FontMetrics rowFm = pg.getFontMetrics();
        for (AppModel.SignalPortLegendRow row : rows) {
            col1W = Math.max(col1W, rowFm.stringWidth(row.screenName()));
            col2W = Math.max(col2W, rowFm.stringWidth(row.main()));
            col3W = Math.max(col3W, rowFm.stringWidth(row.backup()));
        }
        int rowH = rowFm.getHeight() + 10;
        pg.dispose();

        int pad = 24;
        int colGap = 32;
        col1W += 6;
        col2W += 6;
        col3W += 6;
        int tableW = col1W + colGap + col2W + colGap + col3W;
        int w = Math.max(titleW, tableW) + pad * 2;
        int col1X = pad;
        int col2X = col1X + col1W + colGap;
        int col3X = col2X + col2W + colGap;

        int titleY = pad + titleH - 6;
        int headerY = titleY + 24 + headerH;
        // первая строка — ниже линии под шапкой на высоту шрифта строки (раньше фиксированные 16 px от базовой линии
        // шапки: на крупном шрифте текст первой строки налезал на линию — отзыв 2026-10-24)
        int headerLineY = headerY + 6;
        int firstRowY = headerLineY + rowFm.getAscent() + 8;
        int h = rows.isEmpty() ? headerY + pad
                : firstRowY + (rows.size() - 1) * rowH + rowFm.getDescent() + pad;

        BufferedImage img = new BufferedImage(Math.max(1, (int) Math.round(w * dpiScale)),
                Math.max(1, (int) Math.round(h * dpiScale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.scale(dpiScale, dpiScale);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setColor(Palette.BG);
        g2.fillRect(0, 0, w, h);

        g2.setColor(Palette.TEXT);
        g2.setFont(titleFont);
        g2.drawString(title, pad, titleY);

        g2.setFont(headerFont);
        g2.drawString(UiText.get("exportDialogs", "scheme.screen"), col1X, headerY);
        g2.drawString("Main", col2X, headerY);
        g2.drawString("Backup", col3X, headerY);
        g2.setColor(new Color(0, 0, 0, 120));
        g2.drawLine(pad, headerLineY, w - pad, headerLineY);

        g2.setFont(rowFont);
        g2.setColor(Palette.TEXT);
        int y = firstRowY;
        for (AppModel.SignalPortLegendRow row : rows) {
            g2.drawString(row.screenName(), col1X, y);
            g2.drawString(row.main(), col2X, y);
            g2.drawString(row.backup(), col3X, y);
            y += rowH;
        }

        g2.dispose();
        return img;
    }

    /** Экраны сцены сверху — не декоративные прямоугольники, а тот же вид отдельными
     *  кабинетами, что и в детальном обзоре сцены ({@code SceneCanvasPanel}, режим
     *  «Кабинеты по отдельности», см. {@link #paintScheme}) — риггеру нужно видеть
     *  форму сборки (вырезы, треугольные угловые кабинеты и т.п.), а не голый
     *  силуэт (баг-репорт: "должны рисоваться не прямоугольники, а вид как при
     *  включенных кабинеты по отдельности"). Раскладка экранов на картинке — их
     *  РЕАЛЬНЫЕ X/Y из окна «Настройка» (один общий масштаб на всю площадку, как в
     *  {@code SceneCanvasPanel.boundsMm}/{@code scaleFor}), а не список слева
     *  направо — баг-репорт: "раскладка экранов пусть соответствует той что в окне
     *  сетапа, не просто же так инженер их там расставляет". Внутри каждого экрана
     *  подписи "строка,столбец" на кабинетах НЕ рисуются (баг-репорт: "нумерацию
     *  кабинетов уберём") — в масштабе площадки целиком они всё равно нечитаемы и
     *  для сводной таблицы не нужны; номер экрана (чип в углу) — это ДРУГАЯ
     *  нумерация, по строкам таблицы, оставлена для сверки картинки с таблицей.
     *  Таблица ниже: №, экран, размеры, разрешение, вес, нагрузка, тип монтажа,
     *  примечания (баг-репорт: "нужно указывать названия экранов и примечания к
     *  ним, а также электрическую нагрузку") — примечания берутся из общего поля
     *  {@link Screen#getNotes()} (не из {@code riggingNotes}/{@code structureNotes},
     *  которые видны только при соответствующем типе монтажа — баг-репорт: "для
     *  экранов сейчас негде писать примечания"). По образцу {@link
     *  #renderPortLegendImage} (тот же приём измерения через "пробный" {@link
     *  Graphics2D}, шрифты/отступы/разделитель). Габариты/разрешение — по
     *  НОМИНАЛЬНОЙ сетке экрана, вес/нагрузка — по фактически стоящим (не скрытым)
     *  кабинетам (см. {@link ScreenLogic#stats}). */
    public static BufferedImage renderScreensOverviewImage(String sceneName, AppModel model,
            List<Screen> screens, double dpiScale) {
        return renderScreensOverviewImage(sceneName, model, screens, dpiScale, true, true);
    }

    /** {@code showLegend} — легенда типов кабинетов в правой панели; {@code showStats} — блок
     *  «Статистика сцены». Оба выключены — панели нет вовсе (запрос 2026-10-02: перед экспортом
     *  спрашиваем, что печатать). Окраска кабинетов по типам от легенды НЕ зависит: при двух и
     *  более типах на сцене она всегда есть (запрос 2026-10-02). */
    public static BufferedImage renderScreensOverviewImage(String sceneName, AppModel model,
            List<Screen> screens, double dpiScale, boolean showLegend, boolean showStats) {
        return renderScreensOverviewImage(sceneName, model, screens, dpiScale, showLegend, showStats, false, false);
    }

    /** {@code showTrusses} — фермы подвеса над экранами на подвесе, каждая цветом своего типа
     *  (профиля фермы); {@code showTrussLegend} — блок «Фермы» в правой панели: цвет, тип, число и
     *  суммарная длина (запрос 2026-10-05). Сегменты рисуются реальной длиной, как на холсте сцены
     *  ({@code SceneCanvasPanel#drawRiggingTruss}), со свесом {@link TrussCalc.Result#gridLeftOffsetMm()}. */
    public static BufferedImage renderScreensOverviewImage(String sceneName, AppModel model,
            List<Screen> screens, double dpiScale, boolean showLegend, boolean showStats,
            boolean showTrusses, boolean showTrussLegend) {
        record Row(String number, String name, String size, String resolution, String weight, String load,
                   String mount, String notes, double widthMm, double heightMm) {
        }
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < screens.size(); i++) {
            Screen s = screens.get(i);
            CabinetType type = model.typeOf(s);
            ScreenStats st = ScreenLogic.stats(s, type, model.getWorkspace());
            double[] physical = ScreenLogic.physicalSizeMm(s, type, model.getWorkspace());
            String notes = s.getNotes();
            rows.add(new Row(String.valueOf(i + 1),
                    s.getName() == null || s.getName().isEmpty() ? "—" : s.getName(),
                    UiText.get("exportDialogs", "scheme.size", trim(physical[0]), trim(physical[1])),
                    st.resolutionWidthPx() + "×" + st.resolutionHeightPx() + " px",
                    UiText.get("exportDialogs", "scheme.kg", trim(st.totalWeightKg())),
                    formatLoad(st.totalPowerW()),
                    s.getMountType().toString(),
                    notes == null || notes.isBlank() ? "—" : notes,
                    physical[0], physical[1]));
        }

        // Легенда типов кабинетов и статистика сцены (запрос 2026-10-01: «в экспорте экранов
        // тоже выделять цветами разные типы кабинетов и рисовать справа в углу легенду кабинетов»):
        // фактический тип каждого видимого кабинета (с переопределением по ячейке), число кабинетов
        // по типам и суммарные характеристики ПЕРЕДАННЫХ экранов (а не всей сцены — экспорт может
        // получить подмножество).
        java.util.LinkedHashMap<String, CabinetType> typesById = new java.util.LinkedHashMap<>();
        java.util.Map<String, Integer> countByTypeId = new java.util.HashMap<>();
        int totalCabinets = 0;
        double totalWeightKg = 0;
        double totalPowerW = 0;
        for (Screen s : screens) {
            CabinetType defaultType = model.typeOf(s);
            ScreenStats st = ScreenLogic.stats(s, defaultType, model.getWorkspace());
            totalCabinets += st.activeCabinetCount();
            totalWeightKg += st.totalWeightKg();
            totalPowerW += st.totalPowerW();
            for (CabinetInstance c : s.getCabinets()) {
                if (c.isHidden()) {
                    continue;
                }
                CabinetType eff = ScreenLogic.effectiveType(c, defaultType, model.getWorkspace());
                if (eff != null) {
                    typesById.putIfAbsent(eff.getId(), eff);
                    countByTypeId.merge(eff.getId(), 1, Integer::sum);
                }
            }
        }
        // Окрашиваем кабинеты по типу только когда типов больше одного: при единственном типе
        // заливка ничего не различает (и закрасила бы всю площадку одним цветом)
        boolean tintByType = typesById.size() >= 2;

        // Фермы подвеса экранов сцены: только с профилем и непустым каталогом длин (иначе нечего
        // рисовать — тот же критерий, что у холста сцены); тип фермы = профиль библиотеки
        record TrussDraw(int screenIndex, TrussCalc.Result calc, com.vjstb.ledscheme.model.TrussProfile profile) {
        }
        List<TrussDraw> trusses = new ArrayList<>();
        if (showTrusses || showTrussLegend) {
            for (int i = 0; i < screens.size(); i++) {
                Screen s = screens.get(i);
                CabinetType defaultType = model.typeOf(s);
                if (s.getMountType() != com.vjstb.ledscheme.model.ScreenMountType.RIGGED
                        || s.getRiggingTrussProfileId() == null || defaultType == null) {
                    continue;
                }
                TrussCalc.Result calc = TrussCalc.compute(s, defaultType, model.getWorkspace());
                com.vjstb.ledscheme.model.TrussProfile profile =
                        model.getWorkspace().trussProfileById(s.getRiggingTrussProfileId());
                if (calc.profileMissing() || calc.catalogEmpty() || calc.pieces() == null || profile == null) {
                    continue;
                }
                trusses.add(new TrussDraw(i, calc, profile));
            }
        }
        // тип фермы -> [число ферм, суммарная собранная длина, м]
        java.util.LinkedHashMap<String, double[]> trussTotals = new java.util.LinkedHashMap<>();
        java.util.Map<String, com.vjstb.ledscheme.model.TrussProfile> trussProfiles = new java.util.HashMap<>();
        for (TrussDraw td : trusses) {
            double[] tot = trussTotals.computeIfAbsent(td.profile().getId(), k -> new double[2]);
            tot[0]++;
            tot[1] += td.calc().totalKitLengthMm() / 1000.0;
            trussProfiles.putIfAbsent(td.profile().getId(), td.profile());
        }
        // Цвета типов ферм — из набора максимально различимых тонов, по порядку имён типов (а не
        // хэш id, у которого два типа легко получали близкие цвета): запрос 2026-10-05
        List<String> trussIdsByName = new ArrayList<>(trussTotals.keySet());
        trussIdsByName.sort(java.util.Comparator.comparing(
                (String id) -> String.valueOf(trussProfiles.get(id).getName()).toLowerCase(),
                java.util.Comparator.naturalOrder()).thenComparing(java.util.Comparator.naturalOrder()));
        java.util.Map<String, Color> trussColors = new java.util.HashMap<>();
        for (int i = 0; i < trussIdsByName.size(); i++) {
            trussColors.put(trussIdsByName.get(i), trussTypeColor(i));
        }
        boolean trussLegendOn = showTrussLegend && !trusses.isEmpty();
        boolean drawTrusses = showTrusses && !trusses.isEmpty();

        Font titleFont = new Font(Font.SANS_SERIF, Font.BOLD, 20);
        Font headerFont = new Font(Font.SANS_SERIF, Font.BOLD, 15);
        Font rowFont = new Font(Font.SANS_SERIF, Font.PLAIN, 15);
        Font screenNumberFont = new Font(Font.SANS_SERIF, Font.BOLD, 16);

        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        Graphics2D pg = probe.createGraphics();
        pg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        String title = UiText.get("exportDialogs", "scheme.screens") + (sceneName != null && !sceneName.isEmpty() ? " — " + sceneName : "");
        pg.setFont(titleFont);
        int titleW = pg.getFontMetrics().stringWidth(title);
        int titleH = pg.getFontMetrics().getHeight();

        pg.setFont(headerFont);
        java.awt.FontMetrics headerFm = pg.getFontMetrics();
        String[] headers = {
                "№", UiText.get("exportDialogs", "scheme.screen"),
                UiText.get("exportDialogs", "scheme.dimensions"),
                UiText.get("exportDialogs", "scheme.resolution"),
                UiText.get("exportDialogs", "scheme.weight"),
                UiText.get("exportDialogs", "scheme.load"),
                UiText.get("exportDialogs", "scheme.mount"),
                UiText.get("exportDialogs", "scheme.notes")
        };
        int[] colW = new int[headers.length];
        for (int i = 0; i < headers.length; i++) {
            colW[i] = headerFm.stringWidth(headers[i]);
        }
        int headerH = headerFm.getHeight();

        // "Примечания" — единственная колонка переменной, потенциально большой
        // длины (свободный текст) — ограничиваем её отдельным максимумом, а не
        // даём разрастись до ширины самой длинной записи, иначе одно длинное
        // примечание растягивало бы всю картинку на всю его длину.
        // Было 420: запрос 2026-10-01 — область примечаний вдвое уже, освободившееся место
        // отдано правой панели (легенда типов кабинетов + статистика сцены)
        int notesMaxW = 210;
        pg.setFont(rowFont);
        java.awt.FontMetrics rowFm = pg.getFontMetrics();
        for (Row r : rows) {
            colW[0] = Math.max(colW[0], rowFm.stringWidth(r.number()));
            colW[1] = Math.max(colW[1], rowFm.stringWidth(r.name()));
            colW[2] = Math.max(colW[2], rowFm.stringWidth(r.size()));
            colW[3] = Math.max(colW[3], rowFm.stringWidth(r.resolution()));
            colW[4] = Math.max(colW[4], rowFm.stringWidth(r.weight()));
            colW[5] = Math.max(colW[5], rowFm.stringWidth(r.load()));
            colW[6] = Math.max(colW[6], rowFm.stringWidth(r.mount()));
            for (String paragraph : r.notes().split("\\R", -1)) {
                colW[7] = Math.min(notesMaxW, Math.max(colW[7], rowFm.stringWidth(paragraph)));
            }
        }

        // Measure once and draw those same layouts. Keep explicit empty paragraphs and split
        // unbroken words; a long note grows vertically instead of losing its last characters.
        List<List<OverviewNoteLine>> noteLines = new ArrayList<>();
        int rowAscent = rowFm.getAscent(), rowDescent = rowFm.getDescent();
        int noteLineH = rowFm.getHeight();
        for (Row r : rows) {
            var lines = layoutOverviewNotes(r.notes(), rowFont, pg.getFontRenderContext(), colW[7]);
            noteLines.add(lines);
            for (var line : lines) {
                if (line.layout() == null) continue;
                rowAscent = Math.max(rowAscent, (int) Math.ceil(line.layout().getAscent()));
                rowDescent = Math.max(rowDescent, (int) Math.ceil(line.layout().getDescent()));
                noteLineH = Math.max(noteLineH, (int) Math.ceil(line.layout().getAscent()
                        + line.layout().getDescent() + line.layout().getLeading()));
            }
        }
        noteLineH = Math.max(noteLineH, rowAscent + rowDescent);
        int rowH = noteLineH + 10;
        int[] rowHeights = new int[rows.size()];
        int tableRowsH = 0;
        for (int i = 0; i < rows.size(); i++) {
            rowHeights[i] = noteLines.get(i).size() * noteLineH + 10;
            tableRowsH += rowHeights[i];
        }

        // Правая панель: «Типы кабинетов» (цветной квадратик + имя + число) и «Статистика сцены».
        // Шрифт строк — тот же rowFont, что у таблицы («соответствующая высота шрифта»).
        int panelPad = 14;
        int swatchSize = 14;
        int swatchGap = 8;
        boolean hasPanel = !screens.isEmpty() && (showLegend || showStats || trussLegendOn);
        List<String> typeLines = new ArrayList<>();
        List<String> statLines = new ArrayList<>();
        List<String> trussLines = new ArrayList<>();
        int panelW = 0;
        if (hasPanel) {
            if (showLegend) {
                for (CabinetType t : typesById.values()) {
                    String name = t.getName() == null || t.getName().isBlank() ? UiText.get("exportDialogs", "scheme.unnamed") : t.getName();
                    typeLines.add(UiText.get("exportDialogs", "scheme.typeCount", name, countByTypeId.getOrDefault(t.getId(), 0)));
                }
            }
            if (trussLegendOn) {
                for (var te : trussTotals.entrySet()) {
                    String name = trussProfiles.get(te.getKey()).getName();
                    trussLines.add(UiText.get("exportDialogs", "scheme.trussCount",
                            name == null || name.isBlank() ? UiText.get("exportDialogs", "scheme.unnamed") : name,
                            (int) te.getValue()[0], trim(te.getValue()[1])));
                }
            }
            if (showStats) {
                statLines.add(UiText.get("exportDialogs", "stats.screens", screens.size()));
                statLines.add(UiText.get("exportDialogs", "stats.cabinets", totalCabinets));
                statLines.add(UiText.get("exportDialogs", "stats.weight", trim(totalWeightKg)));
                statLines.add(UiText.get("exportDialogs", "stats.load", formatLoad(totalPowerW)));
            }
            int content = 0;
            if (showStats) {
                content = Math.max(content, headerFm.stringWidth(UiText.get("exportDialogs", "scheme.sceneStats")));
            }
            if (showLegend) {
                content = Math.max(content, headerFm.stringWidth(UiText.get("exportDialogs", "scheme.cabinetTypes")));
            }
            if (trussLegendOn) {
                content = Math.max(content, headerFm.stringWidth(UiText.get("exportDialogs", "scheme.trusses")));
            }
            for (String l : trussLines) {
                content = Math.max(content, swatchSize + swatchGap + rowFm.stringWidth(l));
            }
            for (String l : typeLines) {
                content = Math.max(content, swatchSize + swatchGap + rowFm.stringWidth(l));
            }
            for (String l : statLines) {
                content = Math.max(content, rowFm.stringWidth(l));
            }
            panelW = Math.min(460, Math.max(220, content + panelPad * 2));
        }
        int typeTextMaxW = panelW - panelPad * 2 - swatchSize - swatchGap;
        int panelH = 0;
        if (hasPanel) {
            panelH = panelPad * 2;
            int sections = 0;
            if (showLegend) {
                panelH += headerH + 6 + typeLines.size() * rowH;
                sections++;
            }
            if (trussLegendOn) {
                panelH += headerH + 6 + trussLines.size() * rowH;
                sections++;
            }
            if (showStats) {
                panelH += headerH + 6 + statLines.size() * rowH;
                sections++;
            }
            panelH += 12 * Math.max(0, sections - 1);
        }
        pg.dispose();

        int pad = 24;
        int colGap = 28;
        int[] colX = new int[headers.length];
        colX[0] = pad;
        for (int i = 0; i < headers.length; i++) {
            colW[i] += 6;
            if (i > 0) {
                colX[i] = colX[i - 1] + colW[i - 1] + colGap;
            }
        }
        int tableW = colX[headers.length - 1] + colW[headers.length - 1];

        // Раскладка экранов — их РЕАЛЬНЫЕ X/Y (см. javadoc метода), один общий
        // масштаб на всю площадку (как SceneCanvasPanel.boundsMm/scaleFor), а не
        // независимый масштаб на каждый экран — иначе относительное расположение
        // и размеры экранов друг относительно друга исказились бы. planMaxW/H —
        // целевой размер этой области картинки (масштаб подбирается вписыванием
        // общего бокса экранов в эти пределы), нижняя/верхняя граница масштаба —
        // подстраховка от вырожденных случаев (один кабинет или экраны, разнесённые
        // на десятки метров).
        int planMaxW = 900;
        int planMaxH = 480;
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        double[][] ext = new double[screens.size()][];
        for (int i = 0; i < screens.size(); i++) {
            Screen s = screens.get(i);
            CabinetType type = model.typeOf(s);
            double[] e = type != null ? ScreenLogic.cabinetExtentMm(s, type, model.getWorkspace())
                    : new double[]{0, 0, 100, 100};
            ext[i] = e;
            minX = Math.min(minX, s.getPosXMm() + e[0]);
            minY = Math.min(minY, s.getPosYMm() + e[1]);
            maxX = Math.max(maxX, s.getPosXMm() + e[2]);
            maxY = Math.max(maxY, s.getPosYMm() + e[3]);
        }
        if (drawTrusses) {
            for (TrussDraw td : trusses) {
                Screen s = screens.get(td.screenIndex());
                double startMm = s.getPosXMm() - td.calc().gridLeftOffsetMm();
                minX = Math.min(minX, startMm);
                maxX = Math.max(maxX, startMm + td.calc().totalKitLengthMm());
            }
        }
        boolean hasScreens = !rows.isEmpty();
        double boundW = hasScreens ? Math.max(1, maxX - minX) : 1;
        double boundH = hasScreens ? Math.max(1, maxY - minY) : 1;
        double scale = hasScreens
                ? Math.max(0.02, Math.min(3.0, Math.min(planMaxW / boundW, planMaxH / boundH))) : 1;
        int planPxW = hasScreens ? Math.max(40, (int) Math.round(boundW * scale)) : 0;
        int planPxH = hasScreens ? Math.max(40, (int) Math.round(boundH * scale)) : 0;

        int panelGap = 28;
        int leftW = Math.max(titleW, Math.max(tableW, planPxW));
        int w = leftW + (hasPanel ? panelGap + panelW : 0) + pad * 2;
        int titleY = pad + titleH - 6;
        // над самым верхним экраном нужна полоса под ферму (она рисуется над верхним краем экрана)
        int trussBand = drawTrusses ? TRUSS_BAND_H + TRUSS_BAND_GAP + 4 : 0;
        int screensY = titleY + 24 + trussBand;
        int tableTop = rows.isEmpty() ? screensY : screensY + planPxH + 40;
        int headerY = tableTop + headerH;
        // первая строка — ниже линии под шапкой на высоту шрифта строки (раньше фиксированные 16 px от базовой линии
        // шапки: на крупном шрифте текст первой строки налезал на линию — отзыв 2026-10-24)
        int headerLineY = headerY + 6;
        int firstRowY = headerLineY + rowAscent + 8;
        int h = rows.isEmpty() ? headerY + pad
                : firstRowY + tableRowsH - rowH + rowDescent + pad;
        if (hasPanel) {
            h = Math.max(h, pad + panelH + pad);
        }

        BufferedImage img = new BufferedImage(Math.max(1, (int) Math.round(w * dpiScale)),
                Math.max(1, (int) Math.round(h * dpiScale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.scale(dpiScale, dpiScale);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setColor(Palette.BG);
        g2.fillRect(0, 0, w, h);

        g2.setColor(Palette.TEXT);
        g2.setFont(titleFont);
        g2.drawString(title, pad, titleY);

        for (int i = 0; i < screens.size(); i++) {
            Screen scr = screens.get(i);
            CabinetType type = model.typeOf(scr);
            double[] e = ext[i];
            int sx = pad + (int) Math.round((scr.getPosXMm() + e[0] - minX) * scale);
            int sy = screensY + (int) Math.round((scr.getPosYMm() + e[1] - minY) * scale);
            int sw = Math.max(2, (int) Math.round((e[2] - e[0]) * scale));
            int sh = Math.max(2, (int) Math.round((e[3] - e[1]) * scale));
            if (type != null) {
                int cellW = Math.max(1, (int) Math.round(type.getWidthMm() * scale));
                int cellH = Math.max(1, (int) Math.round(type.getHeightMm() * scale));
                int gx = pad + (int) Math.round((scr.getPosXMm() - minX) * scale);
                int gy = screensY + (int) Math.round((scr.getPosYMm() - minY) * scale);
                // +1 px справа/снизу: контур крайних кабинетов рисуется по x+w/y+h
                // включительно, и раньше его «дорисовывала» общая рамка экрана.
                Graphics2D clipped = (Graphics2D) g2.create();
                // Отсечение — не меньше НОМИНАЛЬНОЙ сетки в пикселях: высота/ширина ячейки округляется до
                // целого, и у широкого экрана (много рядов) сетка из rows × cellH px выходила за округлённый
                // габарит экрана на 1-2 px — нижняя/правая линия рамки обрезалась (баг-репорт 2026-10-02,
                // экран 10 «Upper Front»).
                clipped.clipRect(sx, sy, Math.max(sw, scr.getCols() * cellW) + 2,
                        Math.max(sh, scr.getRows() * cellH) + 2);
                // базовая заливка кабинетов (только существующие ячейки — у экранов с вырезами пустоты не
                // закрашиваются): тёмная в печатном экспорте, иначе цвет фона (как раньше)
                for (CabinetInstance cab : scr.getCabinets()) {
                    if (cab.isHidden()) {
                        continue;
                    }
                    java.awt.Rectangle r = cabinetScreenRect(cab, type, cellW, cellH, gx, gy, model.getWorkspace());
                    clipped.setColor(Palette.CELL_BG);
                    CabinetType fillType = ScreenLogic.effectiveType(cab, type, model.getWorkspace());
                    fillCabinetShape(clipped, r.x, r.y, r.width, r.height,
                            cab.getShapeOverride() != null ? cab.getShapeOverride() : fillType.getShape(), effectiveRotationDeg(cab, fillType));
                }
                if (tintByType) {
                    // заливка цветом типа ПОД линиями сетки (тот же стабильный цвет по id типа,
                    // что и у переопределений на холсте сцены — Palette.stableColorFor)
                    for (CabinetInstance cab : scr.getCabinets()) {
                        if (cab.isHidden()) {
                            continue;
                        }
                        CabinetType eff = ScreenLogic.effectiveType(cab, type, model.getWorkspace());
                        if (eff == null) {
                            continue;
                        }
                        Color base = Palette.stableColorFor(eff.getId());
                        clipped.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), TINT_ALPHA));
                        java.awt.Rectangle r = cabinetScreenRect(cab, type, cellW, cellH, gx, gy, model.getWorkspace());
                        CabinetType fillType = ScreenLogic.effectiveType(cab, type, model.getWorkspace());
                    fillCabinetShape(clipped, r.x, r.y, r.width, r.height,
                            cab.getShapeOverride() != null ? cab.getShapeOverride() : fillType.getShape(), effectiveRotationDeg(cab, fillType));
                    }
                }
                paintScheme(clipped, scr, type, false, cellW, cellH, gx, gy, model.getWorkspace(),
                        List.of(), List.of(), List.of(), false, false);
                clipped.dispose();
            }
            // Рамка-габарит экрана вокруг сетки НЕ рисуется (пожелание: «только сами
            // кабинеты») — у экранов с вырезами/треугольными кабинетами она изображала
            // прямоугольник, которого физически нет.
            g2.setColor(Palette.TEXT);
            g2.setFont(screenNumberFont);
            String number = rows.get(i).number();
            java.awt.FontMetrics numFm = g2.getFontMetrics();
            int chipW = numFm.stringWidth(number) + 10, chipH = numFm.getHeight() + 4;
            g2.setColor(new Color(0, 0, 0, 190));
            g2.fillRoundRect(sx + 3, sy + 3, chipW, chipH, 6, 6);
            g2.setColor(Color.WHITE);
            g2.drawString(number, sx + 8, sy + 3 + numFm.getAscent() + 1);
        }

        if (drawTrusses) {
            for (TrussDraw td : trusses) {
                Screen scr = screens.get(td.screenIndex());
                double[] e = ext[td.screenIndex()];
                int sy = screensY + (int) Math.round((scr.getPosYMm() + e[1] - minY) * scale);
                double gridXMm = scr.getPosXMm() - minX;
                List<Double> segMm = new ArrayList<>();
                for (CableSpecCalc.Piece p : td.calc().pieces()) {
                    for (int k = 0; k < p.count(); k++) {
                        segMm.add(p.lengthM() * 1000.0);
                    }
                }
                segMm.sort(java.util.Comparator.reverseOrder());
                Color fill = trussColors.get(td.profile().getId());
                int topY = sy - TRUSS_BAND_GAP - TRUSS_BAND_H;
                double cursorMm = 0;
                for (double len : segMm) {
                    int px1 = pad + (int) Math.round((gridXMm + cursorMm - td.calc().gridLeftOffsetMm()) * scale);
                    int px2 = pad + (int) Math.round((gridXMm + cursorMm + len - td.calc().gridLeftOffsetMm()) * scale);
                    if (px2 > px1) {
                        g2.setColor(fill);
                        g2.fillRect(px1, topY, px2 - px1, TRUSS_BAND_H);
                        g2.setColor(new Color(0x20, 0x20, 0x20));
                        g2.setStroke(new java.awt.BasicStroke(1f));
                        g2.drawRect(px1, topY, px2 - px1, TRUSS_BAND_H);
                    }
                    cursorMm += len;
                }
            }
        }

        g2.setFont(headerFont);
        g2.setColor(Palette.TEXT);
        for (int i = 0; i < headers.length; i++) {
            g2.drawString(headers[i], colX[i], headerY);
        }
        g2.setColor(new Color(0, 0, 0, 120));
        g2.drawLine(pad, headerLineY, w - pad, headerLineY);

        g2.setFont(rowFont);
        g2.setColor(Palette.TEXT);
        int y = firstRowY;
        for (int row = 0; row < rows.size(); row++) {
            Row r = rows.get(row);
            g2.drawString(r.number(), colX[0], y);
            g2.drawString(r.name(), colX[1], y);
            g2.drawString(r.size(), colX[2], y);
            g2.drawString(r.resolution(), colX[3], y);
            g2.drawString(r.weight(), colX[4], y);
            g2.drawString(r.load(), colX[5], y);
            g2.drawString(r.mount(), colX[6], y);
            int noteY = y;
            for (var line : noteLines.get(row)) {
                if (line.layout() != null) line.layout().draw(g2, colX[7], noteY);
                noteY += noteLineH;
            }
            y += rowHeights[row];
        }

        if (hasPanel) {
            int px = w - pad - panelW;
            int py = pad;
            g2.setColor(new Color(255, 255, 255, 14));
            g2.fillRoundRect(px, py, panelW, panelH, 10, 10);
            g2.setColor(Palette.MUTED);
            g2.setStroke(new java.awt.BasicStroke(1f));
            g2.drawRoundRect(px, py, panelW, panelH, 10, 10);
            int ty = py + panelPad + headerH - 4;
            if (showLegend) {
                g2.setFont(headerFont);
                g2.setColor(Palette.TEXT);
                g2.drawString(UiText.get("exportDialogs", "scheme.cabinetTypes"), px + panelPad, ty);
                ty += 6 + rowH - 4;
                g2.setFont(rowFont);
                int ti = 0;
                for (CabinetType t : typesById.values()) {
                    int rowTop = ty - rowFm.getAscent();
                    if (tintByType) {
                        Color base = Palette.stableColorFor(t.getId());
                        g2.setColor(new Color(base.getRed(), base.getGreen(), base.getBlue(), 255));
                        g2.fillRect(px + panelPad, rowTop + 1, swatchSize, swatchSize);
                    } else {
                        g2.setColor(Palette.MUTED);
                        g2.drawRect(px + panelPad, rowTop + 1, swatchSize - 1, swatchSize - 1);
                    }
                    g2.setColor(Palette.TEXT);
                    g2.drawString(clipToWidth(g2, typeLines.get(ti), typeTextMaxW),
                            px + panelPad + swatchSize + swatchGap, ty);
                    ty += rowH;
                    ti++;
                }
                if (trussLegendOn || showStats) {
                    ty += 12;
                }
            }
            if (trussLegendOn) {
                g2.setFont(headerFont);
                g2.setColor(Palette.TEXT);
                g2.drawString(UiText.get("exportDialogs", "scheme.trusses"), px + panelPad, ty);
                ty += 6 + rowH - 4;
                g2.setFont(rowFont);
                int fi = 0;
                for (String profileId : trussTotals.keySet()) {
                    int rowTop = ty - rowFm.getAscent();
                    g2.setColor(trussColors.get(profileId));
                    g2.fillRect(px + panelPad, rowTop + 1, swatchSize, swatchSize);
                    g2.setColor(new Color(0x20, 0x20, 0x20));
                    g2.drawRect(px + panelPad, rowTop + 1, swatchSize - 1, swatchSize - 1);
                    g2.setColor(Palette.TEXT);
                    g2.drawString(clipToWidth(g2, trussLines.get(fi), typeTextMaxW),
                            px + panelPad + swatchSize + swatchGap, ty);
                    ty += rowH;
                    fi++;
                }
                if (showStats) {
                    ty += 12;
                }
            }
            if (showStats) {
                g2.setFont(headerFont);
                g2.setColor(Palette.TEXT);
                g2.drawString(UiText.get("exportDialogs", "scheme.sceneStats"), px + panelPad, ty);
                ty += 6 + rowH - 4;
                g2.setFont(rowFont);
                for (String l : statLines) {
                    g2.drawString(l, px + panelPad, ty);
                    ty += rowH;
                }
            }
        }

        g2.dispose();
        return img;
    }

    private record OverviewNoteLine(String text, java.awt.font.TextLayout layout) { }

    /** Paragraph boundaries (including blank lines) remain explicit; every character belongs
     *  to exactly one line. LineBreakMeasurer also fits tokens with no word boundary. */
    private static List<OverviewNoteLine> layoutOverviewNotes(String text, Font font,
            java.awt.font.FontRenderContext context, int width) {
        List<OverviewNoteLine> lines = new ArrayList<>();
        for (String paragraph : text.split("\\R", -1)) {
            if (paragraph.isEmpty()) {
                lines.add(new OverviewNoteLine("", null));
                continue;
            }
            var attributed = new java.text.AttributedString(paragraph);
            attributed.addAttribute(java.awt.font.TextAttribute.FONT, font);
            var measurer = new java.awt.font.LineBreakMeasurer(attributed.getIterator(), context);
            while (measurer.getPosition() < paragraph.length()) {
                int start = measurer.getPosition();
                var layout = measurer.nextLayout(Math.max(1, width));
                lines.add(new OverviewNoteLine(paragraph.substring(start, measurer.getPosition()), layout));
            }
        }
        return lines;
    }

    /** Непрозрачность заливки кабинета цветом его типа в экспорте таблицы экранов. */
    private static final int TINT_ALPHA = 150;
    /** Набор тонов типов ферм: красный, синий, оранжевый, зелёный, фиолетовый, голубой, жёлтый,
     *  розовый, коричневый, салатовый, бирюзовый, серо-голубой — максимально разведены по тону и яркости,
     *  хорошо читаются и на тёмном фоне, и рядом с серой сеткой кабинетов. */
    private static final int[] TRUSS_TYPE_COLORS = {
            0xE6194B, 0x3C76E8, 0xF58231, 0x3CB44B, 0x911EB4, 0x42D4F4,
            0xFFE119, 0xF032E6, 0x9A6324, 0xBFEF45, 0x469990, 0xA9B8D0};

    /** Цвет {@code index}-го (по порядку имён) типа фермы в экспорте экранов; после исчерпания набора
     *  цвета повторяются затемнёнными (больше 12 типов ферм на одной сцене — редкость). */
    public static Color trussTypeColor(int index) {
        Color base = new Color(TRUSS_TYPE_COLORS[index % TRUSS_TYPE_COLORS.length]);
        return index < TRUSS_TYPE_COLORS.length ? base : base.darker();
    }

    /** Высота полосы фермы над экраном и зазор до верхнего края экрана в экспорте таблицы экранов. */
    private static final int TRUSS_BAND_H = 9;
    private static final int TRUSS_BAND_GAP = 3;

    /** Электрическая нагрузка экрана для таблицы (см. {@link #renderScreensOverviewImage}) —
     *  в кВт с одним знаком после запятой при 1 кВт и больше (обычный диапазон для
     *  экрана из нескольких кабинетов), иначе в Вт целыми — единица подбирается по
     *  значению, а не по глобальной настройке юнита (у {@link SchemeRenderer} нет
     *  доступа к {@code SettingsManager}, как и у остального этого класса). */
    private static String formatLoad(double watts) {
        return watts >= 1000
                ? UiText.get("exportDialogs", "unit.kilowatts", String.format("%.1f", watts / 1000.0))
                : UiText.get("exportDialogs", "unit.watts", String.valueOf(Math.round(watts)));
    }

    /** Известный рецепт для javax.imageio (нет прямого API "setDpi") — JFIF-узел
     *  {@code app0JFIF} с {@code resUnits=1} (dots per inch) и Xdensity/Ydensity =
     *  DPI; {@code getDefaultImageMetadata} для JPEG отдаёт ПУСТОЕ дерево (без уже
     *  существующего app0JFIF), поэтому просто добавляем узел, не заменяем. */
    private static void setJfifDpi(IIOMetadata metadata, int dpi) throws IOException {
        String format = metadata.getNativeMetadataFormatName();
        IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree(format);
        // getDefaultImageMetadata для JPEG уже отдаёт ПОЛНОЕ дерево с
        // JPEGvariety/app0JFIF (resUnits=0 — "без единиц, только соотношение
        // сторон", Xdensity=Ydensity=1) — если добавить ВТОРОЙ app0JFIF рядом
        // вместо правки существующего, mergeTree молча съедает оба узла без
        // ошибки, но сам писатель JPEG использует ПЕРВЫЙ (дефолтный, resUnits=0)
        // при кодировании — записанный DPI тогда тихо игнорируется (проверено
        // побайтовым чтением метаданных обратно). Поэтому правим узел IN PLACE,
        // создаём новый только если его в дефолтном дереве вдруг не оказалось.
        org.w3c.dom.NodeList jfifNodes = root.getElementsByTagName("app0JFIF");
        IIOMetadataNode jfif;
        if (jfifNodes.getLength() > 0) {
            jfif = (IIOMetadataNode) jfifNodes.item(0);
        } else {
            jfif = new IIOMetadataNode("app0JFIF");
            jfif.setAttribute("majorVersion", "1");
            jfif.setAttribute("minorVersion", "2");
            jfif.setAttribute("thumbWidth", "0");
            jfif.setAttribute("thumbHeight", "0");
            org.w3c.dom.NodeList varietyNodes = root.getElementsByTagName("JPEGvariety");
            IIOMetadataNode variety;
            if (varietyNodes.getLength() > 0) {
                variety = (IIOMetadataNode) varietyNodes.item(0);
            } else {
                // Корень нативного формата JPEG ОБЯЗАН иметь ровно двух детей —
                // JPEGvariety и markerSequence (иначе mergeTree бросает
                // IIOInvalidTreeException "must be present").
                variety = new IIOMetadataNode("JPEGvariety");
                root.insertBefore(variety, root.getFirstChild());
            }
            variety.appendChild(jfif);
        }
        jfif.setAttribute("resUnits", "1");
        jfif.setAttribute("Xdensity", Integer.toString(dpi));
        jfif.setAttribute("Ydensity", Integer.toString(dpi));
        try {
            metadata.mergeTree(format, root);
        } catch (javax.imageio.metadata.IIOInvalidTreeException ex) {
            throw new IOException(UiText.get("stageOutput", "format.jpegMetadata"), ex);
        }
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format("%.1f", v);
    }
}
