package edu.utem.ftmk.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import edu.utem.ftmk.model.GroundTruthData;
import edu.utem.ftmk.model.GroundTruthIngredient;
import edu.utem.ftmk.model.IngredientEntry;
import edu.utem.ftmk.model.JobSummary;
import edu.utem.ftmk.model.TaskState;
import edu.utem.ftmk.model.TaskStatus;
import edu.utem.ftmk.model.TranscriptInfo;
import edu.utem.ftmk.protocol.Request;
import edu.utem.ftmk.protocol.Response;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * DashboardGUI is the interactive desktop dashboard for MasakGramPrompt.
 *
 * Three tabs (Change 1 — Reel Analysis tab removed per lecturer feedback):
 *
 * 1. "Batch Run"            - run ALL transcripts, one model, 1+ techniques (spec 5.2.a)
 *                             Thread count is decided by the system (Change 2).
 * 2. "Nutritional Fact Sheet" - compare LLM results against ground truth (spec 5.4)
 *                               Includes reel details + transcript preview (spec 5.3.a/b)
 *                               and auto-hallucination flagging (Change 3).
 * 3. "Data Export"          - download the ten evaluation CSV layers (spec 5.5)
 *
 * IMPORTANT - run order:
 *   1. Start AppServer.java first
 *   2. Then run this class (DashboardGUI.java) -> Run As -> Java Application
 */
public class DashboardGUI extends JFrame {

    private static final String SERVER_HOST = "localhost";
    private static final int SERVER_PORT = 5000;
    private static final int POLL_INTERVAL_MS = 1500;

    private static final String[] TECHNIQUES = {
            "zero-shot", "few-shot", "chain-of-thought", "structured-output"
    };

    private final ServerClient serverClient = new ServerClient(SERVER_HOST, SERVER_PORT);
    private final Gson gson = new Gson();

    private static class ModelItem {
        final String displayName;
        final String tag;

        ModelItem(String displayName, String tag) {
            this.displayName = displayName;
            this.tag = tag;
        }

        @Override
        public String toString() { return displayName; }
    }

    private static final ModelItem[] MODEL_ITEMS = {
            new ModelItem("Llama 3.2 3B Instruct (Meta)",          "llama3.2:3b"),
            new ModelItem("Phi-4-mini 3.8B Instruct (Microsoft)",   "phi4-mini"),
            new ModelItem("Qwen 2.5 3B Instruct (Alibaba)",         "qwen2.5:3b"),
            new ModelItem("Gemma-SEA-LION v4 4B (AI Singapore)",    "aisingapore/Gemma-SEA-LION-v4-4B-VL"),
            new ModelItem("MedGemma 4B (Google)",                   "medgemma:4b")
    };

    // ===================== Tab 1: Batch Run =====================
    private JComboBox<ModelItem> batchModelCombo;
    private JCheckBox[] batchTechniqueChecks;
    private JButton startBatchButton;
    private JProgressBar batchProgressBar;
    private JLabel batchSummaryLabel;
    private JTextArea batchLogArea;
    private Timer batchPollTimer;
    private boolean batchPollBusy = false;
    private TaskState[] batchPreviousStates;
    private List<TaskStatus> currentBatchTasks = new ArrayList<>();
    private JButton exportBatchJsonButton;
    // ✅ spec 5.2.b: real-time status table (PENDING → RUNNING → COMPLETED/FAILED)
    private DefaultTableModel batchStatusTableModel;
    private JTable batchStatusTable;

    // ===================== Tab 2: Nutritional Fact Sheet (spec 5.4) =====================
    private JComboBox<TranscriptInfo> fsTranscriptCombo;
    private JComboBox<String> fsResultCombo;
    private DefaultTableModel fsGtTableModel;
    private DefaultTableModel fsLlmTableModel;
    private JTable fsGtTable;
    private JTable fsLlmTable;
    private JLabel fsStatusLabel;
    // spec 5.3.a — reel details panel (moved from removed Tab 1)
    private JLabel fsReelInfoLabel;
    // spec 5.3.b — transcript preview panel (moved from removed Tab 1)
    private JTextArea fsTranscriptPreviewArea;

    // ===================== Tab navigation =====================
    private JTabbedPane tabs;

    // ✅ shows how many experiments currently exist in the database (capped at 1000)
    private JLabel experimentCountLabel;


    // ===================== Tab 3: Data Export (spec 5.5) =====================
    private JComboBox<String> exportLayerCombo;
    private JButton exportRunButton;
    private JLabel exportStatusLabel;

    public DashboardGUI() {
        super("MasakGramPrompt — Dashboard");
        buildUi();
        loadTranscripts();
        refreshExperimentCount();
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(950, 700);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        // shows how many experiments are available right now (DB total, capped at 1000)
        JPanel topBanner = new JPanel(new BorderLayout());
        topBanner.setBorder(BorderFactory.createEmptyBorder(8, 10, 0, 10));
        experimentCountLabel = new JLabel("Experiments in database: loading...");
        experimentCountLabel.setFont(experimentCountLabel.getFont().deriveFont(Font.BOLD, 13f));
        topBanner.add(experimentCountLabel, BorderLayout.WEST);
        JButton refreshCountBtn = new JButton("Refresh");
        refreshCountBtn.addActionListener(e -> refreshExperimentCount());
        topBanner.add(refreshCountBtn, BorderLayout.EAST);
        add(topBanner, BorderLayout.NORTH);

        tabs = new JTabbedPane();
        // Change 1: Tab 1 (Reel Analysis) removed. Batch Run is now the first tab.
        tabs.addTab("Batch Run",               buildBatchRunTab());
        tabs.addTab("Nutritional Fact Sheet",  buildFactSheetTab());
        tabs.addTab("Data Export",             buildDataExportTab());
        add(tabs, BorderLayout.CENTER);
    }

    /**
     * Fetches the current total experiment count from the database
     * (via GET_EXPERIMENT_COUNT) and updates the top banner label.
     * Runs on a background thread so the GUI never freezes.
     */
    private void refreshExperimentCount() {
        experimentCountLabel.setText("Experiments in database: refreshing...");
        new SwingWorker<Response, Void>() {
            @Override
            protected Response doInBackground() {
                try {
                    return serverClient.sendRequest(new Request("GET_EXPERIMENT_COUNT"));
                } catch (Exception e) {
                    return null;
                }
            }

            @Override
            protected void done() {
                try {
                    Response response = get();
                    if (response != null && response.isOk()) {
                        String countStr = response.getData().get("experimentCount");
                        experimentCountLabel.setText(
                                "Experiments in database: " + countStr + " / 1000");
                    } else {
                        experimentCountLabel.setText("Experiments in database: unavailable");
                    }
                } catch (Exception e) {
                    experimentCountLabel.setText("Experiments in database: unavailable");
                }
            }
        }.execute();
    }

    // =================================================================
    // TAB 1: Batch Run (spec 5.2.a)
    // =================================================================

    private JPanel buildBatchRunTab() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JPanel config = new JPanel(new GridBagLayout());
        config.setBorder(BorderFactory.createTitledBorder(
                "Run All Transcripts in Bulk - one model, 1+ techniques (spec 5.2.a)"));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(5, 8, 5, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.WEST;

        // ✅ Change 2: thread count spinner removed. System decides (hardcoded to 4).
        gbc.gridx = 0; gbc.gridy = 0; gbc.gridwidth = 1;
        config.add(new JLabel("Model (pick one):"), gbc);
        batchModelCombo = new JComboBox<>(MODEL_ITEMS);
        gbc.gridx = 1; gbc.gridwidth = 3; gbc.weightx = 1;
        config.add(batchModelCombo, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.gridwidth = 1; gbc.weightx = 0;
        config.add(new JLabel("Techniques:"), gbc);
        JPanel techPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        batchTechniqueChecks = new JCheckBox[TECHNIQUES.length];
        for (int i = 0; i < TECHNIQUES.length; i++) {
            batchTechniqueChecks[i] = new JCheckBox(TECHNIQUES[i], true);
            techPanel.add(batchTechniqueChecks[i]);
        }
        gbc.gridx = 1; gbc.gridwidth = 3; gbc.weightx = 1;
        config.add(techPanel, gbc);

        startBatchButton = new JButton("Start Batch");
        startBatchButton.setFont(startBatchButton.getFont().deriveFont(Font.BOLD));
        startBatchButton.addActionListener(e -> startBatch());
        gbc.gridx = 0; gbc.gridy = 2; gbc.gridwidth = 3; gbc.weightx = 1;
        config.add(startBatchButton, gbc);

        // ✅ spec 5.3.d: direct link to Nutritional Fact Sheet for selected transcript
        JButton viewFactSheetBtn = new JButton("View Fact Sheet →");
        viewFactSheetBtn.setToolTipText("Jump to the Nutritional Fact Sheet for the selected transcript in the status table");
        viewFactSheetBtn.addActionListener(e -> {
            int row = batchStatusTable.getSelectedRow();
            if (row < 0) {
                JOptionPane.showMessageDialog(null,
                        "Select a row in the status table first.",
                        "No selection", JOptionPane.WARNING_MESSAGE);
                return;
            }
            String transcriptCell = (String) batchStatusTableModel.getValueAt(row, 1);
            String idStr = transcriptCell.replace("Transcript #", "").trim();
            try {
                int transcriptId = Integer.parseInt(idStr);
                for (int i = 0; i < fsTranscriptCombo.getItemCount(); i++) {
                    TranscriptInfo ti = fsTranscriptCombo.getItemAt(i);
                    if (ti.transcriptId == transcriptId) {
                        tabs.setSelectedIndex(1);
                        fsTranscriptCombo.setSelectedIndex(i);
                        break;
                    }
                }
            } catch (NumberFormatException ex) {
                // ignore
            }
        });
        gbc.gridx = 3; gbc.gridy = 2; gbc.gridwidth = 1; gbc.weightx = 0;
        config.add(viewFactSheetBtn, gbc);

        root.add(config, BorderLayout.NORTH);

        JPanel progressPanel = new JPanel(new BorderLayout(5, 5));
        batchProgressBar = new JProgressBar(0, 100);
        batchProgressBar.setStringPainted(true);
        batchSummaryLabel = new JLabel("No batch running.");
        progressPanel.add(batchSummaryLabel, BorderLayout.NORTH);
        progressPanel.add(batchProgressBar, BorderLayout.CENTER);

        exportBatchJsonButton = new JButton("Export All Results as JSON...");
        exportBatchJsonButton.setEnabled(false);
        exportBatchJsonButton.addActionListener(e -> exportBatchResultsAsJson());
        progressPanel.add(exportBatchJsonButton, BorderLayout.EAST);

        // ✅ spec 5.2.b: real-time status table showing ALL tasks
        String[] statusCols = {"#", "Transcript", "Model", "Technique", "Status", "Result"};
        batchStatusTableModel = new DefaultTableModel(statusCols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        batchStatusTable = new JTable(batchStatusTableModel);
        batchStatusTable.setRowHeight(20);
        batchStatusTable.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
        batchStatusTable.getColumnModel().getColumn(0).setPreferredWidth(30);
        batchStatusTable.getColumnModel().getColumn(1).setPreferredWidth(80);
        batchStatusTable.getColumnModel().getColumn(2).setPreferredWidth(180);
        batchStatusTable.getColumnModel().getColumn(3).setPreferredWidth(130);
        batchStatusTable.getColumnModel().getColumn(4).setPreferredWidth(90);
        batchStatusTable.getColumnModel().getColumn(5).setPreferredWidth(160);
        batchStatusTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        // Color-code rows by status
        batchStatusTable.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                    boolean isSelected, boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(
                        table, value, isSelected, hasFocus, row, column);
                if (!isSelected) {
                    String status = (String) table.getModel().getValueAt(row, 4);
                    if ("RUNNING".equals(status))   c.setBackground(new Color(255, 243, 176));
                    else if ("COMPLETED".equals(status)) c.setBackground(new Color(198, 239, 206));
                    else if ("FAILED".equals(status))    c.setBackground(new Color(255, 199, 206));
                    else c.setBackground(Color.WHITE); // PENDING
                }
                return c;
            }
        });

        JPanel statusPanel = new JPanel(new BorderLayout());
        statusPanel.setBorder(BorderFactory.createTitledBorder(
                "Real-time Task Status (spec 5.2.b) — PENDING / RUNNING / COMPLETED / FAILED"));
        statusPanel.add(new JScrollPane(batchStatusTable), BorderLayout.CENTER);

        batchLogArea = new JTextArea();
        batchLogArea.setEditable(false);
        batchLogArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.setBorder(BorderFactory.createTitledBorder("Batch Log"));
        logPanel.add(new JScrollPane(batchLogArea), BorderLayout.CENTER);

        JSplitPane centerSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, statusPanel, logPanel);
        centerSplit.setResizeWeight(0.65);

        JPanel center = new JPanel(new BorderLayout(5, 5));
        center.add(progressPanel, BorderLayout.NORTH);
        center.add(centerSplit, BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        return root;
    }

    private void startBatch() {
        ModelItem selectedModel = (ModelItem) batchModelCombo.getSelectedItem();
        if (selectedModel == null) {
            JOptionPane.showMessageDialog(this, "Select a model.",
                    "Cannot start batch", JOptionPane.WARNING_MESSAGE);
            return;
        }

        StringBuilder techniques = new StringBuilder();
        for (JCheckBox cb : batchTechniqueChecks) {
            if (cb.isSelected()) {
                if (techniques.length() > 0) techniques.append(",");
                techniques.append(cb.getText());
            }
        }
        if (techniques.length() == 0) {
            JOptionPane.showMessageDialog(this, "Select at least one technique.",
                    "Cannot start batch", JOptionPane.WARNING_MESSAGE);
            return;
        }

        startBatchButton.setEnabled(false);
        exportBatchJsonButton.setEnabled(false);
        batchLogArea.setText("");
        batchStatusTableModel.setRowCount(0); // ✅ clear status table
        batchProgressBar.setValue(0);
        batchSummaryLabel.setText("Starting batch...");
        batchPreviousStates = null;
        currentBatchTasks.clear();

        // ✅ Change 2: threadCount no longer sent — server uses its own default (4).
        Request request = new Request("START_BATCH")
                .addParam("modelTags", selectedModel.tag)
                .addParam("techniques", techniques.toString());

        SwingWorker<Response, Void> worker = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(request);
            }

            @Override
            protected void done() {
                try {
                    Response response = get();
                    if (response == null || !response.isOk()) {
                        String msg = response == null ? "No response" : response.getMessage();
                        batchSummaryLabel.setText("Error: " + msg);
                        startBatchButton.setEnabled(true);
                        return;
                    }
                    String jobId = response.getData().get("jobId");
                    appendLog("Batch started: " + response.getMessage());
                    startBatchPolling(jobId);
                } catch (Exception e) {
                    batchSummaryLabel.setText("Request failed: " + e.getMessage());
                    startBatchButton.setEnabled(true);
                }
            }
        };
        worker.execute();
    }

    private void startBatchPolling(String jobId) {
        if (batchPollTimer != null) batchPollTimer.stop();
        batchPollTimer = new Timer(POLL_INTERVAL_MS, e -> pollBatchJob(jobId));
        batchPollTimer.start();
        pollBatchJob(jobId);
    }

    private void pollBatchJob(String jobId) {
        if (batchPollBusy) return;
        batchPollBusy = true;

        SwingWorker<Response, Void> worker = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(
                        new Request("GET_JOB_STATUS").addParam("jobId", jobId));
            }

            @Override
            protected void done() {
                batchPollBusy = false;
                try {
                    Response response = get();
                    if (response == null || !response.isOk()) return;

                    JobSummary summary = gson.fromJson(
                            response.getData().get("summary"), JobSummary.class);
                    currentBatchTasks = summary.tasks;

                    int percent = summary.totalTasks == 0 ? 0
                            : (summary.completedTasks * 100) / summary.totalTasks;
                    batchProgressBar.setValue(percent);
                    batchSummaryLabel.setText(String.format(
                            "%d / %d completed — %d succeeded, %d failed",
                            summary.completedTasks, summary.totalTasks,
                            summary.succeededTasks, summary.failedTasks));

                    // ✅ spec 5.2.b: populate table on first poll, then update each row
                    if (batchStatusTableModel.getRowCount() == 0 && !summary.tasks.isEmpty()) {
                        for (int i = 0; i < summary.tasks.size(); i++) {
                            TaskStatus t = summary.tasks.get(i);
                            batchStatusTableModel.addRow(new Object[]{
                                i + 1,
                                "Transcript #" + t.transcriptId,
                                friendlyModelName(t.modelTag),
                                t.techniqueName,
                                t.state.toString(),
                                ""
                            });
                        }
                    } else {
                        for (int i = 0; i < summary.tasks.size(); i++) {
                            TaskStatus t = summary.tasks.get(i);
                            batchStatusTableModel.setValueAt(t.state.toString(), i, 4);
                            if (t.state == TaskState.COMPLETED) {
                                batchStatusTableModel.setValueAt(
                                    String.format("%.1f kcal", t.totalCalories != null ? t.totalCalories : 0), i, 5);
                            } else if (t.state == TaskState.FAILED) {
                                batchStatusTableModel.setValueAt(
                                    t.errorMessage != null ? t.errorMessage : "Failed", i, 5);
                            }
                        }
                    }

                    diffAndLog(summary.tasks);

                    if (summary.finished) {
                        batchPollTimer.stop();
                        startBatchButton.setEnabled(true);
                        exportBatchJsonButton.setEnabled(true);
                        appendLog("Batch finished. " + summary.succeededTasks
                                + " succeeded, " + summary.failedTasks + " failed.");
                        refreshExperimentCount();
                    }

                } catch (Exception ignored) {
                }
            }
        };
        worker.execute();
    }

    private void diffAndLog(List<TaskStatus> tasks) {
        if (batchPreviousStates == null || batchPreviousStates.length != tasks.size()) {
            batchPreviousStates = new TaskState[tasks.size()];
        }
        for (int i = 0; i < tasks.size(); i++) {
            TaskStatus t = tasks.get(i);
            TaskState previous = batchPreviousStates[i];
            boolean justFinished = (t.state == TaskState.COMPLETED || t.state == TaskState.FAILED)
                    && previous != t.state;
            if (justFinished) {
                String detail = t.state == TaskState.COMPLETED
                        ? String.format("OK (%.1f kcal)", t.totalCalories == null ? 0 : t.totalCalories)
                        : "FAILED (" + t.errorMessage + ")";
                appendLog(String.format("Transcript #%d | %s | %s -> %s",
                        t.transcriptId, t.modelTag, t.techniqueName, detail));
            }
            batchPreviousStates[i] = t.state;
        }
    }

    private void exportBatchResultsAsJson() {
        List<Object> exportList = new ArrayList<>();
        for (TaskStatus t : currentBatchTasks) {
            if (t.state == TaskState.COMPLETED && t.fullResultJson != null) {
                java.util.Map<String, Object> entry = new java.util.LinkedHashMap<>();
                entry.put("transcriptId", t.transcriptId);
                entry.put("modelTag", t.modelTag);
                entry.put("technique", t.techniqueName);
                entry.put("experimentId", t.experimentId);
                entry.put("result", gson.fromJson(t.fullResultJson, Object.class));
                exportList.add(entry);
            }
        }
        if (exportList.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No completed results available to export.",
                    "Nothing to export", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String prettyJson = new GsonBuilder().setPrettyPrinting().create().toJson(exportList);
        saveJsonToFile(this, prettyJson, "batch_results.json");
    }

    private void appendLog(String line) {
        String timestamp = new SimpleDateFormat("HH:mm:ss").format(new Date());
        batchLogArea.append("[" + timestamp + "] " + line + "\n");
        batchLogArea.setCaretPosition(batchLogArea.getDocument().getLength());
    }

    private String friendlyModelName(String tag) {
        if (tag == null) return "";
        switch (tag) {
            case "llama3.2:3b":    return "Llama 3.2 3B";
            case "phi4-mini":      return "Phi-4-mini";
            case "qwen2.5:3b":     return "Qwen 2.5 3B";
            case "medgemma:4b":    return "MedGemma 4B";
            case "aisingapore/Gemma-SEA-LION-v4-4B-VL": return "SEA-LION 4B";
            default: return tag;
        }
    }

    // =================================================================
    // TAB 2: Nutritional Fact Sheet (spec 5.4)
    // Now also contains reel details (spec 5.3.a) and transcript
    // preview (spec 5.3.b) — moved here from the removed Reel Analysis tab.
    // =================================================================

    private JPanel buildFactSheetTab() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        // ---- Top: transcript + result selection ----
        JPanel controls = new JPanel(new GridBagLayout());
        controls.setBorder(BorderFactory.createTitledBorder(
                "Select Transcript and LLM Result to Compare (spec 5.4.b)"));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 8, 4, 8);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0;
        controls.add(new JLabel("Transcript:"), gbc);
        fsTranscriptCombo = new JComboBox<>();
        fsTranscriptCombo.addActionListener(e -> {
            loadFactSheetResults();
            updateReelInfoAndPreview((TranscriptInfo) fsTranscriptCombo.getSelectedItem());
        });
        gbc.gridx = 1; gbc.weightx = 1; gbc.gridwidth = 2;
        controls.add(fsTranscriptCombo, gbc);

        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0; gbc.gridwidth = 1;
        controls.add(new JLabel("LLM Result:"), gbc);
        fsResultCombo = new JComboBox<>();
        gbc.gridx = 1; gbc.weightx = 1;
        controls.add(fsResultCombo, gbc);

        JButton loadBtn = new JButton("Load Comparison");
        loadBtn.setFont(loadBtn.getFont().deriveFont(Font.BOLD));
        loadBtn.addActionListener(e -> loadFactSheetData());
        gbc.gridx = 2; gbc.weightx = 0;
        controls.add(loadBtn, gbc);

        root.add(controls, BorderLayout.NORTH);

        // ---- spec 5.3.a: reel details (moved from removed Reel Analysis tab) ----
        fsReelInfoLabel = new JLabel(" ");
        fsReelInfoLabel.setBorder(BorderFactory.createTitledBorder("Reel Details (spec 5.3.a)"));

        // ---- spec 5.3.b: transcript preview with Malay highlight ----
        fsTranscriptPreviewArea = new JTextArea(5, 40);
        fsTranscriptPreviewArea.setEditable(false);
        fsTranscriptPreviewArea.setLineWrap(true);
        fsTranscriptPreviewArea.setWrapStyleWord(true);
        fsTranscriptPreviewArea.setFont(new Font(Font.SERIF, Font.PLAIN, 12));
        JPanel previewPanel = new JPanel(new BorderLayout());
        previewPanel.setBorder(BorderFactory.createTitledBorder(
                "Transcript Preview — Malay terms highlighted (spec 5.3.b)"));
        previewPanel.add(new JScrollPane(fsTranscriptPreviewArea), BorderLayout.CENTER);

        JPanel reelInfoBlock = new JPanel(new BorderLayout(4, 4));
        reelInfoBlock.add(fsReelInfoLabel, BorderLayout.NORTH);
        reelInfoBlock.add(previewPanel, BorderLayout.CENTER);

        // ---- Ground Truth table (spec 5.4.a) ----
        String[] gtCols = {
            "Name (Raw)", "Name (EN)", "Qty Expression",
            "Qty Category", "Qty Unit", "Qty Value", "Lang",
            "Calories", "Protein (g)", "Fat (g)", "Carbs (g)", "Sodium (mg)",
            "Sat. Fat (g)", "Cholesterol (mg)", "Fiber (g)", "Sugars (g)",
            "Vit D (mcg)", "Calcium (mg)", "Iron (mg)", "Potassium (mg)"
        };
        fsGtTableModel = new DefaultTableModel(gtCols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        fsGtTable = new JTable(fsGtTableModel);
        fsGtTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        // ✅ Bold grey highlight for the TOTAL row
        fsGtTable.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                    boolean isSelected, boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(
                        table, value, isSelected, hasFocus, row, column);
                if (!isSelected) {
                    Object name = table.getModel().getValueAt(row, 0);
                    if ("TOTAL".equals(name)) {
                        c.setBackground(new Color(220, 220, 220));
                        c.setFont(c.getFont().deriveFont(java.awt.Font.BOLD));
                    } else {
                        c.setBackground(Color.WHITE);
                        c.setFont(c.getFont().deriveFont(java.awt.Font.PLAIN));
                    }
                }
                return c;
            }
        });
        JPanel gtPanel = new JPanel(new BorderLayout());
        gtPanel.setBorder(BorderFactory.createTitledBorder(
                "Ground Truth (human-annotated reference, spec 5.4.a)"));
        gtPanel.add(new JScrollPane(fsGtTable), BorderLayout.CENTER);

        // ---- LLM Ingredients table (spec 5.4.b/c) ----
        // ✅ Change 3: hallucination column is now read-only (auto-detected, not user-entered)
        String[] llmCols = {
            "Name (Raw)", "Name (EN)", "Qty Expression",
            "Qty Category", "Qty Unit", "Qty Value", "Lang",
            "Calories", "Protein (g)", "Fat (g)", "Carbs (g)", "Sodium (mg)",
            "Sat. Fat (g)", "Cholesterol (mg)", "Fiber (g)", "Sugars (g)",
            "Vit D (mcg)", "Calcium (mg)", "Iron (mg)", "Potassium (mg)",
            "Hallucinated?"
        };
        fsLlmTableModel = new DefaultTableModel(llmCols, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; } // read-only
            // Hallucinated? column now shows plain "True"/"False" text instead of a tick box
            @Override public Class<?> getColumnClass(int c) {
                return String.class;
            }
        };

        fsLlmTable = new JTable(fsLlmTableModel);
        fsLlmTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        // ✅ Red row highlight for hallucinated ingredients (spec 5.4.c) + bold grey for totals row
        fsLlmTable.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value,
                    boolean isSelected, boolean hasFocus, int row, int column) {
                Component c = super.getTableCellRendererComponent(
                        table, value, isSelected, hasFocus, row, column);
                if (!isSelected) {
                    Object name = table.getModel().getValueAt(row, 0);
                    if ("TOTAL".equals(name)) {
                        c.setBackground(new Color(220, 220, 220));
                        c.setFont(c.getFont().deriveFont(java.awt.Font.BOLD));
                    } else {
                        Object hallucinated = table.getModel().getValueAt(row, 20);
                        if ("True".equals(hallucinated)) {
                            c.setBackground(new Color(255, 199, 206)); // red
                        } else {
                            c.setBackground(Color.WHITE);
                        }
                        c.setFont(c.getFont().deriveFont(java.awt.Font.PLAIN));
                    }
                }
                if (column == 20 && c instanceof javax.swing.table.DefaultTableCellRenderer) {
                    ((javax.swing.table.DefaultTableCellRenderer) c)
                            .setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
                }
                return c;
            }
        });

        JPanel llmPanel = new JPanel(new BorderLayout());
        llmPanel.setBorder(BorderFactory.createTitledBorder(
                "LLM Extracted Ingredients (spec 5.4.b/c) — hallucination auto-detected (🔴 = hallucinated)"));
        llmPanel.add(new JScrollPane(fsLlmTable), BorderLayout.CENTER);

        JSplitPane tableSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, gtPanel, llmPanel);
        tableSplit.setResizeWeight(0.5);

        // ---- Center: reel info + tables ----
        JSplitPane centerSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, reelInfoBlock, tableSplit);
        centerSplit.setResizeWeight(0.3);
        root.add(centerSplit, BorderLayout.CENTER);

        // ---- Bottom buttons ----
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 5));

        // ✅ Change 3: "Auto-Flag All Hallucinations" backfill button
        JButton autoFlagBtn = new JButton("Auto-Flag All Hallucinations");
        autoFlagBtn.setToolTipText(
                "Automatically detect hallucinations for ALL existing results by comparing against ground truth.");
        autoFlagBtn.addActionListener(e -> runAutoFlagAll());

        JButton downloadCsvBtn = new JButton("Download Fact Sheet as CSV (spec 5.4.e)");
        downloadCsvBtn.addActionListener(e -> downloadFactSheetCsv());

        fsStatusLabel = new JLabel("Select a transcript and result above, then click Load.");

        bottom.add(autoFlagBtn);
        bottom.add(downloadCsvBtn);
        bottom.add(fsStatusLabel);
        root.add(bottom, BorderLayout.SOUTH);

        return root;
    }

    // =================================================================
    // Reel details + transcript preview (spec 5.3.a/b)
    // Moved from removed Reel Analysis tab into Fact Sheet tab.
    // =================================================================

    private static final String[] MALAY_COOKING_WORDS = {
            "sudu", "cawan", "secukup", "rasa", "garam", "gula", "minyak", "bawang",
            "putih", "merah", "kuali", "panaskan", "masukkan", "gaul", "kacau",
            "goreng", "rebus", "kukus", "bakar", "kicap", "santan", "cili", "halia",
            "halus", "cincang", "hiris", "taburkan", "sajikan", "panas", "sejuk",
            "nasi", "telur", "ayam", "ikan", "daging", "sayur", "lada", "serbuk",
            "sukatan", "secawan", "sebiji", "seketul", "dua", "tiga", "satu",
            "pinggan", "mangkuk", "lebih", "kurang", "sikit", "banyak", "campur",
            "jom", "kita", "tu", "ni", "je", "dah", "boleh", "nak", "untuk",
            "besar", "kecil", "sedikit", "perasa", "tin", "tumis", "celur"
    };

    private void updateReelInfoAndPreview(TranscriptInfo t) {
        if (t == null) {
            fsReelInfoLabel.setText(" ");
            fsTranscriptPreviewArea.setText("");
            return;
        }

        String duration = t.videoDurationSeconds != null ? formatDuration(t.videoDurationSeconds) : "N/A";
        String lang     = t.languageTag != null ? t.languageTag : "N/A";
        String verified = t.transcriptVerified == null ? "N/A" : (t.transcriptVerified ? "Yes" : "No");
        String gt       = t.groundTruthAvailable ? "Available" : "Not yet annotated";
        String reelId   = t.reelIdInstagram != null ? t.reelIdInstagram : String.valueOf(t.reelId);
        String handle   = t.influencerHandle != null ? "@" + t.influencerHandle : "N/A";

        fsReelInfoLabel.setText("<html>Reel ID: <b>" + reelId
                + "</b> &nbsp;|&nbsp; Influencer: <b>" + handle
                + "</b> &nbsp;|&nbsp; Duration: <b>" + duration
                + "</b> &nbsp;|&nbsp; Language: <b>" + lang
                + "</b> &nbsp;|&nbsp; Transcript Verified: <b>" + verified
                + "</b> &nbsp;|&nbsp; Ground Truth: <b>" + gt + "</b></html>");

        fsTranscriptPreviewArea.setText("Loading preview...");

        SwingWorker<Response, Void> worker = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(new Request("GET_TRANSCRIPT_PREVIEW")
                        .addParam("transcriptId", String.valueOf(t.transcriptId)));
            }

            @Override
            protected void done() {
                try {
                    Response response = get();
                    if (response != null && response.isOk()) {
                        String text = response.getData().get("text");
                        fsTranscriptPreviewArea.setText(text);
                        fsTranscriptPreviewArea.setCaretPosition(0);
                        highlightMalayTerms();
                    } else {
                        String msg = response == null ? "no response" : response.getMessage();
                        fsTranscriptPreviewArea.setText("(Could not load preview: " + msg + ")");
                    }
                } catch (Exception ex) {
                    fsTranscriptPreviewArea.setText("(Error: " + ex.getMessage() + ")");
                }
            }
        };
        worker.execute();
    }

    private String formatDuration(int totalSeconds) {
        int minutes = totalSeconds / 60;
        int seconds = totalSeconds % 60;
        return minutes > 0 ? (minutes + "m " + seconds + "s") : (seconds + "s");
    }

    private void highlightMalayTerms() {
        try {
            javax.swing.text.Highlighter highlighter = fsTranscriptPreviewArea.getHighlighter();
            highlighter.removeAllHighlights();
            javax.swing.text.DefaultHighlighter.DefaultHighlightPainter painter =
                    new javax.swing.text.DefaultHighlighter.DefaultHighlightPainter(
                            new Color(255, 224, 178));
            String text = fsTranscriptPreviewArea.getText().toLowerCase();
            for (String word : MALAY_COOKING_WORDS) {
                int idx = 0;
                while ((idx = text.indexOf(word, idx)) != -1) {
                    boolean boundaryBefore = idx == 0 || !Character.isLetter(text.charAt(idx - 1));
                    int endIdx = idx + word.length();
                    boolean boundaryAfter = endIdx >= text.length() || !Character.isLetter(text.charAt(endIdx));
                    if (boundaryBefore && boundaryAfter) {
                        highlighter.addHighlight(idx, endIdx, painter);
                    }
                    idx += word.length();
                }
            }
        } catch (Exception ignored) {
        }
    }

    // =================================================================
    // Transcript loading
    // =================================================================

    private void loadTranscripts() {
        SwingWorker<Response, Void> worker = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(new Request("LIST_TRANSCRIPTS"));
            }

            @Override
            protected void done() {
                try {
                    Response response = get();
                    if (response == null || !response.isOk()) return;

                    String json = response.getData().get("transcripts");
                    java.lang.reflect.Type listType = com.google.gson.reflect.TypeToken
                            .getParameterized(List.class, TranscriptInfo.class).getType();
                    List<TranscriptInfo> transcripts = gson.fromJson(json, listType);

                    // ✅ Change 1: only fsTranscriptCombo needs populating now (Tab 1 removed)
                    if (fsTranscriptCombo != null) {
                        fsTranscriptCombo.removeAllItems();
                        for (TranscriptInfo t : transcripts) {
                            fsTranscriptCombo.addItem(t);
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        };
        worker.execute();
    }

    // =================================================================
    // Fact Sheet data loading
    // =================================================================

    private void loadFactSheetResults() {
        TranscriptInfo t = (TranscriptInfo) fsTranscriptCombo.getSelectedItem();
        if (t == null) return;
        fsResultCombo.removeAllItems();
        fsStatusLabel.setText("Loading available results...");

        SwingWorker<Response, Void> w = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(
                        new Request("GET_FACT_SHEET")
                                .addParam("transcriptId", String.valueOf(t.transcriptId))
                                .addParam("resultId", "0"));
            }

            @Override
            protected void done() {
                try {
                    Response response = get();
                    if (response != null && response.getData().containsKey("resultList")) {
                        String[] entries = response.getData().get("resultList").split(";");
                        for (String entry : entries) {
                            if (!entry.isBlank()) fsResultCombo.addItem(entry.trim());
                        }
                        fsStatusLabel.setText(fsResultCombo.getItemCount()
                                + " result(s) available. Select one and click Load.");
                    } else {
                        fsResultCombo.addItem("(no results yet)");
                        fsStatusLabel.setText("No completed results found for this transcript.");
                    }
                } catch (Exception ex) {
                    fsStatusLabel.setText("Error: " + ex.getMessage());
                }
            }
        };
        w.execute();
    }

    private void loadFactSheetData() {
        TranscriptInfo t = (TranscriptInfo) fsTranscriptCombo.getSelectedItem();
        String resultEntry = (String) fsResultCombo.getSelectedItem();
        if (t == null || resultEntry == null || resultEntry.isBlank()) {
            JOptionPane.showMessageDialog(this, "Select a transcript and a result first.",
                    "Nothing selected", JOptionPane.WARNING_MESSAGE);
            return;
        }

        String resultIdStr = resultEntry.split("\\|")[0].trim();
        int resultId;
        try {
            resultId = Integer.parseInt(resultIdStr);
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this,
                    "Could not parse result ID from: '" + resultEntry + "'",
                    "Invalid selection", JOptionPane.ERROR_MESSAGE);
            return;
        }

        fsGtTableModel.setRowCount(0);
        fsLlmTableModel.setRowCount(0);
        fsStatusLabel.setText("Loading...");

        final int finalResultId = resultId;
        SwingWorker<Response, Void> worker = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(new Request("GET_FACT_SHEET")
                        .addParam("transcriptId", String.valueOf(t.transcriptId))
                        .addParam("resultId", String.valueOf(finalResultId)));
            }

            @Override
            protected void done() {
                try {
                    Response response = get();
                    if (response == null || !response.isOk()) {
                        String msg = response == null ? "No response" : response.getMessage();
                        fsStatusLabel.setText("Error: " + msg);
                        return;
                    }

                    if ("true".equals(response.getData().get("hasGroundTruth"))) {
                        GroundTruthData gt = gson.fromJson(
                                response.getData().get("groundTruth"), GroundTruthData.class);
                        for (GroundTruthIngredient ing : gt.ingredients) {
                            fsGtTableModel.addRow(new Object[]{
                                nvl(ing.nameOriginal),
                                nvl(ing.nameEn),
                                nvl(ing.quantityExpression),
                                nvl(ing.quantityCategory),
                                nvl(ing.quantityUnitCulinary),
                                ing.quantityValueCulinary != null ? ing.quantityValueCulinary : "",
                                nvl(ing.languageMentioned),
                                ing.calories != null ? String.format("%.1f", ing.calories) : "",
                                ing.proteinG != null ? String.format("%.2f", ing.proteinG) : "",
                                ing.totalFatG != null ? String.format("%.2f", ing.totalFatG) : "",
                                ing.totalCarbohydrateG != null ? String.format("%.2f", ing.totalCarbohydrateG) : "",
                                ing.sodiumMg != null ? String.format("%.1f", ing.sodiumMg) : "",
                                ing.saturatedFatG != null ? String.format("%.2f", ing.saturatedFatG) : "",
                                ing.cholesterolMg != null ? String.format("%.1f", ing.cholesterolMg) : "",
                                ing.dietaryFiberG != null ? String.format("%.2f", ing.dietaryFiberG) : "",
                                ing.totalSugarsG != null ? String.format("%.2f", ing.totalSugarsG) : "",
                                ing.vitaminDMcg != null ? String.format("%.2f", ing.vitaminDMcg) : "",
                                ing.calciumMg != null ? String.format("%.1f", ing.calciumMg) : "",
                                ing.ironMg != null ? String.format("%.2f", ing.ironMg) : "",
                                ing.potassiumMg != null ? String.format("%.1f", ing.potassiumMg) : ""
                            });
                        }
                        // ✅ GT totals row (spec 5.4.d)
                        double gtCal = 0, gtProt = 0, gtFat = 0, gtCarb = 0, gtSod = 0;
                        double gtSatFat = 0, gtChol = 0, gtFiber = 0, gtSugars = 0;
                        double gtVitD = 0, gtCalcium = 0, gtIron = 0, gtPotassium = 0;
                        for (GroundTruthIngredient ing : gt.ingredients) {
                            if (ing.calories != null)           gtCal       += ing.calories;
                            if (ing.proteinG != null)           gtProt      += ing.proteinG;
                            if (ing.totalFatG != null)          gtFat       += ing.totalFatG;
                            if (ing.totalCarbohydrateG != null) gtCarb      += ing.totalCarbohydrateG;
                            if (ing.sodiumMg != null)           gtSod       += ing.sodiumMg;
                            if (ing.saturatedFatG != null)      gtSatFat    += ing.saturatedFatG;
                            if (ing.cholesterolMg != null)      gtChol      += ing.cholesterolMg;
                            if (ing.dietaryFiberG != null)      gtFiber     += ing.dietaryFiberG;
                            if (ing.totalSugarsG != null)       gtSugars    += ing.totalSugarsG;
                            if (ing.vitaminDMcg != null)        gtVitD      += ing.vitaminDMcg;
                            if (ing.calciumMg != null)          gtCalcium   += ing.calciumMg;
                            if (ing.ironMg != null)             gtIron      += ing.ironMg;
                            if (ing.potassiumMg != null)        gtPotassium += ing.potassiumMg;
                        }
                        fsGtTableModel.addRow(new Object[]{
                            "TOTAL", "", "", "", "", "", "",
                            String.format("%.1f", gtCal),
                            String.format("%.2f", gtProt),
                            String.format("%.2f", gtFat),
                            String.format("%.2f", gtCarb),
                            String.format("%.1f", gtSod),
                            String.format("%.2f", gtSatFat),
                            String.format("%.1f", gtChol),
                            String.format("%.2f", gtFiber),
                            String.format("%.2f", gtSugars),
                            String.format("%.2f", gtVitD),
                            String.format("%.1f", gtCalcium),
                            String.format("%.2f", gtIron),
                            String.format("%.1f", gtPotassium)
                        });
                    } else {
                        fsStatusLabel.setText("Note: no ground truth annotated for this transcript yet.");
                    }

                    java.lang.reflect.Type listType = com.google.gson.reflect.TypeToken
                            .getParameterized(List.class, IngredientEntry.class).getType();
                    List<IngredientEntry> llmIngs = gson.fromJson(
                            response.getData().get("llmIngredients"), listType);
                    for (IngredientEntry ing : llmIngs) {
                        fsLlmTableModel.addRow(new Object[]{
                            nvl(ing.ingredient_name_original),
                            nvl(ing.ingredient_name_en),
                            nvl(ing.quantity_expression),
                            nvl(ing.quantity_category),
                            nvl(ing.quantity_unit_en),
                            ing.quantity_value,
                            nvl(ing.language_tag),
                            String.format("%.1f", ing.calories),
                            String.format("%.2f", ing.protein_g),
                            String.format("%.2f", ing.total_fat_g),
                            String.format("%.2f", ing.total_carbohydrate_g),
                            String.format("%.1f", ing.sodium_mg),
                            String.format("%.2f", ing.saturated_fat_g),
                            String.format("%.1f", ing.cholesterol_mg),
                            String.format("%.2f", ing.dietary_fiber_g),
                            String.format("%.2f", ing.total_sugars_g),
                            String.format("%.2f", ing.vitamin_d_mcg),
                            String.format("%.1f", ing.calcium_mg),
                            String.format("%.2f", ing.iron_mg),
                            String.format("%.1f", ing.potassium_mg),
                            ing.is_hallucinated ? "True" : "False"   // read-only, auto-detected
                        });

                    }
                    // ✅ LLM totals row (spec 5.4.d)
                    double llmCal = 0, llmProt = 0, llmFat = 0, llmCarb = 0, llmSod = 0;
                    double llmSatFat = 0, llmChol = 0, llmFiber = 0, llmSugars = 0;
                    double llmVitD = 0, llmCalcium = 0, llmIron = 0, llmPotassium = 0;
                    for (IngredientEntry ing : llmIngs) {
                        llmCal       += ing.calories;
                        llmProt      += ing.protein_g;
                        llmFat       += ing.total_fat_g;
                        llmCarb      += ing.total_carbohydrate_g;
                        llmSod       += ing.sodium_mg;
                        llmSatFat    += ing.saturated_fat_g;
                        llmChol      += ing.cholesterol_mg;
                        llmFiber     += ing.dietary_fiber_g;
                        llmSugars    += ing.total_sugars_g;
                        llmVitD      += ing.vitamin_d_mcg;
                        llmCalcium   += ing.calcium_mg;
                        llmIron      += ing.iron_mg;
                        llmPotassium += ing.potassium_mg;
                    }
                    fsLlmTableModel.addRow(new Object[]{
                        "TOTAL", "", "", "", "", "", "",
                        String.format("%.1f", llmCal),
                        String.format("%.2f", llmProt),
                        String.format("%.2f", llmFat),
                        String.format("%.2f", llmCarb),
                        String.format("%.1f", llmSod),
                        String.format("%.2f", llmSatFat),
                        String.format("%.1f", llmChol),
                        String.format("%.2f", llmFiber),
                        String.format("%.2f", llmSugars),
                        String.format("%.2f", llmVitD),
                        String.format("%.1f", llmCalcium),
                        String.format("%.2f", llmIron),
                        String.format("%.1f", llmPotassium),
                        ""  // totals row — hallucinated? left blank, not applicable
                    });

                    fsStatusLabel.setText("Loaded: " + fsGtTableModel.getRowCount()
                            + " ground truth ingredient(s), " + fsLlmTableModel.getRowCount()
                            + " LLM ingredient(s).");
                } catch (Exception ex) {
                    fsStatusLabel.setText("Parse error: " + ex.getMessage());
                }
            }
        };
        worker.execute();
    }

    // =================================================================
    // ✅ Change 3: Auto-flag all hallucinations (backfill button)
    // =================================================================

    private void runAutoFlagAll() {
        int confirm = JOptionPane.showConfirmDialog(this,
                "This will automatically detect hallucinations for ALL existing results\n"
                + "by comparing each LLM ingredient against ground truth.\n\n"
                + "Transcripts without ground truth will be skipped.\n\n"
                + "Continue?",
                "Auto-Flag All Hallucinations", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION) return;

        fsStatusLabel.setText("Running auto-flag... please wait.");

        SwingWorker<Response, Void> worker = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(new Request("FLAG_ALL_HALLUCINATIONS"));
            }

            @Override
            protected void done() {
                try {
                    Response response = get();
                    if (response == null || !response.isOk()) {
                        String msg = response == null ? "No response" : response.getMessage();
                        fsStatusLabel.setText("Auto-flag failed: " + msg);
                        JOptionPane.showMessageDialog(DashboardGUI.this,
                                "Auto-flag failed: " + msg, "Error", JOptionPane.ERROR_MESSAGE);
                    } else {
                        fsStatusLabel.setText(response.getMessage());
                        JOptionPane.showMessageDialog(DashboardGUI.this,
                                response.getMessage(), "Done", JOptionPane.INFORMATION_MESSAGE);
                        // Reload current fact sheet to show updated flags
                        loadFactSheetData();
                    }
                } catch (Exception ex) {
                    fsStatusLabel.setText("Error: " + ex.getMessage());
                }
            }
        };
        worker.execute();
    }

    private String nvl(String s) { return s != null ? s : ""; }

    private void downloadFactSheetCsv() {
        if (fsGtTableModel.getRowCount() == 0 && fsLlmTableModel.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Load a result first.",
                    "Nothing to export", JOptionPane.WARNING_MESSAGE);
            return;
        }

        StringBuilder csv = new StringBuilder();

        // ── Header ──────────────────────────────────────────────────────────
        // Matches both GT and LLM columns (GT has no Hallucinated? so that
        // column is left blank for GT rows).
        csv.append("Source,")
           .append("Name (Raw),Name (EN),Qty Expression,Qty Category,Qty Unit,Qty Value,Language Tag,")
           .append("Calories,Protein (g),Fat (g),Carbs (g),Sodium (mg),")
           .append("Sat. Fat (g),Cholesterol (mg),Fiber (g),Sugars (g),")
           .append("Vit D (mcg),Calcium (mg),Iron (mg),Potassium (mg),")
           .append("Hallucinated?\n");

        // ── Ground Truth rows ────────────────────────────────────────────────
        for (int row = 0; row < fsGtTableModel.getRowCount(); row++) {
            Object nameRaw = fsGtTableModel.getValueAt(row, 0);
            // Skip the TOTAL summary row
            if ("TOTAL".equals(nameRaw)) continue;

            csv.append("GT");
            for (int col = 0; col < fsGtTableModel.getColumnCount(); col++) {
                Object v = fsGtTableModel.getValueAt(row, col);
                csv.append(",").append(csvEscape(v != null ? v.toString() : ""));
            }
            csv.append(",\n"); // blank Hallucinated? for GT
        }

        // ── GT TOTAL summary row ─────────────────────────────────────────────
        for (int row = 0; row < fsGtTableModel.getRowCount(); row++) {
            Object nameRaw = fsGtTableModel.getValueAt(row, 0);
            if (!"TOTAL".equals(nameRaw)) continue;
            csv.append("GT TOTAL");
            for (int col = 0; col < fsGtTableModel.getColumnCount(); col++) {
                Object v = fsGtTableModel.getValueAt(row, col);
                csv.append(",").append(csvEscape(v != null ? v.toString() : ""));
            }
            csv.append(",\n");
            break;
        }

        // ── Blank separator row ───────────────────────────────────────────────
        csv.append("\n");

        // ── LLM rows ─────────────────────────────────────────────────────────
        for (int row = 0; row < fsLlmTableModel.getRowCount(); row++) {
            Object nameRaw = fsLlmTableModel.getValueAt(row, 0);
            // Skip the TOTAL summary row — handled separately below
            if ("TOTAL".equals(nameRaw)) continue;

            csv.append("LLM");
            for (int col = 0; col < fsLlmTableModel.getColumnCount(); col++) {
                Object v = fsLlmTableModel.getValueAt(row, col);
                csv.append(",").append(csvEscape(v != null ? v.toString() : ""));
            }
            csv.append("\n");
        }

        // ── LLM TOTAL summary row ─────────────────────────────────────────────
        for (int row = 0; row < fsLlmTableModel.getRowCount(); row++) {
            Object nameRaw = fsLlmTableModel.getValueAt(row, 0);
            if (!"TOTAL".equals(nameRaw)) continue;
            csv.append("LLM TOTAL");
            for (int col = 0; col < fsLlmTableModel.getColumnCount(); col++) {
                Object v = fsLlmTableModel.getValueAt(row, col);
                csv.append(",").append(csvEscape(v != null ? v.toString() : ""));
            }
            csv.append("\n");
            break;
        }

        TranscriptInfo t = (TranscriptInfo) fsTranscriptCombo.getSelectedItem();
        String filename = "fact_sheet_transcript" + (t != null ? t.transcriptId : "x") + ".csv";
        saveCsvToFile(this, csv.toString(), filename);
    }

    private String csvEscape(String value) {
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    // =================================================================
    // TAB 3: Data Export (spec 5.5)
    // =================================================================

    private static final String[][] EXPORT_LAYERS = {
        {"LAYER 1A", "layer1a_exact_match.csv"},
        {"LAYER 1B", "layer1b_text_similarity.csv"},
        {"LAYER 2A", "layer2a_numeric_quantity.csv"},
        {"LAYER 2B", "layer2b_numeric_nutrition.csv"},
        {"LAYER 2C", "layer2c_nutrition_totals.csv"},
        {"LAYER 3A", "layer3a_json_validity.csv"},
        {"LAYER 3B", "layer3b_hallucination.csv"},
        {"LAYER 3C", "layer3c_ingredient_detection.csv"},
        {"LAYER 4",  "layer4_human_evaluation.csv"},
        {"LAYER 5",  "layer5_condition_scores.csv"},
    };

    private JPanel buildDataExportTab() {
        JPanel root = new JPanel(new BorderLayout(10, 10));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));

        JLabel desc = new JLabel(
                "<html><b>Data Export</b> (spec 5.5) — Select a layer and export the CSV file.<br>"
                + "Each file feeds into evaluate.py for metric computation.</html>");
        desc.setBorder(BorderFactory.createEmptyBorder(4, 4, 12, 4));
        root.add(desc, BorderLayout.NORTH);

        JTable layerTable = new JTable(new DefaultTableModel(
                new String[]{"Layer", "Output File"}, 0) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        });
        DefaultTableModel layerModel = (DefaultTableModel) layerTable.getModel();
        for (String[] row : EXPORT_LAYERS) layerModel.addRow(row);
        layerTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        layerTable.setRowHeight(22);

        JScrollPane tableScroll = new JScrollPane(layerTable);
        tableScroll.setPreferredSize(new Dimension(500, 220));
        root.add(tableScroll, BorderLayout.CENTER);

        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 8));
        exportLayerCombo = new JComboBox<>();
        for (String[] layer : EXPORT_LAYERS) {
            exportLayerCombo.addItem(layer[0] + " — " + layer[1]);
        }
        controls.add(new JLabel("Export:"));
        controls.add(exportLayerCombo);

        exportRunButton = new JButton("Download CSV...");
        exportRunButton.setFont(exportRunButton.getFont().deriveFont(Font.BOLD));
        exportRunButton.addActionListener(e -> runExport());
        controls.add(exportRunButton);

        exportStatusLabel = new JLabel("Select a layer above and click Download CSV.");
        controls.add(exportStatusLabel);

        JPanel south = new JPanel(new BorderLayout());
        south.add(controls, BorderLayout.CENTER);

        JButton exportAllButton = new JButton("Export All 10 Layers...");
        exportAllButton.addActionListener(e -> exportAllLayers());
        JPanel allPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        allPanel.add(exportAllButton);
        south.add(allPanel, BorderLayout.SOUTH);
        root.add(south, BorderLayout.SOUTH);

        layerTable.getSelectionModel().addListSelectionListener(ev -> {
            int row = layerTable.getSelectedRow();
            if (row >= 0) exportLayerCombo.setSelectedIndex(row);
        });

        return root;
    }

    private void runExport() {
        int idx = exportLayerCombo.getSelectedIndex();
        if (idx < 0) return;
        exportSingleLayer(EXPORT_LAYERS[idx][0], EXPORT_LAYERS[idx][1]);
    }

    private void exportSingleLayer(String layerKey, String suggestedFile) {
        exportRunButton.setEnabled(false);
        exportStatusLabel.setText("Querying server for " + layerKey + "...");

        SwingWorker<Response, Void> worker = new SwingWorker<>() {
            @Override
            protected Response doInBackground() throws Exception {
                return serverClient.sendRequest(
                        new Request("EXPORT_CSV").addParam("layer", layerKey));
            }

            @Override
            protected void done() {
                exportRunButton.setEnabled(true);
                try {
                    Response response = get();
                    if (response == null || !response.isOk()) {
                        String msg = response == null ? "No response" : response.getMessage();
                        exportStatusLabel.setText("Export failed: " + msg);
                        return;
                    }
                    String csv = response.getData().get("csv");
                    if (csv == null || csv.isEmpty()) {
                        exportStatusLabel.setText("Server returned empty CSV for " + layerKey);
                        return;
                    }
                    saveCsvToFile(DashboardGUI.this, csv, suggestedFile);
                    exportStatusLabel.setText("Exported " + layerKey
                            + " (" + csv.split("\r?\n", -1).length + " rows).");
                } catch (Exception e) {
                    exportStatusLabel.setText("Error: " + e.getMessage());
                }
            }
        };
        worker.execute();
    }

    private void exportAllLayers() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setDialogTitle("Choose folder to save all 10 CSV files");
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        java.io.File dir = chooser.getSelectedFile();
        exportRunButton.setEnabled(false);
        exportStatusLabel.setText("Exporting all 10 layers...");

        SwingWorker<String, String> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws Exception {
                int success = 0, fail = 0;
                for (String[] layer : EXPORT_LAYERS) {
                    try {
                        Response r = serverClient.sendRequest(
                                new Request("EXPORT_CSV").addParam("layer", layer[0]));
                        if (r != null && r.isOk()) {
                            String csv = r.getData().get("csv");
                            java.io.File out = new java.io.File(dir, layer[1]);
                            java.nio.file.Files.writeString(out.toPath(), csv,
                                    java.nio.charset.StandardCharsets.UTF_8);
                            publish("OK: " + layer[0]);
                            success++;
                        } else {
                            publish("FAIL: " + layer[0]);
                            fail++;
                        }
                    } catch (Exception e) {
                        publish("ERROR: " + layer[0] + " — " + e.getMessage());
                        fail++;
                    }
                }
                return success + " succeeded, " + fail + " failed";
            }

            @Override
            protected void process(List<String> chunks) {
                for (String msg : chunks) exportStatusLabel.setText(msg);
            }

            @Override
            protected void done() {
                exportRunButton.setEnabled(true);
                try {
                    String summary = get();
                    JOptionPane.showMessageDialog(DashboardGUI.this,
                            "Export complete: " + summary + "\nFolder: " + dir.getAbsolutePath(),
                            "Export done", JOptionPane.INFORMATION_MESSAGE);
                    exportStatusLabel.setText("All layers exported: " + summary);
                } catch (Exception e) {
                    exportStatusLabel.setText("Export error: " + e.getMessage());
                }
            }
        };
        worker.execute();
    }

    // =================================================================
    // File save helpers
    // =================================================================

    private void saveJsonToFile(Component parent, String jsonText, String suggestedFileName) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File(suggestedFileName));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        java.io.File file = chooser.getSelectedFile();
        try (java.io.FileWriter writer = new java.io.FileWriter(file)) {
            writer.write(jsonText);
            JOptionPane.showMessageDialog(parent, "Saved to: " + file.getAbsolutePath(),
                    "Saved", JOptionPane.INFORMATION_MESSAGE);
        } catch (java.io.IOException ex) {
            JOptionPane.showMessageDialog(parent, "Could not save file: " + ex.getMessage(),
                    "Save failed", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveStringToFile(Component parent, String content, String suggestedFileName) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File(suggestedFileName));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        java.io.File file = chooser.getSelectedFile();
        try (java.io.FileWriter writer = new java.io.FileWriter(file)) {
            writer.write(content);
            JOptionPane.showMessageDialog(parent, "Saved to: " + file.getAbsolutePath(),
                    "Saved", JOptionPane.INFORMATION_MESSAGE);
        } catch (java.io.IOException ex) {
            JOptionPane.showMessageDialog(parent, "Could not save: " + ex.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void saveCsvToFile(Component parent, String csvText, String suggestedFileName) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File(suggestedFileName));
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("CSV files", "csv"));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        java.io.File file = chooser.getSelectedFile();
        try {
            java.nio.file.Files.writeString(file.toPath(), csvText,
                    java.nio.charset.StandardCharsets.UTF_8);
            JOptionPane.showMessageDialog(parent, "Saved to: " + file.getAbsolutePath(),
                    "Saved", JOptionPane.INFORMATION_MESSAGE);
        } catch (java.io.IOException ex) {
            JOptionPane.showMessageDialog(parent, "Could not save: " + ex.getMessage(),
                    "Save failed", JOptionPane.ERROR_MESSAGE);
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new DashboardGUI().setVisible(true));
    }
}