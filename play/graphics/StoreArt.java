import java.awt.*;
import java.awt.font.TextAttribute;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;
import javax.imageio.ImageIO;

/**
 * Play store icon (512x512, 32-bit PNG) and feature graphics (1024x500, 24-bit PNG) for RCH.
 * From the repo root: java play/graphics/StoreArt.java play/listing
 * It writes en-US/images/{icon,featureGraphic}.png and sr/images/featureGraphic.png.
 */
public class StoreArt {
    static final Color BG = new Color(0x0B0D10), RUN = new Color(0x3BE08A), RIDE = new Color(0x3BA7FF),
        HIKE = new Color(0xFFB020), TEXT = new Color(0xE6E9EE), MUTED = new Color(0x9AA3AE);

    /** The launcher mark (ic_launcher_foreground.xml, 108x108 viewport): three rising rounded bars. */
    static Shape[] bars() {
        return new Shape[] {
            bar(34, 55), bar(49, 45), bar(64, 35),
        };
    }

    /** A bar 10 wide from (x, top) down to 73, with the top corners rounded (radius 3). */
    static Shape bar(double x, double top) {
        Path2D p = new Path2D.Double();
        p.moveTo(x, 73);
        p.lineTo(x, top + 3);
        p.quadTo(x, top, x + 3, top);
        p.lineTo(x + 7, top);
        p.quadTo(x + 10, top, x + 10, top + 3);
        p.lineTo(x + 10, 73);
        p.closePath();
        return p;
    }

    static void drawBars(Graphics2D g, AffineTransform t) {
        Color[] colors = {RUN, RIDE, HIKE};
        Shape[] b = bars();
        for (int i = 0; i < b.length; i++) {
            g.setColor(colors[i]);
            g.fill(t.createTransformedShape(b[i]));
        }
    }

    static Graphics2D quality(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    /** A loop route like the ones in the app: an ellipse with a little wobble, along a bearing. */
    static Path2D route(double cx, double cy, double a, double b, double angle) {
        Path2D p = new Path2D.Double();
        int n = 220;
        for (int i = 0; i <= n; i++) {
            double t = 2 * Math.PI * i / n;
            double w = 1 + 0.07 * Math.sin(5 * t + 0.8) + 0.035 * Math.sin(11 * t);
            double x = a * Math.cos(t) * w, y = b * Math.sin(t) * w;
            double rx = cx + x * Math.cos(angle) - y * Math.sin(angle);
            double ry = cy + x * Math.sin(angle) + y * Math.cos(angle);
            if (i == 0) p.moveTo(rx, ry); else p.lineTo(rx, ry);
        }
        return p;
    }

    static void featureGraphic(Font oswald, String tagline, String sub, File file) throws Exception {
        BufferedImage fg = new BufferedImage(1024, 500, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = quality(fg);
        g.setColor(BG);
        g.fillRect(0, 0, 1024, 500);

        // A faint street grid and a glowing route on the right, like a shared activity.
        g.setStroke(new BasicStroke(2f));
        g.setColor(new Color(255, 255, 255, 14));
        for (int i = -6; i < 16; i++) {
            g.draw(new Line2D.Double(560 + i * 60, 0, 460 + i * 60 + 260, 500));
            g.draw(new Line2D.Double(300, i * 48 + 70, 1024, i * 48 - 150));
        }
        // The grid fades out towards the text.
        g.setPaint(new GradientPaint(400, 0, BG, 700, 0, new Color(BG.getRGB() & 0xFFFFFF, true)));
        g.fillRect(0, 0, 700, 500);
        Path2D loop = route(790, 250, 190, 62, Math.toRadians(-24));
        for (int i = 4; i >= 1; i--) {
            g.setStroke(new BasicStroke(6f + i * 7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(new Color(RUN.getRed(), RUN.getGreen(), RUN.getBlue(), 12 + (4 - i) * 6));
            g.draw(loop);
        }
        g.setStroke(new BasicStroke(7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(RUN);
        g.draw(loop);
        // Start and finish dot.
        Point2D start = loop.getCurrentPoint();
        g.setColor(Color.WHITE);
        g.fill(new Ellipse2D.Double(start.getX() - 11, start.getY() - 11, 22, 22));
        g.setColor(RUN);
        g.fill(new Ellipse2D.Double(start.getX() - 7, start.getY() - 7, 14, 14));

        // Mark, name and tagline on the left (Play may cover the bottom corners, so keep them clear).
        AffineTransform t = new AffineTransform();
        t.translate(64, 96);
        t.scale(1.6, 1.6);
        t.translate(-34, -35);
        drawBars(g, t);
        g.setColor(TEXT);
        g.setFont(oswald.deriveFont(Font.BOLD, 72f));
        g.drawString("RCH", 158, 160);

        g.setFont(oswald.deriveFont(Font.BOLD, 64f));
        String[] lines = tagline.split("\n");
        int y = 268;
        for (String line : lines) {
            g.drawString(line, 64, y);
            y += 70;
        }
        g.setColor(MUTED);
        g.setFont(new Font("DejaVu Sans", Font.PLAIN, 26));
        g.drawString(sub, 66, y + 6);
        g.dispose();
        ImageIO.write(fg, "png", file);
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args[0]);
        File en = new File(root, "en-US/images"), sr = new File(root, "sr/images");
        en.mkdirs();
        sr.mkdirs();
        Font oswald = Font.createFont(Font.TRUETYPE_FONT, new File("app/src/main/res/font/oswald.ttf"))
            .deriveFont(Map.of(TextAttribute.TRACKING, 0.02));

        // Icon: the adaptive icon as the launcher shows it (the middle 72 of 108 units), full square; Play applies the mask.
        BufferedImage icon = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = quality(icon);
        g.setColor(BG);
        g.fillRect(0, 0, 512, 512);
        AffineTransform t = new AffineTransform();
        t.scale(512 / 72.0, 512 / 72.0);
        t.translate(-18, -18);
        drawBars(g, t);
        g.dispose();
        ImageIO.write(icon, "png", new File(en, "icon.png"));

        featureGraphic(oswald, "RUN. RIDE.\nHIKE.", "Stats, records and medals. Just for you.", new File(en, "featureGraphic.png"));
        featureGraphic(oswald, "TRČI. VOZI.\nPLANINARI.", "Statistika, rekordi i medalje. Samo za tebe.", new File(sr, "featureGraphic.png"));
    }
}
