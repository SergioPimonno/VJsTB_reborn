package com.vjstb.ledscheme.devicemanager;

import java.awt.*;
import java.awt.image.BufferedImage;
import javax.swing.JPanel;

/** Displays the existing host canvas raster, fitting the available panel.
 * It has no project model, editing actions, network services or polling timer. */
final class NetworkPreviewPanel extends JPanel {
    private BufferedImage image;
    private String message = "Сетевой план пуст";
    private ManagerSession.State state;
    private java.util.function.BooleanSupplier current=()->true;
    void update(ManagerSession.State state,java.util.function.BooleanSupplier current){
        this.state=state;this.current=current;this.image=state.networkImage();this.message=state.networkError();repaint();
    }
    NetworkPreviewPanel() { getAccessibleContext().setAccessibleName("Сетевой план текущей сцены"); }
    void update(BufferedImage image, String message) {
        state=null;
        if (this.image == image && java.util.Objects.equals(this.message, message)) return;
        this.image = image; this.message = message; repaint();
    }
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics); var copy = (Graphics2D) graphics.create();
        try {
            if (image == null||!current.getAsBoolean()) {
                copy.setColor(getForeground()); String text = !current.getAsBoolean()?"Обновление схемы":message == null || message.isBlank() ? "Сетевой план пуст" : message;
                copy.drawString(text, 16, Math.max(28, getHeight() / 2)); return;
            }
            double scale = Math.min(1, Math.min((double) Math.max(1, getWidth() - 24) / image.getWidth(),
                    (double) Math.max(1, getHeight() - 24) / image.getHeight()));
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale)), height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            copy.drawImage(image, (getWidth() - width) / 2, (getHeight() - height) / 2, width, height, null);
            if(state!=null){
                var devices=ManagerData.devices(state.telemetry());long elapsed=java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(Math.max(0,System.nanoTime()-state.telemetryNanos()));
                for(var anchor:state.networkAnchors()){
                    var matching=state.resolution().rows().stream().filter(row->!row.ambiguous()&&row.source().sourceKind().equals(anchor.sourceKind())&&row.source().sourceId().equals(anchor.sourceId())).toList();
                    if(matching.size()!=1)continue;var binding=matching.getFirst().binding();
                    var device=binding==null?null:devices.stream().filter(d->d.id().equals(binding.deviceId())&&d.adapterId().equals(binding.adapterId())).findFirst().orElse(null);
                    var summary=NetworkState.summarize(device,elapsed);String label=binding==null?"Нет привязки":summary.label();
                    copy.setColor(summary.linkDown()?new Color(157,40,40):summary.backupActive()?new Color(113,64,151):
                            summary.coverage().equals("Актуальны")?new Color(31,89,145):summary.coverage().equals("Частичные данные")?new Color(126,84,21):new Color(84,91,101));
                    int ax=(int)((getWidth()-width)/2+anchor.x()*scale),ay=(int)((getHeight()-height)/2+anchor.y()*scale);
                    copy.drawRect(ax,ay,(int)(anchor.width()*scale),(int)(anchor.height()*scale));
                    var fm=copy.getFontMetrics();int w=fm.stringWidth(label)+12,h=fm.getHeight()+6;
                    ax=Math.max(4,Math.min(ax,getWidth()-w-4));ay=Math.max(h,ay);
                    copy.fillRoundRect(ax,ay-h,w,h,8,8);copy.setColor(Color.WHITE);copy.drawString(label,ax+6,ay-h+fm.getAscent()+3);
                }
            }
        } finally { copy.dispose(); }
    }
}
