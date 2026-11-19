package com.vjstb.ledscheme.service.content;

import com.vjstb.ledscheme.i18n.UiText;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import org.w3c.dom.Node;

/**
 * Анимированный GIF: кадры собираются целиком заранее (с учётом смещения кадра и метода утилизации — «не трогать»,
 * «очистить область», «вернуть предыдущее»), поэтому {@link #frame} просто выбирает готовый кадр по времени. Прозрачность
 * GIF сохраняется. Нулевая и слишком малая задержка кадра заменяется на 0,1 с — так делают браузеры.
 */
public final class GifContentSource implements ContentSource {

    private static final int MAX_FRAMES = 2000;
    private static final double DEFAULT_DELAY_SEC = 0.1;

    private final int width;
    private final int height;
    private final List<BufferedImage> frames = new ArrayList<>();
    /** Момент начала каждого кадра, секунды; последний элемент — полная длительность. */
    private final List<Double> starts = new ArrayList<>();

    public GifContentSource(File file) throws IOException {
        try (ImageInputStream in = ImageIO.createImageInputStream(file)) {
            ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
            reader.setInput(in, false);
            try {
                int n = Math.min(reader.getNumImages(true), MAX_FRAMES);
                IIOMetadata stream = reader.getStreamMetadata();
                int w = 0;
                int h = 0;
                if (stream != null) {
                    Node root = stream.getAsTree("javax_imageio_gif_stream_1.0");
                    Node lsd = child(root, "LogicalScreenDescriptor");
                    if (lsd != null) {
                        w = attrInt(lsd, "logicalScreenWidth", 0);
                        h = attrInt(lsd, "logicalScreenHeight", 0);
                    }
                }
                if (w <= 0 || h <= 0) {
                    BufferedImage first = reader.read(0);
                    w = first.getWidth();
                    h = first.getHeight();
                }
                width = w;
                height = h;
                BufferedImage canvas = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                double t = 0;
                for (int i = 0; i < n; i++) {
                    BufferedImage raw = reader.read(i);
                    IIOMetadata md = reader.getImageMetadata(i);
                    Node tree = md.getAsTree("javax_imageio_gif_image_1.0");
                    Node desc = child(tree, "ImageDescriptor");
                    int left = desc != null ? attrInt(desc, "imageLeftPosition", 0) : 0;
                    int top = desc != null ? attrInt(desc, "imageTopPosition", 0) : 0;
                    Node gce = child(tree, "GraphicControlExtension");
                    double delay = DEFAULT_DELAY_SEC;
                    String disposal = "none";
                    if (gce != null) {
                        int cs = attrInt(gce, "delayTime", 0);
                        delay = cs <= 1 ? DEFAULT_DELAY_SEC : cs / 100.0;
                        String d = attr(gce, "disposalMethod");
                        if (d != null) {
                            disposal = d;
                        }
                    }
                    BufferedImage before = "restoreToPrevious".equals(disposal) ? copy(canvas) : null;
                    Graphics2D g = canvas.createGraphics();
                    try {
                        g.drawImage(raw, left, top, null);
                    } finally {
                        g.dispose();
                    }
                    frames.add(copy(canvas));
                    starts.add(t);
                    t += delay;
                    if ("restoreToBackgroundColor".equals(disposal)) {
                        Graphics2D c = canvas.createGraphics();
                        try {
                            c.setComposite(AlphaComposite.Clear);
                            c.fillRect(left, top, raw.getWidth(), raw.getHeight());
                        } finally {
                            c.dispose();
                        }
                    } else if (before != null) {
                        canvas = before;
                    }
                }
                starts.add(t);
            } finally {
                reader.dispose();
            }
        }
        if (frames.isEmpty()) {
            throw new IOException(UiText.get("sceneMedia", "gif.empty"));
        }
    }

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage c = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = c.createGraphics();
        try {
            g.setComposite(AlphaComposite.Src);
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return c;
    }

    private static Node child(Node parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (name.equals(n.getNodeName())) {
                return n;
            }
        }
        return null;
    }

    private static String attr(Node n, String name) {
        Node a = n.getAttributes() != null ? n.getAttributes().getNamedItem(name) : null;
        return a != null ? a.getNodeValue() : null;
    }

    private static int attrInt(Node n, String name, int def) {
        String v = attr(n, name);
        try {
            return v != null ? Integer.parseInt(v) : def;
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public double durationSec() {
        return frames.size() > 1 ? starts.get(starts.size() - 1) : 0;
    }

    @Override
    public BufferedImage frame(double tSec, boolean loop) {
        double dur = durationSec();
        if (dur <= 0 || frames.size() == 1) {
            return frames.get(0);
        }
        double t = Math.max(0, tSec);
        if (loop) {
            t = t % dur;
        } else if (t >= dur) {
            return frames.get(frames.size() - 1);
        }
        int lo = 0;
        int hi = frames.size() - 1;
        while (lo < hi) { // последний кадр, начавшийся не позже t
            int mid = (lo + hi + 1) >>> 1;
            if (starts.get(mid) <= t) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return frames.get(lo);
    }
}
