import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * Draws the launcher icons and the store's icon and feature graphic, from code (no image editor, no library):
 * a zombie's hand, black against a huge amber moon, rising in front of a dark skyline under a blood-red sky.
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

    static final Color SKY_TOP = new Color(0x0A0D12), SKY_LOW = new Color(0x5A0C12), MOON = new Color(0xF2A23A),
            MOON_HI = new Color(0xFFF0C8), CITY = new Color(0x050608), CITY_FAR = new Color(0x2A0E16), WINDOW = new Color(0xFFB040),
            HAND = new Color(0x0C0F0E), RIM = new Color(0xFFD27A);

    /** The moon's middle and radius, in the 108-unit square: big, so the hand stands black against it. */
    static final float MX = 54, MY = 47, MR = 27;

    static void background(Graphics2D g) {
        // a blood-red night, darkest at the edges (the game's own night colour there)
        g.setPaint(new RadialGradientPaint(new Point2D.Float(MX, MY + 6), 70, new float[]{0, 0.55f, 1},
                new Color[]{new Color(0x8A1A1C), new Color(0x3A0A12), SKY_TOP}));
        g.fill(new Rectangle2D.Float(-1, -1, 110, 110));
        // the moon's halo
        g.setPaint(new RadialGradientPaint(new Point2D.Float(MX, MY), MR * 1.7f, new float[]{0.55f, 1},
                new Color[]{new Color(0xF2, 0xA2, 0x3A, 120), new Color(0xF2, 0xA2, 0x3A, 0)}));
        g.fill(new Ellipse2D.Float(MX - MR * 1.7f, MY - MR * 1.7f, MR * 3.4f, MR * 3.4f));
        // the moon: a hot pale middle going amber at the rim, a few seas
        g.setPaint(new RadialGradientPaint(new Point2D.Float(MX - 7, MY - 8), MR * 1.25f, new float[]{0, 0.6f, 1},
                new Color[]{MOON_HI, new Color(0xF8C870), MOON}));
        g.fill(new Ellipse2D.Float(MX - MR, MY - MR, MR * 2, MR * 2));
        g.setColor(new Color(0xD88A30));
        g.fill(new Ellipse2D.Float(MX + 6, MY - 16, 9, 7));
        g.fill(new Ellipse2D.Float(MX + 12, MY - 4, 6, 6));
        g.fill(new Ellipse2D.Float(MX - 18, MY - 6, 7, 5));
        g.setColor(new Color(0xE69A40));
        g.fill(new Ellipse2D.Float(MX - 10, MY - 19, 5, 4));
        // far towers, dark red against the sky, then the near skyline in black
        g.setColor(CITY_FAR);
        float[][] far = {{6, 64, 7}, {14, 58, 6}, {21, 66, 8}, {30, 55, 7}, {70, 57, 7}, {78, 62, 6}, {85, 54, 8}, {94, 63, 8}};
        for (float[] b : far) g.fill(new Rectangle2D.Float(b[0], b[1], b[2], 70));
        g.setColor(CITY);
        float[][] near = {{-2, 76, 12}, {9, 68, 9}, {17, 73, 8}, {24, 63, 9}, {32, 70, 9}, {67, 67, 9}, {75, 61, 9}, {83, 70, 8}, {90, 64, 10}, {99, 74, 12}};
        for (float[] b : near) g.fill(new Rectangle2D.Float(b[0], b[1], b[2], 60));
        g.fill(new Rectangle2D.Float(-2, 84, 112, 30));
        g.fill(new Rectangle2D.Float(28.2f, 55, 1.2f, 9));
        g.fill(new Rectangle2D.Float(79.2f, 52, 1.2f, 10));
        // a few lit windows (most of the city has lost its power)
        g.setColor(WINDOW);
        float[][] win = {{11, 71}, {26, 66}, {26, 70}, {35, 74}, {69, 71}, {77, 64}, {92, 68}, {92, 73}, {85, 74}};
        for (float[] w : win) g.fill(new Rectangle2D.Float(w[0], w[1], 1.6f, 1.8f));
        // a red haze over the street
        g.setPaint(new GradientPaint(0, 78, new Color(0x70, 0x10, 0x10, 0), 0, 100, new Color(0x70, 0x10, 0x10, 130)));
        g.fill(new Rectangle2D.Float(-1, 78, 110, 32));
    }

    /** The hand: four spread clawed fingers and a thumb, a torn sleeve, black against the moon with a rim of its light. */
    static void hand(Graphics2D g) {
        AffineTransform keep = g.getTransform();
        g.translate(54, 57);
        g.rotate(Math.toRadians(-8));
        Area hand = new Area(new RoundRectangle2D.Float(-12, -6, 24, 22, 9, 9));
        // fingers: x at the knuckle, length, angle (deg), width
        float[][] fingers = {{-9.2f, 15, -20, 5.2f}, {-3.2f, 20, -7, 5.6f}, {2.8f, 19, 5, 5.6f}, {8.4f, 15, 18, 5f}};
        for (float[] f : fingers) hand.add(finger(f[0], -4, f[1], f[2], f[3]));
        hand.add(finger(-11, 7, 12, -64, 5.6f)); // the thumb
        hand.add(new Area(new Rectangle2D.Float(-9, 10, 18, 30)));
        Path2D sleeve = new Path2D.Float();
        sleeve.moveTo(-12.5, 42);
        sleeve.lineTo(-12.5, 18);
        sleeve.lineTo(-8, 21.5);
        sleeve.lineTo(-5, 16.5);
        sleeve.lineTo(-1, 21);
        sleeve.lineTo(3, 17);
        sleeve.lineTo(6, 21.5);
        sleeve.lineTo(9, 16.5);
        sleeve.lineTo(12.5, 20);
        sleeve.lineTo(12.5, 42);
        sleeve.closePath();
        Area all = new Area(hand);
        all.add(new Area(sleeve));
        // the rim: the moon's light on its upper left edge, then the silhouette over it
        g.setColor(RIM);
        g.fill(AffineTransform.getTranslateInstance(-0.9, -0.9).createTransformedShape(all));
        g.setColor(HAND);
        g.fill(AffineTransform.getTranslateInstance(0.35, 0.35).createTransformedShape(all));
        // a little of the rot showing in the dark: sinew lines and a wound
        g.setColor(new Color(0x2A3426));
        g.setStroke(new BasicStroke(0.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new QuadCurve2D.Float(-7, 4, -1, 7, 6, 2));
        g.setColor(new Color(0x8A1410));
        g.fill(new Ellipse2D.Float(3, 3, 4.5f, 3.6f));
        g.setColor(new Color(0x1C2230));
        g.setStroke(new BasicStroke(0.9f));
        g.draw(new Line2D.Float(-6, 25, -7, 36));
        g.draw(new Line2D.Float(4, 24, 5, 35));
        g.setTransform(keep);
        // broken ground where it comes up
        g.setColor(CITY);
        Path2D ground = new Path2D.Float();
        ground.moveTo(28, 110);
        ground.lineTo(28, 93);
        ground.lineTo(36, 89.5);
        ground.lineTo(43, 91.5);
        ground.lineTo(49, 87.5);
        ground.lineTo(56, 90);
        ground.lineTo(63, 86.5);
        ground.lineTo(71, 91);
        ground.lineTo(80, 93);
        ground.lineTo(80, 110);
        ground.closePath();
        g.fill(ground);
        g.setColor(new Color(0x5A1A16));
        g.fill(new Polygon(new int[]{37, 43, 40}, new int[]{90, 87, 92}, 3));
        g.fill(new Polygon(new int[]{64, 70, 67}, new int[]{87, 85, 90}, 3));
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
        g.setPaint(new RadialGradientPaint(new Point2D.Float(810, 190), 300, new float[]{0.4f, 1},
                new Color[]{new Color(0xF2, 0xA2, 0x3A, 110), new Color(0xF2, 0xA2, 0x3A, 0)}));
        g.fill(new Ellipse2D.Float(510, -110, 600, 600));
        g.setPaint(new RadialGradientPaint(new Point2D.Float(780, 150), 170, new float[]{0, 0.6f, 1}, new Color[]{MOON_HI, new Color(0xF8C870), MOON}));
        g.fill(new Ellipse2D.Float(680, 60, 260, 260));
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
        drawHalo(g, "ZOMBIE CITY", 60, 200, new Color(0xF2A23A));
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
