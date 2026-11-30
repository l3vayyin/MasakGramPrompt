package edu.utem.ftmk.db;

import edu.utem.ftmk.llm.DatabaseConnection;
import edu.utem.ftmk.model.GroundTruthData;
import edu.utem.ftmk.model.GroundTruthImportRow;
import edu.utem.ftmk.model.GroundTruthIngredient;
import edu.utem.ftmk.model.IngredientEntry;
import edu.utem.ftmk.model.LlmNutritionResponse;
import edu.utem.ftmk.model.NutritionFields;
import edu.utem.ftmk.model.TranscriptInfo;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ExperimentRepository encapsulates all JDBC database access for the
 * experiment pipeline (Group 3 tables: prompt_technique, llm_model,
 * experiment, nutrition_result, ingredient_result), plus reading the
 * transcript file path for a given transcript.
 *
 * Design note (OOP - encapsulation):
 *   All SQL lives in this one class. 
 *   raw SQL directly - it just calls methods like createExperiment(...)
 *   or saveNutritionResult(...).
 */
public class ExperimentRepository {

    /**
     * Resets any experiment rows stuck in 'running' status back to
     * 'failed'. Should be called once on AppServer startup. A 'running'
     * status can only mean a previous AppServer process was tracking it
     * in-memory (via JobManager) and never finished updating it - if
     * that process is gone, the row can never complete on its own, so
     * it must be reclassified or it stays 'running' forever and
     * silently disappears from any future completed-experiment queries.
     *
     * Confirmed in real data: experiment rows 21 and 22 were left stuck
     * in 'running' after a previous AppServer/batch run was interrupted.
     *
     * @return the number of rows recovered
     */
    public int resetOrphanedRunningExperiments() throws SQLException {
        String sql = "UPDATE experiment SET status = 'failed' WHERE status = 'running'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            return stmt.executeUpdate();
        }
    }

    /**
     * Simple value object holding the prompt file paths and technique_id
     * for a given technique name (e.g. "zero-shot").
     */
    public static class TechniqueInfo {
        public int techniqueId;
        public String systemPromptFile;
        public String userPromptFile;
    }

    /**
     * Returns a summary of every transcript currently in the database,
     * ordered by transcript_id. Used to populate the Dashboard's
     * transcript selection dropdown and to display reel details
     * (spec 5.3.a: reel ID, influencer handle, video duration, language
     * tag, transcript status, ground truth availability).
     */
    /**
     * Returns the total number of experiment rows currently stored in
     * the database. Used by the Dashboard to show "how many experiments
     * are available right now" (capped at 1000 rows by lecturer's
     * requirement - see masakgramprompt.sql).
     */
    public int countExperiments() throws SQLException {
        String sql = "SELECT COUNT(*) FROM experiment";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            if (rs.next()) {
                return rs.getInt(1);
            }
            return 0;
        }
    }

    public List<TranscriptInfo> listTranscripts() throws SQLException {

        String sql = "SELECT t.transcript_id, t.reel_id, t.file_name, t.language_tag, "
                + "t.audio_transcript_consistent, r.reel_id_instagram, r.video_duration_seconds, "
                + "i.instagram_account, "
                + "EXISTS (SELECT 1 FROM ground_truth_reel gtr WHERE gtr.transcript_id = t.transcript_id) "
                + "AS has_ground_truth "
                + "FROM transcript t "
                + "JOIN reel r ON t.reel_id = r.reel_id "
                + "JOIN influencer i ON r.influencer_id = i.influencer_id "
                + "ORDER BY t.transcript_id";

        List<TranscriptInfo> results = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                TranscriptInfo info = new TranscriptInfo(
                        rs.getInt("transcript_id"),
                        rs.getInt("reel_id"),
                        rs.getString("file_name")
                );
                info.reelIdInstagram = rs.getString("reel_id_instagram");
                info.influencerHandle = rs.getString("instagram_account");
                int duration = rs.getInt("video_duration_seconds");
                info.videoDurationSeconds = rs.wasNull() ? null : duration;
                info.languageTag = rs.getString("language_tag");
                boolean verified = rs.getBoolean("audio_transcript_consistent");
                info.transcriptVerified = rs.wasNull() ? null : verified;
                info.groundTruthAvailable = rs.getBoolean("has_ground_truth");
                results.add(info);
            }
        }
        return results;
    }

    /**
     * Returns the raw transcript text for the given transcript, read
     * from the file referenced by transcript.file_path. Used by the
     * Transcript Preview feature (spec 5.3.b).
     *
     * @param transcriptId the transcript_id from the transcript table
     * @return the transcript's full text, or null if no transcript
     *         with that id exists
     */
    public String getTranscriptText(int transcriptId) throws SQLException {
        String filePath = findTranscriptFilePath(transcriptId);
        if (filePath == null) {
            return null;
        }
        try {
            return new String(java.nio.file.Files.readAllBytes(
                    java.nio.file.Path.of(filePath)), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new SQLException("Could not read transcript file '" + filePath + "': " + e.getMessage());
        }
    }

    // =================================================================
    // GROUND TRUTH  (spec 5.4.a — human-annotated reference data)
    // =================================================================

    /**
     * Imports a batch of ground truth ingredient rows from a parsed CSV
     * (spec 5.4.a). Rows are grouped by transcriptId; for each distinct
     * transcript, any EXISTING ground_truth_reel + ground_truth_ingredient
     * rows are deleted first, then replaced with the new rows. This makes
     * the import idempotent — re-importing corrected data is treated as an
     * intentional overwrite, not an error.
     *
     * The whole import runs in ONE transaction: if anything fails, every
     * change is rolled back so the database is never left half-imported.
     *
     * @param rows the parsed CSV rows (must not be empty)
     * @return the number of transcripts (ground_truth_reel rows) imported
     */
    public int importGroundTruth(List<GroundTruthImportRow> rows) throws SQLException {
        if (rows == null || rows.isEmpty()) {
            throw new SQLException("No rows to import");
        }

        // Group rows by transcriptId, preserving CSV order within each group.
        Map<Integer, List<GroundTruthImportRow>> byTranscript = new LinkedHashMap<>();
        for (GroundTruthImportRow row : rows) {
            byTranscript.computeIfAbsent(row.transcriptId, k -> new ArrayList<>()).add(row);
        }

        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                for (Map.Entry<Integer, List<GroundTruthImportRow>> entry : byTranscript.entrySet()) {
                    int transcriptId = entry.getKey();
                    List<GroundTruthImportRow> transcriptRows = entry.getValue();

                    // Delete any existing ground truth for this transcript first.
                    Integer existingGtReelId = findGtReelId(conn, transcriptId);
                    if (existingGtReelId != null) {
                        try (PreparedStatement del = conn.prepareStatement(
                                "DELETE FROM ground_truth_ingredient WHERE gt_reel_id = ?")) {
                            del.setInt(1, existingGtReelId);
                            del.executeUpdate();
                        }
                        try (PreparedStatement del = conn.prepareStatement(
                                "DELETE FROM ground_truth_reel WHERE gt_reel_id = ?")) {
                            del.setInt(1, existingGtReelId);
                            del.executeUpdate();
                        }
                    }

                    // Annotator info for the reel row comes from the first ingredient row
                    // (the CSV repeats it on every row of the same transcript).
                    GroundTruthIngredient first = transcriptRows.get(0).ingredient;

                    int gtReelId;
                    String insertReel = "INSERT INTO ground_truth_reel "
                            + "(transcript_id, annotator_matric, annotator_name, annotated_at) "
                            + "VALUES (?, ?, ?, NOW())";
                    try (PreparedStatement stmt = conn.prepareStatement(
                            insertReel, Statement.RETURN_GENERATED_KEYS)) {
                        stmt.setInt(1, transcriptId);
                        stmt.setString(2, first.annotatorMatric);
                        stmt.setString(3, first.annotatorName);
                        stmt.executeUpdate();
                        try (ResultSet keys = stmt.getGeneratedKeys()) {
                            keys.next();
                            gtReelId = keys.getInt(1);
                        }
                    }

                    String insertIng = "INSERT INTO ground_truth_ingredient ("
                            + "gt_reel_id, name_original, language_mentioned, name_en, "
                            + "quantity_expression, quantity_category, quantity_unit_culinary, "
                            + "quantity_value_culinary, estimated_weight_g, calories, total_fat_g, "
                            + "saturated_fat_g, cholesterol_mg, sodium_mg, total_carbohydrate_g, "
                            + "dietary_fiber_g, total_sugars_g, protein_g, vitamin_d_mcg, calcium_mg, "
                            + "iron_mg, potassium_mg, annotation_layer, annotator_matric, "
                            + "annotator_name, annotated_at"
                            + ") VALUES (?,?,?,?, ?,?,?,?,?,?,?, ?,?,?,?, ?,?,?,?,?, ?,?,?,?,?, NOW())";

                    try (PreparedStatement stmt = conn.prepareStatement(insertIng)) {
                        for (GroundTruthImportRow row : transcriptRows) {
                            GroundTruthIngredient ing = row.ingredient;
                            int i = 1;
                            stmt.setInt(i++, gtReelId);
                            stmt.setString(i++, ing.nameOriginal);
                            stmt.setString(i++, ing.languageMentioned);
                            stmt.setString(i++, ing.nameEn);
                            stmt.setString(i++, ing.quantityExpression);
                            stmt.setString(i++, ing.quantityCategory);
                            stmt.setString(i++, ing.quantityUnitCulinary);
                            setNullableDouble(stmt, i++, ing.quantityValueCulinary);
                            setNullableDouble(stmt, i++, ing.estimatedWeightG);
                            setNullableDouble(stmt, i++, ing.calories);
                            setNullableDouble(stmt, i++, ing.totalFatG);
                            setNullableDouble(stmt, i++, ing.saturatedFatG);
                            setNullableDouble(stmt, i++, ing.cholesterolMg);
                            setNullableDouble(stmt, i++, ing.sodiumMg);
                            setNullableDouble(stmt, i++, ing.totalCarbohydrateG);
                            setNullableDouble(stmt, i++, ing.dietaryFiberG);
                            setNullableDouble(stmt, i++, ing.totalSugarsG);
                            setNullableDouble(stmt, i++, ing.proteinG);
                            setNullableDouble(stmt, i++, ing.vitaminDMcg);
                            setNullableDouble(stmt, i++, ing.calciumMg);
                            setNullableDouble(stmt, i++, ing.ironMg);
                            setNullableDouble(stmt, i++, ing.potassiumMg);
                            stmt.setString(i++, ing.annotationLayer != null ? ing.annotationLayer : "layer1");
                            stmt.setString(i++, ing.annotatorMatric);
                            stmt.setString(i, ing.annotatorName);
                            stmt.addBatch();
                        }
                        stmt.executeBatch();
                    }
                }

                conn.commit();
                return byTranscript.size();

            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    /**
     * Loads the existing ground truth annotation for a transcript, or null
     * if none has been imported yet. Used by the Nutritional Fact Sheet
     * (spec 5.4.a/b) to display the human reference ingredients.
     */
    public GroundTruthData getGroundTruth(int transcriptId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            Integer gtReelId = findGtReelId(conn, transcriptId);
            if (gtReelId == null) {
                return null;
            }

            GroundTruthData data = new GroundTruthData(transcriptId);
            data.gtReelId = gtReelId;

            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT annotator_matric, annotator_name FROM ground_truth_reel WHERE gt_reel_id = ?")) {
                stmt.setInt(1, gtReelId);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        data.annotatorMatric = rs.getString("annotator_matric");
                        data.annotatorName = rs.getString("annotator_name");
                    }
                }
            }

            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT * FROM ground_truth_ingredient WHERE gt_reel_id = ? ORDER BY gt_ingredient_id")) {
                stmt.setInt(1, gtReelId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        GroundTruthIngredient ing = new GroundTruthIngredient();
                        ing.gtIngredientId = rs.getInt("gt_ingredient_id");
                        ing.gtReelId = gtReelId;
                        ing.nameOriginal = rs.getString("name_original");
                        ing.languageMentioned = rs.getString("language_mentioned");
                        ing.nameEn = rs.getString("name_en");
                        ing.quantityExpression = rs.getString("quantity_expression");
                        ing.quantityCategory = rs.getString("quantity_category");
                        ing.quantityUnitCulinary = rs.getString("quantity_unit_culinary");
                        ing.quantityValueCulinary = getNullableDouble(rs, "quantity_value_culinary");
                        ing.estimatedWeightG = getNullableDouble(rs, "estimated_weight_g");
                        ing.calories = getNullableDouble(rs, "calories");
                        ing.totalFatG = getNullableDouble(rs, "total_fat_g");
                        ing.saturatedFatG = getNullableDouble(rs, "saturated_fat_g");
                        ing.cholesterolMg = getNullableDouble(rs, "cholesterol_mg");
                        ing.sodiumMg = getNullableDouble(rs, "sodium_mg");
                        ing.totalCarbohydrateG = getNullableDouble(rs, "total_carbohydrate_g");
                        ing.dietaryFiberG = getNullableDouble(rs, "dietary_fiber_g");
                        ing.totalSugarsG = getNullableDouble(rs, "total_sugars_g");
                        ing.proteinG = getNullableDouble(rs, "protein_g");
                        ing.vitaminDMcg = getNullableDouble(rs, "vitamin_d_mcg");
                        ing.calciumMg = getNullableDouble(rs, "calcium_mg");
                        ing.ironMg = getNullableDouble(rs, "iron_mg");
                        ing.potassiumMg = getNullableDouble(rs, "potassium_mg");
                        ing.annotationLayer = rs.getString("annotation_layer");
                        ing.annotatorMatric = rs.getString("annotator_matric");
                        ing.annotatorName = rs.getString("annotator_name");
                        data.ingredients.add(ing);
                    }
                }
            }
            return data;
        }
    }

    private Integer findGtReelId(Connection conn, int transcriptId) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(
                "SELECT gt_reel_id FROM ground_truth_reel WHERE transcript_id = ?")) {
            stmt.setInt(1, transcriptId);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getInt(1) : null;
            }
        }
    }

    private void setNullableDouble(PreparedStatement stmt, int index, Double value) throws SQLException {
        if (value == null) {
            stmt.setNull(index, java.sql.Types.FLOAT);
        } else {
            stmt.setDouble(index, value);
        }
    }

    private Double getNullableDouble(ResultSet rs, String column) throws SQLException {
        double v = rs.getDouble(column);
        return rs.wasNull() ? null : v;
    }

    // =================================================================
    // DATA EXPORT (spec 5.5 — ten CSV query layers)
    // =================================================================

    /**
     * Runs the named export query and returns the result as a CSV string
     * (with header row). The query labels match exactly those listed in
     * Table 1 of the spec and in metrics_evaluation_queries.sql.
     *
     * Column names in all queries use the REAL schema (masakgramprompt_7_.sql)
     * — not the draft names in the metrics SQL file (which has stale aliases
     * like gti.reel_id, gti.unit_original, gti.energy_kcal that do not exist
     * in the actual database).
     *
     * @param queryLabel e.g. "LAYER 1A", "LAYER 2B", "LAYER 5"
     * @return CSV text (header + rows), or null if label is unknown
     */
    /**
     * Returns a list of completed nutrition_result rows for a given
     * transcript, formatted as "resultId | modelName | techniqueName"
     * strings for display in the Fact Sheet result dropdown.
     */
    public List<String> getCompletedResultsForTranscript(int transcriptId) throws SQLException {
        String sql = "SELECT nr.result_id, m.model_name, pt.technique_name, nr.json_valid "
                + "FROM nutrition_result nr "
                + "JOIN experiment e ON nr.experiment_id = e.experiment_id "
                + "JOIN llm_model m ON e.model_id = m.model_id "
                + "JOIN prompt_technique pt ON e.technique_id = pt.technique_id "
                + "WHERE e.transcript_id = ? "
                + "ORDER BY nr.result_id DESC";
        List<String> results = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, transcriptId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    boolean valid = rs.getBoolean("json_valid");
                    results.add(rs.getInt("result_id")
                            + " | " + rs.getString("model_name")
                            + " | " + rs.getString("technique_name")
                            + (valid ? "" : " [invalid JSON]"));
                }
            }
        }
        return results;
    }

    public String runExportQuery(String queryLabel) throws SQLException {
        // Layer 4 is human evaluation — no DB table yet. Return header-only CSV.
        if ("LAYER 4".equals(queryLabel)) {
            return "experiment_id,video_id,model_name,technique_name,"
                 + "fluency_score,relevance_score,accuracy_score,overall_score,"
                 + "evaluator_id,comments\n";
        }

        String sql = buildExportSql(queryLabel);
        if (sql == null) return null;

        StringBuilder csv = new StringBuilder();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            java.sql.ResultSetMetaData meta = rs.getMetaData();
            int cols = meta.getColumnCount();

            // Header row
            for (int c = 1; c <= cols; c++) {
                if (c > 1) csv.append(',');
                csv.append(escapeCsv(meta.getColumnLabel(c)));
            }
            csv.append('\n');

            // Data rows
            while (rs.next()) {
                for (int c = 1; c <= cols; c++) {
                    if (c > 1) csv.append(',');
                    String val = rs.getString(c);
                    csv.append(val == null ? "" : escapeCsv(val));
                }
                csv.append('\n');
            }
        }
        return csv.toString();
    }

    private String escapeCsv(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    /**
     * Returns the SQL for each of the ten export layers. All column
     * references use the verified real schema column names.
     */
    private String buildExportSql(String label) {
        switch (label) {

            case "LAYER 1A":
                return "SELECT e.experiment_id, e.transcript_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " gti.name_original AS gt_name_original, gti.name_en AS gt_name_en,"
                        + " gti.quantity_unit_culinary AS gt_unit_original, gti.quantity_unit_culinary AS gt_unit_en,"
                        + " ir.name_original AS pred_name_original, ir.name_en AS pred_name_en,"
                        + " ir.unit_original AS pred_unit_original, ir.unit_en AS pred_unit_en"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " JOIN ingredient_result ir ON nr.result_id = ir.result_id"
                        + " JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + " WHERE e.status = 'completed'"
                        + " ORDER BY e.experiment_id, gti.gt_ingredient_id";

            case "LAYER 1B":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " gti.name_original AS gt_name_original, gti.name_en AS gt_name_en,"
                        + " ir.name_original AS pred_name_original, ir.name_en AS pred_name_en"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " JOIN ingredient_result ir ON nr.result_id = ir.result_id"
                        + " JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + " WHERE e.status = 'completed'"
                        + " ORDER BY e.experiment_id, gti.gt_ingredient_id";

            case "LAYER 2A":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " gti.quantity_value_culinary AS gt_quantity_value,"
                        + " gti.estimated_weight_g AS gt_weight_g,"
                        + " ir.quantity_value AS pred_quantity_value,"
                        + " ir.estimated_weight_g AS pred_weight_g"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " JOIN ingredient_result ir ON nr.result_id = ir.result_id"
                        + " JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + " WHERE e.status = 'completed' AND gti.annotation_layer = 'layer2'"
                        + " ORDER BY e.experiment_id, gti.gt_ingredient_id";

            case "LAYER 2B":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " gti.calories AS gt_energy_kcal, gti.protein_g AS gt_protein_g,"
                        + " gti.total_fat_g AS gt_fat_g, gti.total_carbohydrate_g AS gt_carbohydrate_g,"
                        + " gti.sodium_mg AS gt_sodium_mg,"
                        + " ir.calories AS pred_energy_kcal, ir.protein_g AS pred_protein_g,"
                        + " ir.total_fat_g AS pred_fat_g, ir.total_carbohydrate_g AS pred_carbohydrate_g,"
                        + " ir.sodium_mg AS pred_sodium_mg"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " JOIN ingredient_result ir ON nr.result_id = ir.result_id"
                        + " JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + " WHERE e.status = 'completed' AND gti.annotation_layer = 'layer2'"
                        + " ORDER BY e.experiment_id, gti.gt_ingredient_id";

            case "LAYER 2C":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " SUM(gti.calories) AS gt_total_energy_kcal,"
                        + " SUM(gti.protein_g) AS gt_total_protein_g,"
                        + " SUM(gti.total_fat_g) AS gt_total_fat_g,"
                        + " SUM(gti.total_carbohydrate_g) AS gt_total_carbohydrate_g,"
                        + " nr.total_calories AS pred_total_energy_kcal,"
                        + " nr.total_protein_g AS pred_total_protein_g,"
                        + " nr.total_fat_g AS pred_total_fat_g,"
                        + " nr.total_carbohydrate_g AS pred_total_carbohydrate_g"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + " WHERE e.status = 'completed' AND gti.annotation_layer = 'layer2'"
                        + " GROUP BY e.experiment_id, r.reel_id_instagram, m.model_name,"
                        + "          pt.technique_name, e.rag_enabled,"
                        + "          nr.total_calories, nr.total_protein_g, nr.total_fat_g, nr.total_carbohydrate_g"
                        + " ORDER BY e.experiment_id";

            case "LAYER 3A":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " nr.json_valid, nr.raw_json_output IS NOT NULL AS has_output"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " WHERE e.status IN ('completed','failed')"
                        + " ORDER BY e.experiment_id";

            case "LAYER 3B":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name,"
                        + " ir.name_original, ir.name_en,"
                        + " COUNT(DISTINCT gti.gt_ingredient_id) AS gt_ingredient_count,"
                        + " COUNT(DISTINCT ir.ingredient_id) AS pred_ingredient_count"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " JOIN ingredient_result ir ON nr.result_id = ir.result_id"
                        + " LEFT JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " LEFT JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + " WHERE e.status = 'completed'"
                        + " GROUP BY e.experiment_id, r.reel_id_instagram, m.model_name,"
                        + "          pt.technique_name, ir.name_original, ir.name_en"
                        + " ORDER BY e.experiment_id";

            case "LAYER 3C":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " COUNT(DISTINCT ir.ingredient_id) AS pred_ingredient_count,"
                        + " COUNT(DISTINCT gti.gt_ingredient_id) AS gt_ingredient_count"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " JOIN ingredient_result ir ON nr.result_id = ir.result_id"
                        + " LEFT JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " LEFT JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + " WHERE e.status = 'completed'"
                        + " GROUP BY e.experiment_id, r.reel_id_instagram, m.model_name,"
                        + "          pt.technique_name, e.rag_enabled"
                        + " ORDER BY e.experiment_id";

            case "LAYER 4":
                // Handled in runExportQuery() — returns header-only CSV directly.
                return null;

            case "LAYER 5":
                return "SELECT e.experiment_id, r.reel_id_instagram AS video_id,"
                        + " m.model_name, pt.technique_name, e.rag_enabled,"
                        + " nr.json_valid,"
                        + " COUNT(DISTINCT ir.ingredient_id) AS pred_count,"
                        + " COUNT(DISTINCT gti.gt_ingredient_id) AS gt_count,"
                        + " nr.total_calories AS pred_total_kcal,"
                        + " SUM(gti.calories) AS gt_total_kcal"
                        + " FROM experiment e"
                        + " JOIN transcript t ON e.transcript_id = t.transcript_id"
                        + " JOIN reel r ON t.reel_id = r.reel_id"
                        + " JOIN llm_model m ON e.model_id = m.model_id"
                        + " JOIN prompt_technique pt ON e.technique_id = pt.technique_id"
                        + " JOIN nutrition_result nr ON e.experiment_id = nr.experiment_id"
                        + " LEFT JOIN ingredient_result ir ON nr.result_id = ir.result_id"
                        + " LEFT JOIN ground_truth_reel gtr ON t.transcript_id = gtr.transcript_id"
                        + " LEFT JOIN ground_truth_ingredient gti ON gtr.gt_reel_id = gti.gt_reel_id"
                        + "   AND gti.annotation_layer = 'layer2'"
                        + " WHERE e.status = 'completed'"
                        + " GROUP BY e.experiment_id, r.reel_id_instagram, m.model_name,"
                        + "          pt.technique_name, e.rag_enabled, nr.json_valid, nr.total_calories"
                        + " ORDER BY e.experiment_id";

            default:
                return null;
        }
    }

    /**
     * Looks up a prompt technique by its name (e.g. "zero-shot",
     * "few-shot", "chain-of-thought", "structured-output").
     *
     * @param techniqueName the technique_name value from prompt_technique
     * @return the matching TechniqueInfo, or null if not found
     */
    public TechniqueInfo findTechniqueByName(String techniqueName) throws SQLException {
        String sql = "SELECT technique_id, system_prompt_file, user_prompt_file "
                + "FROM prompt_technique WHERE technique_name = ?";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, techniqueName);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                TechniqueInfo info = new TechniqueInfo();
                info.techniqueId = rs.getInt("technique_id");
                info.systemPromptFile = rs.getString("system_prompt_file");
                info.userPromptFile = rs.getString("user_prompt_file");
                return info;
            }
        }
    }

    /**
     * Looks up an LLM model's model_id by its Ollama model tag
     * (e.g. "llama3.1:8b").
     *
     * @param modelTag the model_tag value from llm_model
     * @return the model_id, or -1 if not found
     */
    public int findModelIdByTag(String modelTag) throws SQLException {
        String sql = "SELECT model_id FROM llm_model WHERE model_tag = ?";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, modelTag);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getInt("model_id") : -1;
            }
        }
    }

    /**
     * Looks up the file_path of a transcript by its transcript_id.
     * The actual transcript TEXT is stored in this file on disk, not
     * in the database.
     *
     * @param transcriptId the transcript_id from the transcript table
     * @return the file_path value, or null if not found
     */
    public String findTranscriptFilePath(int transcriptId) throws SQLException {
        String sql = "SELECT file_path FROM transcript WHERE transcript_id = ?";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, transcriptId);
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? rs.getString("file_path") : null;
            }
        }
    }

    /**
     * Creates a new row in the experiment table with status='running'
     * and returns the generated experiment_id.
     *
     * @param transcriptId FK to transcript.transcript_id
     * @param modelId      FK to llm_model.model_id
     * @param techniqueId  FK to prompt_technique.technique_id
     * @return the generated experiment_id
     */
    public int createExperiment(int transcriptId, int modelId, int techniqueId) throws SQLException {
        String sql = "INSERT INTO experiment (transcript_id, model_id, technique_id, "
                + "rag_enabled, status, executed_at) VALUES (?, ?, ?, FALSE, 'running', ?)";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setInt(1, transcriptId);
            stmt.setInt(2, modelId);
            stmt.setInt(3, techniqueId);
            stmt.setTimestamp(4, Timestamp.valueOf(java.time.LocalDateTime.now()));
            stmt.executeUpdate();

            try (ResultSet keys = stmt.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    /**
     * Updates the status of an existing experiment row
     * (e.g. "completed" or "failed").
     */
    public void updateExperimentStatus(int experimentId, String status) throws SQLException {
        String sql = "UPDATE experiment SET status = ? WHERE experiment_id = ?";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, status);
            stmt.setInt(2, experimentId);
            stmt.executeUpdate();
        }
    }

    /**
     * Inserts a row into nutrition_result for a completed experiment
     * with a SUCCESSFULLY PARSED response, and returns the generated
     * result_id. Also inserts one row per ingredient into
     * ingredient_result.
     *
     * @param experimentId FK to experiment.experiment_id
     * @param parsed       the parsed LLM response
     * @param rawJson      the raw JSON text returned by the LLM (for debugging)
     * @return the generated result_id
     */
    public int saveNutritionResult(int experimentId, LlmNutritionResponse parsed, String rawJson)
            throws SQLException {

        NutritionFields per = parsed.amount_per_serving;
        NutritionFields total = parsed.nutrition_total;

        String sql = "INSERT INTO nutrition_result ("
                + "experiment_id, recipe_name, servings_estimated, "
                + "serving_calories, serving_total_fat_g, serving_saturated_fat_g, "
                + "serving_cholesterol_mg, serving_sodium_mg, serving_carbohydrate_g, "
                + "serving_fiber_g, serving_sugars_g, serving_protein_g, "
                + "serving_vitamin_d_mcg, serving_calcium_mg, serving_iron_mg, serving_potassium_mg, "
                + "total_calories, total_fat_g, total_saturated_fat_g, "
                + "total_cholesterol_mg, total_sodium_mg, total_carbohydrate_g, "
                + "total_fiber_g, total_sugars_g, total_protein_g, "
                + "total_vitamin_d_mcg, total_calcium_mg, total_iron_mg, total_potassium_mg, "
                + "raw_json_output, json_valid"
                + ") VALUES (?,?,?, ?,?,?,?,?,?,?,?,?,?,?,?,?, ?,?,?,?,?,?,?,?,?,?,?,?,?, ?,?)";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {

            int i = 1;
            stmt.setInt(i++, experimentId);
            stmt.setString(i++, parsed.recipe_name);
            stmt.setInt(i++, parsed.servings_estimated);

            // amount_per_serving -> serving_* columns
            stmt.setDouble(i++, per.calories);
            stmt.setDouble(i++, per.total_fat_g);
            stmt.setDouble(i++, per.saturated_fat_g);
            stmt.setDouble(i++, per.cholesterol_mg);
            stmt.setDouble(i++, per.sodium_mg);
            stmt.setDouble(i++, per.total_carbohydrate_g);
            stmt.setDouble(i++, per.dietary_fiber_g);
            stmt.setDouble(i++, per.total_sugars_g);
            stmt.setDouble(i++, per.protein_g);
            stmt.setDouble(i++, per.vitamin_d_mcg);
            stmt.setDouble(i++, per.calcium_mg);
            stmt.setDouble(i++, per.iron_mg);
            stmt.setDouble(i++, per.potassium_mg);

            // nutrition_total -> total_* columns
            stmt.setDouble(i++, total.calories);
            stmt.setDouble(i++, total.total_fat_g);
            stmt.setDouble(i++, total.saturated_fat_g);
            stmt.setDouble(i++, total.cholesterol_mg);
            stmt.setDouble(i++, total.sodium_mg);
            stmt.setDouble(i++, total.total_carbohydrate_g);
            stmt.setDouble(i++, total.dietary_fiber_g);
            stmt.setDouble(i++, total.total_sugars_g);
            stmt.setDouble(i++, total.protein_g);
            stmt.setDouble(i++, total.vitamin_d_mcg);
            stmt.setDouble(i++, total.calcium_mg);
            stmt.setDouble(i++, total.iron_mg);
            stmt.setDouble(i++, total.potassium_mg);

            stmt.setString(i++, rawJson);
            stmt.setBoolean(i++, true); // json_valid

            stmt.executeUpdate();

            int resultId;
            try (ResultSet keys = stmt.getGeneratedKeys()) {
                keys.next();
                resultId = keys.getInt(1);
            }

            // Insert each ingredient
            if (parsed.ingredients != null) {
                for (IngredientEntry ing : parsed.ingredients) {
                    saveIngredientResult(conn, resultId, ing);
                }
            }

            return resultId;
        }
    }

    /**
     * Inserts a single row into ingredient_result for the given
     * nutrition_result.
     */
    private void saveIngredientResult(Connection conn, int resultId, IngredientEntry ing)
            throws SQLException {

        String sql = "INSERT INTO ingredient_result ("
                + "result_id, name_original, name_en, quantity_value, "
                + "unit_original, unit_en, estimated_weight_g, "
                + "quantity_expression, quantity_category, "
                + "calories, total_fat_g, saturated_fat_g, cholesterol_mg, sodium_mg, "
                + "total_carbohydrate_g, dietary_fiber_g, total_sugars_g, protein_g, "
                + "vitamin_d_mcg, calcium_mg, iron_mg, potassium_mg, "
                + "language_tag, is_hallucinated"
                + ") VALUES (?,?,?,?, ?,?,?, ?,?, ?,?,?,?,?, ?,?,?,?, ?,?,?,?, ?,?)";

        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            int i = 1;
            stmt.setInt(i++, resultId);
            stmt.setString(i++, ing.ingredient_name_original);
            stmt.setString(i++, ing.ingredient_name_en);
            stmt.setDouble(i++, ing.quantity_value);
            stmt.setString(i++, ing.quantity_unit_original);
            stmt.setString(i++, ing.quantity_unit_en);
            stmt.setDouble(i++, ing.estimated_weight_g);

            stmt.setString(i++, ing.quantity_expression);
            stmt.setString(i++, ing.quantity_category);

            stmt.setDouble(i++, ing.calories);
            stmt.setDouble(i++, ing.total_fat_g);
            stmt.setDouble(i++, ing.saturated_fat_g);
            stmt.setDouble(i++, ing.cholesterol_mg);
            stmt.setDouble(i++, ing.sodium_mg);
            stmt.setDouble(i++, ing.total_carbohydrate_g);
            stmt.setDouble(i++, ing.dietary_fiber_g);
            stmt.setDouble(i++, ing.total_sugars_g);
            stmt.setDouble(i++, ing.protein_g);
            stmt.setDouble(i++, ing.vitamin_d_mcg);
            stmt.setDouble(i++, ing.calcium_mg);
            stmt.setDouble(i++, ing.iron_mg);
            stmt.setDouble(i++, ing.potassium_mg);

            // spec 5.4.c: language tag and hallucination flag
            stmt.setString(i++, ing.language_tag);
            stmt.setBoolean(i, ing.is_hallucinated);

            stmt.executeUpdate();
        }
    }

    /**
     * Loads all ingredient rows for a given nutrition_result from the
     * database. Used by the Nutritional Fact Sheet (spec 5.4.b/c) to
     * display the LLM's extracted ingredients side by side with ground
     * truth.
     *
     * @param resultId the result_id from nutrition_result
     * @return the list of ingredients, in insertion order
     */
    public List<IngredientEntry> getIngredientResults(int resultId) throws SQLException {
        String sql = "SELECT * FROM ingredient_result WHERE result_id = ? ORDER BY ingredient_id";
        List<IngredientEntry> results = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, resultId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    IngredientEntry ing = new IngredientEntry();
                    ing.ingredientId = rs.getInt("ingredient_id");
                    ing.ingredient_name_original = rs.getString("name_original");
                    ing.ingredient_name_en = rs.getString("name_en");
                    ing.quantity_value = rs.getDouble("quantity_value");
                    ing.quantity_unit_original = rs.getString("unit_original");
                    ing.quantity_unit_en = rs.getString("unit_en");
                    ing.estimated_weight_g = rs.getDouble("estimated_weight_g");
                    ing.quantity_expression = rs.getString("quantity_expression");
                    ing.quantity_category = rs.getString("quantity_category");
                    ing.calories = rs.getDouble("calories");
                    ing.total_fat_g = rs.getDouble("total_fat_g");
                    ing.saturated_fat_g = rs.getDouble("saturated_fat_g");
                    ing.cholesterol_mg = rs.getDouble("cholesterol_mg");
                    ing.sodium_mg = rs.getDouble("sodium_mg");
                    ing.total_carbohydrate_g = rs.getDouble("total_carbohydrate_g");
                    ing.dietary_fiber_g = rs.getDouble("dietary_fiber_g");
                    ing.total_sugars_g = rs.getDouble("total_sugars_g");
                    ing.protein_g = rs.getDouble("protein_g");
                    ing.vitamin_d_mcg = rs.getDouble("vitamin_d_mcg");
                    ing.calcium_mg = rs.getDouble("calcium_mg");
                    ing.iron_mg = rs.getDouble("iron_mg");
                    ing.potassium_mg = rs.getDouble("potassium_mg");
                    ing.language_tag = rs.getString("language_tag");
                    ing.is_hallucinated = rs.getBoolean("is_hallucinated");
                    results.add(ing);
                }
            }
        }
        return results;
    }

    /**
     * Updates the is_hallucinated flag for one ingredient_result row.
     * Called from the Fact Sheet when the user ticks/unticks the
     * hallucination checkbox for an ingredient (spec 5.4.c).
     */
    public void setHallucinationFlag(int ingredientId, boolean hallucinated) throws SQLException {
        String sql = "UPDATE ingredient_result SET is_hallucinated = ? WHERE ingredient_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setBoolean(1, hallucinated);
            stmt.setInt(2, ingredientId);
            stmt.executeUpdate();
        }
    }

    /**
     * Inserts a nutrition_result row for a FAILED experiment, where the
     * LLM's response could not be parsed as valid JSON. Stores the raw
     * (invalid) response for debugging, with json_valid = false and all
     * numeric fields left NULL.
     *
     * @param experimentId FK to experiment.experiment_id
     * @param rawOutput    the raw text returned by the LLM
     * @return the generated result_id
     */
    public int saveInvalidResult(int experimentId, String rawOutput) throws SQLException {
        String sql = "INSERT INTO nutrition_result (experiment_id, raw_json_output, json_valid) "
                + "VALUES (?, ?, FALSE)";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            stmt.setInt(1, experimentId);
            stmt.setString(2, rawOutput);
            stmt.executeUpdate();

            try (ResultSet keys = stmt.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    // =================================================================
    // HALLUCINATION AUTO-DETECTION (Change 3)
    // =================================================================

    /**
     * Automatically flags is_hallucinated for every ingredient in a
     * single nutrition_result by comparing each LLM-extracted ingredient
     * name against the ground truth ingredient list for that transcript.
     *
     * If no ground truth exists for the transcript, all flags are left
     * unchanged (no update is made).
     *
     * @param resultId     the result_id from nutrition_result
     * @param transcriptId the transcript_id (used to load GT ingredients)
     */
    public void autoFlagHallucinations(int resultId, int transcriptId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            Integer gtReelId = findGtReelId(conn, transcriptId);
            if (gtReelId == null) return; // No ground truth — skip silently

            // Load GT ingredient names (both original and English)
            List<String> gtNames = new ArrayList<>();
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT name_original, name_en FROM ground_truth_ingredient WHERE gt_reel_id = ?")) {
                stmt.setInt(1, gtReelId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        String raw = rs.getString("name_original");
                        String en  = rs.getString("name_en");
                        if (raw != null) gtNames.add(normalizeIngredient(raw));
                        if (en  != null) gtNames.add(normalizeIngredient(en));
                    }
                }
            }
            if (gtNames.isEmpty()) return;

            // For each LLM ingredient, check if it matches any GT ingredient
            try (PreparedStatement stmt = conn.prepareStatement(
                    "SELECT ingredient_id, name_original, name_en FROM ingredient_result WHERE result_id = ?")) {
                stmt.setInt(1, resultId);
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        int ingredientId = rs.getInt("ingredient_id");
                        String llmRaw = rs.getString("name_original");
                        String llmEn  = rs.getString("name_en");

                        boolean matched = ingredientMatches(llmRaw, gtNames)
                                       || ingredientMatches(llmEn,  gtNames);

                        try (PreparedStatement upd = conn.prepareStatement(
                                "UPDATE ingredient_result SET is_hallucinated = ? WHERE ingredient_id = ?")) {
                            upd.setBoolean(1, !matched);
                            upd.setInt(2, ingredientId);
                            upd.executeUpdate();
                        }
                    }
                }
            }
        }
    }

    /**
     * Backfills is_hallucinated for ALL existing ingredient_result rows
     * that belong to transcripts with ground truth. Used for the
     * "Auto-Flag All Hallucinations" button in the Fact Sheet tab.
     *
     * @return total number of ingredient rows processed
     */
    public int backfillAllHallucinationFlags() throws SQLException {
        String sql = "SELECT nr.result_id, e.transcript_id "
                + "FROM nutrition_result nr "
                + "JOIN experiment e ON nr.experiment_id = e.experiment_id "
                + "WHERE nr.json_valid = TRUE "
                + "AND EXISTS (SELECT 1 FROM ground_truth_reel gtr "
                + "            WHERE gtr.transcript_id = e.transcript_id) "
                + "ORDER BY nr.result_id";

        List<int[]> pairs = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                pairs.add(new int[]{rs.getInt("result_id"), rs.getInt("transcript_id")});
            }
        }

        int totalProcessed = 0;
        for (int[] pair : pairs) {
            autoFlagHallucinations(pair[0], pair[1]);
            try (Connection conn = DatabaseConnection.getConnection();
                 PreparedStatement stmt = conn.prepareStatement(
                         "SELECT COUNT(*) FROM ingredient_result WHERE result_id = ?")) {
                stmt.setInt(1, pair[0]);
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) totalProcessed += rs.getInt(1);
                }
            }
        }
        return totalProcessed;
    }

    /**
     * Normalizes an ingredient name for matching:
     * lowercase, trim, remove punctuation, collapse whitespace.
     */
    private String normalizeIngredient(String name) {
        if (name == null) return "";
        return name.toLowerCase().trim()
                   .replaceAll("[^a-z0-9 ]", " ")
                   .replaceAll("\\s+", " ")
                   .trim();
    }

    /**
     * Returns true if the given LLM ingredient name word-matches any
     * entry in the GT names list. A match occurs when:
     *   - The normalized LLM name is contained in a GT name (or vice versa), OR
     *   - Any meaningful word (length > 2) from the LLM name appears in any GT name.
     */
    private boolean ingredientMatches(String llmName, List<String> gtNames) {
        if (llmName == null || llmName.isBlank()) return false;
        String normLlm = normalizeIngredient(llmName);
        String[] llmWords = normLlm.split(" ");
        for (String gtName : gtNames) {
            if (gtName.contains(normLlm) || normLlm.contains(gtName)) return true;
            for (String word : llmWords) {
                if (word.length() > 2 && gtName.contains(word)) return true;
            }
        }
        return false;
    }
}