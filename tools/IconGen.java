import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Draws the launcher icons and the store's icon and feature graphic, from code (no image editor, no library):
 * a zombie's hand rising in front of a dark city skyline under a blood-red moon.
 *
 * <pre>
 *   javac -d build/icongen tools/IconGen.java &amp;&amp; java -cp build/icongen IconGen      (from the repository root)
 * </pre>
 *
 * Writes, under res/: mipmap-{m,h,xh,xxh,xxxh}dpi/ic_launcher.png and ic_launcher_round.png (48 dp, for launchers
 * before Android 8), ic_launcher_fg.png, ic_launcher_bg.png and ic_launcher_mono.png (108 dp, the adaptive icon's layers from Android 8,
 * put together by mipmap-anydpi-v26/ic_launcher.xml), drawable-*dpi/splash_logo.png (the launch screen's logo); and
 * under store/: icon-512.png and feature-graphic-1024x500.png.
 *
 * Everything is drawn in the adaptive icon's 108-unit square: its middle 66 units are what every launcher's mask
 * keeps, so the hand stays inside them and the sky and the city fill the rest.
 */
public class IconGen {
    static final String[][] DENS = {{"mdpi", "1"}, {"hdpi", "1.5"}, {"xhdpi", "2"}, {"xxhdpi", "3"}, {"xxxhdpi", "4"}};

    public static void main(String[] a) throws Exception {
        for (String[] e : DENS) {
            float k = Float.parseFloat(e[1]);
            String dir = "res/mipmap-" + e[0];
            new File(dir).mkdirs();
            int legacy = Math.round(48 * k), layer = Math.round(108 * k);
            write(legacy(legacy, false), dir + "/ic_launcher.png");
            write(legacy(legacy, true), dir + "/ic_launcher_round.png");
            write(layer(layer, true, false), dir + "/ic_launcher_bg.png");
            write(layer(layer, false, true), dir + "/ic_launcher_fg.png");
            write(mono(layer), dir + "/ic_launcher_mono.png");
            String d2 = "res/drawable-" + e[0];
            new File(d2).mkdirs();
            write(legacy(Math.round(112 * k), true), d2 + "/splash_logo.png");
        }
        new File("store").mkdirs();
        write(full(512), "store/icon-512.png");
        write(feature(1024, 500), "store/feature-graphic-1024x500.png");
    }

    static void write(BufferedImage img, String path) throws Exception {
        ImageIO.write(img, "png", new File(path));
        System.out.println(path + " " + img.getWidth() + "x" + img.getHeight());
    }

    static Graphics2D g(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        return g;
    }

    /** One adaptive layer, s pixels for 108 units: the sky and city, the hand, or both. */
    static BufferedImage layer(int s, boolean back, boolean fore) {
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        g.scale(s / 108.0, s / 108.0);
        if (back) background(g);
        if (fore) hand(g);
        g.dispose();
        return img;
    }

    /**
     * The themed icon's layer (Android 13 and newer tint it to the wallpaper): the hand, its sleeve and the ground
     * as one white silhouette; only the alpha counts. The hand's soft shadow is left out.
     */
    static BufferedImage mono(int s) {
        BufferedImage img = layer(s, false, true);
        for (int y = 0; y < s; y++)
            for (int x = 0; x < s; x++) {
                int a = img.getRGB(x, y) >>> 24;
                a = Math.max(0, Math.min(255, (a - 110) * 255 / 145));
                img.setRGB(x, y, a << 24 | 0xFFFFFF);
            }
        return img;
    }

    /**
     * A 48 dp icon for launchers without adaptive icons: the middle 72 units of the 108 (what a launcher shows of
     * an adaptive icon), in a rounded square or a circle, with a thin dark rim so it holds on light wallpaper.
     */
    static BufferedImage legacy(int s, boolean round) {
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        float pad = s * 2f / 48f; // the 2 dp margin of Android's legacy icon grid
        float in = s - pad * 2;
        Shape shape = round ? new Ellipse2D.Float(pad, pad, in, in) : new RoundRectangle2D.Float(pad, pad, in, in, in * 0.3f, in * 0.3f);
        g.setColor(new Color(0, 0, 0, 70));
        g.fill(AffineTransform.getTranslateInstance(0, s / 96f).createTransformedShape(shape)); // a soft drop below
        g.setClip(shape);
        g.translate(pad, pad);
        g.scale(in / 72.0, in / 72.0);
        g.translate(-18, -18);
        background(g);
        hand(g);
        g.setClip(null);
        g.dispose();
        Graphics2D r = g(img);
        r.setColor(new Color(0, 0, 0, 120));
        r.setStroke(new BasicStroke(Math.max(1f, s / 96f)));
        r.draw(shape);
        r.dispose();
        return img;
    }

    /** The whole 108-unit picture in a square, edge to edge (the store's icon: the store rounds it itself). */
    static BufferedImage full(int s) {
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = g(img);
        g.scale(s / 84.0, s / 84.0);
        g.translate(-12, -12);
        background(g);
        hand(g);
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ the picture

    static final Color SKY_TOP = new Color(0x0B0F1E), SKY_LOW = new Color(0x4A0F14), MOON = new Color(0xD8322A),
            CITY = new Color(0x07090F), CITY_FAR = new Color(0x1A1420), WINDOW = new Color(0xFFC861);

    static void background(Graphics2D g) {
        g.setPaint(new GradientPaint(0, 0, SKY_TOP, 0, 84, SKY_LOW));
        g.fill(new Rectangle2D.Float(-1, -1, 110, 110));
        // the moon, with a glow
        g.setPaint(new RadialGradientPaint(new Point2D.Float(70, 34), 36, new float[]{0.4f, 1},
                new Color[]{new Color(0xD8, 0x32, 0x2A, 90), new Color(0xD8, 0x32, 0x2A, 0)}));
        g.fill(new Ellipse2D.Float(34, -2, 72, 72));
        g.setPaint(new RadialGradientPaint(new Point2D.Float(66, 30), 17, new float[]{0, 1}, new Color[]{new Color(0xF0583C), MOON}));
        g.fill(new Ellipse2D.Float(55, 19, 30, 30));
        g.setColor(new Color(0x9E1F1C));
        g.fill(new Ellipse2D.Float(62, 27, 6, 5));
        g.fill(new Ellipse2D.Float(73, 36, 4, 4));
        g.fill(new Ellipse2D.Float(68, 40, 3, 2.5f));
        // far towers, lit faintly by the moon
        g.setColor(CITY_FAR);
        float[][] far = {{14, 58, 7}, {22, 52, 6}, {30, 60, 8}, {41, 49, 7}, {52, 56, 6}, {60, 46, 8}, {70, 54, 7}, {79, 50, 6}, {87, 57, 8}};
        for (float[] b : far) g.fill(new Rectangle2D.Float(b[0], b[1], b[2], 70));
        // the near skyline
        g.setColor(CITY);
        float[][] near = {{-2, 72, 12}, {9, 64, 9}, {17, 69, 8}, {24, 58, 8}, {31, 66, 10}, {66, 62, 9}, {74, 56, 9}, {82, 66, 8}, {89, 60, 10}, {98, 70, 12}};
        for (float[] b : near) g.fill(new Rectangle2D.Float(b[0], b[1], b[2], 60));
        g.fill(new Rectangle2D.Float(-2, 80, 112, 30));
        // an antenna
        g.fill(new Rectangle2D.Float(77.8f, 48, 1.2f, 9));
        // a few lit windows (most of the city has lost its power)
        g.setColor(WINDOW);
        float[][] win = {{11, 67}, {26, 61}, {26, 65}, {34, 70}, {68, 66}, {76, 60}, {91, 64}, {91, 69}, {84, 70}};
        for (float[] w : win) g.fill(new Rectangle2D.Float(w[0], w[1], 1.6f, 1.8f));
        // a red haze over the street
        g.setPaint(new GradientPaint(0, 76, new Color(0x60, 0x10, 0x10, 0), 0, 96, new Color(0x60, 0x10, 0x10, 120)));
        g.fill(new Rectangle2D.Float(-1, 76, 110, 34));
    }

    /** The hand: a rotted palm, four spread fingers and a thumb, a torn sleeve, rising from the ground. */
    static void hand(Graphics2D g) {
        AffineTransform keep = g.getTransform();
        g.translate(54, 56);
        g.rotate(Math.toRadians(-6));
        Area hand = new Area(new RoundRectangle2D.Float(-12, -6, 24, 22, 9, 9));
        // fingers: x at the knuckle, length, angle (deg), width
        float[][] fingers = {{-9.2f, 15, -16, 5.2f}, {-3.2f, 19, -5, 5.6f}, {2.8f, 18, 4, 5.6f}, {8.4f, 14, 15, 5f}};
        for (float[] f : fingers) hand.add(finger(f[0], -4, f[1], f[2], f[3]));
        hand.add(finger(-11, 7, 12, -62, 5.6f)); // the thumb
        // the wrist and a ragged sleeve below
        hand.add(new Area(new Rectangle2D.Float(-9, 10, 18, 30)));
        // shadow first, then the hand, then its shading
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(AffineTransform.getTranslateInstance(1.6, 1.6).createTransformedShape(hand));
        g.setPaint(new GradientPaint(-12, -20, new Color(0xA8C08A), 12, 20, new Color(0x5C7448)));
        g.fill(hand);
        // creases and rot
        g.setColor(new Color(0x3E5232));
        g.setStroke(new BasicStroke(1.1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new QuadCurve2D.Float(-7, 4, -1, 7, 6, 2));
        g.draw(new QuadCurve2D.Float(-5, 9, 0, 11, 5, 8));
        g.setColor(new Color(0x7A1E1A));
        g.fill(new Ellipse2D.Float(3, 3, 5, 4));
        g.fill(new Ellipse2D.Float(-3.5f, -15, 2.6f, 3));
        // the sleeve: torn cloth over the wrist
        Path2D sleeve = new Path2D.Float();
        sleeve.moveTo(-12, 40);
        sleeve.lineTo(-12, 18);
        sleeve.lineTo(-8, 21);
        sleeve.lineTo(-5, 17);
        sleeve.lineTo(-1, 21);
        sleeve.lineTo(3, 17.5);
        sleeve.lineTo(6, 21);
        sleeve.lineTo(9, 17);
        sleeve.lineTo(12, 20);
        sleeve.lineTo(12, 40);
        sleeve.closePath();
        g.setColor(new Color(0x2B3550));
        g.fill(sleeve);
        g.setColor(new Color(0x1A2034));
        g.setStroke(new BasicStroke(0.9f));
        g.draw(new Line2D.Float(-6, 24, -7, 34));
        g.draw(new Line2D.Float(4, 23, 5, 33));
        // the outline that keeps it readable at 48 dp
        g.setColor(new Color(0x10140C));
        g.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(hand);
        g.draw(sleeve);
        g.setTransform(keep);
        // broken ground where it comes up
        g.setColor(CITY);
        Path2D ground = new Path2D.Float();
        ground.moveTo(30, 110);
        ground.lineTo(30, 92);
        ground.lineTo(37, 89);
        ground.lineTo(43, 91);
        ground.lineTo(49, 87.5);
        ground.lineTo(56, 90);
        ground.lineTo(63, 87);
        ground.lineTo(70, 91);
        ground.lineTo(78, 92);
        ground.lineTo(78, 110);
        ground.closePath();
        g.fill(ground);
        g.setColor(new Color(0x3A2A28));
        g.fill(new Polygon(new int[]{38, 43, 41}, new int[]{90, 87, 92}, 3));
        g.fill(new Polygon(new int[]{64, 69, 66}, new int[]{88, 86, 91}, 3));
    }

    /** A finger from its knuckle (x, y), up and leaning by deg, with a rounded tip and a bent last joint. */
    static Area finger(float x, float y, float len, float deg, float w) {
        float base = len * 0.62f, tip = len - base + w * 0.4f;
        Area f = new Area(new RoundRectangle2D.Float(-w / 2, -base - w / 2, w, base + w / 2 + 2, w, w));
        // the last joint bent forward, a claw
        Area end = new Area(new RoundRectangle2D.Float(-w * 0.45f, -tip, w * 0.9f, tip + w * 0.5f, w * 0.9f, w * 0.9f));
        AffineTransform bend = new AffineTransform();
        bend.translate(0, -base);
        bend.rotate(Math.toRadians(deg < -30 ? -25 : deg >= 0 ? -22 : 22) * 0.6);
        end.transform(bend);
        f.add(end);
        AffineTransform t = new AffineTransform();
        t.translate(x, y);
        t.rotate(Math.toRadians(deg));
        f.transform(t);
        return f;
    }

    // ------------------------------------------------------------------ the store's feature graphic

    static BufferedImage feature(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = g(img);
        // the icon's night, stretched wide: sky, moon, skyline
        g.setPaint(new GradientPaint(0, 0, SKY_TOP, 0, h, SKY_LOW));
        g.fillRect(0, 0, w, h);
        java.util.Random rnd = new java.util.Random(7);
        g.setPaint(new RadialGradientPaint(new Point2D.Float(800, 150), 250, new float[]{0.35f, 1},
                new Color[]{new Color(0xD8, 0x32, 0x2A, 90), new Color(0xD8, 0x32, 0x2A, 0)}));
        g.fill(new Ellipse2D.Float(550, -100, 500, 500));
        g.setPaint(new RadialGradientPaint(new Point2D.Float(780, 130), 100, new float[]{0, 1}, new Color[]{new Color(0xF0583C), MOON}));
        g.fill(new Ellipse2D.Float(710, 60, 180, 180));
        g.setColor(CITY_FAR);
        for (int x = -10; x < w; ) {
            int bw = 26 + rnd.nextInt(40), bh = 120 + rnd.nextInt(150);
            g.fillRect(x, h - bh - 40, bw, bh + 40);
            x += bw + rnd.nextInt(6);
        }
        g.setColor(CITY);
        for (int x = -10; x < w; ) {
            int bw = 30 + rnd.nextInt(50), bh = 60 + rnd.nextInt(110);
            g.fillRect(x, h - bh, bw, bh);
            if (rnd.nextInt(3) == 0) g.fillRect(x + bw / 2, h - bh - 20, 3, 20);
            g.setColor(WINDOW);
            for (int k = 0; k < 3; k++) if (rnd.nextInt(3) == 0) g.fillRect(x + 6 + rnd.nextInt(Math.max(1, bw - 12)), h - bh + 10 + rnd.nextInt(Math.max(1, bh - 20)), 5, 6);
            g.setColor(CITY);
            x += bw;
        }
        g.setPaint(new GradientPaint(0, h - 120, new Color(0x60, 0x10, 0x10, 0), 0, h, new Color(0x60, 0x10, 0x10, 140)));
        g.fillRect(0, h - 120, w, 120);
        // the hand, large, at the right
        AffineTransform keep = g.getTransform();
        g.translate(810, 262);
        g.scale(4.6, 4.6);
        g.translate(-54, -56);
        hand(g);
        g.setTransform(keep);
        // the title
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 92));
        drawHalo(g, "ZOMBIE CITY", 60, 200, new Color(0xE0453A));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 64));
        drawHalo(g, "SANDBOX 2", 64, 280, Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 34));
        drawHalo(g, "The outbreak goes national", 66, 340, new Color(0xC8D0DA));
        g.dispose();
        return img;
    }

    static void drawHalo(Graphics2D g, String s, int x, int y, Color c) {
        g.setColor(new Color(0, 0, 0, 170));
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) if (dx * dx + dy * dy <= 10) g.drawString(s, x + dx, y + dy);
        g.setColor(c);
        g.drawString(s, x, y);
    }
}
