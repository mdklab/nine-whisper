import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.*;

public class NineWhisper {

    private JFrame frame;
    private JButton recordEnBtn, recordRuBtn, stopBtn;
    private JLabel statusLabel, lastTextLabel;
    private Process streamProcess;
    private Process typeTextProcess;
    private OutputStreamWriter typeTextWriter;
    private Thread readerThread;
    private volatile boolean recording = false;

    // Config
    private String whisperExe;
    private String modelPath;
    private int threads;
    private int stepMs;
    private int stepMsRu;
    private int lengthMs;
    private int lengthMsRu;

    // Track what we already pasted to compute deltas
    private String lastPastedTotal = "";

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                new NineWhisper();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(null, "Failed to start: " + e.getMessage(),
                        "Nine Whisper", JOptionPane.ERROR_MESSAGE);
                e.printStackTrace();
            }
        });
    }

    public NineWhisper() {
        loadConfig();
        compileTypeText();
        startTypeTextProcess();
        createUI();
    }

    private void compileTypeText() {
        File exe = new File("TypeText.exe");
        File src = new File("TypeText.cs");
        if (exe.exists() && exe.lastModified() >= src.lastModified()) return;

        // Find csc.exe from .NET Framework
        String csc = System.getenv("SystemRoot") + "\\Microsoft.NET\\Framework64\\v4.0.30319\\csc.exe";
        if (!new File(csc).exists()) {
            csc = System.getenv("SystemRoot") + "\\Microsoft.NET\\Framework\\v4.0.30319\\csc.exe";
        }
        if (!new File(csc).exists()) {
            System.err.println("Warning: csc.exe not found, TypeText.exe must be pre-compiled");
            return;
        }
        System.out.println("Compiling TypeText.cs...");
        try {
            Process p = new ProcessBuilder(csc, "/nologo", "/optimize", "/target:winexe", "/out:TypeText.exe", "TypeText.cs")
                    .redirectErrorStream(true).start();
            String output = new String(p.getInputStream().readAllBytes());
            int code = p.waitFor();
            if (code != 0) {
                System.err.println("TypeText.cs compilation failed:\n" + output);
            }
        } catch (Exception e) {
            System.err.println("Failed to compile TypeText.cs: " + e.getMessage());
        }
    }

    private void startTypeTextProcess() {
        File exe = new File("TypeText.exe");
        if (!exe.exists()) {
            System.err.println("TypeText.exe not found - falling back to clipboard paste");
            return;
        }
        try {
            typeTextProcess = new ProcessBuilder(exe.getAbsolutePath()).start();
            typeTextWriter = new OutputStreamWriter(typeTextProcess.getOutputStream(), "UTF-8");
        } catch (IOException e) {
            System.err.println("Failed to start TypeText.exe: " + e.getMessage());
            typeTextProcess = null;
            typeTextWriter = null;
        }
    }

    private void loadConfig() {
        Properties props = new Properties();
        File configFile = new File("nine-whisper.properties");
        if (configFile.exists()) {
            try (FileInputStream fis = new FileInputStream(configFile)) {
                props.load(fis);
            } catch (IOException e) {
                System.err.println("Warning: Could not load config: " + e.getMessage());
            }
        }

        whisperExe = props.getProperty("whisper.exe", "whisper-stream.exe");
        modelPath = props.getProperty("whisper.model", "ggml-base.bin");
        threads = Integer.parseInt(props.getProperty("whisper.threads", "4"));
        stepMs = Integer.parseInt(props.getProperty("whisper.step_ms", "3000"));
        stepMsRu = Integer.parseInt(props.getProperty("whisper.step_ms_ru", "5000"));
        lengthMs = Integer.parseInt(props.getProperty("whisper.length_ms", "10000"));
        lengthMsRu = Integer.parseInt(props.getProperty("whisper.length_ms_ru", "15000"));
    }

    private void createUI() {
        frame = new JFrame("Nine Whisper");
        frame.setAlwaysOnTop(true);
        frame.setFocusableWindowState(false);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setType(Window.Type.UTILITY);
        frame.setResizable(false);

        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBorder(new EmptyBorder(8, 10, 8, 10));
        root.setBackground(new Color(30, 30, 30));

        // Buttons row: [Record EN] [Record RU] [Stop]
        JPanel btnPanel = new JPanel(new GridLayout(1, 3, 6, 0));
        btnPanel.setOpaque(false);
        btnPanel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));

        recordEnBtn = styledButton("Record EN", new Color(50, 120, 220));
        recordRuBtn = styledButton("Record RU", new Color(220, 50, 50));
        stopBtn = styledButton("Stop", new Color(80, 80, 80));
        stopBtn.setEnabled(false);

        recordEnBtn.addActionListener(e -> startRecording("en"));
        recordRuBtn.addActionListener(e -> startRecording("ru"));
        stopBtn.addActionListener(e -> stopRecording());

        btnPanel.add(recordEnBtn);
        btnPanel.add(recordRuBtn);
        btnPanel.add(stopBtn);

        // Status
        statusLabel = new JLabel("Ready");
        statusLabel.setForeground(new Color(160, 160, 160));
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        statusLabel.setBorder(new EmptyBorder(6, 0, 2, 0));

        lastTextLabel = new JLabel(" ");
        lastTextLabel.setForeground(new Color(100, 200, 100));
        lastTextLabel.setFont(new Font("Segoe UI", Font.ITALIC, 10));
        lastTextLabel.setAlignmentX(Component.LEFT_ALIGNMENT);

        root.add(btnPanel);
        root.add(statusLabel);
        root.add(lastTextLabel);

        frame.setContentPane(root);
        frame.setSize(380, 110);

        // Position top-right of screen
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        frame.setLocation(screen.width - 400, 20);

        frame.setVisible(true);

        // Clean up TypeText process on exit
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (typeTextProcess != null) typeTextProcess.destroyForcibly();
        }));
    }

    private JButton styledButton(String text, Color bg) {
        JButton btn = new JButton(text);
        btn.setFocusable(false);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 12));
        btn.setForeground(Color.WHITE);
        btn.setBackground(bg);
        btn.setBorderPainted(false);
        btn.setOpaque(true);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private void startRecording(String language) {
        // Validate files exist
        File exeFile = new File(whisperExe);
        if (!exeFile.exists()) {
            showError("whisper-stream.exe not found at:\n" + exeFile.getAbsolutePath());
            return;
        }
        File mdlFile = new File(modelPath);
        if (!mdlFile.exists()) {
            showError("Model not found at:\n" + mdlFile.getAbsolutePath());
            return;
        }

        List<String> cmd = new ArrayList<>();
        cmd.add(exeFile.getAbsolutePath());
        cmd.add("-m");
        cmd.add(mdlFile.getAbsolutePath());
        cmd.add("-t");
        cmd.add(String.valueOf(threads));
        int effectiveStep = language.equals("ru") ? stepMsRu : stepMs;
        int effectiveLength = language.equals("ru") ? lengthMsRu : lengthMs;
        cmd.add("--step");
        cmd.add(String.valueOf(effectiveStep));
        cmd.add("--length");
        cmd.add(String.valueOf(effectiveLength));
        cmd.add("-l");
        cmd.add(language);

        System.out.println("CMD: " + String.join(" ", cmd));

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);

        try {
            streamProcess = pb.start();
        } catch (IOException e) {
            showError("Failed to start whisper-stream:\n" + e.getMessage());
            return;
        }

        // Monitor process exit in background
        Thread exitWatcher = new Thread(() -> {
            try {
                int code = streamProcess.waitFor();
                System.out.println("whisper-stream exited with code: " + code);
                if (code != 0 && recording) {
                    SwingUtilities.invokeLater(() -> {
                        stopRecording();
                        statusLabel.setText("Error: process exited " + code);
                    });
                }
            } catch (InterruptedException ignored) {}
        }, "exit-watcher");
        exitWatcher.setDaemon(true);
        exitWatcher.start();

        recording = true;
        lastPastedTotal = "";
        recordEnBtn.setEnabled(false);
        recordRuBtn.setEnabled(false);
        recordEnBtn.setBackground(new Color(40, 60, 90));
        recordRuBtn.setBackground(new Color(90, 30, 30));
        stopBtn.setEnabled(true);
        stopBtn.setBackground(new Color(200, 160, 50));
        String langLabel = language.equals("ru") ? "RU" : "EN";
        statusLabel.setText("Listening [" + langLabel + "]...");
        lastTextLabel.setText(" ");

        readerThread = new Thread(this::readProcessOutput, "whisper-reader");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    /**
     * Reads whisper-stream output char by char.
     *
     * whisper-stream output format:
     *   - Prints ANSI-clear + \r + current text (intermediate updates)
     *   - Prints \n when segment is done (but buffer after last \r is empty)
     *
     * So: \r carries the text, \n signals "finalize what you last saw via \r".
     */
    private void readProcessOutput() {
        try (InputStreamReader isr = new InputStreamReader(streamProcess.getInputStream(), "UTF-8")) {
            StringBuilder lineBuf = new StringBuilder();
            String lastIntermediate = "";
            int b;

            while (recording && (b = isr.read()) != -1) {
                char c = (char) b;

                if (c == '\r') {
                    String raw = lineBuf.toString();
                    lineBuf.setLength(0);
                    String text = cleanText(raw);

                    // Debug: print everything we see
                    if (!raw.trim().isEmpty()) {
                        System.out.println("[\\r raw] " + raw.trim());
                    }

                    if (text.isEmpty()) continue;

                    System.out.println("[intermediate] " + text);

                    final String displayText = text;
                    SwingUtilities.invokeLater(() ->
                            statusLabel.setText("Hearing: " + truncate(displayText, 30)));

                    lastIntermediate = text;

                } else if (c == '\n') {
                    String raw = lineBuf.toString();
                    lineBuf.setLength(0);
                    String text = cleanText(raw);

                    if (!raw.trim().isEmpty()) {
                        System.out.println("[\\n raw] " + raw.trim());
                    }

                    // \n means: finalize whatever the last \r showed us
                    if (!lastIntermediate.isEmpty()) {
                        System.out.println("[finalized] " + lastIntermediate);
                        doPaste(lastIntermediate);
                        lastIntermediate = "";
                    } else if (!text.isEmpty()) {
                        System.out.println("[finalized-direct] " + text);
                        doPaste(text);
                    }
                } else {
                    lineBuf.append(c);
                }
            }
        } catch (IOException e) {
            if (recording) {
                System.err.println("Read error: " + e.getMessage());
                SwingUtilities.invokeLater(() ->
                        statusLabel.setText("Error: " + e.getMessage()));
            }
        } finally {
            SwingUtilities.invokeLater(() -> {
                if (recording) stopRecording();
            });
        }
    }

    /**
     * Paste only the NEW portion of text (delta from what was already pasted).
     */
    private void doPaste(String fullText) {
        // Compute delta: what's new compared to what we already pasted
        String delta;
        if (!lastPastedTotal.isEmpty() && fullText.startsWith(lastPastedTotal)) {
            delta = fullText.substring(lastPastedTotal.length()).trim();
        } else {
            delta = fullText.trim();
        }

        if (delta.isEmpty()) return;

        // Filter out whisper hallucinations - check both delta and full text
        if (isHallucination(delta) || isHallucination(fullText)) {
            System.out.println("[skip hallucination] " + delta);
            return;
        }

        System.out.println("[PASTE] " + delta);
        lastPastedTotal = fullText;

        pasteText(delta + " ");

        final String show = delta;
        SwingUtilities.invokeLater(() -> {
            statusLabel.setText("Listening...");
            lastTextLabel.setText(truncate(show, 40));
        });
    }

    private void pasteText(String text) {
        if (typeTextWriter != null) {
            try {
                typeTextWriter.write(text);
                typeTextWriter.write('\n');
                typeTextWriter.flush();
                return;
            } catch (IOException e) {
                System.err.println("TypeText write failed: " + e.getMessage());
                // Restart TypeText process and retry once
                startTypeTextProcess();
                if (typeTextWriter != null) {
                    try {
                        typeTextWriter.write(text);
                        typeTextWriter.write('\n');
                        typeTextWriter.flush();
                        return;
                    } catch (IOException e2) {
                        System.err.println("TypeText retry failed: " + e2.getMessage());
                    }
                }
            }
        }
        System.err.println("TypeText unavailable, text not typed: " + text);
    }

    private void stopRecording() {
        recording = false;
        if (streamProcess != null) {
            streamProcess.destroyForcibly();
            streamProcess = null;
        }
        recordEnBtn.setEnabled(true);
        recordRuBtn.setEnabled(true);
        recordEnBtn.setBackground(new Color(50, 120, 220));
        recordRuBtn.setBackground(new Color(220, 50, 50));
        stopBtn.setEnabled(false);
        stopBtn.setBackground(new Color(80, 80, 80));
        statusLabel.setText("Ready");
    }

    private void showError(String msg) {
        frame.setFocusableWindowState(true);
        JOptionPane.showMessageDialog(frame, msg, "Nine Whisper", JOptionPane.ERROR_MESSAGE);
        frame.setFocusableWindowState(false);
    }

    /** Strip ANSI escapes and whisper formatting artifacts. */
    private static String cleanText(String s) {
        // Strip ANSI escape codes
        s = s.replaceAll("\033\\[[0-9;]*[a-zA-Z]", "");
        s = s.trim();
        // Skip known non-text lines
        if (s.startsWith("[Start speaking")
                || s.equals("[BLANK_AUDIO]")
                || s.startsWith("###")
                || s.startsWith("init:")
                || s.startsWith("main:")
                || s.startsWith("SDL_main:")
                || s.startsWith("n_new_line")
                || s.startsWith("whisper_")
                || s.startsWith("ggml_")
                || s.startsWith("Device ")
                || s.startsWith("sampling")) {
            return "";
        }
        // Strip timestamp prefix: [00:00:00.000 --> 00:00:02.500]
        s = s.replaceAll("^\\[\\d{2}:\\d{2}:\\d{2}\\.\\d{3}\\s*-->\\s*\\d{2}:\\d{2}:\\d{2}\\.\\d{3}\\]\\s*", "");
        return s.trim();
    }

    /** Detect common whisper hallucinations. */
    private static boolean isHallucination(String text) {
        String lower = text.toLowerCase().trim();
        // Empty or just punctuation/special chars
        if (lower.replaceAll("[\\s.,!?\\-()\\[\\]]", "").isEmpty()) return true;
        // Common silence hallucinations (EN + RU)
        if (lower.contains("thank you for watching")
                || lower.contains("thanks for watching")
                || lower.contains("subscribe")
                || lower.contains("subtitles by")
                || lower.contains("translated by")
                || lower.contains("продолжение следует")
                || lower.contains("субтитры")
                || lower.contains("редактор субтитров")
                || lower.contains("подписывайтесь")
                || lower.contains("благодарю за внимание")) return true;
        // Repeated short patterns (e.g., "you you you you")
        String[] words = lower.split("\\s+");
        if (words.length >= 3) {
            boolean allSame = true;
            for (int i = 1; i < words.length; i++) {
                if (!words[i].equals(words[0])) { allSame = false; break; }
            }
            if (allSame) return true;
        }
        return false;
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
