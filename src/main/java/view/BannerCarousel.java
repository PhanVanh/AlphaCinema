package view;

import model.Row;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;
import static view.Ui.*;

final class BannerCarousel extends JPanel {
    private static final int HOLD_MS = 3000;
    private static final int SLIDE_MS = 360;
    private final List<BufferedImage> images = new ArrayList<>();
    private final Timer advance = new Timer(HOLD_MS,e -> slide(1));
    private final Timer animator = new Timer(16,e -> animate());
    private final JLabel position = label("",12,MUTED,false);
    private int current;
    private int destination;
    private int direction;
    private long started;
    private double progress;

    BannerCarousel(List<Row> banners) {
        super(new BorderLayout(0,5));
        setBackground(BG);
        for (Row banner : banners) {
            try {
                BufferedImage image = ImageIO.read(new ByteArrayInputStream(banner.image("image_data")));
                if (image != null) images.add(image);
            } catch (IOException ignored) {
                // A damaged upload should not hide the rest of the banners.
            }
        }
        advance.setRepeats(false);
        JPanel display = new JPanel() {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                if (images.isEmpty()) return;
                Graphics2D g = (Graphics2D)graphics.create();
                try {
                    int width = getWidth(), height = getHeight();
                    g.clip(new RoundRectangle2D.Double(0,0,width,height,22,22));
                    g.setColor(NAV);
                    g.fillRect(0,0,width,height);
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    int offset = (int)Math.round(width * progress) * direction;
                    paintBanner(g,images.get(current),-offset,width,height);
                    if (animator.isRunning()) {
                        paintBanner(g,images.get(destination),direction * width - offset,width,height);
                    }
                } finally { g.dispose(); }
            }
        };
        display.setOpaque(false);
        display.setPreferredSize(new Dimension(0,265));
        add(display,BorderLayout.CENTER);
        getAccessibleContext().setAccessibleName("Banner Alpha Cinema");
        if (images.size() > 1) {
            JPanel navigation = panel(new FlowLayout(FlowLayout.CENTER,8,0),BG);
            JButton previous = button("‹",false,this,() -> slide(-1));
            JButton next = button("›",false,this,() -> slide(1));
            previous.setToolTipText("Banner trước");
            next.setToolTipText("Banner tiếp theo");
            navigation.add(previous);
            navigation.add(position);
            navigation.add(next);
            add(navigation,BorderLayout.SOUTH);
            updatePosition();
        }
    }

    boolean hasImages() {
        return !images.isEmpty();
    }

    @Override public void addNotify() {
        super.addNotify();
        if (images.size() > 1) advance.restart();
    }

    @Override public void removeNotify() {
        advance.stop();
        animator.stop();
        progress = 0;
        super.removeNotify();
    }

    private static void paintBanner(Graphics2D g, BufferedImage image, int offset, int width, int height) {
        double scale = Math.min((double)width / image.getWidth(),(double)height / image.getHeight());
        int imageWidth = (int)Math.round(image.getWidth()*scale);
        int imageHeight = (int)Math.round(image.getHeight()*scale);
        g.drawImage(image,offset+(width-imageWidth)/2,(height-imageHeight)/2,imageWidth,imageHeight,null);
    }

    private void slide(int step) {
        if (images.size() < 2 || animator.isRunning()) return;
        advance.stop();
        direction = step;
        destination = Math.floorMod(current + step,images.size());
        started = System.nanoTime();
        animator.start();
    }

    private void animate() {
        double elapsed = (System.nanoTime() - started) / 1_000_000.0;
        if (elapsed >= SLIDE_MS) {
            animator.stop();
            current = destination;
            progress = 0;
            updatePosition();
            advance.restart();
        } else {
            double fraction = elapsed / SLIDE_MS;
            progress = fraction * fraction * (3 - 2 * fraction);
        }
        repaint();
    }

    private void updatePosition() {
        position.setText((current+1) + " / " + images.size());
    }
}