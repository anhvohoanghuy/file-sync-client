package com.example.file_sync_client.desktop;

import com.example.file_sync_client.FileSyncClientApplication;
import com.example.file_sync_client.SyncApplicationRunner;
import com.example.file_sync_client.entity.SyncEntry;
import com.example.file_sync_client.entity.SyncStatus;
import com.example.file_sync_client.repo.SyncEntryRepository;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.domain.PageRequest;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.BlockingQueue;

/** Desktop controller for the same Spring runtime used by the unattended CLI. */
public final class SyncDesktop {
    private static final Path APP_HOME = Path.of(System.getProperty("user.home"), ".file-sync-client").toAbsolutePath().normalize();
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());
    private final JFrame frame = new JFrame("Syncfile • Desktop agent");
    private final JTextField server = new JTextField("https://localhost:8080", 30);
    private final JTextField account = new JTextField(30);
    private final JPasswordField password = new JPasswordField(30);
    private final JTextField device = new JTextField("local-device", 30);
    private final JCheckBox localDev = new JCheckBox("Allow HTTP on localhost only (development)");
    private final DefaultListModel<Path> roots = new DefaultListModel<>();
    private final JList<Path> folders = new JList<>(roots);
    private final JButton addFolder = new JButton("Add folder…");
    private final JButton removeFolder = new JButton("Remove");
    private final JButton start = new JButton("Start sync");
    private final JButton stop = new JButton("Stop sync");
    private final JLabel status = new JLabel("Stopped — enter configuration to begin");
    private final JLabel metrics = new JLabel("No running session");
    private final JLabel refreshStatus = new JLabel(" ");
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final DefaultTableModel activity = new DefaultTableModel(new Object[]{"Updated", "Root", "Relative file", "State"}, 0) {
        @Override public boolean isCellEditable(int row, int column) { return false; }
    };
    private final javax.swing.Timer timer = new javax.swing.Timer(2000, event -> refresh());
    private ConfigurableApplicationContext context;
    private List<String> activeRoots = List.of();
    private boolean startingOrStopping;
    private boolean refreshing;
    private boolean closing;
    private int generation;

    public static void launch() {
        SwingUtilities.invokeLater(() -> {
            try { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()); }
            catch (Exception ignored) { /* Native look unavailable; use Swing default. */ }
            new SyncDesktop().show();
        });
    }

    private void show() {
        frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) {
                if (startingOrStopping) {
                    JOptionPane.showMessageDialog(frame, "Wait for start/stop to finish before closing.");
                } else if (context == null) {
                    frame.dispose();
                } else {
                    closing = true;
                    stopSync();
                }
            }
        });

        JPanel content = new JPanel(new BorderLayout(12, 12));
        content.setBorder(new EmptyBorder(16, 18, 16, 18));
        JPanel heading = new JPanel();
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        JLabel title = new JLabel("Syncfile desktop");
        title.setFont(title.getFont().deriveFont(Font.BOLD, 24f));
        heading.add(title);
        heading.add(Box.createVerticalStrut(4));
        heading.add(new JLabel("Upload changed files from selected folders to your server."));
        heading.add(Box.createVerticalStrut(8));
        heading.add(status);
        content.add(heading, BorderLayout.NORTH);

        JPanel configuration = new JPanel(new BorderLayout(8, 8));
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createTitledBorder("Connection and account"));
        addField(form, 0, "Server origin", server);
        addField(form, 1, "Username", account);
        addField(form, 2, "Password", password);
        addField(form, 3, "Device ID", device);
        GridBagConstraints dev = new GridBagConstraints();
        dev.gridx = 0; dev.gridy = 4; dev.gridwidth = 2; dev.anchor = GridBagConstraints.WEST;
        dev.insets = new Insets(4, 8, 4, 8);
        form.add(localDev, dev);
        configuration.add(form, BorderLayout.NORTH);

        JPanel folderPanel = new JPanel(new BorderLayout(4, 4));
        folderPanel.setBorder(BorderFactory.createTitledBorder("Folders to upload and monitor"));
        folderPanel.add(new JScrollPane(folders), BorderLayout.CENTER);
        JPanel folderActions = new JPanel(new FlowLayout(FlowLayout.LEFT));
        folderActions.add(addFolder);
        folderActions.add(removeFolder);
        folderPanel.add(folderActions, BorderLayout.SOUTH);
        configuration.add(folderPanel, BorderLayout.CENTER);

        JPanel dashboard = new JPanel(new BorderLayout(6, 6));
        JPanel summary = new JPanel();
        summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
        summary.setBorder(BorderFactory.createTitledBorder("Live manifest progress"));
        summary.add(metrics);
        summary.add(Box.createVerticalStrut(6));
        progress.setStringPainted(true);
        progress.setString("No data");
        progress.setAlignmentX(Component.LEFT_ALIGNMENT);
        summary.add(progress);
        summary.add(Box.createVerticalStrut(5));
        summary.add(refreshStatus);
        dashboard.add(summary, BorderLayout.NORTH);
        JTable table = new JTable(activity);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(145);
        table.getColumnModel().getColumn(1).setPreferredWidth(155);
        table.getColumnModel().getColumn(2).setPreferredWidth(210);
        JPanel recent = new JPanel(new BorderLayout());
        recent.setBorder(BorderFactory.createTitledBorder("Latest 100 local file states"));
        recent.add(new JScrollPane(table), BorderLayout.CENTER);
        dashboard.add(recent, BorderLayout.CENTER);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, configuration, dashboard);
        splitPane.setResizeWeight(0.35);
        content.add(splitPane, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        JLabel note = new JLabel("<html>Upload only; local deletions are marked pending and do not delete remote files. "
                + "Progress counts files, not bytes. Credentials are not saved. Stop and re-enter password to resume.</html>");
        footer.add(note, BorderLayout.CENTER);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        controls.add(start); controls.add(stop);
        footer.add(controls, BorderLayout.EAST);
        content.add(footer, BorderLayout.SOUTH);

        addFolder.addActionListener(event -> chooseFolder());
        removeFolder.addActionListener(event -> {
            List<Path> selected = folders.getSelectedValuesList();
            selected.forEach(roots::removeElement);
        });
        start.addActionListener(event -> startSync());
        stop.addActionListener(event -> stopSync());
        updateControls();
        frame.setContentPane(content);
        frame.setMinimumSize(new Dimension(940, 540));
        frame.setSize(1140, 680);
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
    }

    private static void addField(JPanel form, int row, String name, JComponent input) {
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0; c.gridy = row; c.anchor = GridBagConstraints.WEST;
        c.insets = new Insets(4, 8, 4, 8); 
        JLabel label = new JLabel(name);
        label.setLabelFor(input);
        form.add(label, c);
        c.gridx = 1; c.weightx = 1; c.fill = GridBagConstraints.HORIZONTAL;
        form.add(input, c);
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            Path selected = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
            if (!roots.contains(selected)) roots.addElement(selected);
        }
    }

    static URI validatedOrigin(String input, boolean dev) {
        try {
            URI origin = URI.create(input.trim());
            String host = origin.getHost();
            String path = origin.getPath();
            boolean valid = host != null && origin.getUserInfo() == null && origin.getQuery() == null
                    && origin.getFragment() == null && (path == null || path.isEmpty() || path.equals("/"));
            boolean https = "https".equalsIgnoreCase(origin.getScheme());
            boolean local = host != null && Set.of("localhost", "127.0.0.1", "::1", "[::1]").contains(host.toLowerCase(Locale.ROOT));
            if (valid && (https || (dev && local && "http".equalsIgnoreCase(origin.getScheme())))) {
                return URI.create(origin.getScheme().toLowerCase(Locale.ROOT) + "://" + origin.getRawAuthority().toLowerCase(Locale.ROOT));
            }
        } catch (RuntimeException ignored) { }
        throw new IllegalArgumentException("Enter an HTTPS server origin, or HTTP localhost with development enabled.");
    }

    static String profileKey(URI origin, String username, String deviceId) {
        try {
            byte[] raw = (origin + "\n" + username + "\n" + deviceId).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void startSync() {
        final URI origin;
        final String username = account.getText().trim(), deviceId = device.getText().trim();
        final char[] secret = password.getPassword();
        final List<Path> selected = Collections.list(roots.elements());
        final boolean dev = localDev.isSelected();
        try {
            origin = validatedOrigin(server.getText(), dev);
            if (username.isBlank() || deviceId.isBlank() || secret.length == 0)
                throw new IllegalArgumentException("Username, password and device ID are required.");
            if (selected.isEmpty()) throw new IllegalArgumentException("Choose at least one local folder.");
        } catch (IllegalArgumentException failure) {
            Arrays.fill(secret, '\0');
            JOptionPane.showMessageDialog(frame, failure.getMessage(), "Check configuration", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (JOptionPane.showConfirmDialog(frame, "Start uploading files from the selected folders to " + origin + "?",
                "Confirm sync", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
            Arrays.fill(secret, '\0');
            return;
        }
        password.setText("");
        generation++;
        startingOrStopping = true;
        activity.setRowCount(0);
        metrics.setText("Opening local manifest and authenticating…");
        status.setText("Starting — authenticating and indexing folders…");
        updateControls();

        new SwingWorker<ConfigurableApplicationContext, Void>() {
            private List<String> normalized;
            @Override protected ConfigurableApplicationContext doInBackground() throws Exception {
                Map<String, Object> config = new HashMap<>();
                try {
                    Path home = Files.createDirectories(APP_HOME).toRealPath();
                    List<Path> normalizedPaths = new ArrayList<>();
                    for (Path root : selected) {
                        Path real = root.toRealPath();
                        if (!Files.isDirectory(real) || real.startsWith(home) || home.startsWith(real)
                                || normalizedPaths.stream().anyMatch(other -> real.startsWith(other) || other.startsWith(real))) {
                            throw new IllegalArgumentException("Invalid or overlapping sync folders.");
                        }
                        normalizedPaths.add(real);
                    }
                    normalized = normalizedPaths.stream().map(Path::toString).toList();
                    Path profile = Files.createDirectories(home.resolve(profileKey(origin, username, deviceId)));
                    config.put("file-service.url", origin.toString());
                    config.put("file-service.username", username);
                    config.put("file-service.password", new String(secret));
                    config.put("file-service.device-id", deviceId);
                    config.put("spring.datasource.url", "jdbc:sqlite:" + profile.resolve("manifest.db"));
                    config.put("logging.file.name", profile.resolve("sync.log").toString());
                    config.put("spring.profiles.active", dev ? "dev" : "");
                    // Select roots as a whole list so a configured CLI list cannot leak into the GUI session.
                    for (int i = 0; i < normalized.size(); i++) config.put("sync.roots[" + i + "]", normalized.get(i));
                    StandardEnvironment environment = new StandardEnvironment();
                    environment.getPropertySources().addFirst(new MapPropertySource("desktop-session", config));
                    SpringApplication application = new SpringApplication(FileSyncClientApplication.class);
                    application.setEnvironment(environment);
                    application.setHeadless(false);
                    application.setRegisterShutdownHook(true);
                    return application.run();
                } finally { Arrays.fill(secret, '\0'); }
            }
            @Override protected void done() {
                startingOrStopping = false;
                try {
                    context = get();
                    activeRoots = normalized;
                    status.setText("Started — checking worker and watcher…");
                    timer.start();
                    refresh();
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    status.setText("Start interrupted");
                } catch (ExecutionException failure) {
                    status.setText("Start failed");
                    metrics.setText("No running session");
                    JOptionPane.showMessageDialog(frame,
                            "Could not start sync. Check server accessibility, credentials, folder permissions, and overlapping folders. No password is displayed.",
                            "Start failed", JOptionPane.ERROR_MESSAGE);
                }
                updateControls();
            }
        }.execute();
    }

    private void stopSync() {
        if (context == null) return;
        timer.stop();
        generation++;
        startingOrStopping = true;
        status.setText("Stopping — waiting for worker cleanup and logout…");
        updateControls();
        ConfigurableApplicationContext running = context;
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() {
                running.close();
                return null;
            }
            @Override protected void done() {
                startingOrStopping = false;
                try {
                    get();
                    context = null;
                    activeRoots = List.of();
                    status.setText("Stopped — start again to resume monitoring");
                    refreshStatus.setText("Last snapshot retained; not live.");
                    if (closing) frame.dispose();
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    status.setText("Stop interrupted");
                } catch (ExecutionException failure) {
                    status.setText("Stop failed — retry or close the application");
                }
                updateControls();
            }
        }.execute();
    }

    private void updateControls() {
        boolean idle = context == null && !startingOrStopping;
        for (JComponent control : new JComponent[]{server, account, password, device, folders, addFolder, removeFolder, localDev, start})
            control.setEnabled(idle);
        stop.setEnabled(context != null && !startingOrStopping);
    }

    private void refresh() {
        if (refreshing || context == null || startingOrStopping) return;
        refreshing = true;
        ConfigurableApplicationContext running = context;
        List<String> rootPaths = activeRoots;
        int stamp = generation;
        new SwingWorker<Snapshot, Void>() {
            @Override protected Snapshot doInBackground() {
                SyncEntryRepository repository = running.getBean(SyncEntryRepository.class);
                EnumMap<SyncStatus, Long> counts = new EnumMap<>(SyncStatus.class);
                repository.countFilesByStatus(rootPaths).forEach(row -> counts.put(row.getStatus(), row.getTotal()));
                List<Object[]> recent = new ArrayList<>();
                for (SyncEntry entry : repository.recentFiles(rootPaths, PageRequest.of(0, 100))) {
                    recent.add(new Object[]{TIME.format(entry.getUpdatedAt()), entry.getRoot().getAbsolutePath(),
                            entry.getRelativePath(), entry.getSyncStatus().name()});
                }
                SyncApplicationRunner runner = running.getBean(SyncApplicationRunner.class);
                return new Snapshot(counts, recent, running.getBean("fileChangeQueue", BlockingQueue.class).size(),
                        runner.isWatcherRunning(), runner.isWorkerRunning());
            }
            @Override protected void done() {
                refreshing = false;
                if (stamp != generation) return;
                try {
                    Snapshot value = get();
                    status.setText(value.worker && value.watcher ? "Running — worker and watcher active"
                            : "Degraded — background worker or watcher is not active");
                    long synced = value.count(SyncStatus.SYNCED);
                    long total = value.counts.values().stream().mapToLong(Long::longValue).sum();
                    metrics.setText("<html>Synced " + synced + " / " + total
                            + " · Queued events " + value.queue
                            + "<br>Pending " + value.count(SyncStatus.PENDING)
                            + " · Failed " + value.count(SyncStatus.FAILED)
                            + " · Unknown " + value.count(SyncStatus.UNKNOWN)
                            + " · Unsupported " + value.count(SyncStatus.UNSUPPORTED)
                            + " · Pending delete " + value.count(SyncStatus.PENDING_DELETE) + "</html>");
                    progress.setValue(total == 0 ? 0 : (int) (100.0 * synced / total));
                    progress.setString(total == 0 ? "No indexed files" : synced + " / " + total + " files synced");
                    activity.setRowCount(0);
                    value.recent.forEach(activity::addRow);
                    refreshStatus.setText("Updated " + TIME.format(java.time.Instant.now()));
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    refreshStatus.setText("Refresh interrupted");
                } catch (ExecutionException failure) {
                    refreshStatus.setText("Manifest read failed — showing previous snapshot");
                }
            }
        }.execute();
    }

    private record Snapshot(EnumMap<SyncStatus, Long> counts, List<Object[]> recent, int queue,
                            boolean watcher, boolean worker) {
        long count(SyncStatus status) { return counts.getOrDefault(status, 0L); }
    }
}
