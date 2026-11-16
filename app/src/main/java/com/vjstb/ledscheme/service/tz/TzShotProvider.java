package com.vjstb.ledscheme.service.tz;

import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Мост между ТЗ и 3D-сценой: рендер кадра сцены (ракурс, контент на экранах, момент таймлайна) для блока «Превью 3D-сцены».
 * Реализует панель этапа «3D-сцена» ({@code Scene3DStagePanel}) и регистрируется при создании; если модуль 3D выключен
 * или GL недоступен, провайдера нет и блок в документ не попадает (в окне редактора — пояснение).
 */
public interface TzShotProvider {

    /** Имена сохранённых ракурсов текущей раскладки 3D-сцены (для выпадающего списка редактора). */
    List<String> cameraNames();

    /**
     * Кадр сцены {@code widthPx × heightPx}. {@code cameraName} пустое — текущий ракурс окна; незнакомое имя — тоже
     * текущий. {@code content} — показывать контент слоёв на экранах (иначе маски). Вызывается с любого потока.
     *
     * @throws IllegalStateException GL недоступен или кадр не отрисовался
     */
    BufferedImage render(String cameraName, boolean content, double timeSec, int widthPx, int heightPx);

    /** Держатель единственного провайдера (в приложении одна панель 3D-сцены). */
    final class Registry {
        private static volatile TzShotProvider current;

        private Registry() {
        }

        public static void register(TzShotProvider p) {
            current = p;
        }

        /** Провайдер или {@code null}. */
        public static TzShotProvider current() {
            return current;
        }
    }
}
