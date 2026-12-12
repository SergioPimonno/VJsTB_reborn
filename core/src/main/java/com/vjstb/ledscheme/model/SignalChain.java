package com.vjstb.ledscheme.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Цепочка расключения сигнала (данные): упорядоченный список кабинетов
 * (daisy chain), опционально привязана к порту контроллера.
 */
public class SignalChain {

    private String id = UUID.randomUUID().toString();
    private Integer portNumber;
    private boolean backup;
    /** Номер ДРУГОГО порта, который подхватывает сигнал, если этот порт откажет
     *  (например, резервный маршрут на другом контроллере/фидере). Задаётся на
     *  основной (не бэкап) цепочке порта; null — резервный порт не назначен. */
    private Integer backupPortNumber;
    /** Id ЗВЕНЬЕВ цепочки по порядку. Имя поля историческое: до модульных экранов звено всегда было кабинетом
     *  ({@link CabinetInstance#getId()}); теперь это id кабинета (обычный экран и обычные кабинеты смешанного
     *  экрана) ИЛИ id приёмной карты ({@link ReceiverCardInstance#getId()}) модульного экрана. UUID не
     *  пересекаются, поэтому формат файла не менялся. Развернуть звено в кабинеты/пиксели/центр можно только через
     *  {@code service.ChainUnits}; неизвестные id (карта удалена, проект пересохранён старым клиентом) отбрасываются
     *  при чтении ({@code ChainUnits#pruneUnknown}). */
    private List<String> cabinetInstanceIds = new ArrayList<>();
    /** Нагрузка (пикселей), при которой инженер подтвердил перегрузку порта кнопкой
     *  «Я знаю» (см. AppModel.acknowledgeSignalChainOverload) — null, если не
     *  подтверждалась. Как и у {@link PowerChain#getAcknowledgedOverloadWatts()} —
     *  подтверждение действует, пока текущая нагрузка не превысит это значение. */
    private Double acknowledgedOverloadPixels;
    /** Свой цвет цепочки (RGB), null — профильная палитра по физическому адресу
     *  контроллера/порта (без записи вычисленного цвета в проект). */
    private Integer color;
    private OpticalRoute.Port routedPort;
    private OpticalRoute.Port backupRoutedPort;
    public OpticalRoute.Port getRoutedPort() { return routedPort; }
    public void setRoutedPort(OpticalRoute.Port value) { routedPort = value; }
    public OpticalRoute.Port getBackupRoutedPort() { return backupRoutedPort; }
    public void setBackupRoutedPort(OpticalRoute.Port value) { backupRoutedPort = value; }

    public SignalChain() {
    }

    public SignalChain(Integer portNumber, boolean backup, List<String> cabinetInstanceIds) {
        this.portNumber = portNumber;
        this.backup = backup;
        this.cabinetInstanceIds = new ArrayList<>(cabinetInstanceIds);
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public Integer getPortNumber() {
        return portNumber;
    }

    public void setPortNumber(Integer portNumber) {
        this.portNumber = portNumber;
    }

    public boolean isBackup() {
        return backup;
    }

    public void setBackup(boolean backup) {
        this.backup = backup;
    }

    public Integer getBackupPortNumber() {
        return backupPortNumber;
    }

    public void setBackupPortNumber(Integer backupPortNumber) {
        this.backupPortNumber = backupPortNumber;
    }

    public List<String> getCabinetInstanceIds() {
        return cabinetInstanceIds;
    }

    public void setCabinetInstanceIds(List<String> cabinetInstanceIds) {
        this.cabinetInstanceIds = cabinetInstanceIds;
    }

    public Double getAcknowledgedOverloadPixels() {
        return acknowledgedOverloadPixels;
    }

    public void setAcknowledgedOverloadPixels(Double acknowledgedOverloadPixels) {
        this.acknowledgedOverloadPixels = acknowledgedOverloadPixels;
    }

    public Integer getColor() {
        return color;
    }

    public void setColor(Integer color) {
        this.color = color;
    }

    public SignalChain copy() {
        SignalChain c = new SignalChain();
        c.id = id;
        c.portNumber = portNumber;
        c.backup = backup;
        c.backupPortNumber = backupPortNumber;
        c.cabinetInstanceIds = new ArrayList<>(cabinetInstanceIds);
        c.acknowledgedOverloadPixels = acknowledgedOverloadPixels;
        c.color = color;
        c.routedPort = routedPort;
        c.backupRoutedPort = backupRoutedPort;
        return c;
    }
}
