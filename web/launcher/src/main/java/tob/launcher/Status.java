package tob.launcher;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

interface Status {
    void step(String text);

    void progress(String text, int done, int total);

    void done(String text);

    void fail(String text);

    void close();

    static Status console() {
        return new Status() {
            public void step(String text) {
                System.out.println(text);
            }

            public void progress(String text, int done, int total) {
                System.out.println("[" + done + "/" + total + "] " + text);
            }

            public void done(String text) {
                System.out.println(text);
            }

            public void fail(String text) {
                System.err.println("Error: " + text);
            }

            public void close() {}
        };
    }

    static Status window() {
        if (GraphicsEnvironment.isHeadless()) {
            return console();
        }
        return new WindowStatus();
    }

    final class WindowStatus implements Status {
        private static final int CLOSE_DELAY_MS = 4000;

        private final JFrame frame = new JFrame("ToB Practice Launcher");
        private final JLabel label = new JLabel("Starting");
        private final JProgressBar bar = new JProgressBar();

        WindowStatus() {
            SwingUtilities.invokeLater(() -> {
                JPanel panel = new JPanel(new BorderLayout(0, 8));
                panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
                bar.setIndeterminate(true);
                panel.add(label, BorderLayout.NORTH);
                panel.add(bar, BorderLayout.SOUTH);
                frame.setContentPane(panel);
                frame.setPreferredSize(new Dimension(420, 110));
                frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
                java.net.URL icon = Status.class.getResource("icon.png");
                if (icon != null) frame.setIconImage(new javax.swing.ImageIcon(icon).getImage());
                frame.pack();
                frame.setLocationRelativeTo(null);
                frame.setVisible(true);
            });
        }

        public void step(String text) {
            SwingUtilities.invokeLater(() -> {
                label.setText(text);
                bar.setIndeterminate(true);
            });
        }

        public void progress(String text, int done, int total) {
            SwingUtilities.invokeLater(() -> {
                label.setText(text);
                bar.setIndeterminate(false);
                bar.setMaximum(total);
                bar.setValue(done);
            });
        }

        public void done(String text) {
            SwingUtilities.invokeLater(() -> {
                label.setText(text);
                bar.setIndeterminate(false);
                bar.setValue(bar.getMaximum());
                Timer timer = new Timer(CLOSE_DELAY_MS, e -> System.exit(0));
                timer.setRepeats(false);
                timer.start();
            });
        }

        public void fail(String text) {
            try {
                SwingUtilities.invokeAndWait(() -> {
                    frame.setVisible(false);
                    JOptionPane.showMessageDialog(null, text, "ToB Practice Launcher", JOptionPane.ERROR_MESSAGE);
                });
            } catch (Exception ignored) {
                System.err.println("Error: " + text);
            }
        }

        public void close() {
            SwingUtilities.invokeLater(() -> System.exit(0));
        }
    }
}
