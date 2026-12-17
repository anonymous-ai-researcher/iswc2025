package proto;

import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

/**
 * Opens the window, loads the example of Appendix B, runs the forgetting and checks the result row.
 * Needs a display. Run: java proto.GuiSmoke [screenshot.png]
 */
public final class GuiSmoke {
    public static void main(String[] args) throws Exception {
        final Gui[] gui = new Gui[1];
        final JFrame[] frame = new JFrame[1];
        SwingUtilities.invokeAndWait(() -> {
            gui[0] = new Gui();
            frame[0] = new JFrame(Gui.TITLE);
            frame[0].setContentPane(gui[0]);
            frame[0].setSize(1400, 860);
            frame[0].setVisible(true);
            gui[0].loadExample(6);
            gui[0].startRun();
        });
        long end = System.currentTimeMillis() + 20000;
        while (System.currentTimeMillis() < end) {
            final boolean[] running = new boolean[1];
            SwingUtilities.invokeAndWait(() -> running[0] = gui[0].running());
            if (!running[0]) break;
            Thread.sleep(50);
        }
        Thread.sleep(500);
        final String[] got = new String[3];
        SwingUtilities.invokeAndWait(() -> {
            got[0] = gui[0].statusText();
            got[1] = String.valueOf(gui[0].resultRowCount());
            got[2] = gui[0].resultRowCount() > 0 ? gui[0].resultRow(0) : "";
            if (args.length > 0) {
                try {
                    BufferedImage img = new BufferedImage(frame[0].getWidth(), frame[0].getHeight(), BufferedImage.TYPE_INT_RGB);
                    frame[0].paint(img.getGraphics());
                    ImageIO.write(img, "png", new File(args[0]));
                } catch (Exception e) { throw new RuntimeException(e); }
            }
        });
        String expected = "C ⊑ ∃r.(E ⊓ ∀r⁻.¬B ⊓ ∃s.(E ⊓ ∀r⁻.¬B))";
        System.out.println("status: " + got[0]);
        System.out.println("rows:   " + got[1]);
        System.out.println("row 0:  " + got[2]);
        boolean ok = got[1].equals("1") && got[2].equals(expected) && got[0].contains("Success");
        System.out.println(ok ? "ALL PASS" : "FAILED (expected " + expected + ")");
        System.exit(ok ? 0 : 1);
    }
}
