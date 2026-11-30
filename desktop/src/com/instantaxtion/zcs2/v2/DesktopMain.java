package com.instantaxtion.zcs2.v2;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * The game in a desktop window (to play and test without a phone). The mouse is one finger, the wheel zooms, Escape
 * is the phone's back button. Saves go to ~/.zcs2v2.
 *   ./play.sh [width height]
 */
public final class DesktopMain extends JPanel {
    private final Game game;
    private BufferedImage frame;
    private long last = System.nanoTime();

    DesktopMain(int w, int h) {
        setPreferredSize(new Dimension(w, h));
        DesktopPlatform pf = new DesktopPlatform(new File(System.getProperty("user.home"), ".zcs2v2"));
        pf.density = 1.25f;
        game = new Game(pf);
        if (!Boolean.getBoolean("zcs2.nosound")) new DesktopAudio(game.mixer).start();
        MouseAdapter m = new MouseAdapter() {
            public void mousePressed(MouseEvent e) { game.touch(Game.DOWN, 0, e.getX(), e.getY()); }
            public void mouseDragged(MouseEvent e) { game.touch(Game.MOVE, 0, e.getX(), e.getY()); }
            public void mouseReleased(MouseEvent e) { game.touch(Game.UP, 0, e.getX(), e.getY()); }
            public void mouseWheelMoved(MouseWheelEvent e) { game.wheel((float) -e.getPreciseWheelRotation(), e.getX(), e.getY()); }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addMouseWheelListener(m);
        setFocusable(true);
        addKeyListener(new KeyAdapter() {
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ESCAPE && !game.back()) System.exit(0);
            }
        });
        new Timer(16, new java.awt.event.ActionListener() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                repaint();
            }
        }).start();
    }

    @Override
    protected void paintComponent(Graphics g) {
        int w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        if (frame == null || frame.getWidth() != w || frame.getHeight() != h) frame = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        long now = System.nanoTime();
        float dt = (now - last) / 1e9f;
        last = now;
        java.awt.Graphics2D g2 = frame.createGraphics();
        game.frame(new DesktopGfx(g2, w, h), dt);
        g2.dispose();
        g.drawImage(frame, 0, 0, null);
    }

    public static void main(final String[] a) {
        SwingUtilities.invokeLater(new Runnable() {
            public void run() {
                int w = a.length > 1 ? Integer.parseInt(a[0]) : 480, h = a.length > 1 ? Integer.parseInt(a[1]) : 960;
                JFrame f = new JFrame(Texts.NAME);
                DesktopMain p = new DesktopMain(w, h);
                f.setContentPane(p);
                f.pack();
                f.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                f.setVisible(true);
                p.requestFocusInWindow();
            }
        });
    }
}
