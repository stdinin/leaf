import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;

public final class LeafSigner {
    private final JFrame window = new JFrame("拾页预览 1.0.0");
    private final JTextField path = new JTextField("请选择电脑上的预览版密钥库");
    private final JButton browse = new JButton("选择文件…");
    private final JPasswordField password = new JPasswordField();
    private final JCheckBox separate = new JCheckBox("私钥使用单独的口令");
    private final JPasswordField keyPassword = new JPasswordField();
    private final JButton run = new JButton("签名并验证");
    private final JLabel status = new JLabel(" ");
    private final Path directory;
    private Path selected;
    private boolean done;

    private LeafSigner(Path directory) {
        this.directory = directory;
        window.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        JPanel body = new JPanel(new GridBagLayout());
        body.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        window.setContentPane(body);
        var c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = GridBagConstraints.RELATIVE;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        var heading = new JLabel("签名拾页预览");
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 24f));
        body.add(heading, c);
        c.insets = new Insets(7, 0, 0, 0);
        body.add(new JLabel("Android  1.0.0      全程离线。口令仅用于本次签名。"), c);

        path.setEditable(false);
        path.setColumns(30);
        var row = new JPanel(new BorderLayout(10, 0));
        row.add(path, BorderLayout.CENTER);
        row.add(browse, BorderLayout.LINE_END);
        browse.addActionListener(e -> chooseFile());
        field(body, c, "密钥库文件（.p12）", row, path);
        field(body, c, "密钥库口令", password, password);
        body.add(separate, c);
        keyPassword.setVisible(false);
        keyPassword.getAccessibleContext().setAccessibleName("单独的私钥口令");
        body.add(keyPassword, c);
        separate.addActionListener(e -> {
            boolean show = separate.isSelected();
            keyPassword.setText("");
            keyPassword.setVisible(show);
            window.pack();
            if (show) keyPassword.requestFocusInWindow();
        });
        c.insets = new Insets(19, 0, 0, 0);
        body.add(new JLabel("预览版证书指纹（SHA-256）"), c);
        var fingerprint = new JTextField(SigningPolicy.CERT_SHA256);
        fingerprint.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        fingerprint.setEditable(false);
        fingerprint.setOpaque(false);
        fingerprint.setBorder(null);
        c.insets = new Insets(6, 0, 0, 0);
        body.add(fingerprint, c);
        c.insets = new Insets(18, 0, 0, 0);
        body.add(status, c);
        c.insets = new Insets(9, 0, 0, 0);
        run.setPreferredSize(new Dimension(240, 40));
        run.addActionListener(e -> start());
        body.add(run, c);
        window.getRootPane().setDefaultButton(run);
        window.pack();
        window.setResizable(false);
        window.setLocationRelativeTo(null);
        window.setVisible(true);
    }

    private static void field(JPanel body, GridBagConstraints c, String text,
                              JComponent row, JComponent editor) {
        var label = new JLabel(text);
        label.setLabelFor(editor);
        c.insets = new Insets(18, 0, 0, 0);
        body.add(label, c);
        c.insets = new Insets(6, 0, 0, 0);
        editor.setPreferredSize(new Dimension(350, 34));
        body.add(row, c);
    }

    private void chooseFile() {
        var picker = new JFileChooser();
        picker.setDialogTitle("选择安装旧版时使用的拾页预览密钥库");
        picker.setFileFilter(new FileNameExtensionFilter("PKCS#12 密钥库（.p12、.pfx）", "p12", "pfx"));
        if (picker.showOpenDialog(window) != JFileChooser.APPROVE_OPTION) return;
        selected = picker.getSelectedFile().toPath();
        path.setText(selected.getFileName().toString());
        password.setText("");
        keyPassword.setText("");
        status.setText(" ");
        password.requestFocusInWindow();
    }

    private void setBusy(boolean busy) {
        boolean editable = !busy && !done;
        browse.setEnabled(editable);
        password.setEnabled(editable);
        keyPassword.setEnabled(editable);
        separate.setEnabled(editable);
        run.setEnabled(!busy);
        window.setDefaultCloseOperation(busy ? WindowConstants.DO_NOTHING_ON_CLOSE :
                WindowConstants.EXIT_ON_CLOSE);
    }

    private void openFolder() {
        try {
            Desktop.getDesktop().open(directory.toFile());
        } catch (Exception e) {
            JOptionPane.showMessageDialog(window, "安装包已保存在\n" + directory.resolve(PreviewSigner.OUTPUT));
        }
    }

    private void start() {
        if (done) {
            openFolder();
            return;
        }
        if (selected == null) {
            chooseFile();
            return;
        }
        var storeChars = password.getPassword();
        var privateChars = separate.isSelected() ? keyPassword.getPassword() : storeChars;
        password.setText("");
        keyPassword.setText("");
        setBusy(true);
        status.setText("正在核对原始安装包、签名并验证证书…");
        new SwingWorker<Path, Void>() {
            @Override protected Path doInBackground() throws PreviewSigner.Failure {
                return PreviewSigner.sign(directory, selected, storeChars, privateChars);
            }

            @Override protected void done() {
                Arrays.fill(storeChars, '\0');
                Arrays.fill(privateChars, '\0');
                try {
                    Path apk = get();
                    done = true;
                    status.setText("签名验证通过，已生成 " + apk.getFileName());
                    run.setText("打开所在文件夹");
                    openFolder();
                } catch (ExecutionException e) {
                    String message = e.getCause() instanceof PreviewSigner.Failure f
                            ? f.getMessage() : "签名未完成，请检查文件并重试。";
                    status.setText(message);
                    window.pack();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    status.setText("操作中断，请重新运行。");
                } finally {
                    setBusy(false);
                }
            }
        }.execute();
    }

    public static void main(String[] args) throws Exception {
        var jar = LeafSigner.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        Path root = Path.of(jar).getParent().getParent();
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {}
            new LeafSigner(root);
        });
    }
}
